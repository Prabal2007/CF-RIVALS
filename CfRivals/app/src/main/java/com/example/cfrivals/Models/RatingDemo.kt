package com.example.cfrivals.Models

/** Synthetic rounds and standings. No Codeforces records or links are implied. */
internal fun ratingDemo(compare: Boolean): RatingScreen {
    val start = 1_765_116_000L // 7 December 2025, 14:00 UTC
    val week = 7 * 86_400L
    val ada = listOf(
        RatingEvent(4201, "Campus Open", 90, 1260, 1310, start, false),
        RatingEvent(4202, "Winter Sprint", 65, 1310, 1342, start + week, false),
        RatingEvent(4204, "Campus Cup", 185, 1342, 1317, start + 3 * week, false),
        RatingEvent(4205, "New Year Open", 123, 1317, 1317, start + 4 * week, false)
    )
    val lin = listOf(
        RatingEvent(4201, "Campus Open", 72, 1290, 1323, start, false),
        RatingEvent(4203, "Study Jam", 61, 1323, 1368, start + 2 * week, false),
        RatingEvent(4204, "Campus Cup", 149, 1368, 1350, start + 3 * week, false),
        RatingEvent(4205, "New Year Open", 55, 1350, 1388, start + 4 * week, false)
    )
    return RatingScreen(RatingLoad("Ada", ada), if (compare) RatingLoad("Lin", lin) else null)
}
