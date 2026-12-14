package com.example.cfrivals

import com.example.cfrivals.Models.*
import org.junit.Assert.*
import org.junit.Test

class ContestReviewTest {
    private val start = 1_700_000_000L
    private val end = start + 7200
    private val cutoff = end + 7 * 86_400
    private val contest = Contest(10, "FINISHED", "Sample round", start, end - start)
    private val official = SubmissionParty("CONTESTANT", listOf(PartyMember("Ada")), null)
    private val practice = official.copy(participantType = "PRACTICE")

    private fun event(id: Long, at: Long, index: String = "A", verdict: String = "WRONG_ANSWER") =
        Submission(id, verdict, Problem(10, index, "Task $index", null),
            if (at < end) official else practice, at, testset = "TESTS", contestId = 10)

    private fun review(vararg entries: Submission, now: Long = cutoff + 3 * 86_400) =
        ContestReview.from("ada", entries.toList(), listOf(contest), now)

    @Test fun onlyIndividualContestantAttemptsCreateRoundsAndProblems() {
        val sample = event(1, start)
        val excluded = listOf(
            sample.copy(id = 3, author = null),
            sample.copy(id = 4, author = official.copy(teamId = 123)),
            sample.copy(id = 5, author = official.copy(members = listOf(PartyMember("Other")))),
            sample.copy(id = 6, author = official.copy(participantType = "VIRTUAL")),
            sample.copy(id = 7, author = official.copy(participantType = "OUT_OF_COMPETITION")),
            event(2, end, "B", "OK")
        )
        assertTrue(review(*excluded.toTypedArray()).rounds.isEmpty())
        val round = review(sample, *excluded.toTypedArray()).rounds.single()
        assertEquals(listOf("A"), round.problems.map { it.problem.index })
        assertEquals(ReviewOutcome.OPEN, round.problems.single().outcome)
    }

    @Test fun orderAndStableIdsDecideFirstAcceptanceAndIgnoreOverlappingPages() {
        val first = event(2, end - 1, verdict = "OK")
        val second = first.copy(id = 3)
        val later = event(4, end, verdict = "OK")
        val before = event(1, start)
        val failedAgain = event(5, end + 1)
        val round = review(failedAgain, later, second, first, before, first).rounds.single()
        val task = round.problems.single()
        assertEquals(listOf(before, first, second, later, failedAgain), task.events)
        assertEquals(first, task.firstInRound)
        assertEquals(later, task.firstAfter)
        assertEquals(ReviewOutcome.IN_ROUND, task.outcome)
        assertNull(task.withinSevenDays)
        assertTrue(round.outstanding.isEmpty())
    }

    @Test fun dayNineSolveClosesTheTaskWithoutRewritingSevenDayResults() {
        val round = review(
            event(1, start, "A", "OK"), event(2, end - 1, "B", "OK"),
            event(3, start, "C"), event(4, start, "D"),
            event(5, cutoff - 1, "C", "OK"), event(6, cutoff + 2 * 86_400, "D", "OK")
        ).rounds.single()
        assertTrue(round.followUpComplete)
        assertEquals(listOf("C", "D"), round.outstanding.map { it.problem.index })
        assertEquals(listOf(true, false), round.outstanding.map { it.withinSevenDays })
        assertTrue(round.outstanding.all { it.outcome == ReviewOutcome.LATER })
    }

    @Test fun practiceStartsAtTheFinishAndTheSevenDayCutoffIsExclusive() {
        val a = event(1, start)
        val b = event(2, start, "B")
        val solved = event(3, end, verdict = "OK")
        val early = review(a, b, solved, now = cutoff - 1).rounds.single()
        assertFalse(early.followUpComplete)
        assertEquals(listOf(true, null), early.outstanding.map { it.withinSevenDays })
        val mature = review(a, b, solved, event(4, cutoff, "B", "OK"), now = cutoff).rounds.single()
        assertTrue(mature.followUpComplete)
        assertEquals(listOf(true, false), mature.outstanding.map { it.withinSevenDays })
    }

    @Test fun nonfinalRoundEvidenceCannotBeClaimedAsAnAcceptanceOrRetry() {
        val base = event(1, start)
        val uncertain = listOf(
            base.copy(testset = "PRETESTS"), base.copy(testset = "PRETESTS", verdict = "OK"),
            base.copy(testset = null), base.copy(verdict = "PARTIAL"),
            base.copy(verdict = "TESTING"), base.copy(verdict = null),
            base.copy(verdict = "OK", testset = "TESTS1"), base.copy(verdict = "UNRECOGNIZED")
        )
        for (entry in uncertain) {
            val round = review(entry).rounds.single()
            assertEquals(ReviewOutcome.UNCERTAIN, round.problems.single().outcome)
            assertTrue(round.outstanding.isEmpty())
        }
    }

    @Test fun uncertainPracticeHoldsBackRetryAndOnlyAffectsTheRelevantWeek() {
        val attempt = event(1, start)
        val pending = event(2, end, verdict = "TESTING")
        val early = review(attempt, pending).rounds.single().outstanding.single()
        assertEquals(ReviewOutcome.UNCERTAIN, early.outcome)
        assertNull(early.withinSevenDays)
        val undated = review(attempt, pending.copy(creationTimeSeconds = 0)).rounds.single().outstanding.single()
        assertEquals(ReviewOutcome.UNCERTAIN, undated.outcome)
        assertNull(undated.withinSevenDays)
        val late = review(attempt, pending.copy(creationTimeSeconds = cutoff)).rounds.single().outstanding.single()
        assertEquals(ReviewOutcome.UNCERTAIN, late.outcome)
        assertEquals(false, late.withinSevenDays)
        val virtual = event(3, end, verdict = "OK").copy(author = official.copy(participantType = "VIRTUAL"))
        val conflicted = review(attempt, virtual).rounds.single().problems.single()
        assertEquals(ReviewOutcome.UNCERTAIN, conflicted.outcome)
        assertEquals(listOf(attempt), conflicted.events)
    }

    @Test fun freshSnapshotReflectsARejudgeOfTheSameSubmission() {
        val entry = event(1, start, verdict = "OK")
        assertEquals(ReviewOutcome.IN_ROUND, review(entry).rounds.single().problems.single().outcome)
        val updated = review(entry.copy(verdict = "WRONG_ANSWER")).rounds.single()
        assertEquals(ReviewOutcome.OPEN, updated.outstanding.single().outcome)
    }

    @Test fun missingMetadataAndImpossibleDatesCannotProduceFalseResults() {
        val entry = event(1, start)
        for (round in listOf(contest.copy(startTimeSeconds = null), contest.copy(durationSeconds = 0),
            contest.copy(phase = null), contest.copy(durationSeconds = Long.MAX_VALUE))) {
            val result = ContestReview.from("Ada", listOf(entry), listOf(round), cutoff)
            assertTrue(result.incomplete)
            assertTrue(result.rounds.isEmpty())
        }
        val active = ContestReview.from("Ada", listOf(entry), listOf(contest.copy(phase = "CODING")), cutoff)
        assertTrue(active.rounds.isEmpty())
        assertTrue(review(entry.copy(creationTimeSeconds = end)).incomplete)
        assertTrue(review(entry.copy(contestId = 12)).incomplete)
        val unknown = entry.copy(id = 2, creationTimeSeconds = 0, verdict = "OK")
        assertEquals(ReviewOutcome.UNCERTAIN, review(entry, unknown).rounds.single().problems.single().outcome)
    }
}
