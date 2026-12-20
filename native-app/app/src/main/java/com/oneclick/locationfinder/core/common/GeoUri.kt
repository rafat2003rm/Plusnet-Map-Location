package com.oneclick.locationfinder.core.common

/**
 * Pure `geo:` URI construction (RFC 5870) — no Android imports, fully
 * JVM-unit-testable.
 *
 * v3.3.12 audit SEC-3: Android's `Uri.encode` treats parentheses as
 * unreserved, so a customer label like `Rahim (shop)` embedded literal
 * `(` / `)` inside the `q=` label of a `geo:` URI. Several maps apps
 * mis-parse those nested parentheses and open the wrong place (or none).
 * This builder percent-encodes everything EXCEPT the RFC 3986 unreserved
 * set (`A-Z a-z 0-9 - _ . ~`), UTF-8-encoding every other character
 * byte-by-byte — Bangla labels included — which is the safest subset for
 * `geo:` labels and what the geo: spec requires for sub-delims.
 */
object GeoUri {

    private const val HEX_DIGITS = "0123456789ABCDEF"

    /** RFC 3986 unreserved characters — the only characters kept literal. */
    private fun isUnreserved(ch: Char): Boolean =
        ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
            ch == '-' || ch == '.' || ch == '_' || ch == '~'

    /** Percent-encode [value] for use inside a `geo:` URI (UTF-8 for non-ASCII). */
    fun encodeLabel(value: String): String {
        val sb = StringBuilder(value.length + 16)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            // Astral-plane code points (emoji etc.) are surrogate pairs —
            // encode the pair together so the UTF-8 bytes stay correct.
            if (Character.isHighSurrogate(ch) && i + 1 < value.length &&
                Character.isLowSurrogate(value[i + 1])
            ) {
                appendUtf8(sb, String(Character.toChars(Character.toCodePoint(ch, value[i + 1]))))
                i += 2
                continue
            }
            if (isUnreserved(ch)) {
                sb.append(ch)
            } else {
                appendUtf8(sb, ch.toString())
            }
            i++
        }
        return sb.toString()
    }

    private fun appendUtf8(sb: StringBuilder, s: String) {
        for (byte in s.toByteArray(Charsets.UTF_8)) {
            val v = byte.toInt() and 0xFF
            sb.append('%').append(HEX_DIGITS[v ushr 4]).append(HEX_DIGITS[v and 0x0F])
        }
    }

    /**
     * `geo:` VIEW URI for already-formatted [latitude]/[longitude] strings
     * (e.g. from [Format.coordinate]) with a human [label] shown by maps
     * apps. The label is percent-encoded per [encodeLabel]; parentheses in
     * particular never survive literally.
     */
    fun viewUri(latitude: String, longitude: String, label: String): String {
        val coords = "$latitude,$longitude"
        return "geo:$coords?q=$coords(${encodeLabel(label)})"
    }
}