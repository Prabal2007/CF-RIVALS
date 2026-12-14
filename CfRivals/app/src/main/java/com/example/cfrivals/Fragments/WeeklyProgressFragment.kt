package com.example.cfrivals.Fragments

import android.content.Context
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Space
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
import com.example.cfrivals.Models.DifficultyBand
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.ProgressLoad
import com.example.cfrivals.Models.WeeklyProgress
import com.example.cfrivals.Models.WeeklyProgress.Companion.DAY
import com.example.cfrivals.Models.WeeklyProgress.Companion.PAGE_WEEKS
import com.example.cfrivals.Models.WeeklyProgress.Companion.WEEK
import com.example.cfrivals.Models.WeeklyProgressViewModel
import com.example.cfrivals.R
import com.google.android.material.color.MaterialColors
import com.google.android.material.tabs.TabLayout
import com.example.cfrivals.databinding.FragmentProgressBinding
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

class WeeklyProgressFragment : Fragment(R.layout.fragment_progress) {
    private val model: WeeklyProgressViewModel by activityViewModels()
    private var pageEnd: Long? = null
    private var selected: Long? = null
    private var reviewing = false
    private var reviewPanel: ContestReviewPanel? = null
    private val utc = TimeZone.getTimeZone("UTC")
    private val longDate = DateFormat.getDateInstance(DateFormat.MEDIUM).apply { timeZone = utc }
    private val shortDate = SimpleDateFormat("d MMM", Locale.getDefault()).apply { timeZone = utc }
    private lateinit var colors: IntArray

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = FragmentProgressBinding.bind(view)
        val profile = PracticeProfile.read(requireContext().getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE))
        pageEnd = savedInstanceState?.takeIf { it.containsKey("end") }?.getLong("end")
        selected = savedInstanceState?.takeIf { it.containsKey("selected") }?.getLong("selected")
        reviewing = savedInstanceState?.getBoolean("reviewing") == true
        val review = ContestReviewPanel(b.roundReview, profile, savedInstanceState) {
            model.load(profile, refresh = true)
        }
        reviewPanel = review
        val palette = resources.obtainTypedArray(R.array.progress_band_colors)
        try {
            colors = IntArray(palette.length()) { palette.getColor(it, 0) }
        } finally {
            palette.recycle()
        }
        b.scope.text = if (profile.demo) getString(R.string.progress_demo_scope)
            else getString(R.string.progress_live_scope, profile.handle)
        b.refresh.isVisible = !profile.demo
        b.problemList.layoutManager = LinearLayoutManager(requireContext())
        ViewCompat.setAccessibilityHeading(b.weekTitle, true)

        fun showOverview() {
            val previous = selected
            selected = null
            b.detail.isVisible = false
            b.overview.isVisible = true
            b.weeks.findViewWithTag<View>(previous)?.requestFocus()
        }
        val back = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (reviewing) {
                    b.progressTabs.getTabAt(0)?.select()
                    return
                }
                isEnabled = false
                showOverview()
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        b.backToWeeks.setOnClickListener { back.handleOnBackPressed() }

        fun showWeek(data: WeeklyProgress, start: Long) {
            selected = start
            val problems = data.weeks[start].orEmpty()
            b.weekTitle.text = dateRange(start, start + 6 * DAY)
            b.weekSummary.text = if (problems.isEmpty()) getString(R.string.progress_week_empty)
                else getString(R.string.progress_week_summary, count(problems.size))
            val groups = ConcatAdapter()
            for ((rating, tasks) in problems.groupBy { it.rating }) {
                val label = rating?.let { getString(R.string.progress_rating, it) } ?: getString(R.string.progress_unrated)
                groups.addAdapter(RatingHeader(getString(R.string.progress_group, label, count(tasks.size))))
                groups.addAdapter(ProblemAdapter(tasks))
            }
            b.problemList.adapter = groups
            b.overview.isVisible = false
            b.detail.isVisible = true
            ViewCompat.setAccessibilityPaneTitle(b.detail, b.weekTitle.text)
            back.isEnabled = true
        }

        fun draw(data: WeeklyProgress) {
            val end = data.pageEndFor(selected ?: pageEnd)
            pageEnd = end.takeIf { it < data.currentWeek }
            val starts = (PAGE_WEEKS - 1 downTo 0).map { end - it * WEEK }
            val maximum = starts.maxOf { data.weeks[it].orEmpty().size }.coerceAtLeast(1)
            b.range.text = dateRange(starts.first(), end + 6 * DAY)
            b.weeks.removeAllViews()
            val usedBands = mutableSetOf<DifficultyBand>()
            for (start in starts) {
                val problems = data.weeks[start].orEmpty()
                val bands = problems.groupingBy { DifficultyBand.of(it.rating) }.eachCount()
                usedBands.addAll(bands.keys)
                val week = weekColumn(start, problems.size, maximum, bands)
                week.setOnClickListener { showWeek(data, start) }
                b.weeks.addView(week, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            b.legend.text = legend(usedBands)
            b.legend.isVisible = usedBands.isNotEmpty()
            b.noHistory.isVisible = data.firstWeek == null
            b.older.isEnabled = data.firstWeek?.let { it < starts.first() } == true
            b.newer.isEnabled = end < data.currentWeek
            b.lastActive.isVisible = data.lastWeek?.let { it !in starts.first()..end } == true
            b.older.setOnClickListener { pageEnd = end - PAGE_WEEKS * WEEK; draw(data) }
            b.newer.setOnClickListener { pageEnd = end + PAGE_WEEKS * WEEK; draw(data) }
            b.lastActive.setOnClickListener {
                pageEnd = data.pageEndFor(data.lastWeek)
                draw(data)
            }
            if (selected == null) {
                b.overview.isVisible = true
                b.detail.isVisible = false
            } else {
                showWeek(data, requireNotNull(selected))
            }
        }
        fun render(state: ProgressLoad) {
            b.loadStatus.isVisible = state.loading || state.failed
            b.spinner.isVisible = state.loading
            b.refresh.isEnabled = !state.loading
            b.retry.isVisible = state.failed
            b.statusText.setText(when {
                state.loading -> R.string.progress_loading
                reviewing && state.snapshot == null -> R.string.review_failed
                reviewing -> R.string.review_stale
                state.snapshot == null -> R.string.progress_error
                else -> R.string.progress_stale
            })
            val data = state.snapshot
            b.roundReview.root.isVisible = reviewing && data != null
            back.isEnabled = reviewing || (data != null && selected != null)
            if (reviewing || data == null) {
                b.overview.isVisible = false
                b.detail.isVisible = false
                if (data != null) review.render(data.review, state.loading)
            } else {
                draw(data.weekly)
            }
        }
        b.retry.setOnClickListener { model.load(profile, refresh = true) }
        b.refresh.setOnClickListener { model.load(profile, refresh = true) }
        if (reviewing) b.progressTabs.getTabAt(1)?.select()
        b.progressTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                reviewing = tab.position == 1
                model.state.value?.let { render(it) }
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        model.load(profile)
        model.state.observe(viewLifecycleOwner) { render(it) }
    }

    private fun dateRange(start: Long, end: Long) =
        getString(R.string.progress_range, longDate.format(Date(start * 1000)), longDate.format(Date(end * 1000)))

    private fun count(n: Int) = resources.getQuantityString(R.plurals.progress_solve_count, n, n)

    private fun weekColumn(start: Long, total: Int, max: Int, bands: Map<DifficultyBand, Int>): View {
        val ctx = requireContext()
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            tag = start
            isFocusable = true
            isClickable = true
            val background = TypedValue()
            ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, background, true)
            setBackgroundResource(background.resourceId)
            val breakdown = DifficultyBand.entries.mapNotNull { band ->
                bands[band]?.let { n -> getString(R.string.progress_group, band.label, count(n)) }
            }.joinToString(", ")
            contentDescription = listOf(
                getString(R.string.progress_accessible_week, longDate.format(Date(start * 1000)), count(total)),
                breakdown
            ).filter { it.isNotEmpty() }.joinToString(" ")
        }
        fun label(value: String) = TextView(ctx).apply {
            text = value
            setTextColor(MaterialColors.getColor(this, R.attr.app_text_secondary))
            gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        column.addView(label(total.toString()))
        val stack = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            weightSum = max.toFloat()
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val width = (28 * resources.displayMetrics.density).roundToInt()
        column.addView(stack, LinearLayout.LayoutParams(width, width * 3))
        if (max > total) stack.addView(Space(ctx), LinearLayout.LayoutParams(-1, 0, (max - total).toFloat()))
        for (band in DifficultyBand.entries.reversed()) {
            val n = bands[band] ?: continue
            val segment = View(ctx).apply { setBackgroundColor(colors[band.ordinal]) }
            stack.addView(segment, LinearLayout.LayoutParams(-1, 0, n.toFloat()))
        }
        column.addView(label(shortDate.format(Date(start * 1000))))
        return column
    }

    private fun legend(bands: Set<DifficultyBand>): CharSequence {
        val text = SpannableStringBuilder()
        for (band in DifficultyBand.entries.filter { it in bands }) {
            if (text.isNotEmpty()) text.append("   ")
            val pos = text.length
            text.append("■")
            text.setSpan(ForegroundColorSpan(colors[band.ordinal]), pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.append(" ").append(band.label)
        }
        return text
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pageEnd?.let { outState.putLong("end", it) }
        selected?.let { outState.putLong("selected", it) }
        outState.putBoolean("reviewing", reviewing)
        reviewPanel?.saveState(outState)
    }

    override fun onDestroyView() {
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
