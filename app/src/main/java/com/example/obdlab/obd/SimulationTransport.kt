package com.example.obdlab.obd

import java.util.Locale
import kotlin.math.cos

/** In-process synthetic ELM transport, not a real vehicle or fault diagnosis. */
class SimulationTransport(private val focus2007: Boolean = false) : ObdTransport {
    private var connected = false
    private var response = byteArrayOf()
    private var step = 0
    private var rpmStep = 0
    private var headers = false
    override suspend fun connect() { connected = true; step = 0; rpmStep = 0 }
    override suspend fun disconnect() { connected = false; response = byteArrayOf() }
    override suspend fun write(bytes: ByteArray) {
        check(connected)
        val cmd = bytes.toString(Charsets.US_ASCII).trim().uppercase(Locale.ROOT)
        val pedal = (127.5 * (1 - cos(step * Math.PI / 80))).toInt().coerceIn(0,255)
        val answer = when (cmd) {
            "ATZ" -> { headers = false; step = 0; rpmStep = 0; "ELM327 SIMULATION" }
            "ATI" -> "ELM327 SIMULATION"
            "ATH1" -> { headers = true; "OK" }
            "ATH0" -> { headers = false; "OK" }
            "ATDP" -> "ISO 15765-4 (CAN 11/500) SIMULATED"
            "ATDPN" -> "A6"
            "0100" -> if (focus2007) "41 00 98 3B 00 11" else "41 00 00 10 00 01"
            "0120" -> if (focus2007) "41 20 A0 00 00 00" else "41 20 00 00 00 01"
            "0140" -> if (focus2007) "NO DATA" else "41 40 00 C0 00 40"
            "0149" -> if (focus2007) "NO DATA" else "41 49 %02X".format(Locale.ROOT, pedal)
            "014A" -> if (focus2007) "NO DATA" else "41 4A %02X".format(Locale.ROOT, pedal / 2)
            "015A" -> if (focus2007) "NO DATA" else { step++; "41 5A %02X".format(Locale.ROOT, pedal) }
            "010C" -> if (focus2007) "NO DATA" else {
                val rpm = (850 + 650 * (1 - cos(rpmStep++ * Math.PI / 10))).toInt()
                val raw = rpm * 4
                "41 0C %02X %02X".format(Locale.ROOT, raw / 256, raw % 256)
            }
            "03" -> if (focus2007) "NO DATA" else "43 00"
            "07" -> if (focus2007) "NO DATA" else "47 00"
            "0A" -> if (focus2007) "NO DATA" else "4A 00"
            else -> if (cmd.startsWith("AT")) "OK" else "NO DATA"
        }
        val payload = if (headers && cmd.matches(Regex("[0-9A-F]+")) && answer != "NO DATA")
            "7E8 %02X ".format(Locale.ROOT, answer.split(" ").size) + answer else answer
        response = (payload + "\r>").toByteArray(Charsets.US_ASCII)
    }
    override suspend fun read(maxBytes: Int): ByteArray {
        check(connected)
        val count = minOf(maxBytes, response.size)
        val chunk = response.copyOfRange(0, count)
        response = response.copyOfRange(count, response.size)
        return chunk
    }
}
