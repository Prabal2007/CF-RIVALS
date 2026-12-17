package com.example.cfrivals

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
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
import com.example.cfrivals.Models.ProgressLoad
import com.example.cfrivals.Models.ReviewOutcome
import com.example.cfrivals.Models.SavedRetry
import com.example.cfrivals.Models.WeeklyProgressViewModel
import com.example.cfrivals.Models.contestDemo
import com.google.gson.Gson
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SavedChangesScreenTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val profile get() = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val storage get() = context.getSharedPreferences("saved_retries", Context.MODE_PRIVATE)
    private var oldDemo: Boolean? = null
    private var oldQueue: String? = null

    @Before fun useDemo() {
        oldDemo = profile.all["practice_demo"] as? Boolean
        oldQueue = storage.getString("v1/demo", null)
        profile.edit().putBoolean("practice_demo", true).commit()
    }

    @After fun restore() {
        storage.edit().putString("v1/demo", oldQueue).commit()
        val edit = profile.edit()
        oldDemo?.let { edit.putBoolean("practice_demo", it) } ?: edit.remove("practice_demo")
        edit.commit()
    }

    private fun open(vararg retries: SavedRetry, checks: (ActivityScenario<MainActivity>) -> Unit) {
        // Seed prior results only. Opening Progress reconciles them with the real demo import.
        storage.edit().putString("v1/demo", Gson().toJson(retries)).commit()
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            onView(withId(R.id.nav_progress)).perform(click())
            onView(withText(R.string.saved_tab)).perform(scrollTo(), click())
            checks(screen)
        }
    }

    private fun summary(text: String) = onView(withId(R.id.savedSummary))
        .perform(scrollTo()).check(matches(isDisplayed())).check(matches(withText(containsString(text))))

    private fun toggle(label: Int) = onView(withId(R.id.savedChanges))
        .check(matches(withText(label))).perform(scrollTo(), click())

    @Test fun changesSurviveRecreationAndRemovingTheLastChangeRestoresAllSaved() {
        val then = System.currentTimeMillis() / 1000 - 18 * 86400L
        val books = SavedRetry(279, "B", "Books", "Practice round 279", 1400, then, then, practice = true)
        val challenge = SavedRetry(977, "C", "Less or Equal", "Practice round 977", 1200, then, then, challenge = true)
        open(books, challenge) { screen ->
            summary("Last checked").check(matches(withText(containsString("1 solved"))))
            onView(withText(containsString("Not tried yet"))).perform(scrollTo()).check(matches(isDisplayed()))
            toggle(R.string.saved_show_changes)
            onView(withId(R.id.savedTitle)).check(matches(withText("279B · Books")))
            onView(withId(R.id.savedChange)).perform(scrollTo()).check(matches(withText(R.string.saved_change_solved)))
            screen.recreate()
            onView(withId(R.id.savedTitle)).check(matches(withText("279B · Books")))
            toggle(R.string.saved_show_all)
            onView(withText("977C · Less or Equal")).perform(scrollTo()).check(matches(isDisplayed()))
            toggle(R.string.saved_show_changes)
            onView(withId(R.id.removeSaved)).check(matches(withContentDescription(containsString("279B"))))
                .perform(scrollTo(), click())
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
            summary("No changes")
            onView(withId(R.id.savedChanges)).check(matches(not(isDisplayed())))
            onView(withId(R.id.savedTitle)).check(matches(withText("977C · Less or Equal")))
            onView(withId(R.id.openSaved)).check(matches(withText(R.string.review_open_task)))
        }
    }

    @Test fun matchingRejudgeAndUnconfirmedSolveStayDistinctDuringAFailedCheck() {
        val now = System.currentTimeMillis() / 1000
        val original = contestDemo(now).rounds.single { it.id == 4 }.problems.single { it.problem.index == "C" }
            .events.single { it.author?.participantType == "PRACTICE" }
        val checked = now - 86400
        val solved = SavedRetry(
            4, "C", "Registration System", "Practice round 4", 1300, checked, checked,
            ReviewOutcome.LATER, original.creationTimeSeconds, acceptedSubmissionId = original.id
        )
        val title = "A long saved title that spans multiple lines without losing its problem identity"
        val missing = solved.copy(contestId = 706, index = "B", title = title, roundName = "Practice round 706",
            practice = true, acceptedSubmissionId = 9999)
        open(solved, missing) { screen ->
            summary("1 reopened").check(matches(withText(containsString("1 unconfirmed"))))
            onView(allOf(withId(R.id.savedChange), withText(R.string.saved_change_reopened)))
                .perform(scrollTo()).check(matches(isDisplayed()))
            onView(allOf(withId(R.id.savedChange), withText(R.string.saved_change_unconfirmed)))
                .perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText("706B · $title")).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withText(containsString("Last verified as Solved"))).perform(scrollTo()).check(matches(isDisplayed()))
            val before = checkNotNull(storage.getString("v1/demo", null))

            // Deliver transient UI states without issuing network requests or touching a real profile.
            fun show(load: ProgressLoad) = screen.onActivity { activity ->
                val model = ViewModelProvider(activity)[WeeklyProgressViewModel::class.java]
                (model.state as MutableLiveData<ProgressLoad>).value = load
            }
            show(ProgressLoad(loading = true))
            onView(withId(R.id.statusText)).check(matches(withText(R.string.saved_loading)))
            onView(withId(R.id.spinner)).check(matches(isDisplayed()))
            show(ProgressLoad(failed = true))
            onView(withId(R.id.statusText)).check(matches(withText(R.string.saved_stale)))
            onView(withId(R.id.retry)).check(matches(isDisplayed()))
            summary("1 reopened").check(matches(withText(containsString("1 unconfirmed"))))
            assertEquals(before, storage.getString("v1/demo", null))
            // The importer timestamps checks to the second and ignores same-second replays.
            val lastCheck = Gson().fromJson(before, Array<SavedRetry>::class.java).first().lastRefreshAt
            val untilNextSecond = (lastCheck + 1) * 1000 - System.currentTimeMillis()
            if (untilNextSecond in 1L..1000L) SystemClock.sleep(untilNextSecond)
            onView(withId(R.id.retry)).perform(click())
            summary("No changes")
            onView(allOf(withId(R.id.savedChange), withEffectiveVisibility(Visibility.VISIBLE))).check(doesNotExist())
            onView(withText(containsString("Last verified as Solved"))).perform(scrollTo()).check(matches(isDisplayed()))
        }
    }
}
