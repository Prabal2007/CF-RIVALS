package com.example.cfrivals

import com.example.cfrivals.Models.*
import com.example.cfrivals.Models.WeeklyProgress.Companion.DAY
import com.example.cfrivals.Models.WeeklyProgress.Companion.WEEK
import org.junit.Assert.*
import org.junit.Test

class LevelHistoryTest {
    private val now = 1000 * DAY
    private val start = now - 12 * DAY
    private val round = Contest(977, "FINISHED", "Round", now - 90 * DAY, 7200)
    private val task = Problem(977, "C", "Less or Equal", 1200)
    private val solo = SubmissionParty("PRACTICE", listOf(PartyMember("Ada")), null)
    private val attempt = Submission(1, "WRONG_ANSWER", task, solo, start, "TESTS", 977)

    private fun event(id: Long, offset: Long, verdict: String = "OK") =
        attempt.copy(id = id, creationTimeSeconds = start + offset, verdict = verdict)

    private fun history(vararg entries: Submission, at: Long = now, rounds: List<Contest> = listOf(round)) =
        LevelHistory.from("Ada", entries.toList(), rounds, at)

    @Test fun oldAttemptPrecedesWindowAndTagFiltersAndNewerFailureCannotEraseAcceptance() {
        val first = event(4, -35 * DAY, "TIME_LIMIT_EXCEEDED")
        val solved = event(2, DAY).copy(problem = task.copy(tags = listOf("dp", "dp", "math")))
        val failed = event(3, 2 * DAY, "WRONG_ANSWER")
        val data = history(solved, failed, solved, first, first)
        assertFalse(data.incomplete)
        val row = data.attempts.single()
        assertEquals(first.creationTimeSeconds, row.firstAttempt)
        assertEquals(solved.creationTimeSeconds, row.firstSolve)
        assertEquals(TopicOutcome.LATE, row.outcome)
        assertFalse(row.isOpen)
        assertTrue(LevelPage(data, null, now, null, 1200).mine.first().attempts.isEmpty())
        assertNull(data.verifiedNew("Ada", task, now))
        val rejudged = solved.copy(verdict = "WRONG_ANSWER")
        assertTrue(history(failed, rejudged, first).attempts.single().isOpen)
    }

    @Test fun exactSevenDayBoundarySeparatesFollowUpFromCurrentStatus() {
        fun row(at: Long, vararg events: Submission) = history(attempt, *events, at = at).attempts.single()
        val early = event(2, WEEK - 1)
        val waiting = row(start + WEEK - 1, early)
        assertEquals(TopicOutcome.PENDING, waiting.outcome)
        assertFalse(waiting.isOpen)
        assertTrue(row(start + WEEK - 1).isOpen)
        assertEquals(TopicOutcome.ON_TIME, row(start + WEEK, early).outcome)
        val late = row(start + WEEK, event(2, WEEK))
        assertEquals(TopicOutcome.LATE, late.outcome)
        assertFalse(late.isOpen)
        assertTrue(row(start + WEEK, event(2, WEEK + 1)).isOpen)
    }

    @Test fun onlyUnresolvedTimestampsInsideTheObservationWindowCanHideALateSolve() {
        val before = event(2, -DAY, "TESTING")
        val after = event(3, 8 * DAY).copy(testset = "PRETESTS")
        val late = event(4, 9 * DAY)
        fun row(vararg records: Submission) = history(attempt, before, *records).attempts.single()
        assertEquals(TopicOutcome.LATE, row(late, after).outcome)
        assertEquals(TopicOutcome.LATE, row(late, after.copy(creationTimeSeconds = start + WEEK)).outcome)
        val inside = after.copy(creationTimeSeconds = start + WEEK - 1)
        assertEquals(TopicOutcome.UNKNOWN, row(late, inside).outcome)
        assertEquals(TopicOutcome.ON_TIME, row(event(5, DAY), inside).outcome)
        val current = row(after)
        assertEquals(TopicOutcome.OPEN, current.outcome)
        assertFalse(current.isOpen)
    }

    @Test fun uncertainKeysAndConflictsDoNotBecomeKnownOpenOrTimelySolves() {
        val conflicting = event(2, DAY)
        val changed = conflicting.copy(verdict = "WRONG_ANSWER")
        val data = history(attempt, changed, conflicting)
        assertTrue(data.incomplete)
        assertEquals(TopicOutcome.UNKNOWN, data.attempts.single().outcome)
        assertNull(data.attempts.single().firstSolve)
        assertFalse(data.attempts.single().isOpen)
        val missing = event(3, -DAY).copy(problem = task.copy(index = ""))
        val earlier = event(4, -2 * DAY).copy(problem = task.copy(index = "B"))
        val mixed = history(attempt, missing, earlier).attempts
        assertEquals(TopicOutcome.UNKNOWN, mixed.single { it.problem.index == "C" }.outcome)
        assertEquals(TopicOutcome.ON_TIME, mixed.single { it.problem.index == "B" }.outcome)
        assertTrue(history(attempt.copy(author = null)).incomplete)
        assertTrue(history(attempt.copy(creationTimeSeconds = 0)).incomplete)
    }

