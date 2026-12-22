package com.example.cfrivals

import com.example.cfrivals.Api.CodeforcesApi
import com.example.cfrivals.Api.CodeforcesClient
import com.example.cfrivals.Models.CFResponse
import com.example.cfrivals.Models.CFSessionCache
import com.example.cfrivals.Models.Contest
import com.example.cfrivals.Models.HomeComparison
import com.example.cfrivals.Models.HomePhase
import com.example.cfrivals.Models.HomeSession
import com.example.cfrivals.Models.HomeState
import com.example.cfrivals.Models.PartyMember
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.SubmissionParty
import com.example.cfrivals.Models.Problem
import com.example.cfrivals.Models.RatingChange
import com.example.cfrivals.Models.Submission
import com.example.cfrivals.Models.User
import com.google.gson.Gson
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response

class HomeComparisonTest {
    private val pair = PracticeProfile("ada", "LIN")
    private val me = Gson().fromJson("""{"handle":"Ada","titlePhoto":"","rank":""}""", User::class.java)
    private val rival = User("Lin", 0, "", "")
    private val task = Problem(4, "A", "Watermelon", 800)
    private fun solve(id: Long, handle: String) = Submission(
        id, "OK", task, SubmissionParty("PRACTICE", listOf(PartyMember(handle)), null), 100, "TESTS", 4
    )
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private var active = pair
    private var version = 1L
    private val requests = mutableListOf<String>()
    private val states = mutableListOf<HomeState>()
    private val state get() = states.last()

    private fun ok(vararg rows: User) = Response.success(CFResponse("OK", rows.toList()))
    private var users: suspend () -> Response<CFResponse<User>> = { ok(rival, me) }
    private var history: suspend (String, Int) -> CFResponse<Submission> = { _, _ -> CFResponse("OK", emptyList()) }
    private val api = object : CodeforcesApi {
        override suspend fun getUsers(handles: String): Response<CFResponse<User>> {
            requests.add(handles)
            return users()
        }
        override suspend fun getStatus(handle: String, from: Int, count: Int): Response<CFResponse<Submission>> {
            requests.add("$handle/$from")
            return Response.success(history(handle, from))
        }
        override suspend fun getContests(gym: Boolean): Response<CFResponse<Contest>> {
            assertFalse(gym)
            requests.add("catalog")
            return Response.success(CFResponse("OK", listOf(Contest(4, "FINISHED"))))
        }
        override suspend fun getRatingChanges(handle: String): Response<CFResponse<RatingChange>> = error("Unexpected")
    }
    private val client = CodeforcesClient(api, minIntervalMillis = 0, pageSize = 2)
    private fun newSession() = HomeSession(
        scope, { version.takeIf { _ -> active == it } }, { client }, { states.add(it) }, Dispatchers.Unconfined
    )
    private val session = newSession()

    @After fun release() {
        scope.cancel()
        CFSessionCache.clear()
    }

    @Test fun ordersOneBatchedResponseAndCountsUniqueSolvesAcrossPages() {
        history = { handle, from ->
            val rows = when {
                handle == "Lin" -> emptyList()
                from == 1 -> listOf(solve(1, handle), solve(2, handle))
                else -> listOf(solve(3, handle).copy(verdict = "WRONG_ANSWER", problem = task.copy(index = "B")))
            }
            CFResponse("OK", rows)
        }
        session.load(pair)
        assertEquals(listOf("ada;LIN", "Ada/1", "Ada/3", "Lin/1", "catalog"), requests)
        assertEquals(HomeState(pair, HomePhase.READY, HomeComparison(me, rival, 1, 0)), state)
        assertNull(state.comparison!!.me.rating)
        assertEquals(0, state.comparison!!.rival.rating)
        assertNotNull(CFSessionCache.get("Ada", "Lin"))
        val ready = state
        newSession().load(pair)
        assertEquals(ready, state)
        assertEquals(5, requests.size)
    }

    @Test fun rejectsFailedPartialDuplicateAndUnexpectedUsersBeforeHistoryReads() {
        val replies = listOf(
            Response.error<CFResponse<User>>(503, "untrusted message".toResponseBody()),
            Response.success(CFResponse<User>("FAILED", comment = "server detail")),
            Response.success(CFResponse<User>("OK")),
            ok(), ok(me), ok(me, me), ok(me, rival.copy(handle = "Tim")), ok(me, rival, rival)
        )
        for (reply in replies) {
            users = { reply }
            session.load(pair, retry = true)
            assertEquals(HomeState(pair, HomePhase.UNAVAILABLE), state)
        }
        assertEquals(List(replies.size) { "ada;LIN" }, requests)
        assertNull(CFSessionCache.get("Ada", "Lin"))
    }

