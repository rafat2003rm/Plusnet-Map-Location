package com.oneclick.locationfinder.app

import android.app.Application
import android.content.IntentSender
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
import com.oneclick.locationfinder.core.location.AccuracyTierPolicy
import com.oneclick.locationfinder.core.location.BestFixSelector
import com.oneclick.locationfinder.core.location.DirectCapturePolicy
import com.oneclick.locationfinder.core.location.DraftRefinementPolicy
import com.oneclick.locationfinder.core.location.LiveCapturePolicy
import com.oneclick.locationfinder.core.location.LocationFix
import com.oneclick.locationfinder.core.location.LocationProvider
import com.oneclick.locationfinder.core.location.ManualPlacementPolicy
import com.oneclick.locationfinder.core.location.PinpointEstimate
import com.oneclick.locationfinder.core.location.WifiScanChecker
import com.oneclick.locationfinder.core.location.WifiScanStatus
import com.oneclick.locationfinder.core.preferences.AppLanguage
import com.oneclick.locationfinder.core.preferences.AppPreferences
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.core.preferences.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class CaptureFailure { NO_FIX, UNKNOWN, PERMISSION_DENIED, LOCATION_OFF }

/**
 * Capture state machine — the heart of the one-tap workflow (v3.3.10
 * foreground hot-lock direct capture):
 *
 * Idle → (Capture tap) Path A: the hot-lock buffer already holds a fresh
 *        pinpoint (<= 6 s, <= 8.5 m) ⇒ the weighted coordinate is persisted
 *        instantly and the PPPoE Naming & Review Sheet opens with ZERO
 *        spinner and ZERO map animation (< 0.2 s).
 *      → Path B: still warming ⇒ a compact, calm, NON-ANIMATED locking card
 *        ("Locking pinpoint location… ±13 m → ±6.2 m") while the hot-lock
 *        stream keeps tightening; it locks the instant accuracy reaches
 *        <= 8.5 m or two fresh fixes converge within <= 5 m, and at the 5 s
 *        cap persists the best available fix (buffer estimate or the
 *        immediate-fix cascade) instead of ever failing while a fix exists.
 *      → AwaitingName (+ silent bounded draft refinement from the hot-lock
 *        buffer while the PPPoE form is open)
 *      → Failed only for denied permission / Location OFF (plus the honest
 *        NO_FIX last resort when the device produced ZERO fixes by the hard
 *        cap — coordinates are never fabricated).
 *
 * The draft insert happens inside [persistDraft] BEFORE the state becomes
 * AwaitingName, so the PPPoE sheet can never race ahead of durability.
 */
sealed interface CaptureUiState {
    data object Idle : CaptureUiState

    /**
     * Path B bounded precision-tighten card (v3.3.10): deliberately plain —
     * no map, no fly-in animation, no spinner storm. `startAccuracyMeters`
     * is the accuracy when Capture was tapped; `currentAccuracyMeters`
     * tracks the tightening estimate live (`±start → ±current`).
     */
    data class Locking(
        val startAccuracyMeters: Float? = null,
        val currentAccuracyMeters: Float? = null,
    ) : CaptureUiState

    data class AwaitingName(
        val draftId: String,
        val highlightPinAdjust: Boolean = false,
        val showRoofSnapPrompt: Boolean = false,
    ) : CaptureUiState
    data class Failed(val reason: CaptureFailure) : CaptureUiState
}

/**
 * v3.3.8 header status pill state for live draft refinement while the
 * PPPoE form is open. `currentAccuracyMeters` always reflects the last fix
 * accepted and persisted to the draft row.
 */
data class DraftRefinementUi(
    val draftId: String,
    val startingAccuracyMeters: Float? = null,
    val currentAccuracyMeters: Float? = null,
    val locked: Boolean = false,
)

/**
 * v3.3.10 Home GPS status pill state derived from the foreground hot-lock
 * buffer: `ready` is true only for a fresh (<= 6 s) converged estimate at
 * or below 8.5 m ([DirectCapturePolicy.isFreshPinpoint]); `satellitesUsed`
 * is the latest honest GNSS used-in-fix count (null before any telemetry).
 */
