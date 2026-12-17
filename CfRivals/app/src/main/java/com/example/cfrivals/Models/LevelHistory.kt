package com.example.cfrivals.Models

import com.example.cfrivals.Models.WeeklyProgress.Companion.WEEK

/** The seven-day observation and today's verified status can change independently. */
data class LevelAttempt(
    val problem: Problem,
    val firstAttempt: Long,
    val firstSolve: Long?,
    val outcome: TopicOutcome,
    val isOpen: Boolean
)

/** One row per problem before filtering by rating, tags or the date of the first attempt. */
class LevelHistory private constructor(
    val attempts: List<LevelAttempt>,
    val incomplete: Boolean,
    private val owner: String,
    private val checkedAt: Long,
    private val rounds: Map<Int, Contest?>,
    private val seen: Set<Pair<Int, String>>,
    private val missingIndex: Set<Int>
) {
    // A fallback or a set of display rows can never establish that a task is new.
    constructor(attempts: List<LevelAttempt> = emptyList(), incomplete: Boolean = false) :
        this(attempts.toList(), incomplete, "", 0, emptyMap(), emptySet(), emptySet())

    /** The caller supplies a catalog problem. Require a complete owner import at the same instant. */
    fun verifiedNew(owner: String, problem: Problem, at: Long): Contest? {
        if (this.owner.isBlank() || !this.owner.equals(owner.trim(), true) || at != checkedAt) return null
        val id = problem.contestId
        if (id !in 1 until GYM || id in missingIndex || !problem.problemsetName.isNullOrBlank() ||
            problem.name.isNullOrBlank() || !validIndex(problem.index) || (problem.rating ?: 0) !in 800..3599 ||
            (id to problem.index.uppercase()) in seen
        ) return null
        val round = rounds[id] ?: return null
        return round.takeIf {
            it.phase == "FINISHED" && !it.name.isNullOrBlank() && it.finishAt(at) != null
        }
    }

    companion object {
        private const val GYM = 100_000
        private fun validIndex(index: String?) = !index.isNullOrBlank() && index.all { it.isLetterOrDigit() }

        fun from(
            handle: String, submissions: List<Submission>, contests: List<Contest>, cutoff: Long
        ): LevelHistory {
            val owner = handle.trim()
            if (owner.isEmpty() || cutoff <= 0) return LevelHistory(incomplete = true)
            val rounds = contests.groupBy { it.id }.mapValues { it.value.distinct().singleOrNull() }
            val seen = mutableSetOf<Pair<Int, String>>()
            val missingIndex = mutableMapOf<Int, MutableList<Submission>>()
            val grouped = mutableMapOf<Pair<Int, String>, MutableList<Submission>>()
            val byId = mutableMapOf<Long, Submission>()
            val conflicts = mutableSetOf<Long>()
            var unplaced = false
            var incomplete = false
            for (entry in submissions) {
                val problem = entry.problem
                val id = problem.contestId
                // Named problem sets such as acmsguru legitimately omit a regular contest ID.
                if (!problem.problemsetName.isNullOrBlank() || id >= GYM) continue
                // Even a team attempt, an unjudged submission or a mismatched key blocks a
                // claim that a challenge has never been tried. Keep both possible round IDs.
                val ids = listOfNotNull(id.takeIf { it > 0 }, entry.contestId?.takeIf { it > 0 }).distinct()
                if (ids.isEmpty()) unplaced = true
                for (possible in ids) {
                    if (validIndex(problem.index)) seen.add(possible to problem.index.uppercase())
                    else missingIndex.getOrPut(possible) { mutableListOf() }.add(entry)
                }

                if (entry.creationTimeSeconds > cutoff) continue
                val previous = byId.putIfAbsent(entry.id, entry)
                if (previous != null && previous != entry) conflicts.add(entry.id)
                if (id <= 0 || !validIndex(problem.index) || entry.creationTimeSeconds <= 0) incomplete = true
                if (!validIndex(problem.index)) continue
                for (possible in ids) {
                    grouped.getOrPut(possible to problem.index) { mutableListOf() }.add(entry)
                }
            }
            val attempts = mutableListOf<LevelAttempt>()
            for ((key, records) in grouped) {
                val round = rounds[key.first]
                if (round == null || round.phase.isNullOrBlank()) {
                    incomplete = true
                    continue
                }
                if (round.phase != "FINISHED") continue
                val finish = round.finishAt(cutoff)
                if (finish == null && (round.startTimeSeconds != null || round.durationSeconds != null)) {
                    incomplete = true
                    continue
                }
                val verified = records.filter { entry ->
                    entry.id > 0 && entry.id !in conflicts && entry.creationTimeSeconds > 0 &&
                        entry.problem.contestId == round.id && entry.contestId == round.id &&
                        entry.author.isIndividualAttemptBy(owner) && entry.isFinal() &&
                        entry.validTiming(round, finish)
                }
                if (verified.isEmpty()) {
                    val missingAttempt = records.any {
                        it.isFinal() && (it.author?.members.isNullOrEmpty() ||
                            it.author?.participantType.isNullOrBlank() || it.author.isIndividualAttemptBy(owner))
                    }
                    if (missingAttempt) incomplete = true
                    continue
                }
                val unresolved = if (records.size == verified.size) emptyList() else records - verified.toSet()
                val unmapped = missingIndex[round.id].orEmpty().filter { it.creationTimeSeconds <= cutoff }
                attempts.add(observation(verified, unresolved, unmapped, cutoff))
            }

            // A submission with no usable round ID could refer to any catalog problem.
            return LevelHistory(
                attempts.sortedWith(levelOrder), incomplete || unplaced || conflicts.isNotEmpty(),
                if (unplaced) "" else owner, cutoff, rounds, seen, missingIndex.keys.toSet()
            )
        }
    }
}

