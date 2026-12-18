package com.example.cfrivals.Models

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.cfrivals.Api.RetrofitClient

data class ProgressSnapshot(
    val weekly: WeeklyProgress,
    val review: ContestReview,
    val checkedAt: Long,
    val topics: TopicHistory = TopicHistory(emptyList()),
    val practice: PracticeEvidence? = null,
    val levels: LevelHistory = LevelHistory(incomplete = true)
)

data class ComparisonLoad(
    val enabled: Boolean = false,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val weekly: WeeklyProgress? = null,
    val topics: TopicHistory? = null,
    val review: ContestReview? = null,
    val levels: LevelHistory? = null
)

data class ProgressLoad(
    val snapshot: ProgressSnapshot? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val comparison: ComparisonLoad = ComparisonLoad()
)

class WeeklyProgressViewModel(application: Application) : AndroidViewModel(application) {
    private val result = MutableLiveData(ProgressLoad())
    val state: LiveData<ProgressLoad> = result
    private val session = WeeklyProgressSession(
        scope = viewModelScope,
        history = { RetrofitClient.instance.getSubmissionHistory(it) },
        catalog = { RetrofitClient.instance.getRegularContests() },
        onOwner = { profile, snapshot ->
            RetryQueue(application, profile).reconcile(
                snapshot.review, snapshot.checkedAt, snapshot.practice, snapshot.levels
            )
        },
        onState = { result.value = it }
    )

    fun clearSession() = session.clearSession()

    fun load(profile: PracticeProfile, refresh: Boolean = false) = session.load(profile, refresh)

    fun compare(profile: PracticeProfile, enabled: Boolean, refresh: Boolean = false) =
        session.compare(profile, enabled, refresh)
}
