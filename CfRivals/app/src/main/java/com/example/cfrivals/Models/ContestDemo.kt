package com.example.cfrivals.Models

/** Illustrative submission times and ratings for real, linkable Codeforces problems. */
internal fun contestDemo(now: Long): ContestReview {
    val day = WeeklyProgress.DAY
    val start = WeeklyProgress.monday(now) - 14 * day + 12 * 3600L
    val earlier = start - 7 * day
    val rounds = listOf(
        Contest(4, "FINISHED", "Practice round 4", start, 7200),
        Contest(1, "FINISHED", "Practice round 1", earlier, 7200)
    )
    val contestant = SubmissionParty("CONTESTANT", listOf(PartyMember("demo")), null)
    val practice = contestant.copy(participantType = "PRACTICE")
    val a = Problem(4, "A", "Watermelon", 800)
    val b = Problem(4, "B", "Before an Exam", 1200)
    val c = Problem(4, "C", "Registration System", 1300)
    val d = Problem(4, "D", "Mysterious Present", 1700)
    val theatre = Problem(1, "A", "Theatre Square", 1000)
    val events = listOf(
        Submission(1, "OK", theatre, contestant, earlier + 300, "PRETESTS", 1),
        Submission(2, "OK", a, contestant, start + 600, "TESTS", 4),
        Submission(3, "WRONG_ANSWER", b, contestant, start + 1200, "TESTS", 4),
        Submission(4, "TIME_LIMIT_EXCEEDED", c, contestant, start + 2800, "TESTS", 4),
        Submission(5, "WRONG_ANSWER", d, contestant, start + 5400, "TESTS", 4),
        Submission(6, "OK", b, practice, start + day, "TESTS", 4),
        Submission(7, "WRONG_ANSWER", c, practice, start + 2 * day, "TESTS", 4),
        Submission(8, "OK", d, practice, start + 9 * day, "TESTS", 4)
    )
    return ContestReview.from("demo", events, rounds, now)
}
