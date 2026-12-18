package com.example.cfrivals

import android.content.Context
import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.example.cfrivals.Fragments.BattleLogFragment
import com.example.cfrivals.Fragments.WeeklyProgressFragment
import com.example.cfrivals.Fragments.HomeFragment
import com.example.cfrivals.Fragments.SettingsFragment
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.CFSessionCache
import com.example.cfrivals.Models.EndState
import com.example.cfrivals.Models.RatingViewModel
import com.example.cfrivals.Models.SESSION_VERSION
import com.example.cfrivals.Models.SessionEnd
import com.example.cfrivals.Models.WeeklyProgressViewModel
import com.example.cfrivals.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val sessionEnd by viewModels<SessionEnd>()
    private val progress by viewModels<WeeklyProgressViewModel>()
    private val ratings by viewModels<RatingViewModel>()
    private var sessionVersion = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        sessionVersion = getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE).getLong(SESSION_VERSION, 0)
        // A previous student's selected tab, timeline and input text must never be restored.
        val restore = savedInstanceState?.takeIf { it.getLong(SESSION_VERSION) == sessionVersion }
        super.onCreate(restore)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val edges = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(edges.left, edges.top, edges.right, edges.bottom)
            WindowInsetsCompat.CONSUMED
        }
        binding.bottomNavigation.setOnItemSelectedListener { item ->
            if (sessionEnd.state.value == EndState.WRITING) return@setOnItemSelectedListener false
            val screen: Fragment = when (item.itemId) {
                R.id.nav_progress -> WeeklyProgressFragment()
                R.id.nav_home -> HomeFragment()
                R.id.nav_battle_log -> BattleLogFragment()
                else -> SettingsFragment()
            }
            supportFragmentManager.beginTransaction().replace(R.id.nav_host_fragment, screen).commit()
            true
        }
        val profile = configureTabs()
        if (restore == null) showStartScreen(profile)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(SESSION_VERSION, sessionVersion)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        if (savedInstanceState.getLong(SESSION_VERSION) == sessionVersion) {
            super.onRestoreInstanceState(savedInstanceState)
        }
    }

    internal fun clearPracticeSession() {
        progress.clearSession()
        ratings.clearSession()
        CFSessionCache.clear()
    }

    fun onPracticeProfileChanged() {
        clearPracticeSession()
        sessionVersion = getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE).getLong(SESSION_VERSION, 0)
        showStartScreen(configureTabs())
    }

    private fun configureTabs(): PracticeProfile {
        val profile = PracticeProfile.read(getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE))
        binding.bottomNavigation.menu.findItem(R.id.nav_home).isVisible = profile.isPair
        binding.bottomNavigation.menu.findItem(R.id.nav_battle_log).isVisible = profile.isReady
        binding.bottomNavigation.menu.findItem(R.id.nav_progress).isVisible = profile.isReady
        return profile
    }

    private fun showStartScreen(profile: PracticeProfile) {
        binding.bottomNavigation.selectedItemId = when {
            profile.isPair -> R.id.nav_home
            profile.isReady -> R.id.nav_battle_log
            else -> R.id.nav_settings
        }
    }
}
