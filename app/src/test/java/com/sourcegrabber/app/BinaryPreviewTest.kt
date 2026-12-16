package com.sourcegrabber.app

import com.sourcegrabber.app.ui.hexDump
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BinaryPreviewTest {

    @Test
    fun hello_rowIsPaddedAndFixedLength() {
        val rows = hexDump("Hello".toByteArray(Charsets.US_ASCII))
        assertEquals(1, rows.size)
        // 8 offset + 2 spaces + 47 hex chars + 2 spaces + | + 16 ascii + |
        assertEquals(77, rows[0].length)
        assertEquals("00000000", rows[0].substring(0, 8))
        assertEquals("48 65 6c 6c 6f", rows[0].substring(10, 24))
        assertTrue(rows[0].endsWith("|Hello           |"))
    }

    @Test
    fun offsetIncrementsAcrossSeventeenBytes() {
        val rows = hexDump(ByteArray(17) { it.toByte() })
        assertEquals(2, rows.size)
        assertEquals("00000000", rows[0].substring(0, 8))
        assertEquals("00000010", rows[1].substring(0, 8))
        assertTrue(rows[1].contains("10"))
    }

    @Test
    fun nonPrintableBytesBecomeDots() {
        val rows = hexDump(byteArrayOf(0x00, 0x01, 0x1F, 0x7F, 'A'.code.toByte()))
        assertTrue(rows[0].endsWith("|....A           |"))
    }

    @Test
    fun truncatesAtMaxBytes() {
        val rows = hexDump(ByteArray(40) { it.toByte() }, maxBytes = 20)
        assertEquals(2, rows.size)
        assertEquals("00000000", rows[0].substring(0, 8))
        assertEquals("00000010", rows[1].substring(0, 8))
    }

    @Test
    fun emptyAndNonPositiveLimitReturnEmpty() {
        assertEquals(emptyList<String>(), hexDump(ByteArray(0)))
        assertEquals(emptyList<String>(), hexDump(byteArrayOf(1, 2), maxBytes = 0))
        assertEquals(emptyList<String>(), hexDump(byteArrayOf(1, 2), maxBytes = -1))
    }
}
