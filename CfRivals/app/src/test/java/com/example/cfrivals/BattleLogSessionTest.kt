package com.example.cfrivals

import com.example.cfrivals.Api.CodeforcesApi
import com.example.cfrivals.Api.CodeforcesClient
import com.example.cfrivals.Models.BattleLogSession
import com.example.cfrivals.Models.BattlePhase
import com.example.cfrivals.Models.BattleResult
import com.example.cfrivals.Models.PairedSnapshot
import com.example.cfrivals.Models.PairedSolves
import com.example.cfrivals.Models.CFResponse
import com.example.cfrivals.Models.CFSessionCache
import com.example.cfrivals.Models.Contest
import com.example.cfrivals.Models.PartyMember
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.PracticeState
import com.example.cfrivals.Models.Problem
import com.example.cfrivals.Models.RatingChange
import com.example.cfrivals.Models.Submission
import com.example.cfrivals.Models.SubmissionParty
import com.example.cfrivals.Models.User
import com.example.cfrivals.Models.readBattleLog
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response

class BattleLogSessionTest {
    private val solo = PracticeProfile("Ada")
    private val pair = PracticeProfile("Ada", "Lin")
    private val a = Problem(4, "A", "Watermelon", 800)
    private val b = Problem(4, "B", "Before an Exam", 1200)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val calls = mutableListOf<Pair<PracticeProfile, Boolean>>()
    private val emitted = mutableListOf<PracticeState>()
    private val state get() = emitted.last()
    private var read: suspend (PracticeProfile, Boolean) -> List<Problem> = { _, _ -> listOf(a) }
    private var client: CodeforcesClient? = null
    private val session = BattleLogSession(scope, { profile, refresh ->
        calls.add(profile to refresh)
        client?.let { readBattleLog(profile, refresh, it, Dispatchers.Unconfined) }
            ?: BattleResult(read(profile, refresh))
    }, { emitted.add(it) })

    @After fun release() {
        scope.cancel()
        CFSessionCache.clear()
    }

    @Test fun aSingleLoadSurvivesReattachmentAndStopsUntilExplicitRetry() {
        val pending = CompletableDeferred<List<Problem>>()
        var stopped = false
        read = { _, _ -> try { pending.await() } finally { stopped = true } }
        session.load(solo)
        session.load(solo)
        session.load(solo, refresh = true)
        assertEquals(listOf(solo to false), calls)
        assertEquals(PracticeState(solo, BattlePhase.LOADING), state)
        session.cancel()
        assertTrue(stopped)
        session.load(solo)
        assertEquals(PracticeState(solo, BattlePhase.CANCELLED), state)
        assertEquals(1, calls.size)
        read = { _, _ -> listOf(b) }
        session.load(solo, refresh = true)
        assertEquals(PracticeState(solo, BattlePhase.READY, listOf(b)), state)
        assertEquals(listOf(solo to false, solo to true), calls)
    }

    @Test fun noDataAndVerifiedEmptyRemainDistinctAfterFailure() {
        read = { _, _ -> throw IOException() }
        session.load(solo)
        session.load(solo)
        assertEquals(1, calls.size)
        assertEquals(PracticeState(solo, BattlePhase.FAILED), state)
        read = { _, _ -> emptyList() }
        session.load(solo, refresh = true)
        assertEquals(PracticeState(solo, BattlePhase.READY, emptyList()), state)
        read = { _, _ -> throw IOException() }
        session.load(solo, refresh = true)
        assertEquals(PracticeState(solo, BattlePhase.FAILED, emptyList()), state)
    }

    @Test fun lateNonCooperativeResultCannotReplaceSuccessfulRetry() {
        session.load(pair)
        val verified = state.problems
        val delayed = CompletableDeferred<List<Problem>>()
        read = { _, _ -> withContext(NonCancellable) { delayed.await() } }
        session.load(pair, refresh = true)
        assertEquals(BattlePhase.LOADING, state.phase)
        assertSame(verified, state.problems)
        session.cancel()
        assertEquals(BattlePhase.CANCELLED, state.phase)
        assertSame(verified, state.problems)
        read = { _, _ -> listOf(b) }
        session.load(pair, refresh = true)
        val complete = state
        delayed.complete(emptyList())
        assertSame(complete, state)
        assertEquals(listOf(b), state.problems)
    }

    @Test fun changingEitherHandleEnteringDemoAndEndingPracticeDiscardThePreviousList() {
        session.load(pair)
        val delayed = CompletableDeferred<List<Problem>>()
        read = { _, _ -> withContext(NonCancellable) { delayed.await() } }
        val next = pair.copy(rival = "Ben")
        session.load(next)
        assertEquals(PracticeState(next, BattlePhase.LOADING), state)
        read = { _, _ -> listOf(b) }
        val other = next.copy(handle = "Mia")
        session.load(other)
        assertEquals(PracticeState(other, BattlePhase.LOADING), emitted[emitted.lastIndex - 1])
        assertEquals(listOf(b), state.problems)
        val demo = other.copy(demo = true)
        session.load(demo)
        val sample = state
        assertEquals(demo, sample.profile)
        assertEquals(BattlePhase.READY, sample.phase)
        assertTrue(sample.uncertain)
        assertEquals(listOf(706, 4, 617), sample.problems!!.map { it.contestId })
        delayed.complete(listOf(a))
        assertSame(sample, state)
        session.load(PracticeProfile())
        assertNull(state.problems)
        assertEquals(3, calls.size)
    }

