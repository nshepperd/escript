package com.nshepperd.escript.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PbsClientTest {

    private val insulinAspartRecords = listOf(
        PbsClient.PbsRecord(
            drugName = "Insulin aspart",
            brandName = "NovoRapid FlexPen",
            liForm = "Injections (human analogue), cartridges, 100 units per mL, 3 mL, 5",
            scheduleForm = "insulin aspart 100 units/mL injection, 5 x 3 mL pen devices",
            maximumQuantityUnits = 5,
        ),
        PbsClient.PbsRecord(
            drugName = "Insulin aspart",
            brandName = "Fiasp Penfill",
            liForm = "Injections (human analogue) (fast acting), cartridges, 100 units per mL, 3 mL, 5",
            scheduleForm = "insulin aspart 100 units/mL fast acting injection, 5 x 3 mL cartridges",
            maximumQuantityUnits = 5,
        ),
        PbsClient.PbsRecord(
            drugName = "Insulin aspart",
            brandName = "NovoRapid Penfill 3 mL",
            liForm = "Injections (human analogue), cartridges, 100 units per mL, 3 mL, 5",
            scheduleForm = "insulin aspart 100 units/mL injection, 5 x 3 mL cartridges",
            maximumQuantityUnits = 5,
        ),
        PbsClient.PbsRecord(
            drugName = "Insulin aspart",
            brandName = "NovoRapid",
            liForm = "Injection (human analogue) 100 units per mL, 10 mL vial",
            scheduleForm = "insulin aspart 100 units/mL injection, 1 x 10 mL vial",
            maximumQuantityUnits = 5,
        ),
    )

    @Test
    fun `strips trailing dosage form word first when generating pbs drug name candidates`() {
        val candidates = PbsClient.drugNameCandidates("Insulin aspart Vial 100U/mL 5x10mL")
        assertEquals(listOf("insulin aspart", "insulin aspart vial", "insulin"), candidates)
    }

    @Test
    fun `keeps brand subname like flexpen as primary candidate`() {
        val candidates = PbsClient.drugNameCandidates("NovoRapid FlexPen 100U/mL 5x3mL")
        assertEquals(listOf("novorapid flexpen", "novorapid"), candidates)
    }

    @Test
    fun `selects novorapid vial record and extracts 100 units per mL strength`() {
        val info = PbsClient.resolveFromRecords(
            "Insulin aspart Vial 100U/mL 5x10mL",
            insulinAspartRecords,
        )
        assertNotNull(info)
        assertEquals("Insulin aspart", info!!.genericName)
        assertEquals("NovoRapid", info.brandName)
        assertEquals("100 units/mL", info.strength)
        assertEquals("Injection", info.form)
        assertEquals("5", info.quantity)
    }

    @Test
    fun `selects penfill cartridge record when medication text specifies cartridge`() {
        val info = PbsClient.resolveFromRecords(
            "Insulin aspart Cartridge 100U/mL 5x3mL",
            insulinAspartRecords,
        )
        assertNotNull(info)
        assertEquals("Insulin aspart", info!!.genericName)
        assertEquals("NovoRapid Penfill 3 mL", info.brandName)
        assertEquals("100 units/mL", info.strength)
        assertEquals("5", info.quantity)
    }

    @Test
    fun `selects flexpen record when medication text specifies pen`() {
        val info = PbsClient.resolveFromRecords(
            "Insulin aspart Pen 100U/mL 5x3mL",
            insulinAspartRecords,
        )
        assertNotNull(info)
        assertEquals("NovoRapid FlexPen", info!!.brandName)
        assertEquals("100 units/mL", info.strength)
        assertEquals("5", info.quantity)
    }

    @Test
    fun `selects fiasp when medication text specifies fast acting`() {
        val info = PbsClient.resolveFromRecords(
            "Insulin aspart fast acting Cartridge 100U/mL 5x3mL",
            insulinAspartRecords,
        )
        assertNotNull(info)
        assertEquals("Fiasp Penfill", info!!.brandName)
    }

    @Test
    fun `omits brand when multiple generic brands tie on exact schedule form`() {
        val records = listOf(
            PbsClient.PbsRecord(
                drugName = "Amoxicillin",
                brandName = "Alphamox 500",
                liForm = "Capsule 500 mg",
                scheduleForm = "amoxicillin 500 mg capsule, 20",
                maximumQuantityUnits = 20,
            ),
            PbsClient.PbsRecord(
                drugName = "Amoxicillin",
                brandName = "Amoxil",
                liForm = "Capsule 500 mg",
                scheduleForm = "amoxicillin 500 mg capsule, 20",
                maximumQuantityUnits = 20,
            ),
        )
        val info = PbsClient.resolveFromRecords("amoxicillin 500 mg capsule, 20", records)
        assertNotNull(info)
        assertEquals("Amoxicillin", info!!.genericName)
        assertNull(info.brandName)
        assertEquals("500 mg", info.strength)
        assertEquals("Capsule", info.form)
        assertEquals("20", info.quantity)
    }

    @Test
    fun `fallback text parser extracts strength form and pack quantity for insulin vial`() {
        val info = PbsClient.fromTextOnly("Insulin aspart Vial 100U/mL 5x10mL")
        assertNotNull(info)
        assertEquals("Insulin aspart", info!!.genericName)
        assertNull(info.brandName)
        assertEquals("100U/mL", info.strength)
        assertEquals("Vial", info.form)
        assertEquals("5", info.quantity)
    }

    @Test
    fun `extracts concentration rather than container volume`() {
        assertEquals(
            "100 units per mL",
            PbsClient.extractStrength("Injection (human analogue) 100 units per mL, 10 mL vial"),
        )
        assertEquals(
            "100 units/mL",
            PbsClient.extractStrength("insulin aspart 100 units/mL injection, 1 x 10 mL vial"),
        )
        assertEquals(
            "100U/mL",
            PbsClient.extractStrength("Insulin aspart Vial 100U/mL 5x10mL"),
        )
    }
}
