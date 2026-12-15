package com.oneclick.locationfinder.core.update

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UpdateCheckerTest {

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

    private val nowMs: Long =
        UpdateManifestParser.parsePublishedAtMs("2026-12-15T10:30:00Z")!!

    private fun manifestJson(
        latestVersionCode: Int = 4,
        minimumSupportedVersionCode: Int = 4,
        forceUpdate: Boolean = true,
        sha256: String = "a".repeat(64),
        publishedAt: String = "2026-12-15T10:30:00Z",
    ): String = """
        {
          "schemaVersion": 1,
          "applicationId": "com.oneclick.locationfinder",
          "latestVersionName": "3.2.0",
          "latestVersionCode": $latestVersionCode,
          "minimumSupportedVersionCode": $minimumSupportedVersionCode,
          "forceUpdate": $forceUpdate,
          "releaseTag": "v3.2.0",
          "releaseNotes": "Notes",
          "apkUrl": "https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/v3.2.0/Plusnet-Map-Location-v3.2.0.apk",
          "sha256": "$sha256",
          "publishedAt": "$publishedAt"
        }
    """.trimIndent()

    /** The committed initial version.json shape: all-zero checksum, no-op. */
    private fun placeholderJson(
        latestVersionCode: Int = 4,
        minimumSupportedVersionCode: Int = 4,
        forceUpdate: Boolean = false,
        publishedAt: String = "2026-12-16T00:00:00Z",
    ): String = manifestJson(
        latestVersionCode = latestVersionCode,
        minimumSupportedVersionCode = minimumSupportedVersionCode,
        forceUpdate = forceUpdate,
        sha256 = "0".repeat(64),
        publishedAt = publishedAt,
    )

    private fun checker(
        fetch: suspend () -> String,
        cache: FakeCache,
        installed: Int = 3,
    ): UpdateChecker {
        val repository = UpdateRepository(fetch, cache, nowMs = { nowMs })
        return UpdateChecker(repository, installed) { nowMs }
    }

    @Test
    fun `newer mandatory release gates an old install`() = runBlocking {
        val result = checker({ manifestJson() }, FakeCache()).checkOnStartup()
        assertEquals(UpdateDecision.MANDATORY_UPDATE_REQUIRED, result.decision)
    }

    @Test
    fun `already updated install sees no gate`() = runBlocking {
        val result = checker({ manifestJson() }, FakeCache(), installed = 4).checkOnStartup()
        assertEquals(UpdateDecision.UP_TO_DATE, result.decision)
    }

    @Test
    fun `invalid manifest is rejected and falls back to no gate`() = runBlocking {
        val result = checker({ """{"applicationId":"wrong"}""" }, FakeCache()).checkOnStartup()
        assertEquals(UpdateDecision.UP_TO_DATE, result.decision)
        assertNull(result.manifest)
        assertEquals(UpdateError.INVALID_MANIFEST, result.error)
    }

    @Test
    fun `wrong application id manifest never gates`() = runBlocking {
        val wrongApp = manifestJson().replace(
            "com.oneclick.locationfinder",
            "com.example.other",
        )
        val result = checker({ wrongApp }, FakeCache()).checkOnStartup()
        assertEquals(UpdateDecision.UP_TO_DATE, result.decision)
        assertNull(result.manifest)
    }

    @Test
    fun `offline with no cache allows local use`() = runBlocking {
        val result = checker({ throw IOException("offline") }, FakeCache()).checkOnStartup()
        assertEquals(UpdateDecision.UP_TO_DATE, result.decision)
        assertNull(result.manifest)
        assertEquals(UpdateError.NETWORK_OFFLINE, result.error)
    }

    @Test
    fun `offline keeps a previously validated mandatory gate`() = runBlocking {
        val cache = FakeCache()
        var online = true
        val c = checker(
            {
                if (online) manifestJson() else throw IOException("offline")
            },
            cache,
        )
        val first = c.checkOnStartup()
        assertEquals(UpdateDecision.MANDATORY_UPDATE_REQUIRED, first.decision)
        assertTrue(cache.json != null)

        online = false
        val second = c.checkOnStartup()
        assertEquals(UpdateDecision.MANDATORY_UPDATE_REQUIRED, second.decision)
        assertTrue(second.fromCache)
    }

    // ── v3.2.2: distinct failure states (no more blanket "no internet") ──

    @Test
    fun `http 404 is manifest-not-available not offline`() = runBlocking {
        val result = checker({ throw UpdateHttpException(404) }, FakeCache()).checkOnStartup()
        assertEquals(UpdateDecision.UP_TO_DATE, result.decision)
        assertNull(result.manifest)
        assertEquals(UpdateError.MANIFEST_NOT_AVAILABLE, result.error)
    }

    @Test
    fun `http 503 is http error not offline`() = runBlocking {
        val result = checker({ throw UpdateHttpException(503) }, FakeCache()).checkOnStartup()
        assertEquals(UpdateDecision.UP_TO_DATE, result.decision)
        assertNull(result.manifest)
        assertEquals(UpdateError.HTTP_ERROR, result.error)
    }

    @Test
    fun `http status mapping distinguishes 404 from other codes`() {
        assertEquals(UpdateError.MANIFEST_NOT_AVAILABLE, UpdateRepository.httpErrorForCode(404))
        assertEquals(UpdateError.MANIFEST_NOT_AVAILABLE, UpdateRepository.httpErrorForCode(410))
        assertEquals(UpdateError.HTTP_ERROR, UpdateRepository.httpErrorForCode(403))
        assertEquals(UpdateError.HTTP_ERROR, UpdateRepository.httpErrorForCode(500))
        assertEquals(UpdateError.HTTP_ERROR, UpdateRepository.httpErrorForCode(429))
    }

    @Test
    fun `unexpected exception is unknown not offline`() = runBlocking {
        val result = checker(
            { throw IllegalStateException("boom") },
            FakeCache(),
        ).checkOnStartup()
        assertEquals(UpdateDecision.UP_TO_DATE, result.decision)
        assertNull(result.manifest)
        assertEquals(UpdateError.UNKNOWN, result.error)
    }

    @Test
    fun `placeholder manifest on newer install is cleanly up to date`() = runBlocking {
        // Exact committed version.json shape vs installed v3.2.1 (code 5):
        // latest(4) <= installed, forceUpdate=false, all-zero sha256.
        val result = checker({ placeholderJson() }, FakeCache(), installed = 5).checkOnStartup()
        assertEquals(UpdateDecision.UP_TO_DATE, result.decision)
        assertNull(result.error)
        assertTrue(result.manifest != null)
    }

    @Test
    fun `placeholder never gates even when latest is newer and forced`() = runBlocking {
        val result = checker(
            {
                placeholderJson(
                    latestVersionCode = 99,
                    minimumSupportedVersionCode = 99,
                    forceUpdate = true,
                )
            },
            FakeCache(),
            installed = 5,
        ).checkOnStartup()
        assertEquals(UpdateDecision.UP_TO_DATE, result.decision)
        assertNull(result.error)
    }

    @Test
    fun `placeholder stays up to date even when publishedAt is far future`() = runBlocking {
        // Device clock far behind the placeholder's publishedAt used to
        // reject it as future-dated and surface a misleading error.
        val result = checker(
            { placeholderJson(publishedAt = "2099-01-01T00:00:00Z") },
            FakeCache(),
            installed = 5,
        ).checkOnStartup()
        assertEquals(UpdateDecision.UP_TO_DATE, result.decision)
        assertNull(result.error)
    }

    @Test
    fun `real future-dated manifest is still invalid`() = runBlocking {
        val result = checker(
            { manifestJson(publishedAt = "2099-01-01T00:00:00Z") },
            FakeCache(),
        ).checkOnStartup()
        assertEquals(UpdateDecision.UP_TO_DATE, result.decision)
        assertNull(result.manifest)
        assertEquals(UpdateError.INVALID_MANIFEST, result.error)
    }

    @Test
    fun `successful fetch is cached`() = runBlocking {
        val cache = FakeCache()
        checker({ manifestJson() }, cache).checkOnStartup()
        assertTrue(cache.lastFetchedAtMs() == nowMs)
        assertTrue(cache.loadJson()?.contains("\"latestVersionCode\": 4") == true)
    }
}
