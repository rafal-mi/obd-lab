package com.example.obdlab.obd

import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ElmSessionTest {
    @Test
    fun readsFragmentedResponseUntilPrompt() {
        val fake = FakeTransport(listOf("ELM327 ", "v1.3a\r\r", ">"))
        val response = immediate { ElmSession(fake).command("ATI") }
        assertEquals("ELM327 v1.3a\r\r", response)
        assertEquals("ATI\r", fake.written)
    }

    @Test
    fun rejectsMultilineCommands() {
        val fake = FakeTransport(emptyList())
        assertThrows(IllegalArgumentException::class.java) {
            immediate { ElmSession(fake).command("ATI\rSTI") }
        }
    }

    @Test
    fun deadlineDisconnectsAnUnfinishedTransactionAndKeepsPartialResponse() = runBlocking {
        val disconnected = CountDownLatch(1)
        var reads = 0
        val fake = object : ObdTransport {
            override suspend fun connect() = Unit
            override suspend fun write(bytes: ByteArray) = Unit
            override suspend fun read(maxBytes: Int): ByteArray {
                if (reads++ == 0) return "SEARCHING...\r".toByteArray()
                // Simulate a read that cannot complete until the transport closes.
                return withContext(Dispatchers.IO) {
                    check(disconnected.await(5, TimeUnit.SECONDS)) { "Test read was not unblocked" }
                    byteArrayOf()
                }
            }
            override suspend fun disconnect() { disconnected.countDown() }
        }
        var partial: String? = null
        val error = runCatching {
            ElmSession(fake).commandWithDeadline("03", 500) { partial = it }
        }.exceptionOrNull()
        assertTrue(error is SocketTimeoutException)
        assertEquals(0L, disconnected.count)
        assertEquals("SEARCHING...\r", partial)
    }

    @Test
    fun completedTransactionDoesNotCloseTransport() = runBlocking {
        val fake = FakeTransport(listOf("NO DATA\r", ">"))
        assertEquals("NO DATA\r", ElmSession(fake).commandWithDeadline("0A", 10_000))
        assertEquals("0A\r", fake.written)
        assertTrue(!fake.disconnected)
    }

    /** Test-only runner: fake operations never suspend. */
    private fun <T> immediate(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(object : Continuation<T> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(value: Result<T>) { result = value }
        })
        return checkNotNull(result).getOrThrow()
    }

    private class FakeTransport(chunks: List<String>) : ObdTransport {
        private val pending = ArrayDeque(chunks)
        var written = ""
        var disconnected = false
        override suspend fun connect() = Unit
        override suspend fun write(bytes: ByteArray) {
            written += bytes.toString(Charsets.US_ASCII)
        }
        override suspend fun read(maxBytes: Int): ByteArray =
            if (pending.isEmpty()) byteArrayOf() else pending.removeFirst().toByteArray()
        override suspend fun disconnect() { disconnected = true }
    }
}
