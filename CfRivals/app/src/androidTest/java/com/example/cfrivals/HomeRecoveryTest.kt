package com.example.cfrivals

import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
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
import com.example.cfrivals.Api.SubmissionHistoryException
import com.example.cfrivals.Fragments.HomeFragment
import com.example.cfrivals.Models.HomeComparison
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.SESSION_VERSION
import com.example.cfrivals.Models.User
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeRecoveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val owner = "PracticeStudent_Ada"
    private val rival = "PracticeStudent_Lin"
    private val pair = PracticeProfile(owner, rival)
    private val result = HomeComparison(
        User(owner, null, "", ""), User(rival, 0, "", ""), mySolved = 0, rivalSolved = 7
    )

    private fun withHome(
        load: suspend () -> HomeComparison,
        test: (ActivityScenario<MainActivity>) -> Unit
    ) {
        val keys = listOf("my_handle", "rival_handle", "practice_demo", SESSION_VERSION)
        val before = keys.associateWith { prefs.all[it] }
        try {
            // Launch in demo, then inject the loader before the synthetic pair can start a request.
            check(prefs.edit().putBoolean("practice_demo", true).commit())
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
                check(prefs.edit().putString("my_handle", owner).putString("rival_handle", rival)
                    .putBoolean("practice_demo", false).commit())
                screen.onActivity { activity ->
                    // Use the normal Home tab so rotation also restores the right navigation state.
                    val manager = activity.supportFragmentManager
                    manager.registerFragmentLifecycleCallbacks(object : FragmentManager.FragmentLifecycleCallbacks() {
                        override fun onFragmentPreAttached(fm: FragmentManager, f: Fragment, context: Context) {
                            if (f is HomeFragment) f.loader = { profile ->
                                assertEquals(pair, profile)
                                load()
                            }
                        }
                    }, false)
                    activity.onPracticeProfileChanged()
                    manager.executePendingTransactions()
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

    private fun ActivityScenario<MainActivity>.await(label: String, ready: (MainActivity) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            var done = false
            onActivity { done = ready(it) }
            if (done) return
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("Timed out waiting for $label")
    }

    private fun ActivityScenario<MainActivity>.expectRecovery() {
        await("Retry") { it.findViewById<View>(R.id.btnRetry).isShown }
        // Check the initial viewport before focusing the button can scroll it into view.
        onView(withId(R.id.homeStatus)).check(matches(isCompletelyDisplayed()))
        onView(withId(R.id.btnRetry)).check(matches(isCompletelyDisplayed()))
        onActivity { activity ->
            val retry = activity.findViewById<TextView>(R.id.btnRetry)
            assertTrue(retry.isEnabled && retry.isFocusable && retry.isClickable)
            assertEquals("Retry", retry.text.toString())
            val minSize = 48 * activity.resources.displayMetrics.density
            assertTrue(retry.height >= minSize && retry.width >= minSize)
            assertFalse(activity.findViewById<View>(R.id.statsCard).isShown)
            assertFalse(activity.findViewById<View>(R.id.progressBar).isShown)
            val status = activity.findViewById<TextView>(R.id.homeStatus).text
            assertTrue(status.isNotBlank())
            assertFalse(status.contains("private-service-detail"))
            assertEquals(owner, activity.findViewById<TextView>(R.id.txtUserHandle).text.toString())
            assertEquals(rival, activity.findViewById<TextView>(R.id.txtRivalHandle).text.toString())
        }
    }

    @Test fun longHandlesStayReadable() {
        val rated = result.copy(me = result.me.copy(rating = 1300), rival = result.rival.copy(rating = 1200))
        withHome(load = { rated }) { screen ->
            screen.await("comparison") { it.findViewById<View>(R.id.statsCard).isShown }
            onView(withId(R.id.txtUserHandle)).check(matches(isCompletelyDisplayed()))
            onView(withId(R.id.txtRivalHandle)).check(matches(isCompletelyDisplayed()))
            screen.onActivity { activity ->
                val density = activity.resources.displayMetrics.density
                val padding = (4 * density).roundToInt()
                fun checkHandle(id: Int, role: Int, handle: String) {
                    val view = activity.findViewById<TextView>(id)
                    assertEquals(padding, view.paddingStart)
                    assertEquals(padding, view.paddingEnd)
                    assertEquals(handle, view.text.toString())
                    val label = activity.getString(R.string.home_handle, activity.getString(role), handle)
                    assertEquals(label, view.contentDescription.toString())
                    val layout = requireNotNull(view.layout)
                    assertEquals(handle.length, layout.getLineEnd(layout.lineCount - 1))
                    assertTrue((0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 })
                    assertTrue(layout.height <= view.height - view.paddingTop - view.paddingBottom)
                }
                checkHandle(R.id.txtUserHandle, R.string.home_you, owner)
                checkHandle(R.id.txtRivalHandle, R.string.home_rival, rival)
                val divider = activity.findViewById<View>(R.id.ratingDivider)
                val margins = divider.layoutParams as ViewGroup.MarginLayoutParams
                assertEquals((14 * density).roundToInt(), margins.topMargin)
                assertEquals(margins.topMargin, margins.bottomMargin)
            }
        }
    }

    @Test fun keyboardRetryReplacesOfflineStatusWithUnratedAndZeroValues() {
        val calls = AtomicInteger()
        withHome(load = {
            if (calls.incrementAndGet() == 1) throw UnknownHostException("private-service-detail")
            result
        }) { screen ->
            screen.expectRecovery()
            screen.onActivity { assertTrue(it.findViewById<View>(R.id.btnRetry).requestFocusFromTouch()) }
            onView(withId(R.id.btnRetry)).check(matches(hasFocus())).perform(pressKey(KeyEvent.KEYCODE_ENTER))
            screen.await("comparison") { it.findViewById<View>(R.id.statsCard).isShown }
            screen.onActivity {
                assertFalse(it.findViewById<View>(R.id.homeStatus).isShown)
                assertFalse(it.findViewById<View>(R.id.btnRetry).isShown)
                assertFalse(it.findViewById<View>(R.id.dominanceGroup).isShown)
                assertEquals("Unrated", it.findViewById<TextView>(R.id.txtMeRating).text.toString())
                assertEquals("0", it.findViewById<TextView>(R.id.txtRivalRating).text.toString())
                assertEquals("0", it.findViewById<TextView>(R.id.txtMeSolved).text.toString())
                assertEquals("7", it.findViewById<TextView>(R.id.txtRivalSolved).text.toString())
            }
            assertEquals(2, calls.get())
        }
    }

    @Test fun rotationPreservesOneLoadAndALateFailureWaitsForExplicitRetry() {
        val pending = CompletableDeferred<HomeComparison>()
        val calls = AtomicInteger()
        withHome(load = {
            if (calls.incrementAndGet() == 1) pending.await()
            else result.copy(me = result.me.copy(rating = 1300), rival = result.rival.copy(rating = 1200))
        }) { screen ->
            screen.await("initial load") { calls.get() == 1 && it.findViewById<View>(R.id.progressBar).isShown }
            screen.recreate()
            onView(withId(R.id.progressBar)).check(matches(isDisplayed()))
            screen.onActivity {
                assertFalse(it.findViewById<View>(R.id.statsCard).isShown)
                assertFalse(it.findViewById<View>(R.id.btnRetry).isShown)
            }
            pending.completeExceptionally(SubmissionHistoryException("private-service-detail"))
            screen.expectRecovery()
            screen.recreate()
            screen.expectRecovery()
            assertEquals(1, calls.get())
            onView(withId(R.id.btnRetry)).perform(click())
            screen.await("rated comparison") { it.findViewById<View>(R.id.statsCard).isShown }
            onView(withId(R.id.txtMeRating)).check(matches(withText("1300")))
            assertEquals(2, calls.get())
        }
    }

    @Test fun lateResultCannotReplaceDemoAfterLeavingThePair() {
        val pending = CompletableDeferred<HomeComparison>()
        val started = CompletableDeferred<Unit>()
        val returned = CompletableDeferred<Unit>()
        try {
            withHome(load = {
                withContext(NonCancellable) {
                    started.complete(Unit)
                    pending.await().also { returned.complete(Unit) }
                }
            }) { screen ->
                screen.await("paired request") { started.isCompleted }
                onView(withId(R.id.nav_settings)).perform(click())
                onView(withId(R.id.btnDemo)).perform(scrollTo(), click())
                onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
                pending.complete(result)
                screen.await("late result") { returned.isCompleted }
                onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
                onView(withText(owner)).check(doesNotExist())
                onView(withText(rival)).check(doesNotExist())
                onView(withId(R.id.statsCard)).check(doesNotExist())
            }
        } finally {
            pending.complete(result)
        }
    }
}
