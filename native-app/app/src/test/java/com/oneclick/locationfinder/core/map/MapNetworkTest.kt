package com.oneclick.locationfinder.core.map

import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Test

class MapNetworkTest {

    @Test
    fun `map tile requests use the identifying app user agent`() {
        val request = Request.Builder()
            .url("https://tile.openstreetmap.org/0/0/0.png")
            .build()

        val updated = withUserAgent(request)

        assertEquals(MapProviderConfig.USER_AGENT, updated.header("User-Agent"))
        assertEquals("PluswebLocation", updated.header("User-Agent")?.substringBefore('/'))
    }
}
