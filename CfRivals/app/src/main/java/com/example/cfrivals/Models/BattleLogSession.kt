package com.example.cfrivals.Models

import com.example.cfrivals.Api.CodeforcesClient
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

enum class BattlePhase { LOADING, READY, FAILED, CANCELLED }

data class PracticeState(
    val profile: PracticeProfile,
    val phase: BattlePhase,
    // null means we have no verified result. An empty list is a successful check.
    val problems: List<Problem>? = null
)

/** One in-flight read and at most one complete list, scoped to this Battle Log. */
internal class BattleLogSession(
    private val scope: CoroutineScope,
    private val loadProblems: suspend (PracticeProfile, Boolean) -> List<Problem>,
    private val onState: (PracticeState) -> Unit
) {
    private var request: Job? = null
    private var state: PracticeState? = null
        set(value) {
            field = value
            if (value != null) onState(value)
        }

    fun load(profile: PracticeProfile, refresh: Boolean = false) {
        val previous = state?.takeIf { it.profile == profile }
        // Reattaching after rotation must never restart an interrupted load.
        if (previous != null && (!refresh || previous.phase == BattlePhase.LOADING)) return
        request?.cancel()
        request = null
        if (profile.demo) {
            state = PracticeState(profile, BattlePhase.READY, SoloPractice.sample())
            return
        }
        if (!profile.isReady) {
            state = PracticeState(profile, BattlePhase.CANCELLED)
            return
        }

        val loading = PracticeState(profile, BattlePhase.LOADING, previous?.problems)
        // Install the job before publishing so even an immediate Cancel is effective.
        val pending = scope.launch(start = CoroutineStart.LAZY) {
            val problems = try {
                loadProblems(profile, refresh)
            } catch (cancel: CancellationException) {
                // A reader may cancel itself. A cancelled job already has a caller
                // handling the new state (stop, profile change, or scope teardown).
                if (isActive) state = loading.copy(phase = BattlePhase.CANCELLED)
                throw cancel
            } catch (_: Exception) {
                ensureActive()
                state = loading.copy(phase = BattlePhase.FAILED)
                return@launch
            }
            ensureActive()
            state = PracticeState(profile, BattlePhase.READY, problems)
        }
        request = pending
        state = loading
        pending.start()
    }

    fun cancel() {
        val loading = state?.takeIf { it.phase == BattlePhase.LOADING } ?: return
        request?.cancel()
        request = null
        state = loading.copy(phase = BattlePhase.CANCELLED)
    }
}

internal suspend fun readBattleLog(
    profile: PracticeProfile,
    refresh: Boolean,
    client: CodeforcesClient,
    worker: CoroutineDispatcher = Dispatchers.Default
): List<Problem> {
    val mine = requireNotNull(profile.handle)
    val rival = profile.rival
    if (rival == null) {
        val history = client.getSubmissionHistory(mine)
        currentCoroutineContext().ensureActive()
        if (history.isEmpty()) return emptyList()
        val finished = client.getFinishedContestIds()
        return withContext(worker) { SoloPractice.unfinished(mine, history, finished) }
    }

    val cached = !refresh && CFSessionCache.isValidFor(mine, rival)
    val mineHistory = if (cached) requireNotNull(CFSessionCache.mySubmissions)
        else client.getSubmissionHistory(mine)
    currentCoroutineContext().ensureActive()
    val rivalHistory = if (cached) requireNotNull(CFSessionCache.rivalSubmissions)
        else client.getSubmissionHistory(rival)
    val problems = withContext(worker) {
        BattleLogCalculator.problemsToCatchUp(mineHistory, rivalHistory)
    }
    // Only a complete, still-current comparison may replace Home's cached histories.
    currentCoroutineContext().ensureActive()
    if (!cached) CFSessionCache.saveSubmissions(mine, rival, mineHistory, rivalHistory)
    return problems
}
