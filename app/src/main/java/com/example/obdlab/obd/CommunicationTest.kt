package com.example.obdlab.obd

/** Capture raw adapter/ECU evidence, without decoding or clearing faults. */
object CommunicationTest {
    const val COMMAND_TIMEOUT_MS = 10_000L
    val commands = listOf("ATI", "ATRV", "ATDP", "ATDPN", "0100", "0101", "ATH1", "03", "07", "0A", "ATH0")

    /**
     * The caller must reserve one session for the entire sequence. A request
     * returns only after a prompt; it throws if the stream becomes uncertain.
     */
    suspend fun run(
        request: suspend (String, (String) -> Unit) -> String,
        log: (kind: String, value: String, elapsedMs: Long?) -> Unit,
        nanoTime: () -> Long = System::nanoTime,
    ) {
        log("status", "Communication test started (no fault clearing)", null)
        var headersRequested = false
        for (cmd in commands) {
            if (cmd == "ATH1") headersRequested = true
            val start = nanoTime()
            log("command", cmd, null)
            var partial: String? = null
            val response = try {
                request(cmd) { partial = it }
            } catch (error: Exception) {
                val elapsed = (nanoTime() - start) / 1_000_000L
                partial?.let { log("partial response", it, elapsed) }
                log("error", "$cmd: ${error.message ?: error.javaClass.simpleName}", elapsed)
                // A failed transaction may leave unread bytes. Never issue
                // ATH0 (or another request) into a desynchronized stream.
                if (headersRequested) log("status", "ATH0 not confirmed. Reconnect before retrying.", null)
                throw error
            }
            val elapsed = (nanoTime() - start) / 1_000_000L
            // ElmSession strips the prompt; restore it for the diagnostic log.
            log("response", response + ">", elapsed)
            if (cmd == "ATH1" && !acknowledged(response)) {
                log("status", "ATH1 not acknowledged; subsequent responses may omit headers.", null)
            }
            if (cmd == "ATH0" && !acknowledged(response)) {
                error("ATH0 not acknowledged; header state unknown. Reconnect before retrying.")
            }
        }
        log("status", "Communication test complete: all ${commands.size} prompts received. No fault diagnosis inferred.", null)
    }

    private fun acknowledged(response: String) =
        response.lineSequence().any { it.trim().equals("OK", ignoreCase = true) }
}
