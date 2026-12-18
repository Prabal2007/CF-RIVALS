package com.example.cfrivals.Models

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cfrivals.Api.RetrofitClient

internal class RatingViewModel : ViewModel() {
    private val result = MutableLiveData<RatingScreen>()
    val state: LiveData<RatingScreen> = result

    private val session = RatingSession(
        scope = viewModelScope,
        history = { RetrofitClient.instance.getRatingChanges(it) },
        catalog = { RetrofitClient.instance.getRegularContests() },
        onState = { result.value = it }
    )

    fun clearSession() = session.clearSession()

    fun load(profile: PracticeProfile, compare: Boolean, refresh: Boolean = false) =
        session.load(profile, compare, refresh)
}
