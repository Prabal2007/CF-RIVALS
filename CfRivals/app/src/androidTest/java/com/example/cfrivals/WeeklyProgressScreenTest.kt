package com.example.cfrivals

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cfrivals.Models.WeeklyProgress
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WeeklyProgressScreenTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)

    @Before fun useOfflineDemo() { prefs.edit().clear().putBoolean("practice_demo", true).commit() }
    @After fun clearProfile() { prefs.edit().clear().commit() }

    @Test fun weekTapShowsExactRatingsAndRetainsTheWeekAcrossRecreation() {
        val current = WeeklyProgress.monday(System.currentTimeMillis() / 1000)
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            onView(withId(R.id.nav_progress)).perform(click())
            onView(withText(R.string.progress_demo_scope)).check(matches(isDisplayed()))
            onView(withTagValue(org.hamcrest.Matchers.equalTo<Any>(current - WeeklyProgress.WEEK))).perform(click())
            onView(withText("Rating 1000 · 1 problem")).check(matches(isDisplayed()))
            onView(withText("A. Theatre Square")).check(matches(isDisplayed()))
            onView(withText("Unrated · 1 problem")).check(matches(isDisplayed()))
            onView(withText("A. Domino piling")).check(matches(isDisplayed()))
            screen.recreate()
            onView(withText("A. Domino piling")).check(matches(isDisplayed()))
            pressBack()
            onView(withTagValue(org.hamcrest.Matchers.equalTo<Any>(current - 3 * WeeklyProgress.WEEK))).perform(click())
            onView(withText(R.string.progress_week_empty)).check(matches(isDisplayed()))
            onView(withId(R.id.backToWeeks)).perform(click())
            onView(withId(R.id.older)).perform(click())
            onView(withTagValue(org.hamcrest.Matchers.equalTo<Any>(current - 5 * WeeklyProgress.WEEK))).perform(click())
            onView(withText("A. Way Too Long Words")).check(matches(isDisplayed()))
            pressBack()
            onView(withId(R.id.newer)).perform(click())
            onView(withTagValue(org.hamcrest.Matchers.equalTo<Any>(current))).check(matches(isDisplayed()))
        }
    }
}
