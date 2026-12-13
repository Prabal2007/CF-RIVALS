package com.example.cfrivals.Models

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cfrivals.Api.RetrofitClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ProgressLoad(
    val snapshot: WeeklyProgress? = null,
    val loading: Boolean = false,
    val failed: Boolean = false
)

class WeeklyProgressViewModel : ViewModel() {
    private val result = MutableLiveData(ProgressLoad())
    val state: LiveData<ProgressLoad> = result
    private var owner: String? = null
    private var job: Job? = null

    fun load(profile: PracticeProfile, refresh: Boolean = false) {
        val key = if (profile.demo) "demo" else "handle/${profile.handle}"
        val previous = if (key == owner) result.value?.snapshot else null
        if (key == owner && !refresh && (previous != null || job?.isActive == true)) return
        job?.cancel()
        owner = key
        if (profile.demo) {
            result.value = ProgressLoad(snapshot = weeklyDemo(System.currentTimeMillis() / 1000))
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
                val finished = if (history.any { it.verdict == "OK" }) client.getFinishedContestIds() else emptySet()
                val graph = withContext(Dispatchers.Default) {
                    WeeklyProgress.from(handle, history, finished, System.currentTimeMillis() / 1000)
                }
                result.value = ProgressLoad(snapshot = graph)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                result.value = ProgressLoad(previous, failed = true)
            }
        }
    }
}
