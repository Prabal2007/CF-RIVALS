package com.example.cfrivals.Models

object SoloPractice {
    private val retryVerdicts = setOf(
        "WRONG_ANSWER", "TIME_LIMIT_EXCEEDED", "MEMORY_LIMIT_EXCEEDED", "RUNTIME_ERROR",
        "COMPILATION_ERROR", "OUTPUT_LIMIT_EXCEEDED", "PRESENTATION_ERROR",
        "IDLENESS_LIMIT_EXCEEDED", "PARTIAL", "CHALLENGED"
    )

    fun unfinished(handle: String, submissions: List<Submission>, finishedContests: Set<Int>): List<Problem> {
        val individual = submissions.filter { it.author.isIndividualAttemptBy(handle) }
        val accepted = SolvedProblemCalculator.uniqueSolvedProblems(individual)
        return individual.asSequence()
            .filter { it.verdict in retryVerdicts && it.problem.contestId in finishedContests }
            .map { it.problem }
            .filter { "${it.contestId}:${it.index}" !in accepted }
            .distinctBy { it.contestId to it.index }
            .toList()
    }

    fun sample(): List<Problem> {
        val party = SubmissionParty("PRACTICE", listOf(PartyMember("sample")), null)
        val watermelon = Problem(4, "A", "Watermelon", 800)
        val longWords = Problem(71, "A", "Way Too Long Words", 800)
        val theatre = Problem(1, "A", "Theatre Square", 1000)
        val attempts = listOf(
            Submission(4, "WRONG_ANSWER", watermelon, party),
            Submission(3, "TIME_LIMIT_EXCEEDED", theatre, party),
            Submission(2, "OK", longWords, party),
            Submission(1, "WRONG_ANSWER", longWords, party)
        )
        return unfinished("sample", attempts, setOf(1, 4, 71))
    }
}
