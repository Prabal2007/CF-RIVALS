package com.example.cfrivals.Models

/** Keep missing numeric fields distinct from a genuine initial rating or change of zero. */
data class RatingChange(
    val contestId: Int?,
    val contestName: String?,
    val handle: String?,
    val rank: Int?,
    val ratingUpdateTimeSeconds: Long?,
    val oldRating: Int?,
    val newRating: Int?
)

internal data class RatingEvent(
    val contestId: Int,
    val contestName: String,
    val rank: Int,
    val oldRating: Int,
    val newRating: Int,
    val dateSeconds: Long,
    val updateDate: Boolean
) {
    val delta: Int get() = newRating - oldRating
}

internal object RatingHistory {
    /** One official change per contest. Never infer attendance from gaps in another history. */
    fun from(
        handle: String,
        changes: List<RatingChange>,
        contests: List<Contest>,
        nowSeconds: Long
    ): List<RatingEvent> {
        val catalog = contests.associateBy { it.id }
        val events = mutableMapOf<Int, RatingEvent>()
        for (change in changes) {
            require(change.handle.equals(handle, ignoreCase = true))
            val id = requireNotNull(change.contestId)
            val rank = requireNotNull(change.rank)
            val updated = requireNotNull(change.ratingUpdateTimeSeconds)
            require(id > 0 && rank > 0 && updated in 1..nowSeconds)
            val old = requireNotNull(change.oldRating)
            val new = requireNotNull(change.newRating)
            require(new.toLong() - old in Int.MIN_VALUE..Int.MAX_VALUE)
            val contest = catalog[id]
            val name = change.contestName?.takeIf { it.isNotBlank() } ?: contest?.name
            require(!name.isNullOrBlank())
            val start = contest?.startTimeSeconds?.takeIf { it in 1..updated }
            val event = RatingEvent(id, name, rank, old, new, start ?: updated, start == null)
            val previous = events.putIfAbsent(id, event)
            require(previous == null || previous == event) { "Conflicting rating changes for contest $id" }
        }
        return events.values.sortedWith(compareBy({ it.dateSeconds }, { it.contestId }))
    }
}
