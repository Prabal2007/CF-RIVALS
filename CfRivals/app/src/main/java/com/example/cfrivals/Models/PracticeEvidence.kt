package com.example.cfrivals.Models

/** Current individual outcomes from one complete import, independent of topic and date filters. */
class PracticeEvidence private constructor(
    private val handle: String,
    val checkedAt: Long,
    private val records: Map<Pair<Int, String>, Record>
) {
    internal data class Record(
        val problem: Problem,
        val roundName: String,
        val acceptance: Submission?,
        val failures: Map<Long, Long>
    )

    internal fun belongsTo(owner: String, at: Long) =
        at > 0 && at == checkedAt && handle.isNotBlank() && handle.equals(owner.trim(), ignoreCase = true)

    internal fun record(owner: String, id: Int, index: String): Record? =
        if (belongsTo(owner, checkedAt)) records[id to index] else null

    internal fun open(owner: String, problem: Problem): Record? {
        if (!problem.problemsetName.isNullOrBlank()) return null
        return record(owner, problem.contestId, problem.index)?.takeIf { it.acceptance == null }
    }

    fun canSave(owner: String, problem: Problem): Boolean = open(owner, problem) != null

    fun firstAcceptance(owner: String, problem: Problem): Submission? =
        record(owner, problem.contestId, problem.index)?.acceptance

    companion object {
        private val order = compareBy<Submission> { it.creationTimeSeconds }.thenBy { it.id }

        fun from(
            handle: String, submissions: List<Submission>, contests: List<Contest>, checkedAt: Long
        ): PracticeEvidence {
            val owner = handle.trim()
            fun invalid() = PracticeEvidence("", checkedAt, emptyMap())
            if (owner.isBlank() || checkedAt <= 0) return invalid()
            val rounds = contests.groupBy { it.id }
            val byProblem = mutableMapOf<Pair<Int, String>, MutableList<Submission>>()
            val seen = mutableMapOf<Long, Submission>()
            val conflicting = mutableSetOf<Long>()
            val missingIndex = mutableSetOf<Int>()
            for (entry in submissions) {
                val prior = seen.putIfAbsent(entry.id, entry)
                if (prior != null && prior != entry) conflicting.add(entry.id)
                val problem = entry.problem
                if (!problem.problemsetName.isNullOrBlank()) continue
                val id = problem.contestId.takeIf { it > 0 } ?: entry.contestId?.takeIf { it > 0 }
                    ?: return invalid()
                if (problem.index.isNullOrBlank() || !problem.index.all { it.isLetterOrDigit() }) {
                    missingIndex.add(id)
                    entry.contestId?.let { missingIndex.add(it) }
                    continue
                }
                byProblem.getOrPut(id to problem.index) { mutableListOf() }.add(entry)
                // A mismatched top-level contest ID makes either possible key unsafe to retry.
                if (entry.contestId != null && entry.contestId != id) {
                    byProblem.getOrPut(entry.contestId to problem.index) { mutableListOf() }.add(entry)
                }
            }

            val records = mutableMapOf<Pair<Int, String>, Record>()
            for ((key, history) in byProblem) {
                val round = rounds[key.first]?.distinct()?.singleOrNull() ?: continue
                if (round.phase != "FINISHED") continue
                val start = round.startTimeSeconds
                val length = round.durationSeconds
                val finish = if (start == null && length == null) null else {
                    if (start == null || length == null || start <= 0 || length <= 0 || length > checkedAt - start) continue
                    start + length
                }

                val verified = history.filter { entry ->
                    val at = entry.creationTimeSeconds
                    val timing = when {
                        finish == null -> true
                        entry.author?.participantType == "CONTESTANT" -> at >= requireNotNull(start) && at < finish
                        entry.author?.participantType == "PRACTICE" || entry.author?.participantType == "VIRTUAL" ->
                            at >= finish
                        else -> true
                    }
                    entry.id > 0 && entry.id !in conflicting && at in 1..checkedAt && timing &&
                        entry.contestId == round.id && entry.problem.contestId == round.id &&
                        entry.author.isIndividualAttemptBy(owner) && entry.testset == "TESTS" &&
                        (entry.verdict == "OK" || entry.verdict in finalReviewFailures)
                }
                val acceptance = verified.filter { it.verdict == "OK" }.minWithOrNull(order)
                // Any verified acceptance proves a solve. Opening a retry requires reliable
                // negative evidence and no unresolved submission that could be an acceptance.
                if (acceptance == null &&
                    (verified.isEmpty() || verified.size != history.size || round.id in missingIndex)
                ) continue
                val problem = verified.firstOrNull { !it.problem.name.isNullOrBlank() }?.problem ?: continue
                val failures = if (acceptance == null) verified.associate { it.id to it.creationTimeSeconds } else emptyMap()
                records[key] = Record(problem, round.name?.takeIf { it.isNotBlank() } ?: "#${round.id}", acceptance, failures)
            }
            return PracticeEvidence(owner, checkedAt, records)
        }
    }
}
