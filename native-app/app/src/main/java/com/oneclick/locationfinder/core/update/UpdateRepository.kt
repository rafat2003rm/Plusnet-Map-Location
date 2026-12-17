package com.oneclick.locationfinder.core.update

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.SSLException

/** Cache of the last *validated* manifest (raw JSON + fetch time). */
interface ManifestCache {
    fun loadJson(): String?
    fun saveJson(json: String, fetchedAtMs: Long)
    fun lastFetchedAtMs(): Long
}

/** SharedPreferences-backed [ManifestCache]; holds no customer data, only the public manifest. */
class SharedPreferencesManifestCache(context: Context) : ManifestCache {
    private val prefs = context.applicationContext
        .getSharedPreferences("update_prefs", Context.MODE_PRIVATE)

    override fun loadJson(): String? = prefs.getString(KEY_JSON, null)

    override fun saveJson(json: String, fetchedAtMs: Long) {
        prefs.edit()
            .putString(KEY_JSON, json)
            .putLong(KEY_FETCHED_AT_MS, fetchedAtMs)
            .apply()
    }

    override fun lastFetchedAtMs(): Long = prefs.getLong(KEY_FETCHED_AT_MS, 0L)

    companion object {
        private const val KEY_JSON = "last_validated_manifest_json"
        private const val KEY_FETCHED_AT_MS = "last_validated_manifest_fetched_at_ms"
    }
}

data class ManifestFetchOutcome(
    val manifest: UpdateManifest?,
    val fromCache: Boolean,
    val error: UpdateError?,
    /** Short non-sensitive diagnostic (e.g. "HTTP 503", "SSLException") shown subtly on error states. */
    val errorDetail: String? = null,
    val httpStatusCode: Int? = null,
)

/**
 * Fetches `version.json` over HTTPS, validates it strictly, caches the
 * last validated copy, and falls back to that cache when the network or
 * the fresh manifest fails (offline-first rules in RELEASE_GUIDE.md).
 *
 * Sends no customer names, coordinates, notes, backups or any other user
 * data — a single GET of a public static file, nothing else.
 *
 * The network fetcher and cache are injected so the whole flow is
 * JVM-unit-testable; production wiring is [UpdateRepository] secondary ctor.
 *
 * v3.2.3 root-cause fix for the on-device `UNKNOWN` error: this class is a
 * `suspend` API but a `suspend` modifier alone never changes threads. The
 * entire check path used to run on the caller's dispatcher — the ViewModel
 * scope's `Dispatchers.Main.immediate` — so the blocking
 * `HttpURLConnection` calls threw Android's `NetworkOnMainThreadException`
 * (a plain `RuntimeException`), which the catch-all mapped to
 * [UpdateError.UNKNOWN] ("Something went wrong"). Every blocking step
 * (network fetch, JSON parse/validation, cache reads/writes) is now
 * confined to [ioDispatcher] — [Dispatchers.IO] in production — via a
 * single `withContext` hop; a JVM test asserts the fetch lambda never
 * runs on the caller's thread.
 */
