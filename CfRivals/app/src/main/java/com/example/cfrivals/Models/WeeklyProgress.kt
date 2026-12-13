package com.example.cfrivals.Models

import java.util.Locale

/** The map contains recorded solves only. A successful complete import establishes zero weeks. */
data class WeeklyProgress(val weeks: Map<Long, List<Problem>>, val currentWeek: Long) {
    val firstWeek = weeks.keys.minOrNull()
    val lastWeek = weeks.keys.maxOrNull()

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

        fun from(handle: String, submissions: List<Submission>, finished: Set<Int>, now: Long): WeeklyProgress {
            val earliest = mutableMapOf<Pair<Int, String>, Submission>()
            for (submission in submissions) {
                val problem = submission.problem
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

internal fun weeklyDemo(now: Long): WeeklyProgress {
    val monday = WeeklyProgress.monday(now)
    val solo = SubmissionParty("PRACTICE", listOf(PartyMember("demo")), null)
    val team = Problem(231, "A", "Team", 800)
    val theatre = Problem(1, "A", "Theatre Square", 1000)
    val registry = Problem(4, "C", "Registration System", 1300)
    val tiles = Problem(50, "A", "Domino piling", null)
    val events = listOf(
        Submission(6, "OK", registry, solo, monday),
        Submission(5, "OK", team, solo, monday),
        Submission(4, "OK", tiles, solo, monday - WeeklyProgress.DAY),
        Submission(3, "OK", theatre, solo, monday - WeeklyProgress.DAY),
        Submission(2, "WRONG_ANSWER", registry, solo, monday - WeeklyProgress.WEEK),
        Submission(1, "OK", team, solo, monday - 9 * WeeklyProgress.DAY),
        Submission(7, "OK", Problem(71, "A", "Way Too Long Words", 800), solo, monday - 5 * WeeklyProgress.WEEK)
    )
    return WeeklyProgress.from("demo", events, setOf(1, 4, 50, 71, 231), now)
}
