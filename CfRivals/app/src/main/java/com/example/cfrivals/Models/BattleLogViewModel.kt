package com.example.cfrivals.Models

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cfrivals.Api.RetrofitClient

class BattleLogViewModel : ViewModel() {
    private val result = MutableLiveData<PracticeState>()
    val state: LiveData<PracticeState> = result
    internal var loader: (suspend (PracticeProfile, Boolean) -> List<Problem>)? = null

    private val session = BattleLogSession(
        scope = viewModelScope,
        loadProblems = { profile, refresh ->
            loader?.invoke(profile, refresh)?.let { BattleResult(it) }
                ?: readBattleLog(profile, refresh, RetrofitClient.instance)
        },
        onState = { result.value = it }
    )

    fun load(profile: PracticeProfile, refresh: Boolean = false) = session.load(profile, refresh)

    fun cancel() = session.cancel()
}
