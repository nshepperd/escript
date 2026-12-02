package com.nshepperd.escript.net

import com.nshepperd.escript.data.ScriptStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptFetcherTest {

    private val fetcher = ScriptFetcher()

    @Test
    fun `extracts insulin aspart vial medication from erx html`() {
        val html = """
            <!DOCTYPE html>
            <html lang="en">
            <head><title>eRx-QRCode</title></head>
            <body>
              <div class="container-fluid">
                <h5>Electronic  Prescription for AB</h5>
                <h3><b>Insulin aspart Vial 100U/mL 5x10mL</b></h3>
                <h6>Prescription Date 01 Dec 2026</h6>
                <h6>3 Supplies Remaining</h6>
                <b><span id="scid">A1B2C3D4E5F6G7H8I9</span></b>
                <button>Copy Token</button>
                <button>How can I get this prescription dispensed?</button>
              </div>
            </body>
            </html>
        """.trimIndent()

        val info = fetcher.parseHtml(html)
        assertTrue(info.reachable)
        assertNull(info.detectedStatus)
        assertEquals("Insulin aspart Vial 100U/mL 5x10mL", info.medText)
    }

    @Test
    fun `extracts standard mg medication line without h3`() {
        val html = """
            <html><body>
              <p>Electronic Prescription</p>
              <p>amoxicillin 500 mg capsule, 20</p>
            </body></html>
        """.trimIndent()

        val info = fetcher.parseHtml(html)
        assertEquals("amoxicillin 500 mg capsule, 20", info.medText)
    }

    @Test
    fun `extracts percentage strength medication`() {
        val html = """
            <html><body>
              <h3><b>Hydrocortisone 1% cream 30g</b></h3>
            </body></html>
        """.trimIndent()

        val info = fetcher.parseHtml(html)
        assertEquals("Hydrocortisone 1% cream 30g", info.medText)
    }

    @Test
    fun `extracts units strength and vaccine line`() {
        val html = """
            <html><body>
              <div>Vivaxim 0.025 mg;160 ELISA units Syringe</div>
            </body></html>
        """.trimIndent()

        val info = fetcher.parseHtml(html)
        assertEquals("Vivaxim 0.025 mg;160 ELISA units Syringe", info.medText)
    }

    @Test
    fun `extracts h3 medication without numeric strength`() {
        val html = """
            <html><body>
              <h5>Electronic Prescription for AB</h5>
              <h3><b>Aqueous Cream BP</b></h3>
            </body></html>
        """.trimIndent()

        val info = fetcher.parseHtml(html)
        assertEquals("Aqueous Cream BP", info.medText)
    }

    @Test
    fun `ignores dispensed status banner in h3`() {
        val html = """
            <html><body>
              <h3>This prescription has been dispensed</h3>
              <p>No remaining repeats.</p>
            </body></html>
        """.trimIndent()

        val info = fetcher.parseHtml(html)
        assertEquals(ScriptStatus.DISPENSED, info.detectedStatus)
        assertNull(info.medText)
    }

    @Test
    fun `ignores generic error heading in h3`() {
        val html = """
            <html><body>
              <h3>Error: prescription not found</h3>
            </body></html>
        """.trimIndent()

        val info = fetcher.parseHtml(html)
        assertNull(info.medText)
    }
}