    @Test fun untrustedEvidenceNeverJustifiesAChallengeEvenIfAbsentFromTheChart() {
        for (entry in listOf(
            attempt.copy(verdict = "TESTING"), attempt.copy(verdict = null),
            attempt.copy(testset = "PRETESTS"), attempt.copy(author = null),
            attempt.copy(author = solo.copy(teamId = 9)),
            attempt.copy(author = solo.copy(members = listOf(PartyMember("Ada"), PartyMember("Lin")))),
            attempt.copy(author = solo.copy(members = listOf(PartyMember("Lin")))),
            attempt.copy(author = solo.copy(participantType = "MANAGER")),
            attempt.copy(contestId = 123), attempt.copy(contestId = null),
            attempt.copy(problem = task.copy(contestId = 123)), attempt.copy(problem = task.copy(index = "")),
            attempt.copy(creationTimeSeconds = 0), attempt.copy(id = 0)
        )) {
            val data = history(entry)
            assertTrue(entry.toString(), data.attempts.isEmpty())
            assertNull(entry.toString(), data.verifiedNew("ada", task, now))
        }
        val other = task.copy(index = "A")
        assertEquals(round, history(attempt).verifiedNew("Ada", other, now))
        val unplaced = attempt.copy(problem = task.copy(contestId = 0), contestId = null)
        assertNull(history(unplaced).verifiedNew("Ada", task, now))
        val named = unplaced.copy(problem = unplaced.problem.copy(problemsetName = "acmsguru"))
        val gym = attempt.copy(contestId = 100100, problem = task.copy(contestId = 100100))
        val clean = history(named, gym)
        assertFalse(clean.incomplete)
        assertEquals(round, clean.verifiedNew("Ada", task, now))
    }

    @Test fun challengeRequiresSameOwnerCutoffAndVerifiedRegularContest() {
        val data = history()
        assertEquals(round, data.verifiedNew(" ADA ", task, now))
        assertNull(data.verifiedNew("Lin", task, now))
        assertNull(data.verifiedNew("Ada", task, now + 1))
        assertNull(LevelHistory().verifiedNew("Ada", task, now))
        for (problem in listOf(
            task.copy(problemsetName = "Training"), task.copy(index = "../A"), task.copy(name = ""),
            task.copy(rating = null), task.copy(contestId = 123)
        )) assertNull(data.verifiedNew("Ada", problem, now))
        for (catalog in listOf(
            emptyList(), listOf(round, round.copy(phase = "CODING")), listOf(round.copy(phase = null)),
            listOf(round.copy(name = "")), listOf(round.copy(durationSeconds = Long.MAX_VALUE)),
            listOf(round.copy(startTimeSeconds = now)), listOf(round.copy(phase = "CODING"))
        )) assertNull(history(rounds = catalog).verifiedNew("Ada", task, now))
        val historical = history(attempt, rounds = listOf(Contest(977, "FINISHED")))
        assertTrue(historical.attempts.single().isOpen)
        assertNull(historical.verifiedNew("Ada", task.copy(index = "B"), now))
    }

    @Test fun timingIsCheckedAcrossOfficialAndIndividualPracticeModes() {
        val begin = requireNotNull(round.startTimeSeconds)
        val finish = begin + requireNotNull(round.durationSeconds)
        fun qualifies(mode: String, at: Long) = history(
            attempt.copy(creationTimeSeconds = at, author = solo.copy(participantType = mode))
        ).attempts.isNotEmpty()
        assertTrue(qualifies("CONTESTANT", begin))
        assertFalse(qualifies("CONTESTANT", finish))
        for (mode in listOf("PRACTICE", "VIRTUAL")) {
            assertFalse(qualifies(mode, finish - 1))
            assertTrue(qualifies(mode, finish))
        }
        assertTrue(history(attempt, rounds = listOf(round.copy(phase = "CODING"))).attempts.isEmpty())
        assertTrue(history(attempt, rounds = emptyList()).incomplete)
    }

    @Test fun missingAndConflictingRatingsDoNotSelectAnArbitraryBand() {
        val unranked = attempt.copy(problem = task.copy(rating = null))
        val different = event(2, DAY).copy(problem = task.copy(rating = 1300))
        assertNull(history(unranked).attempts.single().problem.rating)
        assertNull(history(attempt, different).attempts.single().problem.rating)
        assertEquals(1300, history(unranked, different).attempts.single().problem.rating)
    }
}
