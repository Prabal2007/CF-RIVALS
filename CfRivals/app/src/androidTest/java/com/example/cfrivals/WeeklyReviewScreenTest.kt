package com.example.cfrivals

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.widget.TextView
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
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
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.ProgressLoad
import com.example.cfrivals.Models.RetryQueue
import com.example.cfrivals.Models.WeeklyProgress
import com.example.cfrivals.Models.WeeklyProgressViewModel
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WeeklyReviewScreenTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val profile get() = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val saved get() = context.getSharedPreferences("saved_retries", Context.MODE_PRIVATE)
    private var priorDemo: Boolean? = null
    private var priorQueue: String? = null

    @Before fun startDemo() {
        priorDemo = profile.all["practice_demo"] as? Boolean
        priorQueue = saved.getString("v1/demo", null)
        profile.edit().putBoolean("practice_demo", true).commit()
        saved.edit().remove("v1/demo").commit()
    }

    @After fun restore() {
        saved.edit().putString("v1/demo", priorQueue).commit()
        val edit = profile.edit()
        priorDemo?.let { edit.putBoolean("practice_demo", it) } ?: edit.remove("practice_demo")
        edit.commit()
    }

    private fun ActivityScenario<MainActivity>.openWeek(weeksAgo: Int, compare: Boolean = false): String {
        onView(withId(R.id.nav_progress)).perform(click())
        if (compare) onView(withId(R.id.compareSwitch)).perform(scrollTo(), click())
        // Anchor to the chart's actual snapshot even if the test crosses Monday UTC.
        var start = 0L
        onActivity {
            val model = ViewModelProvider(it)[WeeklyProgressViewModel::class.java]
            start = checkNotNull(model.state.value?.snapshot).weekly.currentWeek - weeksAgo * WeeklyProgress.WEEK
        }
        onView(withTagValue(equalTo<Any>(start))).perform(scrollTo(), click())
        var title = ""
        onActivity { title = it.findViewById<TextView>(R.id.weekTitle).text.toString() }
        return title
    }

    private fun visibleProblem(list: Int, identity: String) {
        onView(allOf(isDescendantOfA(withId(list)), withContentDescription(containsString(identity))))
            .check(matches(isDisplayed()))
    }

    @Test fun savedRetryReturnsToTheRoundTimelineAndTheSameWeekAfterRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            onView(withId(R.id.battleUncertain)).check(matches(withText(R.string.sample_unconfirmed)))
            screen.onActivity { it.findViewById<RecyclerView>(R.id.rvNotSolved).scrollToPosition(1) }
            visibleProblem(R.id.rvNotSolved, "4C · Rating 1300, Registration System")
            val week = screen.openWeek(2)
            onView(withId(R.id.weekSummary)).check(matches(withText(containsString("4 problems"))))
            // The contest card and the first rating header precede the first solve.
            screen.onActivity { it.findViewById<RecyclerView>(R.id.problemList).scrollToPosition(2) }
            visibleProblem(R.id.problemList, "4A · Rating 800, Watermelon")
            screen.onActivity { it.findViewById<RecyclerView>(R.id.problemList).scrollToPosition(0) }
            onView(withId(R.id.weekRounds)).check(matches(withContentDescription(containsString("Practice round 4"))))
                .perform(click())
            onView(withId(R.id.roundName)).check(matches(withText("Practice round 4")))
            onView(withText("Open · 1")).perform(scrollTo(), click())
            onView(withText("C. Registration System")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.toggleTimeline)).perform(scrollTo(), click())
            onView(withId(R.id.timeline)).check(matches(withText(containsString("TIME LIMIT EXCEEDED"))))
            onView(withId(R.id.saveRetry)).check(matches(withText(R.string.saved_add))).perform(scrollTo(), click())
            onView(withId(R.id.saveRetry)).check(matches(withText(R.string.saved_view))).perform(scrollTo(), click())
            screen.recreate()
            onView(withId(R.id.savedTitle)).perform(scrollTo()).check(matches(withText("4C · Registration System")))
            screen.onActivity {
                val entry = RetryQueue(it, PracticeProfile(demo = true)).read().single()
                assertEquals(4, entry.contestId)
                assertEquals("C", entry.index)
            }
            pressBack()
            onView(withId(R.id.roundName)).perform(scrollTo()).check(matches(withText("Practice round 4")))
            onView(withText("Open · 1")).check(matches(isChecked()))
            onView(withId(R.id.timeline)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.saveRetry)).check(matches(withText(R.string.saved_view)))
            pressBack()
            onView(withId(R.id.weekTitle)).check(matches(isDisplayed())).check(matches(withText(week)))
            onView(withId(R.id.weekRounds)).check(matches(isDisplayed()))
        }
    }

    @Test fun uncertainOwnerWeekOpensItsOwnRoundEvenWhenOnlyAnotherRoundIsShared() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            val week = screen.openWeek(3, compare = true)
            onView(withId(R.id.weekSummary)).check(matches(withText(R.string.weekly_partial_list)))
            onView(withId(R.id.weekRoundsTitle)).check(matches(withText("Practice round 1")))
            onView(withId(R.id.rivalProblems)).perform(click())
            onView(allOf(withId(R.id.weekRounds), withEffectiveVisibility(Visibility.VISIBLE))).check(doesNotExist())
            onView(withId(R.id.ownerProblems)).perform(click())
            // The unverified-results notice can leave the action below the fold at large text sizes.
            screen.onActivity {
                val button = it.findViewById<View>(R.id.weekRounds)
                button.requestRectangleOnScreen(Rect(0, 0, button.width, button.height), true)
            }
            onView(withId(R.id.weekRounds)).perform(click())
            onView(withId(R.id.roundName)).check(matches(withText("Practice round 1")))
            onView(withId(R.id.backToWeek)).perform(scrollTo(), click())
            onView(withId(R.id.weekTitle)).check(matches(isDisplayed())).check(matches(withText(week)))
            onView(withId(R.id.ownerProblems)).check(matches(isChecked()))
        }
    }

    @Test fun failedRefreshKeepsTheRoundAndMissingEvidenceNeverSubstitutesAnotherRound() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            val week = screen.openWeek(2)
            onView(withId(R.id.weekRounds)).perform(click())
            screen.onActivity {
                val model = ViewModelProvider(it)[WeeklyProgressViewModel::class.java]
                val state = model.state as MutableLiveData<ProgressLoad>
                state.value = checkNotNull(state.value).copy(failed = true)
            }
            onView(withId(R.id.statusText)).check(matches(withText(R.string.review_stale)))
            onView(withId(R.id.roundName)).check(matches(withText("Practice round 4")))
            screen.onActivity {
                val model = ViewModelProvider(it)[WeeklyProgressViewModel::class.java]
                val state = model.state as MutableLiveData<ProgressLoad>
                val snapshot = checkNotNull(state.value?.snapshot)
                val other = snapshot.review.rounds.single { round -> round.id == 1 }
                val missing = snapshot.review.copy(rounds = listOf(other), incomplete = true)
                state.value = ProgressLoad(snapshot.copy(review = missing))
            }
            onView(withId(R.id.weekRoundMissing)).check(matches(isDisplayed()))
            onView(withId(R.id.roundContent)).check(matches(not(isDisplayed())))
            pressBack()
            onView(withId(R.id.weekTitle)).check(matches(isDisplayed())).check(matches(withText(week)))
        }
    }
}
