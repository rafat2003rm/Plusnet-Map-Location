package com.oneclick.locationfinder.core.common

import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import java.util.Locale
import java.util.UUID

/**
 * Pure domain validation shared by capture, editing, backup import and tests.
 * Ported from the v2 web app's `savedLocations.ts` rules so existing backups
 * validate identically. Never fabricates coordinates: (0, 0) and out-of-range
 * values are rejected everywhere.
 */
object Validation {
    const val MAX_NAME_LENGTH = 120
    const val MAX_NOTES_LENGTH = 10_000
    const val MAX_CATEGORY_LENGTH = 60
    const val MAX_ADDRESS_LENGTH = 500
    const val MAX_PHONE_LENGTH = 32
    const val MAX_CUSTOMER_CODE_LENGTH = 60
    const val MAX_FLOOR_FLAT_LENGTH = 120
    const val MAX_BOX_INFO_LENGTH = 200

    fun newId(): String = UUID.randomUUID().toString()

    fun isValidLatitude(lat: Double): Boolean = lat.isFinite() && lat in -90.0..90.0

    fun isValidLongitude(lng: Double): Boolean = lng.isFinite() && lng in -180.0..180.0

    /** A real fix is never exactly (0, 0) and always in range. */
    fun isValidCoordinate(lat: Double, lng: Double): Boolean =
        isValidLatitude(lat) && isValidLongitude(lng) && !(lat == 0.0 && lng == 0.0)

    fun requireValidCoordinate(lat: Double, lng: Double) {
        require(isValidCoordinate(lat, lng)) { "Invalid coordinates: $lat, $lng" }
    }

    /** Trim and collapse repeated whitespace (keeps Bangla text intact). */
    fun normalizeName(name: String): String = name.trim().replace(Regex("\\s+"), " ")

    private val customerCodeSeparators = Regex("[\\s\\-_]")

    /**
     * Canonical comparison form of a PPPoE / Customer ID (v3.3.7 audit H-1):
     * trim, lowercase, and strip every whitespace character, hyphen and
     * underscore. `"PNCM 059"`, `"PNCM-059"`, `"pncm_059"` and `"PNCM059"`
     * all normalise to `"pncm059"`, so the same ID typed or printed with
     * different separators collides as a duplicate and matches in search.
     *
     * Comparison-only: Room keeps storing the user's trimmed display text
     * (`customerCode`) — no migration, no display change.
     */
    fun normaliseCustomerCode(value: String): String =
        value.trim().lowercase(Locale.ROOT).let { customerCodeSeparators.replace(it, "") }

    fun validateName(name: String): String {
        val normalized = normalizeName(name)
        require(normalized.length <= MAX_NAME_LENGTH) {
            "Customer name must be $MAX_NAME_LENGTH characters or fewer."
        }
        return normalized
    }

    fun validateRequiredCustomerCode(value: String): String {
        val trimmed = value.trim()
        require(trimmed.isNotEmpty()) { "PPPoE / Customer ID is required." }
        require(trimmed.length <= MAX_CUSTOMER_CODE_LENGTH) {
            "PPPoE / Customer ID must be $MAX_CUSTOMER_CODE_LENGTH characters or fewer."
        }
        return trimmed
    }

    /** Notes/category/address are optional but length-capped. Returns the trimmed value. */
    fun validateOptional(value: String, maxLength: Int, label: String): String {
        val trimmed = value.trim()
        require(trimmed.length <= maxLength) { "$label must be $maxLength characters or fewer." }
        return trimmed
    }

    fun validateCustomerCode(value: String): String =
        validateRequiredCustomerCode(value)

    fun validateFloorFlat(value: String): String =
        validateOptional(value, MAX_FLOOR_FLAT_LENGTH, "Floor / flat")

    fun validateBoxInfo(value: String): String =
        validateOptional(value, MAX_BOX_INFO_LENGTH, "Box / splitter")

    private fun isPhoneChar(ch: Char): Boolean =
        ch.isDigit() || ch == '+' || ch == '-' || ch == ' ' || ch == '(' || ch == ')'

    /**
     * Strip anything that cannot appear in a display phone number (letters,
     * punctuation, control chars), capped at [MAX_PHONE_LENGTH]. Used for
     * live form input filtering and for tolerant backup imports — never throws.
     * A `+` is kept only as the first character.
     */
    fun sanitizePhone(value: String): String {
        val trimmed = value.trim()
        val out = StringBuilder(minOf(trimmed.length, MAX_PHONE_LENGTH))
        trimmed.forEachIndexed { index, ch ->
            if (out.length >= MAX_PHONE_LENGTH) return@forEachIndexed
            when {
                ch.isDigit() || ch == '-' || ch == ' ' || ch == '(' || ch == ')' -> out.append(ch)
                ch == '+' && index == 0 -> out.append(ch)
            }
        }
        return out.toString().trim()
    }

