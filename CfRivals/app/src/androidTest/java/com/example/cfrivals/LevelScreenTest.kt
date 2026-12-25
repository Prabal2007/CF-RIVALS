package com.example.cfrivals

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onData
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.ReviewOutcome
import com.example.cfrivals.Models.SavedRetry
import com.example.cfrivals.Models.WeeklyProgressViewModel
import com.google.gson.Gson
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LevelScreenTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val profile get() = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val saved get() = context.getSharedPreferences("saved_retries", Context.MODE_PRIVATE)
    private val levels get() = context.getSharedPreferences("practice_levels", Context.MODE_PRIVATE)
    private var demo: Boolean? = null
    private var queue: String? = null
    private var band: Int? = null

    @Before fun sample() {
        demo = profile.all["practice_demo"] as? Boolean
        queue = saved.getString("v1/demo", null)
        band = levels.all["demo"] as? Int
        profile.edit().putBoolean("practice_demo", true).commit()
        saved.edit().remove("v1/demo").commit()
        levels.edit().remove("demo").commit()
    }

    @After fun restore() {
        val edit = profile.edit()
        demo?.let { edit.putBoolean("practice_demo", it) } ?: edit.remove("practice_demo")
        edit.commit()
        saved.edit().putString("v1/demo", queue).commit()
        val choice = levels.edit()
        band?.let { choice.putInt("demo", it) } ?: choice.remove("demo")
        choice.commit()
    }

    private fun open() {
        onView(withId(R.id.nav_progress)).perform(click())
        onView(withId(R.id.weeklyLevels)).perform(scrollTo(), click())
    }
    private fun tagged(tag: String) = onView(withTagValue(equalTo<Any>(tag))).perform(scrollTo())
    private fun choose(value: String) = onData(equalTo(value)).inRoot(isDialog()).perform(click())

    private fun openSavedAt(position: Int, size: Int) {
        open()
        tagged("save:977C").perform(click()).check(matches(withText(R.string.saved_view)))
        // Seeding before the demo import would move the synthetic problems to Uncertain.
        val gson = Gson()
        val target = gson.fromJson(saved.getString("v1/demo", null), Array<SavedRetry>::class.java).single()
        val items = (1..size).map { i ->
            if (i == position) target else target.copy(
                contestId = 40000 + i, title = "Example $i", roundName = "Sample $i"
            )
        }
        assertTrue(items.all { it.outcome == ReviewOutcome.OPEN && !it.uncertain })
        assertEquals(position - 1, items.indexOfFirst { it.contestId == 977 && it.index == "C" })
        assertTrue(saved.edit().putString("v1/demo", gson.toJson(items)).commit())
        tagged("save:977C").perform(click())
    }

    private fun checkTarget(cards: Int) {
        onView(withId(R.id.savedItems)).check(matches(hasChildCount(cards)))
        onView(allOf(withId(R.id.savedTitle), withText("977C · Less or Equal"))).check(matches(isDisplayed()))
    }

    @Test fun distantSavedProblemSurvivesRotation() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            openSavedAt(500, 500)
            checkTarget(5)
            val range = context.getString(R.string.saved_range, 496, 500, 500)
            onView(withId(R.id.savedRange)).check(matches(withText(range)))
            screen.recreate()
            checkTarget(5)
            pressBack()
            tagged("save:977C").check(matches(withText(R.string.saved_view)))
        }
    }

    @Test fun refreshMovesTheLinkedProblemAheadOfUncertainRows() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            openSavedAt(31, 31)
            checkTarget(1)
            screen.onActivity {
                ViewModelProvider(it)[WeeklyProgressViewModel::class.java]
                    .load(PracticeProfile(demo = true), refresh = true)
            }
            checkTarget(15)
            val uncertain = context.getString(R.string.review_filter, context.getString(R.string.review_uncertain), 30)
            onView(withText(uncertain)).perform(scrollTo(), click())
            onView(withText("40001C · Example 1")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.showMoreSaved)).perform(scrollTo(), click())
            screen.recreate()
            onView(withText("40016C · Example 16")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.savedChanges)).perform(scrollTo(), click())
            onView(withText("40001C · Example 1")).perform(scrollTo()).check(matches(isDisplayed()))
        }
    }

    @Test fun emptyLastPageFallsBackAfterRemoval() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openSavedAt(16, 31)
            checkTarget(15)
            onView(withId(R.id.previousSaved)).perform(scrollTo(), click())
            onView(withText("40001C · Example 1")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.showMoreSaved)).perform(scrollTo(), click())
            checkTarget(15)
            onView(withId(R.id.showMoreSaved)).perform(scrollTo(), click())
            onView(withId(R.id.savedTitle)).check(matches(withText("40031C · Example 31")))
            onView(withId(R.id.removeSaved)).perform(scrollTo(), click())
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
            onView(withId(R.id.savedItems)).check(matches(hasChildCount(15)))
            onView(withText("40030C · Example 30")).perform(scrollTo()).check(matches(isDisplayed()))
        }
    }

    @Test fun saveChallengeAndRetryThenRestoreFilterAfterRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            open()
            tagged("save:977C").check(matches(withContentDescription(containsString("Less or Equal"))))
                .perform(click()).check(matches(withText(R.string.saved_view))).perform(click())
            onView(withId(R.id.savedTitle)).check(matches(withText(containsString("977C"))))
            onView(withId(R.id.savedReason)).check(matches(withText(containsString("Saved from Levels"))))
            pressBack()
            tagged("level:1100:owner").check(matches(withContentDescription(containsString("1 of 2"))))
                .check(matches(withContentDescription(containsString("Small sample")))).perform(click())
            onView(withId(R.id.levelFilter)).perform(scrollTo(), click())
            choose("Unfinished (1)")
            tagged("save:706B").perform(click()).check(matches(withText(R.string.saved_view))).perform(click())
            screen.recreate()
            onView(withText(containsString("706B · Interesting drink"))).check(matches(isDisplayed()))
            pressBack()
            onView(withId(R.id.levelFilter)).check(matches(withText(containsString("Unfinished (1)"))))
            tagged("save:706B").check(matches(withText(R.string.saved_view)))
            pressBack()
            tagged("save:977C").check(matches(withText(R.string.saved_view)))
        }
    }

    @Test fun rivalListIsReadOnlyAndBandChoicePersistsAcrossRestart() {
        ActivityScenario.launch(MainActivity::class.java).use {
            open()
            onView(withId(R.id.levelCompare)).perform(scrollTo(), click())
            tagged("level:1100:rival").check(matches(withContentDescription(containsString("Lin")))).perform(click())
            onView(withId(R.id.levelNotice)).check(matches(withText(R.string.saved_topic_rival)))
            onView(allOf(withId(R.id.topicSaveRetry), withEffectiveVisibility(Visibility.VISIBLE))).check(doesNotExist())
            pressBack()
            onView(withId(R.id.levelBand)).perform(scrollTo(), click())
            choose(context.getString(R.string.level_pair, 3000, 3100))
            onView(withId(R.id.levelEmpty)).perform(scrollTo()).check(matches(isDisplayed()))
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            open()
            onView(withId(R.id.levelBand)).check(matches(withText(containsString("3000"))))
        }
    }
}
