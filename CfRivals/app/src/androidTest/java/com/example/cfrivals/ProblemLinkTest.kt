package com.example.cfrivals

import android.app.Instrumentation
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProblemLinkTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val url = "https://codeforces.com/contest/4/problem/C"

    private fun openWithoutBrowser(error: RuntimeException) {
        var request: Intent? = null
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_VIEW) return null
                request = intent
                throw error
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            onView(withId(R.id.openSaved)).perform(scrollTo(), click())
        } finally {
            instrumentation.removeMonitor(monitor)
        }
        assertEquals(url, request?.dataString)
        checkDialog()
    }

    private fun checkDialog() {
        onView(withText(R.string.problem_link_unavailable)).inRoot(isDialog())
            .check(matches(isDisplayed()))
        onView(withText(url)).inRoot(isDialog()).check { view, missing ->
            if (missing != null) throw missing
            val link = view as TextView
            assertTrue(link.isTextSelectable)
            assertTrue(isCompletelyDisplayed().matches(link))
            assertEquals(0, link.layout.getEllipsisCount(link.lineCount - 1))
        }
        for (label in listOf(R.string.problem_link_copy, R.string.problem_link_close)) {
            onView(withText(label)).inRoot(isDialog()).check(matches(isCompletelyDisplayed()))
                .check(matches(isClickable()))
        }
    }

    @Test @SdkSuppress(minSdkVersion = 26)
    fun missingOrBlockedBrowserKeepsTheSavedProblem() {
        val prefs = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
        val priorDemo = prefs.all["practice_demo"] as? Boolean
        val storage = context.getSharedPreferences("saved_retries", Context.MODE_PRIVATE)
        val priorQueue = storage.getString("v1/demo", null)
        val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
        var copied = false
        val listener = ClipboardManager.OnPrimaryClipChangedListener { copied = true }
        prefs.edit().putBoolean("practice_demo", true).commit()
        storage.edit().remove("v1/demo").commit()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                onView(withId(R.id.nav_progress)).perform(click())
                onView(withText(R.string.saved_tab)).perform(scrollTo(), click())
                onView(withId(R.id.browseContests)).perform(scrollTo(), click())
                onView(withText("Open · 1")).perform(scrollTo(), click())
                onView(withId(R.id.saveRetry)).perform(scrollTo(), click())
                onView(withId(R.id.saveRetry)).perform(scrollTo(), click())
                val saved = requireNotNull(storage.getString("v1/demo", null))

                clipboard.addPrimaryClipChangedListener(listener)
                openWithoutBrowser(ActivityNotFoundException())
                screen.recreate()
                checkDialog()
                onView(withText(R.string.problem_link_close)).inRoot(isDialog()).perform(click())
                onView(withText(url)).check(doesNotExist())
                assertFalse(copied)

                openWithoutBrowser(SecurityException())
                assertFalse(copied)
                onView(withText(R.string.problem_link_copy)).inRoot(isDialog()).perform(click())
                onView(withText(url)).check(doesNotExist())
                onView(withId(R.id.savedTitle)).perform(scrollTo()).check(matches(withText("4C · Registration System")))
                val clip = requireNotNull(clipboard.primaryClip)
                assertEquals(1, clip.itemCount)
                assertEquals(url, clip.getItemAt(0).text.toString())
                assertEquals(saved, storage.getString("v1/demo", null))
            }
        } finally {
            clipboard.removePrimaryClipChangedListener(listener)
            storage.edit().putString("v1/demo", priorQueue).commit()
            val edit = prefs.edit()
            if (priorDemo == null) edit.remove("practice_demo") else edit.putBoolean("practice_demo", priorDemo)
            edit.commit()
        }
    }
}
