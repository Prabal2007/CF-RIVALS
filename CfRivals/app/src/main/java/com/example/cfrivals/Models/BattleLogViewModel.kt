package com.example.cfrivals.Models

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.cfrivals.Api.RetrofitClient

class BattleLogViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val result = MutableLiveData<PracticeState>()
    val state: LiveData<PracticeState> = result
    internal var loader: (suspend (PracticeProfile, Boolean) -> BattleResult)? = null

    private val session = BattleLogSession(
        scope = viewModelScope,
        loadProblems = { profile, refresh ->
            loader?.invoke(profile, refresh)
                ?: readBattleLog(profile, refresh, RetrofitClient.instance)
        },
        onState = { result.value = it },
        cache = SoloFile(app),
        currentVersion = { profile ->
            prefs.getLong(SESSION_VERSION, 0).takeIf { PracticeProfile.read(prefs) == profile }
        }
    )

    fun load(profile: PracticeProfile, refresh: Boolean = false) = session.load(profile, refresh)

    fun cancel() = session.cancel()
}
