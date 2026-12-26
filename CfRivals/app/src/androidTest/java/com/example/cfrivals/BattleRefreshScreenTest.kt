package com.example.cfrivals

import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.pressKey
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
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BattleRefreshScreenTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val rows = List(40) { Problem(1000 + it, "A", "Practice item $it", 1200) }

    private fun withBoard(
        rival: String? = null,
        load: suspend (PracticeProfile, Boolean) -> BattleResult,
        test: (ActivityScenario<MainActivity>) -> Unit
    ) {
        val keys = listOf("my_handle", "rival_handle", "practice_demo", SESSION_VERSION)
        val before = keys.associateWith { prefs.all[it] }
        try {
            // Start in the demo so the synthetic handles can never trigger the normal startup lookup.
            check(prefs.edit().putBoolean("practice_demo", true)
                .putLong(SESSION_VERSION, SystemClock.elapsedRealtimeNanos()).commit())
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
                check(prefs.edit().putString("my_handle", "TestSolo").putString("rival_handle", rival)
                    .putBoolean("practice_demo", false).commit())
                screen.onActivity {
                    val board = BattleLogFragment().apply { loader = load }
                    it.supportFragmentManager.beginTransaction().replace(R.id.nav_host_fragment, board).commitNow()
                }
                test(screen)
            }
        } finally {
            val edit = prefs.edit()
            for ((key, value) in before) when (value) {
                null -> edit.remove(key)
                is String -> edit.putString(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is Long -> edit.putLong(key, value)
                else -> error("Unexpected preference type for $key")
            }
            check(edit.commit())
        }
    }

    private fun ActivityScenario<MainActivity>.await(description: String, ready: (MainActivity) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5000
        do {
            var done = false
            onActivity { done = ready(it) }
            if (done) return
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("Timed out waiting for $description")
    }

    private fun ActivityScenario<MainActivity>.action(labelId: Int, statusId: Int? = null) {
        val label = context.getString(labelId)
        await(label) { activity ->
            val button = activity.findViewById<TextView>(R.id.btnRetry)
            button.isShown && button.isEnabled && button.text.toString().equals(label, ignoreCase = true)
        }
        onView(withId(R.id.btnRetry)).check(matches(isDisplayed()))
        if (statusId != null) onView(withId(R.id.battleStatus)).check(matches(withText(statusId)))
    }

    private fun ActivityScenario<MainActivity>.atRow(index: Int) {
        await("visible practice item $index") {
            val list = it.findViewById<RecyclerView>(R.id.rvNotSolved)
            val manager = list.layoutManager as LinearLayoutManager
            list.isShown && manager.findFirstVisibleItemPosition() == index &&
                manager.findViewByPosition(index)?.isClickable == true
        }
        onView(withText("A. Practice item $index")).check(matches(isDisplayed()))
    }

    private fun ActivityScenario<MainActivity>.noResultsYet() {
        onActivity {
            assertFalse(it.findViewById<View>(R.id.rvNotSolved).isShown)
            assertFalse(it.findViewById<View>(R.id.txtEmptyState).isShown)
            val status = it.findViewById<TextView>(R.id.battleStatus)
            assertTrue(status.isShown && status.text.isNotBlank())
        }
    }

    @Test fun firstLoadCanBeCancelledAndRetriedFromTheKeyboard() {
        val initial = CompletableDeferred<List<Problem>>()
        val calls = AtomicInteger()
        withBoard(load = { _, _ ->
            BattleResult(if (calls.incrementAndGet() == 1) initial.await() else rows)
        }) { screen ->
            screen.action(R.string.battle_cancel, R.string.battle_loading)
            screen.noResultsYet()
            screen.onActivity { assertTrue(it.findViewById<View>(R.id.btnRetry).requestFocusFromTouch()) }
            onView(withId(R.id.btnRetry)).perform(pressKey(KeyEvent.KEYCODE_ENTER))
            screen.action(R.string.battle_retry, R.string.battle_first_cancelled)
            screen.noResultsYet()
            screen.recreate()
            screen.action(R.string.battle_retry, R.string.battle_first_cancelled)
            assertEquals(1, calls.get())
            onView(withId(R.id.btnRetry)).perform(click())
            screen.action(R.string.battle_refresh)
            initial.complete(emptyList())
            screen.atRow(0)
            assertEquals(2, calls.get())
        }
    }

    @Test fun rotationFailureAndCancellationKeepTheSameProblemUntilAVerifiedEmptyRetry() {
        val slow = CompletableDeferred<List<Problem>>()
        val cancelled = CompletableDeferred<List<Problem>>()
        val calls = AtomicInteger()
        withBoard(load = { _, _ ->
            val problems = when (calls.incrementAndGet()) {
                1 -> rows
                2 -> slow.await()
                3 -> cancelled.await()
                else -> emptyList()
            }
            BattleResult(problems)
        }) { screen ->
            screen.action(R.string.battle_refresh)
            screen.onActivity {
                val list = it.findViewById<RecyclerView>(R.id.rvNotSolved)
                (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(15, 0)
            }
            screen.atRow(15)
            onView(withId(R.id.btnRetry)).perform(click())
            screen.action(R.string.battle_cancel, R.string.battle_refreshing)
            screen.atRow(15)
            screen.recreate()
            screen.action(R.string.battle_cancel, R.string.battle_refreshing)
            screen.atRow(15)
            assertEquals(2, calls.get())
            slow.completeExceptionally(IOException("Later page unavailable"))
            screen.action(R.string.battle_retry, R.string.battle_failed)
            screen.atRow(15)
            onView(withId(R.id.btnRetry)).perform(click())
            screen.action(R.string.battle_cancel, R.string.battle_refreshing)
            onView(withId(R.id.btnRetry)).perform(click())
            screen.action(R.string.battle_retry, R.string.battle_cancelled)
            cancelled.complete(emptyList())
            screen.atRow(15)
            onView(withId(R.id.btnRetry)).perform(click())
            screen.action(R.string.battle_refresh)
            onView(withId(R.id.txtEmptyState)).check(matches(isDisplayed()))
            screen.onActivity { assertFalse(it.findViewById<View>(R.id.rvNotSolved).isShown) }
            assertEquals(4, calls.get())
        }
    }

    @Test fun firstFailureDoesNotClaimTheStudentHasCaughtUp() {
        withBoard(load = { _, refresh ->
            if (refresh) BattleResult(rows) else throw IOException("Offline")
        }) { screen ->
            screen.action(R.string.battle_retry, R.string.battle_first_failed)
            screen.noResultsYet()
            onView(withId(R.id.btnRetry)).perform(click())
            screen.action(R.string.battle_refresh)
            screen.atRow(0)
        }
    }

    @Test fun soloKeepsUnverifiedResultsDistinctFromAnEmptyList() {
        val pending = CompletableDeferred<BattleResult>()
        val calls = AtomicInteger()
        withBoard(load = { _, _ ->
            when (calls.incrementAndGet()) {
                1 -> BattleResult(rows.take(1), uncertain = true)
                2 -> throw IOException("Offline")
                3 -> pending.await()
                4 -> BattleResult(emptyList(), uncertain = true)
                else -> BattleResult(emptyList())
            }
        }) { screen ->
            val refresh = onView(withId(R.id.btnRetry))
            val warning = onView(withId(R.id.battleUncertain))
            screen.action(R.string.battle_refresh)
            onView(withId(R.id.pairScope)).check(matches(withEffectiveVisibility(Visibility.GONE)))
            val count = context.getString(R.string.battle_confirmed_count, 1)
            onView(withId(R.id.battleStatus)).check(matches(withText(count)))
            warning.check(matches(isDisplayed()))
            screen.atRow(0)

            refresh.perform(click())
            screen.action(R.string.battle_retry, R.string.battle_failed)
            warning.check(matches(isDisplayed()))
            screen.atRow(0)
            refresh.perform(click())
            screen.action(R.string.battle_cancel, R.string.battle_refreshing)
            refresh.perform(click())
            screen.action(R.string.battle_retry, R.string.battle_cancelled)
            pending.complete(BattleResult(emptyList()))
            warning.check(matches(isDisplayed()))
            screen.atRow(0)

            refresh.perform(click())
            screen.action(R.string.battle_refresh, R.string.battle_incomplete_status)
            warning.check(matches(isDisplayed()))
            onView(withText(R.string.battle_incomplete_empty)).check(matches(isDisplayed()))
            refresh.perform(click())
            screen.action(R.string.battle_refresh)
            warning.check(matches(withEffectiveVisibility(Visibility.GONE)))
            onView(withText(R.string.solo_no_problems)).check(matches(isDisplayed()))
        }
    }

    @Test fun switchingFromAPairToTheDemoDiscardsRowsAndOutstandingWork() {
        val waiting = CompletableDeferred<List<Problem>>()
        withBoard(rival = "TestRival", load = { profile, refresh ->
            check(profile == PracticeProfile("TestSolo", "TestRival"))
            BattleResult(if (refresh) waiting.await() else rows)
        }) { screen ->
            screen.action(R.string.battle_refresh)
            screen.atRow(0)
            onView(withId(R.id.btnRetry)).perform(click())
            screen.action(R.string.battle_cancel, R.string.battle_refreshing)
            onView(withId(R.id.nav_settings)).perform(click())
            onView(withId(R.id.btnDemo)).perform(scrollTo(), click())
            onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
            waiting.complete(rows.reversed())
            onView(withText("B. Interesting drink")).check(matches(isDisplayed()))
            onView(withText("A. Practice item 0")).check(doesNotExist())
            onView(withText("A. Practice item 39")).check(doesNotExist())
        }
    }
}
