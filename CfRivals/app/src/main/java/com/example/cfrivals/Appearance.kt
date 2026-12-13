package com.example.cfrivals

import android.app.Application
import android.content.Context
import androidx.annotation.IdRes
import androidx.appcompat.app.AppCompatDelegate

class CfRivalsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppCompatDelegate.setDefaultNightMode(Appearance.current(this).nightMode)
    }
}

internal enum class Appearance(val nightMode: Int, @get:IdRes val buttonId: Int) {
    SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, R.id.themeSystem),
    LIGHT(AppCompatDelegate.MODE_NIGHT_NO, R.id.themeLight),
    DARK(AppCompatDelegate.MODE_NIGHT_YES, R.id.themeDark);

    fun select(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, nightMode).apply()
        AppCompatDelegate.setDefaultNightMode(nightMode)
    }

    companion object {
        private const val PREFS = "display_preferences"
        private const val KEY = "night_mode"

        fun current(context: Context): Appearance {
            val mode = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, SYSTEM.nightMode)
            return entries.firstOrNull { it.nightMode == mode } ?: SYSTEM
        }
    }
}
