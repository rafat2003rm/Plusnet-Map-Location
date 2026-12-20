package com.oneclick.locationfinder.core.backup

/**
 * Minimal, dependency-free JSON parser/writer for backup files.
 *
 * Backup files are the durability story of this local-first app, so parsing
 * must be exact (including `\uXXXX` escapes that JSON exporters commonly
 * produce for Bangla) and must not depend on Android's org.json stub — which
 * also makes the backup format fully unit-testable on the JVM. Supports the
 * full JSON data model: object, array, string, number (Double), boolean,
 * null. Numbers that are integral and within Long range are still returned
 * as Double; [BackupSerializer] converts with care.
 */
object MiniJson {

    class ParseException(message: String) : Exception(message)

    /**
     * v3.3.12 audit STB-1: strict nesting-depth ceiling. Backup files are
     * untrusted input, and a hostile/corrupted file with tens of thousands
     * of nested containers would otherwise recurse the parser until
     * `StackOverflowError` — an uncatchable, process-killing `Error` on
     * Android. Real backups nest at most ~4 levels (root → locations →
     * row → fields), so anything beyond [MAX_NESTING_DEPTH] is rejected as
     * a [ParseException] with a clean message instead.
     */
    const val MAX_NESTING_DEPTH = 128

    fun parse(text: String): Any? {
        val parser = Parser(text)
        parser.skipWhitespace()
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) throw ParseException("Unexpected trailing characters at index ${parser.pos}.")
        return value
    }

    /** Serialize a String with JSON escaping (control chars, quote, backslash). */
    fun writeString(value: String): String {
        val sb = StringBuilder()
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private class Parser(private val text: String) {
        var pos: Int = 0

        /** Current container nesting depth (v3.3.12 audit STB-1). */
        private var depth: Int = 0

        /** Enters one container level; rejects beyond [MiniJson.MAX_NESTING_DEPTH]. */
        private fun enterDepth() {
            if (depth >= MiniJson.MAX_NESTING_DEPTH) {
                throw ParseException(
                    "JSON nesting exceeds the maximum depth of ${MiniJson.MAX_NESTING_DEPTH}.",
                )
            }
            depth++
        }

        /** Leaves one container level (paired with [enterDepth] in a finally). */
        private fun exitDepth() {
            depth--
        }

        fun atEnd(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        private fun peek(): Char =
            if (pos < text.length) text[pos] else throw ParseException("Unexpected end of JSON.")

        private fun expect(ch: Char) {
            if (pos >= text.length || text[pos] != ch) {
                throw ParseException("Expected '$ch' at index $pos.")
            }
            pos++
        }

        fun parseValue(): Any? {
            skipWhitespace()
            return when (peek()) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> parseNumber()
            }
        }

        private fun parseLiteral(word: String, value: Any?): Any? {
            if (!text.regionMatches(pos, word, 0, word.length)) {
                throw ParseException("Invalid literal at index $pos.")
            }
            pos += word.length
            // v3.3.7 audit L-8: strict literal delimiter — the literal must
            // end at EOF or a valid JSON delimiter (whitespace, ',', ']',
            // '}'). "truex", "nulls" and "falsey" are rejected instead of
            // silently parsing the prefix.
            if (pos < text.length) {
                val next = text[pos]
                if (!next.isWhitespace() && next != ',' && next != ']' && next != '}') {
                    throw ParseException(
                        "Unexpected character '$next' after literal at index ${pos - 1}.",
                    )
                }
            }
            return value
        }

        private fun parseObject(): Map<String, Any?> {
            enterDepth()
            try {
                expect('{')
                val map = LinkedHashMap<String, Any?>()
                skipWhitespace()
                if (pos < text.length && text[pos] == '}') {
                    pos++
                    return map
                }
                while (true) {
                    skipWhitespace()
                    val key = parseString()
                    skipWhitespace()
                    expect(':')
                    val value = parseValue()
                    map[key] = value
                    skipWhitespace()
                    when (peek()) {
                        ',' -> pos++
                        '}' -> {
                            pos++
                            return map
                        }
                        else -> throw ParseException("Expected ',' or '}' at index $pos.")
                    }
                }
            } finally {
                exitDepth()
            }
        }

        private fun parseArray(): List<Any?> {
            enterDepth()
            try {
                expect('[')
                val list = mutableListOf<Any?>()
                skipWhitespace()
                if (pos < text.length && text[pos] == ']') {
                    pos++
                    return list
                }
                while (true) {
                    list += parseValue()
                    skipWhitespace()
                    when (peek()) {
                        ',' -> pos++
                        ']' -> {
                            pos++
                            return list
                        }
                        else -> throw ParseException("Expected ',' or ']' at index $pos.")
                    }
                }
            } finally {
                exitDepth()
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (pos >= text.length) throw ParseException("Unterminated string.")
                val ch = text[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= text.length) throw ParseException("Unterminated escape.")
                        when (val esc = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) throw ParseException("Invalid \\u escape.")
                                val hex = text.substring(pos, pos + 4)
                                pos += 4
                                val code = hex.toIntOrNull(16)
                                    ?: throw ParseException("Invalid \\u escape: $hex")
                                sb.append(code.toChar())
                            }
                            else -> throw ParseException("Invalid escape '\\$esc'.")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
        }

        private fun parseNumber(): Double {
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            while (pos < text.length && text[pos].isDigit()) pos++
            if (pos < text.length && text[pos] == '.') {
                pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            val raw = text.substring(start, pos)
            return raw.toDoubleOrNull() ?: throw ParseException("Invalid number at index $start.")
        }
    }
}
