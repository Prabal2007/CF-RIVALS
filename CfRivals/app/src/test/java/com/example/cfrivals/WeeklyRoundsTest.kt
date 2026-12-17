package com.example.cfrivals

import com.example.cfrivals.Models.*
import org.junit.Assert.*
import org.junit.Test

class WeeklyRoundsTest {
    private val monday = WeeklyProgress.monday(1_797_451_200)
    private val next = monday + WeeklyProgress.WEEK
    private val student = SubmissionParty("CONTESTANT", listOf(PartyMember("Ada")), null)

    private fun round(id: Int, start: Long) =
        ReviewedRound(id, "Same title", start, start + 7200, emptyList(), true)

    @Test fun usesUtcStartEvenIfTheContestEndsNextWeek() {
        val review = ContestReview(listOf(
            round(1, monday - 1), round(2, monday), round(3, next - 1), round(4, next), round(5, monday)
        ), false)
        assertEquals(listOf(3, 5, 2), review.roundsStartingIn(monday).map { it.id })
        assertEquals(listOf(4), review.roundsStartingIn(next).map { it.id })
        assertTrue(review.roundsStartingIn(next + WeeklyProgress.WEEK).isEmpty())
    }

    @Test fun selectionStaysBoundToTheExactRoundAcrossChanges() {
        val selected = WeekRound(monday, 4)
        val earlier = round(1, monday)
        val chosen = round(4, monday + 1)
        fun pin(vararg rounds: ReviewedRound) = selected.findIn(ContestReview(rounds.toList(), true))
        assertEquals(chosen, pin(earlier, chosen))
        assertNull(pin(earlier))
        assertNull(pin(earlier, round(4, next)))
        assertNull(pin(chosen, chosen))
    }

    @Test fun aLaterUpsolveMovesTheRetryOutOfOpenWorkWithoutMovingTheRound() {
        val contest = Contest(4, "FINISHED", "Demo", monday + 100, 500)
        val task = Problem(4, "C", "Registration System", 1300)
        val first = Submission(10, "WRONG_ANSWER", task, student, monday + 200, "TESTS", 4)
        val accepted = first.copy(id = 11, creationTimeSeconds = next + 10, verdict = "OK",
            author = student.copy(participantType = "PRACTICE"))
        fun review(vararg events: Submission) =
            ContestReview.from("Ada", events.toList(), listOf(contest), next + 100)
        val selected = WeekRound(monday, 4)
        val initial = requireNotNull(selected.findIn(review(first)))
        val local = mutableMapOf<String, String>()
        val queue = RetryQueue(PracticeProfile("Ada"), { local[it] }, { key, value -> local[key] = value }, { monday + 800 })
        assertTrue(queue.save(initial, initial.problems.single(), monday + 700))
        assertFalse(queue.save(initial, initial.problems.single(), monday + 700))

        val refreshed = review(first, accepted)
        assertTrue(refreshed.roundsStartingIn(next).isEmpty())
        val owner = requireNotNull(selected.findIn(refreshed))
        assertEquals(ReviewOutcome.LATER, owner.problems.single().outcome)
        queue.reconcile(refreshed, next + 100)
        val saved = queue.read().single()
        assertEquals(RetryChange.SOLVED, saved.change)
        assertEquals(accepted.id, saved.acceptedSubmissionId)
        assertEquals(ReviewOutcome.LATER, saved.outcome)
    }

    @Test fun aPracticeOnlyEntryAndAnotherPersonsContestCannotOfferAnOwnerReview() {
        val demo = contestDemo(next)
        val entry = demo.rounds.first { it.id == 4 }
        val task = entry.problems.first().events.first()
        val contest = Contest(4, "FINISHED", entry.name, entry.start, entry.end - entry.start)
        val other = task.copy(id = 800, author = student.copy(members = listOf(PartyMember("Lin"))))
        val practice = task.copy(id = 801, author = student.copy(participantType = "PRACTICE"),
            creationTimeSeconds = entry.end + 1)
        val review = ContestReview.from("Ada", listOf(other, practice), listOf(contest), next)
        assertTrue(review.roundsStartingIn(WeeklyProgress.monday(entry.start)).isEmpty())
    }
}