    /**
     * Validate an optional phone number at the repository boundary.
     * Blank stays blank (the field is optional). Non-blank values must be
     * ≤[MAX_PHONE_LENGTH] chars, use only digits/`+`/`-`/spaces/parentheses,
     * carry `+` at most once as the first character, and contain ≥3 digits.
     * Returns the trimmed display value (formatting preserved).
     */
    fun validatePhone(value: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return ""
        require(trimmed.length <= MAX_PHONE_LENGTH) {
            "Phone number must be $MAX_PHONE_LENGTH characters or fewer."
        }
        require(trimmed.all(::isPhoneChar)) { "Phone number has invalid characters." }
        require(trimmed.count { it == '+' } <= 1 && (!trimmed.contains('+') || trimmed.first() == '+')) {
            "Phone number has a misplaced '+'."
        }
        require(trimmed.count { it.isDigit() } >= 3) { "Phone number is too short." }
        return trimmed
    }

    /** Digits only — the comparable core of a phone number for search/dial. */
    fun phoneDigits(value: String): String = value.filter { it.isDigit() }

    /**
     * `tel:`-safe form for [android.content.Intent.ACTION_DIAL]: an optional
     * leading `+` followed by digits only (spaces/dashes/parens removed), so
     * formatting characters can never break the dialer URI.
     */
    fun dialablePhone(value: String): String {
        val trimmed = sanitizePhone(value)
        val prefix = if (trimmed.startsWith('+')) "+" else ""
        return prefix + phoneDigits(trimmed)
    }

    /**
     * Escape a user query for a SQL `LIKE … ESCAPE '\'` pattern so `%`, `_`
     * and `\` typed by the user match literally instead of acting as
     * wildcards. Pairs with the `ESCAPE '\'` clauses in the DAO.
     */
    fun escapeForLike(query: String): String = buildString(query.length) {
        for (ch in query) {
            if (ch == '\\' || ch == '%' || ch == '_') append('\\')
            append(ch)
        }
    }

    /**
     * Offline, case-insensitive partial match used by the map search bar
     * over records already loaded from Room. Blank query matches nothing
     * (callers show the full map instead of a suggestion list).
     */
    fun matchesCustomerQuery(
        name: String,
        address: String,
        notes: String,
        category: String,
        query: String,
        phone: String = "",
        customerCode: String = "",
        floorFlat: String = "",
        boxInfo: String = "",
    ): Boolean {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return false
        // Phone: match the raw query against the stored display form AND the
        // digits-only core, so "01712", "01712-3" and "+880 1712" all find it.
        val queryDigits = phoneDigits(q)
        val phoneHit = phone.isNotBlank() && (
            q in phone.trim().lowercase(Locale.ROOT) ||
                (queryDigits.isNotEmpty() && queryDigits in phoneDigits(phone))
            )
        // PPPoE / Customer ID (v3.3.7 audit H-1): separator-insensitive match
        // on the normalised form, so searching "PNCM059" finds "PNCM-059"
        // and vice versa. A query that is only separators never matches.
        val codeHit = customerCode.isNotBlank() && run {
            val normalisedCode = normaliseCustomerCode(customerCode)
            val normalisedQuery = normaliseCustomerCode(q)
            normalisedCode.isNotEmpty() &&
                normalisedQuery.isNotEmpty() &&
                normalisedQuery in normalisedCode
        }
        return q in normalizeName(name).lowercase(Locale.ROOT) ||
            q in address.trim().lowercase(Locale.ROOT) ||
            q in notes.trim().lowercase(Locale.ROOT) ||
            q in category.trim().lowercase(Locale.ROOT) ||
            codeHit ||
            q in floorFlat.trim().lowercase(Locale.ROOT) ||
            q in boxInfo.trim().lowercase(Locale.ROOT) ||
            phoneHit
    }

    /** Stable key at display precision (6 decimals ≈ 11 cm), as in v2. */
    fun coordinateKey(lat: Double, lng: Double): String =
        String.format(Locale.US, "%.6f,%.6f", lat, lng)

    fun customerIdentityKey(
        latitude: Double,
        longitude: Double,
        customerCode: String,
        customerName: String,
    ): String? {
        val coordinate = coordinateKey(latitude, longitude)
        // v3.3.7 audit H-1: normalised (separator-insensitive) customer code,
        // so "PNCM-059" and "pncm 059" collide as duplicates of "PNCM059".
        val code = normaliseCustomerCode(customerCode)
        if (code.isNotBlank()) return "$coordinate|code:$code"
        val normalizedName = normalizeName(customerName).lowercase(Locale.ROOT)
        return if (normalizedName.isNotBlank()) "$coordinate|name:$normalizedName" else null
    }

    /**
     * Accidental-duplicate guard: primarily match on customerCode (case- and
     * separator-insensitive via [normaliseCustomerCode]) when present;
     * fallback to name+coordinates for legacy records without customerCode.
     */
    fun findDuplicate(
        records: List<CustomerLocationEntity>,
        name: String,
        lat: Double,
        lng: Double,
        customerCode: String = "",
        excludeId: String? = null,
    ): CustomerLocationEntity? {
        val key = customerIdentityKey(lat, lng, customerCode, name) ?: return null

        return records.firstOrNull { record ->
            record.id != excludeId &&
                customerIdentityKey(
                    record.latitude,
                    record.longitude,
                    record.customerCode,
                    record.name,
                ) == key
        }
    }
}
