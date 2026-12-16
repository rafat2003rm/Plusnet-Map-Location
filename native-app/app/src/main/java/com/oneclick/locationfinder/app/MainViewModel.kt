package com.oneclick.locationfinder.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.oneclick.locationfinder.PlusnetApp
import com.oneclick.locationfinder.core.backup.ParsedBackup
import com.oneclick.locationfinder.core.backup.BackupSerializer
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.common.Validation
import com.oneclick.locationfinder.core.address.AddressLookup
import com.oneclick.locationfinder.core.data.CustomerRepository
import com.oneclick.locationfinder.core.data.ImportResult
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.location.BestFixSelector
import com.oneclick.locationfinder.core.location.LocationFix
import com.oneclick.locationfinder.core.location.LocationProvider
import com.oneclick.locationfinder.core.preferences.AppLanguage
import com.oneclick.locationfinder.core.preferences.AppPreferences
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.core.preferences.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class CaptureFailure { NO_FIX, UNKNOWN }

/**
 * Capture state machine — the heart of the one-tap workflow:
 *
 * Idle → Locating → (good fix) → draft written to Room → AwaitingName
 *                    → (low fix)  → LowAccuracy (user confirms) → draft → AwaitingName
 *                    → (no fix)   → Failed (retry)
 *
 * The draft insert happens inside [persistDraft] BEFORE the state becomes
 * AwaitingName, so the name sheet can never race ahead of durability.
 */
sealed interface CaptureUiState {
    data object Idle : CaptureUiState

    /**
     * Live precision telemetry for the capture dialog (v3.2.5): best hardware
     * accuracy so far, GNSS satellite counts, burst progress, escape readiness.
     */
    data class Locating(
        val bestAccuracyMeters: Float? = null,
        val satellitesUsed: Int? = null,
        val satellitesVisible: Int? = null,
        val acceptedSamples: Int = 0,
        val targetSamples: Int = com.oneclick.locationfinder.core.location
            .PrecisionFixAverager.BURST_MIN_SAMPLES,
        val canUseNow: Boolean = false,
    ) : CaptureUiState

    data class LowAccuracy(val fix: LocationFix) : CaptureUiState
    data class AwaitingName(val draftId: String) : CaptureUiState
    data class Failed(val reason: CaptureFailure) : CaptureUiState
}

