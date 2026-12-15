package com.oneclick.locationfinder.core.update

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.oneclick.locationfinder.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class UpdateUiState(
    val isChecking: Boolean = false,
    val decision: UpdateDecision = UpdateDecision.UP_TO_DATE,
    val manifest: UpdateManifest? = null,
    val fromCache: Boolean = false,
    /** Null when the last check/download succeeded or has not run yet. */
    val error: UpdateError? = null,
    val isDownloading: Boolean = false,
    val downloadProgress: Float? = null,
    val isVerifying: Boolean = false,
    /** Verified APK ready for the system installer; null until verification passes. */
    val verifiedApk: File? = null,
    /** VersionCode of an optional update the user chose to skip this time. */
    val skippedOptionalVersionCode: Int = -1,
) {
    val isMandatoryGateVisible: Boolean
        get() = decision == UpdateDecision.MANDATORY_UPDATE_REQUIRED

    val isOptionalDialogVisible: Boolean
        get() = decision == UpdateDecision.OPTIONAL_UPDATE_AVAILABLE &&
            manifest != null &&
            manifest.latestVersionCode != skippedOptionalVersionCode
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
 */
class UpdateViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Context = application.applicationContext
    private val repository = UpdateRepository(appContext)
    private val checker = UpdateChecker(repository, BuildConfig.VERSION_CODE)
    private val downloader = ApkDownloader()

    private val updatePrefs = appContext
        .getSharedPreferences("update_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        UpdateUiState(skippedOptionalVersionCode = skippedVersionCode()),
    )
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    val installedVersionCode: Int = BuildConfig.VERSION_CODE
    val installedVersionName: String = BuildConfig.VERSION_NAME

    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var startupChecked = false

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
            } catch (e: Exception) {
                UpdateCheckResult(
                    decision = _state.value.decision,
                    manifest = _state.value.manifest,
                    fromCache = true,
                    error = UpdateError.NETWORK_OFFLINE,
                )
            }
            _state.update { current ->
                current.copy(
                    isChecking = false,
                    decision = result.decision,
                    manifest = result.manifest ?: current.manifest?.takeIf { result.fromCache },
                    fromCache = result.fromCache,
                    error = result.error,
                )
            }
        }
    }

    /** User chose "Later" on an *optional* update: don't nag for this version again. */
    fun skipOptionalUpdate() {
        val manifest = _state.value.manifest ?: return
        if (_state.value.decision != UpdateDecision.OPTIONAL_UPDATE_AVAILABLE) return
        updatePrefs.edit()
            .putInt(KEY_SKIPPED_OPTIONAL_VERSION_CODE, manifest.latestVersionCode)
            .apply()
        _state.update { it.copy(skippedOptionalVersionCode = manifest.latestVersionCode) }
    }

    fun startDownload() {
        val manifest = _state.value.manifest ?: return
        if (downloadJob?.isActive == true) return
        val destination = File(
            File(appContext.cacheDir, "updates").apply { mkdirs() },
            UpdateManifestParser.apkFileName(manifest.releaseTag),
        )
        downloadJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isDownloading = true,
                    isVerifying = false,
                    downloadProgress = null,
                    verifiedApk = null,
                    error = null,
                )
            }
            val downloaded = try {
                downloader.download(manifest.apkUrl, destination) { progress ->
                    _state.update { it.copy(downloadProgress = progress) }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isDownloading = false,
                        isVerifying = false,
                        downloadProgress = null,
                        error = UpdateError.DOWNLOAD_FAILED,
                    )
                }
                return@launch
            }

            _state.update { it.copy(isDownloading = false, isVerifying = true) }
            val verification = withContext(Dispatchers.IO) {
                ApkVerifier.verifyDownloadedApk(appContext, downloaded, manifest)
            }
            _state.update { current ->
                when (verification) {
                    VerificationResult.Ok -> current.copy(
                        isVerifying = false,
                        verifiedApk = downloaded,
                        error = null,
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
                downloaded.delete()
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
        _state.update {
            it.copy(isDownloading = false, isVerifying = false, downloadProgress = null)
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun skippedVersionCode(): Int =
        updatePrefs.getInt(KEY_SKIPPED_OPTIONAL_VERSION_CODE, -1)

    companion object {
        private const val KEY_SKIPPED_OPTIONAL_VERSION_CODE = "skipped_optional_version_code"
    }
}
