package com.oneclick.locationfinder.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.2.3: the rich changelog UI must render `-`/`*`/`•` release notes as
 * crisp bullets and gracefully fall back to plain paragraphs.
 */
class UpdateChangelogTest {

    @Test
    fun `dash asterisk and bullet markers become bullets`() {
        val entries = UpdateChangelog.parse(
            "- Fixed update check\n* Faster map\n• New changelog card",
        )
        assertEquals(3, entries.size)
        assertTrue(entries.all { it is ChangelogEntry.Bullet })
        assertEquals("Fixed update check", (entries[0] as ChangelogEntry.Bullet).text)
        assertEquals("Faster map", (entries[1] as ChangelogEntry.Bullet).text)
        assertEquals("New changelog card", (entries[2] as ChangelogEntry.Bullet).text)
    }

    @Test
    fun `plain lines become paragraphs`() {
        val entries = UpdateChangelog.parse("Bug fixes and improvements.\nAnother line")
        assertEquals(2, entries.size)
        assertTrue(entries.all { it is ChangelogEntry.Paragraph })
        assertEquals("Bug fixes and improvements.", (entries[0] as ChangelogEntry.Paragraph).text)
    }

    @Test
    fun `mixed notes keep their order`() {
        val entries = UpdateChangelog.parse(
            "What's new in v3.3.0\n- Fixed update check\n• Faster map loading",
        )
        assertEquals(3, entries.size)
        assertTrue(entries[0] is ChangelogEntry.Paragraph)
        assertTrue(entries[1] is ChangelogEntry.Bullet)
        assertTrue(entries[2] is ChangelogEntry.Bullet)
    }

    @Test
    fun `blank lines and lone markers are dropped`() {
        val entries = UpdateChangelog.parse("- \n*  \n-\n\n•\nReal line\n")
        assertEquals(1, entries.size)
        assertEquals("Real line", (entries[0] as ChangelogEntry.Paragraph).text)
    }

    @Test
    fun `bullet markers inside a line are preserved`() {
        val entries = UpdateChangelog.parse("- Saved 50% · fixed ±2 m display")
        assertEquals(1, entries.size)
        assertEquals(
            "Saved 50% · fixed ±2 m display",
            (entries[0] as ChangelogEntry.Bullet).text,
        )
    }

    @Test
    fun `bangla text survives parsing`() {
        val entries = UpdateChangelog.parse("• ম্যাপ আরও দ্রুত\n- আপডেট সংশোধন")
        assertEquals(2, entries.size)
        assertEquals("ম্যাপ আরও দ্রুত", (entries[0] as ChangelogEntry.Bullet).text)
        assertEquals("আপডেট সংশোধন", (entries[1] as ChangelogEntry.Bullet).text)
    }

    @Test
    fun `blank or null notes produce an empty list`() {
        assertTrue(UpdateChangelog.parse(null).isEmpty())
        assertTrue(UpdateChangelog.parse("").isEmpty())
        assertTrue(UpdateChangelog.parse("   \n  ").isEmpty())
    }

    @Test
    fun `crlf lines parse identically to lf`() {
        val lf = UpdateChangelog.parse("- One\n- Two")
        val crlf = UpdateChangelog.parse("- One\r\n- Two")
        assertEquals(lf, crlf)
    }
}
