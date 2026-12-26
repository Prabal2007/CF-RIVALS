package com.example.cfrivals

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cfrivals.Models.WeeklyProgress
import org.hamcrest.Matchers.equalTo
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WeeklyProgressScreenTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)

    private var previousDemo: Boolean? = null

    @Before fun useOfflineDemo() {
        previousDemo = prefs.all["practice_demo"] as? Boolean
        prefs.edit().putBoolean("practice_demo", true).commit()
    }

    @After fun restoreProfile() {
        val edit = prefs.edit()
        previousDemo?.let { edit.putBoolean("practice_demo", it) } ?: edit.remove("practice_demo")
        edit.commit()
    }

    @Test fun weekTapShowsExactRatingsAndRetainsTheWeekAcrossRecreation() {
        val current = WeeklyProgress.monday(System.currentTimeMillis() / 1000)
        fun week(ago: Int) = onView(withTagValue(equalTo<Any>(current - ago * WeeklyProgress.WEEK)))
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            onView(withId(R.id.nav_progress)).perform(click())
            onView(withText(R.string.progress_demo_scope)).check(matches(isDisplayed()))
            week(1).perform(scrollTo(), click())
            onView(withText("Rating 1700 · 1 problem")).check(matches(isDisplayed()))
            onView(withText("D. Mysterious Present")).check(matches(isDisplayed()))
            onView(withText("Unrated · 1 problem")).check(matches(isDisplayed()))
            onView(withText("A. Domino piling")).check(matches(isDisplayed()))
            screen.recreate()
            onView(withText("A. Domino piling")).check(matches(isDisplayed()))
            pressBack()
            week(3).perform(scrollTo(), click())
            onView(withId(R.id.weekSummary)).check(matches(withText(R.string.weekly_partial_list)))
            onView(withId(R.id.backToWeeks)).perform(click())
            onView(withId(R.id.older)).perform(scrollTo(), click())
            week(4).perform(scrollTo(), click())
            onView(withId(R.id.weekSummary)).check(matches(withText(R.string.progress_week_empty)))
            pressBack()
            week(5).perform(scrollTo(), click())
            onView(withText("A. Way Too Long Words")).check(matches(isDisplayed()))
            pressBack()
            onView(withId(R.id.newer)).perform(scrollTo(), click())
            week(0).perform(scrollTo()).check(matches(isDisplayed()))
        }
    }
}
