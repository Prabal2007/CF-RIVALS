package com.example.cfrivals.Fragments

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import com.example.cfrivals.Models.ChartWeek
import com.example.cfrivals.Models.DifficultyBand
import com.example.cfrivals.Models.WeekBar
import com.example.cfrivals.R
import com.google.android.material.color.MaterialColors
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/** One focus target per week, whether there is one stack or two. */
internal class WeeklyChart(private val context: Context, private val owner: String, private val rival: String) {
    private val resources = context.resources
    private val utc = TimeZone.getTimeZone("UTC")
    private val longDate = DateFormat.getDateInstance(DateFormat.MEDIUM).apply { timeZone = utc }
    private val shortDate = SimpleDateFormat("d MMM", Locale.getDefault()).apply { timeZone = utc }
    private val colors = resources.obtainTypedArray(R.array.progress_band_colors).let { palette ->
        try {
            IntArray(palette.length()) { palette.getColor(it, 0) }
        } finally {
            palette.recycle()
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    fun total(bars: List<WeekBar>): String {
        val n = bars.sumOf { it.total }
        val count = resources.getQuantityString(R.plurals.progress_solve_count, n, n)
        return when {
            bars.none { it.uncertain } -> count
            n == 0 -> context.getString(R.string.weekly_unknown)
            else -> context.getString(R.string.weekly_partial, count)
        }
    }

    private fun describe(bar: WeekBar): String {
        val labels = DifficultyBand.entries.mapNotNull { band ->
            bar.bands[band]?.let { n ->
                val count = resources.getQuantityString(R.plurals.progress_solve_count, n, n)
                context.getString(R.string.progress_group, band.label, count)
            }
        }
        return (listOf(total(listOf(bar))) + labels).joinToString(", ")
    }

    private fun label(value: String) = TextView(context).apply {
        text = value
        setTextColor(MaterialColors.getColor(this, R.attr.app_text_secondary))
        gravity = Gravity.CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun stack(bar: WeekBar, maximum: Int, paired: Boolean) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val number = when {
            !bar.uncertain -> bar.total.toString()
            bar.total == 0 -> "—"
            else -> context.getString(R.string.weekly_at_least, bar.total)
        }
        val text = label(number)
        text.setTextColor(MaterialColors.getColor(text, R.attr.app_text_primary))
        addView(text)
        val segments = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            weightSum = maximum.toFloat()
        }
        addView(segments, LinearLayout.LayoutParams(dp(if (paired) 18 else 28), dp(84)))
        if (bar.total < maximum) {
            segments.addView(Space(context), LinearLayout.LayoutParams(-1, 0, (maximum - bar.total).toFloat()))
        }
        for (band in DifficultyBand.entries.reversed()) {
            val n = bar.bands[band] ?: continue
            val segment = View(context).apply { setBackgroundColor(colors[band.ordinal]) }
            segments.addView(segment, LinearLayout.LayoutParams(-1, 0, n.toFloat()))
        }
    }

    fun column(week: ChartWeek, maximum: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 1f)
        tag = week.start
        isFocusable = true
        isClickable = true
        minimumWidth = dp(56)
        val background = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, background, true)
        setBackgroundResource(background.resourceId)
        val date = Date(week.start * 1000)
        val other = week.rival
        contentDescription = if (other == null) {
            context.getString(R.string.progress_accessible_week, longDate.format(date), describe(week.owner))
        } else {
            context.getString(
                R.string.weekly_pair_accessibility, longDate.format(date),
                context.getString(R.string.weekly_bar_person, owner, describe(week.owner)),
                context.getString(R.string.weekly_bar_person, rival, describe(other))
            )
        }
        val pair = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        pair.addView(stack(week.owner, maximum, other != null))
        if (other != null) {
            pair.addView(Space(context), LinearLayout.LayoutParams(dp(8), 1))
            pair.addView(stack(other, maximum, true))
        }
        addView(pair)
        addView(label(shortDate.format(date)))
    }

    fun legend(bands: Set<DifficultyBand>): CharSequence {
        val text = SpannableStringBuilder()
        for (band in DifficultyBand.entries.filter { it in bands }) {
            if (text.isNotEmpty()) text.append("   ")
            val pos = text.length
            text.append("■")
            text.setSpan(ForegroundColorSpan(colors[band.ordinal]), pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.append("\u00A0").append(band.label)
        }
        return text
    }
}
