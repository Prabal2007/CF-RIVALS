package com.example.cfrivals

import com.example.cfrivals.Api.CodeforcesApi
import com.example.cfrivals.Api.CodeforcesClient
import com.example.cfrivals.Models.*
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response

class PairedTabsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val pair = PracticeProfile("Ada", "Lin")
    private val users = listOf(User("Lin", 0, "", ""), User("Ada", null, "", ""))
    private val b = Problem(101, "B", "Individual retry", 1100)
    private val d = Problem(102, "D", "Still running", 1300)
    private val calls = mutableListOf<String>()
    private val firstRound = Contest(101, "FINISHED", "First", 100, 60)
    private val secondRound = Contest(102, "CODING", "Second", 200, 60)
    private var catalog: suspend () -> List<Contest> = { listOf(firstRound, secondRound) }
    private var version = 1L
    private val homeStates = mutableListOf<HomeState>()
    private val battleStates = mutableListOf<PracticeState>()
    private val home get() = homeStates.last()
    private val battle get() = battleStates.last()
    private val cache get() = CFSessionCache.get("Ada", "Lin")

    private fun accepted(id: Long, task: Problem, name: String, team: Boolean = false): Submission {
        val party = SubmissionParty("CONTESTANT", listOf(PartyMember(name)), if (team) 25L else null)
        return Submission(id, "OK", task, party, if (task.contestId == 101) 120 else 220, "TESTS", task.contestId)
    }

    private var mine = listOf(accepted(1, b, "Ada", team = true))
    private var theirs = listOf(accepted(2, b, "Lin"), accepted(3, d, "Lin"))
    private val client = CodeforcesClient(object : CodeforcesApi {
        override suspend fun getUsers(handles: String): Response<CFResponse<User>> {
            calls.add(handles)
            return Response.success(CFResponse("OK", users))
        }
        override suspend fun getStatus(handle: String, from: Int, count: Int): Response<CFResponse<Submission>> {
            calls.add(handle)
            return Response.success(CFResponse("OK", if (handle == "Ada") mine else theirs))
        }
        override suspend fun getContests(gym: Boolean): Response<CFResponse<Contest>> {
            assertFalse(gym)
            calls.add("catalog")
            return Response.success(CFResponse("OK", catalog()))
        }
        override suspend fun getRatingChanges(handle: String): Response<CFResponse<RatingChange>> = error("Unexpected")
    }, minIntervalMillis = 0)

    private fun openHome() = HomeSession(
        scope, { version }, { client }, { homeStates.add(it) }, Dispatchers.Unconfined
    ).also { it.load(pair) }

    private fun openBattle() = BattleLogSession(
        scope, { profile, refresh -> readBattleLog(profile, refresh, client, Dispatchers.Unconfined) },
        { battleStates.add(it) }
    ).also { it.load(pair) }

    @After fun cleanup() {
        scope.cancel()
        CFSessionCache.clear()
    }

    private fun checkFirstRead() {
        assertEquals(listOf("Ada;Lin", "Ada", "Lin", "catalog"), calls)
        assertEquals(HomeComparison(users[1], users[0], 0, 1, excluded = true), home.comparison)
        assertEquals(PracticeState(pair, BattlePhase.READY, listOf(b), excluded = true), battle)
        assertNull(CFSessionCache.get("Lin", "Ada"))
        assertNull(CFSessionCache.get("Ada", "SomeoneElse"))
    }

    @Test fun homeThenBattleReadsOnceAndDoesNotExposeOngoingTasks() {
        openHome()
        openBattle()
        checkFirstRead()
    }

    @Test fun removingTheRivalKeepsThePersonalRetry() {
        mine = listOf(
            accepted(5, b, "Ada", team = true),
            accepted(4, b, "Ada").copy(verdict = "WRONG_ANSWER")
        )
        val tab = openBattle()
        assertEquals(listOf(b), battle.problems)

        val solo = PracticeProfile("Ada")
        tab.load(solo)
        assertEquals(PracticeState(solo, BattlePhase.READY, listOf(b)), battle)

        mine = listOf(accepted(6, b, "Ada")) + mine
        tab.load(solo, refresh = true)
        assertEquals(PracticeState(solo, BattlePhase.READY, emptyList()), battle)
    }

    @Test fun battleThenHomeUsesTheSameSnapshotAndRefreshCanAdmitAFinishedRound() {
        val tab = openBattle()
        openHome()
        checkFirstRead()
        catalog = { listOf(firstRound, secondRound.copy(phase = "FINISHED")) }
        tab.load(pair, refresh = true)
        openHome()
        assertEquals(listOf(b, d), battle.problems)
        assertEquals(2, home.comparison?.rivalSolved)
        assertEquals(2, calls.count { it == "catalog" })
    }

    @Test fun refreshClearsOnlyTheResolvedWarning() {
        mine = emptyList()
        theirs = listOf(accepted(2, b, "Lin").copy(verdict = "TESTING"))
        val tab = openBattle()
        openHome()
        assertEquals(HomeComparison(users[1], users[0], 0, 0, rivalCountUncertain = true), home.comparison)
        assertTrue(battle.uncertain)

        mine = listOf(accepted(1, b, "Ada").copy(verdict = "TESTING"))
        theirs = listOf(accepted(2, b, "Lin"))
        tab.load(pair, refresh = true)
        openHome()
        assertEquals(HomeComparison(users[1], users[0], 0, 1, myCountUncertain = true), home.comparison)
        assertTrue(battle.uncertain)
        assertEquals(emptyList<Problem>(), battle.problems)

        mine = listOf(accepted(1, b, "Ada").copy(verdict = "WRONG_ANSWER"))
        tab.load(pair, refresh = true)
        openHome()
        assertEquals(HomeComparison(users[1], users[0], 0, 1), home.comparison)
        assertFalse(battle.uncertain)
        assertEquals(listOf(b), battle.problems)
        assertEquals(3, calls.count { it == "catalog" })
    }

    @Test fun interruptedCatalogCannotReplaceEitherTabOrLoseItsWarnings() {
        mine = mine + accepted(4, d.copy(contestId = 101), "Ada").copy(verdict = "TESTING")
        val tab = openBattle()
        val previous = requireNotNull(cache)
        assertTrue(battle.uncertain && battle.excluded)
        mine = emptyList()
        theirs = listOf(accepted(9, d, "Lin"))
        catalog = { throw IOException("disconnected during catalog") }
        tab.load(pair, refresh = true)
        assertSame(previous, cache)
        assertSame(previous.solves.catchUp, battle.problems)
        assertEquals(BattlePhase.FAILED, battle.phase)
        assertTrue(battle.uncertain && battle.excluded)
        openHome()
        assertEquals(1, home.comparison?.rivalSolved)
        assertTrue(requireNotNull(home.comparison).uncertain)
        assertEquals(2, calls.count { it == "catalog" })
    }

    @Test fun unexpectedEmptyCatalogCannotPublishAFalseZero() {
        catalog = { emptyList() }
        openHome()
        assertNull(cache)
        assertEquals(HomePhase.UNAVAILABLE, home.phase)
        openBattle()
        assertNull(battle.problems)
        assertEquals(BattlePhase.FAILED, battle.phase)
    }

    @Test fun endingSessionBeforeCatalogReturnsCannotRestorePreviousOwner() {
        val waiting = CompletableDeferred<List<Contest>>()
        catalog = { waiting.await() }
        openBattle()
        assertEquals(BattlePhase.LOADING, battle.phase)
        CFSessionCache.clear()
        version++
        waiting.complete(listOf(firstRound, secondRound))
        assertNull(cache)
        assertNull(battle.problems)
        assertEquals(BattlePhase.CANCELLED, battle.phase)
    }

    @Test fun twoEmptyHistoriesAreVerifiedZeroWithoutCatalogTraffic() {
        mine = emptyList()
        theirs = emptyList()
        openHome()
        openBattle()
        assertEquals(listOf("Ada;Lin", "Ada", "Lin"), calls)
        assertEquals(HomeComparison(users[1], users[0], 0, 0), home.comparison)
        assertEquals(PracticeState(pair, BattlePhase.READY, emptyList()), battle)
    }
}
