package com.example.cfrivals

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import androidx.appcompat.R as AppCompatR
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import com.google.android.material.R as MaterialR

@RunWith(AndroidJUnit4::class)
class AppearanceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun freshProfile() {
        context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE).edit().clear().commit()
        resetMode()
    }

    @After fun resetMode() {
        context.getSharedPreferences("display_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        }
    }

    @Test fun themeChangesPreserveTheDraftAndTheChoiceSurvivesRelaunch() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            onView(withId(R.id.themeSystem)).check(matches(isChecked()))
            onView(withId(R.id.editUserHandle)).perform(replaceText("PracticeDraft"), closeSoftKeyboard())
            onView(withId(R.id.themeLight)).perform(scrollTo(), click())
            onView(withId(R.id.themeLight)).check(matches(isChecked()))
            assertModeAndContrast(screen, Configuration.UI_MODE_NIGHT_NO)
            onView(withId(R.id.themeDark)).perform(scrollTo(), click())
            onView(withId(R.id.editUserHandle)).check(matches(withText("PracticeDraft")))
            onView(withId(R.id.themeDark)).check(matches(isChecked()))
            assertModeAndContrast(screen, Configuration.UI_MODE_NIGHT_YES)
        }
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            onView(withId(R.id.themeDark)).check(matches(isChecked()))
            assertModeAndContrast(screen, Configuration.UI_MODE_NIGHT_YES)
            onView(withId(R.id.themeSystem)).perform(scrollTo(), click())
            onView(withId(R.id.themeSystem)).check(matches(isChecked()))
            assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.getDefaultNightMode())
        }
    }

    private fun assertModeAndContrast(screen: ActivityScenario<MainActivity>, expected: Int) {
        screen.onActivity { activity ->
            assertEquals(expected, activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            fun color(attr: Int): Int {
                val value = TypedValue()
                assertTrue(activity.theme.resolveAttribute(attr, value, true))
                return value.data
            }
            fun contrast(label: String, ink: Int, surface: Int, minimum: Double = 4.5) {
                val ratio = ColorUtils.calculateContrast(ink, surface)
                assertTrue("$label contrast $ratio, expected at least $minimum", ratio >= minimum)
            }
            val card = color(R.attr.app_card)
            val background = color(R.attr.app_background)
            val light = expected == Configuration.UI_MODE_NIGHT_NO
            assertEquals(background, color(android.R.attr.statusBarColor))
            assertEquals(light, color(android.R.attr.windowLightStatusBar) != 0)
            val darkIcons = Build.VERSION.SDK_INT >= 27 && light
            if (Build.VERSION.SDK_INT >= 27) {
                assertEquals(light, color(android.R.attr.windowLightNavigationBar) != 0)
            }
            val bar = color(android.R.attr.navigationBarColor)
            assertEquals(if (darkIcons) background else activity.getColor(R.color.background_dark), bar)
            contrast("System navigation icons", if (darkIcons) Color.BLACK else Color.WHITE, bar, 3.0)

            val outline = requireNotNull(AppCompatResources.getColorStateList(activity, R.color.handle_outline))
            contrast("Handle outline", outline.defaultColor, card, 3.0)
            val focused = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_focused)
            assertEquals(color(R.attr.neon_accent), outline.getColorForState(focused, outline.defaultColor))
            val profilePanel = AppCompatResources.getDrawable(activity, R.drawable.bg_prof_card) as GradientDrawable
            assertEquals(card, requireNotNull(profilePanel.color).defaultColor)
            for (surface in listOf(card, background)) {
                contrast("Body", color(R.attr.app_text_primary), surface)
                contrast("Secondary", color(R.attr.app_text_secondary), surface)
                contrast("Ahead", activity.getColor(R.color.you_green), surface)
                contrast("Behind", activity.getColor(R.color.rival_red), surface)
                contrast("Error", color(AppCompatR.attr.colorError), surface)
                contrast("Action", color(R.attr.neon_accent), surface)
            }
            contrast("Primary button", color(MaterialR.attr.colorOnPrimary), color(AppCompatR.attr.colorPrimary))
            contrast("Toolbar", color(MaterialR.attr.colorOnPrimaryContainer), color(MaterialR.attr.colorPrimaryContainer))
            contrast("Navigation selection", color(MaterialR.attr.colorOnSecondaryContainer), color(MaterialR.attr.colorSecondaryContainer))
            val bands = activity.resources.obtainTypedArray(R.array.progress_band_colors)
            try {
                assertEquals(8, bands.length())
                for (i in 0 until bands.length()) contrast("Chart band $i", bands.getColor(i, 0), background, 3.0)
            } finally {
                bands.recycle()
            }
        }
    }
}