data class ImportPreview(
    val willImport: Int,
    val duplicatesSkipped: Int,
    val invalidSkipped: Int,
    val encrypted: Boolean,
    val sourceVersion: Int,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PlusnetApp
    val repository: CustomerRepository = app.repository
    val locationProvider: LocationProvider = app.locationProvider
    private val preferences: AppPreferences = app.preferences

    // Optional Nominatim lookup: explicit taps only, throttled + cached.
    private val addressLookup = AddressLookup()

    private val _language = MutableStateFlow(preferences.language)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _themeMode = MutableStateFlow(preferences.themeMode)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _mapLayerMode = MutableStateFlow(preferences.mapLayerMode)
    val mapLayerMode: StateFlow<MapLayerMode> = _mapLayerMode.asStateFlow()

    fun setMapLayerMode(mode: MapLayerMode) {
        preferences.mapLayerMode = mode
        _mapLayerMode.value = mode
    }

    // Hoisted GPS readiness flags — refreshed on lifecycle ON_RESUME and
    // after permission results so HomeScreen never queries system services
    // on every recomposition.
    private val _hasLocationPermission = MutableStateFlow(false)
    val hasLocationPermission: StateFlow<Boolean> = _hasLocationPermission.asStateFlow()

    private val _isLocationEnabled = MutableStateFlow(false)
    val isLocationEnabled: StateFlow<Boolean> = _isLocationEnabled.asStateFlow()

    private val _todayStartMs = MutableStateFlow(Format.startOfDay(System.currentTimeMillis()))

    init {
        refreshLocationStatus()
    }

    fun refreshLocationStatus() {
        _hasLocationPermission.value = com.oneclick.locationfinder.core.permissions.PermissionUtils
            .hasAnyLocation(app)
        _isLocationEnabled.value = com.oneclick.locationfinder.core.permissions.PermissionUtils
            .isLocationEnabled(app)
        val currentStart = Format.startOfDay(System.currentTimeMillis())
        if (_todayStartMs.value != currentStart) {
            _todayStartMs.value = currentStart
        }
    }

    fun setLanguage(language: AppLanguage) {
        preferences.language = language
        _language.value = language
    }

    fun setThemeMode(mode: ThemeMode) {
        preferences.themeMode = mode
        _themeMode.value = mode
    }

    // ---- Observed data (Room flows) ----

    val customersNewestFirst: StateFlow<List<CustomerLocationEntity>> =
        repository.observeAll(newestFirst = true)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val drafts: StateFlow<List<CustomerLocationEntity>> =
        repository.observeDrafts()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val totalCount: StateFlow<Int> =
        repository.observeTotalCount()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val todayCount: StateFlow<Int> =
        _todayStartMs
            .flatMapLatest { since -> repository.observeCountSince(since) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun searchFlow(
        query: String,
        newestFirst: Boolean,
        fromMillis: Long,
        toMillis: Long,
    ): Flow<List<CustomerLocationEntity>> =
        repository.observeSearch(query, newestFirst, fromMillis, toMillis)

    // ---- Capture ----

    private val _captureState = MutableStateFlow<CaptureUiState>(CaptureUiState.Idle)
    val captureState: StateFlow<CaptureUiState> = _captureState

    private var captureJob: Job? = null

    /** "Use current fix now" escape signal, polled by the provider on each fix. */
    private val escapeRequested = java.util.concurrent.atomic.AtomicBoolean(false)

    // ---- Foreground-only GNSS pre-warm (v3.2.5) ----

    private val _fastGpsPrewarm = MutableStateFlow(preferences.fastGpsPrewarm)
    val fastGpsPrewarm: StateFlow<Boolean> = _fastGpsPrewarm.asStateFlow()

    private var appResumed = false

    fun setFastGpsPrewarm(enabled: Boolean) {
        preferences.fastGpsPrewarm = enabled
        _fastGpsPrewarm.value = enabled
        if (enabled) {
            maybeStartPrewarm()
        } else {
            locationProvider.stopPrewarm()
        }
    }

    /** Lifecycle-bound: pre-warm runs ONLY while resumed (never background). */
    fun onAppResumed() {
        appResumed = true
        refreshLocationStatus()
        maybeStartPrewarm()
    }

    fun onAppPaused() {
        appResumed = false
        locationProvider.stopPrewarm()
    }

    private fun maybeStartPrewarm() {
        if (!appResumed) return
        if (!preferences.fastGpsPrewarm) return
        if (!com.oneclick.locationfinder.core.permissions.PermissionUtils.hasAnyLocation(app)) return
        locationProvider.startPrewarm()
    }

    override fun onCleared() {
        locationProvider.stopPrewarm()
        super.onCleared()
    }

    fun startCapture() {
        if (_captureState.value is CaptureUiState.Locating) return
        captureJob?.cancel()
        escapeRequested.set(false)
        captureJob = viewModelScope.launch {
            _captureState.value = CaptureUiState.Locating()
            val outcome = try {
                locationProvider.capturePrecisionFix(
                    timeoutMs = LocationProvider.PRECISION_TIMEOUT_MS,
                    escapeRequested = { escapeRequested.get() },
                    onProgress = { progress ->
                        if (_captureState.value is CaptureUiState.Locating) {
                            _captureState.value = CaptureUiState.Locating(
                                bestAccuracyMeters = progress.bestAccuracyMeters,
                                satellitesUsed = progress.satellitesUsed,
                                satellitesVisible = progress.satellitesVisible,
                                acceptedSamples = progress.acceptedSamples,
                                targetSamples = progress.targetSamples,
                                canUseNow = progress.canUseNow,
                            )
                        }
                    },
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.oneclick.locationfinder.core.location.PrecisionOutcome(null, null)
            }
            val fix = outcome.fix
            when {
                fix == null ->
                    _captureState.value = CaptureUiState.Failed(CaptureFailure.NO_FIX)
                outcome.kind == com.oneclick.locationfinder.core.location.PrecisionOutcomeKind.AVERAGED ||
                    outcome.kind == com.oneclick.locationfinder.core.location.PrecisionOutcomeKind.SINGLE_GPS ->
                    persistDraft(fix)
                // Weak hardware GPS or network fallback: ONLY after explicit
                // user consent in the warning dialog (never auto-accepted).
                else -> _captureState.value = CaptureUiState.LowAccuracy(fix)
            }
        }
    }

    /** Escape hatch: finalize immediately with the best hardware fix (≤25 m). */
    fun useCurrentFixNow() {
        escapeRequested.set(true)
    }

    fun cancelCapture() {
        captureJob?.cancel()
        captureJob = null
        _captureState.value = CaptureUiState.Idle
    }

    fun saveLowAccuracyAnyway() {
        val state = _captureState.value as? CaptureUiState.LowAccuracy ?: return
        viewModelScope.launch { persistDraft(state.fix) }
    }

    fun discardLowAccuracy() {
        _captureState.value = CaptureUiState.Idle
    }

    fun retryCapture() = startCapture()

    /** Re-open the naming sheet for an existing pending draft. */
    fun openDraftForNaming(draftId: String) {
        _captureState.value = CaptureUiState.AwaitingName(draftId)
    }

    /** Dismissing the sheet keeps the draft in Room — coordinates never lost. */
    fun dismissNameSheet() {
        if (_captureState.value is CaptureUiState.AwaitingName) {
            _captureState.value = CaptureUiState.Idle
        }
    }

    /**
     * Satellite Pin-Adjust (v3.2.5): move a still-unnamed draft's coordinate
     * to the technician-confirmed map point. Finalized records are immutable
     * — the repository/DAO guard (`WHERE isDraft = 1`) rejects those.
     */
    suspend fun adjustDraftPin(draftId: String, latitude: Double, longitude: Double): Boolean =
        try {
            val moved = repository.adjustDraftPin(draftId, latitude, longitude)
            if (moved) {
                emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.UPDATED)
            }
            moved
        } catch (e: Exception) {
            false
        }

    private suspend fun persistDraft(fix: LocationFix) {
        try {
            // Durable draft FIRST — only then may the name sheet appear.
            val draft = repository.createDraft(fix)
            _captureState.value = CaptureUiState.AwaitingName(draft.id)
        } catch (e: Exception) {
            _captureState.value = CaptureUiState.Failed(CaptureFailure.UNKNOWN)
        }
    }

    /**
     * Save the customer name for a draft. Returns an error message (English,
     * for logging) or null on success. On success the capture state returns
     * to Idle and the lists/markers refresh via Room flows automatically.
     */
    suspend fun completeDraft(
        draftId: String,
        name: String,
        notes: String,
        category: String,
        phone: String = "",
    ): String? = try {
        repository.completeDraft(draftId, name, notes, category, phone)
        _captureState.value = CaptureUiState.Idle
        emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.NAME_SAVED)
        null
    } catch (e: IllegalArgumentException) {
        e.message ?: "Validation failed"
    } catch (e: Exception) {
        emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.ERROR_GENERIC)
        "Could not save the customer name."
    }

    suspend fun updateCustomer(
        id: String,
        name: String,
        notes: String,
        category: String,
        address: String,
        phone: String = "",
    ): String? = try {
        repository.updateDetails(id, name, notes, category, address, phone)
        emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.UPDATED)
        null
    } catch (e: IllegalArgumentException) {
        e.message ?: "Validation failed"
    } catch (e: Exception) {
        emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.ERROR_GENERIC)
        "Could not update the customer."
    }

    fun deleteCustomer(id: String) {
        viewModelScope.launch {
            repository.delete(id)
            emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.DELETED)
        }
    }

    // ---- Optional address lookup (never blocks GPS saving) ----

    /**
     * User-triggered reverse geocode for [customer]. Sends coordinates
     * only, at most one request/second, cached locally. Returns true when
     * an address was found and stored. Callers run this on Dispatchers.IO.
     */
    suspend fun fetchAddress(customer: CustomerLocationEntity): Boolean {
        val address = addressLookup.reverseGeocode(customer.latitude, customer.longitude)
            ?: return false
        repository.updateAddress(customer.id, address)
        emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.UPDATED)
        return true
    }

    // ---- Persisted map camera (MapView restores where the user left it) ----

    fun saveMapCamera(latitude: Double, longitude: Double, zoom: Float) {
        preferences.mapLatitude = latitude
        preferences.mapLongitude = longitude
        preferences.mapZoom = zoom
    }

    fun savedMapCamera(): Triple<Double, Double, Float>? {
        val lat = preferences.mapLatitude ?: return null
        val lng = preferences.mapLongitude ?: return null
        val zoom = preferences.mapZoom ?: return null
        return Triple(lat, lng, zoom)
    }

    // ---- Export / backup ----

    suspend fun recordsInRange(fromMillis: Long, toMillis: Long): List<CustomerLocationEntity> =
        repository.getInRange(fromMillis, toMillis)

    suspend fun countInRange(fromMillis: Long, toMillis: Long): Int =
        repository.countInRange(fromMillis, toMillis)

    suspend fun findDuplicate(name: String, lat: Double, lng: Double, excludeId: String?): CustomerLocationEntity? =
        repository.findDuplicate(name, lat, lng, excludeId)

    /** Callers run this on an IO dispatcher (PBKDF2 is intentionally slow). */
    suspend fun buildBackupJsonAsync(password: String?): String {
        val records = repository.getAllOnce()
        return BackupSerializer.buildBackupJson(records, System.currentTimeMillis(), password)
    }

    fun parseBackup(content: String, password: String?): ParsedBackup =
        BackupSerializer.parse(content, password)

    suspend fun previewImport(parsed: ParsedBackup): ImportPreview {
        val existing = repository.getAllOnce()
        val existingIds = existing.map { it.id }.toSet()
        val existingKeys = existing.map {
            Validation.coordinateKey(it.latitude, it.longitude) to
                Validation.normalizeName(it.name).lowercase()
        }.toSet()
        var willImport = 0
        var duplicates = 0
        for (raw in parsed.locations) {
            val key = Validation.coordinateKey(raw.latitude, raw.longitude) to
                Validation.normalizeName(raw.name).lowercase()
            val duplicate = raw.id in existingIds ||
                (raw.name.isNotBlank() && key in existingKeys)
            if (duplicate) duplicates++ else willImport++
        }
        return ImportPreview(
            willImport = willImport,
            duplicatesSkipped = duplicates,
            invalidSkipped = parsed.skippedInvalid,
            encrypted = parsed.encrypted,
            sourceVersion = parsed.sourceVersion,
        )
    }

    suspend fun importBackup(parsed: ParsedBackup, regenerateIds: Boolean = false): ImportResult {
        val result = repository.importLocations(
            incoming = parsed.locations.map { it.toEntity() },
            regenerateIdsOnDuplicate = regenerateIds,
        )
        emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.IMPORT_DONE)
        return result
    }

    // ---- One-shot UI messages ----

    private val _messages = MutableSharedFlow<com.oneclick.locationfinder.ui.strings.MessageKey>(
        extraBufferCapacity = 4,
    )
    val messages: Flow<com.oneclick.locationfinder.ui.strings.MessageKey> = _messages.asSharedFlow()

    suspend fun emitMessage(key: com.oneclick.locationfinder.ui.strings.MessageKey) {
        _messages.emit(key)
    }

    /** Non-suspending emit for UI callbacks that already run outside a coroutine. */
    fun notifyMessage(key: com.oneclick.locationfinder.ui.strings.MessageKey) {
        _messages.tryEmit(key)
    }
}
