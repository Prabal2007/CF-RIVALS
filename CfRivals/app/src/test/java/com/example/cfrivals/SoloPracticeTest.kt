package com.example.cfrivals

import com.example.cfrivals.Models.*
import org.junit.Assert.assertEquals
import org.junit.Test

class SoloPracticeTest {
    private val student = SubmissionParty("PRACTICE", listOf(PartyMember("Student")), null)
    private val problem = Problem(10, "A", "First task", 800)
    private val contests = listOf(
        Contest(10, "FINISHED", "Round", 100, 60), Contest(11, "FINISHED"), Contest(12, "CODING")
    )
    private fun attempt(id: Long, verdict: String, task: Problem = problem, author: SubmissionParty? = student) =
        Submission(id, verdict, task, author, 200, "TESTS", task.contestId)

    private fun solo(history: List<Submission>, handle: String = "student") =
        SoloPractice.unfinished(handle, history, contests, checkedAt = 300)

    @Test fun olderAcceptanceWinsEvenAfterAnotherFailure() {
        val history = listOf(attempt(3, "WRONG_ANSWER"), attempt(2, "OK"), attempt(1, "TIME_LIMIT_EXCEEDED"))
        assertEquals(BattleResult(emptyList()), solo(history))
    }

    @Test fun teamSolveKeepsOnePersonalRetryInEitherOrder() {
        val team = student.copy(teamId = 42, members = listOf(PartyMember("Student"), PartyMember("Partner")))
        val history = listOf(
            attempt(4, "WRONG_ANSWER", author = team),
            attempt(3, "OK", author = team),
            attempt(2, "WRONG_ANSWER"),
            attempt(1, "TIME_LIMIT_EXCEEDED")
        )
        assertEquals(BattleResult(listOf(problem)), solo(history))
        assertEquals(BattleResult(listOf(problem)), solo(history.reversed()))
        assertEquals(BattleResult(emptyList()), solo(history, "partner"))
    }

    @Test fun onlyAnIndividualSolveByTheOwnerClearsARetry() {
        val others = listOf(
            student.copy(teamId = 42),
            student.copy(members = listOf(PartyMember("Student"), PartyMember("Other"))),
            student.copy(members = listOf(PartyMember("Other"))),
            student.copy(participantType = "MANAGER"),
            null
        )
        for (author in others) {
            val history = listOf(attempt(2, "WRONG_ANSWER"), attempt(1, "OK", author = author))
            assertEquals(author.toString(), listOf(problem), solo(history).problems)
        }
    }

    @Test fun duplicatesCollapseButDifferentContestsWithTheSameIndexStaySeparate() {
        val other = problem.copy(contestId = 11, rating = null)
        val history = listOf(attempt(3, "WRONG_ANSWER", other), attempt(2, "TIME_LIMIT_EXCEEDED"), attempt(1, "WRONG_ANSWER"))
        assertEquals(BattleResult(listOf(other, problem)), solo(history + history))
    }

    @Test fun onlyJudgedIndividualAttemptsFromFinishedContestsQualify() {
        val history = listOf(
            attempt(8, "TESTING"), attempt(7, "SKIPPED"), attempt(6, "FAILED"),
            attempt(5, "WRONG_ANSWER", problem.copy(contestId = 12)),
            attempt(4, "WRONG_ANSWER", author = student.copy(teamId = 42)),
            attempt(3, "WRONG_ANSWER", author = student.copy(participantType = "MANAGER")),
            attempt(2, "WRONG_ANSWER", author = null),
            attempt(1, "WRONG_ANSWER", author = student.copy(members = listOf(PartyMember("Other"))))
        )
        assertEquals(BattleResult(emptyList(), uncertain = true), solo(history))
    }

    @Test fun namedProblemsCannotCreateOrRemoveARegularRetry() {
        val named = problem.copy(problemsetName = "special", name = "Other set")
        val wrong = attempt(1, "WRONG_ANSWER")
        val excluded = listOf(
            attempt(2, "WRONG_ANSWER", named), attempt(3, "OK", named),
            attempt(4, "TESTING", named.copy(contestId = 0)), attempt(5, "TESTING", problem.copy(contestId = 12))
        )
        assertEquals(BattleResult(emptyList()), solo(excluded.take(1)))
        assertEquals(BattleResult(emptyList()), solo(excluded))
        assertEquals(BattleResult(listOf(problem)), solo(excluded + wrong))
        assertEquals(BattleResult(listOf(problem)), solo(listOf(wrong) + excluded))
    }

    @Test fun uncertainResultsHideOnlyTheAffectedRetry() {
        val wrong = attempt(1, "WRONG_ANSWER")
        val other = attempt(2, "WRONG_ANSWER", problem.copy(index = "B"))
        val ok = attempt(3, "OK")
        val pending = listOf(
            ok.copy(verdict = "TESTING"), ok.copy(verdict = null), ok.copy(verdict = "PARTIAL"),
            ok.copy(testset = "PRETESTS"), ok.copy(contestId = 12), ok.copy(contestId = null),
            ok.copy(creationTimeSeconds = 301), ok.copy(creationTimeSeconds = 150)
        )
        for (entry in pending) {
            val history = listOf(wrong, other, entry)
            val result = BattleResult(listOf(other.problem), uncertain = true)
            assertEquals(entry.toString(), result, solo(history))
            assertEquals(entry.toString(), result, solo(history.reversed()))
            assertEquals(BattleResult(emptyList(), uncertain = true), solo(listOf(entry, wrong)))
        }
    }

    @Test fun finalVerdictSettlesAPendingAttemptAndRejudgesCanReopenIt() {
        val wrong = attempt(1, "WRONG_ANSWER")
        val pending = attempt(2, "TESTING")
        val accepted = pending.copy(verdict = "OK")
        assertEquals(BattleResult(emptyList()), solo(listOf(wrong, accepted, attempt(3, "TESTING"))))
        assertEquals(BattleResult(listOf(problem)), solo(listOf(wrong, accepted.copy(verdict = "WRONG_ANSWER"))))
        assertEquals(BattleResult(emptyList(), uncertain = true), solo(listOf(wrong, pending, accepted)))
    }

    @Test fun missingIndexAffectsOneRoundAndMissingRoundAffectsTheWholeList() {
        val wrong = attempt(1, "WRONG_ANSWER")
        val other = attempt(2, "WRONG_ANSWER", problem.copy(contestId = 11))
        val missing = attempt(3, "OK", problem.copy(index = ""))
        val unknown = attempt(4, "OK", problem.copy(contestId = 0)).copy(contestId = null)
        assertEquals(BattleResult(listOf(other.problem), uncertain = true), solo(listOf(wrong, other, missing)))
        assertEquals(BattleResult(emptyList(), uncertain = true), solo(listOf(wrong, other, unknown)))
    }

    @Test fun demoRetriesAgreeWithTheContestAndPracticeHistory() {
        val demo = DemoPractice(1_797_379_200L)
        val solo = demo.solo
        assertEquals(listOf(706 to "B", 4 to "C", 617 to "A"), solo.problems.map { it.contestId to it.index })
        val round = demo.review.rounds.single { it.id == 4 }
        val open = round.problems.single { it.outcome == ReviewOutcome.OPEN }
        assertEquals(open.problem, solo.problems.single { it.contestId == 4 })
        val evidence = requireNotNull(demo.practice)
        for (problem in solo.problems) {
            assertEquals(problem, evidence.record("demo", problem.contestId, problem.index)?.problem)
        }
    }
}