internal val levelOrder = compareByDescending<LevelAttempt> { it.firstAttempt }
    .thenBy { it.problem.contestId }.thenBy { it.problem.index }

private fun Contest.finishAt(cutoff: Long): Long? {
    val start = startTimeSeconds ?: return null
    val length = durationSeconds ?: return null
    return if (start > 0 && length > 0 && length <= cutoff - start) start + length else null
}

private fun Submission.validTiming(round: Contest, finish: Long?): Boolean {
    if (finish == null) return true // Some historical finished rounds omit both dates.
    return when (author?.participantType) {
        "CONTESTANT" -> creationTimeSeconds in requireNotNull(round.startTimeSeconds) until finish
        "PRACTICE", "VIRTUAL" -> creationTimeSeconds >= finish
        else -> true
    }
}

private fun Submission.isFinal() =
    testset == "TESTS" && (verdict == "OK" || verdict in finalReviewFailures)

private fun observation(
    verified: List<Submission>, unresolved: List<Submission>, unmapped: List<Submission>, cutoff: Long
): LevelAttempt {
    val first = verified.minWith(compareBy<Submission> { it.creationTimeSeconds }.thenBy { it.id })
    val start = first.creationTimeSeconds
    val accepted = verified.asSequence().filter { it.verdict == "OK" }.minOfOrNull { it.creationTimeSeconds }
    val rating = verified.mapNotNull { it.problem.rating }.distinct().singleOrNull()?.takeIf { it > 0 }
    val problem = first.problem.copy(rating = rating)
    // Use actual event times. Two unresolved verdicts on opposite sides of the
    // observation window do not mean there was an unresolved result inside it.
    val ambiguous = unresolved + unmapped
    val outcome = when {
        ambiguous.any { it.creationTimeSeconds <= 0 } -> TopicOutcome.UNKNOWN
        unmapped.any { it.isFinal() && it.creationTimeSeconds < start } -> TopicOutcome.UNKNOWN
        cutoff - start < WEEK -> TopicOutcome.PENDING
        accepted != null && accepted - start < WEEK -> TopicOutcome.ON_TIME
        ambiguous.any { it.creationTimeSeconds - start in 0L until WEEK } -> TopicOutcome.UNKNOWN
        accepted != null -> TopicOutcome.LATE
        else -> TopicOutcome.OPEN
    }
    return LevelAttempt(problem, start, accepted, outcome, accepted == null && ambiguous.isEmpty())
}
