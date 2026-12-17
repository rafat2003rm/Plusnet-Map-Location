package com.oneclick.locationfinder.core.update

/** Result of one update check: decision for the UI plus provenance/error. */
data class UpdateCheckResult(
    val decision: UpdateDecision,
    val manifest: UpdateManifest?,
    val fromCache: Boolean,
    val error: UpdateError?,
    /** Short non-sensitive diagnostic (exception class / HTTP status) shown subtly on error states. */
    val errorDetail: String? = null,
)

/**
 * Decides what (if anything) the UI must do about updates.
 *
 * - Startup checks always request fresh manifest content (subject to the
 *   repository's validated-cache fallback when offline).
 * - Foreground rechecks are throttled to [MIN_FOREGROUND_RECHECK_INTERVAL_MS]
 *   so returning to the app does not hammer the static host.
 * - No manifest ever fetched + no network => [UpdateDecision.UP_TO_DATE]
 *   with a [UpdateError.NETWORK_OFFLINE] note: local/offline use proceeds.
 * - A previously validated mandatory manifest stays mandatory offline.
 *
 * All repository calls are suspend and internally hop to Dispatchers.IO —
 * the checker itself stays dispatcher-agnostic and pure (JVM-tested).
 */
class UpdateChecker(
    private val repository: UpdateRepository,
    private val installedVersionCode: Int,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun checkOnStartup(): UpdateCheckResult = checkInternal(forceRefresh = true)

    suspend fun checkOnForeground(): UpdateCheckResult {
        val last = repository.lastFetchedAtMs()
        val elapsed = nowMs() - last
        if (last > 0L && elapsed >= 0L && elapsed < MIN_FOREGROUND_RECHECK_INTERVAL_MS) {
            val cached = repository.cachedManifest()
            if (cached != null) return resultFor(cached, fromCache = true, error = null)
        }
        return checkInternal(forceRefresh = true)
    }

    suspend fun checkManually(): UpdateCheckResult = checkInternal(forceRefresh = true)

    private suspend fun checkInternal(forceRefresh: Boolean): UpdateCheckResult {
        // forceRefresh is currently always true at the call sites above; the
        // parameter documents intent and keeps the throttling decision here.
        if (!forceRefresh) {
            val cached = repository.cachedManifest()
            if (cached != null) return resultFor(cached, fromCache = true, error = null)
        }
        val outcome = repository.fetchLatest()
        val manifest = outcome.manifest ?: return UpdateCheckResult(
            decision = UpdateDecision.UP_TO_DATE,
            manifest = null,
            fromCache = false,
            // Repository always classifies a failure; UNKNOWN is the safe
            // fallback — never default to NETWORK_OFFLINE.
            error = outcome.error ?: UpdateError.UNKNOWN,
            errorDetail = outcome.errorDetail,
        )
        return resultFor(
            manifest,
            fromCache = outcome.fromCache,
            error = outcome.error,
            errorDetail = outcome.errorDetail,
        )
    }

    private fun resultFor(
        manifest: UpdateManifest,
        fromCache: Boolean,
        error: UpdateError?,
        errorDetail: String? = null,
    ): UpdateCheckResult {
        val decision = UpdatePolicy.decide(installedVersionCode, manifest)
        return UpdateCheckResult(
            decision = decision,
            manifest = manifest,
            fromCache = fromCache,
            // A valid (fresh or cached) manifest that decides UP_TO_DATE —
            // including the initial placeholder and latest<=installed — is
            // a clean success. A stale fresh-fetch error that fell back
            // to cache must not override it in the UI as e.g. "no internet".
            error = if (decision == UpdateDecision.UP_TO_DATE) null else error,
            errorDetail = if (decision == UpdateDecision.UP_TO_DATE) null else errorDetail,
        )
    }

    companion object {
        const val MIN_FOREGROUND_RECHECK_INTERVAL_MS: Long = 6L * 60L * 60L * 1000L
    }
}
