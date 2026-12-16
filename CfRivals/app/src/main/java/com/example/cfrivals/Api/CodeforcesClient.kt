package com.example.cfrivals.Api

import com.example.cfrivals.Models.Contest
import com.example.cfrivals.Models.RatingChange
import com.example.cfrivals.Models.Submission
import java.io.IOException
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SubmissionHistoryException(message: String) : IOException(message)

class CodeforcesClient(
    private val api: CodeforcesApi,
    private val minIntervalMillis: Long = 2_000,
    private val pageSize: Int = 1_000
) {
    private val requestLock = Mutex()
    private var lastStart: TimeMark? = null

    init {
        require(minIntervalMillis >= 0 && pageSize > 0)
    }

    private suspend fun <T> paced(request: suspend () -> T): T = requestLock.withLock {
        lastStart?.let { delay(minIntervalMillis - it.elapsedNow().inWholeMilliseconds) }
        lastStart = TimeSource.Monotonic.markNow()
        request()
    }

    suspend fun getUsers(handles: String) = paced { api.getUsers(handles) }

    suspend fun getRatingChanges(handle: String): List<RatingChange> {
        val response = paced { api.getRatingChanges(handle) }
        val body = response.body()
        val changes = body?.result
        if (!response.isSuccessful || body?.status != "OK" || changes == null) {
            throw IOException("Could not load rating history for $handle.")
        }
        return changes
    }

    suspend fun getFinishedContestIds(): Set<Int> =
        getRegularContests().filter { it.phase == "FINISHED" }.mapTo(mutableSetOf()) { it.id }

    suspend fun getRegularContests(): List<Contest> {
        val response = paced { api.getContests(gym = false) }
        val body = response.body()
        val contests = body?.result
        if (!response.isSuccessful || body?.status != "OK" || contests == null) {
            throw SubmissionHistoryException("Could not verify finished contests. Please retry.")
        }
        return contests
    }

    suspend fun getSubmissionHistory(handle: String): List<Submission> {
        val submissions = linkedMapOf<Long, Submission>()
        var from = 1
        while (true) {
            val response = paced { api.getStatus(handle, from, pageSize) }
            val body = response.body()
            val page = body?.result
            if (!response.isSuccessful || body?.status != "OK" || page == null) {
                throw SubmissionHistoryException(body?.comment ?: "Could not load submission history for $handle.")
            }

            val previousSize = submissions.size
            for (submission in page) {
                val previous = submissions.putIfAbsent(submission.id, submission)
                // A verdict can change while pages overlap. Never publish a mixed
                // history that might reopen a solved problem on the owner's device.
                if (previous != null && previous != submission) {
                    throw SubmissionHistoryException("Submission changed while loading. Please retry.")
                }
            }
            if (page.size < pageSize) return submissions.values.toList()
            if (submissions.size == previousSize) {
                throw SubmissionHistoryException("Submission history shifted while loading. Please retry.")
            }
            from += page.size
        }
    }
}