class UpdateRepository(
    private val fetchManifestJson: suspend () -> String,
    private val cache: ManifestCache,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    constructor(context: Context) : this(
        fetchManifestJson = { fetchManifestJsonOverHttps() },
        cache = SharedPreferencesManifestCache(context),
    )

    /** Only updated on successful fetches; drives the 6-hour foreground throttle and "last checked" UI. */
    suspend fun lastFetchedAtMs(): Long = withContext(ioDispatcher) { cache.lastFetchedAtMs() }

    /** Last validated manifest from cache, or null if none was ever fetched / the cached copy no longer validates. */
    suspend fun cachedManifest(): UpdateManifest? = withContext(ioDispatcher) {
        val json = cache.loadJson() ?: return@withContext null
        try {
            val manifest = UpdateManifestParser.parse(json)
            if (!UpdateManifestParser.isPlaceholder(manifest) &&
                UpdatePolicy.isExpiredOrFutureDated(manifest, nowMs())
            ) {
                null
            } else {
                manifest
            }
        } catch (e: UpdateManifestException) {
            // Stale/corrupted cache entry: never crash the check because of
            // it — it is simply ignored and overwritten by the next
            // successful save.
            UpdateLog.e("Cached manifest no longer validates; ignoring it", e)
            null
        }
    }

    /**
     * Try a fresh validated manifest first; on any failure fall back to the
     * last validated cached manifest (which still enforces a previously
     * verified mandatory gate while offline).
     *
     * Error mapping is deliberately precise (v3.2.2 fix):
     * - [UpdateHttpException] 404/410 → [UpdateError.MANIFEST_NOT_AVAILABLE]
     * - [UpdateHttpException] other → [UpdateError.HTTP_ERROR]
     * - [UpdateManifestException] (bad JSON, untrusted fields, future-dated
     *   real manifest) → [UpdateError.INVALID_MANIFEST]
     * - transport [IOException] (DNS/connect/timeout) → [UpdateError.NETWORK_OFFLINE]
     * - [SSLException] → [UpdateError.HTTP_ERROR] (server answered, TLS failed;
     *   this is not "no internet")
     * - [CancellationException] → rethrown (structured cancellation must win)
     * - anything else → [UpdateError.UNKNOWN] (never mislabelled offline)
     *
     * The initial all-zero-checksum placeholder is recognised *before* the
     * future-dated check: it carries no downloadable release, so it is
     * reported cleanly (manifest + no error; policy decides UP_TO_DATE)
     * even when the device clock sits more than 48 h behind the
     * placeholder's `publishedAt`. Before this fix that clock skew — and
     * any HTTP failure — surfaced to the user as "no internet connection".
     */
    suspend fun fetchLatest(): ManifestFetchOutcome = withContext(ioDispatcher) {
        val now = nowMs()
        var detail: String?
        var httpStatusCode: Int? = null
        val freshError: UpdateError = try {
            val json = fetchManifestJson()
            val manifest = UpdateManifestParser.parse(json)
            if (UpdateManifestParser.isPlaceholder(manifest)) {
                // No-op placeholder: cache it only so the 6-hour foreground
                // throttle has a timestamp; policy/verifier guarantees it
                // can never gate or download (see UpdatePolicy/ApkVerifier).
                cache.saveJson(json, now)
                return@withContext ManifestFetchOutcome(
                    manifest = manifest,
                    fromCache = false,
                    error = null,
                )
            }
            if (UpdatePolicy.isExpiredOrFutureDated(manifest, now)) {
                throw UpdateManifestException("Manifest publishedAt is implausibly future-dated.")
            }
            cache.saveJson(json, now)
            return@withContext ManifestFetchOutcome(
                manifest = manifest,
                fromCache = false,
                error = null,
            )
        } catch (e: UpdateHttpException) {
            detail = "HTTP ${e.statusCode}"
            httpStatusCode = e.statusCode
            UpdateLog.e("Manifest fetch failed with HTTP status ${e.statusCode}", e)
            httpErrorForCode(e.statusCode)
        } catch (e: UpdateManifestException) {
            detail = diagnosticText(e)
            UpdateLog.e("Manifest rejected by strict validation", e)
            UpdateError.INVALID_MANIFEST
        } catch (e: SSLException) {
            detail = diagnosticText(e)
            UpdateLog.e("Manifest fetch failed during TLS handshake", e)
            UpdateError.TLS_ERROR
        } catch (e: IOException) {
            detail = diagnosticText(e)
            UpdateLog.e("Manifest fetch failed at the transport layer", e)
            UpdateError.NETWORK_OFFLINE
        } catch (e: CancellationException) {
            // Never swallow structured cancellation into an error state —
            // rethrow so the caller's coroutine machinery stays correct.
            throw e
        } catch (e: Exception) {
            detail = diagnosticText(e)
            UpdateLog.e("Manifest fetch failed unexpectedly", e)
            UpdateError.UNKNOWN
        }

        val cached = cachedManifest()
        if (cached != null &&
            (UpdateManifestParser.isPlaceholder(cached) ||
                !UpdatePolicy.isExpiredOrFutureDated(cached, now))
        ) {
            return@withContext ManifestFetchOutcome(
                manifest = cached,
                fromCache = true,
                error = freshError,
                errorDetail = detail,
                httpStatusCode = httpStatusCode,
            )
        }
        ManifestFetchOutcome(
            manifest = null,
            fromCache = false,
            error = freshError,
            errorDetail = detail,
            httpStatusCode = httpStatusCode,
        )
    }

    companion object {
        /**
         * Map an HTTP status to the precise user-facing error kind.
         * 404/410 mean the manifest itself is not published (yet); every
         * other non-success status is a server-side failure. Pure and
         * JVM-unit-testable.
         */
        fun httpErrorForCode(statusCode: Int): UpdateError =
            if (statusCode == 404 || statusCode == 410) {
                UpdateError.MANIFEST_NOT_AVAILABLE
            } else {
                UpdateError.HTTP_ERROR
            }

        /**
         * Short non-sensitive diagnostic for an exception: the simple class
         * name only (e.g. "NetworkOnMainThreadException"). Pure and
         * JVM-unit-testable. Never includes exception messages that could
         * carry unrelated data.
         */
        fun diagnosticText(e: Throwable): String =
            e.javaClass.simpleName.ifBlank { "UnknownThrowable" }

        /** Throws [UpdateHttpException] for any non-2xx [statusCode]. */
        fun throwIfHttpError(statusCode: Int) {
            if (statusCode !in 200..299) throw UpdateHttpException(statusCode)
        }

        /**
         * Production fetch: HTTPS GET of the fixed public manifest URL with
         * cache-busting request headers (never rely on stale HTTP caches).
         * Throws [UpdateHttpException] on HTTP failures and [IOException]
         * on genuine transport failures — callers must not collapse the
         * two (that collapse was the v3.2.1 "no internet" bug).
         *
         * The blocking network work is confined to `Dispatchers.IO`
         * (defence in depth: [fetchLatest] already runs the whole flow
         * there, so a direct call from a main-bound caller can never raise
         * `NetworkOnMainThreadException` again).
         *
         * There is intentionally NO ConnectivityManager pre-check: such
         * checks produce false negatives on Wi-Fi states that report
         * "unvalidated"/captive-portal-ish while HTTPS still works. The
         * attempt itself is the only honest connectivity test, and the
         * INTERNET permission is declared in AndroidManifest.xml.
         */
        suspend fun fetchManifestJsonOverHttps(): String = withContext(Dispatchers.IO) {
            val connection = (URL(UpdateManifestParser.MANIFEST_URL)
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty(
                    "User-Agent",
                    "PluswebLocation (com.oneclick.locationfinder; Android update check)",
                )
            }
            try {
                val code = connection.responseCode
                throwIfHttpError(code)
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }

        fun schedulePeriodicUpdateCheck(context: Context) {
            val constraints = androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                .build()
            val request = androidx.work.PeriodicWorkRequestBuilder<UpdateCheckWorker>(
                UpdateCheckWorker.INTERVAL_HOURS,
                java.util.concurrent.TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .build()
            androidx.work.WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UpdateCheckWorker.WORK_NAME,
                androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
