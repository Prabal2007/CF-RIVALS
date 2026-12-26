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
}
