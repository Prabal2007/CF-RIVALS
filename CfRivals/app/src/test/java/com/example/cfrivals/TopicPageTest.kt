package com.example.cfrivals

import com.example.cfrivals.Models.*
import com.example.cfrivals.Models.WeeklyProgress.Companion.DAY
import org.junit.Assert.*
import org.junit.Test

class TopicPageTest {
    private val end = 1000 * DAY
    private val start = end - 28 * DAY
    private fun task(id: Int, at: Long, result: TopicOutcome, rating: Int? = 1200) =
        TopicAttempt(Problem(id, "A", "Task $id", rating), at, null, result, listOf("dp", "graphs", "dp"))

    @Test fun bothBarsUseFirstAttemptAndIncludeOnlyMatureOutcomesOncePerTag() {
        val data = TopicHistory(listOf(
            task(1, start - 1, TopicOutcome.LATE),
            task(2, start, TopicOutcome.ON_TIME),
            task(3, start + DAY, TopicOutcome.OPEN),
            task(4, end - 1, TopicOutcome.PENDING)
        ))
        val page = TopicPage(data, null, false, end - 1, null, null)
        assertEquals(start, page.start)
        assertEquals(listOf("dp", "graphs"), page.rows.map { it.tag })
        for (row in page.rows) {
            assertEquals(50, row.primary.percent)
            assertEquals(2, row.primary.eligible)
            assertEquals(1, row.primary.pending)
            assertEquals(3, row.primary.attempts.size)
            assertEquals(0, row.secondary!!.percent)
            assertEquals(1, row.secondary!!.attempts.single().problem.contestId)
        }
    }

    @Test fun unverifiedRetryOnlyHidesTheAffectedRate() {
        val cutoff = end - 1
        val problem = Problem(101, "A", "First task", 1200, listOf("math"))
        val owner = SubmissionParty("PRACTICE", listOf(PartyMember("Ada")), null)
        val first = Submission(1, "WRONG_ANSWER", problem, owner, cutoff - 7 * DAY - 1, "TESTS", 101)
        val retry = first.copy(id = 2, verdict = "TESTING", creationTimeSeconds = cutoff - 10)
        val second = problem.copy(index = "B", tags = listOf("math", "dp"))
        val solved = first.copy(id = 3, problem = second, verdict = "OK")
        val rounds = listOf(Contest(101, "FINISHED"))
        val rival = solved.copy(author = owner.copy(members = listOf(PartyMember("Lin"))))
        val other = TopicHistory.from("Lin", listOf(rival), rounds, cutoff)
        val entries = listOf(first, retry, solved)
        val mine = TopicHistory.from("Ada", entries, rounds, cutoff)
        val page = TopicPage(mine, other, true, cutoff, null, null)
        val math = page.rows.single { it.tag == "math" }
        assertEquals(1, math.primary.unknown)
        assertEquals(1, math.primary.eligible)
        assertEquals(1, math.primary.solved)
        assertNull(math.primary.percent)
        assertEquals(problem, math.primary.attempts.single { it.outcome == TopicOutcome.UNKNOWN }.problem)
        assertEquals(100, math.secondary!!.percent)
        assertEquals(100, page.rows.single { it.tag == "dp" }.primary.percent)
        assertFalse(PracticeEvidence.from("Ada", entries, rounds, cutoff).canSave("Ada", problem))
        val failed = listOf(first, retry.copy(verdict = "WRONG_ANSWER"))
        assertTrue(PracticeEvidence.from("Ada", failed, rounds, cutoff).canSave("Ada", problem))
    }

    @Test fun sharedWindowKeepsMissingRivalAndUnratedDistinctFromZero() {
        val student = TopicHistory(listOf(task(1, start, TopicOutcome.OPEN, null)))
        val rival = TopicHistory(listOf(task(2, start, TopicOutcome.ON_TIME)))
        val pending = TopicPage(student, null, true, end - DAY / 2, null, null)
        assertNull(pending.rows.first().secondary)
        val page = TopicPage(student, rival, true, end - 1, null, DifficultyBand.FROM_1200)
        assertEquals(page.start, page.secondStart)
        assertNull(page.rows.first().primary.percent)
        assertEquals(100, page.rows.first().secondary!!.percent)
        val unrated = TopicPage(student, rival, true, end - 1, null, DifficultyBand.UNRATED)
        assertEquals(0, unrated.rows.first().primary.percent)
        assertNull(unrated.rows.first().secondary!!.percent)
    }

    @Test fun sparseHistoryJumpsToMatchingWindowAndRestrictsUncertainty() {
        val whenTried = start - 14 * TopicPage.WINDOW
        val student = TopicHistory(listOf(task(1, whenTried, TopicOutcome.ON_TIME),
            task(2, whenTried - 1, TopicOutcome.OPEN)), uncovered = listOf(whenTried))
        val current = TopicPage(student, null, false, end - 1, null, null)
        assertTrue(current.rows.isEmpty())
        assertFalse(current.missing)
        val historical = TopicPage(student, null, false, end - 1, current.latest, null)
        assertEquals(whenTried, historical.start)
        assertTrue(historical.missing)
        assertNull(historical.rows.first().primary.percent)
        assertEquals(0, historical.rows.first().secondary!!.percent)
        assertEquals(end, historical.newer)
    }

    @Test fun sampleShowsOneOfTwoAndLinksTheUnfinishedProblem() {
        val page = TopicPage(topicDemo(end - 1), topicDemo(end - 1, true), true, end - 1, null, null)
        val binary = page.rows.single { it.tag == "binary search" }
        assertEquals(50, binary.primary.percent)
        assertEquals(706, binary.primary.attempts.single { it.outcome == TopicOutcome.OPEN }.problem.contestId)
        assertTrue(binary.secondary!!.attempts.any { it.problem.contestId == 706 && it.outcome == TopicOutcome.ON_TIME })
    }
}
