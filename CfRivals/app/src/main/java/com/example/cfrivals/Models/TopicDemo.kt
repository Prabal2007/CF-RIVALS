package com.example.cfrivals.Models

/** One history per demo student. Use the same first solves and retries on every tab. */
internal class DemoPractice(private val cutoff: Long, private val rival: Boolean = false) {
    private val handle = if (rival) "Lin" else "demo"
    val review = if (rival) contestRivalDemo(cutoff) else contestDemo(cutoff)
    private val history: List<Submission>
    private val contests: List<Contest>

    init {
        val personal = practiceEvents(cutoff, handle, rival)
        val rounds = review.rounds.map { Contest(it.id, "FINISHED", it.name, it.start, it.end - it.start) }
        val ids = personal.map { it.problem.contestId } + LevelCatalog.problems.map { it.contestId }
        contests = rounds + (ids.toSet() - rounds.map { it.id }.toSet()).map {
            Contest(it, "FINISHED", "Practice round $it", cutoff - 90 * WeeklyProgress.DAY, 7200)
        }
        val recorded = review.rounds.flatMap { it.problems }.flatMap { it.events }
        history = (personal + recorded).sortedByDescending { it.creationTimeSeconds }
    }

    val solo get() = SoloPractice.unfinished(handle, history, contests, cutoff)
    val weekly get() = WeeklyProgress.fromCatalog(handle, history, contests, cutoff)
    val topics get() = TopicHistory.from(handle, history.filterNot { it.problem.tags.isNullOrEmpty() }, contests, cutoff)
    val levels get() = LevelHistory.from(handle, history, contests, cutoff)
    val practice get() = if (rival) null else PracticeEvidence.from(handle, history, contests, cutoff)
}

internal fun topicDemo(cutoff: Long, rival: Boolean = false) = DemoPractice(cutoff, rival).topics

private fun practiceEvents(cutoff: Long, handle: String, rival: Boolean): List<Submission> {
    val solo = SubmissionParty("PRACTICE", listOf(PartyMember(handle)), null)
    val events = mutableListOf<Submission>()
    // Reserve the low IDs for the contest sample and keep each student's IDs separate.
    val firstId = if (rival) 200L else 100L
    val monday = WeeklyProgress.monday(cutoff)
    fun ago(days: Int) = cutoff - days * WeeklyProgress.DAY
    // Keep completed examples in the same UTC chart week even on Sunday.
    fun beforeMonday(days: Int) = monday - days * WeeklyProgress.DAY
    fun practice(problem: Problem, attemptedAt: Long, solvedAt: Long?) {
        fun submit(at: Long, verdict: String) {
            events.add(
                Submission(firstId + events.size, verdict, problem, solo, at, "TESTS", problem.contestId)
            )
        }
        if (attemptedAt != solvedAt) submit(attemptedAt, "WRONG_ANSWER")
        if (solvedAt != null) submit(solvedAt, "OK")
    }

    practice(Problem(279, "B", "Books", 1400, listOf("binary search", "two pointers")),
        beforeMonday(17), beforeMonday(14))
    practice(Problem(706, "B", "Interesting drink", 1100, listOf("binary search", "sortings")),
        beforeMonday(11), if (rival) beforeMonday(6) else null)
    practice(Problem(230, "B", "T-primes", 1300, listOf("math", "number theory")), ago(3), maxOf(monday, ago(1)))
    val tiles = Problem(50, "A", "Domino piling", null, listOf("math", "greedy"))
    val solvedAt = monday - 3 * WeeklyProgress.WEEK
    if (rival) practice(tiles, solvedAt, solvedAt)
    else practice(tiles, monday - WeeklyProgress.WEEK, monday - WeeklyProgress.DAY)
    practice(Problem(474, "B", "Worms", 1200, listOf("binary search")), beforeMonday(38), beforeMonday(34))
    practice(Problem(492, "B", "Vanya and Lanterns", 1200, listOf("binary search", "sortings")), ago(46), ago(44))
    practice(Problem(617, "A", "Elephant", 800, listOf("math")), ago(51), null)
    if (!rival) {
        practice(Problem(158, "B", "Taxi", 1100, listOf("greedy")), beforeMonday(15), beforeMonday(14))
        practice(Problem(71, "A", "Way Too Long Words", 800), beforeMonday(35), beforeMonday(35))
    }
    return events
}