    @Test fun retryIsExplicitAndRotationDoesNotRestartOrDuplicateAnInFlightRequest() {
        users = { throw IOException("network") }
        session.load(pair)
        session.load(pair)
        assertEquals(HomeState(pair, HomePhase.OFFLINE), state)
        val delayed = CompletableDeferred<Unit>()
        users = { delayed.await(); ok(me, rival) }
        session.load(pair, retry = true)
        session.load(pair)
        session.load(pair, retry = true)
        assertEquals(listOf("ada;LIN", "ada;LIN"), requests)
        assertEquals(HomeState(pair, HomePhase.LOADING), state)
        delayed.complete(Unit)
        assertEquals(HomeState(pair, HomePhase.READY, HomeComparison(me, rival, 0, 0)), state)
        session.load(pair)
        assertEquals(4, states.size)
    }

    @Test fun laterPageFailureCannotPublishPartialCountsOrReplaceCache() {
        session.load(pair)
        val previous = requireNotNull(CFSessionCache.get("Ada", "Lin"))
        history = { handle, from ->
            when {
                handle == "Ada" -> CFResponse("OK", listOf(Submission(1, "OK", task)))
                from == 1 -> CFResponse("OK", listOf(Submission(2, "OK", task), Submission(3, "OK", task)))
                else -> CFResponse("FAILED", comment = "internal server detail")
            }
        }
        session.load(pair, retry = true)
        assertEquals("Lin/3", requests.last())
        assertEquals(HomeState(pair, HomePhase.UNAVAILABLE), state)
        assertSame(previous, CFSessionCache.get("Ada", "Lin"))
        history = { handle, _ -> CFResponse("OK", listOf(solve(if (handle == "Ada") 4 else 5, handle))) }
        session.load(pair, retry = true)
        assertEquals(HomeState(pair, HomePhase.READY, HomeComparison(me, rival, 1, 1)), state)
    }

    @Test fun endedSessionCannotReceiveLateResultsEvenAfterTheSamePairReturns() {
        val delayed = CompletableDeferred<Unit>()
        history = { handle, _ ->
            if (handle == "Lin") delayed.await()
            CFResponse("OK", emptyList())
        }
        session.load(pair)
        assertEquals("Lin/1", requests.last())
        version++
        delayed.complete(Unit)
        assertEquals(listOf(HomeState(pair, HomePhase.LOADING)), states)
        assertNull(CFSessionCache.get("Ada", "Lin"))
        session.load(pair)
        assertEquals(HomePhase.READY, state.phase)
        assertNotNull(CFSessionCache.get("Ada", "Lin"))
    }

    @Test fun cancelledLateReplyCannotOverwriteANewerComparisonOrCache() {
        val delayed = CompletableDeferred<Unit>()
        // Give the two reads independent queues so the new pair can finish first.
        // The shared client normally serializes even an uncooperative old request.
        val overlapping = HomeSession(
            scope, { version.takeIf { _ -> active == it } },
            { CodeforcesClient(api, minIntervalMillis = 0, pageSize = 2) },
            { states.add(it) }, Dispatchers.Unconfined
        )
        history = { handle, _ ->
            if (handle == "Lin") withContext(NonCancellable) { delayed.await() }
            CFResponse("OK", emptyList())
        }
        overlapping.load(pair)
        assertEquals("Lin/1", requests.last())
        val next = rival.copy(handle = "Tim")
        active = pair.copy(rival = next.handle)
        version++
        users = { ok(me, next) }
        overlapping.load(active)
        assertEquals(HomeState(active, HomePhase.READY, HomeComparison(me, next, 0, 0)), state)
        val ready = state
        delayed.complete(Unit)
        assertSame(ready, state)
        assertNotNull(CFSessionCache.get("Ada", "Tim"))
        assertNull(CFSessionCache.get("Ada", "Lin"))
    }

    @Test fun injectedFixturesAndLateFailuresCannotLeakIntoLiveProfiles() {
        val delayed = CompletableDeferred<Unit>()
        session.loader = { delayed.await(); throw IOException("late") }
        session.load(pair)
        active = PracticeProfile(demo = true)
        delayed.complete(Unit)
        session.load(pair, retry = true)
        assertEquals(listOf(HomeState(pair, HomePhase.LOADING)), states)
        active = pair
        version++
        session.loader = { HomeComparison(me, rival, 1, 2) }
        session.load(pair)
        assertEquals(HomePhase.READY, state.phase)
        assertTrue(requests.isEmpty())
        assertNull(CFSessionCache.get("Ada", "Lin"))
    }
}
