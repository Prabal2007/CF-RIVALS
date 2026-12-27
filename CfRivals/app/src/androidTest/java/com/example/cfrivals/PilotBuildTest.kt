package com.example.cfrivals

import android.content.Context
import android.widget.TextView
import androidx.core.content.pm.PackageInfoCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PilotBuildTest {
    @Test fun showsInstalledVersion() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = app.packageManager
        val info = manager.getPackageInfo(app.packageName, 0)
        val version = requireNotNull(info.versionName)
        assertEquals("CF Rivals Pilot", manager.getApplicationLabel(app.applicationInfo).toString())
        assertEquals(2L, PackageInfoCompat.getLongVersionCode(info))
        assertTrue(version.matches(Regex("""1\.0\.0-pilot\.(local|[0-9a-f]{12})""")))

        val prefs = app.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
        val demo = prefs.all["practice_demo"] as? Boolean
        try {
            check(prefs.edit().putBoolean("practice_demo", true).commit())
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                onView(withId(R.id.nav_settings)).perform(click())
                onView(withId(R.id.pilotBuild)).perform(scrollTo())
                    .check(matches(withText(app.getString(R.string.pilot_build, version))))
                    .check(matches(isCompletelyDisplayed()))
                screen.onActivity {
                    assertTrue(it.findViewById<TextView>(R.id.pilotBuild).isTextSelectable)
                }
                onView(withId(R.id.pilotFeedback)).perform(scrollTo())
                    .check(matches(isCompletelyDisplayed()))
            }
        } finally {
            val edit = prefs.edit()
            if (demo == null) edit.remove("practice_demo") else edit.putBoolean("practice_demo", demo)
            check(edit.commit())
        }
    }
}
