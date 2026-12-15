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
          "sha256": "${"a".repeat(64)}",
          "publishedAt": "2026-12-15T10:30:00Z"
        }
    """.trimIndent()

    private fun checker(
        fetch: suspend () -> String,
        cache: FakeCache,
        installed: Int = 3,
    ): UpdateChecker {
        val repository = UpdateRepository(fetch, cache) { nowMs }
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

    @Test
    fun `successful fetch is cached`() = runBlocking {
        val cache = FakeCache()
        checker({ manifestJson() }, cache).checkOnStartup()
        assertTrue(cache.lastFetchedAtMs() == nowMs)
        assertTrue(cache.loadJson()?.contains("\"latestVersionCode\": 4") == true)
    }
}
