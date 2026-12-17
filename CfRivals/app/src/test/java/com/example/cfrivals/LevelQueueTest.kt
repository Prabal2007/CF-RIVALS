package com.example.cfrivals

import com.example.cfrivals.Models.*
import org.junit.Assert.*
import org.junit.Test

class LevelQueueTest {
    private val store = mutableMapOf<String, String>()
    private val student = PracticeProfile("Ada")
    private val contest = Contest(977, "FINISHED", "Round 977", 1000, 500)
    private val problem = LevelCatalog.problems.single { it.contestId == 977 && it.index == "C" }
    private val party = SubmissionParty("PRACTICE", listOf(PartyMember("Ada")), null)
    private val failure = Submission(1, "WRONG_ANSWER", problem, party, 2300, "TESTS", 977)
    private val acceptance = failure.copy(id = 2, verdict = "OK", creationTimeSeconds = 2500)
    private val emptyReview = ContestReview(emptyList(), incomplete = false)

    private fun queue(profile: PracticeProfile = student) =
        RetryQueue(profile, { store[it] }, { key, data -> store[key] = data }, { 2100 })

    private fun history(
        vararg entries: Submission, now: Long = 2000, owner: String = "Ada", rounds: List<Contest> = listOf(contest)
    ) = LevelHistory.from(owner, entries.toList(), rounds, now)

    private fun refresh(now: Long, vararg entries: Submission, rounds: List<Contest> = listOf(contest)) {
        val evidence = PracticeEvidence.from("Ada", entries.toList(), rounds, now)
        queue().reconcile(emptyReview, now, evidence, history(*entries, now = now, rounds = rounds))
    }

    @Test fun saveRequiresExactCatalogEntryAndCompleteOwnerHistoryAtTheSameCutoff() {
        val fresh = history()
        assertFalse(queue().saveChallenge(fresh, problem.copy(rating = 900), 2000))
        assertFalse(queue().saveChallenge(fresh, problem.copy(name = "Changed"), 2000))
        assertFalse(queue().saveChallenge(fresh, problem, 2001))
        assertFalse(queue(PracticeProfile("Lin", "Ada")).saveChallenge(fresh, problem, 2000))
        assertFalse(queue().saveChallenge(history(rounds = emptyList()), problem, 2000))
        val active = history(rounds = listOf(contest.copy(phase = "CODING")))
        assertFalse(queue().saveChallenge(active, problem, 2000))
        for (event in listOf(failure, acceptance, acceptance.copy(verdict = "TESTING"),
            failure.copy(author = party.copy(teamId = 1)))) {
            val later = 60 * WeeklyProgress.DAY
            assertFalse(queue().saveChallenge(history(event, now = later), problem, later))
        }
        assertTrue(store.isEmpty())
    }

    @Test fun oneSavedRowAcrossLevelsTopicsAndContestsWithSeparateOwnerAndDemoStorage() {
        assertTrue(queue().saveChallenge(history(), problem, 2000))
        assertFalse(queue(PracticeProfile("ADA", "Lin")).saveChallenge(history(), problem, 2000))
        val evidence = PracticeEvidence.from("Ada", listOf(failure), listOf(contest), 3000)
        assertFalse(queue().savePractice(evidence, problem))
        val official = failure.copy(author = party.copy(participantType = "CONTESTANT"), creationTimeSeconds = 1200)
        val round = ContestReview.from("Ada", listOf(official), listOf(contest), 3000).rounds.single()
        assertFalse(queue().save(round, round.problems.single(), 3000))
        val saved = queue().read().single()
        assertEquals(SavedRetry(977, "C", problem.name, "Round 977", 1200, 2100, 2000, challenge = true), saved)
        val demo = queue(PracticeProfile(demo = true))
        assertTrue(demo.read().isEmpty())
        assertTrue(demo.saveChallenge(history(owner = "demo"), problem, 2000))
        assertTrue(queue(PracticeProfile("demo")).read().isEmpty())
        assertTrue(queue().remove(saved))
        assertTrue(queue().savePractice(evidence, problem))
        assertFalse(queue().saveChallenge(history(), problem, 2000))
        assertFalse(queue().read().single().challenge)
        assertTrue(demo.read().single().awaitingAttempt)
    }

