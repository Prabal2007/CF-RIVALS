package com.example.cfrivals.Models

internal object SoloPractice {
    fun unfinished(
        handle: String, submissions: List<Submission>, contests: List<Contest>, checkedAt: Long
    ): BattleResult {
        val owner = handle.trim()
        val attempts = submissions.filter { it.author.isIndividualAttemptBy(owner) }
        val history = IndividualHistory(owner, attempts, contests.roundsById(), checkedAt)
        return BattleResult(history.unfinished(), uncertain = history.uncertain)
    }

    fun sample(): List<Problem> {
        val party = SubmissionParty("PRACTICE", listOf(PartyMember("sample")), null)
        val watermelon = Problem(4, "A", "Watermelon", 800)
        val longWords = Problem(71, "A", "Way Too Long Words", 800)
        val theatre = Problem(1, "A", "Theatre Square", 1000)
        fun attempt(id: Long, verdict: String, problem: Problem) =
            Submission(id, verdict, problem, party, id, "TESTS", problem.contestId)
        val attempts = listOf(
            attempt(4, "WRONG_ANSWER", watermelon),
            attempt(3, "TIME_LIMIT_EXCEEDED", theatre),
            attempt(2, "OK", longWords),
            attempt(1, "WRONG_ANSWER", longWords)
        )
        val contests = listOf(1, 4, 71).map { Contest(it, "FINISHED") }
        return unfinished("sample", attempts, contests, checkedAt = 4).problems
    }
}
