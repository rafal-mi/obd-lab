package com.example.obdlab.obd

import org.junit.Assert.*
import org.junit.Test

class FaultResponseTest {
    @Test fun pendingP0172() {
        val result = FaultResponse.parse(FaultService.PENDING, "7E8 04 47 01 01 72 00 00 00")
        assertEquals(listOf(FaultResponse.Reply("7E8", listOf("P0172"))), result.replies)
        assertTrue(result.issues.isEmpty())
    }

    @Test fun zeroAndMissingAreDifferent() {
        val empty = FaultResponse.parse(FaultService.STORED, "7E8 02 43 00")
        assertEquals(1, empty.replies.size)
        assertTrue(empty.replies.single().codes.isEmpty())
        assertTrue(empty.issues.isEmpty())
        for (raw in listOf("NO DATA", "?", "", "7E8 04 43 02 01 72", "7E8 10 08 43 03 01 72 01 33")) {
            val result = FaultResponse.parse(FaultService.STORED, raw)
            assertTrue(result.replies.isEmpty())
            assertTrue(result.issues.isNotEmpty())
        }
    }

    @Test fun respondersAndPartialErrorsArePreserved() {
        val result = FaultResponse.parse(FaultService.PERMANENT,
            "7E8 02 4A 00\r18DAF110 04 4A 01 01 72\r7E9 03 7F 0A 11")
        assertEquals(listOf("7E8", "18DAF110"), result.replies.map { it.responder })
        assertEquals(listOf("P0172"), result.replies.last().codes)
        assertEquals(1, result.issues.size)
    }

    @Test fun wrongServiceAndZeroCodeRejected() {
        for (raw in listOf("7E8 02 47 00", "7E8 04 43 01 00 00")) {
            val result = FaultResponse.parse(FaultService.STORED, raw)
            assertTrue(result.replies.isEmpty())
            assertTrue(result.issues.isNotEmpty())
        }
    }
}
