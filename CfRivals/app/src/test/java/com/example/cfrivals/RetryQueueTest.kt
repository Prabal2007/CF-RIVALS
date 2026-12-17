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

    @Test fun matchingIdWithADifferentSubmissionTimeIsNotAConfirmedRejudge() {
        assertTrue(queue().save(round, task, 2000))
        queue().reconcile(review(attempt, accepted), 3000)
        val solved = queue().read().single()
        val conflict = accepted.copy(verdict = "WRONG_ANSWER", creationTimeSeconds = 2601)
        queue().reconcile(review(attempt, conflict), 3500)
        assertEquals(solved.copy(uncertain = true, lastRefreshAt = 3500, change = RetryChange.UNCONFIRMED), queue().read().single())

        // Corrected evidence for the original submission can still reopen the retry.
        queue().reconcile(review(attempt, accepted.copy(verdict = "WRONG_ANSWER")), 4000)
        val reopened = queue().read().single()
        assertEquals(ReviewOutcome.OPEN, reopened.outcome)
        assertFalse(reopened.uncertain)
        assertEquals(4000L, reopened.checkedAt)
    }

    @Test fun aLaterImportReplacesTheReportEvenWhenVerificationWasInconclusive() {
        assertTrue(queue().save(round, task, 2000))
        queue().reconcile(review(attempt, accepted), 3000)
        val solved = queue().read().single()
        assertEquals(RetryChange.SOLVED, solved.change)
        assertEquals(3000L, solved.lastRefreshAt)
        queue().reconcile(review(attempt, laterFailure), 3500)
        val pending = queue().read().single()
        assertEquals(RetryChange.UNCONFIRMED, pending.change)
        assertEquals(3000L, pending.checkedAt)
        assertEquals(3500L, pending.lastRefreshAt)
        val failure = review(attempt, accepted.copy(verdict = "WRONG_ANSWER"))
        // An older response can still be newer than the last verified acceptance.
        queue().reconcile(failure, 3400)
        queue().reconcile(failure, 3500)
        assertEquals(pending, queue().read().single())
        queue().reconcile(failure, 3600)
        assertEquals(RetryChange.REOPENED, queue().read().single().change)
        queue().reconcile(failure, 3700)
        val stable = queue().read().single()
        assertNull(stable.change)
        assertEquals(3700L, stable.lastRefreshAt)
        assertEquals(ReviewOutcome.OPEN, stable.outcome)
    }

    @Test fun oneOwnerRefreshRecordsOnlyTransitionsAcrossContestAndPractice() {
        val otherProblem = problem.copy(index = "B", name = "Before an Exam")
        val start = laterFailure.copy(id = 4, problem = otherProblem, creationTimeSeconds = 1800)
        val solve = accepted.copy(id = 5, problem = otherProblem)
        assertTrue(queue().save(round, task, 2000))
        assertTrue(queue().savePractice(evidence(start, now = 2000), otherProblem))
        val initial = queue().read()
        queue().reconcile(review(attempt, accepted), 3000)
        queue().reconcile(review(attempt, accepted), 3000, evidence(start, owner = "Lin"))
        assertEquals(initial, queue().read())
        queue().reconcile(review(attempt, accepted), 3000, evidence(start, attempt, accepted))
        val first = queue().read().associateBy { it.index }
        assertEquals(RetryChange.SOLVED, first.getValue("C").change)
        assertNull(first.getValue("B").change)
        assertTrue(first.values.all { it.lastRefreshAt == 3000L })
        val newer = accepted.copy(id = 6, creationTimeSeconds = 2900)
        val revoked = accepted.copy(verdict = "RUNTIME_ERROR")
        queue().reconcile(review(attempt, revoked, newer), 4000,
            evidence(attempt, start, solve, revoked, newer, now = 4000))
        val latest = queue().read().associateBy { it.index }
        assertNull(latest.getValue("C").change)
        assertEquals(6L, latest.getValue("C").acceptedSubmissionId)
        assertEquals(RetryChange.SOLVED, latest.getValue("B").change)
        assertTrue(queue(PracticeProfile("Lin")).read().isEmpty())
        assertTrue(queue().remove(latest.getValue("B")))
        assertNull(queue().read().single().change)
    }

    @Test fun oldSolvedSaveWithoutAnAcceptanceIdCannotBeReopenedByAnotherFailure() {
        assertTrue(queue().save(round, task, 2000))
        queue().reconcile(review(attempt, accepted), 3000)
        val solved = queue().read().single().copy(acceptedSubmissionId = null)
        store["v1/handle/ada"] = com.google.gson.Gson().toJson(listOf(solved))
        assertEquals(solved, queue().read().single())
        queue().reconcile(review(attempt, laterFailure), 3500)
        assertEquals(solved.copy(uncertain = true, lastRefreshAt = 3500, change = RetryChange.UNCONFIRMED), queue().read().single())
        queue().reconcile(review(attempt, accepted, laterFailure), 4000)
        assertEquals(solved.copy(acceptedSubmissionId = accepted.id, checkedAt = 4000, lastRefreshAt = 4000, change = RetryChange.VERIFIED), queue().read().single())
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
            store["v1/handle/ada"] = com.google.gson.Gson().toJson(listOf(solved))
            queue().reconcile(snapshot, 3500)
            assertEquals(solved.copy(uncertain = true, lastRefreshAt = 3500, change = RetryChange.UNCONFIRMED), queue().read().single())
        }
        queue().reconcile(review(attempt, accepted).copy(incomplete = true), 4000)
        queue().reconcile(review(attempt, accepted.copy(verdict = "WRONG_ANSWER")), 3200)
        assertEquals(solved.copy(checkedAt = 4000, lastRefreshAt = 4000, change = RetryChange.VERIFIED), queue().read().single())
    }

    @Test fun corruptStorageCannotBeOverwrittenByAnotherSave() {
        assertEquals(emptyList<SavedRetry>(), queue().readForDisplay())
        store["v1/handle/ada"] = "[{}]"
        assertNull(queue().readForDisplay())
        assertTrue(queue().read().isEmpty())
        assertFalse(queue().save(round, task, 2000))
        assertFalse(queue().savePractice(evidence(attempt), problem))
        assertEquals("[{}]", store["v1/handle/ada"])
    }

    private fun evidence(vararg events: Submission, now: Long = 3000, owner: String = "Ada") =
        PracticeEvidence.from(owner, events.toList(), listOf(contest), now)

    @Test fun duplicateTagsAndSourcesShareTheSameRecordAndOriginalMetadata() {
        val verified = evidence(attempt, now = 2000)
        assertTrue(queue().savePractice(verified, problem.copy(tags = listOf("hashing"), name = "Changed")))
        assertFalse(queue().savePractice(verified, problem.copy(tags = listOf("implementation"))))
        assertFalse(queue().save(round, task, 2100))
        val first = queue(PracticeProfile("ada", "Lin")).read().single()
        assertTrue(first.practice)
        assertEquals(problem.name, first.title)
        assertEquals(2200L, first.savedAt)
        assertEquals(2000L, first.checkedAt)
        assertFalse(queue(PracticeProfile("Lin")).savePractice(verified, problem))
        assertTrue(queue(PracticeProfile(demo = true)).read().isEmpty())
        assertTrue(queue().remove(first))
        assertTrue(queue().save(round, task, 2100))
        assertFalse(queue().savePractice(verified, problem))
        assertFalse(queue().read().single().practice)
    }

    @Test fun practiceReopensOnlyOnAnExplicitRejudgeOfTheSameSubmission() {
        val initial = laterFailure.copy(id = 1, creationTimeSeconds = 1700)
        assertTrue(queue().savePractice(evidence(initial, now = 2000), problem))
        val solo = review()
        queue().reconcile(solo, 3000, evidence(initial, laterFailure, accepted))
        val solved = queue().read().single()
        assertTrue(solved.practice)
        assertEquals(ReviewOutcome.LATER, solved.outcome)
        assertEquals(2L, solved.acceptedSubmissionId)
        assertEquals(2600L, solved.acceptedAt)
        val rejudged = accepted.copy(verdict = "WRONG_ANSWER")
        for (data in listOf(
            evidence(now = 3100), evidence(initial, laterFailure, now = 3100),
            evidence(initial, rejudged.copy(creationTimeSeconds = 2601), now = 3100),
            evidence(initial, rejudged.copy(testset = "PRETESTS"), now = 3100),
            evidence(initial, rejudged.copy(verdict = "TESTING"), now = 3100),
            evidence(initial, rejudged, accepted, now = 3100)
        )) {
            store["v1/handle/ada"] = com.google.gson.Gson().toJson(listOf(solved))
            queue().reconcile(solo, 3100, data)
            assertEquals(solved.copy(uncertain = true, lastRefreshAt = 3100, change = RetryChange.UNCONFIRMED), queue().read().single())
        }
        queue().reconcile(solo, 3200, evidence(initial, rejudged, laterFailure.copy(verdict = "OK"), now = 3200))
        assertEquals(3L, queue().read().single().acceptedSubmissionId)
        queue().reconcile(solo, 3300, evidence(initial, rejudged, laterFailure, now = 3300))
        val reopened = queue().read().single()
        assertEquals(ReviewOutcome.OPEN, reopened.outcome)
        assertEquals(solved.savedAt, reopened.savedAt)
        assertNull(reopened.acceptedSubmissionId)
        assertNull(reopened.acceptedAt)
        assertFalse(reopened.uncertain)
        assertEquals(3300L, reopened.checkedAt)
    }

    @Test fun nullForeignMismatchedOrOlderEvidenceCannotMutatePracticeSaves() {
        assertTrue(queue().savePractice(evidence(attempt, now = 2000), problem))
        val before = queue().read().single()
        val solved = review(attempt, accepted)
        queue().reconcile(solved, 3000)
        queue().reconcile(solved, 3000, evidence(accepted, owner = "Lin"))
        queue().reconcile(solved, 3200, evidence(accepted))
        queue().reconcile(solved, 1900, evidence(attempt, now = 1900))
        assertEquals(before, queue().read().single())
    }

    @Test fun legacyContestSaveSurvivesAnUpgradeAndStillUsesOwnerReview() {
        val legacy = """[{"contestId":4,"index":"C","title":"Registration System","roundName":"Round 4",
            "savedAt":2200,"checkedAt":2000,"outcome":"OPEN","uncertain":false}]"""
        store["v1/handle/ada"] = legacy
        assertFalse(queue().read().single().practice)
        val solved = review(attempt, accepted)
        queue().reconcile(solved, 3000, evidence(accepted, owner = "Lin"))
        queue().reconcile(solved, 3100, evidence(accepted))
        assertEquals(legacy, store["v1/handle/ada"])
        queue().reconcile(solved, 3000, evidence(attempt, accepted))
        val updated = queue().read().single()
        assertEquals(2200L, updated.savedAt)
        assertEquals(ReviewOutcome.LATER, updated.outcome)
        assertFalse(updated.practice)
    }
}
