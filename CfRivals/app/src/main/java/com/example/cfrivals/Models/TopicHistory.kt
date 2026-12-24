package com.example.cfrivals.Models

import java.util.Locale

enum class TopicOutcome { ON_TIME, LATE, OPEN, PENDING, UNKNOWN }

data class TopicAttempt(
    val problem: Problem,
    val firstAttempt: Long,
    val firstSolve: Long?,
    val outcome: TopicOutcome,
    val tags: List<String>
)

data class TopicHistory(
    val attempts: List<TopicAttempt>,
    val incomplete: Boolean = false,
    // A missing tag can affect any topic, but only in the window of that first attempt.
    val uncovered: List<Long> = emptyList()
) {
    companion object {
        private const val FOLLOW_UP = 7 * 86_400L
        private val judged = setOf(
            "OK", "WRONG_ANSWER", "TIME_LIMIT_EXCEEDED", "MEMORY_LIMIT_EXCEEDED", "RUNTIME_ERROR",
            "COMPILATION_ERROR", "OUTPUT_LIMIT_EXCEEDED", "PRESENTATION_ERROR", "IDLENESS_LIMIT_EXCEEDED",
            "CHALLENGED", "PARTIAL"
        )

        fun from(
            handle: String, submissions: List<Submission>, contests: List<Contest>, cutoff: Long
        ): TopicHistory {
            val phases = contests.associate { it.id to it.phase }
            val byProblem = mutableMapOf<Pair<Int, String>, MutableList<Submission>>()
            val pendingTimes = mutableMapOf<Pair<Int, String>, MutableList<Long>>()
            var incomplete = false
            for (entry in submissions) {
                if (entry.creationTimeSeconds > cutoff) continue
                val pending = entry.verdict == "TESTING" || entry.verdict == null
                if (!pending && entry.verdict !in judged) continue
                val party = entry.author
                if (party?.teamId != null || (party?.members?.size ?: 0) > 1) continue
                val member = party?.members?.singleOrNull()?.handle
                if (!member.isNullOrBlank() && !member.equals(handle, true)) continue
                if (!member.isNullOrBlank() && !party?.participantType.isNullOrBlank() &&
                    !party.isIndividualAttemptBy(handle)
                ) continue

                val problem = entry.problem
                val id = problem.contestId
                val phase = phases[id]
                // Named problem sets and gyms are outside the regular contest catalog.
                if (!problem.problemsetName.isNullOrBlank() || (id >= 100_000 && id !in phases)) continue
                if (!phase.isNullOrBlank() && phase != "FINISHED") continue
                if (entry.creationTimeSeconds <= 0 || id <= 0 || problem.index.isNullOrBlank()) {
                    if (!pending) incomplete = true
                    continue
                }
                val key = id to problem.index
                // A pending retry can change the result but cannot start the seven-day window.
                if (pending) {
                    pendingTimes.getOrPut(key) { mutableListOf() }.add(entry.creationTimeSeconds)
                } else {
                    byProblem.getOrPut(key) { mutableListOf() }.add(entry)
                }
            }

            val attempts = mutableListOf<TopicAttempt>()
            val uncovered = mutableListOf<Long>()
            // Resolve first attempts before any date or rating filter. A later retry cannot
            // put a previously attempted problem back into a more recent cohort.
            for ((key, records) in byProblem) {
                val first = records.minWith(compareBy<Submission> { it.creationTimeSeconds }.thenBy { it.id })
                val start = first.creationTimeSeconds
                val tags = records.flatMap { it.problem.tags.orEmpty().filterNotNull() }
                    .map { it.trim().lowercase(Locale.ROOT) }
                    .filter { it.isNotEmpty() }.distinct().sorted()
                if (tags.isEmpty()) {
                    uncovered.add(start)
                    continue
                }
                val rating = records.firstNotNullOfOrNull { it.problem.rating }
                val problem = first.problem.copy(rating = rating, tags = tags)
                val accepted = records.asSequence().filter {
                    it.verdict == "OK" && it.testset == "TESTS" &&
                        it.contestId == key.first && it.author.isIndividualAttemptBy(handle)
                }.minOfOrNull { it.creationTimeSeconds }
                val uncertain = phases[key.first] != "FINISHED" || records.any {
                    it.contestId != key.first || !it.author.isIndividualAttemptBy(handle) ||
                        (it.verdict == "OK" && it.testset != "TESTS" &&
                            (accepted == null || it.creationTimeSeconds < accepted))
                }
                val outcome = when {
                    uncertain -> TopicOutcome.UNKNOWN
                    cutoff - start < FOLLOW_UP -> TopicOutcome.PENDING
                    accepted != null && accepted - start < FOLLOW_UP -> TopicOutcome.ON_TIME
                    pendingTimes[key].orEmpty().any { it - start in 0L until FOLLOW_UP } -> TopicOutcome.UNKNOWN
                    accepted == null -> TopicOutcome.OPEN
                    else -> TopicOutcome.LATE
                }
                attempts.add(TopicAttempt(problem, start, accepted, outcome, tags))
            }
            val order = compareByDescending<TopicAttempt> { it.firstAttempt }
                .thenBy { it.problem.contestId }.thenBy { it.problem.index }
            return TopicHistory(attempts.sortedWith(order), incomplete, uncovered.sorted())
        }
    }
}
