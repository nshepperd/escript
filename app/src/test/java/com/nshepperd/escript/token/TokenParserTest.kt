package com.nshepperd.escript.token

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenParserTest {

    @Test
    fun `extracts erx token url from sms`() {
        val sms = "You have received an electronic prescription. " +
            "Present this at your pharmacy: https://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0"
        val parsed = TokenParser.extract(sms, strict = true)
        assertEquals(1, parsed.size)
        assertEquals("CXQ0EBGX0F0PDDDGE0", parsed[0].token)
        assertEquals("https://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0", parsed[0].url)
    }

    @Test
    fun `extracts multiple urls from pasted text`() {
        val text = """
            https://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0
            some other note
            https://ausscripts.erx.com.au/scripts/ABC123XYZ456QWE789
        """.trimIndent()
        val parsed = TokenParser.extract(text, strict = false)
        assertEquals(2, parsed.size)
        assertEquals(listOf("CXQ0EBGX0F0PDDDGE0", "ABC123XYZ456QWE789"), parsed.map { it.token })
    }

    @Test
    fun `deduplicates repeated tokens`() {
        val text = "https://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0 " +
            "https://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0"
        assertEquals(1, TokenParser.extract(text, strict = false).size)
    }

    @Test
    fun `strict mode ignores random urls in unrelated sms`() {
        val sms = "Check out this video https://youtu.be/watch/dQw4w9WgXcQ12 lol"
        assertTrue(TokenParser.extract(sms, strict = true).isEmpty())
    }

    @Test
    fun `strict mode accepts token-like url when sms mentions prescription`() {
        val sms = "Your prescription is ready: https://example-health.com.au/t/A1B2C3D4E5F6G7H8"
        val parsed = TokenParser.extract(sms, strict = true)
        assertEquals(1, parsed.size)
        assertEquals("A1B2C3D4E5F6G7H8", parsed[0].token)
    }

    @Test
    fun `lenient mode accepts token-like url without context words`() {
        val parsed = TokenParser.extract(
            "https://example-health.com.au/t/A1B2C3D4E5F6G7H8",
            strict = false,
        )
        assertEquals(1, parsed.size)
    }

    @Test
    fun `trailing punctuation is stripped`() {
        val sms = "Your eScript: https://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0."
        val parsed = TokenParser.extract(sms, strict = true)
        assertEquals("CXQ0EBGX0F0PDDDGE0", parsed[0].token)
        assertEquals("https://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0", parsed[0].url)
    }

    @Test
    fun `plain text without urls yields nothing`() {
        assertTrue(TokenParser.extract("no links here, just words", strict = false).isEmpty())
    }
}
