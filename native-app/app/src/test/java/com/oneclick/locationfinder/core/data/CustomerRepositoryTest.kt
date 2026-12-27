package com.oneclick.locationfinder.core.data

import com.oneclick.locationfinder.core.database.CustomerLocationDao
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.location.LocationFix
import com.oneclick.locationfinder.core.photo.CustomerPhotoManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** In-memory DAO double — exercises repository business rules on the JVM. */
private class RecordingPhotoManager : CustomerPhotoManager {
    val deletedPaths = mutableListOf<String>()

    override suspend fun delete(path: String) {
        deletedPaths += path
    }
}

private class FakeDao : CustomerLocationDao {
    val rows = mutableListOf<CustomerLocationEntity>()

    private fun sorted(newest: Boolean) =
        if (newest) rows.sortedByDescending { it.createdAt } else rows.sortedBy { it.createdAt }

    override fun observeAllNewestFirst(): Flow<List<CustomerLocationEntity>> = flowOf(sorted(true))
    override fun observeAllOldestFirst(): Flow<List<CustomerLocationEntity>> = flowOf(sorted(false))
    override fun observeDrafts(): Flow<List<CustomerLocationEntity>> =
        flowOf(rows.filter { it.isDraft }.sortedByDescending { it.createdAt })

    private fun search(query: String, from: Long, to: Long, newest: Boolean) = flowOf(
        sorted(newest).filter {
            it.createdAt in from..to &&
                (query.isBlank() || it.name.contains(query, true) || it.notes.contains(query, true) ||
                    it.customerCode.contains(query, true) || it.floorFlat.contains(query, true) ||
                    it.boxInfo.contains(query, true))
        }
    )

    override fun observeSearchNewestFirst(query: String, fromMillis: Long, toMillis: Long) =
        search(query, fromMillis, toMillis, true)

    override fun observeSearchOldestFirst(query: String, fromMillis: Long, toMillis: Long) =
        search(query, fromMillis, toMillis, false)

    override fun observeTotalCount(): Flow<Int> = flowOf(rows.size)
    override fun observeCountSince(sinceMillis: Long): Flow<Int> =
        flowOf(rows.count { it.createdAt >= sinceMillis })

    override suspend fun countInRange(fromMillis: Long, toMillis: Long): Int =
        rows.count { it.createdAt in fromMillis..toMillis }

    override suspend fun getById(id: String): CustomerLocationEntity? = rows.firstOrNull { it.id == id }
    override fun observeById(id: String): Flow<CustomerLocationEntity?> = flowOf(getByIdUnchecked(id))
    private fun getByIdUnchecked(id: String) = rows.firstOrNull { it.id == id }

    override suspend fun getInRange(fromMillis: Long, toMillis: Long): List<CustomerLocationEntity> =
        rows.filter { it.createdAt in fromMillis..toMillis }.sortedBy { it.createdAt }

    // Mirrors SQLite semantics: a negative LIMIT means "no limit".
    override suspend fun getInRangeLimited(
        fromMillis: Long,
        toMillis: Long,
        limit: Int,
    ): List<CustomerLocationEntity> {
        val sorted = rows.filter { it.createdAt in fromMillis..toMillis }
            .sortedBy { it.createdAt }
        return if (limit < 0) sorted else sorted.take(limit)
    }

    override suspend fun getAllOnce(): List<CustomerLocationEntity> = rows.toList()

    override suspend fun getAllPhotoPaths(): List<String> =
        rows.map { it.photoPath }.filter { it.isNotBlank() }

    override suspend fun insert(entity: CustomerLocationEntity) {
        check(rows.none { it.id == entity.id }) { "duplicate id" }
        rows += entity
    }

    override suspend fun insertAll(entities: List<CustomerLocationEntity>) {
        entities.forEach { rows += it }
    }