    @Test fun stillUnattemptedNeedsPositiveConfirmationFromHistoryAndContestCatalog() {
        assertTrue(queue().saveChallenge(history(), problem, 2000))
        refresh(2200)
        val current = queue().read().single()
        assertTrue(current.awaitingAttempt)
        assertFalse(current.uncertain)
        assertEquals(2200L, current.checkedAt)
        refresh(3000, rounds = emptyList())
        assertEquals(current.copy(uncertain = true, lastRefreshAt = 3000, change = RetryChange.UNCONFIRMED), queue().read().single())
        refresh(3100, acceptance.copy(verdict = "TESTING"))
        assertEquals(current.copy(uncertain = true, lastRefreshAt = 3100, change = null), queue().read().single())
        refresh(3200, failure)
        val attempted = queue().read().single()
        assertEquals(RetryChange.ATTEMPTED, attempted.change)
        assertFalse(attempted.awaitingAttempt)
        assertFalse(attempted.uncertain)
        assertTrue(attempted.challenge)
        assertEquals(ReviewOutcome.OPEN, attempted.outcome)
        refresh(3300)
        assertEquals(attempted.copy(uncertain = true, lastRefreshAt = 3300, change = RetryChange.UNCONFIRMED), queue().read().single())
    }

    @Test fun firstTrySolveCannotReopenOnMissingHistoryOrALaterFailure() {
        assertTrue(queue().saveChallenge(history(), problem, 2000))
        val laterFailure = failure.copy(id = 3, creationTimeSeconds = 2700)
        refresh(3000, laterFailure, acceptance)
        val solved = queue().read().single()
        assertEquals(RetryChange.SOLVED, solved.change)
        assertTrue(solved.challenge)
        assertEquals(ReviewOutcome.LATER, solved.outcome)
        assertEquals(2L, solved.acceptedSubmissionId)
        assertEquals(2500L, solved.acceptedAt)
        refresh(3100)
        assertEquals(solved.copy(uncertain = true, lastRefreshAt = 3100, change = RetryChange.UNCONFIRMED), queue().read().single())
        refresh(3200, laterFailure)
        assertEquals(solved.copy(uncertain = true, lastRefreshAt = 3200, change = null), queue().read().single())
        refresh(3300, acceptance.copy(verdict = "WRONG_ANSWER", creationTimeSeconds = 2501))
        assertEquals(solved.copy(uncertain = true, lastRefreshAt = 3300, change = null), queue().read().single())
        refresh(3400, acceptance.copy(verdict = "WRONG_ANSWER"))
        val reopened = queue().read().single()
        assertEquals(ReviewOutcome.OPEN, reopened.outcome)
        assertFalse(reopened.awaitingAttempt)
        assertFalse(reopened.uncertain)
        assertNull(reopened.acceptedAt)
        assertEquals(solved.savedAt, reopened.savedAt)
    }

    @Test fun unrelatedStaleOrMissingImportsCannotAdvanceTheVerificationTime() {
        assertTrue(queue().saveChallenge(history(), problem, 2000))
        val saved = queue().read().single()
        val foreign = PracticeEvidence.from("Lin", emptyList(), listOf(contest), 3000)
        queue().reconcile(emptyReview, 3000, foreign, history(now = 3000))
        queue().reconcile(emptyReview, 3000, null, history(now = 3000))
        refresh(1900)
        assertEquals(saved, queue().read().single())
        val current = PracticeEvidence.from("Ada", emptyList(), listOf(contest), 3000)
        queue().reconcile(emptyReview, 3000, current, history(now = 3000, owner = "Lin"))
        assertEquals(saved.copy(uncertain = true, lastRefreshAt = 3000, change = RetryChange.UNCONFIRMED), queue().read().single())
        queue().reconcile(emptyReview, 3000, current, history())
        assertEquals(saved.copy(uncertain = true, lastRefreshAt = 3000, change = RetryChange.UNCONFIRMED), queue().read().single())
    }

    @Test fun existingPracticeRetriesCannotTurnIntoNewChallengesAndUnreadableStorageRemainsUntouched() {
        val key = "v1/handle/ada"
        store[key] = """[{"contestId":977,"index":"C","title":"Less or Equal","roundName":"Round 977",
            "rating":1200,"savedAt":2100,"checkedAt":2000,"outcome":"OPEN","practice":true}]"""
        val legacy = queue().read().single()
        assertFalse(legacy.challenge)
        refresh(2200)
        assertEquals(legacy.copy(uncertain = true, lastRefreshAt = 2200, change = RetryChange.UNCONFIRMED), queue().read().single())
        store[key] = "[{}]"
        assertFalse(queue().saveChallenge(history(), problem, 2000))
        refresh(3000, acceptance)
        assertEquals("[{}]", store[key])
    }
}
