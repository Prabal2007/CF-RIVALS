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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class HomeComparison(
    val me: User,
    val rival: User,
    val mySolved: Int,
    val rivalSolved: Int,
    val myCountUncertain: Boolean = false,
    val rivalCountUncertain: Boolean = false,
    val excluded: Boolean = false
) {
    val uncertain get() = myCountUncertain || rivalCountUncertain
}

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
        val (me, rival, solves) = CFSessionCache.read(profile, retry, client, worker, current)
        return HomeComparison(
            me, rival, solves.mySolved, solves.rivalSolved,
            myCountUncertain = solves.myCountUncertain,
            rivalCountUncertain = solves.rivalCountUncertain,
            excluded = solves.excluded
        )
    }
}
