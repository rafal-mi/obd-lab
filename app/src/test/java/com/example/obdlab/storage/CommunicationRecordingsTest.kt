package com.example.obdlab.storage

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CommunicationRecordingsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun interruptedRecordingSurvivesNewStoreAndNewTest() {
        val root = folder.root
        val first = CommunicationRecordings(root).start()
        CommunicationRecordings.append(first, "t1", "command", "03", null)
        CommunicationRecordings.append(first, "t2", "partial response", "7E8\r\n", 12)
        val reopened = CommunicationRecordings(root)
        assertEquals(listOf(first), reopened.list())
        val second = reopened.start()
        assertNotEquals(first, second)
        assertEquals(setOf(first, second), CommunicationRecordings(root).list().toSet())
        assertEquals(listOf(
            "{\"timestamp\":\"t1\",\"kind\":\"command\",\"value\":\"03\",\"elapsedMs\":null}",
            "{\"timestamp\":\"t2\",\"kind\":\"partial response\",\"value\":\"7E8\\r\\n\",\"elapsedMs\":12}"
        ), first.readLines())
    }

    @Test fun escapesQuotesBackslashesAndControlCharacters() {
        val file = CommunicationRecordings(folder.root).start()
        CommunicationRecordings.append(file, "t", "response", "\"\\\t\u0000", 0)
        assertTrue(file.readText().contains("\\\"\\\\\\t\\u0000"))
        assertEquals(1, file.readLines().size)
    }
}
