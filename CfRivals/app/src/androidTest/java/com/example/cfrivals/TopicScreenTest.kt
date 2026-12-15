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
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TopicScreenTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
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

    private fun openTopics() {
        onView(withId(R.id.nav_progress)).perform(click())
        onView(withText(R.string.topic_tab)).perform(scrollTo(), click())
        onView(withId(R.id.topicSource)).check(matches(withText(containsString("Offline demo"))))
    }

    private fun bar(key: String) = onView(withTagValue(equalTo<Any>(key))).perform(scrollTo())
    private fun problem(id: String) = onView(withContentDescription(containsString(id)))

    private fun showUnfinished() {
        bar("binary search:primary")
            .check(matches(isClickable()))
            .check(matches(withContentDescription(containsString("1 of 2"))))
            .check(matches(withContentDescription(containsString("50%"))))
            .perform(click())
        problem("279B").perform(scrollTo()).check(matches(isDisplayed()))
        problem("706B").perform(scrollTo()).check(matches(isDisplayed()))
        onView(withId(R.id.topicFilter)).perform(scrollTo(), click())
        onView(withText(containsString(context.getString(R.string.topic_open))))
            .inRoot(isDialog()).perform(click())
    }

    @Test fun unfinishedFilterSurvivesRecreationAndBackReturnsToChart() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            openTopics()
            showUnfinished()
            problem("706B").perform(scrollTo()).check(matches(isDisplayed()))
            problem("279B").check(doesNotExist())
            screen.recreate()
            onView(withId(R.id.topicFilter))
                .check(matches(withText(containsString(context.getString(R.string.topic_open)))))
            problem("706B").perform(scrollTo()).check(matches(isDisplayed()))
            problem("279B").check(doesNotExist())
            pressBack()
            bar("binary search:primary").check(matches(isDisplayed()))
            onView(withId(R.id.topicCompare)).perform(scrollTo()).check(matches(isNotChecked()))
        }
    }

    @Test fun rivalAndRatingFilterUseTheSameProblemsAndPeriod() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openTopics()
            onView(withId(R.id.topicCompare)).perform(scrollTo(), click()).check(matches(isChecked()))
            bar("binary search:secondary")
                .check(matches(isClickable()))
                .check(matches(withContentDescription(containsString("Lin"))))
                .check(matches(withContentDescription(containsString("2 of 2"))))
                .check(matches(withContentDescription(containsString("100%"))))
            onView(withId(R.id.topicBand)).perform(scrollTo(), click())
            onView(withText(containsString("<1200"))).inRoot(isDialog()).perform(click())
            bar("binary search:primary")
                .check(matches(withContentDescription(containsString("0 of 1"))))
                .check(matches(withContentDescription(containsString("0%"))))
            bar("binary search:secondary")
                .check(matches(withContentDescription(containsString("1 of 1"))))
                .perform(click())
            problem("706B").perform(scrollTo()).check(matches(isDisplayed()))
            problem("279B").check(doesNotExist())
        }
    }

    @Test fun switchingPeriodsRestoresTheRecentCohort() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openTopics()
            onView(withId(R.id.topicEarlier)).perform(scrollTo(), click())
            bar("binary search:primary").check(matches(withContentDescription(containsString("2 of 2"))))
            onView(withId(R.id.topicLater)).perform(scrollTo(), click())
            bar("binary search:primary").check(matches(withContentDescription(containsString("1 of 2"))))
        }
    }

    @Test @SdkSuppress(minSdkVersion = 26)
    fun unfinishedProblemOpensTheCorrectCodeforcesLink() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openTopics()
            showUnfinished()
            var request: Intent? = null
            val monitor = object : Instrumentation.ActivityMonitor() {
                override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult {
                    request = intent
                    return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
                }
            }
            instrumentation.addMonitor(monitor)
            try {
                problem("706B").perform(scrollTo(), click())
            } finally {
                instrumentation.removeMonitor(monitor)
            }
            assertEquals(Intent.ACTION_VIEW, request?.action)
            assertEquals("https://codeforces.com/contest/706/problem/B", request?.dataString)
        }
    }
}
