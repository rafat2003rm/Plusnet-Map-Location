package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.3.13: the paste-by-link parser contract — every priority level, the
 * WhatsApp-message extraction, short-link detection and the strict
 * coordinate validation gate (never (0,0), never out-of-range).
 */
class LocationInputParserTest {

    private fun parsed(result: LocationParseResult): LocationParseResult.Parsed =
        result as? LocationParseResult.Parsed
            ?: throw AssertionError("expected Parsed but was $result")

    private fun needsResolution(result: LocationParseResult): LocationParseResult.NeedsResolution =
        result as? LocationParseResult.NeedsResolution
            ?: throw AssertionError("expected NeedsResolution but was $result")

    // ---- Priority 1: exact Google Maps pin ----

    @Test
    fun `maps pin !3d !4d wins over the viewport in the same url`() {
        val result = parsed(
            LocationInputParser.parse(
                "https://www.google.com/maps/@23.467039,91.165739,17z/data=!3d23.467039!4d91.165739",
            ),
        )
        assertEquals(23.467039, result.latitude, 1e-9)
        assertEquals(91.165739, result.longitude, 1e-9)
        assertEquals(CoordinateParseSource.MAPS_PIN, result.source)
    }

    @Test
    fun `maps pin with negative coordinates parses`() {
        val result = parsed(LocationInputParser.parse("!3d-23.467039!4d-91.165739"))
        assertEquals(-23.467039, result.latitude, 1e-9)
        assertEquals(-91.165739, result.longitude, 1e-9)
        assertEquals(CoordinateParseSource.MAPS_PIN, result.source)
    }

    // ---- Priority 2: query params ----

    @Test
    fun `q parameter with plain comma parses`() {
        val result = parsed(
            LocationInputParser.parse("https://maps.google.com/?q=23.467039,91.165739"),
        )
        assertEquals(23.467039, result.latitude, 1e-9)
        assertEquals(91.165739, result.longitude, 1e-9)
        assertEquals(CoordinateParseSource.QUERY_PARAM, result.source)
    }

    @Test
    fun `percent-encoded comma in q parameter parses`() {
        val result = parsed(
            LocationInputParser.parse("https://www.google.com/maps?q=23.467039%2C91.165739"),
        )
        assertEquals(23.467039, result.latitude, 1e-9)
        assertEquals(91.165739, result.longitude, 1e-9)
        assertEquals(CoordinateParseSource.QUERY_PARAM, result.source)
    }

    @Test
    fun `query ll destination and center parameters all parse`() {
        val ll = parsed(LocationInputParser.parse("https://maps.google.com/?ll=23.467,91.165&z=17"))
        assertEquals(23.467, ll.latitude, 1e-9)
        assertEquals(91.165, ll.longitude, 1e-9)
        val query = parsed(LocationInputParser.parse("?query=23.467039,91.165739"))
        assertEquals(23.467039, query.latitude, 1e-9)
        val destination = parsed(LocationInputParser.parse("?destination=23.467039,91.165739"))
        assertEquals(91.165739, destination.longitude, 1e-9)
        val center = parsed(LocationInputParser.parse("?center=23.467039,91.165739"))
        assertEquals(23.467039, center.latitude, 1e-9)
    }

    @Test
    fun `q parameter with a trailing place id still parses the coordinates`() {
        val result = parsed(
            LocationInputParser.parse("https://maps.google.com/?q=23.467039,91.165739(Rahim%20Shop)"),
        )
        assertEquals(23.467039, result.latitude, 1e-9)
        assertEquals(91.165739, result.longitude, 1e-9)
    }

    // ---- Priority 3: viewport fallback ----

    @Test
    fun `viewport at-pattern parses when no coordinate param exists`() {
        val result = parsed(
            LocationInputParser.parse("https://www.google.com/maps/place/Dhaka/@23.780573,90.407440,15z"),
        )
        assertEquals(23.780573, result.latitude, 1e-9)
        assertEquals(90.407440, result.longitude, 1e-9)
        assertEquals(CoordinateParseSource.VIEWPORT, result.source)
    }

    // ---- Priority 4: DMS ----

    @Test
    fun `full dms with degrees minutes seconds and hemispheres parses`() {
        val result = parsed(LocationInputParser.parse("""23°28'01.3"N 91°09'56.7"E"""))
        assertEquals(CoordinateParseSource.DMS, result.source)
        // 23 + 28/60 + 1.3/3600
        assertEquals(23.4670277, result.latitude, 1e-6)
        // 91 + 9/60 + 56.7/3600
        assertEquals(91.1657500, result.longitude, 1e-6)
    }

    @Test
    fun `decimal degrees with hemisphere letters parses`() {
        val result = parsed(LocationInputParser.parse("23.4670° N, 91.1657° E"))
        assertEquals(CoordinateParseSource.DMS, result.source)
        assertEquals(23.4670, result.latitude, 1e-6)
        assertEquals(91.1657, result.longitude, 1e-6)
    }

