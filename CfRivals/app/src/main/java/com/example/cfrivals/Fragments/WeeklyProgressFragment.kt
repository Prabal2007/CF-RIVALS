package com.example.cfrivals.Fragments

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.cfrivals.Adapter.ProblemAdapter
import com.example.cfrivals.Models.ChartWeek
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.ProgressLoad
import com.example.cfrivals.Models.RatingViewModel
import com.example.cfrivals.Models.RetryQueue
import com.example.cfrivals.Models.WeeklyPage
import com.example.cfrivals.Models.WeekRound
import com.example.cfrivals.Models.roundsStartingIn
import com.example.cfrivals.Models.WeeklyProgress.Companion.DAY
import com.example.cfrivals.Models.WeeklyProgress.Companion.PAGE_WEEKS
import com.example.cfrivals.Models.WeeklyProgress.Companion.WEEK
import com.example.cfrivals.Models.WeeklyProgressViewModel
import com.example.cfrivals.R
import com.google.android.material.tabs.TabLayout
import com.example.cfrivals.databinding.FragmentProgressBinding
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone
import kotlin.math.roundToInt

class WeeklyProgressFragment : Fragment(R.layout.fragment_progress) {
    private val model: WeeklyProgressViewModel by activityViewModels()
    private var pageEnd: Long? = null
    private var selected: Long? = null
    private enum class Section { WEEKLY, CONTESTS, SAVED, RATINGS, TOPICS, LEVELS }
    private var levelsPanel: LevelPanel? = null
    private var topicsPanel: TopicPanel? = null
    private val ratingsModel: RatingViewModel by activityViewModels()
    private var ratingsPanel: RatingHistoryPanel? = null
    private var section = Section.WEEKLY
    private var savedFrom: Section? = null
    private var weekRound: WeekRound? = null
    private var ownerKey = ""
    private var savedPanel: SavedRetriesPanel? = null
    private var reviewPanel: ContestReviewPanel? = null
    private val utc = TimeZone.getTimeZone("UTC")
    private val longDate = DateFormat.getDateInstance(DateFormat.MEDIUM).apply { timeZone = utc }
    private var viewingRival = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = FragmentProgressBinding.bind(view)
        val profile = PracticeProfile.read(requireContext().getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE))
        ownerKey = if (profile.demo) "demo" else "handle/" + profile.handle.orEmpty().trim().lowercase()
        pageEnd = savedInstanceState?.takeIf { it.containsKey("end") }?.getLong("end")
        selected = savedInstanceState?.takeIf { it.containsKey("selected") }?.getLong("selected")
        section = Section.entries.getOrNull(savedInstanceState?.getInt("section") ?: 0) ?: Section.WEEKLY
        weekRound = selected?.let { monday ->
            savedInstanceState?.takeIf { it.containsKey("weekRoundId") && it.getString("weekRoundOwner") == ownerKey }
                ?.let { WeekRound(monday, it.getInt("weekRoundId")) }
        }
        if (savedInstanceState?.containsKey("weekRoundId") == true && weekRound == null) {
            selected = null
            pageEnd = null
            section = Section.WEEKLY
        }
        savedFrom = Section.entries.getOrNull(savedInstanceState?.getInt("savedFrom", -1) ?: -1)
            ?.takeIf { section == Section.SAVED && (it == Section.TOPICS || it == Section.LEVELS ||
                (it == Section.CONTESTS && weekRound != null)) }
        fun select(target: Section) = b.progressTabs.getTabAt(target.ordinal)?.select()
        val ratings = RatingHistoryPanel(b.ratingsPanel, profile, savedInstanceState,
            request = { compare, refresh -> ratingsModel.load(profile, compare, refresh) },
            weekly = { select(Section.WEEKLY) })
        ratingsPanel = ratings
        fun refresh() = model.load(profile, refresh = true)
        val queue = RetryQueue(requireContext(), profile)
        val saved = SavedRetriesPanel(b.savedPanel, profile, queue, savedInstanceState,
            browse = { select(Section.CONTESTS) }, topics = { select(Section.TOPICS) }, refresh = ::refresh)
        savedPanel = saved
        fun showSaved(contestId: Int, index: String) {
            savedFrom = section.takeIf { it == Section.TOPICS || it == Section.LEVELS ||
                (it == Section.CONTESTS && weekRound != null) }
            saved.reveal(contestId, index)
            select(Section.SAVED)
        }
        fun loadStandings(refresh: Boolean = false) {
            if (weekRound == null && profile.isPair && model.state.value?.comparison?.enabled == true) {
                ratingsModel.load(profile, compare = true, refresh = refresh)
            }
        }
        val review = ContestReviewPanel(b.roundReview, profile, savedInstanceState, queue,
            viewSaved = ::showSaved,
            compare = { enabled, retry ->
                viewingRival = false
                model.compare(profile, enabled, retry)
                if (enabled) loadStandings(retry)
            },
            refresh = {
                refresh()
                loadStandings(refresh = true)
            })
        reviewPanel = review
        b.roundReview.backToWeek.setOnClickListener { select(Section.WEEKLY) }
        val ownerName = if (profile.demo) getString(R.string.weekly_sample_owner) else profile.handle.orEmpty()
        val rivalName = if (profile.demo) getString(R.string.weekly_sample_rival) else profile.rival.orEmpty()
        val chart = WeeklyChart(requireContext(), ownerName, rivalName)
        val topics = TopicPanel(b.topicsPanel, ownerName, rivalName, profile.demo, savedInstanceState,
            queue = queue, viewSaved = ::showSaved,
            compare = { enabled, retry ->
                viewingRival = false
                model.compare(profile, enabled, retry)
            }, refresh = ::refresh)
        topicsPanel = topics
        val levels = LevelPanel(b.levelsPanel, ownerName, rivalName, profile.demo, savedInstanceState,
            queue = queue, viewSaved = ::showSaved,
            compare = { enabled, retry ->
                viewingRival = false
                model.compare(profile, enabled, retry)
            }, refresh = ::refresh)
        levelsPanel = levels
        b.weeklyLevels.setOnClickListener {
            // Anchor earlier chart pages to their last Sunday. The current page ends today.
            levels.fromWeek(pageEnd?.plus(WEEK))
            select(Section.LEVELS)
        }
        val comparison = b.comparison
        comparison.root.isVisible = profile.demo || profile.isPair
        comparison.compareSwitch.text = getString(R.string.weekly_compare, rivalName)
        comparison.ownerLabel.text = getString(R.string.weekly_left, ownerName)
        comparison.rivalLabel.text = getString(R.string.weekly_right, rivalName)
        comparison.compareSwitch.setOnClickListener {
            viewingRival = false
            model.compare(profile, comparison.compareSwitch.isChecked)
        }
        comparison.retryCompare.setOnClickListener { model.compare(profile, true, refresh = true) }
        viewingRival = savedInstanceState?.getBoolean("viewingRival") == true
        b.scope.text = if (profile.demo) getString(R.string.progress_demo_scope)
            else getString(R.string.progress_live_scope, profile.handle)
        b.refresh.isVisible = !profile.demo
        b.problemList.layoutManager = LinearLayoutManager(requireContext())
        ViewCompat.setAccessibilityHeading(b.weekTitle, true)

        fun showOverview() {
            val previous = selected
            selected = null
            viewingRival = false
            b.detail.isVisible = false
            b.overview.isVisible = true
            b.weeks.findViewWithTag<View>(previous)?.requestFocus()
        }
        val back = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (section == Section.SAVED && savedFrom != null) {
                    select(requireNotNull(savedFrom))
                    return
                }
                if (section == Section.TOPICS && topics.back()) return
                if (section == Section.LEVELS && levels.back()) return
                if (section != Section.WEEKLY) {
                    select(Section.WEEKLY)
                    return
                }
                isEnabled = false
                showOverview()
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        b.backToWeeks.setOnClickListener { back.handleOnBackPressed() }

        fun showWeek(week: ChartWeek) {
            selected = week.start
            b.weekTitle.text = dateRange(week.start, week.start + 6 * DAY)
            val rival = week.rival
            val pair = model.state.value?.comparison
            if (pair?.enabled != true) viewingRival = false
            b.people.isVisible = rival != null
            fun showList(other: Boolean) {
                // A restored request for the rival must survive the owner arriving first.
                viewingRival = other
                if (other && rival == null) {
                    b.weekSummary.text = if (pair?.failed == true) getString(R.string.weekly_detail_failed, rivalName)
                        else getString(R.string.weekly_fetching, rivalName)
                    b.problemList.adapter = null
                    return
                }
                val bar = if (other) requireNotNull(rival) else week.owner
                b.weekSummary.text = when {
                    bar.uncertain -> getString(R.string.weekly_partial_list)
                    bar.total == 0 -> getString(R.string.progress_week_empty)
                    else -> getString(R.string.progress_week_summary, count(bar.total))
                }
                val groups = ConcatAdapter()
                val reviewData = model.state.value?.snapshot?.review
                if (!other && reviewData != null) {
                    val rounds = reviewData.roundsStartingIn(week.start)
                    if (rounds.isNotEmpty()) {
                        groups.addAdapter(WeeklyRoundsAdapter(rounds, reviewData.incomplete) {
                            review.fromWeek(rounds) { id ->
                                weekRound = WeekRound(week.start, id)
                                select(Section.CONTESTS)
                            }
                        })
                    }
                }
                for ((rating, tasks) in bar.problems.groupBy { it.rating }) {
                    val label = rating?.let { getString(R.string.progress_rating, it) }
                        ?: getString(R.string.progress_unrated)
                    groups.addAdapter(RatingHeader(getString(R.string.progress_group, label, count(tasks.size))))
                    groups.addAdapter(ProblemAdapter(tasks, showId = true))
                }
                b.problemList.adapter = groups
            }
            if (rival != null) {
                b.ownerProblems.text = getString(R.string.weekly_person, ownerName, chart.total(listOf(week.owner)))
                b.rivalProblems.text = getString(R.string.weekly_person, rivalName, chart.total(listOf(rival)))
                b.people.check(if (viewingRival) R.id.rivalProblems else R.id.ownerProblems)
                b.ownerProblems.setOnClickListener { showList(false) }
                b.rivalProblems.setOnClickListener { showList(true) }
            }
            showList(viewingRival)
            b.overview.isVisible = false
            b.detail.isVisible = true
            ViewCompat.setAccessibilityPaneTitle(b.detail, b.weekTitle.text)
            back.isEnabled = true
        }

        fun draw(state: ProgressLoad) {
            val data = requireNotNull(state.snapshot).weekly
            val pair = state.comparison
            val rival = pair.weekly
            val page = WeeklyPage(data, rival, selected ?: pageEnd)
            pageEnd = page.end.takeIf { it < data.currentWeek }
            comparison.compareSwitch.isChecked = pair.enabled
            comparison.compareNotice.isVisible = pair.loading || pair.failed
            comparison.compareSpinner.isVisible = pair.loading
            comparison.compareMessage.text = when {
                pair.loading -> getString(R.string.weekly_fetching, rivalName)
                pair.failed -> getString(R.string.weekly_compare_error, rivalName)
                else -> null
            }
            comparison.retryCompare.isVisible = pair.failed && !state.loading
            comparison.compareTotals.isVisible = rival != null
            if (rival != null) {
                comparison.ownerTotal.text = chart.total(page.weeks.map { it.owner })
                comparison.rivalTotal.text = chart.total(page.weeks.mapNotNull { it.rival })
            }
            b.range.text = dateRange(page.weeks.first().start, page.end + 6 * DAY)
            b.weeks.removeAllViews()
            for (week in page.weeks) {
                val column = chart.column(week, page.maximum)
                column.setOnClickListener { showWeek(week) }
                b.weeks.addView(column)
            }
            b.legend.text = chart.legend(page.bands)
            b.legend.isVisible = page.bands.isNotEmpty()
            b.weekCoverage.isVisible = data.incomplete || rival?.incomplete == true
            val gaps = page.weeks.any { it.owner.uncertain || it.rival?.uncertain == true }
            b.weekCoverage.setText(if (gaps) R.string.weekly_coverage else R.string.weekly_other_coverage)
            b.noHistory.text = when {
                rival == null && data.firstWeek == null && !data.incomplete -> getString(R.string.progress_no_history)
                rival != null -> listOfNotNull(
                    ownerName.takeIf { data.lastWeek == null && !data.incomplete },
                    rivalName.takeIf { rival.lastWeek == null && !rival.incomplete }
                ).joinToString("\n") { getString(R.string.weekly_empty_person, it) }
                else -> null
            }
            b.noHistory.isVisible = b.noHistory.text.isNotEmpty()
            b.older.isEnabled = page.earlier
            b.newer.isEnabled = page.later
            b.lastActive.isVisible = page.lastActive != null
            b.sharedWeek.isVisible = page.sharedWeek != null
            fun moveTo(anchor: Long?) {
                pageEnd = anchor
                b.weekViewport.scrollTo(0, 0)
                draw(state)
            }
            b.older.setOnClickListener { moveTo(page.end - PAGE_WEEKS * WEEK) }
            b.newer.setOnClickListener { moveTo(page.end + PAGE_WEEKS * WEEK) }
            b.lastActive.setOnClickListener { moveTo(page.lastActive) }
            b.sharedWeek.setOnClickListener { moveTo(page.sharedWeek) }
            val active = page.weeks.find { it.start == selected }
            if (active == null) {
                b.overview.isVisible = true
                b.detail.isVisible = false
            } else {
                showWeek(active)
            }
        }
        fun render(state: ProgressLoad) {
            val reviewing = section == Section.CONTESTS
            val showingSaved = section == Section.SAVED
            val showingRatings = section == Section.RATINGS
            b.ratingsPanel.root.isVisible = showingRatings
            b.loadStatus.isVisible = !showingRatings && (state.loading || state.failed)
            b.spinner.isVisible = state.loading
            b.refresh.isEnabled = !state.loading
            b.retry.isVisible = state.failed
            b.statusText.setText(when {
                showingSaved && state.loading -> R.string.saved_loading
                showingSaved -> R.string.saved_stale
                section == Section.LEVELS && state.loading -> R.string.topic_checking
                section == Section.LEVELS && state.snapshot == null -> R.string.level_error
                section == Section.LEVELS -> R.string.topic_stale
                section == Section.TOPICS && state.loading -> R.string.topic_checking
                section == Section.TOPICS && state.snapshot == null -> R.string.topic_error
                section == Section.TOPICS -> R.string.topic_stale
                state.loading -> R.string.progress_loading
                reviewing && state.snapshot == null -> R.string.review_failed
                reviewing -> R.string.review_stale
                state.comparison.weekly != null -> R.string.weekly_compare_stale
                state.snapshot == null -> R.string.progress_error
                else -> R.string.progress_stale
            })
            val data = state.snapshot
            b.levelsPanel.root.isVisible = section == Section.LEVELS && data != null
            if (section == Section.LEVELS && data != null) levels.render(state)
            b.topicsPanel.root.isVisible = section == Section.TOPICS && data != null
            if (section == Section.TOPICS && data != null) topics.render(state)
            b.roundReview.root.isVisible = reviewing && data != null
            b.savedPanel.root.isVisible = showingSaved
            back.isEnabled = section != Section.WEEKLY || (data != null && selected != null)
            if (section != Section.WEEKLY || data == null) {
                b.overview.isVisible = false
                b.detail.isVisible = false
                if (showingSaved) saved.render(state.loading, state.failed)
                if (reviewing && data != null) {
                    review.render(data.review, state.loading, data.checkedAt, state.comparison,
                        ratingsModel.state.value, state.failed, weekRound)
                }
            } else {
                draw(state)
            }
        }
        b.retry.setOnClickListener {
            refresh()
            if (section == Section.CONTESTS) loadStandings(refresh = true)
        }
        b.refresh.setOnClickListener { refresh() }
        select(section)
        b.progressTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                section = Section.entries[tab.position]
                val returning = weekRound != null && section == Section.WEEKLY
                if (section != Section.CONTESTS && !(section == Section.SAVED && savedFrom == Section.CONTESTS)) {
                    weekRound = null
                }
                if (section != Section.SAVED) savedFrom = null
                model.state.value?.let { render(it) }
                if (returning && !b.root.isInTouchMode) b.problemList.post {
                    b.problemList.findViewById<View>(R.id.weekRounds)?.requestFocus() ?: b.backToWeeks.requestFocus()
                }
                if (section == Section.RATINGS) ratings.enter()
                if (section == Section.CONTESTS) loadStandings()
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        model.load(profile)
        if (savedInstanceState?.getBoolean("comparing") == true && model.state.value?.comparison?.enabled != true) {
            model.compare(profile, true)
        }
        model.state.observe(viewLifecycleOwner) { render(it) }
        if (section == Section.RATINGS) ratings.enter()
        if (section == Section.CONTESTS) loadStandings()
        ratingsModel.state.observe(viewLifecycleOwner) {
            if (section == Section.RATINGS) ratings.render(it)
            if (section == Section.CONTESTS && model.state.value?.comparison?.enabled == true) {
                model.state.value?.let { state -> render(state) }
            }
        }
    }

    private fun dateRange(start: Long, end: Long) =
        getString(R.string.progress_range, longDate.format(Date(start * 1000)), longDate.format(Date(end * 1000)))

    private fun count(n: Int) = resources.getQuantityString(R.plurals.progress_solve_count, n, n)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pageEnd?.let { outState.putLong("end", it) }
        selected?.let { outState.putLong("selected", it) }
        weekRound?.let {
            outState.putInt("weekRoundId", it.contestId)
            outState.putString("weekRoundOwner", ownerKey)
        }
        outState.putInt("section", section.ordinal)
        savedFrom?.let { outState.putInt("savedFrom", it.ordinal) }
        outState.putBoolean("viewingRival", viewingRival)
        outState.putBoolean("comparing", model.state.value?.comparison?.enabled == true)
        savedPanel?.saveState(outState)
        reviewPanel?.saveState(outState)
        ratingsPanel?.saveState(outState)
        topicsPanel?.saveState(outState)
        levelsPanel?.saveState(outState)
    }

    override fun onDestroyView() {
        levelsPanel?.close()
        levelsPanel = null
        topicsPanel?.close()
        topicsPanel = null
        ratingsPanel = null
        savedPanel?.close()
        savedPanel = null
        reviewPanel?.close()
        reviewPanel = null
        super.onDestroyView()
    }
}

private class RatingHeader(private val title: String) : RecyclerView.Adapter<RatingHeader.Holder>() {
    class Holder(val label: TextView) : RecyclerView.ViewHolder(label)

    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val label = TextView(parent.context)
        label.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
        val gap = (8 * parent.resources.displayMetrics.density).roundToInt()
        label.setPadding(0, gap, 0, gap)
        ViewCompat.setAccessibilityHeading(label, true)
        return Holder(label)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) { holder.label.text = title }
}
