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

internal fun weeklyDemo(now: Long): WeeklyProgress {
    val monday = WeeklyProgress.monday(now)
    val solo = SubmissionParty("PRACTICE", listOf(PartyMember("demo")), null)
    val team = Problem(231, "A", "Team", 800)
    val theatre = Problem(1, "A", "Theatre Square", 1000)
    val primes = Problem(230, "B", "T-primes", 1300)
    val tiles = Problem(50, "A", "Domino piling", null)
    val events = listOf(
        Submission(306, "OK", primes, solo, maxOf(monday, now - WeeklyProgress.DAY)),
        Submission(305, "OK", team, solo, monday),
        Submission(304, "OK", tiles, solo, monday - WeeklyProgress.DAY),
        Submission(303, "OK", theatre, solo, monday - WeeklyProgress.DAY),
        Submission(302, "WRONG_ANSWER", primes, solo, now - 3 * WeeklyProgress.DAY),
        Submission(301, "OK", team, solo, monday - 9 * WeeklyProgress.DAY),
        Submission(307, "OK", Problem(71, "A", "Way Too Long Words", 800), solo, monday - 5 * WeeklyProgress.WEEK)
    )
    return WeeklyProgress.from("demo", events, setOf(1, 50, 71, 230, 231), now)
}

internal fun weeklyRivalDemo(now: Long): WeeklyProgress {
    val monday = WeeklyProgress.monday(now)
    val lin = SubmissionParty("PRACTICE", listOf(PartyMember("Lin")), null)
    val watermelon = Problem(4, "A", "Watermelon", 800)
    val events = listOf(
        Submission(401, "OK", watermelon, lin, monday - WeeklyProgress.WEEK),
        Submission(402, "OK", Problem(4, "B", "Before an Exam", 1200), lin, monday - 2 * WeeklyProgress.DAY),
        Submission(403, "OK", Problem(466, "C", "Number of Ways", 1700), lin, monday - 1),
        Submission(404, "OK", watermelon, lin, monday),
        Submission(405, "OK", Problem(50, "A", "Domino piling", null), lin, monday - 3 * WeeklyProgress.WEEK),
        Submission(406, "OK", Problem(1, "A", "Theatre Square", 1000), lin, monday - 8 * WeeklyProgress.WEEK)
    )
    return WeeklyProgress.from("Lin", events, setOf(1, 4, 50, 466), now)
}
