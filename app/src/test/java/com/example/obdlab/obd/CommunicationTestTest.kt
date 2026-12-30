package com.example.obdlab.obd

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class CommunicationTestTest {
    private data class Entry(val kind: String, val value: String, val elapsedMs: Long?)

    @Test
    fun capturesEveryPromptInOrderWithoutInterpretingFaults() = runBlocking {
        val expected = listOf("ATI", "ATRV", "ATDP", "ATDPN", "0100", "0101", "ATH1", "03", "07", "0A", "ATH0")
        val replies = listOf("ELM327 v1.5\r", "12.4V\r", "ISO 15765-4\r", "A6\r",
            "41 00 98 3B 00 11\r", "41 01 00 06 80 00\r", "OK\r",
            "7E8 02 43 00\r", "NO DATA\r", "?\r", "OK\r")
        val events = mutableListOf<Entry>()
        var count = 0
        var now = 0L
        CommunicationTest.run(
            request = { cmd, _ ->
                assertEquals(expected[count], cmd)
                assertEquals(Entry("command", cmd, null), events.last())
                now += 25_000_000L
                replies[count++]
            },
            log = { kind, value, elapsed -> events.add(Entry(kind, value, elapsed)) },
            nanoTime = { now },
        )
        assertEquals(expected, events.filter { it.kind == "command" }.map { it.value })
        assertTrue(expected.all(DiagnosticCommands::isAllowed))
        assertFalse(DiagnosticCommands.isAllowed("04"))
        assertEquals(replies.map { Entry("response", it + ">", 25L) },
            events.filter { it.kind == "response" })
        assertTrue(events.last().value.contains("all 11 prompts received"))
        assertTrue(events.last().value.contains("No fault diagnosis inferred"))
    }

    @Test
    fun interruptedStreamIsNotReusedForHeaderRestoreOrFurtherCommands() = runBlocking {
        val events = mutableListOf<Entry>()
        val failure = IOException("Disconnected before prompt")
        val caught = runCatching {
            CommunicationTest.run(
                request = { cmd, partial ->
                    if (cmd == "03") {
                        partial("7E8 02")
                        throw failure
                    }
                    "OK\r"
                },
                log = { kind, value, elapsed -> events.add(Entry(kind, value, elapsed)) },
            )
        }.exceptionOrNull()
        assertSame(failure, caught)
        assertEquals(listOf("ATI", "ATRV", "ATDP", "ATDPN", "0100", "0101", "ATH1", "03"),
            events.filter { it.kind == "command" }.map { it.value })
        assertEquals("7E8 02", events.single { it.kind == "partial response" }.value)
        assertTrue(events.last().value.contains("ATH0 not confirmed"))
        assertFalse(events.any { it.value.startsWith("Communication test complete") })
    }

    @Test
    fun adapterRejectionIsLoggedAndHeaderRestoreStillAttempted() = runBlocking {
        val events = mutableListOf<Entry>()
        val caught = runCatching {
            CommunicationTest.run(
                request = { cmd, _ -> if (cmd in listOf("ATH1", "ATH0")) "?\r" else "NO DATA\r" },
                log = { kind, value, elapsed -> events.add(Entry(kind, value, elapsed)) },
            )
        }.exceptionOrNull()
        assertTrue(caught is IllegalStateException)
        assertEquals("ATH0", events.last { it.kind == "command" }.value)
        assertTrue(events.any { it.value.contains("ATH1 not acknowledged") })
        assertTrue(caught?.message.orEmpty().contains("ATH0 not acknowledged"))
        assertFalse(events.any { it.value.startsWith("Communication test complete") })
    }
}
