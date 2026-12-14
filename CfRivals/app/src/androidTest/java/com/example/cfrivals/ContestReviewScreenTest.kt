package com.example.cfrivals

import android.content.Context
import androidx.core.view.isVisible
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cfrivals.Fragments.ContestReviewPanel
import com.example.cfrivals.Models.ContestReview
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.databinding.ContestReviewBinding
import org.hamcrest.Matchers.containsString
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ContestReviewScreenTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)

    @Before fun startDemo() {
        prefs.edit().clear().putBoolean("practice_demo", true).commit()
    }

    @After fun reset() {
        prefs.edit().clear().commit()
    }

    @Test fun emptyHistoryAndMissingMetadataHaveDistinctMessages() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            screen.onActivity { activity ->
                val binding = ContestReviewBinding.inflate(activity.layoutInflater)
                val panel = ContestReviewPanel(binding, PracticeProfile(handle = "Student"), null) {}
                panel.render(ContestReview(emptyList(), incomplete = false), loading = false)
                assertTrue(binding.noRounds.isVisible)
                assertFalse(binding.coverage.isVisible)
                panel.render(ContestReview(emptyList(), incomplete = true), loading = false)
                assertTrue(binding.coverage.isVisible)
                assertFalse(binding.noRounds.isVisible)
            }
        }
    }

    @Test fun reviewFiltersReconcileAndSelectionSurvivesRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            onView(withId(R.id.nav_progress)).perform(click())
            onView(withText(R.string.progress_contests_tab)).perform(click())
            onView(withText(R.string.review_demo)).check(matches(isDisplayed()))
            onView(withText("Solved in seven days · 1 of 3 open at the finish")).check(matches(isDisplayed()))

            onView(withText("Open · 1")).perform(scrollTo(), click())
            onView(withText("C. Registration System")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText("A. Watermelon")).check(doesNotExist())
            onView(withId(R.id.toggleTimeline)).perform(scrollTo(), click())
            onView(withId(R.id.timeline)).check(matches(withText(containsString("TIME LIMIT EXCEEDED"))))
            onView(withId(R.id.openProblem)).check(matches(withText(R.string.review_retry_task)))

            screen.recreate()
            onView(withText("Open · 1")).check(matches(isChecked()))
            onView(withId(R.id.timeline)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText("Solved later · 2")).perform(scrollTo(), click())
            onView(withText("D. Mysterious Present")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText("Solved in 7 days · 1")).perform(scrollTo(), click())
            onView(withText("B. Before an Exam")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText("D. Mysterious Present")).check(doesNotExist())

            onView(withId(R.id.chooseRound)).perform(scrollTo(), click())
            onView(withText(containsString("Practice round 1"))).perform(click())
            onView(withText("Uncertain · 1")).perform(scrollTo(), click())
            onView(withText(R.string.review_retry_task)).check(doesNotExist())
            screen.recreate()
            onView(withId(R.id.roundName)).check(matches(withText("Practice round 1")))
            pressBack()
            onView(withId(R.id.weeks)).check(matches(isDisplayed()))
        }
    }
}
