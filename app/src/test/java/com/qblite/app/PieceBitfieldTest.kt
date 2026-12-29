package com.qblite.app

import com.qblite.app.model.FormatUtils
import com.qblite.app.model.PieceState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PieceBitfieldTest {

    @Test
    fun computePieceStats_countsAllStates() {
        val m = PieceState.MISSING.code.toByte()
        val d = PieceState.DOWNLOADING.code.toByte()
        val h = PieceState.HAVE.code.toByte()
        val stats = FormatUtils.computePieceStats(byteArrayOf(h, h, d, m, h, m))
        assertEquals(6, stats.total)
        assertEquals(3, stats.have)
        assertEquals(1, stats.downloading)
        assertEquals(2, stats.missing)
    }

    @Test
    fun bucketPieceStates_handlesSmallAndLargeArrays() {
        val m = PieceState.MISSING.code.toByte()
        val d = PieceState.DOWNLOADING.code.toByte()
        val h = PieceState.HAVE.code.toByte()

        assertArrayEquals(ByteArray(0), FormatUtils.bucketPieceStates(ByteArray(0), 10))
        assertArrayEquals(byteArrayOf(h, m), FormatUtils.bucketPieceStates(byteArrayOf(h, m), 10))

        val large = byteArrayOf(
            h, h, h, h, // bucket 0: all HAVE
            m, d, m, m, // bucket 1: contains DOWNLOADING
            h, m, m, m, // bucket 2: minority HAVE -> MISSING
            h, h, m, m  // bucket 3: 50% HAVE -> HAVE
        )
        assertArrayEquals(byteArrayOf(h, d, m, h), FormatUtils.bucketPieceStates(large, 4))
    }
}
