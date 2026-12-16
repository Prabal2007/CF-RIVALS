package com.example.cfrivals

import android.content.Context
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
import androidx.test.platform.app.InstrumentationRegistry
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.equalTo
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TopicRetryScreenTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val profile get() = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val storage get() = context.getSharedPreferences("saved_retries", Context.MODE_PRIVATE)
    private var previousDemo: Boolean? = null
    private var previousQueue: String? = null

    @Before fun sample() {
        previousDemo = profile.all["practice_demo"] as? Boolean
        previousQueue = storage.getString("v1/demo", null)
        profile.edit().putBoolean("practice_demo", true).commit()
        storage.edit().remove("v1/demo").commit()
    }

    @After fun restore() {
        val edit = profile.edit()
        previousDemo?.let { edit.putBoolean("practice_demo", it) } ?: edit.remove("practice_demo")
        edit.commit()
        storage.edit().putString("v1/demo", previousQueue).commit()
    }

    private fun tab(id: Int) = onView(withText(id)).perform(scrollTo(), click())
    private fun pick(tag: String) = onView(withTagValue(equalTo<Any>(tag))).perform(scrollTo(), click())
    private fun action() = onView(allOf(withId(R.id.topicSaveRetry), withEffectiveVisibility(Visibility.VISIBLE)))
    private fun unfinished() {
        onView(withId(R.id.topicFilter)).perform(scrollTo(), click())
        onView(withText("Unfinished (1)")).inRoot(isDialog()).perform(click())
    }

    @Test fun saveFromChartReturnToSameFilterAndRemoveTheOnlyCopy() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            onView(withId(R.id.nav_progress)).perform(click())
            tab(R.string.saved_tab)
            onView(withId(R.id.browseTopics)).perform(scrollTo(), click())
            pick("binary search:primary")
            unfinished()
            action().perform(scrollTo()).check(matches(withText(R.string.saved_add)))
                .check(matches(withContentDescription(containsString("Interesting drink")))).perform(click())
            action().check(matches(withText(R.string.saved_view))).perform(click())
            onView(withId(R.id.savedTitle)).check(matches(withText("706B · Interesting drink")))
            onView(withId(R.id.savedReason)).check(matches(withText(containsString("Saved from practice"))))
            screen.recreate()
            onView(withId(R.id.savedTitle)).check(matches(withText("706B · Interesting drink")))
            pressBack()
            onView(withId(R.id.topicFilter)).check(matches(withText(containsString("Unfinished (1)"))))
            action().check(matches(withText(R.string.saved_view)))
            pressBack()
            pick("sortings:primary")
            unfinished()
            action().perform(scrollTo()).check(matches(withText(R.string.saved_view))).perform(click())
            onView(withId(R.id.removeSaved)).perform(scrollTo(), click())
            onView(withId(android.R.id.button1)).inRoot(isDialog())
                .check(matches(withText(R.string.saved_remove))).perform(click())
            onView(withId(R.id.savedEmpty)).check(matches(isDisplayed()))
            pressBack()
            action().perform(scrollTo()).check(matches(withText(R.string.saved_add)))
        }
    }

    @Test fun aPreviousSoloPeriodBelongsToTheOwnerButRivalListsAreReadOnly() {
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withId(R.id.nav_progress)).perform(click())
            tab(R.string.topic_tab)
            pick("math:secondary")
            action().perform(scrollTo()).check(matches(withText(R.string.saved_add)))
            pressBack()
            pick("binary search:primary")
            unfinished()
            action().perform(scrollTo(), click())
            pressBack()
            onView(withId(R.id.topicCompare)).perform(scrollTo(), click())
            pick("binary search:secondary")
            onView(withId(R.id.topicQueueNotice)).check(matches(withText(R.string.saved_topic_rival)))
            action().check(doesNotExist())
            pressBack()
            pick("dp:secondary")
            onView(withId(R.id.problemTitle)).check(matches(withText(containsString("4D"))))
            action().check(doesNotExist())
        }
    }

    @Test fun contestAndTopicsShareOneProblemIdentity() {
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withId(R.id.nav_progress)).perform(click())
            tab(R.string.topic_tab)
            pick("hashing:primary")
            action().perform(scrollTo(), click())
            tab(R.string.progress_contests_tab)
            onView(withText("Open · 1")).perform(scrollTo(), click())
            onView(withId(R.id.saveRetry)).perform(scrollTo())
                .check(matches(withText(R.string.saved_view))).perform(click())
            onView(withId(R.id.savedTitle)).check(matches(withText("4C · Registration System")))
            onView(withId(R.id.savedReason)).check(matches(withText(containsString("Saved from practice"))))
        }
    }
}