    @Test fun aReaderCancellationIsNotAnErrorAndDoesNotDiscardVerifiedProblems() {
        session.load(solo)
        val previous = state.problems
        read = { _, _ -> throw CancellationException() }
        session.load(solo, refresh = true)
        assertSame(previous, state.problems)
        assertEquals(BattlePhase.CANCELLED, state.phase)
    }

    private fun attempt(id: Int, problem: Problem = a, verdict: String = "WRONG_ANSWER") =
        Submission(id.toLong(), verdict, problem, SubmissionParty("PRACTICE", listOf(PartyMember("Ada")), null),
            100, "TESTS", problem.contestId)

    private val pages = mutableListOf<Pair<String, Int>>()
    private var page: suspend (String, Int, Int) -> List<Submission> = { _, _, _ -> emptyList() }

    private fun useClient() {
        client = CodeforcesClient(object : CodeforcesApi {
            override suspend fun getUsers(handles: String): Response<CFResponse<User>> {
                assertEquals("Ada;Lin", handles)
                return Response.success(CFResponse("OK", listOf(User("Ada", 1200, "", ""), User("Lin", 1300, "", ""))))
            }
            override suspend fun getRatingChanges(handle: String): Response<CFResponse<RatingChange>> = error("Unexpected")
            override suspend fun getContests(gym: Boolean): Response<CFResponse<Contest>> {
                check(!gym)
                return Response.success(CFResponse("OK", listOf(Contest(4, "FINISHED"), Contest(5, "CODING"))))
            }
            override suspend fun getStatus(handle: String, from: Int, count: Int): Response<CFResponse<Submission>> {
                pages.add(handle to from)
                return Response.success(CFResponse("OK", page(handle, from, count)))
            }
        }, minIntervalMillis = 0)
    }

    @Test fun soloStaysIncompleteUntilThePendingVerdictSettles() {
        useClient()
        val pending = attempt(3, verdict = "TESTING")
        page = { _, _, _ -> listOf(pending, attempt(2, b), attempt(1)) }
        session.load(solo)
        assertEquals(PracticeState(solo, BattlePhase.READY, listOf(b), uncertain = true), state)

        page = { _, _, _ -> throw IOException("Offline") }
        session.load(solo, refresh = true)
        assertEquals(PracticeState(solo, BattlePhase.FAILED, listOf(b), uncertain = true), state)

        page = { _, _, _ -> listOf(pending.copy(verdict = "OK"), attempt(2, b), attempt(1)) }
        session.load(solo, refresh = true)
        assertEquals(PracticeState(solo, BattlePhase.READY, listOf(b)), state)
    }

    @Test fun pageElevenFailureAndChangedVerdictKeepTheListUntilCompleteRetry() {
        useClient()
        page = { _, _, _ -> listOf(attempt(1), attempt(2, a.copy(contestId = 5))) }
        session.load(solo)
        val first = state.problems
        assertEquals(listOf(a), first)
        var finalPage: suspend () -> List<Submission> = { throw IOException("Page 11") }
        page = { _, from, count ->
            if (from <= 10_000) List(count) { attempt(from + it) } else finalPage()
        }
        session.load(solo, refresh = true)
        assertEquals("Ada" to 10_001, pages.last())
        assertSame(first, state.problems)
        assertEquals(BattlePhase.FAILED, state.phase)

        // A conflicting copy of the last row is not proof of a solve.
        finalPage = { listOf(attempt(10_000, verdict = "OK")) }
        session.load(solo, refresh = true)
        assertEquals(BattlePhase.FAILED, state.phase)
        assertSame(first, state.problems)

        finalPage = { listOf(attempt(10_000), attempt(10_001, verdict = "OK")) }
        session.load(solo, refresh = true)
        assertEquals(PracticeState(solo, BattlePhase.READY, emptyList()), state)
        assertEquals(1 + 3 * 11, pages.size)
    }

    @Test fun freshPairRequiresBothHistoriesAndCancellationCannotOverwriteHomeCache() {
        useClient()
        val rival = listOf(a, b).mapIndexed { i, task ->
            Submission((i+2).toLong(), "OK", task, SubmissionParty("PRACTICE", listOf(PartyMember("Lin")), null),
                100, "TESTS", 4)
        }
        val snapshot = PairedSnapshot(
        User("Ada", 1200, "", ""), User("Lin", 1300, "", ""), PairedSolves(1, 2, listOf(b))
        )
        CFSessionCache.save(snapshot)
        session.load(pair)
        assertTrue(pages.isEmpty())
        assertEquals(listOf(b), state.problems)
        val verified = state.problems

        page = { handle, _, _ -> if (handle == "Ada") emptyList() else throw IOException() }
        session.load(pair, refresh = true)
        assertSame(verified, state.problems)
        assertSame(snapshot, CFSessionCache.get("Ada", "Lin"))

        val slow = CompletableDeferred<List<Submission>>()
        page = { handle, _, _ ->
            if (handle == "Ada") emptyList() else withContext(NonCancellable) { slow.await() }
        }
        session.load(pair, refresh = true)
        assertEquals(BattlePhase.LOADING, state.phase)
        session.cancel()
        slow.complete(emptyList())
        assertEquals(BattlePhase.CANCELLED, state.phase)
        assertSame(verified, state.problems)
        assertSame(snapshot, CFSessionCache.get("Ada", "Lin"))

        page = { handle, _, _ -> if (handle == "Ada") emptyList() else rival }
        session.load(pair, refresh = true)
        assertEquals(listOf(a, b), state.problems)
        assertEquals(PairedSolves(0, 2, listOf(a, b)), CFSessionCache.get("Ada", "Lin")?.solves)
        assertEquals(listOf("Ada", "Lin", "Ada", "Lin", "Ada", "Lin"), pages.map { it.first })
    }
}
