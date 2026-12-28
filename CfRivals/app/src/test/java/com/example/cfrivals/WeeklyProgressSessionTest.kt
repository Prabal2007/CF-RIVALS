package com.example.cfrivals

import com.example.cfrivals.Models.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class WeeklyProgressSessionTest {
    private val monday = 1_704_067_200L
    private val week = WeeklyProgress.WEEK
    private val pair = PracticeProfile("Ada", "Lin")
    private val start = monday - week
    private val rounds = listOf(Contest(4, "FINISHED", "Shared round", start, 7200), Contest(5, "CODING"))
    private val reads = mutableListOf<String>()
    private val reconciled = mutableListOf<String?>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private var state = ProgressLoad()
    private var now = monday
    private var catalogs = 0
    private var catalogRows = rounds
    private var respond: suspend (String) -> List<Submission> = { listOf(ac(it, monday)) }
    private val session = WeeklyProgressSession(
        scope = scope,
        history = { reads.add(it); respond(it) },
        catalog = { catalogs++; catalogRows },
        onOwner = { profile, _ -> reconciled.add(profile.handle) },
        onState = { state = it },
        clock = { now },
        worker = Dispatchers.Unconfined
    )

    private fun ac(handle: String, time: Long, letter: String = "A") = Submission(
        time, "OK", Problem(4, letter, "Problem $letter", 800),
        SubmissionParty("PRACTICE", listOf(PartyMember(handle)), null), time, "TESTS", 4
    )

    private fun official(handle: String, time: Long, letter: String) = ac(handle, time, letter).copy(
        author = SubmissionParty("CONTESTANT", listOf(PartyMember(handle)), null)
    )

    @After fun release() = scope.cancel()

    @Test fun bothChartsKeepOnlyTheRegularProblem() {
        val problem = ac("Ada", monday).problem.copy(problemsetName = "  ")
        respond = { handle ->
            val regular = ac(handle, monday).copy(problem = problem)
            val named = ac(handle, monday - 1).copy(
                problem = problem.copy(problemsetName = "special", rating = 2400)
            )
            if (handle == "Ada") listOf(named, regular)
            else listOf(regular, named.copy(verdict = "TESTING"))
        }
        session.load(pair)
        session.compare(pair, true)

        val page = WeeklyPage(state.snapshot!!.weekly, state.comparison.weekly!!, null)
        assertEquals(monday, page.weeks.last().start)
        assertEquals(setOf(DifficultyBand.BELOW_1200), page.bands)
        for (bars in listOf(page.weeks.map { it.owner }, page.weeks.map { it.rival!! })) {
            assertEquals(listOf(0, 0, 0, 1), bars.map { it.total })
            assertTrue(bars.none { it.uncertain })
            assertEquals(mapOf(DifficultyBand.BELOW_1200 to 1), bars.last().bands)
            assertEquals(listOf(problem), bars.last().problems)
        }
    }

    @Test fun endingPracticeDiscardsLateOwnerResultsBeforeTheyCanUpdateSavedRetries() {
        session.load(pair)
        session.compare(pair, true)
        val pending = CompletableDeferred<List<Submission>>()
        // Simulate an upstream reader returning a final page after cancellation.
        respond = { withContext(NonCancellable) { pending.await() } }
        session.load(pair, refresh = true)
        assertTrue(state.loading)
        session.clearSession()
        assertEquals(ProgressLoad(), state)

        respond = { emptyList() }
        session.load(PracticeProfile("Bo"))
        val next = state
        assertTrue(next.snapshot!!.weekly.weeks.isEmpty())
        pending.complete(listOf(ac("Ada", monday)))
        assertSame(next, state)
        assertEquals(listOf("Ada", "Bo"), reconciled)
        assertEquals(2, catalogs)
    }

    @Test fun clearingPracticeCancelsRivalAndRequiresFreshReadsEvenForTheSameHandle() {
        session.load(pair)
        session.compare(pair, true)
        val pending = CompletableDeferred<List<Submission>>()
        var stopped = false
        respond = { try { pending.await() } finally { stopped = true } }
        session.compare(pair, true, refresh = true)
        assertTrue(state.comparison.loading)
        session.clearSession()
        assertTrue(stopped)
        assertEquals(ProgressLoad(), state)
        respond = { emptyList() }
        session.load(pair)
        session.compare(pair, true)
        assertEquals(listOf("Ada", "Lin", "Lin", "Ada", "Lin"), reads)
        assertTrue(state.snapshot!!.weekly.weeks.isEmpty())
        assertTrue(state.comparison.weekly!!.weeks.isEmpty())
    }

    @Test fun ownerPracticeEvidenceSurvivesMissingTagsRivalSolvesAndAnInterruptedRefresh() {
        val attempt = ac("Ada", monday - 100).copy(verdict = "WRONG_ANSWER")
        respond = { if (it == "Ada") listOf(attempt) else listOf(ac(it, monday - 50)) }
        session.load(pair)
        val snapshot = requireNotNull(state.snapshot)
        val evidence = requireNotNull(snapshot.practice)
        assertTrue(snapshot.review.rounds.isEmpty())
        assertTrue(snapshot.topics.attempts.isEmpty())
        assertEquals(snapshot.checkedAt, evidence.checkedAt)
        assertTrue(evidence.canSave("Ada", attempt.problem))
        assertFalse(evidence.canSave("Lin", attempt.problem))
        session.compare(pair, true)
        assertSame(evidence, state.snapshot!!.practice)
        assertNull(evidence.firstAcceptance("Ada", attempt.problem))
        assertEquals(listOf("Ada", "Lin"), reads)
        assertEquals(1, catalogs)
        assertEquals(listOf("Ada"), reconciled)

        now += week
        respond = { throw IOException("interrupted second page") }
        session.load(pair, refresh = true)
        assertTrue(state.failed)
        assertSame(snapshot, state.snapshot)
        assertEquals(listOf("Ada"), reconciled)

        session.compare(pair, false)
        val accepted = ac("Ada", monday + 1)
        respond = { listOf(ac(it, now), accepted, attempt) }
        session.load(pair, refresh = true)
        val updated = requireNotNull(state.snapshot!!.practice)
        assertEquals(now, updated.checkedAt)
        assertFalse(updated.canSave("Ada", attempt.problem))
        assertEquals(accepted, updated.firstAcceptance("Ada", attempt.problem))
        assertEquals(listOf("Ada", "Ada"), reconciled)

        respond = { emptyList() }
        session.load(PracticeProfile("Lin"))
        assertNull(state.snapshot!!.practice!!.firstAcceptance("Ada", attempt.problem))
    }

    @Test fun demoSharesOpenContestProblemsAndKeepsPracticeOnlyRetriesPersonal() {
        val demo = PracticeProfile(demo = true)
        session.load(demo)
        val snapshot = requireNotNull(state.snapshot)
        val evidence = requireNotNull(snapshot.practice)
        val drink = snapshot.topics.attempts.single { it.problem.contestId == 706 }
        assertEquals(TopicOutcome.OPEN, drink.outcome)
        assertTrue(evidence.canSave("demo", drink.problem))
        assertFalse(evidence.canSave("Lin", drink.problem))
        assertFalse(snapshot.review.rounds.any { it.id == 706 })

        val round = snapshot.review.rounds.single { it.id == 4 }
        val registration = round.problems.single { it.problem.index == "C" }
        val sameTask = snapshot.topics.attempts.single { it.problem.contestId == 4 && it.problem.index == "C" }
        assertEquals(registration.events.minOf { it.creationTimeSeconds }, sameTask.firstAttempt)
        assertEquals(TopicOutcome.OPEN, sameTask.outcome)
        assertTrue(evidence.canSave("demo", sameTask.problem))
        assertFalse(snapshot.weekly.weeks.values.flatten().any { it.contestId == 4 && it.index == "C" })
        val present = snapshot.topics.attempts.single { it.problem.contestId == 4 && it.problem.index == "D" }
        assertEquals(TopicOutcome.LATE, present.outcome)
        assertEquals(present.firstSolve, evidence.firstAcceptance("demo", present.problem)?.creationTimeSeconds)

        session.compare(demo, true)
        assertSame(evidence, state.snapshot!!.practice)
        val rival = requireNotNull(state.comparison.topics)
        assertEquals(TopicOutcome.ON_TIME, rival.attempts.single { it.problem.contestId == 706 }.outcome)
        assertTrue(reads.isEmpty())
        assertEquals(0, catalogs)
    }

    @Test fun contestReviewUsesTheOwnersCutoffAndReusesTheSharedComparison() {
        respond = { handle ->
            if (handle == "Ada") listOf(official(handle, start + 100, "A"))
            else listOf(
                official(handle, start + 300, "A"),
                official(handle, start + 600, "B").copy(verdict = "WRONG_ANSWER"),
                official(handle, start + 900, "C").copy(verdict = "WRONG_ANSWER"),
                ac(handle, monday, "B"),
                ac(handle, monday + 1, "C")
            )
        }
        session.load(pair)
        val owner = state.snapshot!!.review
        assertNull(state.comparison.review)
        now += week
        session.compare(pair, true)
        val rival = requireNotNull(state.comparison.review)
        val round = rival.rounds.single()
        assertFalse(round.followUpComplete)
        assertEquals(listOf("A", "B", "C"), round.problems.map { it.problem.index })
        assertEquals(monday, round.problems[1].firstAfter!!.creationTimeSeconds)
        assertEquals(true, round.problems[1].withinSevenDays)
        val pending = round.problems[2]
        assertEquals(ReviewOutcome.OPEN, pending.outcome)
        assertEquals(1, pending.events.size)
        assertNull(pending.withinSevenDays)
        session.compare(pair, false)
        assertNull(state.comparison.review)
        session.compare(pair, true)
        assertSame(rival, state.comparison.review)
        assertSame(owner, state.snapshot!!.review)
        assertEquals(listOf("Ada", "Lin"), reads)
        assertEquals(1, catalogs)
        assertEquals(listOf("Ada"), reconciled)

        session.load(pair, refresh = true)
        val updated = state.comparison.review!!.rounds.single()
        assertTrue(updated.followUpComplete)
        assertEquals(ReviewOutcome.LATER, updated.problems[2].outcome)
        assertEquals(monday + 1, updated.problems[2].firstAfter!!.creationTimeSeconds)
        assertEquals(listOf("Ada", "Lin", "Ada", "Lin"), reads)
        assertEquals(2, catalogs)
        assertEquals(listOf("Ada", "Ada"), reconciled)
    }

    @Test fun changingRivalClearsTheRoundAndMissingCatalogEvidenceIsNotAnEmptyHistory() {
        respond = { listOf(official(it, start + 300, "A")) }
        session.load(pair)
        session.compare(pair, true)
        val owner = state.snapshot!!.review
        assertEquals(4, state.comparison.review!!.rounds.single().id)
        val other = pair.copy(rival = "Bo")
        session.load(other)
        assertNull(state.comparison.review)
        respond = {
            listOf(official(it, start + 300, "A").copy(contestId = 6, problem = Problem(6, "A", "A", 900)))
        }
        session.compare(other, true)
        assertTrue(state.comparison.review!!.rounds.isEmpty())
        assertTrue(state.comparison.review!!.incomplete)
        assertSame(owner, state.snapshot!!.review)
        respond = { emptyList() }
        session.compare(other, true, refresh = true)
        assertTrue(state.comparison.review!!.rounds.isEmpty())
        assertFalse(state.comparison.review!!.incomplete)
        assertEquals(listOf("Ada"), reconciled)
    }

    @Test fun topicsShareTheWeeklyReadsAndUseTheOwnersCutoffAcrossAWeekBoundary() {
        fun tagged(handle: String, time: Long, letter: String) = ac(handle, time, letter).copy(
            problem = Problem(4, letter, "Problem $letter", 800, tags = listOf("dp", "math"))
        )
        now = monday - 1
        respond = { handle ->
            listOf(
                tagged(handle, monday - week - 1, "A").copy(verdict = "WRONG_ANSWER"),
                tagged(handle, monday - 1, "A"),
                tagged(handle, monday - 2, "B").copy(verdict = "WRONG_ANSWER")
            )
        }
        session.load(pair)
        val owner = state.snapshot!!.topics
        assertEquals(2, owner.attempts.size)
        assertNull(state.comparison.topics)
        now = monday + week
        respond = { listOf(tagged(it, monday, "C"), tagged(it, monday - 1, "B")) }
        session.compare(pair, true)
        val rival = requireNotNull(state.comparison.topics)
        assertEquals("B", rival.attempts.single().problem.index)
        assertEquals(TopicOutcome.PENDING, rival.attempts.single().outcome)
        session.compare(pair, false)
        assertNull(state.comparison.topics)
        session.load(pair)
        session.compare(pair, true)
        assertSame(owner, state.snapshot!!.topics)
        assertSame(rival, state.comparison.topics)
        assertEquals(listOf("Ada", "Lin"), reads)
        assertEquals(1, catalogs)
        assertEquals(listOf("Ada"), reconciled)

        val changed = pair.copy(rival = "Bo")
        session.load(changed)
        assertNull(state.comparison.topics)
        respond = { emptyList() }
        session.compare(changed, true)
        assertTrue(state.comparison.topics!!.attempts.isEmpty())
        assertSame(owner, state.snapshot!!.topics)
        assertEquals(listOf("Ada", "Lin", "Bo"), reads)
        assertEquals(listOf("Ada"), reconciled)
    }

    @Test fun missingTagsLeaveWeeklySolvesUsableAndMarkTheAffectedTopicPeriod() {
        session.load(pair)
        session.compare(pair, true)
        assertFalse(state.failed)
        assertFalse(state.comparison.failed)
        assertEquals(1, state.snapshot!!.weekly.weeks.getValue(monday).size)
        assertEquals(1, state.comparison.weekly!!.weeks.getValue(monday).size)
        for (history in listOf(state.snapshot!!.topics, state.comparison.topics!!)) {
            assertTrue(history.attempts.isEmpty())
            assertEquals(listOf(monday), history.uncovered)
        }
        assertEquals(listOf("Ada"), reconciled)
    }

    @Test fun comparisonIsLazyCachedAndCutOffAtTheOwnerSnapshotEvenAcrossMonday() {
        now = monday - 1
        respond = { listOf(ac(it, monday - 1), ac(it, monday - week - 1)) }
        session.load(pair)
        assertEquals(listOf("Ada"), reads)
        now = monday
        respond = { listOf(ac(it, monday), ac(it, monday - 1, "B")) }
        session.compare(pair, true)
        val rival = requireNotNull(state.comparison.weekly)
        assertEquals(monday - week, rival.currentWeek)
        assertEquals(listOf("B"), rival.weeks.getValue(monday - week).map { it.index })
        assertEquals(monday - 2 * week, state.snapshot!!.weekly.firstWeek)
        session.load(pair)
        session.compare(pair, false)
        assertNull(state.comparison.weekly)
        session.compare(pair, true)
        assertSame(rival, state.comparison.weekly)
        assertEquals(listOf("Ada", "Lin"), reads)
        assertEquals(1, catalogs)
        assertEquals(listOf("Ada"), reconciled)
    }

    @Test fun emptyCatalogOffersRetryInsteadOfAnEmptyWeek() {
        catalogRows = emptyList()
        session.load(pair)
        assertTrue(state.failed)
        assertNull(state.snapshot)
        assertTrue(reconciled.isEmpty())

        catalogRows = rounds
        session.load(pair, refresh = true)
        assertFalse(state.failed)
        assertEquals(1, state.snapshot!!.weekly.weeks.getValue(monday).size)
        assertEquals(listOf("Ada"), reconciled)
    }

    @Test fun badCatalogKeepsBothChartsAndSkipsRetryUpdates() {
        val attempt = official("Ada", start + 100, "C").copy(verdict = "WRONG_ANSWER")
        val original = listOf(official("Ada", start + 50, "A"), attempt)
        respond = { if (it == "Ada") original else listOf(ac(it, monday)) }
        session.load(pair)
        session.compare(pair, true)
        val previous = state
        val finished = rounds.first()
        val live = finished.copy(phase = "CODING")
        now += 60
        respond = { if (it == "Ada") original + ac(it, now, "C") else listOf(ac(it, monday)) }
        for (invalid in listOf(emptyList(), listOf(live, finished), listOf(finished, live))) {
            catalogRows = invalid
            session.load(pair, refresh = true)
            assertTrue(state.failed)
            assertSame(previous.snapshot, state.snapshot)
            assertSame(previous.comparison.weekly, state.comparison.weekly)
            assertEquals(listOf("Ada"), reconciled)
        }
        assertEquals(1, reads.count { it == "Lin" })

        catalogRows = listOf(finished, finished)
        session.load(pair, refresh = true)
        assertFalse(state.failed)
        val updated = requireNotNull(state.snapshot)
        assertEquals(now, updated.checkedAt)
        assertEquals(listOf(attempt.problem), updated.weekly.weeks.getValue(monday))
        val task = updated.review.rounds.single().problems.single { it.problem == attempt.problem }
        assertEquals(ReviewOutcome.LATER, task.outcome)
        assertEquals(listOf("Ada", "Ada"), reconciled)
    }

    @Test fun emptyOwnerCanRetryTheRivalsCatalog() {
        respond = { if (it == "Ada") emptyList() else listOf(ac(it, monday)) }
        catalogRows = emptyList()
        session.load(pair)
        val owner = requireNotNull(state.snapshot)
        assertFalse(state.failed)
        assertTrue(owner.weekly.weeks.isEmpty())
        assertTrue(owner.levels.incomplete)
        catalogRows = rounds + rounds.first().copy(phase = "CODING")
        session.compare(pair, true)
        assertTrue(state.comparison.failed)
        assertNull(state.comparison.weekly)

        catalogRows = rounds
        session.compare(pair, true, refresh = true)
        assertFalse(state.comparison.failed)
        assertEquals(1, state.comparison.weekly!!.weeks.getValue(monday).size)
        assertSame(owner, state.snapshot)
        assertTrue(reconciled.isEmpty())
    }

    @Test fun failedOwnerKeepsThePairAndFailedRivalCannotMixOldCountsWithNewOwner() {
        session.load(pair)
        session.compare(pair, true)
        val previous = state
        respond = { throw IOException("page two") }
        session.load(pair, refresh = true)
        assertTrue(state.failed)
        assertSame(previous.snapshot, state.snapshot)
        assertSame(previous.comparison.weekly, state.comparison.weekly)
        assertSame(previous.comparison.topics, state.comparison.topics)
        assertSame(previous.comparison.review, state.comparison.review)
        assertEquals(listOf("Ada"), reconciled)

        now += week
        respond = { if (it == "Lin") throw IOException("rival unavailable") else listOf(ac(it, now)) }
        session.load(pair, refresh = true)
        assertFalse(state.failed)
        assertTrue(state.comparison.failed)
        assertNull(state.comparison.weekly)
        assertNull(state.comparison.topics)
        assertNull(state.comparison.review)
        assertEquals(now, state.snapshot!!.weekly.currentWeek)
        respond = { emptyList() }
        session.compare(pair, true, refresh = true)
        assertFalse(state.comparison.failed)
        assertTrue(state.comparison.weekly!!.weeks.isEmpty())
        assertTrue(state.comparison.topics!!.attempts.isEmpty())
        assertEquals(listOf("Ada", "Ada"), reconciled)
    }

    @Test fun futureTimestampCannotTurnAnInvalidRivalRefreshIntoAZeroOrRestoreAnOlderCache() {
        session.load(pair)
        session.compare(pair, true)
        respond = { listOf(ac(it, now + 1)) }
        session.compare(pair, true, refresh = true)
        assertTrue(state.comparison.failed)
        session.compare(pair, false)
        session.compare(pair, true)
        assertTrue(state.comparison.failed)
        assertNull(state.comparison.weekly)
        assertEquals(listOf("Ada"), reconciled)
    }

    @Test fun rivalChangeCancelsPendingFetchAndDoesNotReconcileAnotherOwnersQueue() {
        session.load(pair)
        val pending = CompletableDeferred<List<Submission>>()
        respond = { pending.await() }
        session.compare(pair, true)
        assertTrue(state.comparison.loading)
        val next = pair.copy(rival = "Bo")
        session.load(next)
        assertEquals(ComparisonLoad(), state.comparison)
        respond = { emptyList() }
        session.compare(next, true)
        pending.complete(listOf(official("Lin", start + 300, "A")))
        assertTrue(state.comparison.weekly!!.weeks.isEmpty())
        assertTrue(state.comparison.topics!!.attempts.isEmpty())
        assertTrue(state.comparison.review!!.rounds.isEmpty())
        assertEquals(listOf("Ada"), reconciled)
        session.load(PracticeProfile("Lin"))
        assertEquals(ComparisonLoad(), state.comparison)
        assertTrue(state.snapshot!!.weekly.weeks.isEmpty())
        assertTrue(state.snapshot!!.topics.attempts.isEmpty())
        assertEquals(listOf("Ada", "Lin"), reconciled)
    }

    @Test fun enablingWhileAnEmptyOwnerLoadsStillFetchesRivalWithItsCatalog() {
        val pending = CompletableDeferred<List<Submission>>()
        respond = { if (it == "Ada") pending.await() else listOf(ac(it, monday)) }
        session.load(pair)
        session.compare(pair, true)
        assertTrue(state.loading)
        pending.complete(emptyList())
        assertFalse(state.snapshot!!.weekly.isUncertain(monday))
        assertEquals(1, state.comparison.weekly!!.weeks.getValue(monday).size)
        assertEquals(1, catalogs)
    }

    @Test fun provisionalFirstSolveMarksOnlyPossibleWeeksAndDoesNotHideEarlierFinals() {
        val confirmed = ac("Lin", monday)
        val earlier = ac("Lin", monday - 1).copy(testset = "TESTS1")
        val missing = ac("Lin", monday - 2 * week, "C").copy(contestId = 6, problem = Problem(6, "C", "C", null))
        val graph = WeeklyProgress.fromCatalog("Lin", listOf(confirmed, earlier, missing), rounds, monday)
        assertTrue(graph.weeks.isEmpty())
        assertTrue(graph.isUncertain(monday))
        assertTrue(graph.isUncertain(monday - week))
        assertTrue(graph.isUncertain(monday - 2 * week))
        assertFalse(graph.isUncertain(monday - 3 * week))
        val definite = WeeklyProgress.fromCatalog("Lin", listOf(earlier.copy(testset = "TESTS"),
            confirmed.copy(testset = "PRETESTS")), rounds, monday)
        assertFalse(definite.incomplete)
        assertEquals(monday - week, definite.firstWeek)
        assertTrue(WeeklyProgress.fromCatalog("Lin", listOf(confirmed.copy(creationTimeSeconds = 0)),
            rounds, monday).isUncertain(monday - 10 * week))
    }

    @Test fun offlineComparisonCountsTheFirstWatermelonSolveOnce() {
        val demo = PracticeProfile(demo = true)
        session.load(demo)
        session.compare(demo, true)
        val rival = state.comparison.weekly!!
        assertEquals(2, state.snapshot!!.weekly.weeks.getValue(monday - week).size)
        assertEquals(listOf(706), rival.weeks.getValue(monday - week).map { it.contestId })
        val round = state.comparison.review!!.rounds.single()
        assertEquals(2, round.problems.single { it.problem.index == "A" }.events.count { it.verdict == "OK" })
        val watermelon = rival.weeks.filterValues { rows -> rows.any { it.contestId == 4 && it.index == "A" } }
        assertEquals(setOf(monday - 2 * week), watermelon.keys)
        assertEquals(1, watermelon.values.single().count { it.contestId == 4 && it.index == "A" })
        assertTrue(state.snapshot!!.topics.attempts.isNotEmpty())
        assertTrue(state.comparison.topics!!.attempts.isNotEmpty())
        assertTrue(reads.isEmpty())
        assertEquals(0, catalogs)
    }

    @Test fun demoWeeksMatchFirstAcceptancesAcrossUtcBoundaries() {
        val profile = PracticeProfile(demo = true)
        for (day in 0..6) for (second in listOf(0L, WeeklyProgress.DAY - 1)) {
            now = monday + day * WeeklyProgress.DAY + second
            session.load(profile, refresh = true)
            val snapshot = requireNotNull(state.snapshot)
            val chart = snapshot.weekly
            fun keys(weeksAgo: Int) = chart.weeks[monday - weeksAgo * week].orEmpty()
                .map { it.contestId to it.index }
            assertEquals(listOf(230 to "B"), keys(0))
            assertEquals(listOf(4 to "D", 50 to "A"), keys(1))
            assertNull(chart.weeks.getValue(monday - week).last().rating)
            assertEquals(listOf(4 to "A", 158 to "B", 4 to "B", 279 to "B"), keys(2))
            assertTrue(keys(3).isEmpty())
            assertTrue(chart.isUncertain(monday - 3 * week))
            assertTrue(keys(4).isEmpty())
            assertFalse(chart.isUncertain(monday - 4 * week))
            val solves = chart.weeks.values.flatten()
            for (task in snapshot.review.rounds.flatMap { it.problems }) {
                val accepted = task.firstInRound ?: task.firstAfter
                if (accepted == null) assertFalse(task.problem in solves)
                else {
                    val start = WeeklyProgress.monday(accepted.creationTimeSeconds)
                    assertTrue(task.problem in chart.weeks.getValue(start))
                    assertEquals(1, solves.count { it == task.problem })
                }
            }
        }
    }

    @Test fun sharedDemoStandingsNeverTurnTheRivalsSolveIntoAnOwnerRetryResult() {
        val demo = PracticeProfile(demo = true)
        session.load(demo)
        val owner = state.snapshot!!.review
        val entries = mutableMapOf<String, String>()
        val queue = RetryQueue(demo, { entries[it] }, { k, v -> entries[k] = v }, { now })
        val mine = owner.rounds.first()
        assertTrue(queue.save(mine, mine.problems.single { it.outcome == ReviewOutcome.OPEN }, now))
        session.compare(demo, true)
        val rival = state.comparison.review!!.rounds.single()
        assertEquals(4, rival.id)
        assertEquals(listOf("A", "C"), rival.problems.filter { it.firstInRound != null }.map { it.problem.index })
        assertEquals(listOf("B"), rival.outstanding.filter { it.withinSevenDays == true }.map { it.problem.index })
        assertFalse(queue.save(rival, rival.problems.single { it.outcome == ReviewOutcome.OPEN }, now))
        queue.reconcile(state.snapshot!!.review, now)
        val saved = queue.read().single()
        assertEquals("C", saved.index)
        assertEquals(ReviewOutcome.OPEN, saved.outcome)
        assertFalse(saved.uncertain)
        val ratings = contestRatingDemo(owner)
        assertEquals("demo", ratings.owner.handle)
        assertEquals("Lin", ratings.rival!!.handle)
        assertEquals(mine.start, ratings.owner.events!!.single().dateSeconds)
        assertEquals(rival.start, ratings.rival!!.events!!.single().dateSeconds)
        assertEquals(1, reconciled.size)
        assertTrue(reads.isEmpty())
        assertEquals(0, catalogs)
    }
}
