package com.example.cfrivals

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.RetryQueue
import com.example.cfrivals.Models.ReviewOutcome
import com.example.cfrivals.Models.contestDemo
import org.hamcrest.Matchers.containsString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RetryQueueScreenTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Test fun savedProblemFollowsItsOwnerAcrossRivalChangesAndStoreRecreation() = instrumentation.runOnMainSync {
        val sandbox = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("test_$name", mode)
        }
        // Even the literal handle "Demo" has a different queue from the offline demo.
        val profile = PracticeProfile(handle = "Demo", rival = "Rival")
        val now = System.currentTimeMillis() / 1000
        val round = contestDemo(now).rounds.first()
        val task = round.problems.single { it.outcome == ReviewOutcome.OPEN }
        val queue = RetryQueue(sandbox, profile)
        val prefs = sandbox.getSharedPreferences("saved_retries", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        try {
            assertTrue(queue.save(round, task, now))
            assertFalse(queue.save(round, task, now))
            val reopened = RetryQueue(sandbox, PracticeProfile(handle = "demo", rival = "Other"))
            val saved = reopened.read().single()
            assertEquals(4, saved.contestId)
            assertEquals("C", saved.index)
            assertEquals("Registration System", saved.title)
            assertEquals(1300, saved.rating)
            assertEquals(now, saved.checkedAt)
            assertEquals(ReviewOutcome.OPEN, saved.outcome)
            val rival = RetryQueue(sandbox, PracticeProfile(handle = "Rival", rival = "Demo"))
            assertTrue(rival.read().isEmpty())
            assertFalse(rival.save(round, task, now))
            assertTrue(RetryQueue(sandbox, PracticeProfile(demo = true)).read().isEmpty())
            assertTrue(reopened.remove(saved))
            assertTrue(RetryQueue(sandbox, profile).read().isEmpty())
        } finally {
            prefs.edit().clear().apply()
        }
    }

    @Test @SdkSuppress(minSdkVersion = 26)
    fun demoRetrySurvivesRecreationOpensExactProblemAndRequiresRemovalConfirmation() {
        val prefs = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
        val priorDemo = prefs.all["practice_demo"] as? Boolean
        val storage = context.getSharedPreferences("saved_retries", Context.MODE_PRIVATE)
        val priorQueue = storage.getString("v1/demo", null)
        prefs.edit().putBoolean("practice_demo", true).commit()
        storage.edit().remove("v1/demo").commit()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                onView(withId(R.id.nav_progress)).perform(click())
                onView(withText(R.string.saved_tab)).perform(click())
                onView(withId(R.id.savedEmpty)).check(matches(isDisplayed()))
                onView(withId(R.id.browseContests)).perform(scrollTo(), click())
                onView(withText("Open · 1")).perform(scrollTo(), click())
                onView(withId(R.id.saveRetry)).perform(scrollTo(), click())
                onView(withId(R.id.saveRetry)).check(matches(withText(R.string.saved_view))).perform(scrollTo(), click())
                screen.recreate()
                onView(withId(R.id.savedTitle)).check(matches(withText("4C · Registration System")))
                onView(withId(R.id.savedReason)).check(matches(withText(containsString("Practice round 4"))))
                onView(withId(R.id.savedDates)).check(matches(withText(containsString("Last verified"))))
                onView(withId(R.id.savedStatus)).perform(scrollTo()).check(matches(isDisplayed()))

                // Intercept the external handoff without depending on a browser or network.
                var request: Intent? = null
                val monitor = object : Instrumentation.ActivityMonitor() {
                    override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult {
                        request = intent
                        return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
                    }
                }
                instrumentation.addMonitor(monitor)
                try {
                    onView(withId(R.id.openSaved)).perform(scrollTo(), click())
                } finally {
                    instrumentation.removeMonitor(monitor)
                }
                assertEquals(Intent.ACTION_VIEW, request?.action)
                assertEquals("https://codeforces.com/contest/4/problem/C", request?.dataString)

                onView(withId(R.id.removeSaved)).perform(scrollTo(), click())
                onView(withId(android.R.id.button1)).inRoot(isDialog()).check(matches(isDisplayed()))
                pressBack()
                onView(withId(R.id.removeSaved)).perform(scrollTo(), click())
                onView(withId(android.R.id.button1)).inRoot(isDialog())
                    .check(matches(withText(R.string.saved_remove))).perform(click())
                onView(withId(R.id.savedEmpty)).check(matches(isDisplayed()))
                onView(withText(R.string.progress_contests_tab)).perform(click())
                onView(withId(R.id.saveRetry)).check(matches(withText(R.string.saved_add)))
            }
        } finally {
            storage.edit().putString("v1/demo", priorQueue).commit()
            val edit = prefs.edit()
            if (priorDemo == null) edit.remove("practice_demo") else edit.putBoolean("practice_demo", priorDemo)
            edit.commit()
        }
    }
}
