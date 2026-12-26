package com.example.cfrivals.Models

import java.util.Locale

/** The map contains recorded solves only. A successful complete import establishes zero weeks. */
data class WeeklyProgress(
    val weeks: Map<Long, List<Problem>>,
    val currentWeek: Long,
    val incomplete: Boolean = false,
    private val uncertainWeeks: Set<Long> = emptySet()
) {
    val firstWeek = (weeks.keys + uncertainWeeks).minOrNull()
    val lastWeek = weeks.keys.maxOrNull()
    fun isUncertain(week: Long) = incomplete && (uncertainWeeks.isEmpty() || week in uncertainWeeks)

    // A failed refresh must keep the old graph's dates as well as its solve counts.
    fun pageEndFor(week: Long?): Long {
        if (week == null || week >= currentWeek) return currentWeek
        val pageLength = PAGE_WEEKS * WEEK
        val pagesBack = (currentWeek - week) / pageLength
        return currentWeek - pagesBack * pageLength
    }

    companion object {
        const val DAY = 86_400L
        const val WEEK = 7 * DAY
        const val PAGE_WEEKS = 4

        fun monday(seconds: Long): Long {
            // The Unix epoch starts on Thursday, three days after Monday.
            return Math.floorDiv(seconds + 3 * DAY, WEEK) * WEEK - 3 * DAY
        }

        /** A missing round or unconfirmed acceptance is different from a known empty week. */
        internal fun fromCatalog(
            handle: String, submissions: List<Submission>, contests: List<Contest>, cutoff: Long,
            observedAt: Long = cutoff
        ): WeeklyProgress {
            val phases = contests.associate { it.id to it.phase }
            val finished = phases.filterValues { it == "FINISHED" }.keys
            val uncertain = mutableSetOf<Long>()
            var unknownTime = false
            val verified = mutableListOf<Submission>()
            // The rival can be requested later. Both graphs end at the owner's cutoff.
            val candidates = submissions.filter {
                if (!it.problem.problemsetName.isNullOrBlank()) return@filter false
                require(it.verdict != "OK" || it.creationTimeSeconds <= observedAt) {
                    "An accepted submission is dated in the future."
                }
                it.creationTimeSeconds <= cutoff &&
                    (it.verdict == "OK" || it.verdict == "TESTING" || it.verdict == null) &&
                    it.author?.teamId == null && (it.author?.members?.size ?: 0) <= 1
            }
            for ((key, entries) in candidates.groupBy { it.problem.contestId to it.problem.index }) {
                val (id, index) = key
                if (id !in finished && !phases[id].isNullOrBlank()) continue
                val (accepted, pending) = entries.partition {
                    id in finished && it.contestId == id && !index.isNullOrBlank() &&
                        it.creationTimeSeconds > 0 && it.verdict == "OK" && it.testset == "TESTS" &&
                        it.author.isIndividualAttemptBy(handle)
                }
                val confirmed = accepted.minOfOrNull { monday(it.creationTimeSeconds) }
                // An earlier provisional OK can move the first solve into another week.
                // A later one (or another OK in the same week) cannot change the count.
                val possible = pending.filter {
                    confirmed == null || it.creationTimeSeconds <= 0 || monday(it.creationTimeSeconds) < confirmed
                }
                if (possible.isEmpty()) {
                    verified.addAll(accepted)
                    continue
                }
                if (confirmed != null) uncertain.add(confirmed)
                for (entry in possible) {
                    if (entry.creationTimeSeconds <= 0) unknownTime = true
                    else uncertain.add(monday(entry.creationTimeSeconds))
                }
            }
            return from(handle, verified, finished, cutoff).copy(
                incomplete = unknownTime || uncertain.isNotEmpty(),
                uncertainWeeks = if (unknownTime) emptySet() else uncertain
            )
        }

        fun from(handle: String, submissions: List<Submission>, finished: Set<Int>, now: Long): WeeklyProgress {
            val earliest = mutableMapOf<Pair<Int, String>, Submission>()
            for (submission in submissions) {
                val problem = submission.problem
                if (!problem.problemsetName.isNullOrBlank()) continue
                if (submission.verdict != "OK" || problem.contestId !in finished ||
                    !submission.author.isIndividualAttemptBy(handle)) continue
                require(submission.creationTimeSeconds in 1..now && !problem.index.isNullOrBlank()) {
                    "An accepted submission could not be placed in a week."
                }
                val key = problem.contestId to problem.index
                val previous = earliest[key]
                if (previous == null || submission.creationTimeSeconds < previous.creationTimeSeconds ||
                    (submission.creationTimeSeconds == previous.creationTimeSeconds && submission.id < previous.id)) {
                    earliest[key] = submission
                }
            }
            val byWeek = earliest.values.groupBy({ monday(it.creationTimeSeconds) }, { it.problem })
            val order = compareBy<Problem> { it.rating ?: Int.MAX_VALUE }
                .thenBy { it.contestId }.thenBy { it.index.lowercase(Locale.ROOT) }
            val weeks = byWeek.mapValues { (_, problems) -> problems.sortedWith(order) }
            return WeeklyProgress(weeks, monday(now))
        }
    }
}

enum class DifficultyBand(val upperExclusive: Int, val label: String) {
    BELOW_1200(1200, "<1200"),
    FROM_1200(1400, "1200–1399"),
    FROM_1400(1600, "1400–1599"),
    FROM_1600(1900, "1600–1899"),
    FROM_1900(2100, "1900–2099"),
    FROM_2100(2400, "2100–2399"),
    FROM_2400(Int.MAX_VALUE, "2400+"),
    UNRATED(Int.MAX_VALUE, "Unrated");

    companion object {
        fun of(rating: Int?): DifficultyBand = when {
            rating == null -> UNRATED
            rating >= 2400 -> FROM_2400
            else -> entries.first { rating < it.upperExclusive }
        }
    }
}
