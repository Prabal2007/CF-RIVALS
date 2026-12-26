package com.example.cfrivals

import android.content.Context
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cfrivals.Fragments.BattleLogFragment
import com.example.cfrivals.Models.BattleResult
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.Problem
import com.example.cfrivals.Models.SESSION_VERSION
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SoloOfflineScreenTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val owner = PracticeProfile("QaOffline")
    private val version = SystemClock.elapsedRealtimeNanos()
    private val one = BattleResult(listOf(Problem(4, "A", "Offline retry", 800)))

    private fun openBoard(profile: PracticeProfile = owner, session: Long = version) {
        onView(withId(R.id.nav_settings)).perform(click())
        check(prefs.edit().putString("my_handle", profile.handle).putString("rival_handle", profile.rival)
            .putLong(SESSION_VERSION, session).putBoolean("practice_demo", profile.demo).commit())
        onView(withId(R.id.nav_battle_log)).perform(click())
    }

    private fun withSolo(
        load: suspend (PracticeProfile, Boolean) -> BattleResult,
        test: ActivityScenario<MainActivity>.() -> Unit
    ) {
        val keys = listOf("my_handle", "rival_handle", "practice_demo", SESSION_VERSION)
        val before = keys.associateWith { prefs.all[it] }
        val file = File(context.noBackupFilesDir, "solo-practice.json")
        val previous = file.takeIf { it.exists() }?.readBytes()
        try {
            if (previous != null) check(file.delete())
            check(prefs.edit().remove("my_handle").remove("rival_handle")
                .putLong(SESSION_VERSION, version).putBoolean("practice_demo", true).commit())
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
                // Keep the real tab transactions without looking up synthetic handles.
                screen.onActivity { activity ->
                    activity.supportFragmentManager.addFragmentOnAttachListener { _, fragment ->
                        if (fragment is BattleLogFragment) fragment.loader = load
                    }
                }
                openBoard()
                screen.test()
            }
        } finally {
            val restore = prefs.edit()
            for ((key, value) in before) when (value) {
                null -> restore.remove(key)
                is String -> restore.putString(key, value)
                is Boolean -> restore.putBoolean(key, value)
                is Long -> restore.putLong(key, value)
                else -> error("Unexpected preference type for $key")
            }
            check(restore.commit())
            if (previous != null) file.writeBytes(previous)
            else if (file.exists()) check(file.delete())
        }
    }

    private fun ActivityScenario<MainActivity>.action(label: Int, status: Int? = null) {
        val target = context.getString(label)
        val deadline = SystemClock.uptimeMillis() + 5000
        do {
            var ready = false
            onActivity {
                val button = it.findViewById<TextView>(R.id.btnRetry)
                val text = it.findViewById<TextView>(R.id.battleStatus).text.toString()
                ready = button.isShown && button.isEnabled && button.text.toString().equals(target, true) &&
                    (status == null || text == context.getString(status))
            }
            if (ready) return
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("Timed out waiting for $target and ${status?.let { context.getString(it) }}")
    }

    private fun ActivityScenario<MainActivity>.syncTime(): String {
        onView(withId(R.id.soloSync)).check(matches(isDisplayed()))
        var time = ""
        onActivity { time = it.findViewById<TextView>(R.id.soloSync).text.filter(Char::isDigit).toString() }
        assertTrue("Missing sync time", time.isNotEmpty())
        return time
    }

    @Test fun reopeningOfflineKeepsTheListUntilASuccessfulRetry() {
        val pending = CompletableDeferred<BattleResult>()
        val calls = AtomicInteger()
        withSolo(load = { _, _ ->
            when (calls.incrementAndGet()) {
                1 -> one
                2 -> pending.await()
                4 -> BattleResult(emptyList())
                else -> throw IOException("Offline")
            }
        }) {
            action(R.string.battle_refresh)
            val time = syncTime()
            val row = onView(withText("A. Offline retry"))
            row.check(matches(isDisplayed()))
            openBoard()
            action(R.string.battle_cancel, R.string.battle_refreshing)
            assertEquals(time, syncTime())
            row.check(matches(isDisplayed()))
            onView(withId(R.id.btnRetry)).perform(click())
            action(R.string.battle_retry, R.string.battle_cancelled)
            pending.complete(BattleResult(emptyList()))
            assertEquals(time, syncTime())
            row.check(matches(isDisplayed()))

            openBoard()
            action(R.string.battle_retry, R.string.battle_failed)
            assertEquals(time, syncTime())
            row.check(matches(isDisplayed()))
            onView(withId(R.id.btnRetry)).perform(click())
            action(R.string.battle_refresh)
            onView(withText(R.string.solo_no_problems)).check(matches(isDisplayed()))
            val emptyTime = syncTime()
            openBoard()
            action(R.string.battle_retry, R.string.battle_failed)
            assertEquals(emptyTime, syncTime())
            onView(withText(R.string.battle_last_empty)).check(matches(isDisplayed()))
            row.check(doesNotExist())
        }
    }

    @Test fun damagedDataNeverBecomesAnEmptyList() {
        val calls = AtomicInteger()
        withSolo(load = { _, _ ->
            if (calls.incrementAndGet() == 1) one else throw IOException("Offline")
        }) {
            action(R.string.battle_refresh)
            val file = File(context.noBackupFilesDir, "solo-practice.json")
            check(file.isFile)
            file.writeText(file.readText().dropLast(1))
            openBoard()
            action(R.string.battle_retry, R.string.battle_first_failed)
            onView(withId(R.id.soloSync)).check(matches(withEffectiveVisibility(Visibility.GONE)))
            onView(withId(R.id.txtEmptyState)).check(matches(withEffectiveVisibility(Visibility.GONE)))
            onView(withText("A. Offline retry")).check(doesNotExist())
        }
    }

    @Test fun endingPracticeRemovesTheOfflineCopyDuringRefresh() {
        val pending = CompletableDeferred<BattleResult>()
        withSolo(load = { _, refresh -> if (refresh) pending.await() else one }) {
            action(R.string.battle_refresh)
            val file = File(context.noBackupFilesDir, "solo-practice.json")
            assertTrue(file.isFile)
            onView(withId(R.id.btnRetry)).perform(click())
            action(R.string.battle_cancel, R.string.battle_refreshing)
            onView(withId(R.id.nav_settings)).perform(click())
            onView(withId(R.id.btnClear)).perform(scrollTo(), click())
            val deadline = SystemClock.uptimeMillis() + 5000
            while (prefs.contains("my_handle") && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(25)
            }
            assertFalse(prefs.contains("my_handle"))
            pending.complete(one)
            onActivity { assertFalse(file.exists()) }
        }
    }

    @Test fun aNewSessionOrProfileCannotReadThePreviousList() {
        val cases = listOf(
            owner to (version + 1),
            PracticeProfile("QaOther") to version,
            owner.copy(rival = "QaPeer") to version,
            owner.copy(demo = true) to version
        )
        for ((next, session) in cases) {
            val calls = AtomicInteger()
            withSolo(load = { _, _ ->
                if (calls.incrementAndGet() == 1) one else throw IOException("Offline")
            }) {
                action(R.string.battle_refresh)
                syncTime()
                openBoard(next, session)
                if (next.demo) {
                    onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
                } else {
                    action(R.string.battle_retry, R.string.battle_first_failed)
                    onActivity {
                        assertFalse(it.findViewById<View>(R.id.rvNotSolved).isShown)
                        assertFalse(it.findViewById<View>(R.id.txtEmptyState).isShown)
                    }
                }
                onView(withId(R.id.soloSync)).check(matches(withEffectiveVisibility(Visibility.GONE)))
                onView(withText("A. Offline retry")).check(doesNotExist())
            }
        }
    }
}
