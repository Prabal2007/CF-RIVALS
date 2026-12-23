package com.example.cfrivals

import com.example.cfrivals.Models.*
import org.junit.Assert.assertEquals
import org.junit.Test

class SoloPracticeTest {
    private val student = SubmissionParty("PRACTICE", listOf(PartyMember("Student")), null)
    private val problem = Problem(10, "A", "First task", 800)
    private fun attempt(id: Long, verdict: String, task: Problem = problem, author: SubmissionParty? = student) =
        Submission(id, verdict, task, author)

    @Test fun olderAcceptanceWinsEvenAfterAnotherFailure() {
        val history = listOf(attempt(3, "WRONG_ANSWER"), attempt(2, "OK"), attempt(1, "TIME_LIMIT_EXCEEDED"))
        assertEquals(emptyList<Problem>(), SoloPractice.unfinished("student", history, setOf(10)))
    }

    @Test fun teamSolveKeepsOnePersonalRetryInEitherOrder() {
        val team = student.copy(teamId = 42, members = listOf(PartyMember("Student"), PartyMember("Partner")))
        val history = listOf(
            attempt(4, "WRONG_ANSWER", author = team),
            attempt(3, "OK", author = team),
            attempt(2, "WRONG_ANSWER"),
            attempt(1, "TIME_LIMIT_EXCEEDED")
        )
        assertEquals(listOf(problem), SoloPractice.unfinished("student", history, setOf(10)))
        assertEquals(listOf(problem), SoloPractice.unfinished("student", history.reversed(), setOf(10)))
        assertEquals(emptyList<Problem>(), SoloPractice.unfinished("partner", history, setOf(10)))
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
            val retries = SoloPractice.unfinished("student", history, setOf(10))
            assertEquals(author.toString(), listOf(problem), retries)
        }
    }

    @Test fun duplicatesCollapseButDifferentContestsWithTheSameIndexStaySeparate() {
        val other = problem.copy(contestId = 11, rating = null)
        val history = listOf(attempt(3, "WRONG_ANSWER", other), attempt(2, "PARTIAL"), attempt(1, "WRONG_ANSWER"))
        assertEquals(listOf(other, problem), SoloPractice.unfinished("student", history, setOf(10, 11)))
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
        assertEquals(emptyList<Problem>(), SoloPractice.unfinished("student", history, setOf(10)))
    }

    @Test fun offlineDemoUsesTheSameRulesAndOpensRealProblems() {
        assertEquals(listOf(4, 1), SoloPractice.sample().map { it.contestId })
    }
}
