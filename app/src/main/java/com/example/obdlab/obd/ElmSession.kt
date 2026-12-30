package com.example.obdlab.obd

import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException
import android.util.Log
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Serializes adapter commands and reads until the ELM/STN '>' prompt.
 * No PID decoding or vehicle-specific assumptions live here.
 *
 * Use from one coroutine at a time; callers must provide a transport whose
 * read operation eventually returns or throws on timeout/disconnection.
 */
class ElmSession(private val transport: ObdTransport) {
    private fun trace(message: String) { runCatching { Log.d("ElmSession", message) } }

    suspend fun command(
        command: String,
        maxResponseBytes: Int = 8192,
        onPartialResponse: (String) -> Unit = {},
    ): String {
        require(command.isNotBlank()) { "Command must not be blank" }
        require('\r' !in command && '\n' !in command) { "One command per call" }
        require(maxResponseBytes > 0)

        val response = ByteArrayOutputStream()
        try {
            trace("TX: $command")
            transport.write((command + "\r").toByteArray(Charsets.US_ASCII))
            while (response.size() < maxResponseBytes) {
                val chunk = transport.read(minOf(256, maxResponseBytes - response.size()))
                if (chunk.isEmpty()) throw IllegalStateException("Adapter disconnected before prompt")
                val promptIndex = chunk.indexOf('>'.code.toByte())
                if (promptIndex >= 0) {
                    response.write(chunk, 0, promptIndex)
                    return response.toString(Charsets.US_ASCII.name()).also { trace("RX: " + it.replace("\r", "\\r").replace("\n", "\\n")) }
                }
                response.write(chunk)
            }
            throw IllegalStateException("Adapter response exceeded $maxResponseBytes bytes")
        } catch (error: Exception) {
            if (response.size() > 0) onPartialResponse(response.toString(Charsets.US_ASCII.name()))
            throw error
        }
    }

    /**
     * Bound a diagnostic transaction. Timing out alone cannot interrupt a
     * blocking Bluetooth InputStream.read(); close the transport before
     * joining the in-flight task. The manager then invalidates the session.
     */
    suspend fun commandWithDeadline(
        command: String,
        timeoutMillis: Long,
        onPartialResponse: (String) -> Unit = {},
    ): String = supervisorScope {
        require(timeoutMillis > 0)
        val inFlight = async {
            this@ElmSession.command(command, onPartialResponse = onPartialResponse)
        }
        try {
            withTimeoutOrNull(timeoutMillis) { inFlight.await() }
                ?: throw SocketTimeoutException("No complete adapter response within ${timeoutMillis} ms")
        } finally {
            if (!inFlight.isCompleted) {
                withContext(NonCancellable) {
                    // Do not reuse a stream that may still contain an unfinished reply.
                    runCatching { transport.disconnect() }
                    inFlight.cancelAndJoin()
                }
            }
        }
    }
}
