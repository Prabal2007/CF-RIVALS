package com.example.cfrivals.Models

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class RatingLoad(
    val handle: String,
    val events: List<RatingEvent>? = null,
    val loading: Boolean = false,
    val failed: Boolean = false
)

internal data class RatingScreen(val owner: RatingLoad, val rival: RatingLoad? = null)

/** Only the current profile's two public histories are retained. Each can fail independently. */
internal class RatingSession(
    private val scope: CoroutineScope,
    private val history: suspend (String) -> List<RatingChange>,
    private val catalog: suspend () -> List<Contest>,
    private val onState: (RatingScreen) -> Unit,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
    private val worker: CoroutineDispatcher = Dispatchers.Default
) {
    private class Series(val handle: String) {
        var state = RatingLoad(handle)
        var job: Job? = null

        fun stop() {
            job?.cancel()
            state = state.copy(loading = false)
        }
    }

    private var owner: Series? = null
    private var rival: Series? = null
    private var comparing = false
    private val catalogLock = Mutex()
    private var contests = emptyList<Contest>()
    private var checkedCatalog = false

    private fun reset() {
        owner?.stop()
        rival?.stop()
        owner = null
        rival = null
        comparing = false
        contests = emptyList()
        checkedCatalog = false
    }

    fun clearSession() {
        reset()
        onState(RatingScreen(RatingLoad("")))
    }

    fun load(profile: PracticeProfile, compare: Boolean, refresh: Boolean = false) {
        val handle = profile.handle.orEmpty().trim()
        if (profile.demo || handle.isEmpty() || owner?.handle != handle) {
            reset()
        }
        if (profile.demo) return onState(ratingDemo(compare))
        if (handle.isEmpty()) return onState(RatingScreen(RatingLoad(handle, failed = true)))

        val other = profile.rival?.trim()?.takeIf { it.isNotEmpty() && !it.equals(handle, true) }
        if (owner == null) owner = Series(handle)
        if (rival?.handle != other) {
            rival?.stop()
            rival = other?.let { Series(it) }
        }
        comparing = compare && rival != null
        if (!comparing) rival?.stop()
        if (refresh) checkedCatalog = false

        val requested = listOfNotNull(owner, rival.takeIf { comparing }).filter {
            !it.state.loading && (refresh || it.state.events == null)
        }
        for (series in requested) {
            series.state = series.state.copy(loading = true, failed = false)
        }
        publish()
        for (series in requested) fetch(series)
    }

    private fun publish() {
        val mine = owner ?: return
        onState(RatingScreen(mine.state, rival?.state.takeIf { comparing }))
    }

    private fun fetch(series: Series) {
        series.job = scope.launch {
            series.state = try {
                val changes = history(series.handle)
                ensureActive()
                val rounds = if (changes.isEmpty()) emptyList() else contestDates()
                val events = withContext(worker) {
                    RatingHistory.from(series.handle, changes, rounds, clock())
                }
                ensureActive()
                RatingLoad(series.handle, events)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                ensureActive()
                series.state.copy(loading = false, failed = true)
            }
            publish()
        }
    }

    // Share one catalog attempt across both handles. Keep verified starts during an outage.
    private suspend fun contestDates(): List<Contest> = catalogLock.withLock {
        if (!checkedCatalog) {
            try {
                val latest = catalog()
                currentCoroutineContext().ensureActive()
                contests = latest
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                // Missing dates are individually marked as rating updates.
            }
            checkedCatalog = true
        }
        contests
    }
}
