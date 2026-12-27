package com.oneclick.locationfinder.core.data

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.3.13 zero-server team sync: the pure merge contract — zero duplicates
 * on normalized PPPoE IDs, field-level non-destructive fill, newer-record
 * conflict resolution, protected local photos and immutable finalized
 * coordinates.
 */
class CustomerMergePolicyTest {

    private fun entity(
        id: String = "row-a",
        name: String = "",
        lat: Double = 23.467039,
        lng: Double = 91.165739,
        accuracy: Float? = 8f,
        source: String = "fused_gps",
        phone: String = "",
        customerCode: String = "",
        floorFlat: String = "",
        boxInfo: String = "",
        address: String = "",
        notes: String = "",
        category: String = "",
        photoPath: String = "",
        isDraft: Boolean = false,
        createdAt: Long = 1_000L,
        updatedAt: Long = 1_000L,
    ) = CustomerLocationEntity(
        id = id,
        name = name,
        latitude = lat,
        longitude = lng,
        accuracyMeters = accuracy,
        gpsSource = source,
        address = address,
        notes = notes,
        category = category,
        isDraft = isDraft,
        createdAt = createdAt,
        updatedAt = updatedAt,
        phone = phone,
        customerCode = customerCode,
        floorFlat = floorFlat,
        boxInfo = boxInfo,
        photoPath = photoPath,
    )

    @Test
    fun `identity key normalises the code and falls back to the row id`() {
        assertEquals(
            "code:pncm059",
            CustomerMergePolicy.identityKey(entity(customerCode = " PNCM-059 ")),
        )
        assertEquals(
            "code:pncm059",
            CustomerMergePolicy.identityKey(entity(customerCode = "pncm 059")),
        )
        assertEquals("id:row-x", CustomerMergePolicy.identityKey(entity(id = "row-x")))
    }

    @Test
    fun `PNCM059 vs pncm-059 merges into the existing row without a duplicate`() {
        val existing = entity(
            id = "row-a", customerCode = "PNCM059", name = "Rahim", phone = "01711",
        )
        // Different separator form + a conflicting name + one genuinely new
        // field (boxInfo), so the merge has something to apply.
        val incoming = entity(
            id = "row-b", customerCode = "pncm-059", name = "Rahim Traders",
            phone = "", boxInfo = "BOX-5",
        )

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        assertEquals(0, plan.inserted)
        assertEquals(1, plan.merged)
        assertEquals(0, plan.unchanged)
        assertEquals(1, plan.toUpdate.size)
        assertEquals(0, plan.toInsert.size)
        val merged = plan.toUpdate.single()
        // The existing row is updated in place — never a second row.
        assertEquals("row-a", merged.id)
        // Existing display text wins on a tie; existing populated values stay.
        assertEquals("PNCM059", merged.customerCode)
        assertEquals("Rahim", merged.name)
        assertEquals("01711", merged.phone)
        // The genuinely new field is filled.
        assertEquals("BOX-5", merged.boxInfo)
    }

