package com.example.cfrivals

import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.endPractice
import org.junit.Assert.*
import org.junit.Test

class EndPracticeTest {
    private val student = PracticeProfile("  Mixed_Case ", "Rival")
    private val writes = mutableListOf<String>()

    private fun finish(
        profile: PracticeProfile,
        remove: Boolean,
        fail: String? = null,
        current: () -> PracticeProfile = { profile }
    ): Boolean {
        fun write(key: String): Boolean {
            writes += key
            return fail != key
        }
        return endPractice(profile, remove, current, ::write, ::write) { write("end") }
    }

    @Test fun keepingDoesNotTouchAnyPracticeData() {
        assertTrue(finish(student, false))
        assertEquals(listOf("end"), writes)
    }

    @Test fun removalIsBoundToTheActiveHandleAndIgnoresTheRival() {
        assertTrue(finish(student, true))
        assertEquals(listOf("v1/handle/mixed_case", "handle/mixed_case", "end"), writes)
    }

    @Test fun demoCannotRemoveAStoredOwnerEvenWhenTheirNameIsDemo() {
        assertTrue(finish(PracticeProfile("Demo", "Rival", demo = true), true))
        assertEquals(listOf("v1/demo", "demo", "end"), writes)
        writes.clear()
        assertTrue(finish(PracticeProfile("Demo"), true))
        assertEquals(listOf("v1/handle/demo", "handle/demo", "end"), writes)
    }

    @Test fun missingOrSwitchedProfileCannotBeErasedByAStaleConfirmation() {
        assertFalse(finish(PracticeProfile(), true))
        assertFalse(finish(PracticeProfile("   "), true))
        assertFalse(finish(student, true) { PracticeProfile("Rival") })
        assertTrue(writes.isEmpty())
    }

    @Test fun aFailedStepStopsWithoutClaimingCompletion() {
        val steps = listOf("v1/handle/mixed_case", "handle/mixed_case", "end")
        for ((i, failed) in steps.withIndex()) {
            writes.clear()
            assertFalse(finish(student, true, failed))
            assertEquals(steps.take(i + 1), writes)
        }
    }
}
