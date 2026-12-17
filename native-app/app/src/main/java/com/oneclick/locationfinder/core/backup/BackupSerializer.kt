package com.oneclick.locationfinder.core.backup

import com.oneclick.locationfinder.core.common.Validation
import com.oneclick.locationfinder.core.database.CustomerLocationEntity

/** One location as read from a backup file (any supported backup version). */
data class RawBackupLocation(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val gpsSource: String,
    val address: String,
    val notes: String,
    val category: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** Optional phone (schema v2). `""` for every backup written before v3.2.4. */
    val phone: String = "",
    val customerCode: String = "",
    val floorFlat: String = "",
    val boxInfo: String = "",
    val isDraft: Boolean? = null,
) {
    fun toEntity(): CustomerLocationEntity = CustomerLocationEntity(
        id = id,
        name = name,
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracyMeters,
        gpsSource = gpsSource,
        address = address,
        notes = notes,
        category = category,
        isDraft = isDraft ?: name.isBlank(),
        createdAt = createdAt,
        updatedAt = updatedAt,
        phone = phone,
        customerCode = customerCode,
        floorFlat = floorFlat,
        boxInfo = boxInfo,
    )
}

data class ParsedBackup(
    val sourceVersion: Int,
    val exportedAt: Long,
    val encrypted: Boolean,
    val locations: List<RawBackupLocation>,
    /** Rows dropped because their coordinates were invalid (never imported). */
    val skippedInvalid: Int,
)

class BackupParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Backup file format (v3, native) with read support for the v2 web app's
 * backup (format version 1) so existing customers can migrate:
 *
 * - v3 plain: `{app, kind:"backup", version:3, exportedAt, encrypted:false,
 *   locations:[{id,name,latitude,longitude,accuracyMeters,gpsSource,address,
 *   notes,category,isDraft,createdAt,updatedAt}]}`
 * - v3 encrypted: same envelope with `encrypted:true` and
 *   `cipher:{salt,iv,ciphertext}` (Base64) over the JSON payload `{locations}`.
 * - v1/v2 (web): `{app, version:1, exportedAt, data:{users:[…ignored…],
 *   locations:[{id,title,lat,lng,address,notes,accuracyMeters,source,category,
 *   createdAt,updatedAt,…}]}}`, optionally with the same `cipher` envelope
 *   (AES-GCM over `{users,locations}`), which this app can also decrypt
 *   because both use PBKDF2-HMAC-SHA256/210k + AES-256-GCM.
 *
 * Migration path for v2 users: in the old app open Export → create a backup
 * (password optional) → install v3.0.0 over it → Settings → Import backup →
 * pick that file. IndexedDB data itself cannot be read by a native app, so
 * the backup file is the supported bridge; nothing is deleted on upgrade.
 */
object BackupSerializer {

    /** App id written into NEW backups (v3.1.0+ branding). */
    const val BACKUP_APP = "plusnet-map-location"

    /** App id written by v3.0.0 and earlier — still accepted on import. */
    const val LEGACY_BACKUP_APP = "oneclick-location-finder"

    const val BACKUP_VERSION = 3

    // ---------- Export (v3) ----------

    fun buildBackupJson(
        records: List<CustomerLocationEntity>,
        exportedAt: Long,
        password: String? = null,
    ): String {
        val locationsJson = records.joinToString(",") { entityToJson(it) }
        val payload = "{\"locations\":[$locationsJson]}"
        val envelope = StringBuilder()
        envelope.append("{")
        envelope.append("\"app\":").append(MiniJson.writeString(BACKUP_APP)).append(',')
        envelope.append("\"version\":$BACKUP_VERSION,")
        envelope.append("\"exportedAt\":$exportedAt,")
        if (password.isNullOrEmpty()) {
            envelope.append("\"kind\":\"backup\",")
            envelope.append("\"encrypted\":false,")
            envelope.append("\"locations\":[$locationsJson]")
        } else {
            val cipher = BackupCrypto.encrypt(payload, password)
            envelope.append("\"kind\":\"backup-encrypted\",")
            envelope.append("\"encrypted\":true,")
            envelope.append("\"cipher\":{")
            envelope.append("\"salt\":").append(MiniJson.writeString(cipher.saltBase64)).append(',')
            envelope.append("\"iv\":").append(MiniJson.writeString(cipher.ivBase64)).append(',')
            envelope.append("\"ciphertext\":").append(MiniJson.writeString(cipher.ciphertextBase64))
            envelope.append('}')
        }
        envelope.append('}')
        return envelope.toString()
    }

    private fun entityToJson(e: CustomerLocationEntity): String {
        val parts = listOf(
            "\"id\":${MiniJson.writeString(e.id)}",
            "\"name\":${MiniJson.writeString(e.name)}",
            "\"latitude\":${e.latitude}",
            "\"longitude\":${e.longitude}",
            "\"accuracyMeters\":${e.accuracyMeters ?: "null"}",
            "\"gpsSource\":${MiniJson.writeString(e.gpsSource)}",
            "\"address\":${MiniJson.writeString(e.address)}",
            "\"notes\":${MiniJson.writeString(e.notes)}",
            "\"category\":${MiniJson.writeString(e.category)}",
            "\"isDraft\":${e.isDraft}",
            "\"createdAt\":${e.createdAt}",
            "\"updatedAt\":${e.updatedAt}",
            "\"phone\":${MiniJson.writeString(e.phone)}",
            "\"customerCode\":${MiniJson.writeString(e.customerCode)}",
            "\"floorFlat\":${MiniJson.writeString(e.floorFlat)}",
            "\"boxInfo\":${MiniJson.writeString(e.boxInfo)}",
        )
        return parts.joinToString(",", "{", "}")
    }

