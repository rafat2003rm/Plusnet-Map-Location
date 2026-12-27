package com.oneclick.locationfinder.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Room DAO for customer locations. Room is the single source of truth:
 * every list, count and map marker is derived from these queries, so markers
 * survive restarts and only disappear on an explicit delete.
 */
@Dao
interface CustomerLocationDao {

    @Query("SELECT * FROM customers ORDER BY createdAt DESC")
    fun observeAllNewestFirst(): Flow<List<CustomerLocationEntity>>

    @Query("SELECT * FROM customers ORDER BY createdAt ASC")
    fun observeAllOldestFirst(): Flow<List<CustomerLocationEntity>>

    @Query("SELECT * FROM customers WHERE isDraft = 1 ORDER BY createdAt DESC")
    fun observeDrafts(): Flow<List<CustomerLocationEntity>>

    @Query(
        """
        SELECT * FROM customers
        WHERE createdAt BETWEEN :fromMillis AND :toMillis
          AND (:query = '' OR name LIKE '%' || :query || '%' ESCAPE '\'
               OR notes LIKE '%' || :query || '%' ESCAPE '\'
               OR category LIKE '%' || :query || '%' ESCAPE '\'
               OR address LIKE '%' || :query || '%' ESCAPE '\'
               OR phone LIKE '%' || :query || '%' ESCAPE '\'
               OR customerCode LIKE '%' || :query || '%' ESCAPE '\'
               OR floorFlat LIKE '%' || :query || '%' ESCAPE '\'
               OR boxInfo LIKE '%' || :query || '%' ESCAPE '\'
               OR CAST(latitude AS TEXT) LIKE '%' || :query || '%' ESCAPE '\'
               OR CAST(longitude AS TEXT) LIKE '%' || :query || '%' ESCAPE '\')
        ORDER BY createdAt DESC
        """
    )
    fun observeSearchNewestFirst(
        query: String,
        fromMillis: Long,
        toMillis: Long,
    ): Flow<List<CustomerLocationEntity>>

    @Query(
        """
        SELECT * FROM customers
        WHERE createdAt BETWEEN :fromMillis AND :toMillis
          AND (:query = '' OR name LIKE '%' || :query || '%' ESCAPE '\'
               OR notes LIKE '%' || :query || '%' ESCAPE '\'
               OR category LIKE '%' || :query || '%' ESCAPE '\'
               OR address LIKE '%' || :query || '%' ESCAPE '\'
               OR phone LIKE '%' || :query || '%' ESCAPE '\'
               OR customerCode LIKE '%' || :query || '%' ESCAPE '\'
               OR floorFlat LIKE '%' || :query || '%' ESCAPE '\'
               OR boxInfo LIKE '%' || :query || '%' ESCAPE '\'
               OR CAST(latitude AS TEXT) LIKE '%' || :query || '%' ESCAPE '\'
               OR CAST(longitude AS TEXT) LIKE '%' || :query || '%' ESCAPE '\')
        ORDER BY createdAt ASC
        """
    )
    fun observeSearchOldestFirst(
        query: String,
        fromMillis: Long,
        toMillis: Long,
    ): Flow<List<CustomerLocationEntity>>

