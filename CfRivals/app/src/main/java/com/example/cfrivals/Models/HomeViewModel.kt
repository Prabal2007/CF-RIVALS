package com.example.cfrivals.Models

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.cfrivals.Api.RetrofitClient

internal class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val result = MutableLiveData<HomeState>()
    val state: LiveData<HomeState> = result

    private val session = HomeSession(
        scope = viewModelScope,
        currentVersion = { profile ->
            prefs.getLong(SESSION_VERSION, 0).takeIf { PracticeProfile.read(prefs) == profile }
        },
        client = { RetrofitClient.instance },
        publish = { result.value = it }
    )

    var loader: (suspend (PracticeProfile) -> HomeComparison)? by session::loader

    fun load(profile: PracticeProfile, retry: Boolean = false) = session.load(profile, retry)
}