    // v3.3.13 smart merge: full-row update by primary key (the interface's
    // default applyMergePlan composes insertAll + updateAll, so the fake
    // exercises the exact same write path as Room).
    override suspend fun updateAll(entity: CustomerLocationEntity) {
        val i = rows.indexOfFirst { it.id == entity.id }
        check(i >= 0) { "updateAll on a missing row: ${entity.id}" }
        rows[i] = entity
    }

    override suspend fun completeDraft(
        id: String,
        name: String,
        notes: String,
        category: String,
        phone: String,
        customerCode: String,
        floorFlat: String,
        boxInfo: String,
        photoPath: String,
        updatedAt: Long,
    ): Int {
        val i = rows.indexOfFirst { it.id == id && it.isDraft }
        if (i < 0) return 0
        rows[i] = rows[i].copy(
            name = name,
            notes = notes,
            category = category,
            phone = phone,
            customerCode = customerCode,
            floorFlat = floorFlat,
            boxInfo = boxInfo,
            photoPath = photoPath,
            isDraft = false,
            updatedAt = updatedAt,
        )
        return 1
    }

    override suspend fun updateDetails(
        id: String,
        name: String,
        notes: String,
        category: String,
        address: String,
        phone: String,
        customerCode: String,
        floorFlat: String,
        boxInfo: String,
        photoPath: String,
        updatedAt: Long,
    ): Int {
        val i = rows.indexOfFirst { it.id == id }
        if (i < 0) return 0
        rows[i] = rows[i].copy(
            name = name,
            notes = notes,
            category = category,
            address = address,
            phone = phone,
            customerCode = customerCode,
            floorFlat = floorFlat,
            boxInfo = boxInfo,
            photoPath = photoPath,
            isDraft = false,
            updatedAt = updatedAt,
        )
        return 1
    }

    override suspend fun updateAddress(id: String, address: String, updatedAt: Long) {
        val i = rows.indexOfFirst { it.id == id }
        if (i >= 0) rows[i] = rows[i].copy(address = address, updatedAt = updatedAt)
    }

    override suspend fun updatePhotoPath(id: String, photoPath: String, updatedAt: Long): Int {
        val i = rows.indexOfFirst { it.id == id }
        if (i < 0) return 0
        rows[i] = rows[i].copy(photoPath = photoPath, updatedAt = updatedAt)
        return 1
    }

    override suspend fun updateDraftRefinement(
        id: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        updatedAt: Long,
    ): Int {
        val i = rows.indexOfFirst { it.id == id && it.isDraft }
        if (i < 0) return 0
        rows[i] = rows[i].copy(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracyMeters,
            updatedAt = updatedAt,
        )
        return 1
    }

    override suspend fun updateDraftCoordinates(
        id: String, latitude: Double, longitude: Double, updatedAt: Long,
    ): Int {
        val i = rows.indexOfFirst { it.id == id && it.isDraft }
        if (i < 0) return 0
        rows[i] = rows[i].copy(
            latitude = latitude, longitude = longitude, gpsSource = "pin_adjusted", updatedAt = updatedAt,
        )
        return 1
    }

    override suspend fun deleteById(id: String) {
        rows.removeAll { it.id == id }
    }
}

class CustomerRepositoryTest {

    private fun fix(lat: Double = 23.810332, lng: Double = 90.412518) = LocationFix(
        latitude = lat,
        longitude = lng,
        accuracyMeters = 14f,
        source = "fused_gps",
        fixTimeMillis = 5_000L,
        elapsedRealtimeNanos = 5_000_000_000L,
    )

    private fun entity(
        id: String,
        name: String,
        lat: Double,
        lng: Double,
        createdAt: Long = 1_000L,
        customerCode: String = "",
        isDraft: Boolean = false,
    ) = CustomerLocationEntity(
        id = id, name = name, latitude = lat, longitude = lng, accuracyMeters = 10f,
        gpsSource = "gps", isDraft = isDraft, createdAt = createdAt, updatedAt = createdAt,
        customerCode = customerCode,
    )

