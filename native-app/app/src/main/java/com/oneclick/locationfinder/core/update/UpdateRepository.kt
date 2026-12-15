package com.oneclick.locationfinder.core.update

import android.content.Context
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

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
 */
class UpdateRepository(
    private val fetchManifestJson: suspend () -> String,
    private val cache: ManifestCache,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    constructor(context: Context) : this(
        fetchManifestJson = { fetchManifestJsonOverHttps() },
        cache = SharedPreferencesManifestCache(context),
    )

    fun lastFetchedAtMs(): Long = cache.lastFetchedAtMs()

    /** Last validated manifest from cache, or null if none was ever fetched. */
    fun cachedManifest(): UpdateManifest? {
        val json = cache.loadJson() ?: return null
        return try {
            UpdateManifestParser.parse(json)
        } catch (e: UpdateManifestException) {
            null
        }
    }

    /**
     * Try a fresh validated manifest first; on any failure fall back to the
     * last validated cached manifest (which still enforces a previously
     * verified mandatory gate while offline).
     */
    suspend fun fetchLatest(): ManifestFetchOutcome {
        val now = nowMs()
        val freshError: UpdateError = try {
            val json = fetchManifestJson()
            val manifest = UpdateManifestParser.parse(json)
            if (UpdatePolicy.isExpiredOrFutureDated(manifest, now)) {
                throw UpdateManifestException("Manifest publishedAt is implausibly future-dated.")
            }
            cache.saveJson(json, now)
            return ManifestFetchOutcome(manifest = manifest, fromCache = false, error = null)
        } catch (e: UpdateManifestException) {
            UpdateError.INVALID_MANIFEST
        } catch (e: IOException) {
            UpdateError.NETWORK_OFFLINE
        } catch (e: Exception) {
            UpdateError.NETWORK_OFFLINE
        }

        val cached = cachedManifest()
        if (cached != null && !UpdatePolicy.isExpiredOrFutureDated(cached, now)) {
            return ManifestFetchOutcome(manifest = cached, fromCache = true, error = freshError)
        }
        return ManifestFetchOutcome(manifest = null, fromCache = false, error = freshError)
    }

    companion object {
        /**
         * Production fetch: HTTPS GET of the fixed public manifest URL with
         * cache-busting request headers (never rely on stale HTTP caches).
         * Throws [IOException] on transport/HTTP failures.
         */
        suspend fun fetchManifestJsonOverHttps(): String {
            val connection = (URL(UpdateManifestParser.MANIFEST_URL)
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty(
                    "User-Agent",
                    "PlusnetMapLocation (com.oneclick.locationfinder; Android update check)",
                )
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) throw IOException("Manifest request failed: HTTP $code")
                return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }
    }
}
