package com.example.cfrivals

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cfrivals.Models.CFSessionCache
import com.example.cfrivals.Models.Contest
import com.example.cfrivals.Models.PairedSnapshot
import com.example.cfrivals.Models.PairedSolves
import com.example.cfrivals.Models.PartyMember
import com.example.cfrivals.Models.Problem
import com.example.cfrivals.Models.Submission
import com.example.cfrivals.Models.SubmissionParty
import com.example.cfrivals.Models.User
import org.hamcrest.Matchers.containsString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PairedScopeScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val me = User("Fixture_Ada", 1200, "", "")
    private val rival = User("Fixture_Lin", 1300, "", "")
    private val now = 1_797_800_000L
    private val rounds = listOf(
        Contest(101, "FINISHED", "Finished fixture", now - 18_000, 7200L),
        Contest(102, "CODING", "Ongoing fixture", now - 1800, 7200L)
    )

    private fun entry(
        id: Long, user: User, index: String, team: Boolean = false,
        round: Int = 101, verdict: String = "OK"
    ): Submission {
        val members = mutableListOf(PartyMember(user.handle))
        if (team) members.add(PartyMember("Fixture_Teammate"))
        val party = SubmissionParty("CONTESTANT", members, if (team) 123L else null)
        val problem = Problem(round, index, "Fixture $index", 1200)
        val time = now - (if (round == 101) 15_000 else 1000) + id
        return Submission(id, verdict, problem, party, time, "TESTS", round)
    }

    private fun withPair(
        mine: List<Submission>, theirs: List<Submission>,
        test: (ActivityScenario<MainActivity>) -> Unit
    ) {
        val solves = PairedSolves.from(me.handle, rival.handle, mine, theirs, rounds, now)
        val snapshot = PairedSnapshot(me, rival, solves)
        val prefs = context.getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
        val keys = listOf("my_handle", "rival_handle", "practice_demo")
        val before = prefs.all.filterKeys { it in keys }
        try {
            check(prefs.edit().putString("my_handle", me.handle).putString("rival_handle", rival.handle)
                .putBoolean("practice_demo", false).commit())
            // Seed before launch so both real tabs can render without a profile or history request.
            instrumentation.runOnMainSync { CFSessionCache.save(snapshot) }
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                test(screen)
                screen.onActivity { assertSame(snapshot, CFSessionCache.get(me.handle, rival.handle)) }
            }
        } finally {
            instrumentation.runOnMainSync { CFSessionCache.clear() }
            val edit = prefs.edit()
            for (key in keys) {
                when (val value = before[key]) {
                    null -> edit.remove(key)
                    is String -> edit.putString(key, value)
                    is Boolean -> edit.putBoolean(key, value)
                    else -> error("Unexpected preference type for $key")
                }
            }
            check(edit.commit())
        }
    }

    private fun checkScope() {
        onView(withId(R.id.pairScope)).check(matches(withText(R.string.pair_scope)))
            .check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
        onView(withId(R.id.pairExclusions)).check(matches(withText(R.string.pair_exclusions)))
            .check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
    }

    @Test @SdkSuppress(minSdkVersion = 26)
    fun teamAcceptanceDoesNotHideTheIndividualRetryOrAddTeamAndOngoingLinks() {
        val mine = listOf(entry(1, me, "A"), entry(2, me, "A"),
            entry(3, me, "B", team = true), entry(4, me, "E", round = 102))
        val theirs = listOf(entry(5, rival, "B"), entry(6, rival, "C", team = true),
            entry(7, rival, "D", round = 102))
        withPair(mine, theirs) { screen ->
            checkScope()
            onView(withId(R.id.txtMeSolved)).check(matches(withText("1")))
            onView(withId(R.id.txtRivalSolved)).check(matches(withText("1")))
            onView(withId(R.id.dominanceGroup)).check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
            onView(withId(R.id.nav_battle_log)).perform(click())
            checkScope()
            onView(withId(R.id.txtPrblmName)).check(matches(withText("B. Fixture B")))
            screen.onActivity {
                val list = it.findViewById<RecyclerView>(R.id.rvNotSolved)
                assertEquals(1, list.adapter?.itemCount)
                val row = requireNotNull(list.findViewHolderForAdapterPosition(0)).itemView
                assertTrue(row.isFocusable && row.isClickable)
                assertTrue(row.height >= 48 * row.resources.displayMetrics.density)
            }
            var request: Intent? = null
            val monitor = object : Instrumentation.ActivityMonitor() {
                override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult {
                    request = intent
                    return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
                }
            }
            instrumentation.addMonitor(monitor)
            try {
                onView(withContentDescription(containsString("101B"))).perform(click())
            } finally {
                instrumentation.removeMonitor(monitor)
            }
            assertEquals(Intent.ACTION_VIEW, request?.action)
            assertEquals("https://codeforces.com/contest/101/problem/B", request?.dataString)
            onView(withId(R.id.nav_home)).perform(click())
            onView(withId(R.id.txtSolvedGap)).check(matches(withText(R.string.home_solved_tie)))
        }
    }

    private fun checkCount(id: Int, user: User, value: String, spoken: String = value) {
        val label = context.getString(R.string.home_value, user.handle, context.getString(R.string.pair_scope), spoken)
        onView(withId(id)).check(matches(withText(value))).check(matches(withContentDescription(label)))
    }

    private fun checkUnknown(id: Int, user: User) {
        checkCount(id, user, context.getString(R.string.home_unknown_count), context.getString(R.string.home_unknown_spoken))
    }

    private fun checkIncompleteComparison() {
        onView(withId(R.id.txtSolvedGap)).check(matches(withText(R.string.home_incomplete)))
        onView(withId(R.id.dominanceGroup)).check(matches(withEffectiveVisibility(Visibility.GONE)))
    }

    @Test fun pendingRivalKeepsOwnerZero() {
        withPair(emptyList(), listOf(entry(1, rival, "A", verdict = "TESTING"))) {
            checkCount(R.id.txtMeSolved, me, "0")
            checkUnknown(R.id.txtRivalSolved, rival)
            checkIncompleteComparison()
        }
    }

    @Test fun pendingOwnerKeepsRivalZero() {
        withPair(listOf(entry(1, me, "A", verdict = "TESTING")), emptyList()) {
            checkUnknown(R.id.txtMeSolved, me)
            checkCount(R.id.txtRivalSolved, rival, "0")
            checkIncompleteComparison()
        }
    }

    @Test fun onlyThePendingSideShowsAMinimum() {
        val mine = listOf(entry(1, me, "A"), entry(2, me, "B"))
        val theirs = listOf(entry(3, rival, "A"), entry(4, rival, "C", verdict = "TESTING"))
        withPair(mine, theirs) {
            checkCount(R.id.txtMeSolved, me, "2")
            checkCount(
                R.id.txtRivalSolved, rival, context.getString(R.string.home_minimum_count, 1),
                context.getString(R.string.home_minimum_spoken, 1)
            )
            checkIncompleteComparison()
        }
    }

    @Test fun pendingOwnerVerdictCannotBecomeZeroOrACompletedPracticeList() {
        withPair(listOf(entry(1, me, "B", verdict = "TESTING")), listOf(entry(2, rival, "B"))) {
            checkUnknown(R.id.txtMeSolved, me)
            checkCount(R.id.txtRivalSolved, rival, "1")
            checkIncompleteComparison()
            onView(withId(R.id.nav_battle_log)).perform(click())
            onView(withId(R.id.battleUncertain)).check(matches(withText(R.string.battle_incomplete)))
                .check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
            onView(withId(R.id.battleStatus)).check(matches(withText(R.string.battle_incomplete_status)))
            onView(withId(R.id.txtEmptyState)).check(matches(withText(R.string.battle_incomplete_empty)))
                .check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
            onView(withId(R.id.rvNotSolved)).check(matches(withEffectiveVisibility(Visibility.GONE)))
        }
    }

    @Test fun verifiedEmptyHistoriesKeepNumericZerosAndTheKnownEmptyState() {
        withPair(emptyList(), emptyList()) {
            checkCount(R.id.txtMeSolved, me, "0")
            checkCount(R.id.txtRivalSolved, rival, "0")
            onView(withId(R.id.txtSolvedGap)).check(matches(withText(R.string.home_no_solves)))
            onView(withId(R.id.pairExclusions)).check(matches(withEffectiveVisibility(Visibility.GONE)))
            onView(withId(R.id.nav_battle_log)).perform(click())
            onView(withId(R.id.battleUncertain)).check(matches(withEffectiveVisibility(Visibility.GONE)))
            onView(withId(R.id.txtEmptyState)).check(matches(withText(R.string.battle_pair_empty)))
                .check(matches(withEffectiveVisibility(Visibility.VISIBLE)))
        }
    }
}
