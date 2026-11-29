package com.nshepperd.escript.token

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // --- Untrusted SMS ---------------------------------------------------
    // The sender writes the whole message, so nothing in the text can vouch
    // for the link. Only the host decides what imports automatically.

    @Test
    fun `strict mode rejects unknown host even when the sms says prescription`() {
        val sms = "Your prescription is ready: https://evil.attacker.com/a1b2c3d4e5f6g7"
        assertTrue(TokenParser.extract(sms, strict = true).isEmpty())
    }

    @Test
    fun `strict mode rejects a host that merely contains a known name`() {
        val hosts = listOf(
            "https://escript.attacker.com/A1B2C3D4E5F6G7H8",
            "https://myescriptlink.attacker.com/A1B2C3D4E5F6G7H8",
            "https://erx.com.au.attacker.net/A1B2C3D4E5F6G7H8",
        )
        for (url in hosts) {
            assertTrue(url, TokenParser.extract("script $url", strict = true).isEmpty())
        }
    }

    @Test
    fun `strict mode rejects bare ip addresses`() {
        val sms = "your script: https://93.184.216.34/a1b2c3d4e5f6g7"
        assertTrue(TokenParser.extract(sms, strict = true).isEmpty())
    }

    @Test
    fun `userinfo cannot disguise the real host`() {
        val sms = "script https://ausscripts.erx.com.au@evil.com/A1B2C3D4E5F6G7H8"
        assertTrue(TokenParser.extract(sms, strict = true).isEmpty())
    }

    @Test
    fun `cleartext urls are rejected`() {
        val sms = "script http://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0"
        assertTrue(TokenParser.extract(sms, strict = true).isEmpty())
    }

    @Test
    fun `oversized url is rejected before it can reach the qr encoder`() {
        val url = "https://ausscripts.erx.com.au/scripts/" + "A1".repeat(2000)
        assertTrue(TokenParser.extract("script $url", strict = true).isEmpty())
        assertTrue(TokenParser.extract(url, strict = false).isEmpty())
    }

    @Test
    fun `known host still bounds the token segment`() {
        val url = "https://ausscripts.erx.com.au/scripts/" + "A".repeat(80)
        assertTrue(TokenParser.extract(url, strict = false).isEmpty())
    }

    @Test
    fun `a single message cannot add unlimited scripts`() {
        val text = (1..50).joinToString(" ") {
            "https://ausscripts.erx.com.au/scripts/TOKEN%08d1".format(it)
        }
        assertTrue(TokenParser.extract(text, strict = true).size <= 10)
    }

    @Test
    fun `known host recognition covers subdomains only`() {
        assertTrue(TokenParser.isKnownHost("erx.com.au"))
        assertTrue(TokenParser.isKnownHost("ausscripts.erx.com.au"))
        assertFalse(TokenParser.isKnownHost("erx.com.au.attacker.net"))
        assertFalse(TokenParser.isKnownHost("noterx.com.au"))
        assertFalse(TokenParser.isKnownHost("escript.attacker.com"))
    }

    @Test
    fun `isKnownHostUrl gates unattended fetching`() {
        assertTrue(TokenParser.isKnownHostUrl("https://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0"))
        assertFalse(TokenParser.isKnownHostUrl("https://evil.attacker.com/a1b2c3d4e5f6g7"))
        assertFalse(TokenParser.isKnownHostUrl("http://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0"))
        assertFalse(TokenParser.isKnownHostUrl("not a url"))
    }

    // --- Bare tokens (official QR / Code 128 scans and manual paste) -----

    @Test
    fun `lenient mode accepts bare token from official qr scan`() {
        val parsed = TokenParser.extract("A1B2C3D4E5F6G7H8I9", strict = false)
        assertEquals(1, parsed.size)
        assertEquals("A1B2C3D4E5F6G7H8I9", parsed[0].token)
        assertEquals("https://ausscripts.erx.com.au/scripts/A1B2C3D4E5F6G7H8I9", parsed[0].url)
    }

    @Test
    fun `lenient mode normalizes single lowercase bare token`() {
        val parsed = TokenParser.extract("  a1b2c3d4e5f6g7h8i9. ", strict = false)
        assertEquals(1, parsed.size)
        assertEquals("A1B2C3D4E5F6G7H8I9", parsed[0].token)
        assertEquals("https://ausscripts.erx.com.au/scripts/A1B2C3D4E5F6G7H8I9", parsed[0].url)
    }

    @Test
    fun `lenient mode extracts multiple bare tokens from pasted text`() {
        val text = "First script: A1B2C3D4E5F6G7H8I9\nSecond script: CXQ0EBGX0F0PDDDGE0."
        val parsed = TokenParser.extract(text, strict = false)
        assertEquals(listOf("A1B2C3D4E5F6G7H8I9", "CXQ0EBGX0F0PDDDGE0"), parsed.map { it.token })
    }

    @Test
    fun `lenient mode deduplicates url and matching bare token keeping original url`() {
        val text = "https://example-health.com.au/t/A1B2C3D4E5F6G7H8 token A1B2C3D4E5F6G7H8"
        val parsed = TokenParser.extract(text, strict = false)
        assertEquals(1, parsed.size)
        assertEquals("A1B2C3D4E5F6G7H8", parsed[0].token)
        assertEquals("https://example-health.com.au/t/A1B2C3D4E5F6G7H8", parsed[0].url)
    }

    @Test
    fun `strict mode ignores bare tokens in sms`() {
        val sms = "Your prescription token is A1B2C3D4E5F6G7H8I9"
        assertTrue(TokenParser.extract(sms, strict = true).isEmpty())
    }

    @Test
    fun `lenient mode does not rescue bare token from cleartext http url`() {
        val text = "http://ausscripts.erx.com.au/scripts/CXQ0EBGX0F0PDDDGE0"
        assertTrue(TokenParser.extract(text, strict = false).isEmpty())
    }

    @Test
    fun `lenient mode requires both letter and digit inside the same bare token`() {
        val text = "Order 1234567890123456 A and code ABCDEFGHIJKLMNOP 1"
        assertTrue(TokenParser.extract(text, strict = false).isEmpty())
    }
}
