package com.oneclick.locationfinder.core.data

import com.oneclick.locationfinder.core.common.Validation
import com.oneclick.locationfinder.core.database.CustomerLocationDao
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.core.location.LocationFix
import com.oneclick.locationfinder.core.photo.CustomerPhotoManager
import kotlinx.coroutines.flow.Flow

/** Result of a backup/legacy import merge. Nothing existing is ever overwritten. */
data class ImportResult(
    val imported: Int,
    val skippedDuplicates: Int,
)

/**
 * v3.3.13: actual applied counts of one zero-server smart-merge import
 * (backup "Smart Merge" mode or bulk CSV). `inserted` rows are brand-new
 * customers, `merged` existing rows received a non-destructive field fill or
 * a newer-record conflict resolution, `unchanged` rows already matched
 * exactly. Nothing existing is ever overwritten destructively.
 */
data class SmartMergeResult(
    val inserted: Int,
    val merged: Int,
    val unchanged: Int,
)

/**
 * Business layer over [CustomerLocationDao]. All persistence rules live here:
 *
 * - **Draft-first capture:** [createDraft] writes the GPS fix to Room
 *   immediately, before any name is asked. The name sheet only completes the
 *   draft; dismissing it (or a crash/restart) keeps the coordinates.
 * - Coordinates are validated on every path and (0, 0) is never saved.
 * - Deletes are explicit single-record operations from the UI confirm dialog.
 * - Backup import skips duplicates (same ID, or same coordinates + name)
 *   instead of overwriting — existing records are never silently removed.
 */
