package com.example.cfrivals.Models

import com.example.cfrivals.Models.WeeklyProgress.Companion.PAGE_WEEKS
import com.example.cfrivals.Models.WeeklyProgress.Companion.WEEK

/** Chart segments and the drill-down use the same problem lists for both handles. */
internal data class WeekBar(val problems: List<Problem>, val uncertain: Boolean) {
    val bands = problems.groupingBy { DifficultyBand.of(it.rating) }.eachCount()
    val total get() = problems.size
}

internal data class ChartWeek(val start: Long, val owner: WeekBar, val rival: WeekBar?)

/** A missing rival is never drawn as a zero. The visible page spans the same four UTC weeks. */
internal class WeeklyPage(owner: WeeklyProgress, rival: WeeklyProgress?, anchor: Long?) {
    init {
        require(rival == null || owner.currentWeek == rival.currentWeek)
    }

    private val first = listOfNotNull(owner.firstWeek, rival?.firstWeek).minOrNull()
    private val last = listOfNotNull(owner.lastWeek, rival?.lastWeek).maxOrNull()
    val end = owner.pageEndFor(anchor)
    val weeks = (PAGE_WEEKS - 1 downTo 0).map { offset ->
        val start = end - offset * WEEK
        ChartWeek(start, owner.bar(start), rival?.bar(start))
    }
    val maximum = weeks.maxOf { maxOf(it.owner.total, it.rival?.total ?: 0) }.coerceAtLeast(1)
    val earlier = first != null && first < weeks.first().start
    val later = end < owner.currentWeek
    val lastActive = last?.takeUnless { it in weeks.first().start..end }
    val sharedWeek = rival?.let { other ->
        owner.weeks.keys.filter { it in other.weeks }.maxOrNull()
    }?.takeUnless { it in weeks.first().start..end }
    val bands = weeks.flatMap { it.owner.bands.keys + it.rival?.bands.orEmpty().keys }.toSet()

    private fun WeeklyProgress.bar(start: Long) = WeekBar(weeks[start].orEmpty(), isUncertain(start))
}
