package com.example.cfrivals.Models

/** Keep the demo owner's evidence under the same identity as its device-local retries. */
internal fun contestDemo(now: Long): ContestReview = demoReview(now, rival = false)

internal fun contestRivalDemo(now: Long): ContestReview = demoReview(now, rival = true)

/** Illustrative submission times and ratings for real, linkable Codeforces problems. */
private fun demoReview(now: Long, rival: Boolean): ContestReview {
    val day = WeeklyProgress.DAY
    val start = WeeklyProgress.monday(now) - 14 * day + 12 * 3600L
    val earlier = start - 7 * day
    val rounds = listOf(
        Contest(4, "FINISHED", "Practice round 4", start, 7200),
        Contest(1, "FINISHED", "Practice round 1", earlier, 7200)
    )
    val handle = if (rival) "Lin" else "demo"
    val contestant = SubmissionParty("CONTESTANT", listOf(PartyMember(handle)), null)
    val practice = contestant.copy(participantType = "PRACTICE")
    val a = Problem(4, "A", "Watermelon", 800)
    val b = Problem(4, "B", "Before an Exam", 1200)
    val c = Problem(4, "C", "Registration System", 1300, listOf("hashing", "implementation"))
    val d = Problem(4, "D", "Mysterious Present", 1700, listOf("dp", "sortings"))
    val theatre = Problem(1, "A", "Theatre Square", 1000)
    val events = if (rival) listOf(
        Submission(9, "OK", a, contestant, start + 300, "TESTS", 4),
        Submission(10, "WRONG_ANSWER", b, contestant, start + 900, "TESTS", 4),
        Submission(11, "OK", c, contestant, start + 1800, "TESTS", 4),
        Submission(12, "TIME_LIMIT_EXCEEDED", d, contestant, start + 4800, "TESTS", 4),
        Submission(13, "OK", b, practice, start + 2 * day, "TESTS", 4),
        Submission(14, "OK", a, practice, start + 8 * day, "TESTS", 4)
    ) else listOf(
        Submission(1, "OK", theatre, contestant, earlier + 300, "PRETESTS", 1),
        Submission(2, "OK", a, contestant, start + 600, "TESTS", 4),
        Submission(3, "WRONG_ANSWER", b, contestant, start + 1200, "TESTS", 4),
        Submission(4, "TIME_LIMIT_EXCEEDED", c, contestant, start + 2800, "TESTS", 4),
        Submission(5, "WRONG_ANSWER", d, contestant, start + 5400, "TESTS", 4),
        Submission(6, "OK", b, practice, start + day, "TESTS", 4),
        Submission(7, "WRONG_ANSWER", c, practice, start + 2 * day, "TESTS", 4),
        Submission(8, "OK", d, practice, start + 9 * day, "TESTS", 4)
    )
    return ContestReview.from(handle, events, rounds, now)
}

/** Standings for the shared demo round only. The Rating tab has its own sample history. */
internal fun contestRatingDemo(review: ContestReview): RatingScreen {
    val round = review.rounds.firstOrNull { it.id == 4 }
    fun result(handle: String, rank: Int, before: Int, after: Int) = RatingLoad(
        handle,
        listOfNotNull(round?.let {
            RatingEvent(it.id, it.name, rank, before, after, it.start, updateDate = false)
        })
    )
    return RatingScreen(result("demo", 125, 1350, 1338), result("Lin", 47, 1320, 1356))
}
