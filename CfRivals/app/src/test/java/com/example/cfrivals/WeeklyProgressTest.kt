package com.example.cfrivals

import com.example.cfrivals.Models.*
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class WeeklyProgressTest {
    // 2024-01-01 00:00 UTC was Monday.
    private val monday = 1_704_067_200L
    private val owner = SubmissionParty("PRACTICE", listOf(PartyMember("Ada")), null)
    private val task = Problem(1, "A", "Theatre Square", 1000)
    private fun ac(id: Long, at: Long, p: Problem = task) = Submission(id, "OK", p, owner, at)
    private fun graph(vararg events: Submission) =
        WeeklyProgress.from("ada", events.toList(), setOf(1, 4), monday + WeeklyProgress.WEEK)

    @Test fun earliestAcceptanceOwnsTheWeekAcrossAnUnsortedHistory() {
        val first = ac(2, monday - 1)
        val next = ac(3, monday)
        val data = graph(next, next.copy(id = 4, verdict = "WRONG_ANSWER"), first, first)
        assertEquals(mapOf(monday - WeeklyProgress.WEEK to listOf(task)), data.weeks)
        assertEquals(data, graph(first, next, first))
    }

    @Test fun namedSolveCannotMoveARegularSolveToSunday() {
        val named = ac(1, monday - 1, task.copy(problemsetName = "special", rating = 2400))
        val regular = ac(2, monday)
        assertEquals(graph(regular), graph(named, regular))
        assertEquals(graph(regular), graph(regular, named))
        assertTrue(graph(named).weeks.isEmpty())
    }

    @Test fun namedSetWithoutARoundLeavesAnExactZero() {
        val old = monday - 6 * WeeklyProgress.WEEK
        val named = ac(1, old, task.copy(contestId = 0, problemsetName = "acmsguru"))
        val pending = named.copy(id = 2, creationTimeSeconds = 0, verdict = null)
        val progress = WeeklyProgress.fromCatalog("ada", listOf(named, pending), emptyList(), monday)
        assertEquals(WeeklyProgress(emptyMap(), monday), progress)
        assertNull(progress.firstWeek)

        val regular = named.copy(problem = named.problem.copy(problemsetName = null))
        val missing = WeeklyProgress.fromCatalog("ada", listOf(regular), emptyList(), monday)
        assertTrue(missing.isUncertain(old))
        assertFalse(missing.isUncertain(monday))
    }

    @Test fun namedSolveIsExcludedBeforeCheckingItsDate() {
        val future = ac(1, monday + 2 * WeeklyProgress.WEEK, task.copy(problemsetName = "special"))
        assertEquals(graph(), graph(future))
        assertEquals(WeeklyProgress(emptyMap(), monday),
            WeeklyProgress.fromCatalog("ada", listOf(future), emptyList(), monday))
    }

    @Test fun firstAcceptanceExactlyAtMondayMidnightBelongsToNewWeek() {
        val before = ac(1, monday - 1, task.copy(contestId = 4))
        val atBoundary = ac(2, monday)
        val history = graph(atBoundary, before)
        assertEquals(listOf(task), history.weeks[monday])
        assertEquals(listOf(before.problem), history.weeks[monday - WeeklyProgress.WEEK])
    }

    @Test fun refreshAcrossMondayAdvancesOnlyTheNewSnapshotAndKeepsOlderWeeksReachable() {
        val week = WeeklyProgress.WEEK
        val oldSolve = ac(1, monday - 4 * week)
        val sunday = WeeklyProgress.from("ada", listOf(oldSolve), setOf(1), monday - 1)
        val refreshed = WeeklyProgress.from(
            "ada", listOf(oldSolve, ac(2, monday, task.copy(index = "B"))), setOf(1), monday
        )
        assertEquals(monday - week, sunday.pageEndFor(null))
        assertEquals(monday, refreshed.pageEndFor(null))
        assertEquals(monday, refreshed.pageEndFor(refreshed.lastWeek))
        assertEquals(monday, refreshed.pageEndFor(monday - 3 * week))
        assertEquals(monday - 4 * week, refreshed.pageEndFor(oldSolve.creationTimeSeconds))
        assertEquals(listOf(task), refreshed.weeks[monday - 4 * week])
    }

    @Test fun eligibleIndividualSolvesOnlyAndPartialVerdictsAreExcluded() {
        val base = ac(1, monday)
        val excluded = listOf(
            base.copy(author = null), base.copy(author = owner.copy(teamId = 3)),
            base.copy(author = owner.copy(members = listOf(PartyMember("Other")))),
            base.copy(author = owner.copy(participantType = "MANAGER")),
            base.copy(verdict = "TESTING"), base.copy(verdict = "PARTIAL"),
            base.copy(problem = task.copy(contestId = 999))
        )
        assertTrue(graph(*excluded.toTypedArray()).weeks.isEmpty())
        val accepted = base.copy(author = owner.copy(participantType = "CONTESTANT"))
        assertEquals(listOf(task), graph(*(excluded + accepted).toTypedArray()).weeks[monday])
    }

    @Test fun everyBandAndUnratedReconcilesToTheDistinctProblems() {
        val ratings = listOf(800, 1199, 1200, 1399, 1400, 1599, 1600, 1899, 1900, 2099, 2100, 2399, 2400, null)
        val records = ratings.mapIndexed { i, rating -> ac(i.toLong(), monday, task.copy(index = "A$i", rating = rating)) }
        val rows = graph(*(records.reversed() + records).toTypedArray()).weeks.getValue(monday)
        assertEquals(ratings, rows.map { it.rating })
        val counts = rows.groupingBy { DifficultyBand.of(it.rating) }.eachCount()
        assertEquals(listOf(2, 2, 2, 2, 2, 2, 1, 1), DifficultyBand.entries.map(counts::get))
    }

    @Test fun missingOrFutureTimestampsCannotProduceAFalseZero() {
        assertThrows(IllegalArgumentException::class.java) { graph(ac(1, 0)) }
        assertThrows(IllegalArgumentException::class.java) { graph(ac(1, monday + 8 * WeeklyProgress.DAY)) }
        assertNull(graph().firstWeek)
    }

    @Test fun readsUnixSecondsAndMembershipFromTheActualApiFieldNames() {
        val json = """{"id":42,"creationTimeSeconds":1704067200,"verdict":"OK",
            "author":{"participantType":"VIRTUAL","members":[{"handle":"Ada"}]},
            "problem":{"contestId":1,"index":"A","name":"Theatre Square","rating":1000}}"""
        val parsed = Gson().fromJson(json, Submission::class.java)
        assertEquals(listOf(task), graph(parsed).weeks[monday])
    }
}
