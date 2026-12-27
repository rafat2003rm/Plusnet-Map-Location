package com.oneclick.locationfinder.core.data

import com.oneclick.locationfinder.core.common.Validation
import com.oneclick.locationfinder.core.database.CustomerLocationEntity

/**
 * v3.3.13: ZERO-SERVER team-sync merge — the pure, unit-tested decision
 * layer behind both the backup "Smart Merge" import mode and the bulk CSV
 * import. No Android imports; the repository applies its plan inside one
 * Room transaction.
 *
 * Contracts (owner directive):
 * - **Zero duplicates.** Records match on [Validation.normaliseCustomerCode]
 *   of `customerCode` (`"PNCM059"` == `"pncm-059"` == `"pncm 059"`); a record
 *   WITHOUT a customer code falls back to matching its existing `id`. A
 *   matching normalized PPPoE ID NEVER creates a second row — not against
 *   existing rows, not against another row inside the same import file.
 * - **Field-level non-destructive fill.** For every optional field
 *   (name, phone, address, notes, category, floorFlat, boxInfo): a blank
 *   incoming value NEVER overwrites a populated existing value; when both
 *   sides are populated and differ, the record with the newer `updatedAt`
 *   wins that field.
 * - **Coordinates & local photos protected.** The existing local `photoPath`
 *   is always kept (backups/CSV never carry photos). Existing FINALIZED
 *   coordinates are immutable and always kept; only a still-draft existing
 *   row may adopt the incoming coordinate (with its accuracy + source).
 */
object CustomerMergePolicy {

    /** Identity key: normalized PPPoE code when present, else the row id. */
    fun identityKey(record: CustomerLocationEntity): String {
        val code = Validation.normaliseCustomerCode(record.customerCode)
        return if (code.isNotBlank()) "code:$code" else "id:${record.id}"
    }

    /** The write plan for one import: inserts, full-row updates, counts. */
    data class MergePlan(
        val toInsert: List<CustomerLocationEntity>,
        val toUpdate: List<CustomerLocationEntity>,
        val inserted: Int,
        val merged: Int,
        val unchanged: Int,
    )

    /**
     * Plans the merge of [incoming] rows over [existing] rows.
     *
     * [existing] is read once (repository snapshot); [incoming] must already
     * be sanitized by the repository (same rules as the legacy import).
     * Rows are matched by [identityKey]; several incoming rows sharing one
     * identity merge into a single row (zero duplicates within the file
     * too). An incoming row whose generated/duplicate `id` collides with an
     * existing row id but carries a DIFFERENT code gets a fresh id instead
     * of crashing the ABORT insert.
     */
    fun planMerge(
        existing: List<CustomerLocationEntity>,
        incoming: List<CustomerLocationEntity>,
    ): MergePlan {
        val existingByKey = LinkedHashMap<String, CustomerLocationEntity>()
        existing.forEach { existingByKey.putIfAbsent(identityKey(it), it) }
        val existingIds = existing.mapTo(mutableSetOf()) { it.id }
        // Rows queued for insert, keyed by identity (second row with the same
        // identity merges into the first instead of duplicating it).
        val insertByKey = LinkedHashMap<String, CustomerLocationEntity>()
        val insertIds = insertByKey.values.mapTo(mutableSetOf()) { it.id }
        // Merged rows queued for update, keyed by row id (last state wins).
        val updateById = LinkedHashMap<String, CustomerLocationEntity>()
        var unchanged = 0

        for (row in incoming) {
            val key = identityKey(row)
            val existingRow = existingByKey[key]
            if (existingRow == null) {
                val pending = insertByKey[key]
                if (pending == null) {
                    // Id-collision guard: never ABORT-crash on a duplicate PK.
                    val safeRow = if (row.id in existingIds || row.id in insertIds) {
                        row.copy(id = Validation.newId())
                    } else {
                        row
                    }
                    insertByKey[key] = safeRow
                    insertIds += safeRow.id
                } else {
                    val merged = mergeRecords(pending, row)
                    insertByKey[key] = merged
                }
                continue
            }
            val merged = mergeRecords(existingRow, row)
            val alreadyQueued = updateById.containsKey(existingRow.id)
            if (merged == existingRow && !alreadyQueued) {
                unchanged++
            } else {
                updateById[existingRow.id] = merged
                existingByKey[key] = merged
            }
        }

        return MergePlan(
            toInsert = insertByKey.values.toList(),
            toUpdate = updateById.values.toList(),
            inserted = insertByKey.size,
            merged = updateById.size,
            unchanged = unchanged,
        )
    }

    /**
     * Field-level non-destructive merge of one incoming row over one
     * existing row. Pure: returns the merged entity (equal to [existing]
     * when nothing may change).
     */
    fun mergeRecords(
        existing: CustomerLocationEntity,
        incoming: CustomerLocationEntity,
    ): CustomerLocationEntity {
        // Blank incoming NEVER wipes a populated existing value; when both
        // are populated and differ, the newer updatedAt wins the field.
        fun pick(existingValue: String, incomingValue: String): String = when {
            existingValue.isBlank() -> incomingValue
            incomingValue.isBlank() -> existingValue
            existingValue == incomingValue -> existingValue
            incoming.updatedAt > existing.updatedAt -> incomingValue
            else -> existingValue
        }

        val mergedName = pick(existing.name, incoming.name)
        val mergedPhone = pick(existing.phone, incoming.phone)
        val mergedAddress = pick(existing.address, incoming.address)
        val mergedNotes = pick(existing.notes, incoming.notes)
        val mergedCategory = pick(existing.category, incoming.category)
        val mergedFloorFlat = pick(existing.floorFlat, incoming.floorFlat)
        val mergedBoxInfo = pick(existing.boxInfo, incoming.boxInfo)

        // PPPoE display text: keep the existing one; only fill when blank
        // (the normalized identity already matched, so this never merges two
        // different customers).
        val mergedCode = if (existing.customerCode.isBlank() && incoming.customerCode.isNotBlank()) {
            incoming.customerCode
        } else {
            existing.customerCode
        }

        // Coordinates: finalized rows are immutable. Only a still-draft
        // existing row may adopt the incoming coordinate (draft-first
        // contract), together with the accuracy/source that produced it.
        val adoptIncomingCoordinates = existing.isDraft &&
            Validation.isValidCoordinate(incoming.latitude, incoming.longitude)
        val mergedLat = if (adoptIncomingCoordinates) incoming.latitude else existing.latitude
        val mergedLng = if (adoptIncomingCoordinates) incoming.longitude else existing.longitude
        val mergedAccuracy =
            if (adoptIncomingCoordinates) incoming.accuracyMeters else existing.accuracyMeters
        val mergedSource =
            if (adoptIncomingCoordinates) incoming.gpsSource else existing.gpsSource

        return existing.copy(
            name = mergedName,
            phone = mergedPhone,
            address = mergedAddress,
            notes = mergedNotes,
            category = mergedCategory,
            floorFlat = mergedFloorFlat,
            boxInfo = mergedBoxInfo,
            customerCode = mergedCode,
            latitude = mergedLat,
            longitude = mergedLng,
            accuracyMeters = mergedAccuracy,
            gpsSource = mergedSource,
            // Local photos stay on the device — never replaced by an import.
            photoPath = existing.photoPath,
            // Finalized as soon as either side is finalized.
            isDraft = existing.isDraft && incoming.isDraft,
            createdAt = existing.createdAt,
            updatedAt = maxOf(existing.updatedAt, incoming.updatedAt),
        )
    }
}