    @Test
    fun `draft is persisted immediately before any name exists`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)

        val draft = repo.createDraft(fix(), nowMillis = 5_000L)

        // The coordinates are durable NOW — this is the data-loss guarantee.
        assertEquals(1, dao.rows.size)
        assertEquals(draft.id, dao.rows.single().id)
        assertTrue(draft.isDraft)
        assertEquals("", draft.name)
        assertEquals(23.810332, draft.latitude, 0.0)
        assertEquals(90.412518, draft.longitude, 0.0)
        assertEquals(14f, draft.accuracyMeters)
        assertEquals("fused_gps", draft.gpsSource)
    }

    @Test
    fun `blank name is allowed but blank customerCode is rejected`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val draft = repo.createDraft(fix(), nowMillis = 5_000L)

        // Blank customerCode should be rejected
        try {
            repo.completeDraft(draft.id, "Rahim Traders", "", "", customerCode = "   ")
            fail("blank customerCode must be rejected")
        } catch (e: IllegalArgumentException) {
            // expected
        }
        val still = dao.rows.single()
        assertTrue(still.isDraft)
        assertEquals("", still.name)
        assertEquals(23.810332, still.latitude, 0.0)

        // Blank name with valid customerCode should succeed
        val named = repo.completeDraft(draft.id, "   ", "Visit done", "Shop", customerCode = "rafat_net", nowMillis = 9_000L)
        assertFalse(named.isDraft)
        assertEquals("", named.name) // blank name allowed
        assertEquals("rafat_net", named.customerCode)
        assertEquals(9_000L, named.updatedAt)
        // Coordinates untouched by naming.
        assertEquals(23.810332, dao.rows.single().latitude, 0.0)
        assertEquals(90.412518, dao.rows.single().longitude, 0.0)
    }

    @Test
    fun `zero coordinates are never saved as a draft`() = runBlocking {
        val repo = CustomerRepository(FakeDao())
        try {
            repo.createDraft(fix(lat = 0.0, lng = 0.0))
            fail("0,0 must be rejected")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `updateDetails edits text fields only`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val draft = repo.createDraft(fix(), nowMillis = 5_000L)
        repo.completeDraft(
            draft.id,
            "Old Name",
            "",
            "",
            nowMillis = 6_000L,
            customerCode = "rafat_net",
        )

        val updated = repo.updateDetails(
            draft.id,
            "New Name",
            "notes",
            "Office",
            "Dhaka",
            nowMillis = 7_000L,
            customerCode = "rafat_net",
        )
        assertEquals("New Name", updated.name)
        assertEquals("Dhaka", updated.address)
        assertEquals(23.810332, updated.latitude, 0.0)
        assertEquals(5_000L, updated.createdAt)
        assertEquals(7_000L, updated.updatedAt)
    }

    @Test
    fun `isp identity fields persist through draft completion and normal edits`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val draft = repo.createDraft(fix(), nowMillis = 5_000L)

        val completed = repo.completeDraft(
            id = draft.id,
            name = "Rahim Traders",
            notes = "",
            category = "",
            phone = "01712345678",
            nowMillis = 6_000L,
            customerCode = "rafat_net",
            floorFlat = "2nd Floor",
            boxInfo = "TJ-14, Port 3",
        )

        assertEquals("rafat_net", completed.customerCode)
        assertEquals("2nd Floor", completed.floorFlat)
        assertEquals("TJ-14, Port 3", completed.boxInfo)
        assertEquals("rafat_net", dao.rows.single().customerCode)

        val updated = repo.updateDetails(
            id = draft.id,
            name = "Rahim Traders",
            notes = "",
            category = "",
            address = "Dhaka",
            phone = "",
            nowMillis = 7_000L,
            customerCode = "ISP-1042",
            floorFlat = "Left Window",
            boxInfo = "TJ-22",
        )
        assertEquals("ISP-1042", updated.customerCode)
        assertEquals("Left Window", updated.floorFlat)
        assertEquals("TJ-22", updated.boxInfo)
    }

    @Test
    fun `pppoe only customer save with blank name succeeds`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val draft = repo.createDraft(fix(), nowMillis = 5_000L)

        val completed = repo.completeDraft(
            id = draft.id,
            name = "",
            notes = "",
            category = "",
            customerCode = "rafat_net",
            nowMillis = 6_000L,
        )

        assertFalse(completed.isDraft)
        assertEquals("", completed.name)
        assertEquals("rafat_net", completed.customerCode)
        assertEquals(6_000L, completed.updatedAt)
    }

    @Test
    fun `finalized record cannot be finalized again or overwritten`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val draft = repo.createDraft(fix(), nowMillis = 5_000L)
        repo.completeDraft(
            draft.id,
            "",
            "",
            "",
            customerCode = "PNCM001",
            nowMillis = 6_000L,
        )

        try {
            repo.completeDraft(
                draft.id,
                "Changed",
                "",
                "",
                customerCode = "PNCM001",
                nowMillis = 7_000L,
            )
            fail("finalized record must not be overwritten by completeDraft")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("already finalized"))
        }

        val stored = dao.rows.single()
        assertFalse(stored.isDraft)
        assertEquals("", stored.name)
        assertEquals("PNCM001", stored.customerCode)
        assertEquals(6_000L, stored.updatedAt)
    }

    @Test
    fun `duplicate detection matches on customerCode case-insensitive`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val draft = repo.createDraft(fix(), nowMillis = 5_000L)
        repo.completeDraft(draft.id, "Existing", "", "", customerCode = "RAFAT_NET", nowMillis = 6_000L)

        // Same customerCode different case should be detected as duplicate
        val duplicate = repo.findDuplicate("New Name", 23.810332, 90.412518, "rafat_net", excludeId = null)
        assertNotNull(duplicate)
        assertEquals("RAFAT_NET", duplicate?.customerCode)

        // Different customerCode should not be duplicate
        val notDuplicate = repo.findDuplicate("New Name", 23.810332, 90.412518, "OTHER_CODE", excludeId = null)
        assertNull(notDuplicate)
    }

    @Test
    fun `duplicate detection collides across separator variants (v3_3_7 H-1)`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val draft = repo.createDraft(fix(), nowMillis = 5_000L)
        repo.completeDraft(draft.id, "Existing", "", "", customerCode = "PNCM-059", nowMillis = 6_000L)

        // The display text stays exactly as typed (zero migration) …
        assertEquals("PNCM-059", dao.rows.single().customerCode)

        // … but every separator/case variant collides as the same customer.
        assertNotNull(
            repo.findDuplicate("New Name", 23.810332, 90.412518, "PNCM059", excludeId = null),
        )
        assertNotNull(
            repo.findDuplicate("New Name", 23.810332, 90.412518, "pncm 059", excludeId = null),
        )
        assertNotNull(
            repo.findDuplicate("New Name", 23.810332, 90.412518, "pncm_059", excludeId = null),
        )
        assertNull(
            repo.findDuplicate("New Name", 23.810332, 90.412518, "PNCM060", excludeId = null),
        )
    }

    @Test
    fun `import skips separator-variant duplicates of the same customer code (v3_3_7 H-1)`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        dao.rows += entity("existing-1", "", 23.810332, 90.412518, customerCode = "PNCM059")

        val result = repo.importLocations(
            listOf(entity("incoming-1", "", 23.810332, 90.412518, customerCode = "pncm-059")),
        )

        assertEquals(0, result.imported)
        assertEquals(1, result.skippedDuplicates)
        assertNull(dao.rows.firstOrNull { it.id == "incoming-1" })
    }

    @Test
    fun `legacy record without customerCode falls back to name matching`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        // Legacy record without customerCode
        dao.rows += entity("legacy-1", "Legacy Customer", 23.810332, 90.412518, createdAt = 1_000L).copy(customerCode = "")

        // Should match on name+coordinates when no customerCode provided
        val duplicate = repo.findDuplicate("legacy customer", 23.810332, 90.412518, customerCode = "", excludeId = null)
        assertNotNull(duplicate)
        assertEquals("Legacy Customer", duplicate?.name)
        assertEquals("", duplicate?.customerCode)

        // Different name should not match
        val notDuplicate = repo.findDuplicate("Other Name", 23.810332, 90.412518, customerCode = "", excludeId = null)
        assertNull(notDuplicate)
    }

    @Test
    fun `updateDetails requires customerCode`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val draft = repo.createDraft(fix(), nowMillis = 5_000L)
        repo.completeDraft(draft.id, "Old Name", "", "", customerCode = "OLD_CODE", nowMillis = 6_000L)

        try {
            repo.updateDetails(draft.id, "New Name", "", "", "Dhaka", customerCode = "   ", nowMillis = 7_000L)
            fail("blank customerCode must be rejected")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `photo replacement and customer deletion remove orphaned files`() = runBlocking {
        val dao = FakeDao()
        val photos = RecordingPhotoManager()
        val repo = CustomerRepository(dao, photos)
        val draft = repo.createDraft(fix(), nowMillis = 1_000L)

        repo.updatePhoto(draft.id, "/private/customer_photos/one.webp", nowMillis = 2_000L)
        repo.updatePhoto(draft.id, "/private/customer_photos/two.webp", nowMillis = 3_000L)
        assertEquals(listOf("/private/customer_photos/one.webp"), photos.deletedPaths)

        repo.delete(draft.id)
        assertEquals(
            listOf("/private/customer_photos/one.webp", "/private/customer_photos/two.webp"),
            photos.deletedPaths,
        )
    }

    @Test
    fun `delete removes only the targeted record`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val a = repo.createDraft(fix(), nowMillis = 1L)
        val b = repo.createDraft(fix(lat = 24.0, lng = 91.0), nowMillis = 2L)

        repo.delete(a.id)

        assertEquals(listOf(b.id), dao.rows.map { it.id })
    }

    @Test
    fun `import skips duplicate ids and duplicate coordinate+name, never overwrites`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        dao.rows += entity("keep-1", "Existing", 23.810332, 90.412518)

        val incoming = listOf(
            entity("keep-1", "Changed Name", 24.5, 91.5),            // id clash -> skip
            entity("new-2", "existing", 23.810332, 90.412518),       // coord+name clash -> skip
            entity("new-3", "Fresh Customer", 25.0, 92.0),           // import
            entity("new-4", "", 26.0, 93.0, isDraft = true),         // unnamed draft imports
        )
        val result = repo.importLocations(incoming)

        assertEquals(2, result.imported)
        assertEquals(2, result.skippedDuplicates)
        assertEquals("Existing", dao.rows.first { it.id == "keep-1" }.name)
        assertNotEquals(null, dao.rows.firstOrNull { it.id == "new-3" })
        assertNull(dao.rows.firstOrNull { it.id == "new-2" })
    }

    @Test
    fun `import skips a different id with the same coordinates and customer code`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        dao.rows += entity(
            "existing-code",
            "",
            23.810332,
            90.412518,
            customerCode = "PNCM001",
        )

        val result = repo.importLocations(
            listOf(
                entity(
                    "incoming-code",
                    "",
                    23.810332,
                    90.412518,
                    customerCode = "pncm001",
                ),
            ),
        )

        assertEquals(0, result.imported)
        assertEquals(1, result.skippedDuplicates)
        assertNull(dao.rows.firstOrNull { it.id == "incoming-code" })
    }

    @Test
    fun `import with regenerate ids keeps id-clash record under a fresh id`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        dao.rows += entity("keep-1", "Existing", 23.810332, 90.412518)

        val result = repo.importLocations(
            listOf(entity("keep-1", "Same Place Other Name", 23.810332, 90.412518)),
            regenerateIdsOnDuplicate = true,
        )
        assertEquals(1, result.imported)
        assertEquals(2, dao.rows.size)
        assertEquals("Existing", dao.rows.first { it.id == "keep-1" }.name)
    }

    @Test
    fun `partial case-insensitive search matches by name fragment (Home search)`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        dao.rows += entity("1", "Rahim Traders", 23.81, 90.41, createdAt = 1_000L)
        dao.rows += entity("2", "Karim Store", 23.82, 90.42, createdAt = 2_000L)
        dao.rows += entity("3", "RAHIMUL Enterprise", 23.83, 90.43, createdAt = 3_000L)

        val results = repo.observeSearch(
            "rahim", newestFirst = true, fromMillis = 0L, toMillis = Long.MAX_VALUE,
        ).first()

        // Newest first, both partial + case-insensitive hits, no Karim.
        assertEquals(listOf("3", "1"), results.map { it.id })
    }

    @Test
    fun `pin adjust moves drafts only and never finalized records`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val draft = repo.createDraft(fix(), nowMillis = 1_000L)
        // Technician adjusts the draft onto the exact building.
        assertTrue(repo.adjustDraftPin(draft.id, 23.8105, 90.4127, nowMillis = 2_000L))
        val moved = dao.getById(draft.id)!!
        assertEquals(23.8105, moved.latitude, 0.0)
        assertEquals(90.4127, moved.longitude, 0.0)
        assertEquals("pin_adjusted", moved.gpsSource)
        // Accuracy metadata stays honest (unchanged).
        assertEquals(14f, moved.accuracyMeters)

        // Once named (finalized), coordinates are immutable forever.
        repo.completeDraft(
            draft.id,
            "Rahim Traders",
            "",
            "",
            nowMillis = 3_000L,
            customerCode = "rafat_net",
        )
        assertTrue(!repo.adjustDraftPin(draft.id, 23.9000, 90.5000, nowMillis = 4_000L))
        val finalized = dao.getById(draft.id)!!
        assertEquals(23.8105, finalized.latitude, 0.0)
        assertEquals(90.4127, finalized.longitude, 0.0)
    }

    @Test
    fun `live refinement updates only still-unnamed drafts and never finalized rows`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val draft = repo.createDraft(fix(), nowMillis = 1_000L)
        val improved = LocationFix(
            latitude = 23.8109,
            longitude = 90.4131,
            accuracyMeters = 6f,
            source = "fused",
            fixTimeMillis = 2_000L,
            elapsedRealtimeNanos = 2_000_000_000L,
        )
        assertTrue(repo.refineDraftCoordinates(draft.id, improved, nowMillis = 2_500L))
        val refined = dao.getById(draft.id)!!
        assertEquals(23.8109, refined.latitude, 0.0)
        assertEquals(90.4131, refined.longitude, 0.0)
        assertEquals(6f, refined.accuracyMeters)
        assertEquals(2_500L, refined.updatedAt)
        assertEquals(draft.gpsSource, refined.gpsSource)

        repo.completeDraft(
            draft.id,
            "Rahim Traders",
            "",
            "",
            nowMillis = 3_000L,
            customerCode = "rafat_net",
        )
        val late = improved.copy(latitude = 23.9999, longitude = 90.9999, accuracyMeters = 3f)
        assertFalse(repo.refineDraftCoordinates(draft.id, late, nowMillis = 4_000L))
        val finalized = dao.getById(draft.id)!!
        assertEquals(23.8109, finalized.latitude, 0.0)
        assertEquals(90.4131, finalized.longitude, 0.0)
        assertEquals(6f, finalized.accuracyMeters)
        assertFalse(finalized.isDraft)
    }

    @Test
    fun `bounded preview slice returns the first rows chronologically (v3_3_12 STB-6)`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        // Insert out of order to prove the slice sorts chronologically.
        dao.rows += entity("c", "Third", 23.81, 90.41, createdAt = 3_000L)
        dao.rows += entity("a", "First", 23.82, 90.42, createdAt = 1_000L)
        dao.rows += entity("b", "Second", 23.83, 90.43, createdAt = 2_000L)
        dao.rows += entity("d", "Outside range", 23.84, 90.44, createdAt = 9_000L)

        val slice = repo.getInRangeLimited(0L, 5_000L, limit = 2)
        assertEquals(listOf("a", "b"), slice.map { it.id })

        // A limit beyond the range returns everything in range (same order as
        // the full getInRange), and a zero limit returns nothing.
        assertEquals(
            repo.getInRange(0L, 5_000L).map { it.id },
            repo.getInRangeLimited(0L, 5_000L, limit = 99).map { it.id },
        )
        assertEquals(emptyList<CustomerLocationEntity>(), repo.getInRangeLimited(0L, 5_000L, limit = 0))
    }

    // ---- v3.3.13 zero-server team sync: repository smart merge ----

    @Test
    fun `smart merge never duplicates a normalized PPPoE id and fills non-destructively (v3_3_13)`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        dao.rows += entity("row-a", "Rahim", 23.810332, 90.412518, customerCode = "PNCM059")
            .copy(
                phone = "01711",
                boxInfo = "",
                photoPath = "/data/local/gate.webp",
                updatedAt = 1_000L,
            )

        // Same customer, different separator form, newer data, blank name.
        val incoming = entity("row-b", "", 23.810332, 90.412518, customerCode = "pncm-059")
            .copy(
                phone = "01899-777",
                boxInfo = "BOX-9",
                updatedAt = 9_000L,
                photoPath = "/foreign/should/be/ignored.webp",
            )

        val preview = repo.previewSmartMerge(listOf(incoming))
        assertEquals(0, preview.inserted)
        assertEquals(1, preview.merged)
        assertEquals(0, preview.unchanged)

        val result = repo.smartMerge(listOf(incoming))
        assertEquals(0, result.inserted)
        assertEquals(1, result.merged)
        assertEquals(0, result.unchanged)

        // ZERO duplicates: still exactly one row, the original one.
        assertEquals(1, dao.rows.size)
        val merged = dao.rows.single()
        assertEquals("row-a", merged.id)
        assertEquals("Rahim", merged.name)              // blank never wipes
        assertEquals("01899-777", merged.phone)         // newer record wins
        assertEquals("BOX-9", merged.boxInfo)           // blank existing filled
        assertEquals("/data/local/gate.webp", merged.photoPath) // local photo safe
        assertEquals(23.810332, merged.latitude, 0.0)   // finalized coords immutable
        assertEquals(90.412518, merged.longitude, 0.0)
        assertEquals(9_000L, merged.updatedAt)
    }

    @Test
    fun `smart merge inserts unmatched rows and leaves identical rows untouched (v3_3_13)`() = runBlocking {
        val dao = FakeDao()
        val repo = CustomerRepository(dao)
        val existing = entity("row-a", "Rahim", 23.810332, 90.412518, customerCode = "PNCM059")
            .copy(updatedAt = 1_000L)
        dao.rows += existing

        val identical = existing.copy(id = "row-b")
        val fresh = entity("row-c", "Karim", 24.0, 91.0, customerCode = "PNCM077")

        val result = repo.smartMerge(listOf(identical, fresh))

        assertEquals(1, result.inserted)
        assertEquals(0, result.merged)
        assertEquals(1, result.unchanged)
        assertEquals(2, dao.rows.size)
        assertEquals("Rahim", dao.rows.first { it.id == "row-a" }.name)
        assertEquals("Karim", dao.rows.first { it.id == "row-c" }.name)
    }

    @Test
    fun `smart merge rejects invalid coordinates at the repository boundary (v3_3_13)`() = runBlocking {
        val repo = CustomerRepository(FakeDao())
        val bad = entity("row-x", "Bad", 0.0, 0.0, customerCode = "PNCM999")
        try {
            repo.smartMerge(listOf(bad))
            fail("(0,0) must be rejected by smart merge")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    private fun assertNotEquals(expected: Any?, actual: Any?) {
        org.junit.Assert.assertNotEquals(expected, actual)
    }
}
