package com.oneclick.locationfinder.core.backup

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupSerializerTest {

    private fun entity(
        id: String = "a1b2",
        name: String = "রহিম ট্রেডার্স",
        lat: Double = 23.810332,
        lng: Double = 90.412518,
        phone: String = "",
        customerCode: String = "",
        floorFlat: String = "",
        boxInfo: String = "",
        isDraft: Boolean = false,
    ) = CustomerLocationEntity(
        id = id,
        name = name,
        latitude = lat,
        longitude = lng,
        accuracyMeters = 18f,
        gpsSource = "fused_gps",
        address = "Mirpur, Dhaka",
        notes = "সকালে ফোন করবেন \"urgent\"",
        category = "Shop",
        isDraft = isDraft,
        createdAt = 1_700_000_000_000L,
        updatedAt = 1_700_000_100_000L,
        phone = phone,
        customerCode = customerCode,
        floorFlat = floorFlat,
        boxInfo = boxInfo,
    )

    @Test
    fun `v3 plain backup round-trips including bangla and quotes`() {
        val original = entity()
        val json = BackupSerializer.buildBackupJson(listOf(original), exportedAt = 1_700_000_200_000L)

        val parsed = BackupSerializer.parse(json)

        assertEquals(3, parsed.sourceVersion)
        assertEquals(false, parsed.encrypted)
        assertEquals(1, parsed.locations.size)
        val raw = parsed.locations.single()
        assertEquals(original.id, raw.id)
        assertEquals(original.name, raw.name)
        assertEquals(original.latitude, raw.latitude, 0.0)
        assertEquals(original.longitude, raw.longitude, 0.0)
        assertEquals(18f, raw.accuracyMeters)
        assertEquals(original.notes, raw.notes)
        assertEquals(original.createdAt, raw.createdAt)
        assertEquals(original.updatedAt, raw.updatedAt)
    }

    @Test
    fun `v3 encrypted backup round-trips and wrong password fails`() {
        val json = BackupSerializer.buildBackupJson(listOf(entity()), exportedAt = 42L, password = "secret123")

        val parsed = BackupSerializer.parse(json, password = "secret123")
        assertEquals(true, parsed.encrypted)
        assertEquals("রহিম ট্রেডার্স", parsed.locations.single().name)

        try {
            BackupSerializer.parse(json, password = "wrong-password")
            fail("wrong password must fail GCM authentication")
        } catch (e: BackupParseException) {
            assertTrue(e.message!!.contains("password", ignoreCase = true))
        }

        try {
            BackupSerializer.parse(json)
            fail("encrypted backup without password must be refused")
        } catch (e: BackupParseException) {
            assertTrue(e.message!!.contains("password", ignoreCase = true))
        }
    }

    @Test
    fun `legacy v2 web backup imports via title lat lng aliases`() {
        // Shape produced by the v2 app's backupService (data.locations + users).
        val legacy = """
        {
          "app": "oneclick-location-finder",
          "kind": "backup",
          "version": 1,
          "exportedAt": 1700000000000,
          "encrypted": false,
          "data": {
            "users": [{"id":"u1","username":"admin","passwordHash":"x","role":"SUPER_ADMIN"}],
            "locations": [
              {"id":"loc-1","userId":"u1","title":"Old Customer","lat":23.810332,"lng":90.412518,
               "address":"Dhaka","notes":"legacy note","accuracyMeters":25.0,"source":"geolocation",
               "category":"Shop","favorite":true,"tags":[],"createdAt":1690000000000,"updatedAt":1690000000000},
              {"id":"loc-2","userId":"u1","title":"বাংলা দোকান","lat":24.0,"lng":91.0,
               "address":"","notes":"","createdAt":1690000001000,"updatedAt":1690000001000}
            ]
          }
        }
        """.trimIndent()

        val parsed = BackupSerializer.parse(legacy)

        assertEquals(1, parsed.sourceVersion)
        assertEquals(2, parsed.locations.size)
        val first = parsed.locations[0]
        assertEquals("Old Customer", first.name)
        assertEquals(23.810332, first.latitude, 0.0)
        assertEquals("geolocation", first.gpsSource)
        assertEquals(25f, first.accuracyMeters)
        assertEquals("বাংলা দোকান", parsed.locations[1].name)
        // Users (with password hashes) are ignored by the native importer.
        assertEquals("loc-1", first.toEntity().id)
        assertEquals(false, first.toEntity().isDraft)
    }

    @Test
    fun `invalid coordinates in a backup are skipped and counted`() {
        val json = BackupSerializer.buildBackupJson(listOf(entity()), exportedAt = 1L)
            .replace("23.810332", "0") // corrupt first latitude AND longitude? latitude only here
            .replace("90.412518", "0")

        val parsed = BackupSerializer.parse(json)
        assertEquals(1, parsed.skippedInvalid)
        assertEquals(0, parsed.locations.size)
    }

    @Test
    fun `foreign or damaged files are rejected`() {
        try {
            BackupSerializer.parse("""{"app":"other-app","version":3}""")
            fail("foreign file must be rejected")
        } catch (e: BackupParseException) {
            // expected
        }
        try {
            BackupSerializer.parse("not json at all")
            fail("non-JSON must be rejected")
        } catch (e: BackupParseException) {
            // expected
        }
    }

    @Test
    fun `phone round-trips in plain and encrypted backups`() {
        val original = entity(phone = "+880 1712-345678")
        val plain = BackupSerializer.buildBackupJson(listOf(original), exportedAt = 1L)
        assertTrue(plain.contains("\"phone\":\"+880 1712-345678\""))
        assertEquals("+880 1712-345678", BackupSerializer.parse(plain).locations.single().phone)
        assertEquals("+880 1712-345678", BackupSerializer.parse(plain).locations.single().toEntity().phone)

        val encrypted = BackupSerializer.buildBackupJson(listOf(original), exportedAt = 1L, password = "pw-12345")
        assertEquals(
            "+880 1712-345678",
            BackupSerializer.parse(encrypted, password = "pw-12345").locations.single().phone,
        )
    }

    @Test
    fun `isp identity fields round-trip and older backups default to empty values`() {
        val original = entity(
            customerCode = "rafat_net",
            floorFlat = "2nd Floor",
            boxInfo = "TJ-14, Port 3",
        )
        val json = BackupSerializer.buildBackupJson(listOf(original), exportedAt = 1L)
        val parsed = BackupSerializer.parse(json).locations.single()
        assertEquals("rafat_net", parsed.customerCode)
        assertEquals("2nd Floor", parsed.floorFlat)
        assertEquals("TJ-14, Port 3", parsed.boxInfo)
        assertEquals("rafat_net", parsed.toEntity().customerCode)

        val oldJson = """{"app":"plusnet-map-location","version":3,"exportedAt":1,"kind":"backup","encrypted":false,"locations":[{"id":"old","name":"Old","latitude":23.8,"longitude":90.4,"accuracyMeters":10,"gpsSource":"gps","address":"","notes":"","category":"","isDraft":false,"createdAt":1,"updatedAt":1}]}"""
        val oldParsed = BackupSerializer.parse(oldJson).locations.single()
        assertEquals("", oldParsed.customerCode)
        assertEquals("", oldParsed.floorFlat)
        assertEquals("", oldParsed.boxInfo)
    }

    @Test
    fun `backups written before phone existed import with empty phone`() {
        // Verbatim shape of a pre-v3.2.4 (schema v1 era) backup row: no phone key.
        val legacyJson = """{"app":"plusnet-map-location","version":3,"exportedAt":1700000200000,"kind":"backup","encrypted":false,"locations":[{"id":"a1b2","name":"Rahim","latitude":23.810332,"longitude":90.412518,"accuracyMeters":18,"gpsSource":"gps","address":"","notes":"","category":"","isDraft":false,"createdAt":1700000000000,"updatedAt":1700000000000}]}"""
        val parsed = BackupSerializer.parse(legacyJson)
        assertEquals("", parsed.locations.single().phone)
        assertEquals("", parsed.locations.single().toEntity().phone)
    }

    @Test
    fun `finalized pppoe only record keeps isDraft false through plain and encrypted backups`() {
        val original = entity(name = "", customerCode = "PNCM001", isDraft = false)

        val plain = BackupSerializer.parse(
            BackupSerializer.buildBackupJson(listOf(original), exportedAt = 1L),
        ).locations.single()
        val encrypted = BackupSerializer.parse(
            BackupSerializer.buildBackupJson(listOf(original), exportedAt = 1L, password = "pw-12345"),
            password = "pw-12345",
        ).locations.single()

        assertFalse(plain.toEntity().isDraft)
        assertFalse(encrypted.toEntity().isDraft)
        assertEquals("PNCM001", plain.toEntity().customerCode)
    }

    @Test
    fun `explicit draft state survives even with a nonblank name`() {
        val original = entity(name = "Draft label", isDraft = true)
        val parsed = BackupSerializer.parse(
            BackupSerializer.buildBackupJson(listOf(original), exportedAt = 1L),
        ).locations.single()

        assertTrue(parsed.toEntity().isDraft)
    }

    @Test
    fun `legacy backup without isDraft uses the name based fallback`() {
        val legacy = """{"app":"plusnet-map-location","version":3,"exportedAt":1,"kind":"backup","encrypted":false,"locations":[{"id":"legacy","name":"","latitude":23.8,"longitude":90.4,"accuracyMeters":10,"gpsSource":"gps","address":"","notes":"","category":"","createdAt":1,"updatedAt":1}]}"""
        val parsed = BackupSerializer.parse(legacy).locations.single()

        assertTrue(parsed.toEntity().isDraft)
    }

    @Test
    fun `deeply nested backup payload is rejected cleanly (v3_3_12 STB-1)`() {
        // The import path must surface a clean BackupParseException — never a
        // StackOverflowError — for a hostile file with extreme nesting.
        val deep = """{"app":"plusnet-map-location","version":3,"exportedAt":1,"encrypted":false,"locations":"""" +
            "[".repeat(5_000) + "]".repeat(5_000) + "}"
        try {
            BackupSerializer.parse(deep)
            fail("deeply nested backup must be rejected")
        } catch (e: BackupParseException) {
            assertTrue(e.message!!.isNotEmpty())
        }
    }

    @Test
    fun `base64 round-trips binary data`() {
        val bytes = ByteArray(256) { it.toByte() }
        val encoded = BackupCrypto.encodeBase64(bytes)
        val decoded = BackupCrypto.decodeBase64(encoded)
        assertTrue(bytes.contentEquals(decoded))
        // Known vector: "hello" -> aGVsbG8=
        assertEquals("aGVsbG8=", BackupCrypto.encodeBase64("hello".toByteArray(Charsets.UTF_8)))
        assertEquals("hello", String(BackupCrypto.decodeBase64("aGVsbG8="), Charsets.UTF_8))
    }
}