    // ---------- Import (v3 + legacy v1/v2) ----------

    fun parse(content: String, password: String? = null): ParsedBackup {
        val root = try {
            MiniJson.parse(content)
        } catch (e: MiniJson.ParseException) {
            throw BackupParseException("This file is not a valid backup (expected JSON).", e)
        }
        val obj = root as? Map<*, *>
            ?: throw BackupParseException("This backup file is not valid.")

        val app = obj["app"] as? String
        if (app != BACKUP_APP && app != LEGACY_BACKUP_APP) {
            throw BackupParseException("This file was not created by Plusweb Location.")
        }
        val version = (obj["version"] as? Number)?.toInt()
            ?: throw BackupParseException("This backup file is damaged (missing version).")
        if (version > BACKUP_VERSION) {
            throw BackupParseException(
                "This backup uses a newer format (v$version). Update the app first."
            )
        }
        val exportedAt = (obj["exportedAt"] as? Number)?.toLong() ?: 0L
        val encrypted = obj["encrypted"] as? Boolean ?: false

        val payloadObj: Map<*, *> = if (encrypted) {
            val cipherMap = obj["cipher"] as? Map<*, *>
                ?: throw BackupParseException("This encrypted backup is damaged (missing cipher data).")
            if (password.isNullOrEmpty()) {
                throw BackupParseException("This backup is encrypted. Enter its password to continue.")
            }
            val cipher = BackupCrypto.CipherData(
                saltBase64 = cipherMap["salt"] as? String
                    ?: throw BackupParseException("This encrypted backup is damaged (missing salt)."),
                ivBase64 = cipherMap["iv"] as? String
                    ?: throw BackupParseException("This encrypted backup is damaged (missing IV)."),
                ciphertextBase64 = cipherMap["ciphertext"] as? String
                    ?: throw BackupParseException("This encrypted backup is damaged (missing ciphertext)."),
            )
            val plain = try {
                BackupCrypto.decrypt(cipher, password)
            } catch (e: Exception) {
                throw BackupParseException("Could not decrypt this backup. Check the password and try again.", e)
            }
            MiniJson.parse(plain) as? Map<*, *>
                ?: throw BackupParseException("Decrypted backup content is not valid.")
        } else {
            obj
        }

        // Locations live at: v3 top-level / decrypted payload, or v2 `data.locations`.
        val locationsArray: List<*> = when {
            payloadObj["locations"] is List<*> -> payloadObj["locations"] as List<*>
            payloadObj["data"] is Map<*, *> -> {
                val data = payloadObj["data"] as Map<*, *>
                data["locations"] as? List<*> ?: emptyList<Any?>()
            }
            else -> emptyList<Any?>()
        }

        var skippedInvalid = 0
        val locations = locationsArray.mapNotNull { item ->
            val raw = toRawLocation(item, exportedAt)
            if (raw == null) {
                skippedInvalid++
                null
            } else {
                raw
            }
        }
        if (locations.isEmpty() && skippedInvalid == 0) {
            throw BackupParseException("This backup file contains no customer locations.")
        }
        return ParsedBackup(
            sourceVersion = version,
            exportedAt = exportedAt,
            encrypted = encrypted,
            locations = locations,
            skippedInvalid = skippedInvalid,
        )
    }

    private fun toRawLocation(item: Any?, exportedAt: Long): RawBackupLocation? {
        val map = item as? Map<*, *> ?: return null
        // v3 names first, v2 (title/lat/lng/source) as legacy aliases.
        val lat = numberOrNull(map["latitude"]) ?: numberOrNull(map["lat"]) ?: return null
        val lng = numberOrNull(map["longitude"]) ?: numberOrNull(map["lng"]) ?: return null
        if (!Validation.isValidCoordinate(lat, lng)) return null
        val name = (map["name"] as? String) ?: (map["title"] as? String) ?: ""
        val createdAt = (map["createdAt"] as? Number)?.toLong()
            ?: (map["created_at"] as? Number)?.toLong() ?: exportedAt
        val updatedAt = (map["updatedAt"] as? Number)?.toLong() ?: createdAt
        return RawBackupLocation(
            id = (map["id"] as? String)?.takeIf { it.isNotBlank() } ?: Validation.newId(),
            name = name.trim().take(Validation.MAX_NAME_LENGTH),
            latitude = lat,
            longitude = lng,
            accuracyMeters = numberOrNull(map["accuracyMeters"])?.toFloat()
                ?.takeIf { it.isFinite() && it >= 0f },
            gpsSource = (map["gpsSource"] as? String) ?: (map["source"] as? String) ?: "backup",
            address = ((map["address"] as? String) ?: "").take(Validation.MAX_ADDRESS_LENGTH),
            notes = ((map["notes"] as? String) ?: "").take(Validation.MAX_NOTES_LENGTH),
            category = ((map["category"] as? String) ?: "").take(Validation.MAX_CATEGORY_LENGTH),
            createdAt = createdAt,
            updatedAt = updatedAt,
            // Optional since v3.2.4; absent in every older backup -> "".
            phone = Validation.sanitizePhone((map["phone"] as? String) ?: ""),
            customerCode = ((map["customerCode"] as? String) ?: "")
                .take(Validation.MAX_CUSTOMER_CODE_LENGTH),
            floorFlat = ((map["floorFlat"] as? String) ?: "")
                .take(Validation.MAX_FLOOR_FLAT_LENGTH),
            boxInfo = ((map["boxInfo"] as? String) ?: "")
                .take(Validation.MAX_BOX_INFO_LENGTH),
            isDraft = map["isDraft"] as? Boolean,
        )
    }

    private fun numberOrNull(value: Any?): Double? = (value as? Number)?.toDouble()
}
