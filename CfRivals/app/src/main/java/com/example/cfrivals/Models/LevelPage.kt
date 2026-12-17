package com.example.cfrivals.Models

import com.example.cfrivals.Models.WeeklyProgress.Companion.DAY

/** Count from the exact list shown on drill-down. Open is independent of seven-day maturity. */
class LevelBand(val lower: Int, val attempts: List<LevelAttempt>, incomplete: Boolean = false) {
    val solved = attempts.count { it.outcome == TopicOutcome.ON_TIME }
    val open = attempts.count { it.isOpen }
    val pending = attempts.count { it.outcome == TopicOutcome.PENDING }
    val unknown = attempts.count { it.outcome == TopicOutcome.UNKNOWN }
    val eligible = attempts.size - pending - unknown
    val smallSample = eligible in 1..4
    val uncertain = incomplete || unknown > 0
}

/** Two adjacent ratings over identical UTC calendar days for both handles. */
class LevelPage(
    mine: LevelHistory, other: LevelHistory?, checkedAt: Long, anchor: Long?, base: Int
) {
    companion object { const val WINDOW = 28 * DAY }

    private val todayEnd = (checkedAt / DAY + 1) * DAY
    val end = anchor?.coerceAtMost(todayEnd) ?: todayEnd
    val start = end - WINDOW
    val mine: List<LevelBand>
    val rival: List<LevelBand>?
    val unrated: Int
    val rivalUnrated: Int
    val incomplete = mine.incomplete || other?.incomplete == true
    val earlier: Long?
    val newer: Long?
    val latest: Long?
    val canResetDates = (todayEnd - end) % WINDOW != 0L

    init {
        require(base in 800..3400 && base % 100 == 0)
        fun current(history: LevelHistory) = history.attempts.filter {
            it.firstAttempt in start until end && it.firstAttempt <= checkedAt
        }
        fun bands(rows: List<LevelAttempt>, partial: Boolean) = listOf(base, base + 100).map { lower ->
            val matches = rows.filter { (it.problem.rating ?: 0) in lower until lower + 100 }
            LevelBand(lower, matches.sortedWith(levelOrder), partial)
        }

        val left = current(mine)
        val right = other?.let(::current).orEmpty()
        this.mine = bands(left, mine.incomplete)
        rival = other?.let { bands(right, it.incomplete) }
        unrated = left.count { it.problem.rating == null }
        rivalUnrated = right.count { it.problem.rating == null }

        // A prior weekly chart ends on Sunday. Keep its Monday boundary through
        // every move, even when the rolling window would start on another day.
        val lastFullEnd = end + (todayEnd - end) / WINDOW * WINDOW
        val ends = (mine.attempts + other?.attempts.orEmpty()).asSequence()
            .filter { it.firstAttempt < lastFullEnd && it.firstAttempt <= checkedAt &&
                (it.problem.rating ?: 0) in base until base + 200 }
            .map { lastFullEnd - (lastFullEnd - 1 - it.firstAttempt) / WINDOW * WINDOW }
            .toSet()
        earlier = ends.filter { it < end }.maxOrNull()
        newer = ends.filter { it > end }.minOrNull() ?: lastFullEnd.takeIf { it > end }
        latest = ends.maxOrNull()?.takeUnless { it == end }
    }
}
