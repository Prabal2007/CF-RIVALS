package com.example.cfrivals.Models

import com.example.cfrivals.Api.CodeforcesClient
import com.example.cfrivals.Api.SubmissionHistoryException
import com.google.gson.stream.MalformedJsonException
import java.io.EOFException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class HomeComparison(val me: User, val rival: User, val mySolved: Int, val rivalSolved: Int)

internal enum class HomePhase { LOADING, READY, OFFLINE, UNAVAILABLE }

internal data class HomeState(
    val profile: PracticeProfile,
    val phase: HomePhase,
    val comparison: HomeComparison? = null
)

/** A retained read belongs to one pair and one session, even when the same handles are re-entered. */
internal class HomeSession(
    private val scope: CoroutineScope,
    private val currentVersion: (PracticeProfile) -> Long?,
    private val client: () -> CodeforcesClient,
    private val publish: (HomeState) -> Unit,
    private val worker: CoroutineDispatcher = Dispatchers.Default
) {
    var loader: (suspend (PracticeProfile) -> HomeComparison)? = null
    private var version: Long? = null
    private var request: Job? = null
    private var state: HomeState? = null
        set(value) {
            field = value
            if (value != null) publish(value)
        }

    fun load(profile: PracticeProfile, retry: Boolean = false) {
        val stamp = currentVersion(profile) ?: return
        val previous = state?.takeIf { it.profile == profile && version == stamp }
        if (previous != null && (!retry || previous.phase == HomePhase.LOADING)) return
        request?.cancel()
        version = stamp
        if (!profile.isPair || profile.handle.equals(profile.rival, ignoreCase = true)) {
            state = HomeState(profile, HomePhase.UNAVAILABLE)
            return
        }

        fun current() = currentVersion(profile) == stamp
        val pending = scope.launch(start = CoroutineStart.LAZY) {
            val comparison = try {
                loader?.invoke(profile) ?: read(profile, retry, ::current)
            } catch (cancel: CancellationException) {
                if (isActive && current()) state = HomeState(profile, HomePhase.UNAVAILABLE)
                throw cancel
            } catch (failure: Exception) {
                ensureActive()
                val phase = when (failure) {
                    is SubmissionHistoryException, is EOFException, is MalformedJsonException -> HomePhase.UNAVAILABLE
                    is IOException -> HomePhase.OFFLINE
                    else -> HomePhase.UNAVAILABLE
                }
                if (current()) state = HomeState(profile, phase)
                return@launch
            }
            ensureActive()
            if (current()) state = HomeState(profile, HomePhase.READY, comparison)
        }
        request = pending
        state = HomeState(profile, HomePhase.LOADING)
        pending.start()
    }

    private suspend fun read(profile: PracticeProfile, retry: Boolean, current: () -> Boolean): HomeComparison {
        val owner = requireNotNull(profile.handle)
        val other = requireNotNull(profile.rival)
        if (!retry && CFSessionCache.isValidFor(owner, other)) {
            return count(
                requireNotNull(CFSessionCache.myUser), requireNotNull(CFSessionCache.rivalUser),
                requireNotNull(CFSessionCache.mySubmissions), requireNotNull(CFSessionCache.rivalSubmissions)
            )
        }

        val api = client()
        val response = api.getUsers("$owner;$other")
        currentCoroutineContext().ensureActive()
        val body = response.body()
        check(response.isSuccessful && body?.status == "OK")
        val rows: List<User?> = requireNotNull(body?.result)
        check(rows.size == 2)
        fun matching(handle: String) = requireNotNull(rows.singleOrNull {
            it?.handle.equals(handle, ignoreCase = true)
        })
        val me = matching(owner)
        val rival = matching(other)
        if (!current()) throw CancellationException()
        val mine = api.getSubmissionHistory(me.handle)
        currentCoroutineContext().ensureActive()
        if (!current()) throw CancellationException()
        val theirs = api.getSubmissionHistory(rival.handle)
        val result = count(me, rival, mine, theirs)
        // Only complete, still-current reads may update the cache shared with Battle Log.
        currentCoroutineContext().ensureActive()
        if (current()) {
            CFSessionCache.saveSubmissions(owner, other, mine, theirs)
            CFSessionCache.myUser = me
            CFSessionCache.rivalUser = rival
        }
        return result
    }

    private suspend fun count(
        me: User, rival: User, mine: List<Submission>, theirs: List<Submission>
    ): HomeComparison = withContext(worker) {
        HomeComparison(
            me, rival,
            SolvedProblemCalculator.countUniqueSolvedProblems(mine),
            SolvedProblemCalculator.countUniqueSolvedProblems(theirs)
        )
    }
}
