package com.example.obdlab.storage

import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class CommunicationRecordings(root: File) {
    private val directory = File(root, "recordings")

    fun start(): File {
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create recordings directory" }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss-SSS_Z", Locale.ROOT).format(Date())
        return File(directory, "communication_${stamp}_${UUID.randomUUID()}.jsonl").apply {
            check(createNewFile()) { "Cannot create communication recording" }
        }
    }

    fun list(): List<File> = directory.listFiles().orEmpty()
        .filter { it.isFile && it.name.startsWith("communication_") && it.extension == "jsonl" }
        .sortedByDescending { it.lastModified() }

    companion object {
        private fun quote(value: String): String = buildString {
            append('"')
            for (c in value) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (c.code < 32) append("\\u%04x".format(Locale.ROOT, c.code)) else append(c)
                }
            }
            append('"')
        }

        /** Return only after the entry has been written and synced. */
        fun append(file: File, timestamp: String, kind: String, value: String, elapsedMs: Long?) {
            val line = "{\"timestamp\":${quote(timestamp)},\"kind\":${quote(kind)},\"value\":${quote(value)},\"elapsedMs\":${elapsedMs ?: "null"}}\n"
            FileOutputStream(file, true).use {
                it.write(line.toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
        }
    }
}
