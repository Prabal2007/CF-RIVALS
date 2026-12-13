package com.example.cfrivals.Models

import android.content.SharedPreferences

data class PracticeProfile(val handle: String? = null, val rival: String? = null, val demo: Boolean = false) {
    val isPair get() = !demo && handle != null && rival != null
    val isReady get() = demo || handle != null

    companion object {
        fun read(prefs: SharedPreferences) = PracticeProfile(
            handle = prefs.getString("my_handle", null)?.takeIf { it.isNotBlank() },
            rival = prefs.getString("rival_handle", null)?.takeIf { it.isNotBlank() },
            demo = prefs.getBoolean("practice_demo", false)
        )
    }
}
