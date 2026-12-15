package com.example.cfrivals.Models

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One owner's progress, with an optional comparison tied to that exact snapshot. */
internal class WeeklyProgressSession(
    private val scope: CoroutineScope,
    private val history: suspend (String) -> List<Submission>,
    private val catalog: suspend () -> List<Contest>,
    private val onOwner: (PracticeProfile, ProgressSnapshot) -> Unit,
    private val onState: (ProgressLoad) -> Unit,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
    private val worker: CoroutineDispatcher = Dispatchers.Default
) {
    private var active: PracticeProfile? = null
    private var ownerJob: Job? = null
    private var rivalJob: Job? = null
    private var contests: List<Contest>? = null
    private var cachedRival: WeeklyProgress? = null
    private var state = ProgressLoad()
        set(value) {
            field = value
            onState(value)
        }

    fun load(profile: PracticeProfile, refresh: Boolean = false) {
        val sameOwner = active?.demo == profile.demo && active?.handle == profile.handle
        val changed = active != profile
        active = profile
        if (changed) {
            rivalJob?.cancel()
            cachedRival = null
            if (sameOwner) state = state.copy(comparison = ComparisonLoad())
        }
        if (sameOwner && !refresh && (state.snapshot != null || state.loading)) return

        ownerJob?.cancel()
        rivalJob?.cancel()
        if (!sameOwner) contests = null
        val previous = if (sameOwner) state.snapshot else null
        val comparison = if (sameOwner) state.comparison.copy(loading = false) else ComparisonLoad()
        if (profile.demo) {
            val now = clock()
            publish(profile, ProgressSnapshot(weeklyDemo(now), contestDemo(now), now), null, comparison.enabled)
            return
        }
        val handle = profile.handle
        if (handle == null) {
            state = ProgressLoad(failed = true)
            return
        }
        state = ProgressLoad(previous, loading = true, comparison = comparison)
        ownerJob = scope.launch {
            try {
                val submissions = history(handle)
                val rounds = if (submissions.isEmpty()) null else catalog()
                val snapshot = withContext(worker) {
                    val now = clock()
                    ProgressSnapshot(
                        WeeklyProgress.fromCatalog(handle, submissions, rounds.orEmpty(), now),
                        ContestReview.from(handle, submissions, rounds.orEmpty(), now), now
                    )
                }
                ensureActive()
                publish(profile, snapshot, rounds, state.comparison.enabled)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                ensureActive()
                val prior = state.comparison
                state = ProgressLoad(previous, failed = true, comparison = prior.copy(
                    loading = false, failed = prior.enabled && prior.weekly == null
                ))
            }
        }
    }

    private fun publish(
        profile: PracticeProfile, snapshot: ProgressSnapshot, rounds: List<Contest>?, enabled: Boolean
    ) {
        // Only a successful owner refresh can reconcile the local queue.
        onOwner(profile, snapshot)
        contests = rounds
        cachedRival = null
        state = ProgressLoad(snapshot, comparison = ComparisonLoad(enabled = enabled))
        if (enabled) loadRival(snapshot)
    }

    fun compare(profile: PracticeProfile, enabled: Boolean, refresh: Boolean = false) {
        if (active != profile) load(profile)
        if (!enabled || (!profile.demo && !profile.isPair)) {
            rivalJob?.cancel()
            state = state.copy(comparison = ComparisonLoad())
            return
        }
        if (!refresh && state.comparison.enabled && state.comparison.loading) return
        rivalJob?.cancel()
        val snapshot = state.snapshot
        if (!refresh && cachedRival != null) {
            state = state.copy(comparison = ComparisonLoad(enabled = true, weekly = cachedRival))
        } else if (snapshot == null || state.loading) {
            state = state.copy(comparison = ComparisonLoad(enabled = true, failed = state.failed))
        } else {
            loadRival(snapshot)
        }
    }

    private fun loadRival(snapshot: ProgressSnapshot) {
        val profile = active ?: return
        if (profile.demo) {
            showRival(weeklyRivalDemo(snapshot.checkedAt))
            return
        }
        val handle = profile.rival ?: return
        cachedRival = null
        state = state.copy(comparison = ComparisonLoad(enabled = true, loading = true))
        rivalJob = scope.launch {
            try {
                val submissions = history(handle)
                // A verified empty owner history needs no catalog until the rival has records.
                val rounds = contests ?: if (submissions.isEmpty()) emptyList() else catalog()
                val weekly = withContext(worker) {
                    WeeklyProgress.fromCatalog(handle, submissions, rounds, snapshot.checkedAt, clock())
                }
                ensureActive()
                showRival(weekly)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                ensureActive()
                state = state.copy(comparison = ComparisonLoad(enabled = true, failed = true))
            }
        }
    }

    private fun showRival(weekly: WeeklyProgress) {
        cachedRival = weekly
        state = state.copy(comparison = ComparisonLoad(enabled = true, weekly = weekly))
    }
}
