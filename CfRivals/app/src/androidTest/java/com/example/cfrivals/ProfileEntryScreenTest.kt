package com.example.cfrivals

import android.content.Context
import android.os.SystemClock
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.lifecycle.Lifecycle.State
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cfrivals.Fragments.BattleLogFragment
import com.example.cfrivals.Fragments.HomeFragment
import com.example.cfrivals.Fragments.SettingsFragment
import com.example.cfrivals.Models.BattleResult
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.ProfileResult
import com.example.cfrivals.Models.SESSION_VERSION
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.textfield.TextInputLayout
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileEntryScreenTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val activeKeys = listOf("my_handle", "rival_handle", "practice_demo", SESSION_VERSION)

    private fun withProfile(pair: Boolean = false, test: (ActivityScenario<MainActivity>) -> Unit) {
        val original = activeKeys.associateWith { prefs.all[it] }
        try {
            val edit = prefs.edit()
            activeKeys.forEach { edit.remove(it) }
            // Reach Settings via the offline board so the fixture handles never need a public lookup.
            if (pair) edit.putString("my_handle", "QaFirst").putString("rival_handle", "QaSecond")
                .putBoolean("practice_demo", true)
            check(edit.commit())
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                if (pair) {
                    onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
                    check(prefs.edit().remove("practice_demo").commit())
                    onView(withId(R.id.nav_settings)).perform(click())
                }
                onView(withId(R.id.btnSave)).check(matches(isEnabled()))
                test(screen)
            }
        } finally {
            val restore = prefs.edit()
            for ((key, value) in original) when (value) {
                null -> restore.remove(key)
                is String -> restore.putString(key, value)
                is Boolean -> restore.putBoolean(key, value)
                is Long -> restore.putLong(key, value)
                else -> error("Unexpected preference type for $key")
            }
            check(restore.commit())
        }
    }

    private fun ActivityScenario<MainActivity>.stub(result: suspend (String, String) -> ProfileResult) {
        onActivity { activity ->
            val fragment = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment)
            (fragment as SettingsFragment).lookup = result
        }
    }

    // Keep the real tab transaction, but never send test handles to Codeforces.
    private fun ActivityScenario<MainActivity>.recordPracticeTabs(): List<Int> {
        val tabs = mutableListOf<Int>()
        onActivity { activity ->
            activity.supportFragmentManager.addFragmentOnAttachListener { _, fragment ->
                when (fragment) {
                    is HomeFragment -> {
                        fragment.loader = { throw IOException() }
                        tabs.add(R.id.nav_home)
                    }
                    is BattleLogFragment -> {
                        fragment.loader = { _, _ -> BattleResult(emptyList()) }
                        tabs.add(R.id.nav_battle_log)
                    }
                }
            }
        }
        return tabs
    }

    private fun ActivityScenario<MainActivity>.finishInBackground(
        pending: CompletableDeferred<ProfileResult>, result: ProfileResult
    ) {
        val before = prefs.all
        moveToState(State.CREATED)
        onActivity { activity ->
            assertTrue(activity.supportFragmentManager.isStateSaved)
            assertTrue(pending.complete(result))
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertEquals(before, prefs.all)
    }

    private fun type(id: Int, text: String) =
        onView(withId(id)).perform(scrollTo(), replaceText(text), closeSoftKeyboard())

    private fun submit() = onView(withId(R.id.btnSave)).perform(scrollTo(), click())

    private fun checkFields(owner: String, rival: String) {
        onView(withId(R.id.editUserHandle)).check(matches(withText(owner)))
        onView(withId(R.id.editRivalHandle)).check(matches(withText(rival)))
    }

    private fun checkErrors(screen: ActivityScenario<MainActivity>, field: Int? = null) {
        screen.onActivity { activity ->
            for (id in listOf(R.id.userHandle, R.id.rivalHandle)) {
                val error = activity.findViewById<TextInputLayout>(id).error
                assertEquals("Unexpected error assignment on $id", id == field, !error.isNullOrBlank())
            }
        }
    }

    @Test fun requiredOwnerAndDuplicateRivalFocusTheRightFieldAndClearOnEdit() = withProfile { screen ->
        screen.onActivity { activity ->
            val owner = activity.findViewById<EditText>(R.id.editUserHandle)
            val rival = activity.findViewById<EditText>(R.id.editRivalHandle)
            assertEquals(owner.id, activity.findViewById<TextView>(R.id.ownerLabel).labelFor)
            assertEquals(rival.id, activity.findViewById<TextView>(R.id.rivalLabel).labelFor)
            assertEquals(EditorInfo.IME_ACTION_NEXT, owner.imeOptions and EditorInfo.IME_MASK_ACTION)
            assertEquals(EditorInfo.IME_ACTION_DONE, rival.imeOptions and EditorInfo.IME_MASK_ACTION)
        }
        submit()
        checkErrors(screen, R.id.userHandle)
        onView(withId(R.id.editUserHandle)).check(matches(hasFocus()))
        type(R.id.editUserHandle, "QaFirst")
        checkErrors(screen)
        type(R.id.editRivalHandle, "qafirst")
        submit()
        checkErrors(screen, R.id.rivalHandle)
        onView(withId(R.id.editRivalHandle)).check(matches(hasFocus()))
        type(R.id.editRivalHandle, "QaSecond")
        checkErrors(screen)
        checkFields("QaFirst", "QaSecond")
        assertFalse(activeKeys.any(prefs::contains))
    }

    @Test fun missingRivalThenOfflineRetryReplacesTheActivePairOnlyAfterVerification() =
        withProfile(pair = true) { screen ->
            val before = prefs.all
            var attempts = 0
            screen.stub { _, _ ->
                when (++attempts) {
                    1 -> ProfileResult.Problem.RIVAL_MISSING
                    2 -> ProfileResult.Problem.OFFLINE
                    else -> ProfileResult.Verified("QaNew", "QaFixed")
                }
            }
            type(R.id.editUserHandle, "qanew")
            type(R.id.editRivalHandle, "qatypo")
            submit()
            checkErrors(screen, R.id.rivalHandle)
            onView(withId(R.id.editRivalHandle)).check(matches(hasFocus()))
            assertEquals(before, prefs.all)
            type(R.id.editRivalHandle, "qafixed")
            checkErrors(screen)
            submit()
            checkErrors(screen)
            checkFields("qanew", "qafixed")
            onView(withId(R.id.practiceStatus)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.btnSave)).check(matches(withText(R.string.retry_profile)))
            assertEquals(before, prefs.all)
            val tabs = screen.recordPracticeTabs()
            submit()
            assertEquals(3, attempts)
            assertEquals(PracticeProfile("QaNew", "QaFixed"), PracticeProfile.read(prefs))
            assertEquals(listOf(R.id.nav_home), tabs)
        }

    @Test fun pairedLookupWaitsForResume() = withProfile { screen ->
        val tabs = screen.recordPracticeTabs()
        val pending = CompletableDeferred<ProfileResult>()
        screen.stub { _, _ -> pending.await() }
        type(R.id.editUserHandle, "qafirst")
        type(R.id.editRivalHandle, "qasecond")
        submit()
        screen.finishInBackground(pending, ProfileResult.Verified("QaFirst", "QaSecond"))
        assertTrue(tabs.isEmpty())
        screen.moveToState(State.RESUMED)
        onView(withId(R.id.homeTitle)).check(matches(isDisplayed()))
        assertEquals(PracticeProfile("QaFirst", "QaSecond"), PracticeProfile.read(prefs))
        screen.moveToState(State.CREATED).moveToState(State.RESUMED)
        assertEquals(listOf(R.id.nav_home), tabs)
        assertEquals(1L, prefs.getLong(SESSION_VERSION, 0))
    }

    @Test fun offlineLookupKeepsThePairUntilSoloRetrySucceeds() = withProfile(pair = true) { screen ->
        val before = prefs.all
        val tabs = screen.recordPracticeTabs()
        val offline = CompletableDeferred<ProfileResult>()
        screen.stub { _, _ -> offline.await() }
        type(R.id.editUserHandle, "qasolo")
        type(R.id.editRivalHandle, "")
        submit()
        screen.finishInBackground(offline, ProfileResult.Problem.OFFLINE)
        screen.moveToState(State.RESUMED)
        checkFields("qasolo", "")
        onView(withId(R.id.btnSave)).check(matches(withText(R.string.retry_profile)))
        assertEquals(before, prefs.all)
        assertTrue(tabs.isEmpty())

        val retry = CompletableDeferred<ProfileResult>()
        screen.stub { _, _ -> retry.await() }
        submit()
        screen.finishInBackground(retry, ProfileResult.Verified("QaSolo", null))
        screen.moveToState(State.RESUMED)
        val subtitle = context.getString(R.string.solo_subtitle, "QaSolo")
        onView(withId(R.id.txtBattleSubtitle)).check(matches(withText(subtitle)))
        assertEquals(PracticeProfile("QaSolo"), PracticeProfile.read(prefs))
        assertEquals(listOf(R.id.nav_battle_log), tabs)
    }

    @Test fun sessionChangeDiscardsWaitingResult() = withProfile { screen ->
        val tabs = screen.recordPracticeTabs()
        val pending = CompletableDeferred<ProfileResult>()
        screen.stub { _, _ -> pending.await() }
        type(R.id.editUserHandle, "qafirst")
        submit()
        screen.finishInBackground(pending, ProfileResult.Verified("QaFirst", null))
        check(prefs.edit().putString("my_handle", "QaOther").putLong(SESSION_VERSION, 1L).commit())
        screen.moveToState(State.RESUMED)
        onView(withId(R.id.btnSave)).check(matches(isEnabled()))
        assertEquals(PracticeProfile("QaOther"), PracticeProfile.read(prefs))
        assertTrue(tabs.isEmpty())
    }

    @Test fun closingSettingsDiscardsTheWaitingResult() = withProfile { screen ->
        val tabs = screen.recordPracticeTabs()
        val pending = CompletableDeferred<ProfileResult>()
        screen.stub { _, _ -> pending.await() }
        type(R.id.editUserHandle, "qafirst")
        submit()
        screen.finishInBackground(pending, ProfileResult.Verified("QaFirst", null))
        screen.moveToState(State.DESTROYED)
        assertTrue(tabs.isEmpty())
        assertFalse(activeKeys.any(prefs::contains))
    }

    @Test fun recreationCancelsPendingLookupAndKeepsTheDraftSeparateFromTheActivePair() =
        withProfile(pair = true) { screen ->
            val before = prefs.all
            val pending = CompletableDeferred<ProfileResult>()
            val finished = CompletableDeferred<Unit>()
            screen.stub { _, _ ->
                try {
                    pending.await()
                } finally {
                    finished.complete(Unit)
                }
            }
            val next = "CampusCoder_0123456789"
            type(R.id.editUserHandle, next)
            type(R.id.editRivalHandle, "")
            submit()
            val controls = listOf(R.id.editUserHandle, R.id.editRivalHandle, R.id.btnSave,
                R.id.btnDemo, R.id.btnClear, R.id.btnForget)
            screen.onActivity { activity ->
                controls.forEach { assertFalse(activity.findViewById<View>(it).isEnabled) }
            }
            assertEquals(before, prefs.all)
            screen.recreate()
            checkFields(next, "")
            assertTrue("The old view must cancel its lookup", finished.isCompleted)
            pending.complete(ProfileResult.Verified(next, null))
            screen.onActivity { activity ->
                controls.forEach { assertTrue(activity.findViewById<View>(it).isEnabled) }
            }
            screen.stub { _, _ -> ProfileResult.Problem.UNAVAILABLE }
            submit()
            checkErrors(screen)
            onView(withId(R.id.practiceStatus)).perform(scrollTo()).check(matches(isDisplayed()))
            checkFields(next, "")
            assertEquals(before, prefs.all)
        }

    @Test fun endingTheDemoAllowsANewSoloProfileWithoutAStoredRival() = withProfile { screen ->
        onView(withId(R.id.btnDemo)).perform(scrollTo(), click())
        onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
        onView(withId(R.id.nav_settings)).perform(click())
        onView(withId(R.id.btnClear)).perform(scrollTo(), click())
        val deadline = SystemClock.uptimeMillis() + 5000
        var ready = false
        while (!ready && SystemClock.uptimeMillis() < deadline) {
            screen.onActivity {
                ready = it.findViewById<View>(R.id.sessionCard)?.visibility == View.GONE &&
                    it.findViewById<View>(R.id.btnSave)?.isEnabled == true
            }
            if (!ready) SystemClock.sleep(25)
        }
        assertTrue("The empty profile should be ready", ready)
        checkFields("", "")
        screen.stub { _, _ -> ProfileResult.Verified("QaSolo", null) }
        val tabs = screen.recordPracticeTabs()
        type(R.id.editUserHandle, "qasolo")
        submit()
        assertEquals(PracticeProfile("QaSolo"), PracticeProfile.read(prefs))
        assertEquals(listOf(R.id.nav_battle_log), tabs)
        screen.onActivity {
            val nav = it.findViewById<BottomNavigationView>(R.id.bottom_navigation)
            assertEquals(R.id.nav_battle_log, nav.selectedItemId)
            assertFalse(nav.menu.findItem(R.id.nav_home).isVisible)
        }
    }
}
