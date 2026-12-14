package com.example.cfrivals.Models

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.cfrivals.Api.RetrofitClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ProgressSnapshot(val weekly: WeeklyProgress, val review: ContestReview, val checkedAt: Long)

data class ProgressLoad(
    val snapshot: ProgressSnapshot? = null,
    val loading: Boolean = false,
    val failed: Boolean = false
)

class WeeklyProgressViewModel(application: Application) : AndroidViewModel(application) {
    private val result = MutableLiveData(ProgressLoad())
    val state: LiveData<ProgressLoad> = result
    private var owner: String? = null
    private var job: Job? = null

    // Only a successful, fully paged refresh can change saved outcomes. Re-rendering
    // an older snapshot (after a failed refresh or rotation) must not renew its age.
    private fun publish(profile: PracticeProfile, snapshot: ProgressSnapshot) {
        RetryQueue(getApplication(), profile).reconcile(snapshot.review, snapshot.checkedAt)
        result.value = ProgressLoad(snapshot)
    }

    fun load(profile: PracticeProfile, refresh: Boolean = false) {
        val key = if (profile.demo) "demo" else "handle/${profile.handle}"
        val previous = if (key == owner) result.value?.snapshot else null
        if (key == owner && !refresh && (previous != null || job?.isActive == true)) return
        job?.cancel()
        owner = key
        if (profile.demo) {
            val now = System.currentTimeMillis() / 1000
            publish(profile, ProgressSnapshot(weeklyDemo(now), contestDemo(now), now))
            return
        }
        val handle = profile.handle
        if (handle == null) {
            result.value = ProgressLoad(failed = true)
            return
        }
        result.value = ProgressLoad(previous, loading = true)
        job = viewModelScope.launch {
            try {
                val client = RetrofitClient.instance
                val history = client.getSubmissionHistory(handle)
                val contests = if (history.isEmpty()) emptyList() else client.getRegularContests()
                val snapshot = withContext(Dispatchers.Default) {
                    val now = System.currentTimeMillis() / 1000
                    val finished = contests.filter { it.phase == "FINISHED" }.mapTo(mutableSetOf()) { it.id }
                    ProgressSnapshot(
                        WeeklyProgress.from(handle, history, finished, now),
                        ContestReview.from(handle, history, contests, now), now
                    )
                }
                publish(profile, snapshot)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                result.value = ProgressLoad(previous, failed = true)
            }
        }
    }
}
