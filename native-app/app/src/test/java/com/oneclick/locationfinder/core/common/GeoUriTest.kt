package com.oneclick.locationfinder.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.3.12 audit SEC-3: `geo:` label percent-encoding (pure JVM). Android's
 * Uri.encode leaves parentheses literal, which some maps apps mis-parse;
 * GeoUri must encode them (and everything outside RFC 3986 unreserved).
 */
class GeoUriTest {

    @Test
    fun `parentheses are percent-encoded inside labels`() {
        assertEquals("Rahim%20%28shop%29", GeoUri.encodeLabel("Rahim (shop)"))
        assertEquals("%28urgent%29", GeoUri.encodeLabel("(urgent)"))
    }

    @Test
    fun `rfc 3986 unreserved characters stay literal`() {
        assertEquals("a-b_c.d~e", GeoUri.encodeLabel("a-b_c.d~e"))
        assertEquals("ABCxyz019", GeoUri.encodeLabel("ABCxyz019"))
    }

    @Test
    fun `sub-delims and reserved characters are percent-encoded`() {
        assertEquals("a%2Cb%3Ac%2Fd%3Fe%23f%20g", GeoUri.encodeLabel("a,b:c/d?e#f g"))
        assertEquals("%26%3D%2B%40%25", GeoUri.encodeLabel("&=+@%"))
    }

    @Test
    fun `bangla labels are utf-8 percent-encoded`() {
        // রহিম = U+09B0 U+09B9 U+09BF U+09AE, three UTF-8 bytes each.
        assertEquals(
            "%E0%A6%B0%E0%A6%B9%E0%A6%BF%E0%A6%AE",
            GeoUri.encodeLabel("রহিম"),
        )
    }

    @Test
    fun `astral plane emoji encode as one utf-8 sequence`() {
        // 📍 = U+1F4CD -> F0 9F 93 8D (surrogate pair handled together).
        assertEquals("%F0%9F%93%8D", GeoUri.encodeLabel("📍"))
        assertEquals("shop%F0%9F%93%8D", GeoUri.encodeLabel("shop📍"))
    }

    @Test
    fun `view uri keeps exactly the two label delimiters literal`() {
        val uri = GeoUri.viewUri("23.810332", "90.412518", "Rahim (shop)")
        assertEquals(
            "geo:23.810332,90.412518?q=23.810332,90.412518(Rahim%20%28shop%29)",
            uri,
        )
        // Only the opening/closing label delimiters remain — never inside.
        assertEquals(1, uri.count { it == '(' })
        assertEquals(1, uri.count { it == ')' })
        val label = uri.substringAfter('(').substringBefore(')')
        assertFalse(label.contains("("))
        assertFalse(label.contains(")"))
        assertTrue(uri.startsWith("geo:23.810332,90.412518?q=23.810332,90.412518("))
    }

    @Test
    fun `view uri with bangla label is fully encodable`() {
        val uri = GeoUri.viewUri("23.810332", "90.412518", "রহিম ট্রেডার্স")
        assertTrue(uri.startsWith("geo:23.810332,90.412518?q=23.810332,90.412518("))
        assertTrue(uri.endsWith(")"))
        // No literal Bangla or space survives inside the URI.
        val label = uri.substringAfter('(').substringBeforeLast(')')
        assertFalse(label.any { it.code > 127 })
        assertFalse(label.contains(" "))
    }
}