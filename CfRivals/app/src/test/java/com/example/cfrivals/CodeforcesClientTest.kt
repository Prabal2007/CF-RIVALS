package com.example.cfrivals

import com.example.cfrivals.Api.CodeforcesApi
import com.example.cfrivals.Api.CodeforcesClient
import com.example.cfrivals.Api.SubmissionHistoryException
import com.example.cfrivals.Models.BattleLogCalculator
import com.example.cfrivals.Models.Contest
import com.example.cfrivals.Models.CFResponse
import com.example.cfrivals.Models.Problem
import com.example.cfrivals.Models.ContestReview
import com.example.cfrivals.Models.PartyMember
import com.example.cfrivals.Models.PracticeEvidence
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.RetryQueue
import com.example.cfrivals.Models.ReviewOutcome
import com.example.cfrivals.Models.SubmissionParty
import com.example.cfrivals.Models.RatingChange
import com.example.cfrivals.Models.Submission
import com.example.cfrivals.Models.User
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class CodeforcesClientTest {
    private val problem = Problem(123, "A", "First problem", 800)

    private fun attempt(id: Int, verdict: String = "WRONG_ANSWER") =
        Submission(id.toLong(), verdict, problem)

    private fun success(page: List<Submission>) = Response.success(CFResponse("OK", page))

    private fun client(
        pageSize: Int,
        contests: List<Contest>? = null,
        ratings: (String) -> Response<CFResponse<RatingChange>> = { error("Unexpected ratings request") },
        page: (from: Int, count: Int) -> Response<CFResponse<Submission>>
    ): CodeforcesClient {
        val api = object : CodeforcesApi {
            override suspend fun getUsers(handles: String): Response<CFResponse<User>> =
                error("This test only reads submissions")

            override suspend fun getRatingChanges(handle: String) = ratings(handle)

            override suspend fun getContests(gym: Boolean): Response<CFResponse<Contest>> {
                check(!gym)
                return Response.success(CFResponse("OK", requireNotNull(contests)))
            }

            override suspend fun getStatus(handle: String, from: Int, count: Int) =
                page(from, count)
        }
        return CodeforcesClient(api, minIntervalMillis = 0, pageSize = pageSize)
    }

    @Test
    fun ratingsUseASingleHandleAndPreserveAnExplicitlyUnratedResponse() = runBlocking {
        val row = RatingChange(1, "First", "Ada", 7, 700L, 0, 1100)
        val requests = mutableListOf<String>()
        val source = client(10, ratings = { handle ->
            requests.add(handle)
            Response.success(CFResponse("OK", if (handle == "Ada") listOf(row) else emptyList()))
        }) { _, _ -> error("A rating request does not need submission history") }
        assertEquals(listOf(row), source.getRatingChanges("Ada"))
        assertTrue(source.getRatingChanges("Lin").isEmpty())
        assertEquals(listOf("Ada", "Lin"), requests)
    }

    @Test
    fun failedOrIncompleteRatingResponsesAreNeverUnrated() {
        val source = client(10, ratings = {
            when (it) {
                "http" -> Response.error(503, "Busy".toResponseBody())
                "missing" -> Response.success(CFResponse("OK", null))
                "cancelled" -> throw CancellationException()
                else -> Response.success(CFResponse("FAILED", emptyList()))
            }
        }) { _, _ -> error("Unexpected submissions") }
        for (handle in listOf("http", "missing", "failed")) {
            assertThrows(IOException::class.java) { runBlocking { source.getRatingChanges(handle) } }
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { source.getRatingChanges("cancelled") }
        }
    }

    @Test
    fun contestReviewReadsTimingWhilePracticeOnlyReceivesFinishedIds() = runBlocking {
        val regular = listOf(
            Contest(12, "CODING", "Live", 100, 60),
            Contest(11, "FINISHED", "Earlier", 20, 60)
        )
        val source = client(10, regular) { _, _ -> error("This test only reads contest metadata") }
        assertEquals(regular, source.getRegularContests())
        assertEquals(setOf(11), source.getFinishedContestIds())
    }

    @Test
    fun acceptedSolveBeyondTenThousandSubmissionsIsExcludedFromCatchUp() = runBlocking {
        val history = (10_001 downTo 2).map { attempt(it) } + attempt(1, "OK")
        val source = client(1_000) { from, count ->
            success(history.drop(from - 1).take(count))
        }
        val mine = source.getSubmissionHistory("student")
        assertEquals(10_001, mine.size)
        assertTrue(BattleLogCalculator.problemsToCatchUp(mine, listOf(attempt(99, "OK"))).isEmpty())
    }

    @Test
    fun exactPageBoundaryReadsAnEmptyFinalPage() = runBlocking {
        val offsets = mutableListOf<Int>()
        val source = client(2) { from, _ ->
            offsets.add(from)
            success(if (from == 1) listOf(attempt(2), attempt(1)) else emptyList())
        }
        assertEquals(listOf(2L, 1L), source.getSubmissionHistory("student").map { it.id })
        assertEquals(listOf(1, 3), offsets)
    }

    @Test
    fun overlappingPagesKeepOneCopyPerIdInApiOrder() = runBlocking {
        val source = client(2) { from, _ ->
            success(when (from) {
                1 -> listOf(attempt(3), attempt(2))
                3 -> listOf(attempt(2), attempt(1))
                else -> emptyList()
            })
        }
        assertEquals(listOf(3L, 2L, 1L), source.getSubmissionHistory("student").map { it.id })
    }

    @Test
    fun conflictingVerdictsAcrossPagesAreNotResolvedByArrivalOrder() {
        for ((first, last) in listOf("OK" to "WRONG_ANSWER", "WRONG_ANSWER" to "OK")) {
            val source = client(2) { from, _ ->
                success(if (from == 1) listOf(attempt(3), attempt(2, first)) else listOf(attempt(2, last)))
            }
            assertThrows(SubmissionHistoryException::class.java) {
                runBlocking { source.getSubmissionHistory("student") }
            }
        }
    }

    @Test
    fun practiceQueueChangesOnlyAfterThePageElevenAcceptanceIsVerified() = runBlocking {
        val owner = "Ada"
        val author = SubmissionParty("PRACTICE", listOf(PartyMember(owner)), null)
        val contests = listOf(Contest(123, "FINISHED", "Past round", 10, 60))
        fun event(id: Int, verdict: String) = attempt(id, verdict).copy(
            author = author, creationTimeSeconds = 100L + id, contestId = 123, testset = "TESTS"
        )
        val storage = mutableMapOf<String, String>()
        val queue = RetryQueue(PracticeProfile(owner), { storage[it] }, { k, v -> storage[k] = v }, { 20000 })
        val prior = PracticeEvidence.from(owner, listOf(event(2, "WRONG_ANSWER")), contests, 15000)
        assertTrue(queue.savePractice(prior, problem))
        val saved = storage.toMap()
        val entries = (10001 downTo 2).map { event(it, "WRONG_ANSWER") } + event(1, "OK")
        var interrupted = true
        val source = client(1000, contests) { from, count ->
            if (from == 10001 && interrupted) throw IOException("Page 11 unavailable")
            success(entries.drop(from - 1).take(count))
        }
        suspend fun refresh() {
            val history = source.getSubmissionHistory(owner)
            val catalog = source.getRegularContests()
            queue.reconcile(ContestReview.from(owner, history, catalog, 22000), 22000,
                PracticeEvidence.from(owner, history, catalog, 22000))
        }
        try {
            refresh()
            error("Partial history must fail")
        } catch (_: IOException) {
            assertEquals(saved, storage)
        }
        interrupted = false
        refresh()
        val result = queue.read().single()
        assertEquals(ReviewOutcome.LATER, result.outcome)
        assertEquals(1L, result.acceptedSubmissionId)
        assertEquals(101L, result.acceptedAt)
        assertEquals(22000L, result.checkedAt)
        assertEquals(20000L, result.savedAt)
    }

    @Test
    fun laterPageFailureDoesNotReturnAPartialHistory() {
        val source = client(1) { from, _ ->
            if (from == 1) success(listOf(attempt(2)))
            else Response.success(CFResponse("FAILED", null, "Retry later"))
        }
        val error = assertThrows(SubmissionHistoryException::class.java) {
            runBlocking { source.getSubmissionHistory("student") }
        }
        assertEquals("Retry later", error.message)
    }

    @Test
    fun repeatedFullPageFailsInsteadOfLoopingForever() {
        val source = client(1) { _, _ -> success(listOf(attempt(2))) }
        assertThrows(SubmissionHistoryException::class.java) {
            runBlocking { source.getSubmissionHistory("student") }
        }
    }

    @Test
    fun cancellingAPageCancelsTheHistory() {
        val source = client(1) { _, _ -> throw CancellationException("Left screen") }
        assertThrows(CancellationException::class.java) {
            runBlocking { source.getSubmissionHistory("student") }
        }
    }
}
