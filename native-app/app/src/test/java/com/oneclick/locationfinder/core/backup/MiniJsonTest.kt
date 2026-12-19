package com.oneclick.locationfinder.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MiniJsonTest {

    @Test
    fun `parses nested structures numbers booleans and null`() {
        val parsed = MiniJson.parse(
            """{"a":[1,2.5,-3e2],"b":true,"c":false,"d":null,"e":{"f":"x"}}""",
        ) as Map<*, *>
        val list = parsed["a"] as List<*>
        assertEquals(1.0, list[0] as Double, 0.0)
        assertEquals(2.5, list[1] as Double, 0.0)
        assertEquals(-300.0, list[2] as Double, 0.0)
        assertEquals(true, parsed["b"])
        assertEquals(false, parsed["c"])
        assertEquals(null, parsed["d"])
        assertEquals("x", (parsed["e"] as Map<*, *>)["f"])
    }

    @Test
    fun `parses unicode escapes and standard escapes`() {
        // \u09AC = Bengali BA, \u0982 = Bengali vowel sign.
        val parsed = MiniJson.parse("\"\\u09ac\\u0982\\n\\\"q\\\"\\\\\"") as String
        assertEquals("বং\n\"q\"\\", parsed)
    }

    @Test
    fun `writeString escapes control characters and quotes`() {
        assertEquals("\"a\\\"b\\\\c\\nd\"", MiniJson.writeString("a\"b\\c\nd"))
        assertEquals("\"বাংলা\"", MiniJson.writeString("বাংলা"))
    }

    @Test
    fun `malformed json is rejected`() {
        listOf("{", "[1,", "{\"a\":}", "\"unterminated", "tru").forEach { bad ->
            try {
                MiniJson.parse(bad)
                fail("expected parse failure for: $bad")
            } catch (e: MiniJson.ParseException) {
                assertTrue(e.message!!.isNotEmpty())
            }
        }
    }

    @Test
    fun `empty containers parse`() {
        assertEquals(emptyMap<String, Any?>(), MiniJson.parse("{}"))
        assertEquals(emptyList<Any?>(), MiniJson.parse("  [ ] "))
    }

    @Test
    fun `literals must end at EOF or a valid JSON delimiter (v3_3_7 L-8)`() {
        // Trailing junk after a literal is rejected, never silently parsed.
        listOf("truex", "nullx", "falsey", "[truex]", "{\"a\":nullx}", "[1, truese]").forEach { bad ->
            try {
                MiniJson.parse(bad)
                fail("expected parse failure for: $bad")
            } catch (e: MiniJson.ParseException) {
                assertTrue(e.message!!.isNotEmpty())
            }
        }
        // Valid delimiters after literals still parse (bare, in arrays, in
        // objects, and with whitespace between literal and delimiter).
        assertEquals(true, MiniJson.parse("true"))
        assertEquals(listOf<Any?>(true, false, null), MiniJson.parse("[true,false,null]"))
        assertEquals(
            mapOf<String, Any?>("a" to true, "b" to null, "c" to false),
            MiniJson.parse("""{"a":true,"b":null,"c":false}"""),
        )
        assertEquals(listOf<Any?>(1.0, true), MiniJson.parse("[1 , true ]"))
        assertEquals(true, MiniJson.parse(" true "))
    }
}
