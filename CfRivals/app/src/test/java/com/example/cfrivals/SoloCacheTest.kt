package com.example.cfrivals

import com.example.cfrivals.Models.Problem
import com.example.cfrivals.Models.SoloRecord
import com.example.cfrivals.Models.SoloSnapshot
import org.junit.Assert.*
import org.junit.Test

class SoloCacheTest {
    private val a = Problem(4, "A", "Watermelon", 800)
    private val b = Problem(12, "B2", "雪 & sun", null)
    private val list = SoloSnapshot(listOf(b, a), uncertain = false, syncedAt = 1_798_219_352_000L)
    private val record = SoloRecord("handle/ada", 0, list)

    @Test fun orderAndUnratedTitlesSurviveWithoutTags() {
        val first = b.copy(tags = listOf("implementation"))
        val json = record.copy(snapshot = list.copy(problems = listOf(first, a))).encode()
        assertFalse(json.contains("implementation"))
        assertFalse(json.contains("tags"))
        assertEquals(record, SoloRecord.decode(json))
    }

    @Test fun emptyAndStillJudgingStayDistinct() {
        for (uncertain in listOf(false, true)) {
            val result = record.copy(version = 17, snapshot = list.copy(problems = emptyList(), uncertain = uncertain))
            assertEquals(result, SoloRecord.decode(result.encode()))
        }
    }

    @Test fun missingFieldsCannotDefaultToACompleteList() {
        val json = record.encode()
        for (field in listOf("\"version\":0,", "\"uncertain\":false,", "\"owner\":\"handle/ada\",", "\"index\":\"A\",")) {
            assertTrue(json.contains(field))
            assertNull(SoloRecord.decode(json.replace(field, "")))
        }
    }

    @Test fun damageToOneRowRejectsTheWholeList() {
        val json = record.encode()
        for (damaged in listOf(
            "", "null", json.dropLast(1), json + "[]",
            json.replace("\"contestId\":4", "\"contestId\":0"),
            json.replace("Watermelon", " "),
            json.replace("\"B2\"", "\"../B\""),
            json.replace("false", "\"false\""),
            json.replace("\"format\":1", "\"format\":2")
        )) assertNull(SoloRecord.decode(damaged))
    }

    @Test fun duplicateKeysCannotInflateTheRestoredCount() {
        val json = record.encode().replace("\"contestId\":12", "\"contestId\":4").replace("\"B2\"", "\"a\"")
        assertNull(SoloRecord.decode(json))
    }

    @Test fun demoAndInvalidSyncTimeAreNeverStored() {
        assertThrows(IllegalArgumentException::class.java) { record.copy(owner = "demo").encode() }
        assertThrows(IllegalArgumentException::class.java) { record.copy(snapshot = list.copy(syncedAt = 0)).encode() }
        assertThrows(IllegalArgumentException::class.java) { record.copy(version = -1).encode() }
    }
}
