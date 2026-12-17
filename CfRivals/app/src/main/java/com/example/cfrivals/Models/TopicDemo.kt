package com.example.cfrivals.Models

/** Use the same submission IDs for each example shown in both Contests and Topics. */
internal class DemoPractice(cutoff: Long, rival: Boolean = false) {
    val review = if (rival) contestRivalDemo(cutoff) else contestDemo(cutoff)
    val topics: TopicHistory
    val practice: PracticeEvidence?
    val levels: LevelHistory

    init {
        val handle = if (rival) "Lin" else "demo"
        val personal = practiceEvents(cutoff, handle, rival)
        val rounds = review.rounds.map { Contest(it.id, "FINISHED", it.name, it.start, it.end - it.start) }
        val ids = personal.map { it.problem.contestId } + LevelCatalog.problems.map { it.contestId }
        val contests = rounds + (ids.toSet() - rounds.map { it.id }.toSet()).map {
            Contest(it, "FINISHED", "Practice round $it", cutoff - 90 * WeeklyProgress.DAY, 7200)
        }
        val recorded = review.rounds.flatMap { it.problems }.flatMap { it.events }
        val selected = recorded.mapNotNull { event ->
            val tags = when (event.problem.contestId to event.problem.index) {
                4 to "C" -> listOf("hashing", "implementation")
                4 to "D" -> listOf("dp", "sortings")
                else -> return@mapNotNull null
            }
            event.copy(problem = event.problem.copy(tags = tags))
        }
        topics = TopicHistory.from(handle, personal + selected, contests, cutoff)
        levels = LevelHistory.from(handle, personal + recorded, contests, cutoff)
        practice = if (rival) null else PracticeEvidence.from(handle, personal + recorded, contests, cutoff)
    }
}

internal fun topicDemo(cutoff: Long, rival: Boolean = false) = DemoPractice(cutoff, rival).topics

private fun practiceEvents(cutoff: Long, handle: String, rival: Boolean): List<Submission> {
    val solo = SubmissionParty("PRACTICE", listOf(PartyMember(handle)), null)
    val events = mutableListOf<Submission>()
    // Reserve the low IDs for the contest sample and keep each student's IDs separate.
    val firstId = if (rival) 200L else 100L
    val monday = WeeklyProgress.monday(cutoff)
    fun ago(days: Int) = cutoff - days * WeeklyProgress.DAY
    fun practice(problem: Problem, attemptedAt: Long, solvedAt: Long?) {
        fun submit(at: Long, verdict: String) {
            events.add(
                Submission(firstId + events.size, verdict, problem, solo, at, "TESTS", problem.contestId)
            )
        }
        if (attemptedAt != solvedAt) submit(attemptedAt, "WRONG_ANSWER")
        if (solvedAt != null) submit(solvedAt, "OK")
    }

    practice(Problem(279, "B", "Books", 1400, listOf("binary search", "two pointers")), ago(19), ago(16))
    practice(Problem(706, "B", "Interesting drink", 1100, listOf("binary search", "sortings")),
        ago(12), if (rival) ago(10) else null)
    practice(Problem(230, "B", "T-primes", 1300, listOf("math", "number theory")), ago(3), maxOf(monday, ago(1)))
    val tiles = Problem(50, "A", "Domino piling", null, listOf("math", "greedy"))
    val solvedAt = monday - 3 * WeeklyProgress.WEEK
    if (rival) practice(tiles, solvedAt, solvedAt)
    else practice(tiles, monday - WeeklyProgress.WEEK, monday - WeeklyProgress.DAY)
    practice(Problem(474, "B", "Worms", 1200, listOf("binary search")), ago(38), ago(34))
    practice(Problem(492, "B", "Vanya and Lanterns", 1200, listOf("binary search", "sortings")), ago(46), ago(44))
    practice(Problem(617, "A", "Elephant", 800, listOf("math")), ago(51), null)
    if (!rival) practice(Problem(158, "B", "Taxi", 1100, listOf("greedy")), ago(17), ago(16))
    return events
}