    @Query("SELECT COUNT(*) FROM customers")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM customers WHERE createdAt >= :sinceMillis")
    fun observeCountSince(sinceMillis: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM customers WHERE createdAt BETWEEN :fromMillis AND :toMillis")
    suspend fun countInRange(fromMillis: Long, toMillis: Long): Int

    @Query("SELECT * FROM customers WHERE id = :id")
    suspend fun getById(id: String): CustomerLocationEntity?

    @Query("SELECT * FROM customers WHERE id = :id")
    fun observeById(id: String): Flow<CustomerLocationEntity?>

    /** Export order: chronological (oldest first) so serial numbers read naturally. */
    @Query(
        "SELECT * FROM customers WHERE createdAt BETWEEN :fromMillis AND :toMillis " +
            "ORDER BY createdAt ASC"
    )
    suspend fun getInRange(fromMillis: Long, toMillis: Long): List<CustomerLocationEntity>

    /**
     * v3.3.12 audit STB-6: chronological slice bounded to [limit] rows —
     * the Export screen's 4-row preview never loads the whole range just to
     * render a handful of lines (same ORDER BY as [getInRange], so the
     * preview shows exactly the first rows the export would contain).
     */
    @Query(
        "SELECT * FROM customers WHERE createdAt BETWEEN :fromMillis AND :toMillis " +
            "ORDER BY createdAt ASC LIMIT :limit"
    )
    suspend fun getInRangeLimited(
        fromMillis: Long,
        toMillis: Long,
        limit: Int,
    ): List<CustomerLocationEntity>

    @Query("SELECT * FROM customers ORDER BY createdAt ASC")
    suspend fun getAllOnce(): List<CustomerLocationEntity>

    /**
     * Every non-empty photoPath Room references (v3.3.7 audit M-4) — the
     * keep-set for the startup orphan-photo sweep. Lightweight: selects one
     * column only, never loads full rows just to list photo paths.
     */
    @Query("SELECT photoPath FROM customers WHERE photoPath != ''")
    suspend fun getAllPhotoPaths(): List<String>

    /** Draft-first capture: insert happens the moment a valid fix arrives. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: CustomerLocationEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entities: List<CustomerLocationEntity>)

    /**
     * v3.3.13 smart merge: full-row update by primary key with the
     * policy-decided state (field-level non-destructive merge outcomes).
     * Coordinates only ever move here for rows [CustomerMergePolicy] proved
     * are still drafts — finalized rows keep their immutable coordinate
     * because the merged entity carries the existing values back unchanged.
     */
    @Update
    suspend fun updateAll(entity: CustomerLocationEntity)

    /**
     * v3.3.13 zero-server team sync: applies one smart-merge plan —
     * inserts + merged-row updates — inside a SINGLE Room transaction, so a
     * backup/CSV import can never half-apply and never duplicates an
     * existing normalized PPPoE ID. Room wraps this default-method body in
     * `beginTransaction`/`endTransaction` (documented `@Transaction`-with-body
     * DAO pattern).
     */
    @Transaction
    suspend fun applyMergePlan(
        toInsert: List<CustomerLocationEntity>,
        toUpdate: List<CustomerLocationEntity>,
    ) {
        if (toInsert.isNotEmpty()) insertAll(toInsert)
        toUpdate.forEach { updateAll(it) }
    }

    /** Name a draft (or rename any record) without touching coordinates. */
    @Query(
        "UPDATE customers SET name = :name, notes = :notes, category = :category, " +
            "phone = :phone, customerCode = :customerCode, floorFlat = :floorFlat, " +
            "boxInfo = :boxInfo, photoPath = :photoPath, isDraft = 0, " +
            "updatedAt = :updatedAt WHERE id = :id AND isDraft = 1"
    )
    suspend fun completeDraft(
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
    ): Int

    @Query(
        "UPDATE customers SET name = :name, notes = :notes, category = :category, " +
            "address = :address, phone = :phone, customerCode = :customerCode, " +
            "floorFlat = :floorFlat, boxInfo = :boxInfo, photoPath = :photoPath, " +
            "isDraft = 0, updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateDetails(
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
    ): Int

    @Query("UPDATE customers SET address = :address, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateAddress(id: String, address: String, updatedAt: Long)

    @Query("UPDATE customers SET photoPath = :photoPath, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updatePhotoPath(id: String, photoPath: String, updatedAt: Long): Int

    /**
     * Satellite Pin-Adjust (v3.2.5): move ONLY a still-unnamed draft to the
     * technician-confirmed point. The `isDraft = 1` guard makes finalized
     * records' coordinates immutable at the SQL level. Returns rows affected.
     * Accuracy metadata is intentionally untouched (kept honest).
     */
    @Query(
        "UPDATE customers SET latitude = :latitude, longitude = :longitude, " +
            "accuracyMeters = :accuracyMeters, updatedAt = :updatedAt " +
            "WHERE id = :id AND isDraft = 1"
    )
    suspend fun updateDraftRefinement(
        id: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        updatedAt: Long,
    ): Int

    @Query(
        "UPDATE customers SET latitude = :latitude, longitude = :longitude, " +
            "gpsSource = 'pin_adjusted', updatedAt = :updatedAt WHERE id = :id AND isDraft = 1"
    )
    suspend fun updateDraftCoordinates(
        id: String,
        latitude: Double,
        longitude: Double,
        updatedAt: Long,
    ): Int

    @Query("DELETE FROM customers WHERE id = :id")
    suspend fun deleteById(id: String)
}
