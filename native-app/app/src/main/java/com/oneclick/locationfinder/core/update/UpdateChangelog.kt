package com.oneclick.locationfinder.core.update

/**
 * Pure release-notes model (v3.2.3): turns the manifest's free-form
 * `releaseNotes` string into structured entries the UI can typeset —
 * `-`/`*`/`•`-prefixed lines become crisp bullets, everything else becomes
 * a paragraph. Blank lines and lone marker lines are dropped. No Android
 * imports; JVM-unit-tested (see `UpdateChangelogTest`).
 */
sealed interface ChangelogEntry {
    /** A `-`/`*`/`•` bullet line with its marker stripped. */
    data class Bullet(val text: String) : ChangelogEntry

    /** Any other non-blank line (plain-text fallback). */
    data class Paragraph(val text: String) : ChangelogEntry
}

object UpdateChangelog {
    private const val BULLET_MARKERS = "-*•·"

    fun parse(notes: String?): List<ChangelogEntry> {
        if (notes.isNullOrBlank()) return emptyList()
        val entries = mutableListOf<ChangelogEntry>()
        for (raw in notes.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.first() in BULLET_MARKERS) {
                val text = line.substring(1).trim()
                if (text.isNotEmpty()) {
                    entries += ChangelogEntry.Bullet(text)
                }
                // A lone "-" marker with no text is formatting noise; skip it.
            } else {
                entries += ChangelogEntry.Paragraph(line)
            }
        }
        return entries
    }
}
