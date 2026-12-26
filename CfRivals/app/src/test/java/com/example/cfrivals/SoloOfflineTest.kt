package com.example.cfrivals

import com.example.cfrivals.Models.*
import java.io.IOException
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class SoloOfflineTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val ada = PracticeProfile("Ada")
    private val row = Problem(4, "A", "Watermelon", 800)
    private val list = BattleResult(listOf(row))
    private var version = 7L
    private var now = 10_000L
    private var disk: SoloRecord? = null
    private var writable = true
    private var reads = 0
    private lateinit var state: PracticeState
    private val cache = object : SoloCache {
        override suspend fun read(owner: String, version: Long): SoloSnapshot? {
            reads++
            return disk?.takeIf { it.owner == owner && it.version == version }?.snapshot
        }

        override suspend fun save(
            owner: String, version: Long, snapshot: SoloSnapshot, current: () -> Boolean
        ): Boolean {
            if (!writable || !current()) return false
            disk = SoloRecord(owner, version, snapshot)
            return true
        }
    }

    private fun open(profile: PracticeProfile = ada, load: suspend () -> BattleResult) =
        BattleLogSession(scope, { _, _ -> load() }, { state = it }, cache, { version }, { now })
            .also { it.load(profile) }

    @After fun close() = scope.cancel()

    @Test fun offlineReturnAndCancelKeepTheOriginalSyncTime() {
        open { list }
        val first = disk
        assertEquals("handle/ada", first?.owner)
        now += 120_000
        val late = CompletableDeferred<BattleResult>()
        val session = open { withContext(NonCancellable) { late.await() } }
        assertEquals(BattlePhase.LOADING, state.phase)
        assertEquals(list.problems, state.problems)
        session.cancel()
        late.complete(BattleResult(emptyList()))
        assertEquals(BattlePhase.CANCELLED, state.phase)
        assertSame(first, disk)
        open { throw IOException() }
        assertEquals(BattlePhase.FAILED, state.phase)
        assertEquals(list.problems, state.problems)
        assertEquals(10_000L, state.syncedAt)
        assertSame(first, disk)
    }

    @Test fun pendingThenAcceptedNeverRestoresTheOldRetry() {
        open { list }
        now += 120_000
        open { BattleResult(emptyList(), uncertain = true) }
        val session = open { throw IOException() }
        assertTrue(state.uncertain)
        assertEquals(emptyList<Problem>(), state.problems)
        assertEquals(now, state.syncedAt)
        session.load(ada)
        assertTrue(state.uncertain)
        now += 120_000
        open { BattleResult(emptyList()) }
        open { throw IOException() }
        assertFalse(state.uncertain)
        assertEquals(emptyList<Problem>(), state.problems)
        assertEquals(now, state.syncedAt)
    }

    @Test fun signOutDuringRefreshDiscardsTheLateResponse() {
        open { list }
        val late = CompletableDeferred<BattleResult>()
        val session = open { if (version == 7L) late.await() else throw IOException() }
        version++
        disk = null
        val previous = state
        late.complete(list)
        assertNull(disk)
        assertSame(previous, state)
        session.load(ada)
        assertNull(disk)
        assertEquals(PracticeState(ada, BattlePhase.FAILED), state)
        assertEquals(3, reads)
    }

    @Test fun newSessionCannotReuseTheListEvenForTheSameHandle() {
        var online = true
        val session = open { if (online) list else throw IOException() }
        online = false
        version++
        session.load(ada)
        assertEquals(PracticeState(ada, BattlePhase.FAILED), state)
        open(PracticeProfile("Other")) { throw IOException() }
        assertNull(state.problems)
        assertNull(state.syncedAt)
    }

    @Test fun demoAndPairNeverReadOrOverwriteSolo() {
        open { list }
        val first = disk
        open(ada.copy(demo = true)) { error("Unexpected request") }
        assertNull(state.syncedAt)
        open(ada.copy(rival = "Mia")) { BattleResult(emptyList()) }
        assertEquals(1, reads)
        assertNull(state.syncedAt)
        assertSame(first, disk)
    }

    @Test fun diskFailureKeepsFreshResultsVisible() {
        writable = false
        open { list }
        assertEquals(BattlePhase.READY, state.phase)
        assertTrue(state.offlineSaveFailed)
        assertEquals(list.problems, state.problems)
        assertNull(disk)
    }
}
