package com.example.cfrivals.Models

internal data class ContestResult(val round: ReviewedRound, val rating: RatingEvent) {
    val solved = round.problems.filter { it.outcome == ReviewOutcome.IN_ROUND }
    val firstSeconds = solved.minOfOrNull { requireNotNull(it.firstInRound).creationTimeSeconds - round.start }
    val upsolved = round.outstanding.filter { it.outcome == ReviewOutcome.LATER && it.withinSevenDays == true }
}

internal data class SharedContest(val owner: ContestResult, val rival: ContestResult)

internal object SharedContests {
    fun match(
        owner: String, rival: String, mine: ContestReview, other: ContestReview, ratings: RatingScreen
    ): List<SharedContest> {
        if (owner.isBlank() || rival.isBlank() || owner.equals(rival, ignoreCase = true)) return emptyList()
        val myRatings = ratings.owner.verified(owner) ?: return emptyList()
        val theirRatings = ratings.rival?.verified(rival) ?: return emptyList()
        val byId = other.rounds.associateBy { it.id }
        val newest = compareByDescending<ReviewedRound> { it.start }.thenByDescending { it.id }
        return mine.rounds.sortedWith(newest).mapNotNull { round ->
            val peer = byId[round.id] ?: return@mapNotNull null
            if (round.start != peer.start || round.end != peer.end ||
                round.followUpComplete != peer.followUpComplete
            ) return@mapNotNull null
            val left = round.result(owner, myRatings[round.id]) ?: return@mapNotNull null
            val right = peer.result(rival, theirRatings[round.id]) ?: return@mapNotNull null
            SharedContest(left, right)
        }
    }

    private fun RatingLoad.verified(expected: String): Map<Int, RatingEvent>? {
        if (loading || failed || !handle.equals(expected, ignoreCase = true)) return null
        // A rating update date cannot establish the contest start.
        return events?.groupBy { it.contestId }?.mapNotNull { (id, changes) ->
            val event = changes.distinct().singleOrNull() ?: return@mapNotNull null
            if (event.updateDate || event.rank <= 0) null else id to event
        }?.toMap()
    }

    private fun ReviewedRound.result(handle: String, event: RatingEvent?): ContestResult? {
        if (event == null || event.dateSeconds != start || id <= 0 || start <= 0 || end <= start ||
            problems.isEmpty()
        ) return null

        for (task in problems) {
            // A pending practice result can leave the follow-up uncertain without
            // changing either participant's verified result at the finish.
            if (task.firstInRound == null && !task.outstandingAtFinish) return null
            var hasOfficialEntry = false
            for (entry in task.events) {
                if (entry.author?.participantType != "CONTESTANT") continue
                if (!entry.author.isIndividualAttemptBy(handle) || entry.contestId != id ||
                    entry.problem.contestId != id || entry.problem.index != task.problem.index ||
                    entry.creationTimeSeconds !in start until end || !entry.confirmedBy(task.firstInRound)
                ) return null
                hasOfficialEntry = true
            }
            if (!hasOfficialEntry) return null
        }
        return ContestResult(this, event)
    }

    private fun Submission.confirmedBy(accepted: Submission?): Boolean {
        if (testset == "TESTS") return verdict == "OK" || verdict in finalReviewFailures
        // A failed pretest before a confirmed solve cannot change the first AC
        // or solve count. An OK on pretests alone remains provisional.
        if (testset != "PRETESTS" || verdict !in finalReviewFailures || accepted == null) return false
        return creationTimeSeconds < accepted.creationTimeSeconds ||
            (creationTimeSeconds == accepted.creationTimeSeconds && id < accepted.id)
    }
}
