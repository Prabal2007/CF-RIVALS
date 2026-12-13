package com.example.cfrivals.Models

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cfrivals.Api.RetrofitClient
import com.example.cfrivals.Api.SubmissionHistoryException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PracticeState {
    data object Loading : PracticeState
    data class Ready(val problems: List<Problem>) : PracticeState
    data class Failed(val message: String) : PracticeState
}

class BattleLogViewModel : ViewModel() {
    private val result = MutableLiveData<PracticeState>(PracticeState.Loading)
    val state: LiveData<PracticeState> = result
    private var loadedProfile: PracticeProfile? = null
    private var request: Job? = null

    fun load(profile: PracticeProfile, refresh: Boolean = false) {
        if (loadedProfile == profile && !refresh && (result.value is PracticeState.Ready || request?.isActive == true)) return
        request?.cancel()
        loadedProfile = profile
        if (profile.demo) {
            result.value = PracticeState.Ready(SoloPractice.sample())
            return
        }
        val mine = profile.handle ?: return
        result.value = PracticeState.Loading
        request = viewModelScope.launch {
            try {
                val client = RetrofitClient.instance
                val rival = profile.rival
                val problems = if (rival == null) {
                    val history = client.getSubmissionHistory(mine)
                    val finished = if (history.isEmpty()) emptySet() else client.getFinishedContestIds()
                    withContext(Dispatchers.Default) { SoloPractice.unfinished(mine, history, finished) }
                } else {
                    val histories = if (!refresh && CFSessionCache.isValidFor(mine, rival)) {
                        requireNotNull(CFSessionCache.mySubmissions) to requireNotNull(CFSessionCache.rivalSubmissions)
                    } else {
                        val mineHistory = client.getSubmissionHistory(mine)
                        val rivalHistory = client.getSubmissionHistory(rival)
                        CFSessionCache.saveSubmissions(mine, rival, mineHistory, rivalHistory)
                        mineHistory to rivalHistory
                    }
                    withContext(Dispatchers.Default) {
                        BattleLogCalculator.problemsToCatchUp(histories.first, histories.second)
                    }
                }
                result.value = PracticeState.Ready(problems)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                val message = when (failure) {
                    is SubmissionHistoryException -> failure.message ?: "Could not load practice."
                    is java.net.SocketTimeoutException -> "Codeforces timed out. Try again."
                    else -> "Could not load practice from Codeforces. Check your connection and retry."
                }
                result.value = PracticeState.Failed(message)
            }
        }
    }
}