    @Test
    fun `southern and western hemispheres produce negative coordinates`() {
        val result = parsed(LocationInputParser.parse("""33°51'54"S 151°12'26"W"""))
        assertTrue(result.latitude < 0.0)
        assertTrue(result.longitude < 0.0)
        assertEquals(-33.865, result.latitude, 1e-3)
        assertEquals(-151.2072, result.longitude, 1e-3)
    }

    // ---- Priority 5: raw decimal pairs ----

    @Test
    fun `comma separated raw pair parses`() {
        val result = parsed(LocationInputParser.parse("23.467039, 91.165739"))
        assertEquals(23.467039, result.latitude, 1e-9)
        assertEquals(91.165739, result.longitude, 1e-9)
        assertEquals(CoordinateParseSource.RAW_PAIR, result.source)
    }

    @Test
    fun `space separated raw pair parses`() {
        val result = parsed(LocationInputParser.parse("23.467039 91.165739"))
        assertEquals(23.467039, result.latitude, 1e-9)
        assertEquals(91.165739, result.longitude, 1e-9)
        assertEquals(CoordinateParseSource.RAW_PAIR, result.source)
    }

    @Test
    fun `semicolon separated raw pair parses`() {
        val result = parsed(LocationInputParser.parse("23.467039;91.165739"))
        assertEquals(23.467039, result.latitude, 1e-9)
        assertEquals(91.165739, result.longitude, 1e-9)
    }

    @Test
    fun `integer-only pairs never match (avoids message-text false positives)`() {
        // "Room 12, Flat 3" and plain integers are not coordinates.
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("Room 12, Flat 3"))
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("call 01712 345678"))
    }

    // ---- WhatsApp message extraction ----

    @Test
    fun `coordinates inside a bangla whatsapp message are extracted`() {
        val result = parsed(
            LocationInputParser.parse(
                "আসসালামু আলাইকুম! লোকেশন: 23.467039, 91.165739 — দ্রুত চলে আসবেন। রুম ১২, ফ্ল্যাট ৩।",
            ),
        )
        assertEquals(23.467039, result.latitude, 1e-9)
        assertEquals(91.165739, result.longitude, 1e-9)
        assertEquals(CoordinateParseSource.RAW_PAIR, result.source)
    }

    @Test
    fun `direct coordinates in a message beat a short link in the same message`() {
        val result = parsed(
            LocationInputParser.parse(
                "Check this: https://maps.app.goo.gl/AbC123xYz — approximate pin 23.467039, 91.165739",
            ),
        )
        assertEquals(23.467039, result.latitude, 1e-9)
        assertEquals(91.165739, result.longitude, 1e-9)
    }

    // ---- Short-link detection ----

    @Test
    fun `maps app goo gl short link needs resolution`() {
        val result = needsResolution(
            LocationInputParser.parse("https://maps.app.goo.gl/9E4xK2mNqLpR"),
        )
        assertEquals("https://maps.app.goo.gl/9E4xK2mNqLpR", result.url)
    }

    @Test
    fun `goo gl maps short link needs resolution`() {
        val result = needsResolution(
            LocationInputParser.parse("https://goo.gl/maps/7xYz123AbC"),
        )
        assertTrue(result.url.startsWith("https://goo.gl/maps/"))
    }

    @Test
    fun `short link embedded in text is detected without trailing words`() {
        val result = needsResolution(
            LocationInputParser.parse("দ্রুত লিংক: https://maps.app.goo.gl/AbC123 — দেখুন"),
        )
        assertEquals("https://maps.app.goo.gl/AbC123", result.url)
    }

    @Test
    fun `http short link is still flagged for the resolver (which rejects it honestly)`() {
        val result = needsResolution(
            LocationInputParser.parse("http://maps.app.goo.gl/AbC123"),
        )
        assertEquals("http://maps.app.goo.gl/AbC123", result.url)
    }

    // ---- Strict validation gate ----

    @Test
    fun `zero zero coordinates are rejected everywhere`() {
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("0.0, 0.0"))
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("!3d0.0!4d0.0"))
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("?q=0.0,0.0"))
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("/@0.0,0.0"))
    }

    @Test
    fun `out-of-range coordinates are rejected and fall through`() {
        // Latitude 91.5 is invalid; the pair must not be returned.
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("91.5, 23.5"))
        // Longitude 181.0 is invalid.
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("23.5, 181.0"))
        // An invalid pin falls through to a valid raw pair later in the text.
        val result = parsed(
            LocationInputParser.parse("!3d999.0!4d999.0 but really 23.467039, 91.165739"),
        )
        assertEquals(23.467039, result.latitude, 1e-9)
        assertEquals(CoordinateParseSource.RAW_PAIR, result.source)
    }

    @Test
    fun `dms with malformed minutes or seconds is rejected`() {
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("""23°75'00"N 91°09'56"E"""))
    }

    @Test
    fun `blank and junk text yield NotFound`() {
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse(""))
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("   \n "))
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("no coordinates here at all"))
        assertEquals(LocationParseResult.NotFound, LocationInputParser.parse("NaN, Infinity"))
    }
}