class CustomerRepository(
    private val dao: CustomerLocationDao,
    private val photoManager: CustomerPhotoManager? = null,
) {

    // ---- Observation (Room Flow = single source of truth for UI + markers) ----

    fun observeAll(newestFirst: Boolean): Flow<List<CustomerLocationEntity>> =
        if (newestFirst) dao.observeAllNewestFirst() else dao.observeAllOldestFirst()

    fun observeDrafts(): Flow<List<CustomerLocationEntity>> = dao.observeDrafts()

    fun observeSearch(
        query: String,
        newestFirst: Boolean,
        fromMillis: Long,
        toMillis: Long,
    ): Flow<List<CustomerLocationEntity>> {
        // Escaped so `%`/`_`/`\` in a typed query match literally (DAO uses
        // ESCAPE '\'); SQLite LIKE is ASCII case-insensitive, and the map /
        // home filters additionally apply the pure case-insensitive predicate.
        val escaped = Validation.escapeForLike(query.trim())
        return if (newestFirst) {
            dao.observeSearchNewestFirst(escaped, fromMillis, toMillis)
        } else {
            dao.observeSearchOldestFirst(escaped, fromMillis, toMillis)
        }
    }

    fun observeTotalCount(): Flow<Int> = dao.observeTotalCount()

    fun observeCountSince(sinceMillis: Long): Flow<Int> = dao.observeCountSince(sinceMillis)

    suspend fun countInRange(fromMillis: Long, toMillis: Long): Int =
        dao.countInRange(fromMillis, toMillis)

    suspend fun getById(id: String): CustomerLocationEntity? = dao.getById(id)

    suspend fun getAllOnce(): List<CustomerLocationEntity> = dao.getAllOnce()

    /** Records for export/backup, oldest first. */
    suspend fun getInRange(fromMillis: Long, toMillis: Long): List<CustomerLocationEntity> =
        dao.getInRange(fromMillis, toMillis)

    /**
     * v3.3.12 audit STB-6: chronological slice bounded to [limit] rows —
     * backs the Export screen's small preview without loading the whole
     * range into memory.
     */
    suspend fun getInRangeLimited(
        fromMillis: Long,
        toMillis: Long,
        limit: Int,
    ): List<CustomerLocationEntity> =
        dao.getInRangeLimited(fromMillis, toMillis, limit)

    /**
     * Every non-blank `photoPath` Room still references (v3.3.7 audit M-4).
     * Input for the startup orphan-photo sweep in [CustomerPhotoStore];
     * referenced files are never touched by it.
     */
    suspend fun referencedPhotoPaths(): Set<String> =
        dao.getAllPhotoPaths().filter { it.isNotBlank() }.toSet()

    // ---- Capture ----

    /**
     * Persist a successful GPS fix as a durable unnamed draft *immediately*.
     * This must run before the customer-name sheet is shown.
     */
    suspend fun createDraft(fix: LocationFix, nowMillis: Long = System.currentTimeMillis()): CustomerLocationEntity {
        Validation.requireValidCoordinate(fix.latitude, fix.longitude)
        val entity = CustomerLocationEntity(
            id = Validation.newId(),
            name = "",
            latitude = fix.latitude,
            longitude = fix.longitude,
            accuracyMeters = fix.accuracyMeters,
            gpsSource = fix.source,
            address = "",
            notes = "",
            category = "",
            isDraft = true,
            createdAt = nowMillis,
            updatedAt = nowMillis,
        )
        dao.insert(entity)
        return entity
    }

    /**
     * Complete a draft with a required customer code and optional name/details.
     * Coordinates are never changed here.
     */
    suspend fun completeDraft(
        id: String,
        name: String,
        notes: String,
        category: String,
        phone: String = "",
        nowMillis: Long = System.currentTimeMillis(),
        customerCode: String = "",
        floorFlat: String = "",
        boxInfo: String = "",
        photoPath: String? = null,
    ): CustomerLocationEntity {
        val existing = dao.getById(id)
            ?: throw IllegalArgumentException("Record not found: $id")
        if (!existing.isDraft) {
            throw IllegalStateException("Draft is missing or already finalized: $id")
        }
        val validName = Validation.validateName(name)
        val validNotes = Validation.validateOptional(notes, Validation.MAX_NOTES_LENGTH, "Notes")
        val validCategory =
            Validation.validateOptional(category, Validation.MAX_CATEGORY_LENGTH, "Category")
        val validPhone = Validation.validatePhone(phone)
        val validCustomerCode = Validation.validateCustomerCode(customerCode)
        val validFloorFlat = Validation.validateFloorFlat(floorFlat)
        val validBoxInfo = Validation.validateBoxInfo(boxInfo)
        val validPhotoPath = photoPath?.trim() ?: existing.photoPath
        val updatedRows = dao.completeDraft(
            id = id,
            name = validName,
            notes = validNotes,
            category = validCategory,
            phone = validPhone,
            customerCode = validCustomerCode,
            floorFlat = validFloorFlat,
            boxInfo = validBoxInfo,
            photoPath = validPhotoPath,
            updatedAt = nowMillis,
        )
        if (updatedRows != 1) {
            throw IllegalStateException("Draft is missing or already finalized: $id")
        }
        if (validPhotoPath != existing.photoPath && existing.photoPath.isNotBlank()) {
            photoManager?.delete(existing.photoPath)
        }
        return existing.copy(
            name = validName,
            notes = validNotes,
            category = validCategory,
            phone = validPhone,
            customerCode = validCustomerCode,
            floorFlat = validFloorFlat,
            boxInfo = validBoxInfo,
            photoPath = validPhotoPath,
            isDraft = false,
            updatedAt = nowMillis,
        )
    }

    /** Full edit from the Saved screen (name required; address editable too). */
    suspend fun updateDetails(
        id: String,
        name: String,
        notes: String,
        category: String,
        address: String,
        phone: String = "",
        nowMillis: Long = System.currentTimeMillis(),
        customerCode: String = "",
        floorFlat: String = "",
        boxInfo: String = "",
        photoPath: String? = null,
    ): CustomerLocationEntity {
        val existing = dao.getById(id)
            ?: throw IllegalArgumentException("Record not found: $id")
        val validName = Validation.validateName(name)
        val validNotes = Validation.validateOptional(notes, Validation.MAX_NOTES_LENGTH, "Notes")
        val validCategory =
            Validation.validateOptional(category, Validation.MAX_CATEGORY_LENGTH, "Category")
        val validAddress =
            Validation.validateOptional(address, Validation.MAX_ADDRESS_LENGTH, "Address")
        val validPhone = Validation.validatePhone(phone)
        val validCustomerCode = Validation.validateCustomerCode(customerCode)
        val validFloorFlat = Validation.validateFloorFlat(floorFlat)
        val validBoxInfo = Validation.validateBoxInfo(boxInfo)
        val validPhotoPath = photoPath?.trim() ?: existing.photoPath
        val updatedRows = dao.updateDetails(
            id = id,
            name = validName,
            notes = validNotes,
            category = validCategory,
            address = validAddress,
            phone = validPhone,
            customerCode = validCustomerCode,
            floorFlat = validFloorFlat,
            boxInfo = validBoxInfo,
            photoPath = validPhotoPath,
            updatedAt = nowMillis,
        )
        if (updatedRows != 1) {
            throw IllegalStateException("Record could not be updated: $id")
        }
        if (validPhotoPath != existing.photoPath && existing.photoPath.isNotBlank()) {
            photoManager?.delete(existing.photoPath)
        }
        return existing.copy(
            name = validName,
            notes = validNotes,
            category = validCategory,
            address = validAddress,
            phone = validPhone,
            customerCode = validCustomerCode,
            floorFlat = validFloorFlat,
            boxInfo = validBoxInfo,
            photoPath = validPhotoPath,
            isDraft = false,
            updatedAt = nowMillis,
        )
    }

    /** Cache a reverse-geocoded address when one resolves; never required. */
    suspend fun updateAddress(id: String, address: String, nowMillis: Long = System.currentTimeMillis()) {
        val valid = Validation.validateOptional(address, Validation.MAX_ADDRESS_LENGTH, "Address")
        if (valid.isNotEmpty()) dao.updateAddress(id, valid, nowMillis)
    }

    suspend fun updatePhoto(
        id: String,
        photoPath: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): CustomerLocationEntity? {
        val existing = dao.getById(id) ?: return null
        val validPath = photoPath.trim()
        if (dao.updatePhotoPath(id, validPath, nowMillis) != 1) {
            throw IllegalStateException("Record could not be updated: $id")
        }
        if (validPath != existing.photoPath && existing.photoPath.isNotBlank()) {
            photoManager?.delete(existing.photoPath)
        }
        return existing.copy(photoPath = validPath, updatedAt = nowMillis)
    }

    /**
     * Satellite Pin-Adjust (v3.2.5): technician-confirmed coordinate for a
     * still-unnamed draft only. Finalized records are never moved here
     * (DAO `isDraft = 1` guard) — normal edits never touch coordinates.
     */
    suspend fun adjustDraftPin(
        id: String,
        latitude: Double,
        longitude: Double,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        Validation.requireValidCoordinate(latitude, longitude)
        return dao.updateDraftCoordinates(id, latitude, longitude, nowMillis) == 1
    }

    /**
     * v3.3.8 live draft refinement: apply a strictly better GPS fix while
     * the PPPoE form is open. Coordinates and accuracy are updated only for
     * `isDraft = 1` rows (`WHERE ... AND isDraft = 1`); finalized records can
     * never be mutated here. Returns true when exactly one draft row changed.
     */
    suspend fun refineDraftCoordinates(
        id: String,
        fix: LocationFix,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        Validation.requireValidCoordinate(fix.latitude, fix.longitude)
        val accuracy = fix.accuracyMeters
        if (accuracy == null || !accuracy.isFinite() || accuracy <= 0f) return false
        return dao.updateDraftRefinement(
            id = id,
            latitude = fix.latitude,
            longitude = fix.longitude,
            accuracyMeters = accuracy,
            updatedAt = nowMillis,
        ) == 1
    }

    suspend fun delete(id: String) {
        val existing = dao.getById(id)
        dao.deleteById(id)
        existing?.photoPath?.takeIf { it.isNotBlank() }?.let { photoManager?.delete(it) }
    }

    // ---- Duplicate guard + import ----

    suspend fun findDuplicate(
        name: String,
        lat: Double,
        lng: Double,
        customerCode: String = "",
        excludeId: String? = null,
    ): CustomerLocationEntity? =
        Validation.findDuplicate(dao.getAllOnce(), name, lat, lng, customerCode, excludeId)

    /**
     * Merge imported records (native v3 backup or legacy v2 backup).
     * Duplicates — same ID, or same coordinates + name — are skipped, never
     * overwritten. With [regenerateIdsOnDuplicate] an ID clash is imported
     * under a fresh ID instead of being skipped (coordinate+name duplicates
     * are still skipped).
     */
    suspend fun importLocations(
        incoming: List<CustomerLocationEntity>,
        regenerateIdsOnDuplicate: Boolean = false,
    ): ImportResult {
        // Validate everything up front so a bad file cannot half-import.
        // Phone is sanitized (never throws): odd characters from foreign
        // backups are dropped instead of failing the whole import.
        val sanitized = sanitizeForImport(incoming)
        sanitized.forEach { Validation.requireValidCoordinate(it.latitude, it.longitude) }

        val existing = dao.getAllOnce()
        val existingIds = existing.map { it.id }.toMutableSet()
        val existingKeys = existing.mapNotNull {
            Validation.customerIdentityKey(it.latitude, it.longitude, it.customerCode, it.name)
        }.toMutableSet()

        var imported = 0
        var skipped = 0
        val toInsert = mutableListOf<CustomerLocationEntity>()
        for (record in sanitized) {
            val key = Validation.customerIdentityKey(
                record.latitude,
                record.longitude,
                record.customerCode,
                record.name,
            )
            val idClash = record.id in existingIds
            val keyClash = key != null && key in existingKeys
            when {
                keyClash -> skipped++
                idClash && !regenerateIdsOnDuplicate -> skipped++
                else -> {
                    val row = if (idClash) record.copy(id = Validation.newId()) else record
                    toInsert += row
                    existingIds += row.id
                    if (key != null) existingKeys += key
                    imported++
                }
            }
        }
        if (toInsert.isNotEmpty()) dao.insertAll(toInsert)
        return ImportResult(imported = imported, skippedDuplicates = skipped)
    }

    // ---- v3.3.13 zero-server team sync: non-destructive smart merge ----

    /**
     * Tolerant import sanitization shared by the legacy duplicate-skipping
     * import and the v3.3.13 smart merge: phone is sanitized (never throws —
     * odd characters from foreign spreadsheets/backups are dropped instead
     * of failing the whole import), identity/box fields are trimmed and
     * length-capped, and `photoPath` is always cleared (imports never carry
     * local photos).
     */
    private fun sanitizeForImport(incoming: List<CustomerLocationEntity>): List<CustomerLocationEntity> =
        incoming.map { record ->
            record.copy(
                phone = Validation.sanitizePhone(record.phone),
                customerCode = record.customerCode.trim()
                    .take(Validation.MAX_CUSTOMER_CODE_LENGTH),
                floorFlat = record.floorFlat.trim()
                    .take(Validation.MAX_FLOOR_FLAT_LENGTH),
                boxInfo = record.boxInfo.trim()
                    .take(Validation.MAX_BOX_INFO_LENGTH),
                photoPath = "",
            )
        }

    /**
     * v3.3.13: read-only smart-merge preview — the exact plan
     * [smartMerge] would apply, for the Settings import preview summary
     * (`X new · Y merged/updated · Z unchanged`). No writes.
     */
    suspend fun previewSmartMerge(
        incoming: List<CustomerLocationEntity>,
    ): CustomerMergePolicy.MergePlan =
        CustomerMergePolicy.planMerge(dao.getAllOnce(), validateImportCoordinates(sanitizeForImport(incoming)))

    /**
     * v3.3.13: applies the non-destructive smart merge (backup Smart Merge
     * mode + bulk CSV import) in a SINGLE Room transaction
     * ([CustomerLocationDao.applyMergePlan]), so a team-sync import can
     * never half-apply and a matching normalized PPPoE ID can never create
     * a duplicate row. Everything is validated up front — a bad file cannot
     * half-import.
     */
    suspend fun smartMerge(
        incoming: List<CustomerLocationEntity>,
    ): SmartMergeResult {
        val plan = CustomerMergePolicy.planMerge(
            dao.getAllOnce(),
            validateImportCoordinates(sanitizeForImport(incoming)),
        )
        dao.applyMergePlan(plan.toInsert, plan.toUpdate)
        return SmartMergeResult(
            inserted = plan.inserted,
            merged = plan.merged,
            unchanged = plan.unchanged,
        )
    }

    private fun validateImportCoordinates(
        sanitized: List<CustomerLocationEntity>,
    ): List<CustomerLocationEntity> {
        sanitized.forEach { Validation.requireValidCoordinate(it.latitude, it.longitude) }
        return sanitized
    }
}
