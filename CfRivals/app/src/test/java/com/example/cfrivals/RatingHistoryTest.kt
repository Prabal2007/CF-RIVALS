package com.example.cfrivals

import com.example.cfrivals.Models.Contest
import com.example.cfrivals.Models.RatingChange
import com.example.cfrivals.Models.RatingEvent
import com.example.cfrivals.Models.RatingHistory
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class RatingHistoryTest {
    private val sunday = 1_704_067_200L - 60 // 31 Dec 2023, 23:59 UTC
    private val tuesday = sunday + 2 * 86_400
    private val round = Contest(1, "FINISHED", "One", sunday, 7200)
    private val first = RatingChange(1, "One", "Ada", 12, tuesday, 0, 1502)
    private fun read(vararg changes: RatingChange) =
        RatingHistory.from("ada", changes.toList(), listOf(round), tuesday)

    @Test fun plotsTheContestStartEvenAcrossMidnightAndLabelsMissingStartTimes() {
        val earlyUpdate = first.copy(contestId = 2, contestName = "Two",
            ratingUpdateTimeSeconds = sunday + 86_400, oldRating = 1502, newRating = 1470)
        val events = read(earlyUpdate, first, first)
        assertEquals(listOf(
            RatingEvent(1, "One", 12, 0, 1502, sunday, false),
            RatingEvent(2, "Two", 12, 1502, 1470, sunday + 86_400, true)
        ), events)
        assertEquals(listOf(1502, -32), events.map { it.delta })
        assertEquals("One", read(first.copy(contestName = null)).single().contestName)
    }

    @Test fun keepsDistinctSimultaneousRoundsAndTheOfficialFlatRating() {
        val flat = RatingChange(324, "ABBYY Cup 3.0 - Finals", "Fefer_Ivan", 12,
            1_374_050_400L, 2217, 2217)
        val tied = flat.copy(contestId = 325, contestName = "Other")
        val events = RatingHistory.from("Fefer_Ivan", listOf(tied, flat), emptyList(), tuesday)
        assertEquals(listOf(324, 325), events.map { it.contestId })
        assertEquals(0, events.first().delta)
        assertTrue(events.all { it.updateDate })
    }

    @Test fun missingNumbersFromJsonDoNotBecomeZeroAndContradictionsFailTheWholeHistory() {
        val missingOld = Gson().fromJson(
            """{"handle":"Ada","contestId":2,"contestName":"Two","rank":7,
                "ratingUpdateTimeSeconds":1704067200,"newRating":1500}""",
            RatingChange::class.java
        )
        assertNull(missingOld.oldRating)
        for (invalid in listOf(
            missingOld, first.copy(newRating = null), first.copy(handle = "Lin"),
            first.copy(contestId = null), first.copy(rank = 0), first.copy(rank = null),
            first.copy(ratingUpdateTimeSeconds = tuesday + 1),
            first.copy(ratingUpdateTimeSeconds = null), first.copy(newRating = 1503),
            first.copy(contestId = 3, contestName = " "),
            first.copy(oldRating = Int.MIN_VALUE, newRating = Int.MAX_VALUE)
        )) {
            assertThrows(IllegalArgumentException::class.java) { read(first, invalid) }
        }
    }

    @Test fun aLongReverseOrderedHistoryHasOneSortedPointPerRound() {
        val changes = (1200 downTo 1).map { id ->
            first.copy(contestId = id, ratingUpdateTimeSeconds = sunday + id)
        }
        val events = RatingHistory.from("Ada", changes, emptyList(), tuesday)
        assertEquals((1..1200).toList(), events.map { it.contestId })
    }
}
