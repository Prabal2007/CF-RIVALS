package com.example.cfrivals.Models

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Match the existing device keys. A real handle named "demo" has its own namespace. */
internal val PracticeProfile.localKey: String?
    get() = when {
        demo -> "demo"
        handle.isNullOrBlank() -> null
        else -> "handle/" + handle.trim().lowercase()
    }

internal const val SESSION_VERSION = "practice_session_version"

internal enum class EndState { IDLE, WRITING, FAILED, ENDED }

/** Only the active profile can be removed. An incomplete change is never reported as success. */
internal fun endPractice(
    expected: PracticeProfile,
    removeData: Boolean,
    current: () -> PracticeProfile,
    removeRetries: (String) -> Boolean,
    removeLevel: (String) -> Boolean,
    end: () -> Boolean
): Boolean {
    val key = expected.localKey ?: return false
    if (current() != expected) return false
    if (removeData) {
        if (!removeRetries("v1/$key") || !removeLevel(key)) return false
    }
    return current() == expected && end()
}

/** Keep a pending write across rotation. Do not retain the activity, dialog or handle in UI state. */
internal class SessionEnd(application: Application) : AndroidViewModel(application) {
    private val result = MutableLiveData(EndState.IDLE)
    val state: LiveData<EndState> = result

    fun finish(profile: PracticeProfile, removeData: Boolean) {
        if (result.value == EndState.WRITING) return
        result.value = EndState.WRITING
        viewModelScope.launch {
            val complete = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                fun prefs(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)
                val active = prefs("CF_PREFS")
                try {
                    if (PracticeProfile.read(active) != profile || !SoloFile(app).clear()) return@withContext false
                    endPractice(profile, removeData, { PracticeProfile.read(active) },
                        { key -> prefs("saved_retries").edit().remove(key).commit() },
                        { key -> prefs("practice_levels").edit().remove(key).commit() }
                    ) {
                        // Clear the active session last, so a failed cleanup can be retried.
                        val version = active.getLong(SESSION_VERSION, 0)
                        val committed = active.edit()
                            .remove("my_handle").remove("rival_handle").remove("practice_demo")
                            .putLong(SESSION_VERSION, version + 1).commit()
                        if (!committed) {
                            // SharedPreferences updates memory even on a failed disk write.
                            active.edit().putString("my_handle", profile.handle)
                                .putString("rival_handle", profile.rival)
                                .putBoolean("practice_demo", profile.demo)
                                .putLong(SESSION_VERSION, version).commit()
                        }
                        committed
                    }
                } catch (_: RuntimeException) {
                    false
                }
            }
            result.value = if (complete) EndState.ENDED else EndState.FAILED
        }
    }

    fun profileChanged(version: Long) {
        if (result.value != EndState.WRITING) result.value = EndState.IDLE
        viewModelScope.launch { SoloFile(getApplication()).discardOldSession(version) }
    }
}
