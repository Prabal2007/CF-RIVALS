package com.example.cfrivals

import com.example.cfrivals.Models.*
import org.junit.Assert.*
import org.junit.Test

class TopicHistoryTest {
    private val day = 86_400L
    private val start = 1_700_000_000L
    private val end = start + 60 * day
    private val contests = listOf(Contest(279, "FINISHED"), Contest(706, "FINISHED"), Contest(4, "CODING"))
    private val party = SubmissionParty("PRACTICE", listOf(PartyMember("Ada")), null)
    private val books = Problem(279, "B", "Books", 1400, listOf("binary search", "two pointers"))
    private val drink = Problem(706, "B", "Interesting drink", 1100, listOf("binary search"))
    private val attempt = Submission(1, "WRONG_ANSWER", books, party, start, "TESTS", 279)
    private fun ok(seconds: Long) = attempt.copy(id = 2L, creationTimeSeconds = start + seconds, verdict = "OK")
    private fun history(vararg entries: Submission, cutoff: Long = end) =
        TopicHistory.from("ada", entries.toList(), contests, cutoff)

    @Test fun firstAttemptPrecedesWindowFilteringAndEachProblemHasDistinctNormalizedTags() {
        val old = attempt.copy(problem = books.copy(tags = listOf(" Binary Search ", "BINARY SEARCH", "")))
        val late = ok(45 * day)
        val sameLetter = attempt.copy(id = 3, contestId = 706, problem = drink, creationTimeSeconds = end - 10 * day)
        val rows = history(late, old, late, sameLetter, old).attempts
        assertEquals(2, rows.size)
        assertEquals(TopicOutcome.OPEN, rows.first().outcome)
        assertEquals(start, rows.last().firstAttempt)
        assertEquals(start + 45 * day, rows.last().firstSolve)
        assertEquals(TopicOutcome.LATE, rows.last().outcome)
        assertEquals(listOf("binary search", "two pointers"), rows.last().tags)
        assertEquals(listOf(706), rows.filter { it.firstAttempt > end - 28 * day }.map { it.problem.contestId })
    }

    @Test fun maturityAndFirstAcceptanceUseSeparateHalfOpenBoundaries() {
        val deadline = start + 7 * day
        val early = ok(7 * day - 1)
        val exact = ok(7 * day)
        fun only(vararg entries: Submission, cutoff: Long) = history(attempt, *entries, cutoff = cutoff).attempts.single()
        val pending = only(early, cutoff = deadline - 1)
        assertEquals(TopicOutcome.PENDING, pending.outcome)
        assertEquals(deadline - 1, pending.firstSolve)
        assertEquals(TopicOutcome.ON_TIME, only(early, cutoff = deadline).outcome)
        assertEquals(TopicOutcome.LATE, only(exact, cutoff = deadline).outcome)
        val future = only(ok(7 * day + 1), cutoff = deadline)
        assertEquals(TopicOutcome.OPEN, future.outcome)
        assertNull(future.firstSolve)
        assertTrue(history(attempt, cutoff = start - 1).attempts.isEmpty())
    }

    @Test fun unjudgedTeamForeignUnsupportedActiveAndGymEntriesNeverStartAnAttempt() {
        val ignored = listOf(
            attempt.copy(verdict = "TESTING"), attempt.copy(verdict = "SKIPPED"),
            attempt.copy(verdict = null), attempt.copy(verdict = "FAILED"),
            attempt.copy(author = party.copy(teamId = 42)),
            attempt.copy(author = party.copy(members = listOf(PartyMember("Ada"), PartyMember("Lin")))),
            attempt.copy(author = party.copy(members = listOf(PartyMember("Lin")))),
            attempt.copy(author = party.copy(participantType = "MANAGER")),
            attempt.copy(contestId = 4, problem = books.copy(contestId = 4)),
            attempt.copy(contestId = 100123, problem = books.copy(contestId = 100123)),
            attempt.copy(problem = books.copy(problemsetName = "Training"))
        )
        assertEquals(TopicHistory(emptyList()), history(*ignored.toTypedArray()))
        for (mode in listOf("VIRTUAL", "CONTESTANT", "OUT_OF_COMPETITION", "PRACTICE")) {
            val eligible = attempt.copy(author = party.copy(participantType = mode))
            assertEquals(TopicOutcome.OPEN, history(eligible).attempts.single().outcome)
        }
    }

