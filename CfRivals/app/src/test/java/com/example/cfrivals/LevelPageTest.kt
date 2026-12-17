package com.example.cfrivals

import com.example.cfrivals.Models.*
import com.example.cfrivals.Models.WeeklyProgress.Companion.DAY
import org.junit.Assert.*
import org.junit.Test

class LevelPageTest {
    private val end = 1000 * DAY
    private val start = end - 28 * DAY
    private fun row(id: Int, rating: Int?, at: Long = start, outcome: TopicOutcome = TopicOutcome.OPEN) =
        LevelAttempt(Problem(id, "A", "Problem $id", rating), at,
            if (outcome == TopicOutcome.ON_TIME) at else null, outcome, outcome == TopicOutcome.OPEN)

    @Test fun adjacentBandsUseTheSameDatesAndNonoverlappingHalfOpenRanges() {
        val student = LevelHistory(listOf(
            row(1, 1199), row(2, 1200), row(3, 1299, start + DAY), row(4, 1300),
            row(5, 1399, end - 1, TopicOutcome.PENDING), row(6, 1400), row(7, null),
            row(8, 1200, start - 1), row(9, 1200, end)
        ))
        val rival = LevelHistory(listOf(row(10, 1300, start - 1), row(11, 1300), row(12, null)))
        val page = LevelPage(student, rival, end - 1, null, 1200)
        assertEquals(start, page.start)
        assertEquals(end, page.end)
        assertEquals(1, page.unrated)
        assertEquals(1, page.rivalUnrated)
        assertEquals(listOf(1200, 1300), page.mine.map { it.lower })
        fun ids(band: LevelBand) = band.attempts.map { it.problem.contestId }
        assertEquals(listOf(3, 2), ids(page.mine[0]))
        assertEquals(listOf(5, 4), ids(page.mine[1]))
        assertEquals(emptyList<Int>(), ids(page.rival!!.first()))
        assertEquals(listOf(11), ids(page.rival!!.last()))
        assertEquals(1, page.mine.last().pending)
    }

    @Test fun sampleSizeAndOpenCountsAreIndependentOfPendingAndUncertainOutcomes() {
        val known = listOf(row(1, 1200), row(2, 1200, outcome = TopicOutcome.ON_TIME),
            row(3, 1200, outcome = TopicOutcome.ON_TIME))
        val pending = row(4, 1200, end - 1, TopicOutcome.PENDING).copy(isOpen = true)
        val unknown = row(5, 1200, outcome = TopicOutcome.UNKNOWN)
        val band = LevelBand(1200, known + pending + unknown)
        assertEquals(3, band.eligible)
        assertEquals(2, band.solved)
        assertEquals(2, band.open)
        assertEquals(1, band.pending)
        assertEquals(1, band.unknown)
        assertTrue(band.smallSample)
        assertTrue(band.uncertain)
        assertFalse(LevelBand(1200, emptyList()).smallSample)
        assertTrue(LevelBand(1200, known + row(6, 1200)).smallSample)
        assertFalse(LevelBand(1200, known + row(6, 1200) + row(7, 1200)).smallSample)
    }

    @Test fun sparsePeriodsSkipOtherRatingsAndAlwaysOfferAReturnToToday() {
        val previous = start - 10 * LevelPage.WINDOW
        val student = LevelHistory(listOf(row(1, 1200, previous), row(2, 800, start - 1)))
        val rival = LevelHistory(listOf(row(3, 1300, previous - 1)), incomplete = true)
        fun page(anchor: Long?) = LevelPage(student, rival, end - 1, anchor, 1200)
        val today = page(null)
        assertTrue(today.incomplete)
        assertFalse(today.mine.first().uncertain)
        assertTrue(today.rival!!.first().uncertain)
        assertEquals(today.latest, today.earlier)
        val active = page(today.latest)
        assertEquals(previous, active.start)
        assertEquals(1, active.mine.first().open)
        assertEquals(end, active.newer)
        assertNull(active.latest)
        val oldest = page(active.earlier)
        assertNull(oldest.earlier)
        assertEquals(1, oldest.rival!!.last().open)
        assertEquals(active.end, oldest.newer)
        assertEquals(end, page(end + DAY).end)
        assertNull(LevelPage(student, null, end - 1, null, 1200).rival)
    }

    @Test fun weeklyShortcutKeepsHistoricalPagesDisjointUntilDatesAreExplicitlyReset() {
        val monday = end - 10 * DAY
        val history = LevelHistory(listOf(
            row(1, 1200, monday - 25 * DAY),
            row(2, 1200, monday - 29 * DAY),
            row(3, 1200, end - DAY)
        ))
        fun page(anchor: Long?) = LevelPage(history, null, end - 1, anchor, 1200)
        val chosen = page(monday)
        assertTrue(chosen.canResetDates)
        assertEquals(1, chosen.mine.first().attempts.single().problem.contestId)
        assertNull(chosen.newer)
        val previous = page(chosen.earlier)
        assertEquals(chosen.start, previous.end)
        assertEquals(2, previous.mine.first().attempts.single().problem.contestId)
        assertEquals(monday, previous.newer)
        assertEquals(3, page(null).mine.first().attempts.single().problem.contestId)
        assertFalse(page(null).canResetDates)
    }

    @Test fun offlineExampleAllowsOneRetryAndAHigherProblemWithNoPreviousAttempt() {
        val at = end - 1
        val owner = DemoPractice(at).levels
        val rival = DemoPractice(at, rival = true).levels
        val page = LevelPage(owner, rival, at, null, 1100)
        val low = page.mine.first()
        assertEquals(2, low.eligible)
        assertEquals(1, low.solved)
        assertEquals(706, low.attempts.single { it.isOpen }.problem.contestId)
        assertEquals(1, page.rival!!.first().solved)
        assertEquals(1, page.rival!!.first().eligible)
        val options = LevelCatalog.problems.filter { it.rating == 1200 }
        assertNull(owner.verifiedNew("demo", options.single { it.contestId == 474 }, at))
        val choice = options.first { owner.verifiedNew("demo", it, at) != null }
        assertEquals(977, choice.contestId)
        assertEquals("C", choice.index)
    }
}
