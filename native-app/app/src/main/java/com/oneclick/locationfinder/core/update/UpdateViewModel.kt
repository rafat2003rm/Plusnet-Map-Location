package com.oneclick.locationfinder.core.update

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.oneclick.locationfinder.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.net.ssl.SSLException

data class UpdateUiState(
    val isChecking: Boolean = false,
    val decision: UpdateDecision = UpdateDecision.UP_TO_DATE,
    val manifest: UpdateManifest? = null,
    val fromCache: Boolean = false,
    /** Null when the last check/download succeeded or has not run yet. */
    val error: UpdateError? = null,
    /**
     * Short non-sensitive diagnostic for [error] (exception class name or
     * "HTTP <status>"), rendered subtly on error states so a real-device
     * failure is diagnosable instead of a blind "Something went wrong".
     */
    val errorDetail: String? = null,
    val isDownloading: Boolean = false,
    val downloadProgress: Float? = null,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val isVerifying: Boolean = false,
    /** Verified APK ready for the system installer; null until verification passes. */
    val verifiedApk: File? = null,
    /** VersionCode of an optional update the user chose to skip this time. */
    val skippedOptionalVersionCode: Int = -1,
    /**
     * VersionCode of an optional update the user dismissed transiently
     * (swipe-down / outside tap) this session — v3.3.7 audit M-8. In-memory
     * only: it is never written to `update_prefs`, so a fresh process (or a
     * newer release) can still offer the update. Only the explicit "Later"
     * button records a permanent skip via [skippedOptionalVersionCode].
     */
    val dismissedOptionalVersionCode: Int = -1,
    /** VersionCode of the last update notification shown (for deduplication). */
    val lastNotifiedVersionCode: Int = -1,
    /** Epoch ms of the last successful manifest fetch (0 = never checked successfully). */
    val lastCheckedAtMs: Long = 0L,
) {
    val isMandatoryGateVisible: Boolean
        get() = decision == UpdateDecision.MANDATORY_UPDATE_REQUIRED

    val isOptionalDialogVisible: Boolean
        get() = decision == UpdateDecision.OPTIONAL_UPDATE_AVAILABLE &&
            manifest != null &&
            !UpdateManifestParser.isPlaceholder(manifest) &&
            manifest.latestVersionCode != skippedOptionalVersionCode &&
            manifest.latestVersionCode != dismissedOptionalVersionCode
}

/**
 * Owns the update-check state machine for the UI:
 *
 * Checking → UpToDate | OptionalAvailable | MandatoryRequired
 * Optional/Mandatory → Downloading (progress) → Verifying → ReadyToInstall
 * (system installer, user-approved) — errors at any step keep the gate
 * (when mandatory) and offer Retry. Offline with no validated manifest
 * never blocks local use; offline with a cached mandatory manifest does.
 *
 * No customer data is involved at any step.
 *
 * Threading (v3.2.3): this VM runs in `viewModelScope`
 * (`Dispatchers.Main.immediate`), so *every* blocking operation is pushed
 * off the main thread — manifest check via the repository's internal
 * IO hop, downloads/verification via `withContext(Dispatchers.IO)`, and
 * even the init-time SharedPreferences read (which otherwise loads the
 * prefs file from disk on Main during construction).
 */
class UpdateViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Context = application.applicationContext
    private val repository = UpdateRepository(appContext)
    private val checker = UpdateChecker(repository, BuildConfig.VERSION_CODE)
    private val downloader = ApkDownloader()

    private val updatePrefs = appContext
        .getSharedPreferences("update_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    val installedVersionCode: Int = BuildConfig.VERSION_CODE
    val installedVersionName: String = BuildConfig.VERSION_NAME

    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var startupChecked = false

    /**
     * Destination of the in-flight (or last) download, so cancellation can
     * delete the file even when the download coroutine itself is gone
     * (v3.3.7 audit M-3 — never strand an unverified APK on disk).
     */
    private var pendingDownloadFile: File? = null

    init {
        // First access to SharedPreferences loads the file from disk — do
        // it off the main thread, never during ViewModel construction.
        viewModelScope.launch(Dispatchers.IO) {
            val skipped = updatePrefs.getInt(
                UpdateNotificationPolicy.KEY_SKIPPED_OPTIONAL_VERSION_CODE,
                -1,
            )
            val lastNotified = maxOf(
                updatePrefs.getInt(UpdateNotificationPolicy.KEY_LAST_NOTIFIED_VERSION_CODE, -1),
                updatePrefs.getInt(
                    UpdateNotificationPolicy.KEY_LAST_OPTIONAL_NOTIFIED_VERSION_CODE,
                    -1,
                ),
                updatePrefs.getInt(
                    UpdateNotificationPolicy.KEY_LAST_MANDATORY_NOTIFIED_VERSION_CODE,
                    -1,
                ),
            )
            val lastChecked = repository.lastFetchedAtMs()
            _state.update {
                it.copy(
                    skippedOptionalVersionCode = skipped,
                    lastNotifiedVersionCode = lastNotified,
                    lastCheckedAtMs = lastChecked
                )
            }
        }
    }

    fun checkOnStartup() {
        if (startupChecked) return
        startupChecked = true
        runCheck { checker.checkOnStartup() }
    }

    /** Foreground recheck, throttled inside [UpdateChecker] (6 hours). */
    fun onForeground() {
        if (!startupChecked) {
            checkOnStartup()
            return
        }
        runCheck { checker.checkOnForeground() }
    }

    fun checkManually() {
        runCheck { checker.checkManually() }
    }

    private fun runCheck(check: suspend () -> UpdateCheckResult) {
        if (checkJob?.isActive == true) return
        checkJob = viewModelScope.launch {
            _state.update { it.copy(isChecking = true) }
            val result = try {
                check()
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpdateHttpException) {
                UpdateLog.e("Check failed with HTTP status ${e.statusCode}", e)
                UpdateCheckResult(
                    decision = _state.value.decision,
                    manifest = _state.value.manifest,
                    fromCache = true,
                    error = UpdateRepository.httpErrorForCode(e.statusCode),
                    errorDetail = "HTTP ${e.statusCode}",
                )
            } catch (e: SSLException) {
                UpdateLog.e("Check failed during TLS handshake", e)
                UpdateCheckResult(
                    decision = _state.value.decision,
                    manifest = _state.value.manifest,
                    fromCache = true,
                    error = UpdateError.TLS_ERROR,
                    errorDetail = UpdateRepository.diagnosticText(e),
                )
            } catch (e: IOException) {
                UpdateLog.e("Check failed at the transport layer", e)
                UpdateCheckResult(
                    decision = _state.value.decision,
                    manifest = _state.value.manifest,
                    fromCache = true,
                    error = UpdateError.NETWORK_OFFLINE,
                    errorDetail = UpdateRepository.diagnosticText(e),
                )
            } catch (e: Exception) {
                UpdateLog.e("Check failed unexpectedly", e)
                UpdateCheckResult(
                    decision = _state.value.decision,
                    manifest = _state.value.manifest,
                    fromCache = true,
                    error = UpdateError.UNKNOWN,
                    errorDetail = UpdateRepository.diagnosticText(e),
                )
            }
            val lastChecked = repository.lastFetchedAtMs()
            _state.update { current ->
                current.copy(
                    isChecking = false,
                    decision = result.decision,
                    manifest = result.manifest ?: current.manifest?.takeIf { result.fromCache },
                    fromCache = result.fromCache,
                    error = result.error,
                    errorDetail = result.errorDetail,
                    lastCheckedAtMs = lastChecked,
                )
            }
        }
    }

    /** User chose "Later" on an *optional* update: don't nag for this version again. */
    fun skipOptionalUpdate() {
        val manifest = _state.value.manifest ?: return
        if (_state.value.decision != UpdateDecision.OPTIONAL_UPDATE_AVAILABLE) return
        updatePrefs.edit()
            .putInt(
                UpdateNotificationPolicy.KEY_SKIPPED_OPTIONAL_VERSION_CODE,
                manifest.latestVersionCode,
            )
            .apply()
        _state.update { it.copy(skippedOptionalVersionCode = manifest.latestVersionCode) }
    }

    /**
     * v3.3.7 audit M-8: swipe-down / outside-tap on the optional sheet
     * closes it WITHOUT recording a permanent skip — only the explicit
     * "Later" button writes `KEY_SKIPPED_OPTIONAL_VERSION_CODE`. The
     * dismissal is in-memory and keyed to the exact versionCode, so the
     * same release can still be offered after a process restart, and a
     * newer release is never blocked by an old dismissal.
     */
    fun dismissOptionalUpdate() {
        val manifest = _state.value.manifest ?: return
        if (_state.value.decision != UpdateDecision.OPTIONAL_UPDATE_AVAILABLE) return
        _state.update { it.copy(dismissedOptionalVersionCode = manifest.latestVersionCode) }
    }

    fun startDownload() {
        val manifest = _state.value.manifest ?: return
        // Defence in depth: the placeholder manifest must never reach the
        // downloader (policy already decides UP_TO_DATE for it, and the
        // verifier would reject its all-zero checksum anyway).
        if (UpdateManifestParser.isPlaceholder(manifest)) {
            _state.update { it.copy(error = UpdateError.INVALID_MANIFEST) }
            return
        }
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            // mkdirs touches disk — keep it off the main thread.
            val destination = withContext(Dispatchers.IO) {
                File(
                    File(appContext.cacheDir, "updates").apply { mkdirs() },
                    UpdateManifestParser.apkFileName(manifest.releaseTag),
                )
            }
            // v3.3.7 audit M-3: remember the destination so cancelDownload()
            // can delete it even after this coroutine is cancelled.
            pendingDownloadFile = destination
            _state.update {
                it.copy(
                    isDownloading = true,
                    isVerifying = false,
                    downloadProgress = null,
                    bytesDownloaded = 0L,
                    totalBytes = 0L,
                    verifiedApk = null,
                    error = null,
                    errorDetail = null,
                )
            }
            val downloaded = try {
                downloader.download(manifest.apkUrl, destination) { progress ->
                    _state.update {
                        it.copy(
                            downloadProgress = progress.fraction,
                            bytesDownloaded = progress.bytesDownloaded,
                            totalBytes = progress.totalBytes,
                        )
                    }
                }
            } catch (e: CancellationException) {
                _state.update {
                    it.copy(
                        isDownloading = false,
                        isVerifying = false,
                        downloadProgress = null,
                        bytesDownloaded = 0L,
                        totalBytes = 0L,
                    )
                }
                throw e
            } catch (e: UpdateHttpException) {
                UpdateLog.e("APK download failed with HTTP status ${e.statusCode}", e)
                _state.update {
                    it.copy(
                        isDownloading = false,
                        isVerifying = false,
                        downloadProgress = null,
                        bytesDownloaded = 0L,
                        totalBytes = 0L,
                        error = UpdateRepository.httpErrorForCode(e.statusCode),
                        errorDetail = "HTTP ${e.statusCode}",
                    )
                }
                return@launch
            } catch (e: Exception) {
                UpdateLog.e("APK download failed unexpectedly", e)
                _state.update {
                    it.copy(
                        isDownloading = false,
                        isVerifying = false,
                        downloadProgress = null,
                        bytesDownloaded = 0L,
                        totalBytes = 0L,
                        error = UpdateError.DOWNLOAD_FAILED,
                        errorDetail = UpdateRepository.diagnosticText(e),
                    )
                }
                return@launch
            }

            _state.update { it.copy(isDownloading = false, isVerifying = true) }
            // PackageManager archive parsing can throw runtime exceptions on
            // malformed files; without this catch they would escape the
            // coroutine unmapped and crash the app instead of surfacing an
            // error state (v3.2.3 hardening). v3.3.7 audit M-3: a
            // CancellationException mid-verification now deletes the
            // unverified APK before rethrowing (NonCancellable inside
            // verifyApkWithCleanup) — the file is never stranded on disk.
            val verification = try {
                verifyApkWithCleanup(downloaded) {
                    withContext(Dispatchers.IO) {
                        ApkVerifier.verifyDownloadedApk(appContext, downloaded, manifest)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateLog.e("APK verification threw unexpectedly", e)
                _state.update {
                    it.copy(
                        isVerifying = false,
                        verifiedApk = null,
                        error = UpdateError.INVALID_APK,
                        errorDetail = UpdateRepository.diagnosticText(e),
                    )
                }
                withContext(Dispatchers.IO) { downloaded.delete() }
                return@launch
            }
            _state.update { current ->
                when (verification) {
                    VerificationResult.Ok -> current.copy(
                        isVerifying = false,
                        verifiedApk = downloaded,
                        error = null,
                        errorDetail = null,
                    )
                    is VerificationResult.Failed -> current.copy(
                        isVerifying = false,
                        verifiedApk = null,
                        error = verification.error,
                    )
                }
            }
            if (verification !is VerificationResult.Ok) {
                // Never leave an unverified APK around to be picked up later.
                withContext(Dispatchers.IO) { downloaded.delete() }
            }
        }
    }

    fun retryDownload() {
        if (_state.value.manifest == null) {
            checkManually()
            return
        }
        startDownload()
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        // v3.3.7 audit M-3: a cancelled download must never leave a
        // (possibly verified-but-uninstalled, or half-verified) APK behind —
        // drop verifiedApk from the state and delete the destination file
        // off the main thread. The downloader already removes its own .part
        // file on cancellation.
        val cancelledFile = pendingDownloadFile
        pendingDownloadFile = null
        _state.update {
            it.copy(
                isDownloading = false,
                isVerifying = false,
                downloadProgress = null,
                bytesDownloaded = 0L,
                totalBytes = 0L,
                verifiedApk = null,
            )
        }
        if (cancelledFile != null) {
            viewModelScope.launch(Dispatchers.IO) { cancelledFile.delete() }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }
}

/**
 * Verification with guaranteed cleanup (v3.3.7 audit M-3), extracted from
 * [UpdateViewModel.startDownload] so the contract is JVM-unit-testable:
 *
 * - verification succeeds → the result is returned and the APK is kept
 *   (the caller decides whether it verified Ok or Failed);
 * - verification throws [CancellationException] (e.g. the user swiped the
 *   optional-update sheet away mid-verify) → the unverified APK is deleted
 *   under [NonCancellable] (the delete survives the cancellation) and the
 *   exception is rethrown — an unverified file is never stranded on disk;
 * - any other exception propagates unchanged so the caller can map it to
 *   `INVALID_APK` (its existing handler already deletes the file).
 */
internal suspend fun verifyApkWithCleanup(
    downloaded: File,
    verify: suspend () -> VerificationResult,
): VerificationResult = try {
    verify()
} catch (e: CancellationException) {
    withContext(NonCancellable + Dispatchers.IO) {
        downloaded.delete()
        Unit
    }
    throw e
}
