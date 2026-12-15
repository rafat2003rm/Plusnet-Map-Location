package com.oneclick.locationfinder.core.update

/** Result of one update check: decision for the UI plus provenance/error. */
data class UpdateCheckResult(
    val decision: UpdateDecision,
    val manifest: UpdateManifest?,
    val fromCache: Boolean,
    val error: UpdateError?,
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
 */
class UpdateChecker(
    private val repository: UpdateRepository,
    private val installedVersionCode: Int,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun checkOnStartup(): UpdateCheckResult = checkInternal(forceRefresh = true)

    suspend fun checkOnForeground(): UpdateCheckResult {
        val last = repository.lastFetchedAtMs()
        if (last > 0L && nowMs() - last < MIN_FOREGROUND_RECHECK_INTERVAL_MS) {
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
            error = outcome.error ?: UpdateError.NETWORK_OFFLINE,
        )
        return resultFor(manifest, fromCache = outcome.fromCache, error = outcome.error)
    }

    private fun resultFor(
        manifest: UpdateManifest,
        fromCache: Boolean,
        error: UpdateError?,
    ): UpdateCheckResult = UpdateCheckResult(
        decision = UpdatePolicy.decide(installedVersionCode, manifest),
        manifest = manifest,
        fromCache = fromCache,
        error = error,
    )

    companion object {
        const val MIN_FOREGROUND_RECHECK_INTERVAL_MS: Long = 6L * 60L * 60L * 1000L
    }
}
