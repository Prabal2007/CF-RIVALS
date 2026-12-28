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
    private var cachedRival: ComparisonLoad? = null
    private var state = ProgressLoad()
        set(value) {
            field = value
            onState(value)
        }

    fun clearSession() {
        ownerJob?.cancel()
        rivalJob?.cancel()
        ownerJob = null
        rivalJob = null
        active = null
        contests = null
        cachedRival = null
        state = ProgressLoad()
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
            val demo = DemoPractice(now)
            val snapshot = ProgressSnapshot(demo.weekly, demo.review, now, demo.topics, demo.practice, demo.levels)
            publish(profile, snapshot, null, comparison.enabled)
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
                ensureActive()
                // Empty histories can still use a verified challenge. A missing catalog in
                // that case should not hide the student's known empty graph.
                val rounds = try {
                    readCatalog()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    if (submissions.isNotEmpty() || previous != null) throw error
                    null
                }
                val snapshot = withContext(worker) {
                    val now = clock()
                    ProgressSnapshot(
                        weekly = WeeklyProgress.fromCatalog(handle, submissions, rounds.orEmpty(), now),
                        review = ContestReview.from(handle, submissions, rounds.orEmpty(), now),
                        checkedAt = now,
                        topics = topics(handle, submissions, rounds.orEmpty(), now),
                        // Tags and official entries are optional. Even untagged practice-only
                        // records can verify a saved problem after a complete import.
                        practice = PracticeEvidence.from(handle, submissions, rounds.orEmpty(), now),
                        levels = if (rounds == null) LevelHistory(incomplete = true)
                            else levels(handle, submissions, rounds, now)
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

    private suspend fun readCatalog(): List<Contest> {
        val rounds = catalog()
        check(rounds.isNotEmpty())
        // Conflicting rows must not let response order decide whether a retry is solved.
        return withContext(worker) {
            rounds.roundsById().values.map { checkNotNull(it) }
        }
    }

    private fun publish(
        profile: PracticeProfile, snapshot: ProgressSnapshot, rounds: List<Contest>?, enabled: Boolean
    ) {
        // Only a successful owner refresh can reconcile the local queue.
        if (profile.demo || !rounds.isNullOrEmpty()) onOwner(profile, snapshot)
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
        val cached = cachedRival
        if (!refresh && cached != null) {
            state = state.copy(comparison = cached)
        } else if (snapshot == null || state.loading) {
            state = state.copy(comparison = ComparisonLoad(enabled = true, failed = state.failed))
        } else {
            loadRival(snapshot)
        }
    }

    private fun loadRival(snapshot: ProgressSnapshot) {
        val profile = active ?: return
        if (profile.demo) {
            val demo = DemoPractice(snapshot.checkedAt, rival = true)
            showRival(
                ComparisonLoad(
                    enabled = true,
                    weekly = demo.weekly,
                    topics = demo.topics,
                    review = demo.review,
                    levels = demo.levels
                )
            )
            return
        }
        val handle = profile.rival ?: return
        cachedRival = null
        state = state.copy(comparison = ComparisonLoad(enabled = true, loading = true))
        rivalJob = scope.launch {
            try {
                val submissions = history(handle)
                ensureActive()
                // An empty owner's optional catalog lookup might have failed.
                val rounds = contests ?: if (submissions.isEmpty()) emptyList() else readCatalog()
                val comparison = withContext(worker) {
                    ComparisonLoad(
                        enabled = true,
                        weekly = WeeklyProgress.fromCatalog(handle, submissions, rounds, snapshot.checkedAt, clock()),
                        topics = topics(handle, submissions, rounds, snapshot.checkedAt),
                        review = rivalReview(handle, submissions, rounds, snapshot.checkedAt),
                        levels = levels(handle, submissions, rounds, snapshot.checkedAt)
                    )
                }
                ensureActive()
                showRival(comparison)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                ensureActive()
                state = state.copy(comparison = ComparisonLoad(enabled = true, failed = true))
            }
        }
    }

    private fun showRival(comparison: ComparisonLoad) {
        cachedRival = comparison
        state = state.copy(comparison = comparison)
    }

    private fun rivalReview(
        handle: String, submissions: List<Submission>, rounds: List<Contest>, cutoff: Long
    ): ContestReview = try {
        // A rival may be fetched days later. New practice solves must neither change
        // the older comparison nor appear as conflicting evidence in that snapshot.
        val observed = submissions.filter { it.creationTimeSeconds <= cutoff }
        ContestReview.from(handle, observed, rounds, cutoff)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: RuntimeException) {
        // An unreadable round is not evidence that the rival did not participate.
        ContestReview(emptyList(), incomplete = true)
    }

    private fun levels(
        handle: String, submissions: List<Submission>, rounds: List<Contest>, cutoff: Long
    ): LevelHistory = try {
        LevelHistory.from(handle, submissions, rounds, cutoff)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: RuntimeException) {
        LevelHistory(incomplete = true)
    }

    private fun topics(
        handle: String, submissions: List<Submission>, rounds: List<Contest>, cutoff: Long
    ): TopicHistory = try {
        TopicHistory.from(handle, submissions, rounds, cutoff)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: RuntimeException) {
        // Malformed topic metadata must not erase a verified weekly graph or review.
        TopicHistory(emptyList(), incomplete = true)
    }
}
