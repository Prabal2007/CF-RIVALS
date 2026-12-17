package com.example.cfrivals.Models

/** Display rows are windowed. Eligibility and the absence of attempts use the entire import. */
internal class LevelChoices(owner: String, snapshot: ProgressSnapshot, page: LevelPage) {
    val retry = page.mine.first().attempts.firstOrNull {
        it.isOpen && it.outcome != TopicOutcome.UNKNOWN && snapshot.practice?.canSave(owner, it.problem) == true
    }?.problem

    private val higher = page.mine.last().lower
    val challenge = LevelCatalog.problems.firstOrNull {
        it.rating == higher && snapshot.levels.verifiedNew(owner, it, snapshot.checkedAt) != null
    }
}

internal enum class LevelFilter {
    ALL, MATURE, SOLVED, OPEN, LATE, PENDING, UNKNOWN;

    fun matches(item: LevelAttempt) = when (this) {
        ALL -> true
        MATURE -> item.outcome != TopicOutcome.PENDING && item.outcome != TopicOutcome.UNKNOWN
        SOLVED -> item.outcome == TopicOutcome.ON_TIME
        OPEN -> item.isOpen
        LATE -> item.outcome == TopicOutcome.LATE
        PENDING -> item.outcome == TopicOutcome.PENDING
        UNKNOWN -> item.outcome == TopicOutcome.UNKNOWN
    }
}
