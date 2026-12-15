package com.oneclick.locationfinder.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One saved customer location — the durable record behind every map marker.
 *
 * A row is created as a *draft* (`isDraft = true`, empty [name]) the instant
 * a valid GPS fix arrives, BEFORE the customer-name sheet opens. Dismissing
 * the sheet, a crash or a restart therefore never loses captured coordinates;
 * the draft stays visible with an "Add Customer Name" action until named.
 * Rows are only ever removed by an explicit, confirmed delete.
 */
@Entity(
    tableName = "customers",
    indices = [
        Index(value = ["createdAt"]),
        Index(value = ["name"]),
    ],
)
data class CustomerLocationEntity(
    @PrimaryKey val id: String,
    /** Customer name. Empty while this row is an unnamed GPS draft. */
    val name: String,
    val latitude: Double,
    val longitude: Double,
    /** GPS accuracy radius in metres; null when the provider reported none. */
    val accuracyMeters: Float?,
    /** Provider that produced the fix, e.g. "fused_gps", "gps", "network". */
    val gpsSource: String,
    /** Reverse-geocoded address when available; "" otherwise. Never blocks saving. */
    val address: String = "",
    val notes: String = "",
    val category: String = "",
    /** True until the customer name is entered (draft-first capture). */
    val isDraft: Boolean = true,
    /** Epoch ms of the GPS fix/save. */
    val createdAt: Long,
    /** Epoch ms of the last edit. */
    val updatedAt: Long,
) {
    val isNamed: Boolean get() = !isDraft && name.isNotBlank()
}
