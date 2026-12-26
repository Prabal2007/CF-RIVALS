package com.example.cfrivals.Models

/** Both tabs use the same verified solves. Counts are lower bounds when evidence is uncertain. */
internal data class PairedSolves(
    val mySolved: Int,
    val rivalSolved: Int,
    val catchUp: List<Problem>,
    val myCountUncertain: Boolean = false,
    val rivalCountUncertain: Boolean = false,
    val excluded: Boolean = false
) {
    val uncertain get() = myCountUncertain || rivalCountUncertain

    companion object {
        fun from(
            owner: String, rival: String, mine: List<Submission>, theirs: List<Submission>,
            contests: List<Contest>, checkedAt: Long
        ): PairedSolves {
            val me = owner.trim()
            val other = rival.trim()
            if (me.isEmpty() || other.isEmpty() || me.equals(other, true) || checkedAt <= 0) {
                return PairedSolves(0, 0, emptyList(), myCountUncertain = true, rivalCountUncertain = true)
            }
            val rounds = contests.roundsById()
            val left = IndividualHistory(me, mine, rounds, checkedAt)
            val right = IndividualHistory(other, theirs, rounds, checkedAt)
            return PairedSolves(
                left.solved.size, right.solved.size,
                right.solved.filterKeys { left.canSuggest(it) }.values.toList(),
                myCountUncertain = left.uncertain,
                rivalCountUncertain = right.uncertain,
                excluded = left.excluded || right.excluded
            )
        }
    }
}

internal fun List<Contest>.roundsById() = groupBy { it.id }.mapValues { it.value.distinct().singleOrNull() }

private typealias ProblemKey = Pair<Int, String>

private val unfinishedPhases = setOf("BEFORE", "CODING", "PENDING_SYSTEM_TEST", "SYSTEM_TEST")

internal class IndividualHistory(
    handle: String, history: List<Submission>, rounds: Map<Int, Contest?>, checkedAt: Long
) {
    val solved = linkedMapOf<ProblemKey, Problem>()
    private val retries = linkedMapOf<ProblemKey, Problem>()
    private val unresolved = mutableSetOf<ProblemKey>()
    private val missingIndex = mutableSetOf<Int>()
    private var missingRound = false
    var excluded = false
        private set

    val uncertain get() = missingRound || missingIndex.isNotEmpty() || unresolved.any { it !in solved }

    fun canSuggest(key: ProblemKey) =
        !missingRound && key.first !in missingIndex && key !in unresolved && key !in solved

    fun unfinished() = retries.filterKeys(::canSuggest).values.toList()

    init {
        val candidates = mutableListOf<Submission>()
        for (entry in history) {
            val party = entry.author
            val problem: Problem? = entry.problem
            // A team acceptance must neither count for a rival nor hide a personal retry.
            if (party?.teamId != null || (party?.members?.size ?: 0) > 1 ||
                !problem?.problemsetName.isNullOrBlank()
            ) {
                excluded = true
                continue
            }
            val ids = listOfNotNull(problem?.contestId, entry.contestId).filter { it > 0 }.distinct()
            if (ids.isEmpty()) {
                missingRound = true
                continue
            }
            // Unknown IDs may be absent from the regular catalog. A numeric cutoff
            // cannot prove a contest's kind or that the student's result is final.
            if (ids.all { rounds[it]?.phase in unfinishedPhases }) {
                excluded = true
                continue
            }
            val index = problem?.index
            if (problem == null || index.isNullOrBlank() || !index.all { it.isLetterOrDigit() }) {
                missingIndex.addAll(ids)
                continue
            }
            // A mismatched contest ID makes both possible keys unsafe. No other rounds are affected.
            if (ids.size != 1 || problem.contestId != entry.contestId) {
                for (id in ids) unresolved.add(id to index.uppercase())
                continue
            }
            candidates.add(entry)
        }

        // Reuse the same ownership, time, TESTS and final-verdict checks as saved practice.
        val evidence = PracticeEvidence.from(handle, candidates, rounds.values.filterNotNull(), checkedAt)
        for (entry in candidates) {
            val problem = entry.problem
            val key = problem.contestId to problem.index.uppercase()
            val record = evidence.record(handle, problem.contestId, problem.index)
            if (record == null) {
                unresolved.add(key)
            } else if (record.acceptance == null) {
                retries.putIfAbsent(key, record.problem)
            } else if (entry.verdict == "OK") {
                // Preserve the rival's history order and keep a single display row per problem.
                solved.putIfAbsent(key, record.problem)
            }
        }
    }
}
