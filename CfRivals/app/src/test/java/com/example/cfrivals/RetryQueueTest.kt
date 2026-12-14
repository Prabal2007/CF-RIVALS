package com.example.cfrivals

import com.example.cfrivals.Models.*
import org.junit.Assert.*
import org.junit.Test

class RetryQueueTest {
    private val store = mutableMapOf<String, String>()
    private val student = PracticeProfile(handle = "Ada")
    private val contest = Contest(4, "FINISHED", "Round 4", 1000L, 500L)
    private val problem = Problem(4, "C", "Registration System", null)
    private val contestant = SubmissionParty("CONTESTANT", listOf(PartyMember("Ada")), null)
    private val attempt = Submission(1, "WRONG_ANSWER", problem, contestant, 1100, "TESTS", 4)
    private val accepted = attempt.copy(
        id = 2, verdict = "OK", creationTimeSeconds = 2600,
        author = contestant.copy(participantType = "PRACTICE")
    )
    private val laterFailure = accepted.copy(id = 3, verdict = "RUNTIME_ERROR", creationTimeSeconds = 2700)
    private val round = review(attempt).rounds.single()
    private val task = round.problems.single()

    private fun review(vararg submissions: Submission) =
        ContestReview.from("Ada", submissions.toList(), listOf(contest), 5000)

    private fun queue(profile: PracticeProfile = student, now: Long = 2200L) =
        RetryQueue(profile, { store[it] }, { key, json -> store[key] = json }, { now })

    @Test fun duplicateSavePreservesOriginalTimeAndMetadataAcrossRestart() {
        assertTrue(queue().save(round, task, 2000))
        assertFalse(queue(now = 2500).save(round, task, 2400))
        assertEquals(
            SavedRetry(4, "C", "Registration System", "Round 4", null, 2200, 2000),
            queue().read().single()
        )
        val copy = queue().read().single()
        assertTrue(queue().remove(copy))
        assertFalse(queue().remove(copy))
        assertTrue(queue().read().isEmpty())
    }

    @Test fun caseAndRivalChangesKeepTheQueueButDemoAndOtherOwnersAreSeparate() {
        assertTrue(queue().save(round, task, 2000))
        val other = PracticeProfile("Other", "Ada")
        val demo = PracticeProfile(handle = "Ada", demo = true)
        assertEquals(queue().read(), queue(PracticeProfile("ADA", "Other")).read())
        assertFalse(queue(other).save(round, task, 2000))
        assertFalse(queue(demo).save(round, task, 2000))
        assertTrue(queue(other).read().isEmpty())
        assertTrue(queue(demo).read().isEmpty())
        val sample = contestDemo(1_700_000_000).rounds.first()
        assertTrue(queue(demo).save(sample, sample.problems.single { it.outcome == ReviewOutcome.OPEN }, 1_700_000_000))
        assertEquals(1300, queue(demo).read().single().rating)
        assertTrue(queue(PracticeProfile("demo")).read().isEmpty())
        assertNull(queue().read().single().rating)
        assertFalse(queue(PracticeProfile()).save(round, task, 2000))
    }

    @Test fun onlyOutstandingTasksFromTheSelectedFinishedRoundCanBeSaved() {
        for (event in listOf(accepted, accepted.copy(testset = "PRETESTS"), attempt.copy(verdict = "OK"))) {
            val result = review(event, attempt).rounds.single()
            assertFalse(queue().save(result, result.problems.single(), 3000))
        }
        assertFalse(queue().save(round.copy(id = 10), task, 2000))
        assertFalse(queue().save(round, task, 1499))
        assertTrue(queue().read().isEmpty())
    }

    @Test fun laterFailureCannotEraseAnAcceptanceAndRejudgesRecomputeAllCurrentVerdicts() {
        queue().save(round, task, 2000)
        queue().reconcile(review(laterFailure, accepted, attempt), 3000)
        val solved = queue().read().single()
        assertEquals(ReviewOutcome.LATER, solved.outcome)
        assertEquals(2600L, solved.acceptedAt)
        assertFalse(solved.uncertain)

        val rejudged = accepted.copy(verdict = "WRONG_ANSWER")
        queue().reconcile(review(attempt, rejudged, laterFailure.copy(verdict = "OK")), 3300)
        assertEquals(2700L, queue().read().single().acceptedAt)
        queue().reconcile(review(attempt, rejudged, laterFailure), 3400)
        val reopened = queue().read().single()
        assertEquals(ReviewOutcome.OPEN, reopened.outcome)
        assertFalse(reopened.uncertain)
        assertNull(reopened.acceptedAt)
        assertEquals(2200L, reopened.savedAt)
        assertEquals(3400L, reopened.checkedAt)
    }

    @Test fun pendingMissingOrForeignEvidenceRetainsTheLastVerifiedResultAndTime() {
        queue().save(round, task, 2000)
        queue().reconcile(review(attempt, accepted), 3000)
        val solved = queue().read().single()
        val foreign = ContestReview.from(
            "Bob", listOf(attempt.copy(author = contestant.copy(members = listOf(PartyMember("Bob"))))),
            listOf(contest), 5000
        )
        for (snapshot in listOf(
            review(), review(attempt), foreign,
            review(attempt, accepted.copy(verdict = "TESTING")),
            review(attempt, accepted.copy(testset = "PRETESTS"))
        )) {
            queue().reconcile(snapshot, 3500)
            assertEquals(solved.copy(uncertain = true), queue().read().single())
        }
        queue().reconcile(review(attempt, accepted).copy(incomplete = true), 4000)
        queue().reconcile(review(attempt, accepted.copy(verdict = "WRONG_ANSWER")), 3200)
        assertEquals(solved.copy(checkedAt = 4000), queue().read().single())
    }

    @Test fun corruptStorageCannotBeOverwrittenByAnotherSave() {
        assertEquals(emptyList<SavedRetry>(), queue().readForDisplay())
        store["v1/handle/ada"] = "[{}]"
        assertNull(queue().readForDisplay())
        assertTrue(queue().read().isEmpty())
        assertFalse(queue().save(round, task, 2000))
        assertEquals("[{}]", store["v1/handle/ada"])
    }
}
