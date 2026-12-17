package com.example.cfrivals

import com.example.cfrivals.Models.*
import org.junit.Assert.*
import org.junit.Test

class SharedContestTest {
    private val start = 1_700_000_000L
    private val day = 86_400L
    private val end = start + 7200
    private val now = end + 10 * day
    private val round = Contest(269, "FINISHED", "Round", start, end - start)
    private val ada = SubmissionParty("CONTESTANT", listOf(PartyMember("Ada")), null)
    private val lin = SubmissionParty("CONTESTANT", listOf(PartyMember("Lin")), null)
    private val failure = Submission(1, "WRONG_ANSWER", Problem(269, "A", "Alpha", 1200), ada, start, "TESTS", 269)
    private val accepted = failure.copy(id = 2, verdict = "OK", creationTimeSeconds = start + 550)
    private val peer = failure.copy(id = 3, author = lin)
    private val rating = RatingEvent(269, "Round", 10, 1300, 1310, start, false)
    private val standings = RatingScreen(
        RatingLoad("ADA", listOf(rating)), RatingLoad("LIN", listOf(rating.copy(rank = 12)))
    )

    private fun review(handle: String, vararg events: Submission, at: Long = now) =
        ContestReview.from(handle, events.toList(), listOf(round), at)

    private fun match(
        mine: ContestReview = review("Ada", failure, accepted),
        other: ContestReview = review("Lin", peer),
        ratings: RatingScreen = standings
    ) = SharedContests.match("Ada", "Lin", mine, other, ratings)

    @Test fun demoComparesOnlyTheCommonRoundAndKeepsDayNineOutsideTheSevenDayList() {
        val mine = contestDemo(now)
        val shared = SharedContests.match("demo", "Lin", mine, contestRivalDemo(now), contestRatingDemo(mine)).single()
        assertEquals(4, shared.owner.round.id)
        assertEquals(125, shared.owner.rating.rank)
        assertEquals(-12, shared.owner.rating.delta)
        assertEquals(47, shared.rival.rating.rank)
        assertEquals(36, shared.rival.rating.delta)
        assertEquals(600L, shared.owner.firstSeconds)
        assertEquals(300L, shared.rival.firstSeconds)
        assertEquals(listOf("A"), shared.owner.solved.map { it.problem.index })
        assertEquals(listOf("A", "C"), shared.rival.solved.map { it.problem.index })
        assertEquals(listOf("B", "C", "D"), shared.owner.round.outstanding.map { it.problem.index })
        assertEquals(listOf("B"), shared.owner.upsolved.map { it.problem.index })
        assertEquals(listOf("B"), shared.rival.upsolved.map { it.problem.index })
        val late = shared.owner.round.outstanding.single { it.problem.index == "D" }
        assertEquals(ReviewOutcome.LATER, late.outcome)
        assertEquals(false, late.withinSevenDays)
    }

    @Test fun missingStaleForeignOrConflictingOfficialResultsCannotStandInForRank() {
        val load = requireNotNull(standings.rival)
        for (invalid in listOf(
            null, load.copy(handle = "Other"), load.copy(events = emptyList()), load.copy(events = null),
            load.copy(failed = true), load.copy(loading = true), load.copy(events = listOf(rating.copy(rank = 0))),
            load.copy(events = listOf(rating.copy(contestId = 270))),
            load.copy(events = listOf(rating.copy(dateSeconds = start + 1))),
            load.copy(events = listOf(rating.copy(updateDate = true))),
            load.copy(events = listOf(rating, rating.copy(rank = 15)))
        )) assertTrue(match(ratings = standings.copy(rival = invalid)).isEmpty())
        val mine = review("Ada", failure)
        assertTrue(SharedContests.match("Ada", "ada", mine, mine, RatingScreen(standings.owner, standings.owner)).isEmpty())
        assertTrue(match(other = mine).isEmpty())
    }

    @Test fun requireIndividualOfficialAttemptsAndIdenticalRoundBoundaries() {
        for (party in listOf(
            lin.copy(participantType = "VIRTUAL"), lin.copy(participantType = "PRACTICE"),
            lin.copy(participantType = "OUT_OF_COMPETITION"), lin.copy(teamId = 15),
            lin.copy(members = listOf(PartyMember("Lin"), PartyMember("Bob")))
        )) assertTrue(match(other = review("Lin", peer.copy(author = party))).isEmpty())
        for (contest in listOf(
            round.copy(phase = "CODING"), round.copy(durationSeconds = 7201),
            round.copy(startTimeSeconds = start - 1), round.copy(id = 270)
        )) {
            val entry = peer.copy(contestId = contest.id, problem = peer.problem.copy(contestId = contest.id))
            val other = ContestReview.from("Lin", listOf(entry), listOf(contest), now)
            assertTrue(match(other = other).isEmpty())
        }
        assertTrue(match(other = review("Lin", peer.copy(creationTimeSeconds = end))).isEmpty())
    }

