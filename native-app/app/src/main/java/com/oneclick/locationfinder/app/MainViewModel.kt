package com.oneclick.locationfinder.app

import android.app.Application
import android.os.SystemClock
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
import com.oneclick.locationfinder.core.location.IndoorPrecision
import com.oneclick.locationfinder.core.location.LocationFix
import com.oneclick.locationfinder.core.location.LocationProvider
import com.oneclick.locationfinder.core.location.PrecisionFixAverager
import com.oneclick.locationfinder.core.location.WifiScanChecker
import com.oneclick.locationfinder.core.location.WifiScanStatus
import com.oneclick.locationfinder.core.preferences.AppLanguage
import com.oneclick.locationfinder.core.preferences.AppPreferences
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.core.preferences.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

enum class CaptureFailure { NO_FIX, UNKNOWN }

enum class CapturePhase { ACQUIRING_SATELLITES, STABILIZING_PRECISION, LOCKED }

    private const val INDOOR_FALLBACK_DELAY_MS = 3_500L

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
        val elapsedMs: Long = 0L,
        val phase: CapturePhase = CapturePhase.ACQUIRING_SATELLITES,
        val showIndoorFallback: Boolean = false,
    ) : CaptureUiState

    data class LowAccuracy(val fix: LocationFix) : CaptureUiState
    data class AwaitingName(
        val draftId: String,
        val highlightPinAdjust: Boolean = false,
        val showRoofSnapPrompt: Boolean = false,
    ) : CaptureUiState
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
    val customerPhotoStore = app.customerPhotoStore
    private val preferences: AppPreferences = app.preferences
    private val wifiScanChecker = WifiScanChecker(app)

    private val _wifiScanStatus = MutableStateFlow(WifiScanStatus.UNKNOWN)
    val wifiScanStatus: StateFlow<WifiScanStatus> = _wifiScanStatus.asStateFlow()

    private val _currentFix = MutableStateFlow<LocationFix?>(null)
    val currentFix: StateFlow<LocationFix?> = _currentFix.asStateFlow()
    private val roofSnapDrafts = mutableSetOf<String>()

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

    // ---- Map-tab-only low-power GPS blue-dot listener (v3.3.3 thermal fix) ----
    // Home/Saved/Export run ZERO continuous GPS/GNSS listeners. On Map tab only,
    // a gentle BALANCED_POWER_ACCURACY dot runs while visible/resumed.
    // A single one-shot last-known fix is fetched on resume (throttled ≥60s) to
    // drive Home/Saved distance badges — never a 1 Hz stream.

    private val _fastGpsPrewarm = MutableStateFlow(preferences.fastGpsPrewarm)
    val fastGpsPrewarm: StateFlow<Boolean> = _fastGpsPrewarm.asStateFlow()

    private var appResumed = false
    private var mapTabActive = false
    private var lastResumeFixMillis = 0L

    fun setMapTabActive(active: Boolean) {
        mapTabActive = active
        if (active && appResumed) {
            maybeStartMapDot()
        } else {
            locationProvider.stopMapDotListener()
        }
    }

    fun setFastGpsPrewarm(enabled: Boolean) {
        preferences.fastGpsPrewarm = enabled
        _fastGpsPrewarm.value = enabled
        if (!enabled) {
            locationProvider.stopMapDotListener()
        } else if (mapTabActive && appResumed) {
            maybeStartMapDot()
        }
    }

    /** One-shot last-known fix on resume for offline distance badges, throttled to ≥60s. */
    private fun maybeRefreshResumeFix() {
        val now = System.currentTimeMillis()
        if (now - lastResumeFixMillis < 60_000L) return
        lastResumeFixMillis = now
        refreshCurrentFix()
    }

    fun maybeStartMapDot() {
        // Blue dot runs on Map tab when resumed and has permission, independent of fastGpsPrewarm.
        // Home/Saved/Export tabs run ZERO continuous GPS listeners.
        if (!appResumed) return
        if (!mapTabActive) return
        if (!com.oneclick.locationfinder.core.permissions.PermissionUtils.hasAnyLocation(app)) return
        locationProvider.startMapDotListener()
    }

    /** Lifecycle-bound: map dot listener runs ONLY while the Map tab is visible and resumed. */
    fun onAppResumed() {
        appResumed = true
        refreshLocationStatus()
        _wifiScanStatus.value = wifiScanChecker.status()
        maybeRefreshResumeFix()
        maybeStartMapDot()
    }

    fun refreshCurrentFix() {
        viewModelScope.launch(Dispatchers.IO) {
            val fix = locationProvider.lastKnownFix() ?: return@launch
            val age = BestFixSelector.ageMillis(fix, SystemClock.elapsedRealtimeNanos())
            if (age <= BestFixSelector.LAST_RESORT_MAX_AGE_MS) {
                _currentFix.value = fix
            }
        }
    }

    /**
     * One-shot "where am I now" for the Map my-location FAB.
     *
     * v3.3.5: fused-first (`getCurrentLocation(PRIORITY_HIGH_ACCURACY)` →
     * `lastLocation` → platform `LocationManager` caches). The old
     * implementation waited on the raw GPS provider alone, so indoors it
     * always timed out and the FAB showed a generic "Something went wrong"
     * snackbar instead of centering the map.
     */
    suspend fun getCurrentLocation(): LocationFix? = withContext(Dispatchers.IO) {
        locationProvider.singleShotFix(timeoutMs = LocationProvider.SINGLE_SHOT_TIMEOUT_MS)
            ?: locationProvider.lastKnownFix()?.let { candidate ->
                val age = BestFixSelector.ageMillis(
                    candidate,
                    SystemClock.elapsedRealtimeNanos(),
                )
                candidate.takeIf { age <= BestFixSelector.FAST_PATH_MAX_AGE_MS }
            }
    }

    /**
     * Publishes a freshly located fix so the Map blue dot, distance badges
     * and Saved-screen "Nearest" sort all follow the my-location FAB.
     */
    fun publishCurrentFix(fix: LocationFix) {
        _currentFix.value = fix
    }

    fun onAppPaused() {
        appResumed = false
        locationProvider.stopMapDotListener()
        if (_captureState.value is CaptureUiState.Locating) {
            // Cancelling the job cancels capturePrecisionFix's suspension;
            // its `finally { teardownRadios() }` shuts every radio down
            // immediately (v3.3.5 contract).
            captureJob?.cancel()
            captureJob = null
            _captureState.value = CaptureUiState.Idle
            // v3.3.7 audit M-2: an interruption (incoming call, screen off,
            // task switch) must never revert to Idle silently — the worker
            // needs to know the capture stopped and to tap Capture again.
            notifyMessage(com.oneclick.locationfinder.ui.strings.MessageKey.CAPTURE_INTERRUPTED)
        }
    }

    override fun onCleared() {
        locationProvider.stopMapDotListener()
        super.onCleared()
    }

    fun startCapture() {
        if (_captureState.value is CaptureUiState.Locating) return
        captureJob?.cancel()
        locationProvider.stopMapDotListener()
        escapeRequested.set(false)
        captureJob = viewModelScope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            _wifiScanStatus.value = wifiScanChecker.status()
            _captureState.value = CaptureUiState.Locating()
            val elapsedJob = launch {
                while (isActive) {
                    delay(250L)
                    val current = _captureState.value as? CaptureUiState.Locating ?: continue
                    val elapsed = SystemClock.elapsedRealtime() - startedAt
                    val best = current.bestAccuracyMeters
                    _captureState.value = current.copy(
                        elapsedMs = elapsed,
                        showIndoorFallback = elapsed >= INDOOR_FALLBACK_DELAY_MS,
                        // Manual escape only after 8s and only with a valid
                        // fix <= 20m.
                        canUseNow = elapsed >=
                            PrecisionFixAverager.MANUAL_ESCAPE_MIN_ELAPSED_MS &&
                            best != null && best.isFinite() &&
                            best <= PrecisionFixAverager.MANUAL_ESCAPE_MAX_ACCURACY_METERS,
                    )
                }
            }
            val outcome = try {
                locationProvider.capturePrecisionFix(
                    timeoutMs = LocationProvider.PRECISION_TIMEOUT_MS,
                    escapeRequested = { escapeRequested.get() },
                    onProgress = { progress ->
                        if (_captureState.value is CaptureUiState.Locating) {
                            val elapsed = SystemClock.elapsedRealtime() - startedAt
                            val best = progress.bestAccuracyMeters
                            _captureState.value = CaptureUiState.Locating(
                                bestAccuracyMeters = best,
                                satellitesUsed = progress.satellitesUsed,
                                satellitesVisible = progress.satellitesVisible,
                                acceptedSamples = progress.acceptedSamples,
                                targetSamples = progress.targetSamples,
                                // Manual escape only after 8s and only with a
                                // valid fix <= 20m.
                                canUseNow = elapsed >=
                                    PrecisionFixAverager.MANUAL_ESCAPE_MIN_ELAPSED_MS &&
                                    best != null && best.isFinite() &&
                                    best <= PrecisionFixAverager
                                        .MANUAL_ESCAPE_MAX_ACCURACY_METERS,
                                elapsedMs = elapsed,
                                phase = if (best == null) {
                                    CapturePhase.ACQUIRING_SATELLITES
                                } else {
                                    CapturePhase.STABILIZING_PRECISION
                                },
                                showIndoorFallback = elapsed >= INDOOR_FALLBACK_DELAY_MS,
                            )
                        }
                    },
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                com.oneclick.locationfinder.core.location.PrecisionOutcome(null, null)
            }
            elapsedJob.cancel()
            val fix = outcome.fix
            when {
                fix == null ->
                    _captureState.value = CaptureUiState.Failed(CaptureFailure.NO_FIX)
                outcome.kind == com.oneclick.locationfinder.core.location.PrecisionOutcomeKind.AVERAGED ||
                    outcome.kind == com.oneclick.locationfinder.core.location.PrecisionOutcomeKind.SINGLE_GPS -> {
                    _captureState.value = CaptureUiState.Locating(
                        bestAccuracyMeters = fix.accuracyMeters,
                        satellitesUsed = (_captureState.value as? CaptureUiState.Locating)?.satellitesUsed,
                        acceptedSamples = (_captureState.value as? CaptureUiState.Locating)?.acceptedSamples ?: 0,
                        targetSamples = (_captureState.value as? CaptureUiState.Locating)?.targetSamples ?: 3,
                        elapsedMs = SystemClock.elapsedRealtime() - startedAt,
                        phase = CapturePhase.LOCKED,
                    )
                    delay(350L)
                    persistDraft(fix)
                }
                else -> _captureState.value = CaptureUiState.LowAccuracy(fix)
            }
            maybeStartMapDot()
        }
    }

    /** Override is intentionally unavailable until the 12-second indoor fallback. */
    fun useCurrentFixNow() {
        val state = _captureState.value as? CaptureUiState.Locating ?: return
        if (!state.canUseNow) return
        escapeRequested.set(true)
    }

    fun cancelCapture() {
        captureJob?.cancel()
        captureJob = null
        _wifiScanStatus.value = WifiScanStatus.UNKNOWN
        _captureState.value = CaptureUiState.Idle
    }

    fun saveLowAccuracyAnyway() {
        val state = _captureState.value as? CaptureUiState.LowAccuracy ?: return
        val accuracy = state.fix.accuracyMeters
        viewModelScope.launch {
            persistDraft(state.fix, highlightPinAdjust = accuracy != null && accuracy > 15f)
        }
    }

    fun discardLowAccuracy() {
        _captureState.value = CaptureUiState.Idle
    }

    fun retryCapture() {
        captureJob?.cancel()
        captureJob = null
        _captureState.value = CaptureUiState.Idle
        startCapture()
    }

    /** Re-open the naming sheet for an existing pending draft. */
    fun openDraftForNaming(draftId: String) {
        viewModelScope.launch {
            val draft = repository.getById(draftId) ?: return@launch
            if (!draft.isDraft) return@launch
            val showRoofSnapPrompt = roofSnapDrafts.contains(draftId) ||
                IndoorPrecision.shouldOfferRoofSnap(draft.accuracyMeters, null)
            _captureState.value = CaptureUiState.AwaitingName(
                draftId = draftId,
                highlightPinAdjust = showRoofSnapPrompt,
                showRoofSnapPrompt = showRoofSnapPrompt,
            )
        }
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
                roofSnapDrafts -= draftId
                emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.UPDATED)
            }
            moved
        } catch (e: Exception) {
            false
        }

    private suspend fun persistDraft(fix: LocationFix, highlightPinAdjust: Boolean = false) {
        try {
            val showRoofSnapPrompt = IndoorPrecision.shouldOfferRoofSnap(
                accuracyMeters = fix.accuracyMeters,
                cn0DbHz = fix.cn0DbHz,
            )
            val draft = repository.createDraft(fix)
            if (showRoofSnapPrompt) roofSnapDrafts += draft.id
            _currentFix.value = fix
            _captureState.value = CaptureUiState.AwaitingName(
                draftId = draft.id,
                highlightPinAdjust = highlightPinAdjust || showRoofSnapPrompt,
                showRoofSnapPrompt = showRoofSnapPrompt,
            )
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
        customerCode: String = "",
        floorFlat: String = "",
        boxInfo: String = "",
        photoPath: String? = null,
    ): String? = try {
        repository.completeDraft(
            id = draftId,
            name = name,
            notes = notes,
            category = category,
            phone = phone,
            customerCode = customerCode,
            floorFlat = floorFlat,
            boxInfo = boxInfo,
            photoPath = photoPath,
        )
        roofSnapDrafts -= draftId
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
        customerCode: String = "",
        floorFlat: String = "",
        boxInfo: String = "",
        photoPath: String? = null,
    ): String? = try {
        repository.updateDetails(
            id = id,
            name = name,
            notes = notes,
            category = category,
            address = address,
            phone = phone,
            customerCode = customerCode,
            floorFlat = floorFlat,
            boxInfo = boxInfo,
            photoPath = photoPath,
        )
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
            try {
                repository.delete(id)
                emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.DELETED)
            } catch (e: Exception) {
                emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.ERROR_GENERIC)
            }
        }
    }

    suspend fun saveCustomerPhoto(id: String, source: android.net.Uri): String? {
        var storedPath: String? = null
        return try {
            val path = customerPhotoStore.store(source)
            storedPath = path
            val updated = repository.updatePhoto(id, path)
            if (updated == null) {
                cleanupStoredPhoto(storedPath)
                null
            } else {
                updated.photoPath
            }
        } catch (e: CancellationException) {
            cleanupStoredPhoto(storedPath)
            throw e
        } catch (e: Exception) {
            cleanupStoredPhoto(storedPath)
            emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.ERROR_GENERIC)
            null
        }
    }

    suspend fun stageCustomerPhoto(source: android.net.Uri): String? = try {
        customerPhotoStore.store(source)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.ERROR_GENERIC)
        null
    }

    fun discardStagedCustomerPhoto(path: String) {
        if (path.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            customerPhotoStore.delete(path)
        }
    }

    suspend fun removeCustomerPhoto(id: String): Boolean = try {
        repository.updatePhoto(id, "") != null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.ERROR_GENERIC)
        false
    }

    private suspend fun cleanupStoredPhoto(path: String?) {
        if (path.isNullOrBlank()) return
        withContext(NonCancellable) {
            customerPhotoStore.delete(path)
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

    // ---- "Show on map" navigation handoff (cross-tab pin isolation) ----
    // Set by a customer card, consumed exactly once by MapScreen so the
    // center+select does not stick across future tab switches.
    private val _pendingMapCustomer = MutableStateFlow<CustomerLocationEntity?>(null)
    val pendingMapCustomer: StateFlow<CustomerLocationEntity?> = _pendingMapCustomer.asStateFlow()

    fun setPendingMapCustomer(customer: CustomerLocationEntity) {
        _pendingMapCustomer.value = customer
    }

    fun consumePendingMapCustomer(): CustomerLocationEntity? {
        val customer = _pendingMapCustomer.value ?: return null
        _pendingMapCustomer.value = null
        return customer
    }

    // ---- Export / backup ----

    suspend fun recordsInRange(fromMillis: Long, toMillis: Long): List<CustomerLocationEntity> =
        repository.getInRange(fromMillis, toMillis)

    suspend fun countInRange(fromMillis: Long, toMillis: Long): Int =
        repository.countInRange(fromMillis, toMillis)

    suspend fun findDuplicate(name: String, lat: Double, lng: Double, customerCode: String = "", excludeId: String?): CustomerLocationEntity? =
        repository.findDuplicate(name, lat, lng, customerCode, excludeId)

    /** Callers run this on an IO dispatcher (PBKDF2 is intentionally slow). */
    suspend fun buildBackupJsonAsync(password: String?): String {
        val records = repository.getAllOnce()
        return BackupSerializer.buildBackupJson(records, System.currentTimeMillis(), password)
    }

    fun parseBackup(content: String, password: String?): ParsedBackup =
        BackupSerializer.parse(content, password)

    suspend fun previewImport(parsed: ParsedBackup): ImportPreview {
        val existing = repository.getAllOnce()
        val existingIds = existing.map { it.id }.toMutableSet()
        val existingKeys = existing.mapNotNull {
            Validation.customerIdentityKey(it.latitude, it.longitude, it.customerCode, it.name)
        }.toMutableSet()
        var willImport = 0
        var duplicates = 0
        for (raw in parsed.locations) {
            val key = Validation.customerIdentityKey(
                raw.latitude,
                raw.longitude,
                raw.customerCode,
                raw.name,
            )
            val duplicate = raw.id in existingIds || (key != null && key in existingKeys)
            if (duplicate) {
                duplicates++
            } else {
                willImport++
                existingIds += raw.id
                if (key != null) existingKeys += key
            }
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
