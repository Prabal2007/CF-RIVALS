package com.example.cfrivals

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedContestScreenTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private var previousDemo: Boolean? = null

    @Before fun startDemo() {
        previousDemo = prefs.all["practice_demo"] as? Boolean
        prefs.edit().putBoolean("practice_demo", true).commit()
    }

    @After fun restoreMode() {
        val edit = prefs.edit()
        previousDemo?.let { edit.putBoolean("practice_demo", it) } ?: edit.remove("practice_demo")
        edit.commit()
    }

    private fun compare() {
        onView(withId(R.id.nav_progress)).perform(click())
        onView(withText(R.string.progress_contests_tab)).perform(scrollTo(), click())
        onView(withId(R.id.sharedCompare)).perform(scrollTo())
            .check(matches(isNotChecked())).perform(click()).check(matches(isChecked()))
        onView(withId(R.id.roundName)).check(matches(withText("Practice round 4")))
    }

    private fun checkRivalOpenProblem() {
        onView(withId(R.id.sharedTimeline))
            .check(matches(withText(context.getString(R.string.shared_readonly, "Lin"))))
        onView(withText("Open · 1")).check(matches(isChecked()))
        onView(withText("D. Mysterious Present")).perform(scrollTo()).check(matches(isDisplayed()))
        onView(withText("C. Registration System")).check(doesNotExist())
        onView(allOf(withId(R.id.saveRetry), withEffectiveVisibility(Visibility.VISIBLE))).check(doesNotExist())
        onView(withId(R.id.openProblem)).perform(scrollTo())
            .check(matches(withText(R.string.review_retry_task))).check(matches(isClickable()))
    }

    @Test fun publishedResultsAndElapsedTimesMatchTheProblemsOnEachSide() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compare()
            onView(withId(R.id.sharedOwner)).perform(scrollTo())
                .check(matches(isClickable()))
                .check(matches(withContentDescription(containsString("Ada · Rank 125 · -12 rating"))))
                .check(matches(withContentDescription(containsString("In round · 1 of 4 tried · A"))))
                .check(matches(withContentDescription(containsString("First solve · 10m 0s from start"))))
                .check(matches(withContentDescription(containsString("Solved in 7 days · 1 of 3 open at finish · B"))))
            onView(withId(R.id.sharedRival)).perform(scrollTo())
                .check(matches(isClickable()))
                .check(matches(withContentDescription(containsString("Lin · Rank 47 · +36 rating"))))
                .check(matches(withContentDescription(containsString("In round · 2 of 4 tried · A, C"))))
                .check(matches(withContentDescription(containsString("First solve · 5m 0s from start"))))
                .check(matches(withContentDescription(containsString("Solved in 7 days · 1 of 2 open at finish · B"))))
                .perform(click())
            onView(withText("In round · 2")).perform(scrollTo(), click())
            onView(withText("A. Watermelon")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText("C. Registration System")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText("B. Before an Exam")).check(doesNotExist())
            onView(withText("Solved in 7 days · 1")).perform(scrollTo(), click())
            onView(withText("B. Before an Exam")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.toggleTimeline)).perform(scrollTo(), click())
            onView(withId(R.id.timeline)).perform(scrollTo())
                .check(matches(withText(containsString("WRONG ANSWER"))))
                .check(matches(withText(containsString("OK"))))
        }
    }

    @Test fun rivalTimelineStaysReadOnlyAcrossRecreationAndSoloRoundChoiceReturns() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            compare()
            onView(withId(R.id.sharedRival)).perform(scrollTo(), click())
            onView(withText("Open · 1")).perform(scrollTo(), click())
            checkRivalOpenProblem()
            screen.recreate()
            onView(withId(R.id.sharedCompare)).check(matches(isChecked()))
            checkRivalOpenProblem()
            onView(withId(R.id.sharedOwner)).perform(scrollTo(), click())
            onView(withId(R.id.sharedTimeline))
                .check(matches(withText(context.getString(R.string.shared_mine, "Ada"))))
            onView(withText("All problems · 4")).check(matches(isChecked()))
            onView(withText("Open · 1")).perform(scrollTo(), click())
            onView(withText("C. Registration System")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.saveRetry)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.sharedCompare)).perform(scrollTo(), click()).check(matches(isNotChecked()))
            onView(allOf(withId(R.id.sharedRival), withEffectiveVisibility(Visibility.VISIBLE))).check(doesNotExist())
            onView(withId(R.id.chooseRound)).perform(scrollTo(), click())
            onView(withText(containsString("Practice round 1"))).inRoot(isDialog()).perform(click())
            onView(withId(R.id.roundName)).check(matches(withText("Practice round 1")))
            onView(withText("Uncertain · 1")).perform(scrollTo()).check(matches(isDisplayed()))
        }
    }
}
