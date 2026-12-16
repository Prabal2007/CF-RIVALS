package com.example.cfrivals.Models

private const val FOLLOW_UP = 7 * 86_400L

enum class ReviewOutcome { IN_ROUND, LATER, OPEN, UNCERTAIN }

data class ReviewedProblem(
    val problem: Problem,
    val outcome: ReviewOutcome,
    val events: List<Submission>,
    val firstInRound: Submission?,
    val firstAfter: Submission?,
    val withinSevenDays: Boolean?,
    val outstandingAtFinish: Boolean
)

data class ReviewedRound(
    val id: Int,
    val name: String,
    val start: Long,
    val end: Long,
    val problems: List<ReviewedProblem>,
    val followUpComplete: Boolean
) {
    val outstanding = problems.filter { it.outstandingAtFinish }
}

data class ContestReview(val rounds: List<ReviewedRound>, val incomplete: Boolean) {
    companion object {
        fun from(handle: String, submissions: List<Submission>, contests: List<Contest>, now: Long): ContestReview {
            val byId = contests.associateBy { it.id }
            val rounds = mutableListOf<ReviewedRound>()
            var incomplete = submissions.any {
                it.author?.participantType.isNullOrBlank() || it.author?.members.isNullOrEmpty()
            }
            // Overlapping pages may repeat an ID. If the records disagree, do not
            // let arrival order decide whether the task is solved or safe to retry.
            val seen = mutableMapOf<Long, Submission>()
            val conflicting = mutableSetOf<Long>()
            for (submission in submissions) {
                val earlier = seen.putIfAbsent(submission.id, submission)
                if (earlier != null && earlier != submission) conflicting.add(submission.id)
            }
            for ((id, history) in submissions.groupBy { it.problem.contestId }) {
                if (history.none { it.isContestant(handle) }) continue
                val contest = byId[id]
                if (contest == null || contest.phase.isNullOrBlank()) {
                    incomplete = true
                    continue
                }
                if (contest.phase != "FINISHED") continue
                val start = contest.startTimeSeconds
                val length = contest.durationSeconds
                if (start == null || length == null || start <= 0 || length <= 0 || length > now - start) {
                    incomplete = true
                    continue
                }
                val end = start + length
                val problems = mutableListOf<ReviewedProblem>()
                for ((index, attempts) in history.groupBy { it.problem.index }) {
                    if (attempts.none { it.isContestant(handle) }) continue
                    if (index.isNullOrBlank()) {
                        incomplete = true
                        continue
                    }
                    val review = reviewProblem(handle, attempts, start, end, now, conflicting)
                    if (review == null) incomplete = true else problems.add(review)
                }
                if (problems.isEmpty()) continue
                rounds.add(
                    ReviewedRound(
                        id, contest.name?.takeIf { it.isNotBlank() } ?: "#$id", start, end,
                        problems.sortedBy { it.problem.index }, now - end >= FOLLOW_UP
                    )
                )
            }
            val newest = compareByDescending<ReviewedRound> { it.start }.thenByDescending { it.id }
            return ContestReview(rounds.sortedWith(newest), incomplete)
        }
    }
}

private fun Submission.isContestant(handle: String) =
    author?.participantType == "CONTESTANT" && author.isIndividualAttemptBy(handle)

internal val finalReviewFailures = setOf(
    "WRONG_ANSWER", "TIME_LIMIT_EXCEEDED", "MEMORY_LIMIT_EXCEEDED", "RUNTIME_ERROR",
    "COMPILATION_ERROR", "OUTPUT_LIMIT_EXCEEDED", "PRESENTATION_ERROR", "IDLENESS_LIMIT_EXCEEDED",
    "CHALLENGED"
)

private fun reviewProblem(
    handle: String,
    attempts: List<Submission>,
    start: Long,
    end: Long,
    now: Long,
    conflicting: Set<Long>
): ReviewedProblem? {
    val events = mutableListOf<Submission>()
    var firstInRound: Submission? = null
    var firstAfter: Submission? = null
    var uncertainFinish = false
    var uncertainPractice = false
    var uncertainWeek = false
    val order = compareBy<Submission> { it.creationTimeSeconds }.thenBy { it.id }
    for (raw in attempts.distinctBy { it.id }.sortedWith(order)) {
        val entry = if (raw.id in conflicting) raw.copy(verdict = null) else raw
        val at = entry.creationTimeSeconds
        val official = entry.isContestant(handle)
        val practice = entry.author?.participantType == "PRACTICE" && entry.author.isIndividualAttemptBy(handle)
        val inRound = official && at in start until end
        val after = practice && at in end..now
        val failed = entry.testset == "TESTS" && entry.verdict in finalReviewFailures
        if (entry.contestId != entry.problem.contestId || (!inRound && !after)) {
            // Other modes never establish a solve here. Conflicting acceptances still make a retry unsafe.
            if (official || entry.verdict == "OK" || (practice && !failed)) {
                if (official || (!practice && at < end)) uncertainFinish = true
                uncertainPractice = true
                if (at <= 0 || at - end < FOLLOW_UP) uncertainWeek = true
            }
            continue
        }

        events.add(entry)
        if (entry.testset == "TESTS" && entry.verdict == "OK") {
            if (inRound && firstInRound == null) firstInRound = entry
            if (after && firstAfter == null) firstAfter = entry
        } else if (!failed) {
            if (inRound) uncertainFinish = true else uncertainPractice = true
            if (after && at - end < FOLLOW_UP) uncertainWeek = true
        }
    }
    val attempt = events.firstOrNull { it.creationTimeSeconds < end } ?: return null
    val outstanding = firstInRound == null && !uncertainFinish
    val outcome = when {
        firstInRound != null -> ReviewOutcome.IN_ROUND
        uncertainFinish -> ReviewOutcome.UNCERTAIN
        firstAfter != null -> ReviewOutcome.LATER
        uncertainPractice -> ReviewOutcome.UNCERTAIN
        else -> ReviewOutcome.OPEN
    }
    // Keep the result at seven days independent of subsequent solves and unresolved later events.
    val withinSevenDays = when {
        !outstanding -> null
        firstAfter != null && firstAfter.creationTimeSeconds - end < FOLLOW_UP -> true
        now - end < FOLLOW_UP || uncertainWeek -> null
        else -> false
    }
    return ReviewedProblem(attempt.problem, outcome, events, firstInRound, firstAfter, withinSevenDays, outstanding)
}
