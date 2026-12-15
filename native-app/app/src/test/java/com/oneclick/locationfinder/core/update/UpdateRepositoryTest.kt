package com.oneclick.locationfinder.core.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * v3.2.3 repository-level tests: dispatcher offload (the root cause of the
 * on-device `UNKNOWN` bug was blocking HttpURLConnection work running on
 * the main dispatcher), cancellation passthrough, and the non-sensitive
 * diagnostic strings carried alongside every mapped error.
 */
class UpdateRepositoryTest {

    private class FakeCache : ManifestCache {
        var json: String? = null
        var fetchedAtMs: Long = 0L
        override fun loadJson(): String? = json
        override fun saveJson(json: String, fetchedAtMs: Long) {
            this.json = json
            this.fetchedAtMs = fetchedAtMs
        }
        override fun lastFetchedAtMs(): Long = fetchedAtMs
    }

    @Before
    fun silenceLogging() {
        // Default sink try/catches the unmocked android.util.Log stubs, but
        // tests keep logging off entirely for determinism.
        UpdateLog.sink = null
    }

    /** The committed initial version.json shape: all-zero checksum, no-op. */
    private fun placeholderJson(): String = """
        {
          "schemaVersion": 1,
          "applicationId": "com.oneclick.locationfinder",
          "latestVersionName": "3.2.0",
          "latestVersionCode": 4,
          "minimumSupportedVersionCode": 4,
          "forceUpdate": false,
          "releaseTag": "v3.2.0",
          "releaseNotes": "Initial manifest.",
          "apkUrl": "https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/v3.2.0/Plusnet-Map-Location-v3.2.0.apk",
          "sha256": "0000000000000000000000000000000000000000000000000000000000000000",
          "publishedAt": "2026-12-16T00:00:00Z"
        }
    """.trimIndent()

    @Test
    fun `fetch never runs on the caller thread`() = runBlocking {
        // Simulates a main-bound caller (the ViewModel scope): the fetch
        // lambda must execute on the injected IO dispatcher's pool, never
        // on the thread that called fetchLatest().
        val callerThread = Thread.currentThread()
        var fetchThread: Thread? = null
        val repository = UpdateRepository(
            fetchManifestJson = {
                fetchThread = Thread.currentThread()
                placeholderJson()
            },
            cache = FakeCache(),
            ioDispatcher = Dispatchers.IO,
        )

        val outcome = repository.fetchLatest()

        assertNull(outcome.error)
        assertTrue(outcome.manifest != null)
        assertNotEquals(callerThread, fetchThread)
    }

    @Test
    fun `cache operations run off the caller thread too`() = runBlocking {
        val callerThread = Thread.currentThread()
        var cacheAccessThread: Thread? = null
        val cache = FakeCache()
        val repository = UpdateRepository(
            fetchManifestJson = { throw IOException("offline") },
            cache = object : ManifestCache by cache {
                override fun loadJson(): String? {
                    cacheAccessThread = Thread.currentThread()
                    return cache.loadJson()
                }
            },
        )

        val outcome = repository.fetchLatest()

        assertEquals(UpdateError.NETWORK_OFFLINE, outcome.error)
        assertNotEquals(callerThread, cacheAccessThread)
    }

    @Test
    fun `cancellation is rethrown not swallowed into unknown`() = runBlocking {
        val repository = UpdateRepository(
            fetchManifestJson = { throw CancellationException("scope cancelled") },
            cache = FakeCache(),
        )
        try {
            repository.fetchLatest()
            fail("Expected CancellationException to propagate")
        } catch (e: CancellationException) {
            // Expected: structured cancellation must win over error states.
        }
    }

    @Test
    fun `unexpected exception maps to unknown with diagnostic`() = runBlocking {
        val repository = UpdateRepository(
            fetchManifestJson = { throw IllegalStateException("boom") },
            cache = FakeCache(),
        )

        val outcome = repository.fetchLatest()

        assertEquals(UpdateError.UNKNOWN, outcome.error)
        assertEquals("IllegalStateException", outcome.errorDetail)
    }

    @Test
    fun `http failure carries status diagnostic`() = runBlocking {
        val repository = UpdateRepository(
            fetchManifestJson = { throw UpdateHttpException(503) },
            cache = FakeCache(),
        )

        val outcome = repository.fetchLatest()

        assertEquals(UpdateError.HTTP_ERROR, outcome.error)
        assertEquals("HTTP 503", outcome.errorDetail)
    }

    @Test
    fun `offline error carries transport diagnostic`() = runBlocking {
        val repository = UpdateRepository(
            fetchManifestJson = { throw IOException("offline") },
            cache = FakeCache(),
        )

        val outcome = repository.fetchLatest()

        assertEquals(UpdateError.NETWORK_OFFLINE, outcome.error)
        assertEquals("IOException", outcome.errorDetail)
    }

    @Test
    fun `corrupted cached manifest is ignored not fatal`() = runBlocking {
        // A cache entry written by an older build / parser rules must never
        // crash a check: it is ignored (and later overwritten on success).
        val cache = FakeCache()
        cache.json = "{definitely not json"
        cache.fetchedAtMs = 123L
        val repository = UpdateRepository({ throw IOException("offline") }, cache)

        assertNull(repository.cachedManifest())

        val outcome = repository.fetchLatest()
        assertEquals(UpdateError.NETWORK_OFFLINE, outcome.error)
        assertNull(outcome.manifest)
    }

    @Test
    fun `diagnostic text is the simple class name only`() {
        assertEquals("IllegalStateException", UpdateRepository.diagnosticText(IllegalStateException("x")))
        assertEquals("IOException", UpdateRepository.diagnosticText(IOException("offline")))
    }
}
