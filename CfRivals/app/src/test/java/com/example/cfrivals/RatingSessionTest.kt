package com.example.cfrivals

import com.example.cfrivals.Models.*
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class RatingSessionTest {
    private val pair = PracticeProfile("Ada", "Lin")
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val reads = mutableListOf<String>()
    private val rounds = listOf(Contest(7, "FINISHED", "Cup", 100, 40))
    private var catalogs = 0
    private var catalog: suspend () -> List<Contest> = { rounds }
    private var respond: suspend (String) -> List<RatingChange> = { listOf(row(it)) }
    private lateinit var state: RatingScreen
    private val session = RatingSession(
        scope = scope,
        history = { reads.add(it); respond(it) },
        catalog = { catalogs++; catalog() },
        onState = { state = it },
        clock = { 300L },
        worker = Dispatchers.Unconfined
    )

    private fun row(handle: String) = RatingChange(7, "Cup", handle, 10, 150, 1342, 1317)

    @After fun release() = scope.cancel()

    @Test fun clearingSessionDropsBothSeriesAndRejectsALateCatalogEvenForTheSameHandle() {
        session.load(pair, true)
        assertEquals(100L, state.owner.events!!.single().dateSeconds)
        val pending = CompletableDeferred<List<Contest>>()
        catalog = { withContext(NonCancellable) { pending.await() } }
        session.load(pair, true, refresh = true)
        assertTrue(state.owner.loading && state.rival!!.loading)
        session.clearSession()
        val cleared = state
        assertEquals(RatingScreen(RatingLoad("")), cleared)
        pending.complete(rounds)
        assertSame(cleared, state)

        catalog = { throw IOException("offline") }
        session.load(pair, true)
        assertTrue(state.owner.events!!.single().updateDate)
        assertTrue(state.rival!!.events!!.single().updateDate)
        assertEquals(listOf("Ada", "Lin", "Ada", "Lin", "Ada", "Lin"), reads)
        assertEquals(3, catalogs)
    }

    @Test fun onlyRequestsTheSelectedHandlesAndSharesOneCatalogAcrossPendingLoads() {
        val pending = CompletableDeferred<List<Contest>>()
        catalog = { pending.await() }
        session.load(pair, false)
        assertEquals(listOf("Ada"), reads)
        assertNull(state.rival)
        session.load(pair, true)
        session.load(pair, true)
        assertTrue(state.owner.loading && state.rival!!.loading)
        assertEquals(1, catalogs)
        pending.complete(rounds)
        val ready = state
        assertFalse(ready.owner.events!!.single().updateDate)
        assertEquals(100L, ready.rival!!.events!!.single().dateSeconds)
        session.load(pair, false)
        assertNull(state.rival)
        session.load(pair, true)
        assertEquals(ready, state)
        assertEquals(listOf("Ada", "Lin"), reads)
        assertEquals(1, catalogs)
    }

    @Test fun offlineFirstLaunchCanRetryWithoutReopeningTheRatingScreen() {
        respond = { throw IOException("offline") }
        session.load(pair, compare = false)
        assertTrue(state.owner.failed)
        assertNull(state.owner.events)
        assertFalse(state.owner.loading)
        assertEquals(0, catalogs)

        // Another tap before the network returns must leave the retry action available.
        session.load(pair, compare = false, refresh = true)
        assertTrue(state.owner.failed)
        assertFalse(state.owner.loading)
        val reconnect = CompletableDeferred<List<RatingChange>>()
        respond = { reconnect.await() }
        session.load(pair, compare = false, refresh = true)
        assertTrue(state.owner.loading)
        assertFalse(state.owner.failed)
        reconnect.complete(listOf(row("Ada")))
        val verified = state.owner
        assertEquals(1317, verified.events!!.single().newRating)
        assertFalse(verified.loading || verified.failed)
        assertNull(state.rival)

        respond = { listOf(row(it)) }
        session.load(pair, compare = true)
        assertEquals(verified, state.owner)
        assertEquals("Lin", state.rival!!.handle)
        assertEquals(1317, state.rival!!.events!!.single().newRating)
        assertEquals(listOf("Ada", "Ada", "Ada", "Lin"), reads)
        assertEquals(1, catalogs)
    }

    @Test fun partialFailuresAndUnratedResultsStayDistinctAndRefreshKeepsGoodData() {
        respond = { if (it == "Ada") emptyList() else throw IOException() }
        session.load(pair, true)
        assertTrue(state.owner.events!!.isEmpty())
        assertNull(state.rival!!.events)
        assertTrue(state.rival!!.failed)
        assertEquals(0, catalogs)
        respond = { listOf(row(it)) }
        session.load(pair, true)
        assertEquals(listOf("Ada", "Lin", "Lin"), reads)
        assertFalse(state.rival!!.failed)
        val last = state.rival!!.events
        val pending = CompletableDeferred<List<RatingChange>>()
        respond = { if (it == "Ada") listOf(row(it)) else pending.await() }
        session.load(pair, true, refresh = true)
        assertEquals(-25, state.owner.events!!.single().delta)
        assertTrue(state.rival!!.loading)
        assertSame(last, state.rival!!.events)
        pending.complete(listOf(row("wrong handle")))
        assertTrue(state.rival!!.failed)
        assertSame(last, state.rival!!.events)
        val mine = state.owner.events
        respond = { if (it == "Ada") throw IOException() else emptyList() }
        session.load(pair, true, refresh = true)
        assertTrue(state.owner.failed)
        assertSame(mine, state.owner.events)
        assertTrue(state.rival!!.events!!.isEmpty())
        assertFalse(state.rival!!.failed)
    }

    @Test fun missingCatalogUsesLabeledUpdatesAndARefreshCanRecoverStartDates() {
        catalog = { throw IOException() }
        session.load(pair, true)
        assertEquals(1, catalogs)
        assertTrue(state.owner.events!!.single().updateDate)
        assertEquals(150L, state.rival!!.events!!.single().dateSeconds)
        catalog = { rounds }
        session.load(pair, true, refresh = true)
        assertEquals(2, catalogs)
        assertFalse(state.owner.events!!.single().updateDate)
        catalog = { throw IOException() }
        session.load(pair, true, refresh = true)
        assertEquals(100L, state.rival!!.events!!.single().dateSeconds)
    }

    @Test fun changingProfilesAndDisablingComparisonCancelOnlyObsoleteRequests() {
        val pending = CompletableDeferred<List<RatingChange>>()
        respond = { if (it == "Lin") pending.await() else listOf(row(it)) }
        session.load(pair, true)
        assertTrue(state.rival!!.loading)
        session.load(pair, false)
        pending.complete(listOf(row("Lin")))
        assertNull(state.rival)
        session.load(pair.copy(rival = "Bo"), true)
        assertEquals("Bo", state.rival!!.handle)
        assertEquals(listOf("Ada", "Lin", "Bo"), reads)

        val ownerPending = CompletableDeferred<List<RatingChange>>()
        respond = { if (it == "Sam") ownerPending.await() else emptyList() }
        session.load(PracticeProfile("Sam"), true)
        assertTrue(state.owner.loading)
        assertNull(state.owner.events)
        assertNull(state.rival)
        session.load(PracticeProfile("Kay"), false)
        ownerPending.complete(listOf(row("Sam")))
        assertEquals("Kay", state.owner.handle)
        assertTrue(state.owner.events!!.isEmpty())
    }

    @Test fun missingOrIdenticalHandlesCannotStartASecondRequest() {
        session.load(PracticeProfile(), true)
        assertTrue(state.owner.failed)
        assertTrue(reads.isEmpty())
        session.load(PracticeProfile("Ada", "ada"), true)
        assertNull(state.rival)
        assertEquals(listOf("Ada"), reads)
    }

    @Test fun syntheticComparisonHasDistinctTimelinesAndCannotLeakIntoLiveHandles() {
        val demo = PracticeProfile(demo = true)
        session.load(demo, false)
        assertNull(state.rival)
        session.load(demo, true)
        val mine = state.owner.events!!
        val theirs = state.rival!!.events!!
        assertEquals(32, mine.single { it.contestName == "Winter Sprint" }.delta)
        assertEquals(0, mine.last().delta)
        assertEquals(listOf(4201, 4202, 4204, 4205), mine.map { it.contestId })
        assertEquals(listOf(4201, 4203, 4204, 4205), theirs.map { it.contestId })
        assertTrue(reads.isEmpty())
        assertEquals(0, catalogs)
        session.load(pair, true)
        assertEquals(listOf("Ada", "Lin"), reads)
        assertEquals(7, state.owner.events!!.single().contestId)
    }
}
