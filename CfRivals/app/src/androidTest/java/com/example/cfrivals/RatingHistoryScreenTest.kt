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
import com.example.cfrivals.Fragments.RatingHistoryPanel
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.RatingLoad
import com.example.cfrivals.Models.RatingScreen
import com.example.cfrivals.Models.ratingDemo
import com.example.cfrivals.databinding.RatingHistoryBinding
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RatingHistoryScreenTest {
    private val prefs get() = InstrumentationRegistry.getInstrumentation().targetContext
        .getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private var previousDemo: Boolean? = null

    @Before fun demo() {
        previousDemo = prefs.all["practice_demo"] as? Boolean
        prefs.edit().putBoolean("practice_demo", true).commit()
    }

    @After fun restore() {
        val edit = prefs.edit()
        previousDemo?.let { edit.putBoolean("practice_demo", it) } ?: edit.remove("practice_demo")
        edit.commit()
    }

    @Test fun selectRivalOnlyRoundAndRestoreItAfterRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            onView(withId(R.id.nav_progress)).perform(click())
            onView(withText(R.string.rating_tab)).perform(scrollTo(), click())
            onView(withId(R.id.ratingSource)).check(matches(withText(R.string.rating_demo)))
            onView(withId(R.id.ratingChange)).check(matches(withText("1317 → 1317 (no change)")))
            onView(withId(R.id.ratingCompare)).perform(scrollTo(), click())
            onView(withId(R.id.ratingChart)).perform(scrollTo())
                .check(matches(withContentDescription(containsString("Ada"))))
                .check(matches(withContentDescription(containsString("Lin"))))
            onView(withContentDescription(containsString("Study Jam"))).perform(scrollTo(), click())
            onView(withId(R.id.ratingParticipant)).check(matches(withText(containsString("Lin"))))
            onView(withId(R.id.ratingChange)).check(matches(withText("1323 → 1368 (+45)")))
            onView(withId(R.id.ratingContest)).check(matches(withText("Study Jam")))
            screen.recreate()
            onView(withId(R.id.ratingDetail)).perform(scrollTo())
                .check(matches(withContentDescription(containsString("Rank 61"))))
            onView(withId(R.id.ratingCompare)).perform(scrollTo(), click())
            onView(withId(R.id.ratingRival)).check(matches(not(isDisplayed())))
            onView(withId(R.id.ratingContest)).check(matches(withText("New Year Open")))
            pressBack()
            onView(withId(R.id.weeks)).perform(scrollTo()).check(matches(isDisplayed()))
        }
    }

    @Test fun emptyHistoryAndFailedRefreshAreDistinctAndWeeklyRemainsAvailable() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            screen.onActivity { activity ->
                val b = RatingHistoryBinding.inflate(activity.layoutInflater)
                var retry = false
                var weekly = false
                val panel = RatingHistoryPanel(b, PracticeProfile("Ada"), null,
                    request = { _, refresh -> retry = refresh }, weekly = { weekly = true })
                panel.render(RatingScreen(RatingLoad("Ada", loading = true)))
                assertTrue(b.ratingStatus.text.contains("Checking"))
                panel.render(RatingScreen(RatingLoad("Ada", failed = true)))
                assertTrue(b.ratingStatus.text.contains("Could not load"))
                b.ratingRefresh.performClick()
                assertTrue(retry)
                panel.render(RatingScreen(RatingLoad("Ada", emptyList())))
                assertTrue(b.ratingStatus.text.contains("no official rating changes"))
                b.ratingWeekly.performClick()
                assertTrue(weekly)
                val owner = ratingDemo(false).owner
                panel.render(RatingScreen(owner.copy(failed = true)))
                assertTrue(b.ratingStatus.text.contains("last verified"))
                assertEquals("New Year Open", b.ratingContest.text.toString())
                assertTrue(b.ratingChart.performClick())
                assertEquals("Campus Open", b.ratingContest.text.toString())
            }
        }
    }
}
