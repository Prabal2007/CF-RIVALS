package com.example.cfrivals

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.View
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cfrivals.Models.SESSION_VERSION
import com.example.cfrivals.Models.SavedRetry
import com.example.cfrivals.Models.WeeklyProgress
import com.example.cfrivals.Models.WeeklyProgressViewModel
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.gson.Gson
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EndSessionScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val profile = prefs("CF_PREFS")
    private val retries = prefs("saved_retries")
    private val levels = prefs("practice_levels")
    private val profileKeys = listOf("my_handle", "rival_handle", "practice_demo")
    private val owners = listOf("handle/qaada", "handle/qalin", "handle/qabob", "handle/demo", "demo")
    private val stored = owners.associateWith { owner ->
        Gson().toJson(listOf(SavedRetry(4, "C", "Registration System", owner, 1300, 1000, 1000)))
    }
    private val preferred = owners.withIndex().associate { (i, owner) -> owner to (1000 + i * 100) }

    private fun SharedPreferences.write(values: Map<String, Any?>) {
        val edit = edit()
        for ((key, value) in values) when (value) {
            null -> edit.remove(key)
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            is Long -> edit.putLong(key, value)
            is String -> edit.putString(key, value)
            else -> error("Unexpected fixture type for $key")
        }
        check(edit.commit())
    }

    private fun withFixtures(block: () -> Unit) {
        val original = listOf(
            profile to (profileKeys + SESSION_VERSION), retries to owners.map { "v1/$it" }, levels to owners
        ).map { (prefs, keys) -> prefs to keys.associateWith { prefs.all[it] } }
        val appearance = Appearance.current(context)
        try {
            profile.write(mapOf("my_handle" to "QaAdA", "rival_handle" to "QaLin", "practice_demo" to true))
            retries.write(stored.mapKeys { "v1/${it.key}" })
            levels.write(preferred)
            block()
            assertEquals(appearance, Appearance.current(context))
        } finally {
            for ((prefs, values) in original) prefs.write(values)
        }
    }

    private fun checkData(removed: String? = null) {
        for (owner in owners) {
            assertEquals(owner, stored[owner].takeUnless { owner == removed }, retries.all["v1/$owner"])
            assertEquals(owner, preferred[owner].takeUnless { owner == removed }, levels.all[owner])
        }
    }

    // Start on the offline board. Select the fixture's real profile before Settings reads it,
    // without asking Home or Battle Log to fetch public data on the test device.
    private fun realSettings() {
        onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
        profile.write(mapOf("practice_demo" to false))
        onView(withId(R.id.nav_settings)).perform(click())
        onView(withId(R.id.sessionOwner)).perform(scrollTo()).check(matches(withText(containsString("QaAdA"))))
        onView(withId(R.id.sessionHint)).perform(scrollTo()).check(matches(isDisplayed()))
    }

    private fun assertSignedOut(screen: ActivityScenario<MainActivity>) {
        val limit = SystemClock.uptimeMillis() + 5000
        // Disk completion precedes the UI callback. Wait for both the preferences and
        // the new signed-out Settings view before recreating the activity.
        var ready = false
        while (!ready && SystemClock.uptimeMillis() < limit) {
            screen.onActivity { activity ->
                ready = profileKeys.none(profile::contains) &&
                    activity.findViewById<View>(R.id.editUserHandle) != null &&
                    activity.findViewById<View>(R.id.btnClear)?.isShown != true &&
                    !activity.findViewById<BottomNavigationView>(R.id.bottom_navigation)
                        .menu.findItem(R.id.nav_progress).isVisible
            }
            if (!ready) SystemClock.sleep(25)
        }
        assertTrue("The session did not return to empty Settings", ready)
        instrumentation.waitForIdleSync()
        assertFalse(profileKeys.any(profile::contains))
        onView(withId(R.id.editUserHandle)).check(matches(withText("")))
        onView(withId(R.id.editRivalHandle)).check(matches(withText("")))
        onView(allOf(withId(R.id.sessionOwner), withEffectiveVisibility(Visibility.VISIBLE))).check(doesNotExist())
        screen.onActivity { activity ->
            val nav = activity.findViewById<BottomNavigationView>(R.id.bottom_navigation)
            assertEquals(R.id.nav_settings, nav.selectedItemId)
            for (id in listOf(R.id.nav_home, R.id.nav_battle_log, R.id.nav_progress)) {
                assertFalse(nav.menu.findItem(id).isVisible)
            }
        }
    }

    @Test fun endingSessionKeepsPracticeDataButDoesNotRestoreTheProfile() = withFixtures {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            realSettings()
            onView(withId(R.id.btnClear)).perform(scrollTo(), click())
            assertSignedOut(screen)
            screen.recreate()
            assertSignedOut(screen)
        }
        ActivityScenario.launch(MainActivity::class.java).use { assertSignedOut(it) }
        checkData()
    }

    @Test fun backAndCancelPreserveEverythingThenConfirmRemovesOnlyTheActiveOwner() = withFixtures {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            realSettings()
            val before = profile.all
            fun ask() = onView(withId(R.id.btnForget)).perform(scrollTo(), click())
            ask()
            onView(withId(android.R.id.message)).inRoot(isDialog())
                .check(matches(withText(containsString("QaAdA"))))
            onView(withId(android.R.id.button1)).inRoot(isDialog()).check(matches(isDisplayed()))
            pressBack()
            assertEquals(before, profile.all)
            checkData()
            ask()
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click())
            assertEquals(before, profile.all)
            checkData()
            ask()
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
            assertSignedOut(screen)
            checkData(removed = "handle/qaada")
        }
    }

    @Test fun leavingDemoAfterWeeklyReviewCannotRestoreTheRoundOrClearRealData() = withFixtures {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            onView(withId(R.id.nav_progress)).perform(click())
            var week = 0L
            screen.onActivity {
                val model = ViewModelProvider(it)[WeeklyProgressViewModel::class.java]
                week = checkNotNull(model.state.value?.snapshot).weekly.currentWeek - 2 * WeeklyProgress.WEEK
            }
            onView(withTagValue(equalTo<Any>(week))).perform(scrollTo(), click())
            onView(withId(R.id.weekRounds)).perform(click())
            screen.recreate()
            onView(withId(R.id.roundName)).check(matches(withText("Practice round 4")))
            onView(withId(R.id.nav_settings)).perform(click())
            onView(withId(R.id.sessionOwner)).perform(scrollTo()).check(matches(withText(containsString("Offline demo"))))
            onView(withId(R.id.editUserHandle)).check(matches(withText("")))
            onView(withId(R.id.editRivalHandle)).check(matches(withText("")))
            onView(withId(R.id.btnForget)).perform(scrollTo(), click())
            onView(withId(android.R.id.message)).inRoot(isDialog())
                .check(matches(withText(containsString("Offline demo"))))
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
            assertSignedOut(screen)
            screen.recreate()
            assertSignedOut(screen)
            onView(withId(R.id.roundName)).check(doesNotExist())
            screen.onActivity {
                assertNull(ViewModelProvider(it)[WeeklyProgressViewModel::class.java].state.value?.snapshot)
            }
            checkData(removed = "demo")
        }
    }
}
