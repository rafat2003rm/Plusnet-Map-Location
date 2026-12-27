package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.3.13: the SSRF-hardened link gate. HTTPS-only + strict host allowlist,
 * enforced on the initial URL AND every redirect hop before connecting.
 * Pure JVM (java.net.URI only) — no network is touched by these tests.
 */
class GoogleMapsLinkResolverHostTest {

    @Test
    fun `https google maps hosts are allowed`() {
        assertTrue(GoogleMapsLinkPolicy.isAllowedUrl("https://maps.app.goo.gl/9E4xK2mNqLpR"))
        assertTrue(GoogleMapsLinkPolicy.isAllowedUrl("https://goo.gl/maps/7xYz123AbC"))
        assertTrue(GoogleMapsLinkPolicy.isAllowedUrl("https://google.com/maps"))
        assertTrue(GoogleMapsLinkPolicy.isAllowedUrl("https://www.google.com/maps/@23.4,91.1,17z"))
        assertTrue(GoogleMapsLinkPolicy.isAllowedUrl("https://maps.google.com/?q=23.4,91.1"))
        assertTrue(GoogleMapsLinkPolicy.isAllowedUrl("https://m.google.com/maps"))
    }

    @Test
    fun `plain http is always rejected (https only)`() {
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("http://maps.app.goo.gl/9E4xK2mNqLpR"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("http://goo.gl/maps/7xY"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("http://www.google.com/maps"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("http://m.google.com/"))
    }

    @Test
    fun `non-google hosts are rejected (ssrf)`() {
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://evil.com/maps"))
        // Lookalike subdomain of an allowed host.
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://maps.app.goo.gl.evil.com/abc"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://goo.gl.evil.tld/maps"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://notgoogle.com/maps"))
        // Internal / loopback targets must never be reachable.
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://127.0.0.1/"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://localhost/maps"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://192.168.1.1/admin"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://10.0.0.1/"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://metadata.google.internal/"))
    }

    @Test
    fun `userinfo tricks are rejected`() {
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://goo.gl@evil.com/maps"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://maps.app.goo.gl:pass@evil.com/"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://user:pass@goo.gl/maps"))
    }

    @Test
    fun `ports other than the implicit 443 are rejected`() {
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://maps.app.goo.gl:8443/abc"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://goo.gl:80/maps"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://www.google.com:8080/maps"))
        assertTrue(GoogleMapsLinkPolicy.isAllowedUrl("https://goo.gl:443/maps"))
    }

    @Test
    fun `scheme and host casing are normalised`() {
        assertTrue(GoogleMapsLinkPolicy.isAllowedUrl("HTTPS://Maps.App.Goo.gl/9E4xK"))
        assertTrue(GoogleMapsLinkPolicy.isAllowedUrl("https://MAPS.GOOGLE.COM/maps"))
        assertTrue(GoogleMapsLinkPolicy.isAllowedUrl("https://M.Google.Com/maps"))
    }

    @Test
    fun `subdomains of allowed hosts that are not themselves allowlisted are rejected`() {
        // The allowlist is EXACT — www.goo.gl is not goo.gl, and
        // anything.google.evil.tld is not google.com.
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://www.goo.gl/maps/x"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://maps.app.goo.gl.evil.com/abc"))
    }

    @Test
    fun `trailing-dot hosts and malformed urls are rejected`() {
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://maps.app.goo.gl./abc"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https://maps.app.goo.gl:notaport/abc"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("https:///maps"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl(""))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("   "))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("not a url at all"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("ftp://goo.gl/maps/x"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("javascript:alert(1)"))
        assertFalse(GoogleMapsLinkPolicy.isAllowedUrl("//maps.app.goo.gl/abc"))
    }

    @Test
    fun `safety budgets are pinned (5 hops, 5 s timeouts, 64 KB body)`() {
        assertEquals(5, GoogleMapsLinkPolicy.MAX_REDIRECTS)
        assertEquals(5_000, GoogleMapsLinkPolicy.TIMEOUT_MS)
        assertEquals(64 * 1024, GoogleMapsLinkPolicy.MAX_BODY_BYTES)
    }
}