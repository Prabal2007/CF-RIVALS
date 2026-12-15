package com.example.cfrivals

import com.example.cfrivals.Models.*
import com.example.cfrivals.Models.WeeklyProgress.Companion.WEEK
import org.junit.Assert.*
import org.junit.Test

class WeeklyPageTest {
    private val monday = 1_704_067_200L
    private val a = Problem(4, "A", "Watermelon", 800)
    private val b = Problem(4, "B", "Before an Exam", 1200)
    private val c = Problem(4, "C", "Registration System", null)
    private val owner = WeeklyProgress(mapOf(monday to listOf(a)), monday)
    private val other = WeeklyProgress(
        mapOf(monday - WEEK to listOf(a, b, c), monday - 8 * WEEK to listOf(b)), monday
    )

    @Test fun commonScaleIncludesBothHandlesAndEverySegmentMatchesTheDrillDown() {
        val page = WeeklyPage(owner, other, null)
        assertEquals(3, page.maximum)
        assertEquals(listOf(0, 0, 0, 1), page.weeks.map { it.owner.total })
        assertEquals(listOf(0, 0, 3, 0), page.weeks.map { it.rival!!.total })
        assertEquals(listOf(a, b, c), page.weeks[2].rival!!.problems)
        assertEquals(setOf(DifficultyBand.BELOW_1200, DifficultyBand.FROM_1200, DifficultyBand.UNRATED), page.bands)
        for (week in page.weeks) {
            for (bar in listOf(week.owner, week.rival!!)) assertEquals(bar.problems.size, bar.bands.values.sum())
        }
    }

    @Test fun navigationCanReachWeeksWhereOnlyTheRivalWasActive() {
        val empty = WeeklyProgress(emptyMap(), monday)
        val page = WeeklyPage(empty, other, null)
        assertTrue(page.earlier)
        assertFalse(page.later)
        val old = WeeklyPage(empty, other, monday - 8 * WEEK)
        assertEquals(monday - 8 * WEEK, old.end)
        assertFalse(old.earlier)
        assertTrue(old.later)
        assertEquals(monday - WEEK, old.lastActive)
        assertEquals(1, old.weeks.last().rival!!.total)
        assertTrue(WeeklyPage(empty, null, null).weeks.all { it.rival == null })
        assertTrue(WeeklyPage(empty, empty, null).weeks.all { it.rival?.total == 0 })
    }

    @Test fun sharedWeekUsesTheNewestActualOverlapOutsideTheCurrentPage() {
        val shared = monday - 8 * WEEK
        val both = WeeklyProgress(mapOf(shared to listOf(b), monday to listOf(c)), monday)
        assertEquals(shared, WeeklyPage(both, other, null).sharedWeek)
        assertNull(WeeklyPage(both, other, shared).sharedWeek)
        assertNull(WeeklyPage(owner, other, null).sharedWeek)
    }

    @Test fun neverCombineDifferentCurrentWeeks() {
        assertThrows(IllegalArgumentException::class.java) {
            WeeklyPage(owner, other.copy(currentWeek = monday - WEEK), null)
        }
    }
}
