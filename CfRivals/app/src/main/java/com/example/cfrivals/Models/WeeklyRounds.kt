package com.example.cfrivals.Models

/** Use the owner's finished individual entries. A practice solve may belong to a later week. */
internal fun ContestReview.roundsStartingIn(monday: Long): List<ReviewedRound> =
    rounds.filter { WeeklyProgress.monday(it.start) == monday }
        .sortedWith(compareByDescending<ReviewedRound> { it.start }.thenByDescending { it.id })

/** Never replace a missing selection with the first round from a different week. */
internal data class WeekRound(val monday: Long, val contestId: Int) {
    fun findIn(review: ContestReview): ReviewedRound? =
        review.rounds.singleOrNull { it.id == contestId && WeeklyProgress.monday(it.start) == monday }
}
