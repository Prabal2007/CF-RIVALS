package com.example.cfrivals.Models

import com.example.cfrivals.Models.WeeklyProgress.Companion.DAY
import kotlin.math.roundToInt

/** One bar and the rows behind it. A pending acceptance is outside the seven-day denominator. */
internal class TopicBar(val attempts: List<TopicAttempt>, incomplete: Boolean) {
    val solved = attempts.count { it.outcome == TopicOutcome.ON_TIME }
    val pending = attempts.count { it.outcome == TopicOutcome.PENDING }
    val unknown = attempts.count { it.outcome == TopicOutcome.UNKNOWN }
    val eligible = attempts.size - pending - unknown
    val uncertain = incomplete || unknown > 0
    val percent = if (eligible == 0 || uncertain) null else (100.0 * solved / eligible).roundToInt()
}

internal data class TopicRow(val tag: String, val primary: TopicBar, val secondary: TopicBar?)

/** Windows use UTC calendar days. Only evidence observed by the shared snapshot is included. */
internal class TopicPage(
    mine: TopicHistory, other: TopicHistory?, compare: Boolean,
    checkedAt: Long, anchor: Long?, band: DifficultyBand?
) {
    companion object { const val WINDOW = 28 * DAY }

    private val todayEnd = (checkedAt / DAY + 1) * DAY
    val end = anchor?.coerceAtMost(todayEnd) ?: todayEnd
    val start = end - WINDOW
    val secondStart = if (compare) start else start - WINDOW
    val secondEnd = secondStart + WINDOW
    val earlier: Long?
    val newer: Long?
    val latest: Long?
    val rows: List<TopicRow>
    val missing: Boolean

    init {
        val secondary = if (compare) other else mine
        val entries = mine.attempts + if (compare) other?.attempts.orEmpty() else emptyList()
        fun matches(a: TopicAttempt) = band == null || DifficultyBand.of(a.problem.rating) == band
        fun pageEnd(time: Long) = todayEnd - (todayEnd - 1 - time) / WINDOW * WINDOW
        val times = entries.filter(::matches).map { it.firstAttempt } + mine.uncovered +
            if (compare) other?.uncovered.orEmpty() else emptyList()
        val ends = times.map(::pageEnd).distinct()
        earlier = ends.filter { it < end }.maxOrNull()
        newer = ends.filter { it > end }.minOrNull() ?: todayEnd.takeIf { it > end }
        latest = ends.maxOrNull()?.takeUnless { it == end }

        fun group(history: TopicHistory, from: Long) = history.attempts.asSequence()
            .filter { it.firstAttempt in from until from + WINDOW && matches(it) }
            .sortedByDescending { it.firstAttempt }
            .flatMap { item -> item.tags.distinct().map { it to item } }
            .groupBy({ it.first }, { it.second })
        fun incomplete(history: TopicHistory, from: Long) = history.incomplete ||
            history.uncovered.any { it in from until from + WINDOW }

        val left = group(mine, start)
        val right = secondary?.let { group(it, secondStart) }.orEmpty()
        val missingLeft = incomplete(mine, start)
        val missingRight = secondary?.let { incomplete(it, secondStart) } == true
        missing = missingLeft || missingRight
        rows = (left.keys + right.keys).sorted().map { tag ->
            TopicRow(tag, TopicBar(left[tag].orEmpty(), missingLeft),
                secondary?.let { TopicBar(right[tag].orEmpty(), missingRight) })
        }
    }
}