    @Test
    fun `all-blank incoming can never modify a populated existing row`() {
        val existing = entity(
            id = "row-a", customerCode = "PNCM059", name = "Rahim",
            phone = "01711", boxInfo = "BOX-12", floorFlat = "3A",
            address = "Mirpur 10", notes = "night visit", category = "Broadband",
        )
        val incoming = entity(
            id = "row-b", customerCode = "PNCM059", name = "", phone = "",
            boxInfo = "", floorFlat = "", address = "", notes = "", category = "",
        )

        // Nothing to fill and nothing to conflict → the row is untouched and
        // honestly reported as unchanged (no write at all).
        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))
        assertEquals(1, plan.unchanged)
        assertEquals(0, plan.merged)
        assertEquals(0, plan.inserted)
        assertTrue(plan.toUpdate.isEmpty())
        assertTrue(plan.toInsert.isEmpty())
    }

    @Test
    fun `blank incoming fields never wipe populated existing phone box or name`() {
        val existing = entity(
            id = "row-a", customerCode = "PNCM059", name = "Rahim",
            phone = "01711", boxInfo = "BOX-12", floorFlat = "3A",
            address = "Mirpur 10", notes = "night visit", category = "",
        )
        // Incoming brings ONE genuinely new field (category) while leaving
        // every protected field blank — the merge must fill the new field
        // and keep every populated existing value exactly as it was.
        val incoming = entity(
            id = "row-b", customerCode = "PNCM059", name = "", phone = "",
            boxInfo = "", floorFlat = "", address = "", notes = "",
            category = "Broadband",
        )

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        val merged = plan.toUpdate.single()
        assertEquals("Rahim", merged.name)
        assertEquals("01711", merged.phone)
        assertEquals("BOX-12", merged.boxInfo)
        assertEquals("3A", merged.floorFlat)
        assertEquals("Mirpur 10", merged.address)
        assertEquals("night visit", merged.notes)
        assertEquals("Broadband", merged.category)
    }

    @Test
    fun `blank existing fields are filled from incoming`() {
        val existing = entity(
            id = "row-a", customerCode = "PNCM059", name = "", phone = "", boxInfo = "",
        )
        val incoming = entity(
            id = "row-b", customerCode = "pncm 059", name = "Karim",
            phone = "01811", boxInfo = "BOX-9",
        )

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        val merged = plan.toUpdate.single()
        assertEquals("Karim", merged.name)
        assertEquals("01811", merged.phone)
        assertEquals("BOX-9", merged.boxInfo)
    }

    @Test
    fun `newer updatedAt wins conflicting fields`() {
        val existing = entity(
            id = "row-a", customerCode = "PNCM059", name = "Old Name",
            phone = "000", boxInfo = "OLD-BOX", updatedAt = 1_000L,
        )
        val incoming = entity(
            id = "row-b", customerCode = "PNCM059", name = "New Name",
            phone = "111", boxInfo = "NEW-BOX", updatedAt = 2_000L,
        )

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        val merged = plan.toUpdate.single()
        assertEquals("New Name", merged.name)
        assertEquals("111", merged.phone)
        assertEquals("NEW-BOX", merged.boxInfo)
        assertEquals(2_000L, merged.updatedAt)
    }

    @Test
    fun `older incoming never overrides a newer existing record (unchanged)`() {
        val existing = entity(
            id = "row-a", customerCode = "PNCM059", name = "New Name", updatedAt = 5_000L,
        )
        val incoming = entity(
            id = "row-b", customerCode = "PNCM059", name = "Old Name", updatedAt = 1_000L,
        )

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        // Every field resolves to the existing value and updatedAt stays the
        // max — the merge is a no-op, reported honestly as unchanged.
        assertEquals(1, plan.unchanged)
        assertEquals(0, plan.merged)
        assertEquals(0, plan.toUpdate.size)
    }

    @Test
    fun `identical re-import is unchanged with no writes`() {
        val existing = entity(
            id = "row-a", customerCode = "PNCM059", name = "Rahim", phone = "01711",
        )
        val incoming = existing.copy(id = "row-b")

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        assertEquals(0, plan.inserted)
        assertEquals(0, plan.merged)
        assertEquals(1, plan.unchanged)
    }

    @Test
    fun `local photo path is always preserved`() {
        val existing = entity(
            id = "row-a", customerCode = "PNCM059", photoPath = "/data/local/gate.webp",
        )
        // Incoming differs in name (so a real merge happens) AND carries a
        // foreign photoPath — the local one must survive untouched.
        val incoming = entity(
            id = "row-b", customerCode = "PNCM059", name = "Rahim",
            photoPath = "/other/pole.webp",
        )

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        val merged = plan.toUpdate.single()
        assertEquals("Rahim", merged.name)
        assertEquals("/data/local/gate.webp", merged.photoPath)
    }

    @Test
    fun `finalized existing coordinates are immutable even when incoming differs`() {
        val existing = entity(
            id = "row-a", customerCode = "PNCM059", name = "Rahim",
            lat = 23.1, lng = 91.1, accuracy = 5f, source = "fused_gps", isDraft = false,
        )
        // Incoming brings a different coordinate + accuracy + a new field
        // (phone), so a real merge happens — the finalized coordinate must
        // still be kept exactly as it is.
        val incoming = entity(
            id = "row-b", customerCode = "PNCM059", name = "",
            lat = 23.9, lng = 91.9, accuracy = 3f, source = "gps",
            phone = "01999", isDraft = false,
        )

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        val merged = plan.toUpdate.single()
        assertEquals(23.1, merged.latitude, 1e-9)
        assertEquals(91.1, merged.longitude, 1e-9)
        assertEquals(5f, merged.accuracyMeters)
        assertEquals("fused_gps", merged.gpsSource)
        assertFalse(merged.isDraft)
        // The non-conflicting new field is still filled.
        assertEquals("01999", merged.phone)
    }

    @Test
    fun `draft existing adopts incoming coordinates and finalizes with it`() {
        // Same row id (a backup round-trip of the same draft) — the id
        // fallback matches because neither side carries a code yet.
        val existing = entity(
            id = "same-id", name = "", lat = 23.1, lng = 91.1, accuracy = null,
            source = "pasted_coords", isDraft = true,
        )
        val incoming = entity(
            id = "same-id", name = "Rahim", lat = 23.9, lng = 91.9, accuracy = 4f,
            source = "fused_gps", isDraft = false, createdAt = 900L, updatedAt = 2_000L,
        )

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        val merged = plan.toUpdate.single()
        assertEquals(23.9, merged.latitude, 1e-9)
        assertEquals(91.9, merged.longitude, 1e-9)
        assertEquals(4f, merged.accuracyMeters)
        assertEquals("fused_gps", merged.gpsSource)
        assertEquals("Rahim", merged.name)
        // Finalized as soon as either side is finalized.
        assertFalse(merged.isDraft)
        // createdAt stays the local record's timeline.
        assertEquals(1_000L, merged.createdAt)
    }

    @Test
    fun `different pppoe codes are different customers (insert, never merge)`() {
        val existing = entity(id = "row-a", customerCode = "PNCM059")
        val incoming = entity(id = "row-b", customerCode = "PNCM060")

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        assertEquals(1, plan.inserted)
        assertEquals(0, plan.merged)
        assertEquals("PNCM060", plan.toInsert.single().customerCode)
    }

    @Test
    fun `id collision with a different code gets a fresh id instead of crashing`() {
        val existing = entity(id = "shared-id", customerCode = "PNCM059")
        val incoming = entity(id = "shared-id", customerCode = "OTHER-1")

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        assertEquals(1, plan.inserted)
        assertNotEquals("shared-id", plan.toInsert.single().id)
    }

    @Test
    fun `two incoming rows sharing one code merge into a single insert`() {
        val first = entity(id = "x", customerCode = "PNCM059", name = "", phone = "111")
        val second = entity(id = "y", customerCode = "pncm-059", name = "Rahim", phone = "")

        val plan = CustomerMergePolicy.planMerge(emptyList(), listOf(first, second))

        assertEquals(1, plan.inserted)
        val row = plan.toInsert.single()
        assertEquals("111", row.phone)
        assertEquals("Rahim", row.name)
    }

    @Test
    fun `unmatched incoming rows are inserted as-is`() {
        val existing = entity(id = "row-a", customerCode = "PNCM059")
        val incoming = entity(id = "row-b", customerCode = "PNCM077", name = "New Guy")

        val plan = CustomerMergePolicy.planMerge(listOf(existing), listOf(incoming))

        assertEquals(1, plan.inserted)
        assertEquals(0, plan.merged)
        assertEquals(0, plan.unchanged)
        assertEquals("row-b", plan.toInsert.single().id)
    }
}