package com.erikraft.tool.lab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardApduEngineTest {
    private val transit = NfcCard(
        id = 1,
        label = "Transit",
        kind = NfcCardKind.TRANSIT,
        uid = "A1B2C3D4",
        atqa = "0400",
        sak = "08",
        sectorBlocks = listOf("00000000000000000000000000000000", "A1B2C3D4"),
        transitSystem = "Lab Transit",
        balanceCents = 1250,
    )

    private val emv = NfcCard(
        id = 2,
        label = "EMV",
        kind = NfcCardKind.EMV,
        uid = "04DEADBEEF1234",
        atqa = "0344",
        sak = "20",
        pan = "4111111111111111",
        expiry = "2912",
        holder = "LAB",
        aid = "A0000000031010",
        appLabel = "VISA CREDIT",
    )

    @Test
    fun transitSelectThenBalanceAndBlock() {
        val session = CardApduEngine.Session()
        val select = CardApduEngine.process(transit, "00A404000AF04D554C5449544F4F4C00", session)
        assertEquals(CardApduEngine.SW_OK, select.sw)
        assertTrue(session.selected)

        val balance = CardApduEngine.process(transit, "90100000", session)
        assertEquals(CardApduEngine.SW_OK, balance.sw)
        assertTrue(balance.data.startsWith("9F79"))
        assertTrue(balance.data.endsWith("0004E2"))

        val block = CardApduEngine.process(transit, "90200100", session)
        assertEquals(CardApduEngine.SW_OK, block.sw)
        assertEquals("A1B2C3D4", block.data)
    }

    @Test
    fun transitRejectsUnknownBlock() {
        val session = CardApduEngine.Session()
        val result = CardApduEngine.process(transit, "90200900", session)
        assertEquals(CardApduEngine.SW_FILE_NOT_FOUND, result.sw)
    }

    @Test
    fun emvSelectPpseAndReadRecords() {
        val session = CardApduEngine.Session()
        val ppse = CardApduEngine.process(emv, "00A404000E325041592E5359532E444446303100", session)
        assertEquals(CardApduEngine.SW_OK, ppse.sw)
        assertTrue(ppse.data.contains("A0000000031010"))

        val aid = CardApduEngine.process(emv, "00A4040007A000000003101000", session)
        assertEquals(CardApduEngine.SW_OK, aid.sw)
        assertTrue(session.selected)

        val gpo = CardApduEngine.process(emv, "80A8000002830000", session)
        assertEquals(CardApduEngine.SW_OK, gpo.sw)
        assertTrue(gpo.data.startsWith("80"))

        val record = CardApduEngine.process(emv, "00B2010C00", session)
        assertEquals(CardApduEngine.SW_OK, record.sw)
        assertTrue(record.data.contains("4111111111111111"))
    }

    @Test
    fun emvRequiresSelection() {
        val result = CardApduEngine.process(emv, "80A8000002830000", CardApduEngine.Session())
        assertEquals(CardApduEngine.SW_CONDITIONS, result.sw)
    }
}
