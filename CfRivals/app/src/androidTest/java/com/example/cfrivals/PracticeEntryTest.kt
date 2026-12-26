package com.example.cfrivals

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cfrivals.Models.CFSessionCache
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PracticeEntryTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get() = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)

    @Before fun startWithEmptyProfile() {
        prefs.edit().clear().commit()
        CFSessionCache.clear()
    }

    @After fun restoreEmptyProfile() = startWithEmptyProfile()

    @Test fun freshLauncherOffersAnOfflinePracticeListThatSurvivesRecreation() {
        val launcher = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        ActivityScenario.launch<MainActivity>(launcher).use { screen ->
            onView(withId(R.id.editUserHandle)).check(matches(isDisplayed()))
            onView(withId(R.id.btnDemo)).perform(scrollTo(), click())
            onView(withText(R.string.unfinished_title)).check(matches(isDisplayed()))
            onView(withText("B. Interesting drink")).check(matches(isDisplayed()))
            onView(withText("A. Watermelon")).check(doesNotExist())
            onView(withText("A. Theatre Square")).check(doesNotExist())
            screen.recreate()
            onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
            onView(withText("C. Registration System")).check(matches(isDisplayed()))
        }
    }

    @Test fun existingPairStillOpensHomeAndSurvivesExploringTheDemo() {
        prefs.edit().putString("my_handle", "Example").putString("rival_handle", "Other").commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withId(R.id.txtUserHandle)).check(matches(withText("Example")))
            onView(withId(R.id.nav_settings)).perform(click())
            onView(withId(R.id.btnDemo)).perform(scrollTo(), click())
            onView(withText(R.string.sample_subtitle)).check(matches(isDisplayed()))
            assertEquals("Example", prefs.getString("my_handle", null))
            assertEquals("Other", prefs.getString("rival_handle", null))
        }
    }

    @Test fun returningSoloHandleOpensItsOwnPracticeBoard() {
        prefs.edit().putString("my_handle", "Example").commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withText(R.string.unfinished_title)).check(matches(isDisplayed()))
            onView(withText(context.getString(R.string.solo_subtitle, "Example"))).check(matches(isDisplayed()))
        }
    }
}
