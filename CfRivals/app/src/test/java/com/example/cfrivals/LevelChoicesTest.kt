package com.example.cfrivals

import com.example.cfrivals.Models.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test

class LevelChoicesTest {
    private val now = 1_797_379_200L

    @Test fun chartAndChoicesUseDifferentWindowsAndEveryFilterAgreesWithTheRow() {
        val demo = DemoPractice(now)
        val rival = DemoPractice(now, true)
        val snapshot = ProgressSnapshot(weeklyDemo(now), demo.review, now, demo.topics, demo.practice, demo.levels)
        val page = LevelPage(snapshot.levels, rival.levels, now, null, 1100)
        val row = page.mine.first()
        assertEquals(2, row.eligible)
        assertEquals(1, row.solved)
        assertEquals(1, row.open)
        assertTrue(row.smallSample)
        assertEquals(1, page.rival!!.first().solved)
        assertEquals(1, page.rival!!.first().eligible)
        assertEquals(706, row.attempts.single(LevelFilter.OPEN::matches).problem.contestId)
        assertEquals(158, row.attempts.single(LevelFilter.SOLVED::matches).problem.contestId)
        assertFalse(page.mine.last().attempts.any { it.problem.contestId == 474 })
        assertTrue(snapshot.levels.attempts.any { it.problem.contestId == 474 && it.firstAttempt < page.start })
        val choices = LevelChoices("demo", snapshot, page)
        assertEquals(706, choices.retry!!.contestId)
        assertEquals(977, choices.challenge!!.contestId)
        assertEquals("C", choices.challenge!!.index)
        assertNull(LevelChoices("Lin", snapshot, page).retry)
        assertNull(LevelChoices("Lin", snapshot, page).challenge)

        for (base in 800..3400 step 100) {
            val levels = LevelPage(demo.levels, rival.levels, now, null, base)
            for (band in levels.mine + levels.rival.orEmpty()) {
                assertEquals(band.eligible, band.attempts.count(LevelFilter.MATURE::matches))
                assertEquals(band.pending, band.attempts.count(LevelFilter.PENDING::matches))
                assertEquals(band.open, band.attempts.count(LevelFilter.OPEN::matches))
                assertEquals(band.solved, band.attempts.count(LevelFilter.SOLVED::matches))
                assertEquals(band.unknown, band.attempts.count(LevelFilter.UNKNOWN::matches))
            }
        }
    }

    @Test fun emptyHistoryAllowsVerifiedNewProblemButUnavailableCatalogKeepsOnlyGraph() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        var calls = 0
        var current = ProgressLoad()
        var stored: String? = null
        val owner = PracticeProfile("Ada")
        val queue = RetryQueue(owner, { stored }, { _, json -> stored = json }, { now })
        val session = WeeklyProgressSession(scope, { emptyList() }, {
            if (++calls > 1) error("offline")
            listOf(Contest(977, "FINISHED", "Round 977", now - 12000, 7200))
        }, { _, data -> queue.reconcile(data.review, data.checkedAt, data.practice, data.levels) },
            { current = it }, { now }, Dispatchers.Unconfined)
        fun choice(): LevelChoices {
            assertFalse(current.failed)
            val snapshot = requireNotNull(current.snapshot)
            assertTrue(snapshot.weekly.weeks.isEmpty())
            return LevelChoices("Ada", snapshot, LevelPage(snapshot.levels, null, now, null, 1100))
        }
        try {
            session.load(owner)
            assertEquals(977, choice().challenge!!.contestId)
            assertNull(choice().retry)
            val initial = current.snapshot!!
            assertTrue(queue.saveChallenge(initial.levels, choice().challenge!!, initial.checkedAt))
            val before = requireNotNull(stored)
            session.load(owner, refresh = true)
            assertTrue(current.failed)
            assertSame(initial, current.snapshot)
            assertEquals(before, stored)
            session.load(PracticeProfile("Lin"))
            assertNull(choice().challenge)
            assertEquals(before, stored)
            assertEquals(3, calls)
        } finally {
            scope.cancel()
        }
    }

    @Test fun listedProblemsAreDistinctRatedRegularTasksAndEveryPairHasCandidates() {
        val catalog = LevelCatalog.problems
        assertEquals(catalog.size, catalog.distinctBy { it.contestId to it.index }.size)
        assertTrue(catalog.all { it.index.isNotBlank() && it.name.isNotBlank() && it.problemsetName == null })
        assertEquals((900..3500 step 100).toSet(), catalog.map { it.rating }.toSet())
    }
}