data class PinpointUi(
    val accuracyMeters: Float?,
    val satellitesUsed: Int?,
    val ready: Boolean,
)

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

    /**
     * v3.3.10 latest converged hot-lock estimate as UI state (null while the
     * buffer has no fresh sample). Drives the Home status pill; the capture
     * Path A/B decision and the refinement loop read the buffer directly.
     */
    private val _pinpoint = MutableStateFlow<PinpointUi?>(null)
    val pinpoint: StateFlow<PinpointUi?> = _pinpoint.asStateFlow()

    /** True while the foreground hot-lock engine owns the GPS radios. */
    private val _hotLockRunning = MutableStateFlow(false)
    val hotLockRunning: StateFlow<Boolean> = _hotLockRunning.asStateFlow()
    private var hotLockEngineActive = false

    /**
     * v3.3.11 live fused heading (0f..360f) for the Map blue-dot compass
     * beam. Delegates to the provider's foreground-only motion monitor;
     * null whenever the hot-lock engine is stopped (ON_PAUSE / tab exit /
     * clear) or the phone has no rotation-vector sensor.
     */
    val headingDegrees: StateFlow<Float?> = locationProvider.headingDegrees

    // v3.3.8: one-shot SettingsClient resolution (Play-Services-safe). The UI
    // launches the dialog if present; declining never blocks capture.
    private val _locationSettingsResolution = MutableSharedFlow<IntentSender>(extraBufferCapacity = 1)
    val locationSettingsResolutionRequests: Flow<IntentSender> =
        _locationSettingsResolution.asSharedFlow()

    private val _draftRefinement = MutableStateFlow<DraftRefinementUi?>(null)
    val draftRefinement: StateFlow<DraftRefinementUi?> = _draftRefinement.asStateFlow()

    private var refinementJob: Job? = null
    private var refinementGeneration = 0L
    private var activeRefinementDraftId: String? = null

    /**
     * v3.3.8: true the moment Adjust Pin is opened for the active draft (or
     * the pin is moved). Live refinement stops immediately and never restarts
     * for this draft once manually adjusted.
     */
    private var draftPinManuallyAdjusted = false
    private val manuallyAdjustedDrafts = mutableSetOf<String>()

    // ---- Foreground GPS lifecycle (v3.3.10 hot-lock + v3.3.3 map dot) ----
    // The continuous hot-lock engine (owner-approved) runs ONLY while the app
    // is resumed on Home/Map with location permission: ON_RESUME starts it,
    // ON_PAUSE / leaving Home/Map / onCleared stops it 100% immediately —
    // zero background GPS, ever, and no WorkManager location polling.
    // The Map tab additionally runs the gentle BALANCED_POWER_ACCURACY blue
    // dot; Saved/Export run no continuous listeners at all.

    private val _fastGpsPrewarm = MutableStateFlow(preferences.fastGpsPrewarm)
    val fastGpsPrewarm: StateFlow<Boolean> = _fastGpsPrewarm.asStateFlow()

    private var appResumed = false
    private var mapTabActive = false
    private var homeTabActive = false
    private var lastResumeFixMillis = 0L

    /**
     * Atomically record the visible Home/Map tabs so a Home ↔ Map switch
     * never transiently reads as "no hot-lock tab" and kills the engine;
     * Saved/Export/detail routes stop it immediately.
     */
    fun setActiveTabs(homeActive: Boolean, mapActive: Boolean) {
        homeTabActive = homeActive
        mapTabActive = mapActive
        if (mapActive && appResumed) {
            maybeStartMapDot()
        } else {
            locationProvider.stopMapDotListener()
        }
        syncHotLockEngine()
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

    /**
     * v3.3.10 foreground hot-lock engine sync: runs ONLY while resumed on
     * Home/Map with location permission. Starting is idempotent (the provider
     * re-arms the observer callback); stopping tears down fused + hardware
     * GPS + GnssStatus together, the instant pause/route-change/clear lands.
     */
    private fun syncHotLockEngine() {
        val shouldRun = appResumed &&
            (homeTabActive || mapTabActive) &&
            com.oneclick.locationfinder.core.permissions.PermissionUtils.hasAnyLocation(app)
        if (shouldRun) {
            if (!hotLockEngineActive) {
                hotLockEngineActive = true
                _hotLockRunning.value = true
                locationProvider.startHotLockEngine { estimate -> onHotLockEstimate(estimate) }
            }
        } else {
            stopHotLockEngine()
        }
    }

    /** Idempotent full radio teardown — the zero-background guarantee. */
    private fun stopHotLockEngine() {
        if (!hotLockEngineActive) return
        hotLockEngineActive = false
        _hotLockRunning.value = false
        locationProvider.stopHotLockEngine()
        _pinpoint.value = null
    }

    private fun onHotLockEstimate(estimate: PinpointEstimate?) {
        _pinpoint.value = estimate?.let { est ->
            val now = SystemClock.elapsedRealtimeNanos()
            val ageMs = BestFixSelector.ageMillis(est.fix, now)
            PinpointUi(
                accuracyMeters = est.accuracyMeters.takeIf { it.isFinite() && it > 0f },
                satellitesUsed = est.satellitesUsed,
                ready = DirectCapturePolicy.isFreshPinpoint(est, ageMs),
            )
        }
    }

    /** Lifecycle-bound: hot-lock engine + map dot run while resumed; refinement pauses. */
    fun onAppResumed() {
        appResumed = true
        refreshLocationStatus()
        _wifiScanStatus.value = wifiScanChecker.status()
        maybeRefreshResumeFix()
        maybeStartMapDot()
        syncHotLockEngine()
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
        // HARD SAFETY RULE (v3.3.10): the instant the app is backgrounded,
        // minimized or closed, 100% of GPS/GNSS listeners shut down — the
        // hot-lock engine teardown is the very first action here.
        stopHotLockEngine()
        onPauseRefinement()
        if (_captureState.value is CaptureUiState.Locking) {
            // No capture survives ON_PAUSE, ever (v3.3.7 audit M-2): an
            // interruption must never revert to Idle silently — the worker
            // needs to know the capture stopped and to tap Capture again.
            captureJob?.cancel()
            captureJob = null
            _captureState.value = CaptureUiState.Idle
            notifyMessage(com.oneclick.locationfinder.ui.strings.MessageKey.CAPTURE_INTERRUPTED)
        }
    }

    override fun onCleared() {
        locationProvider.stopMapDotListener()
        stopHotLockEngine()
        stopDraftRefinementAndClearPill()
        super.onCleared()
    }

    /**
     * v3.3.10 direct 1-tap pinpoint capture — NO full-screen map fly-in.
     *
     * After the permission / Location-ON gates (and the non-blocking
     * `SettingsClient.checkLocationSettings`):
     *  - Path A (instant hot-lock, < 0.2 s): the [RollingPinpointBuffer]
     *    already holds a fresh pinpoint (age <= 6 s, accuracy <= 8.5 m) ⇒
     *    persist the weighted coordinate as a draft (`gpsSource =
     *    "fused_gps"`) and open the PPPoE Naming & Review Sheet directly —
     *    zero spinner, zero map animation.
     *  - Path B (bounded tighten, max 5 s): show the calm non-animated
     *    locking card while the hot-lock stream keeps improving; lock the
     *    instant accuracy <= 8.5 m or two fresh fixes converge <= 5 m; at
     *    the 5 s cap persist the BEST available fix (buffer estimate, else
     *    the immediate-fix cascade) — never a "No GPS fix found" dead-end
     *    while any valid fix exists. If the device produced ZERO fixes at
     *    all, keep waiting calmly up to [NO_FIX_HARD_CAP_MS] and only then
     *    offer the honest retry prompt (coordinates are never fabricated).
     */
    fun startCapture() {
        if (_captureState.value is CaptureUiState.Locking || captureJob?.isActive == true) return
        captureJob?.cancel()
        captureJob = null
        requestLocationSettingsResolution()
        refreshLocationStatus()
        if (!_hasLocationPermission.value) {
            _captureState.value = CaptureUiState.Failed(CaptureFailure.PERMISSION_DENIED)
            return
        }
        if (!_isLocationEnabled.value) {
            _captureState.value = CaptureUiState.Failed(CaptureFailure.LOCATION_OFF)
            return
        }
        _wifiScanStatus.value = wifiScanChecker.status()
        // Make sure the engine is running even if the user reached Capture
        // through an unusual path (it normally already warms on Home/Map).
        syncHotLockEngine()
        val now = SystemClock.elapsedRealtimeNanos()
        val estimate = locationProvider.pinpointEstimate(now)
        // Path A — instant hot-lock: fresh converged pinpoint, zero spinner.
        if (estimate != null) {
            val ageMs = BestFixSelector.ageMillis(estimate.fix, now)
            if (DirectCapturePolicy.isFreshPinpoint(estimate, ageMs)) {
                lockDirectCapture(estimate.fix)
                return
            }
        }
        // Path B — bounded precision tighten with the calm locking card.
        val startAccuracy = estimate?.accuracyMeters?.takeIf { it.isFinite() && it > 0f }
        _captureState.value = CaptureUiState.Locking(
            startAccuracyMeters = startAccuracy,
            currentAccuracyMeters = startAccuracy,
        )
        captureJob = viewModelScope.launch { runTightenCapture() }
    }

    /**
     * Path B loop: polls the hot-lock buffer every 250 ms (no extra radios —
     * the engine already streams fused + hardware GPS at up to 2 Hz) and
     * locks per [DirectCapturePolicy]: pinpoint-ready (<= 8.5 m, fresh
     * <= 6 s), two converged fixes (<= 5 m spread), or the 5 s best-available
     * cap. A zero-fix device waits calmly until [NO_FIX_HARD_CAP_MS].
     */
    private suspend fun CoroutineScope.runTightenCapture() {
        val startedAt = SystemClock.elapsedRealtime()
        while (isActive) {
            val elapsedMs = SystemClock.elapsedRealtime() - startedAt
            val now = SystemClock.elapsedRealtimeNanos()
            val estimate = locationProvider.pinpointEstimate(now)
            val accuracy = estimate?.accuracyMeters?.takeIf { it.isFinite() && it > 0f }
            publishLockingAccuracy(accuracy)
            if (estimate != null) {
                val ageMs = BestFixSelector.ageMillis(estimate.fix, now)
                val convergedPair = locationProvider.pinpointBuffer.hasConvergedPair(
                    now,
                    DirectCapturePolicy.CONVERGED_PAIR_MAX_METERS,
                )
                if (DirectCapturePolicy.shouldLock(estimate, ageMs, convergedPair, elapsedMs)) {
                    lockDirectCapture(estimate.fix)
                    return
                }
            } else if (elapsedMs >= DirectCapturePolicy.MAX_TIGHTEN_MS) {
                // 5 s cap with an EMPTY buffer: try the immediate-fix cascade
                // once (memory / fused last / fused current / platform
                // last-known). Any valid fix found here is persisted — the
                // "No GPS fix found" dead-end stays dead.
                val cascade = try {
                    withTimeoutOrNull(CASCADE_TIMEOUT_MS) {
                        locationProvider.getImmediateBestFix()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (cascade != null) {
                    lockDirectCapture(cascade)
                    return
                }
                if (elapsedMs >= NO_FIX_HARD_CAP_MS) {
                    // Honest last resort: permission ON, Location ON, yet the
                    // device produced ZERO fixes for the whole window. Never
                    // fabricate a coordinate — offer Retry instead.
                    _captureState.value = CaptureUiState.Failed(CaptureFailure.NO_FIX)
                    return
                }
            }
            delay(TIGHTEN_POLL_MS)
        }
    }

    /** Publishes the live `±start → ±current` line of the locking card. */
    private fun publishLockingAccuracy(accuracy: Float?) {
        val current = _captureState.value as? CaptureUiState.Locking ?: return
        if (current.currentAccuracyMeters == accuracy) return
        _captureState.value = current.copy(currentAccuracyMeters = accuracy)
    }

    /**
     * Persists the locked pinpoint as a draft (`gpsSource = "fused_gps"`,
     * weighted coordinate + honest refined accuracy) and opens the PPPoE
     * Naming & Review Sheet. Silent tightening continues inside the sheet
     * via [startDraftRefinement] while accuracy is missing or > 6 m.
     */
    private fun lockDirectCapture(fix: LocationFix) {
        captureJob?.cancel()
        captureJob = null
        val pinpointFix = fix.copy(source = LiveCapturePolicy.SOURCE_FUSED_GPS)
        captureJob = viewModelScope.launch {
            persistDraft(pinpointFix, startRefinement = true)
            maybeStartMapDot()
        }
    }

    private fun requestLocationSettingsResolution() {
        viewModelScope.launch {
            try {
                val sender = locationProvider.locationSettingsResolution()
                if (sender != null) {
                    _locationSettingsResolution.tryEmit(sender)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Play Services unavailable / check failed: never block capture.
            }
        }
    }

    fun cancelCapture() {
        captureJob?.cancel()
        captureJob = null
        stopDraftRefinementAndClearPill()
        _wifiScanStatus.value = WifiScanStatus.UNKNOWN
        _captureState.value = CaptureUiState.Idle
        maybeStartMapDot()
    }

    fun retryCapture() {
        captureJob?.cancel()
        captureJob = null
        stopDraftRefinementAndClearPill()
        _captureState.value = CaptureUiState.Idle
        startCapture()
    }

    /** Re-open the naming sheet for an existing pending draft. */
    fun openDraftForNaming(draftId: String) {
        viewModelScope.launch {
            val draft = repository.getById(draftId) ?: return@launch
            if (!draft.isDraft) return@launch
            stopDraftRefinementAndClearPill()
            // v3.3.13: a manually placed draft (pasted link/coords, CSV
            // import, manual pin) is never nagged to roof-snap its own
            // placement — null-accuracy pasted coords would otherwise read
            // as INDOOR_DRIFT and light the highlight.
            val needsPinpoint = !ManualPlacementPolicy.isManualSource(draft.gpsSource) &&
                AccuracyTierPolicy.shouldHighlightRoofSnap(draft.accuracyMeters)
            _captureState.value = CaptureUiState.AwaitingName(
                draftId = draftId,
                highlightPinAdjust = needsPinpoint,
                showRoofSnapPrompt = needsPinpoint,
            )
            startDraftRefinement(draft)
        }
    }

    /** Dismissing the sheet keeps the draft in Room — coordinates never lost. */
    fun dismissNameSheet() {
        stopDraftRefinementAndClearPill()
        if (_captureState.value is CaptureUiState.AwaitingName) {
            _captureState.value = CaptureUiState.Idle
        }
        maybeStartMapDot()
    }

    /**
     * v3.3.8: stop live refinement the instant the worker taps Save (also
     * called from the form before duplicate checks so typing latency never
     * races a late fix into the draft).
     */
    fun stopRefinementOnSave() {
        stopDraftRefinementAndClearPill()
    }

    /**
     * v3.3.8: opening Adjust Pin on the Satellite Map marks the draft as
     * manually adjusted and stops live refinement immediately.
     */
    fun beginManualPinAdjust(draftId: String) {
        draftPinManuallyAdjusted = true
        manuallyAdjustedDrafts += draftId
        stopDraftRefinementAndClearPill()
    }

    /**
     * Satellite Pin-Adjust (v3.2.5): move a still-unnamed draft's coordinate
     * to the technician-confirmed map point. Finalized records are immutable
     * — the repository/DAO guard (`WHERE isDraft = 1`) rejects those.
     */
    suspend fun adjustDraftPin(draftId: String, latitude: Double, longitude: Double): Boolean =
        try {
            beginManualPinAdjust(draftId)
            val moved = repository.adjustDraftPin(draftId, latitude, longitude)
            if (moved) {
                roofSnapDrafts -= draftId
                emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.UPDATED)
            }
            moved
        } catch (e: Exception) {
            false
        }

    private suspend fun persistDraft(
        fix: LocationFix,
        highlightPinAdjust: Boolean = false,
        startRefinement: Boolean = false,
    ) {
        try {
            // A manual pin (v3.3.9) / pasted coordinate (v3.3.13) is already
            // exactly where the technician put it — never nag them to
            // roof-snap their own placement.
            val showRoofSnapPrompt =
                !ManualPlacementPolicy.isManualSource(fix.source) &&
                    AccuracyTierPolicy.shouldHighlightRoofSnap(fix.accuracyMeters)
            val draft = repository.createDraft(fix)
            if (showRoofSnapPrompt) roofSnapDrafts += draft.id
            _currentFix.value = fix
            _captureState.value = CaptureUiState.AwaitingName(
                draftId = draft.id,
                highlightPinAdjust = highlightPinAdjust || showRoofSnapPrompt,
                showRoofSnapPrompt = showRoofSnapPrompt,
            )
            if (startRefinement) startDraftRefinement(draft)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _captureState.value = CaptureUiState.Failed(CaptureFailure.UNKNOWN)
        }
    }

    /**
     * v3.3.10 silent draft tightening while the PPPoE Review Sheet is open.
     *
     * Consumes the foreground hot-lock pinpoint buffer (the engine keeps the
     * radios warm on Home/Map); only a draft re-opened from Saved/Export —
     * where the engine is not running — starts the bounded 12 s refinement
     * stream, whose fixes are offered to the same buffer. Accepts only
     * strictly better fixes (`newAccuracy < current - 0.5 m`), persists
     * latitude/longitude/accuracy with a `WHERE isDraft = 1` guard, and
     * stops immediately on manual pin adjust, Save/close, ON_PAUSE,
     * accuracy <= 5.5 m, or the 12 s cap. `manual_pin`/`pin_adjusted`
     * drafts are never touched; finalized coordinates stay immutable.
     */
    private fun startDraftRefinement(draft: CustomerLocationEntity) {
        stopDraftRefinementAndClearPill()
        activeRefinementDraftId = draft.id
        // v3.3.13: one pure rule for "placed by a human" — manual pin,
        // pin-adjust, pasted link/coords and CSV-import coordinates are
        // NEVER silently overwritten by live GPS refinement.
        val pinnedManually = ManualPlacementPolicy.isManualSource(draft.gpsSource)
        if (pinnedManually) manuallyAdjustedDrafts += draft.id
        draftPinManuallyAdjusted = manuallyAdjustedDrafts.contains(draft.id) || pinnedManually
        val initialAccuracy = draft.accuracyMeters

        if (draftPinManuallyAdjusted) {
            _draftRefinement.value = null
            return
        }
        if (!DraftRefinementPolicy.shouldStart(initialAccuracy)) {
            _draftRefinement.value = if (
                initialAccuracy != null && initialAccuracy.isFinite() &&
                DraftRefinementPolicy.shouldDisplayLocked(initialAccuracy, capReached = false)
            ) {
                DraftRefinementUi(
                    draftId = draft.id,
                    startingAccuracyMeters = initialAccuracy,
                    currentAccuracyMeters = initialAccuracy,
                    locked = true,
                )
            } else {
                null
            }
            return
        }

        _draftRefinement.value = DraftRefinementUi(
            draftId = draft.id,
            startingAccuracyMeters = initialAccuracy,
            currentAccuracyMeters = initialAccuracy,
            locked = DraftRefinementPolicy.shouldDisplayLocked(initialAccuracy, capReached = false),
        )
        // Transport: the hot-lock engine is the pinpoint source while it
        // runs; re-opened drafts get the bounded extra stream (its fixes are
        // offered to the same buffer by the provider).
        if (!hotLockEngineActive) {
            locationProvider.startLiveRefinement {}
        }
        val generation = ++refinementGeneration
        refinementJob = viewModelScope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            while (isActive) {
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                val currentUi = _draftRefinement.value
                if (currentUi == null || currentUi.draftId != draft.id) break
                if (DraftRefinementPolicy.shouldStop(
                        elapsedMs = elapsed,
                        accuracyMeters = currentUi.currentAccuracyMeters,
                        manuallyAdjusted = draftPinManuallyAdjusted,
                        savedOrClosed = _captureState.value !is CaptureUiState.AwaitingName,
                        paused = !appResumed,
                    )
                ) {
                    val capReached = elapsed >= DraftRefinementPolicy.STREAM_DURATION_MS
                    endRefinementFromLoop(draft.id, capReached = capReached)
                    break
                }
                delay(REFINEMENT_POLL_MS)
                if (!isActive) break
                if (generation != refinementGeneration ||
                    activeRefinementDraftId != draft.id ||
                    draftPinManuallyAdjusted ||
                    _captureState.value !is CaptureUiState.AwaitingName ||
                    !appResumed
                ) {
                    break
                }
                val now = SystemClock.elapsedRealtimeNanos()
                val estimate = locationProvider.pinpointEstimate(now) ?: continue
                val newAccuracy = estimate.accuracyMeters
                    .takeIf { it.isFinite() && it > 0f }
                    ?: continue
                val before = _draftRefinement.value ?: break
                if (before.draftId != draft.id) break
                if (!DraftRefinementPolicy.shouldAccept(
                        newAccuracy,
                        before.currentAccuracyMeters,
                    )
                ) {
                    continue
                }
                val saved = try {
                    withContext(Dispatchers.IO) {
                        repository.refineDraftCoordinates(draft.id, estimate.fix)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                if (!saved) continue
                if (generation != refinementGeneration ||
                    activeRefinementDraftId != draft.id ||
                    draftPinManuallyAdjusted ||
                    _captureState.value !is CaptureUiState.AwaitingName ||
                    !appResumed
                ) {
                    break
                }
                val after = _draftRefinement.value ?: break
                if (after.draftId != draft.id) break
                if (!DraftRefinementPolicy.shouldAccept(
                        newAccuracy,
                        after.currentAccuracyMeters,
                    )
                ) {
                    continue
                }
                _currentFix.value = estimate.fix
                val lockedNow = DraftRefinementPolicy.shouldDisplayLocked(
                    newAccuracy,
                    capReached = false,
                )
                _draftRefinement.value = after.copy(
                    currentAccuracyMeters = newAccuracy,
                    locked = after.locked || lockedNow,
                )
                if (DraftRefinementPolicy.isStopAccuracy(newAccuracy)) {
                    endRefinementFromLoop(draft.id, capReached = false)
                    break
                }
            }
        }
    }

    private fun stopRefinementTransport() {
        refinementGeneration++
        val job = refinementJob
        refinementJob = null
        job?.cancel()
        locationProvider.stopLiveRefinement()
        activeRefinementDraftId = null
    }

    private fun stopDraftRefinementAndClearPill() {
        stopRefinementTransport()
        _draftRefinement.value = null
    }

    private fun onPauseRefinement() {
        val before = _draftRefinement.value
        stopRefinementTransport()
        _draftRefinement.value = when {
            before == null -> null
            before.locked ||
                DraftRefinementPolicy.shouldDisplayLocked(
                    before.currentAccuracyMeters,
                    capReached = false,
                ) -> before.copy(locked = true)
            else -> null
        }
    }

    private fun endRefinementFromLoop(draftId: String, capReached: Boolean) {
        refinementGeneration++
        refinementJob = null
        locationProvider.stopLiveRefinement()
        if (activeRefinementDraftId == draftId) activeRefinementDraftId = null
        val ui = _draftRefinement.value
        if (ui == null || ui.draftId != draftId) return
        val accuracy = ui.currentAccuracyMeters
        val locked = DraftRefinementPolicy.shouldDisplayLocked(accuracy, capReached) ||
            DraftRefinementPolicy.isStopAccuracy(accuracy)
        _draftRefinement.value = if (locked) ui.copy(locked = true) else null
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
    ): String? {
        // v3.3.8: stop live refinement immediately on Save — finalized rows
        // are immutable and no late fix may touch this draft.
        stopDraftRefinementAndClearPill()
        return try {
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
            manuallyAdjustedDrafts -= draftId
            draftPinManuallyAdjusted = false
            _captureState.value = CaptureUiState.Idle
            emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.NAME_SAVED)
            null
        } catch (e: IllegalArgumentException) {
            e.message ?: "Validation failed"
        } catch (e: Exception) {
            emitMessage(com.oneclick.locationfinder.ui.strings.MessageKey.ERROR_GENERIC)
            "Could not save the customer name."
        }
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

    // ---- v3.3.13 paste-by-link / share-to-app ----

    /**
     * Shared text from the Android share sheet (`ACTION_SEND` +
     * `text/plain`), consumed exactly once by [com.oneclick.locationfinder.ui.AppRoot]
     * so screen rotation or a re-delivered intent never re-triggers the
     * Paste sheet. MainActivity clears `EXTRA_TEXT` after reading it.
     */
    private val _pendingSharedText = MutableStateFlow<String?>(null)
    val pendingSharedText: StateFlow<String?> = _pendingSharedText.asStateFlow()

    fun onSharedTextReceived(text: String) {
        if (text.isNotBlank()) _pendingSharedText.value = text
    }

    fun consumePendingSharedText(): String? {
        val text = _pendingSharedText.value ?: return null
        _pendingSharedText.value = null
        return text
    }

    /**
     * Persists a technician-pasted coordinate (from a Google Maps link or a
     * raw `lat, lng` pair) as a durable draft: `gpsSource = pasted_link` /
     * `pasted_coords`, `accuracyMeters = null`, and — via
     * [ManualPlacementPolicy] — marked manually placed so live GPS
     * refinement NEVER overwrites it and no roof-snap nag appears for the
     * technician's own placement. The draft survives sheet dismissal /
     * crash / restart (draft-first contract); the PPPoE Naming & Review
     * Sheet opens through the normal [CaptureUiState.AwaitingName] state.
     */
    fun savePastedLocation(latitude: Double, longitude: Double, fromLink: Boolean) {
        viewModelScope.launch {
            try {
                Validation.requireValidCoordinate(latitude, longitude)
                val fix = LocationFix(
                    latitude = latitude,
                    longitude = longitude,
                    accuracyMeters = null,
                    source = if (fromLink) {
                        ManualPlacementPolicy.SOURCE_PASTED_LINK
                    } else {
                        ManualPlacementPolicy.SOURCE_PASTED_COORDS
                    },
                    fixTimeMillis = System.currentTimeMillis(),
                    elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos(),
                )
                val draft = repository.createDraft(fix)
                _captureState.value = CaptureUiState.AwaitingName(draftId = draft.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _captureState.value = CaptureUiState.Failed(CaptureFailure.UNKNOWN)
            }
        }
    }

    // ---- v3.3.13 zero-server team sync: smart merge ----

    /** Preview/applied counts of one smart-merge import. */
    data class MergePreview(val inserted: Int, val merged: Int, val unchanged: Int)

    /** Read-only preview (`X new · Y merged/updated · Z unchanged`); no writes. */
    suspend fun previewSmartMerge(
        incoming: List<CustomerLocationEntity>,
    ): MergePreview = withContext(Dispatchers.IO) {
        val plan = repository.previewSmartMerge(incoming)
        MergePreview(plan.inserted, plan.merged, plan.unchanged)
    }

    /** Applies the smart merge in ONE Room transaction; returns actual counts. */
    suspend fun applySmartMerge(
        incoming: List<CustomerLocationEntity>,
    ): MergePreview = withContext(Dispatchers.IO) {
        val result = repository.smartMerge(incoming)
        MergePreview(result.inserted, result.merged, result.unchanged)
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

    /**
     * v3.3.12 audit STB-6: chronological slice bounded to [limit] rows for
     * the Export preview — the full-range list is never loaded just to show
     * a few lines.
     */
    suspend fun recordsInRangePreview(
        fromMillis: Long,
        toMillis: Long,
        limit: Int,
    ): List<CustomerLocationEntity> =
        repository.getInRangeLimited(fromMillis, toMillis, limit)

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

    private companion object {
        /** Buffer poll cadence of the Path B tighten loop (no extra radios). */
        const val TIGHTEN_POLL_MS = 250L

        /** Buffer poll cadence of the silent draft-tightening loop. */
        const val REFINEMENT_POLL_MS = 500L

        /** Upper bound for the 5 s-cap immediate-fix cascade lookup. */
        const val CASCADE_TIMEOUT_MS = 4_000L

        /**
         * Honest last resort: with permission ON and Location ON, a device
         * that produces ZERO valid fixes for this whole window gets the
         * retry prompt — coordinates are never fabricated.
         */
        const val NO_FIX_HARD_CAP_MS = 15_000L
    }
}