    @Test fun identicalDuplicatesAndSimultaneousEventsHaveOneCountPerProblem() {
        val second = accepted.copy(id = 4, problem = accepted.problem.copy(index = "B"))
        val mine = review("Ada", second, accepted, second, failure, accepted)
        val shared = match(mine).single()
        assertEquals(listOf("A", "B"), shared.owner.solved.map { it.problem.index })
        assertEquals(550L, shared.owner.firstSeconds)
        assertNull(shared.rival.firstSeconds)
        assertTrue(shared.rival.solved.isEmpty())
        assertEquals(0L, match(review("Ada", accepted.copy(creationTimeSeconds = start))).single().owner.firstSeconds)
    }

    @Test fun onlyAnEarlierFailedPretestCanBeResolvedByAConfirmedSolveOnThatTask() {
        val pretest = failure.copy(testset = "PRETESTS", verdict = "TIME_LIMIT_EXCEEDED")
        assertTrue(match(review("Ada", pretest)).isEmpty())
        assertEquals(550L, match(review("Ada", accepted, pretest)).single().owner.firstSeconds)
        val simultaneous = pretest.copy(creationTimeSeconds = accepted.creationTimeSeconds)
        assertEquals(550L, match(review("Ada", simultaneous, accepted)).single().owner.firstSeconds)
        for (ambiguous in listOf(
            simultaneous.copy(id = 3), pretest.copy(verdict = "OK"), pretest.copy(verdict = "TESTING"),
            pretest.copy(testset = "TESTS1"), failure.copy(verdict = null), failure.copy(verdict = "PARTIAL"),
            pretest.copy(problem = pretest.problem.copy(index = "B"))
        )) assertTrue(match(review("Ada", accepted, ambiguous)).isEmpty())
    }

    @Test fun conflictingDuplicateCannotClaimASolveOrCreateOrReopenAnOwnerRetry() {
        val original = review("Ada", failure).rounds.single()
        val store = mutableMapOf<String, String>()
        val queue = RetryQueue(PracticeProfile("Ada"), { store[it] }, { key, json -> store[key] = json })
        assertTrue(queue.save(original, original.problems.single(), now))
        queue.reconcile(review("Ada", failure, accepted), now + 1)
        val solved = queue.read().single()
        assertEquals(ReviewOutcome.IN_ROUND, solved.outcome)
        val bad = accepted.copy(verdict = "TIME_LIMIT_EXCEEDED")
        for (conflict in listOf(review("Ada", bad, accepted), review("Ada", accepted, bad))) {
            val disputed = conflict.rounds.single()
            assertEquals(ReviewOutcome.UNCERTAIN, disputed.problems.single().outcome)
            assertTrue(match(conflict).isEmpty())
            assertFalse(queue.save(disputed, disputed.problems.single(), now + 2))
            store["v1/handle/ada"] = com.google.gson.Gson().toJson(listOf(solved))
            queue.reconcile(conflict, now + 2)
            assertEquals(solved.copy(uncertain = true, lastRefreshAt = now + 2, change = RetryChange.UNCONFIRMED), queue.read().single())
        }
        val rivalRound = review("Lin", peer).rounds.single()
        assertFalse(queue.save(rivalRound, rivalRound.problems.single(), now + 3))
    }

    @Test fun outstandingAtFinishAllowsPendingOrUncertainPracticeButCountsOnlyTimelyAcceptances() {
        val practice = accepted.copy(author = ada.copy(participantType = "PRACTICE"), creationTimeSeconds = end)
        val early = match(review("Ada", failure, at = end + day), review("Lin", peer, at = end + day)).single()
        assertFalse(early.owner.round.followUpComplete)
        assertNull(early.owner.round.outstanding.single().withinSevenDays)
        val disputed = match(review("Ada", failure, practice.copy(verdict = "TESTING"))).single()
        assertTrue(disputed.owner.upsolved.isEmpty())
        assertEquals(ReviewOutcome.UNCERTAIN, disputed.owner.round.outstanding.single().outcome)
        for (delay in listOf(0L, 7 * day - 1, 7 * day, 9 * day)) {
            val result = match(review("Ada", failure, practice.copy(creationTimeSeconds = end + delay))).single()
            assertEquals(delay < 7 * day, result.owner.upsolved.isNotEmpty())
            assertTrue(result.owner.solved.isEmpty())
        }
    }

    @Test fun unrelatedCoverageGapsDoNotHideVerifiedRoundsAndMatchesAreNewestFirst() {
        val older = round.copy(id = 101, startTimeSeconds = start - day)
        fun both(handle: String, entry: Submission): ContestReview {
            val earlier = entry.copy(id = 77, creationTimeSeconds = start - day,
                contestId = older.id, problem = entry.problem.copy(contestId = older.id))
            val reviewed = ContestReview.from(handle, listOf(earlier, entry), listOf(older, round), now)
            return ContestReview(reviewed.rounds.reversed(), incomplete = true)
        }
        val events = listOf(rating.copy(contestId = older.id, dateSeconds = start - day), rating)
        val series = RatingScreen(RatingLoad("Ada", events), RatingLoad("Lin", events))
        val shared = match(both("Ada", failure), both("Lin", peer), series)
        assertEquals(listOf(269, 101), shared.map { it.owner.round.id })
    }
}
