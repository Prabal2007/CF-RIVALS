package com.example.cfrivals

import com.example.cfrivals.Models.*
import org.junit.Assert.*
import org.junit.Test

class PracticeEvidenceTest {
    private val contest = Contest(706, "FINISHED", "Round", 1000, 500)
    private val drink = Problem(706, "B", "Interesting drink", 1100)
    private val owner = SubmissionParty("PRACTICE", listOf(PartyMember("Ada")), null)
    private val attempt = Submission(1, "WRONG_ANSWER", drink, owner, 1500, "TESTS", 706)
    private val accepted = attempt.copy(id = 2, verdict = "OK", creationTimeSeconds = 1600)
    private fun evidence(vararg entries: Submission, round: Contest = contest, checkedAt: Long = 2000) =
        PracticeEvidence.from("Ada", entries.toList(), listOf(round), checkedAt)

    @Test fun untaggedAttemptIsEligibleWithoutAContestEntryOrCompletedObservationWindow() {
        val data = evidence(attempt, attempt)
        assertTrue(data.canSave("ADA", drink))
        assertFalse(data.canSave("Lin", drink))
        assertFalse(data.canSave("Ada", drink.copy(index = "C")))
        assertFalse(data.canSave("Ada", drink.copy(problemsetName = "Training")))
        assertTrue(ContestReview.from("Ada", listOf(attempt), listOf(contest), 2000).rounds.isEmpty())
        assertTrue(TopicHistory.from("Ada", listOf(attempt), listOf(contest), 2000).attempts.isEmpty())
        val tagged = attempt.copy(problem = drink.copy(tags = listOf("binary search")))
        val topic = TopicHistory.from("Ada", listOf(tagged, accepted), listOf(contest), 2000)
        assertEquals(TopicOutcome.PENDING, topic.attempts.single().outcome)
        assertFalse(evidence(tagged, accepted).canSave("Ada", drink))
    }

    @Test fun earliestFinalAcceptanceWinsOverSubsequentFailuresAndProvisionalEvidence() {
        val later = accepted.copy(id = 3, creationTimeSeconds = 1700)
        val simultaneous = accepted.copy(id = 4)
        val pending = attempt.copy(id = 5, verdict = "TESTING")
        val failed = attempt.copy(id = 6, creationTimeSeconds = 1800)
        val data = evidence(later, simultaneous, pending, accepted, accepted, failed)
        assertEquals(accepted, data.firstAcceptance("Ada", drink))
        assertNull(data.firstAcceptance("Lin", drink))
        assertFalse(data.canSave("Ada", drink))
        assertTrue(evidence(attempt).canSave("Ada", drink))
    }

    @Test fun unverifiedOrConflictingRecordsCannotProduceAnOpenTaskOrAnAcceptance() {
        for (entry in listOf(
            accepted.copy(testset = "PRETESTS"), accepted.copy(testset = "TESTS1"),
            accepted.copy(verdict = "TESTING"), accepted.copy(verdict = null),
            accepted.copy(verdict = "PARTIAL"), accepted.copy(verdict = "SKIPPED"),
            accepted.copy(author = null), accepted.copy(author = owner.copy(teamId = 9)),
            accepted.copy(author = owner.copy(participantType = "MANAGER")),
            accepted.copy(author = owner.copy(members = listOf(PartyMember("Lin")))),
            accepted.copy(author = owner.copy(members = listOf(PartyMember("Ada"), PartyMember("Lin")))),
            accepted.copy(creationTimeSeconds = 0), accepted.copy(creationTimeSeconds = 2001),
            accepted.copy(contestId = 705), accepted.copy(contestId = null),
            accepted.copy(id = 0), accepted.copy(id = attempt.id)
        )) {
            val data = evidence(attempt, entry)
            assertFalse(entry.toString(), data.canSave("Ada", drink))
            assertNull(data.firstAcceptance("Ada", drink))
        }
        assertFalse(evidence(attempt.copy(problem = drink.copy(problemsetName = "Gym"))).canSave("Ada", drink))
        assertFalse(evidence(attempt.copy(problem = drink.copy(name = ""))).canSave("Ada", drink))
        assertFalse(evidence(attempt.copy(testset = "PRETESTS")).canSave("Ada", drink))
        assertFalse(evidence().canSave("Ada", drink))
    }

    @Test fun missingKeyIsConservativeWithoutInvalidatingUnrelatedRounds() {
        val unknown = accepted.copy(problem = drink.copy(index = ""))
        val other = Contest(4, "FINISHED", "Other")
        val task = Problem(4, "A", "Watermelon", 800)
        val attemptElsewhere = attempt.copy(id = 3, problem = task, contestId = 4)
        val data = PracticeEvidence.from("Ada", listOf(attempt, unknown, attemptElsewhere), listOf(contest, other), 2000)
        assertFalse(data.canSave("Ada", drink))
        assertTrue(data.canSave("Ada", task))
        val unplaced = unknown.copy(contestId = null, problem = unknown.problem.copy(contestId = 0))
        assertFalse(evidence(attempt, unplaced).canSave("Ada", drink))
    }

    @Test fun finishedContestAndIndividualTimingAreCheckedWhenAvailable() {
        for (round in listOf(
            contest.copy(phase = "CODING"), contest.copy(phase = null), contest.copy(id = 707),
            contest.copy(startTimeSeconds = 0), contest.copy(durationSeconds = 0),
            contest.copy(durationSeconds = Long.MAX_VALUE)
        )) assertFalse(evidence(attempt, round = round).canSave("Ada", drink))
        assertFalse(evidence(attempt.copy(creationTimeSeconds = 1499)).canSave("Ada", drink))
        val official = attempt.copy(author = owner.copy(participantType = "CONTESTANT"))
        assertFalse(evidence(official).canSave("Ada", drink))
        assertTrue(evidence(official.copy(creationTimeSeconds = 1000)).canSave("Ada", drink))
        assertTrue(evidence(attempt.copy(author = owner.copy(participantType = "VIRTUAL"))).canSave("Ada", drink))
    }
}
