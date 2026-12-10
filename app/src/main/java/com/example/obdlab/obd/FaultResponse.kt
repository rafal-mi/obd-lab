package com.example.obdlab.obd

import java.util.Locale

enum class FaultService(val request: String, val positive: Int, val label: String) {
    STORED("03", 0x43, "Stored"), PENDING("07", 0x47, "Pending"), PERMANENT("0A", 0x4A, "Permanent")
}

object FaultResponse {
    data class Reply(val responder: String, val codes: List<String>)
    data class Result(val service: FaultService, val raw: String, val replies: List<Reply>, val issues: List<String>)

    /** Spaced ISO-TP CAN single frames only. Never infer zero faults from missing data. */
    fun parse(service: FaultService, raw: String): Result {
        val replies = mutableListOf<Reply>()
        val issues = mutableListOf<String>()
        for (line in raw.split('\r', '\n')) {
            val value = line.trim().uppercase(Locale.ROOT)
            if (value.isEmpty() || value == service.request || value == "SEARCHING...") continue
            val t = value.split(Regex("\\s+"))
            if (!t[0].matches(Regex("[0-9A-F]{3}|[0-9A-F]{8}")) ||
                t.size !in 3..9 || t.drop(1).any { !it.matches(Regex("[0-9A-F]{2}")) }) {
                issues.add(when (value) {
                    "NO DATA" -> "No ECU response"
                    "?" -> "Adapter rejected command"
                    else -> "Unrecognized response: $value"
                })
                continue
            }
            val bytes = t.drop(1).map { it.toInt(16) }
            val length = bytes[0]
            if (length !in 2..7 || bytes.size < length + 1) {
                issues.add("${t[0]}: unsupported or incomplete ISO-TP frame")
                continue
            }
            val data = bytes.subList(1, length + 1)
            if (data[0] == 0x7F && data.size == 3 && data[1] == service.request.toInt(16)) {
                issues.add("${t[0]}: negative response NRC %02X".format(Locale.ROOT, data[2]))
                continue
            }
            if (data[0] != service.positive || data.size != 2 + 2 * data[1]) {
                issues.add("${t[0]}: unexpected service or DTC count")
                continue
            }
            val codes = data.drop(2).chunked(2)
            if (codes.any { it[0] == 0 && it[1] == 0 }) {
                issues.add("${t[0]}: zero DTC in nonempty list")
                continue
            }
            replies.add(Reply(t[0], codes.map { Dtc.decode(it[0], it[1]) }))
        }
        if (replies.isEmpty() && issues.isEmpty()) issues.add("Empty response")
        return Result(service, raw, replies.distinct(), issues)
    }
}
