package com.example.cfrivals

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cfrivals.Models.WeeklyProgress
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WeeklyComparisonScreenTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val prefs get() = instrumentation.targetContext.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private var previousDemo: Boolean? = null

    @Before fun useDemo() {
        previousDemo = prefs.all["practice_demo"] as? Boolean
        prefs.edit().putBoolean("practice_demo", true).commit()
    }

    @After fun restoreProfile() {
        val edit = prefs.edit()
        previousDemo?.let { edit.putBoolean("practice_demo", it) } ?: edit.remove("practice_demo")
        edit.commit()
    }

    private fun comparePreviousWeek() {
        val previous = WeeklyProgress.monday(System.currentTimeMillis() / 1000) - WeeklyProgress.WEEK
        onView(withId(R.id.nav_progress)).perform(click())
        onView(withId(R.id.compareSwitch)).perform(scrollTo(), click()).check(matches(isChecked()))
        onView(withId(R.id.ownerLabel)).check(matches(withText(containsString("Ada"))))
        onView(withId(R.id.rivalLabel)).check(matches(withText(containsString("Lin"))))
        onView(withTagValue(equalTo<Any>(previous)))
            .perform(scrollTo())
            .check(matches(isClickable()))
            .check(matches(withContentDescription(containsString("Ada"))))
            .check(matches(withContentDescription(containsString("2 problems"))))
            .check(matches(withContentDescription(containsString("Lin"))))
            .check(matches(withContentDescription(containsString("3 problems"))))
            .perform(click())
    }

    @Test fun weekListsFollowTheSelectedHandleAcrossRecreationAndReturnToSolo() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            comparePreviousWeek()
            onView(withId(R.id.ownerProblems))
                .check(matches(isChecked()))
                .check(matches(withText(containsString("Ada"))))
                .check(matches(withText(containsString("2"))))
            onView(withText(containsString("Theatre Square"))).check(matches(isDisplayed()))
            onView(withText("Unrated · 1 problem")).check(matches(isDisplayed()))
            onView(withId(R.id.rivalProblems))
                .check(matches(withText(containsString("Lin"))))
                .check(matches(withText(containsString("3"))))
                .perform(click())
            onView(withText("Rating 800 · 1 problem")).check(matches(isDisplayed()))
            onView(withText(containsString("Watermelon"))).check(matches(isDisplayed()))
            screen.recreate()
            onView(withId(R.id.rivalProblems)).check(matches(isChecked()))
            onView(withText(containsString("Watermelon"))).check(matches(isDisplayed()))
            onView(withId(R.id.ownerProblems)).perform(click())
            onView(withText(containsString("Theatre Square"))).check(matches(isDisplayed()))
            pressBack()
            onView(withId(R.id.compareSwitch)).perform(scrollTo()).check(matches(isChecked())).perform(click())
            onView(withId(R.id.compareSwitch)).check(matches(isNotChecked()))
            val previous = WeeklyProgress.monday(System.currentTimeMillis() / 1000) - WeeklyProgress.WEEK
            onView(withTagValue(equalTo<Any>(previous)))
                .perform(scrollTo())
                .check(matches(not(withContentDescription(containsString("Lin")))))
                .perform(click())
            onView(withId(R.id.rivalProblems)).check(matches(not(isDisplayed())))
            onView(withText("A. Domino piling")).check(matches(isDisplayed()))
        }
    }

    @Test fun enablingAndDisablingComparisonKeepsTheHistoricalPage() {
        val current = WeeklyProgress.monday(System.currentTimeMillis() / 1000)
        val older = withTagValue(equalTo<Any>(current - 5 * WeeklyProgress.WEEK))
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withId(R.id.nav_progress)).perform(click())
            onView(withId(R.id.older)).perform(scrollTo(), click())
            onView(withId(R.id.compareSwitch)).perform(scrollTo(), click())
            onView(older).perform(scrollTo()).check(matches(withContentDescription(containsString("Lin"))))
            onView(withId(R.id.compareSwitch)).perform(scrollTo(), click())
            onView(older).perform(scrollTo(), click())
            onView(withText("A. Way Too Long Words")).check(matches(isDisplayed()))
        }
    }

    @Test @SdkSuppress(minSdkVersion = 26)
    fun rivalProblemOpensItsOwnCodeforcesUrl() {
        ActivityScenario.launch(MainActivity::class.java).use {
            comparePreviousWeek()
            onView(withId(R.id.rivalProblems)).perform(click())
            var request: Intent? = null
            val monitor = object : Instrumentation.ActivityMonitor() {
                override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult {
                    request = intent
                    return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
                }
            }
            instrumentation.addMonitor(monitor)
            try {
                onView(withText(containsString("Watermelon"))).perform(click())
            } finally {
                instrumentation.removeMonitor(monitor)
            }
            assertEquals(Intent.ACTION_VIEW, request?.action)
            assertEquals("https://codeforces.com/contest/4/problem/A", request?.dataString)
        }
    }
}