    @Test fun ambiguousResultsAreLocalAndOnlyFinalAcceptancesEstablishASolve() {
        val test = ok(day).copy(testset = "TESTS1")
        val other = attempt.copy(id = 3, problem = drink, contestId = 706)
        val data = history(attempt, test, other)
        assertFalse(data.incomplete)
        val row = data.attempts.single { it.problem.contestId == 279 }
        assertEquals(TopicOutcome.UNKNOWN, row.outcome)
        assertNull(row.firstSolve)
        assertEquals(TopicOutcome.OPEN, data.attempts.single { it.problem.contestId == 706 }.outcome)
        assertEquals(TopicOutcome.ON_TIME, history(attempt, ok(1), test.copy(id = 4)).attempts.single().outcome)
        for (missing in listOf(
            attempt.copy(author = null), attempt.copy(contestId = null),
            attempt.copy(problem = books.copy(contestId = 9000), contestId = 9000)
        )) {
            assertEquals(TopicOutcome.UNKNOWN, history(missing).attempts.single().outcome)
        }
    }

    @Test fun absenceOfTagsIsLocalizedButMissingKeysOrTimesPreventOverallCertainty() {
        val untagged = attempt.copy(problem = books.copy(tags = null))
        val second = attempt.copy(id = 4, problem = drink.copy(tags = listOf("   ")), contestId = 706)
        val data = history(untagged, second, untagged.copy(id = 6, creationTimeSeconds = start + day))
        assertFalse(data.incomplete)
        assertEquals(listOf(start, start), data.uncovered)
        assertTrue(data.attempts.isEmpty())
        val recovered = history(untagged, ok(day))
        assertTrue(recovered.uncovered.isEmpty())
        assertEquals(start, recovered.attempts.single().firstAttempt)
        assertTrue(history(attempt.copy(creationTimeSeconds = 0)).incomplete)
        assertTrue(history(attempt.copy(problem = books.copy(index = ""))).incomplete)
    }

    @Test fun refreshedVerdictsReplacePriorEvidenceAndAFailureCannotEraseAnEarlierSolve() {
        val failure = attempt.copy(id = 3, creationTimeSeconds = start + day * 8)
        val accepted = ok(day)
        assertEquals(TopicOutcome.ON_TIME, history(failure, accepted, attempt).attempts.single().outcome)
        val rejudged = accepted.copy(verdict = "TIME_LIMIT_EXCEEDED")
        assertEquals(TopicOutcome.OPEN, history(attempt, rejudged, failure).attempts.single().outcome)
    }

    @Test fun rollingDemoHasMatureBinarySearchComparisonAndPendingAcceptedProblem() {
        fun current(rival: Boolean) = topicDemo(end, rival).attempts.filter { it.firstAttempt > end - 28 * day }
        val mine = current(false)
        val search = mine.filter { "binary search" in it.tags }
        assertEquals(2, search.size)
        assertEquals(279, search.single { it.outcome == TopicOutcome.ON_TIME }.problem.contestId)
        assertEquals(706, search.single { it.outcome == TopicOutcome.OPEN }.problem.contestId)
        assertEquals(2, current(true).count { "binary search" in it.tags && it.outcome == TopicOutcome.ON_TIME })
        assertNotNull(mine.single { it.outcome == TopicOutcome.PENDING }.firstSolve)
        assertTrue(mine.any { it.outcome == TopicOutcome.LATE })
        assertTrue(mine.any { it.problem.rating == null })
        assertEquals(2, topicDemo(end).attempts.count { it.firstAttempt <= end - 28 * day && "binary search" in it.tags })
    }
}
