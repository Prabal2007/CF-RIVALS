package com.example.cfrivals.Models

/** Rolling, illustrative practice data for real, linkable Codeforces problems. */
internal fun topicDemo(cutoff: Long, rival: Boolean = false): TopicHistory {
    val handle = if (rival) "Lin" else "Ada"
    val solo = SubmissionParty("PRACTICE", listOf(PartyMember(handle)), null)
    val events = mutableListOf<Submission>()
    fun practice(problem: Problem, daysAgo: Int, solvedAfter: Int?) {
        fun submit(age: Int, verdict: String) {
            events.add(
                Submission(
                    events.size + 1L, verdict, problem, solo, cutoff - age * 86_400L,
                    "TESTS", problem.contestId
                )
            )
        }
        submit(daysAgo, "WRONG_ANSWER")
        if (solvedAfter != null) submit(daysAgo - solvedAfter, "OK")
    }

    practice(Problem(279, "B", "Books", 1400, listOf("binary search", "two pointers")), 19, 3)
    practice(Problem(706, "B", "Interesting drink", 1100, listOf("binary search", "sortings")),
        12, if (rival) 2 else null)
    practice(Problem(230, "B", "T-primes", 1300, listOf("math", "number theory")), 3, 1)
    practice(Problem(4, "C", "Registration System", 1300, listOf("hashing", "implementation")), 17, 9)
    practice(Problem(50, "A", "Domino piling", null, listOf("math", "greedy")), 10, 1)
    practice(Problem(474, "B", "Worms", 1200, listOf("binary search")), 38, 4)
    practice(Problem(492, "B", "Vanya and Lanterns", 1200, listOf("binary search", "sortings")), 46, 2)
    practice(Problem(4, "A", "Watermelon", 800, listOf("math")), 51, null)
    val contests = events.map { it.problem.contestId }.distinct().map { Contest(it, "FINISHED") }
    return TopicHistory.from(handle, events, contests, cutoff)
}
