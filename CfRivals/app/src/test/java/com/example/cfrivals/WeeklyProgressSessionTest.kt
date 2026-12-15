package com.example.cfrivals

import com.example.cfrivals.Models.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class WeeklyProgressSessionTest {
    private val monday = 1_704_067_200L
    private val week = WeeklyProgress.WEEK
    private val pair = PracticeProfile("Ada", "Lin")
    private val rounds = listOf(Contest(4, "FINISHED"), Contest(5, "CODING"))
    private val reads = mutableListOf<String>()
    private val reconciled = mutableListOf<String?>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private var state = ProgressLoad()
    private var now = monday
    private var catalogs = 0
    private var respond: suspend (String) -> List<Submission> = { listOf(ac(it, monday)) }
    private val session = WeeklyProgressSession(
        scope = scope,
        history = { reads.add(it); respond(it) },
        catalog = { catalogs++; rounds },
        onOwner = { profile, _ -> reconciled.add(profile.handle) },
        onState = { state = it },
        clock = { now },
        worker = Dispatchers.Unconfined
    )

    private fun ac(handle: String, time: Long, letter: String = "A") = Submission(
        time, "OK", Problem(4, letter, "Problem $letter", 800),
        SubmissionParty("PRACTICE", listOf(PartyMember(handle)), null), time, "TESTS", 4
    )

    @After fun release() = scope.cancel()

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
        assertEquals(listOf("Ada"), reconciled)

        now += week
        respond = { if (it == "Lin") throw IOException("rival unavailable") else listOf(ac(it, now)) }
        session.load(pair, refresh = true)
        assertFalse(state.failed)
        assertTrue(state.comparison.failed)
        assertNull(state.comparison.weekly)
        assertNull(state.comparison.topics)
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
        pending.complete(listOf(ac("Lin", monday)))
        assertTrue(state.comparison.weekly!!.weeks.isEmpty())
        assertTrue(state.comparison.topics!!.attempts.isEmpty())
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

    @Test fun offlineComparisonRequiresNoRequestsAndDeduplicatesTheRepeatedWatermelonSolve() {
        val demo = PracticeProfile(demo = true)
        session.load(demo)
        session.compare(demo, true)
        val rival = state.comparison.weekly!!
        assertEquals(2, state.snapshot!!.weekly.weeks.getValue(monday - week).size)
        assertEquals(listOf(800, 1200, 1700), rival.weeks.getValue(monday - week).map { it.rating })
        assertNull(rival.weeks[monday])
        assertTrue(state.snapshot!!.topics.attempts.isNotEmpty())
        assertTrue(state.comparison.topics!!.attempts.isNotEmpty())
        assertTrue(reads.isEmpty())
        assertEquals(0, catalogs)
    }
}
