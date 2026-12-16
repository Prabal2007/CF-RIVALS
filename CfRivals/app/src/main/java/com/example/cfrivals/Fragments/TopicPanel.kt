package com.example.cfrivals.Fragments

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.example.cfrivals.Models.DifficultyBand
import com.example.cfrivals.Models.ProgressLoad
import com.example.cfrivals.Models.RetryQueue
import com.example.cfrivals.Models.TopicAttempt
import com.example.cfrivals.Models.TopicBar
import com.example.cfrivals.Models.TopicOutcome
import com.example.cfrivals.Models.TopicPage
import com.example.cfrivals.Models.WeeklyProgress
import com.example.cfrivals.R
import com.example.cfrivals.databinding.ItemTopicProblemBinding
import com.example.cfrivals.databinding.ItemTopicBinding
import com.example.cfrivals.databinding.PracticeTopicsBinding
import com.example.cfrivals.databinding.TopicBarBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

/** Shares the weekly snapshot. A selection always drills into the very same bar's attempts. */
internal class TopicPanel(
    private val b: PracticeTopicsBinding,
    private val owner: String,
    private val rival: String,
    private val demo: Boolean,
    saved: Bundle?,
    private val queue: RetryQueue,
    private val viewSaved: (Int, String) -> Unit,
    compare: (Boolean, Boolean) -> Unit,
    refresh: () -> Unit
) {
    private val context = b.root.context
    private val inflater = LayoutInflater.from(context)
    private val utc = TimeZone.getTimeZone("UTC")
    private val date = DateFormat.getDateInstance(DateFormat.MEDIUM).apply { timeZone = utc }
    private val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).apply { timeZone = utc }
    private val bands = listOf(null) + DifficultyBand.entries
    private val outcomes = listOf(null) + TopicOutcome.entries
    private var band = bands.getOrNull(saved?.getInt("topicBand") ?: 0)
    private var anchor = saved?.takeIf { it.containsKey("topicEnd") }?.getLong("topicEnd")
    private var tag = saved?.getString("topicName")
    private var secondary = saved?.getBoolean("topicSecond") == true
    private var compared = saved?.getBoolean("topicCompared") == true
    private var filter = outcomes.getOrNull(saved?.getInt("topicOutcome") ?: 0)
    private var offset = saved?.getInt("topicOffset") ?: 0
    private var overviewY = saved?.getInt("topicY") ?: 0
    private var returnY = saved?.takeIf { it.containsKey("topicReturnY") }?.getInt("topicReturnY")
    private var dialog: AlertDialog? = null
    private var state = ProgressLoad()

    init {
        ViewCompat.setAccessibilityHeading(b.topicHeading, true)
        ViewCompat.setAccessibilityHeading(b.topicTitle, true)
        b.topicCompare.isVisible = rival.isNotBlank()
        b.topicCompare.text = text(R.string.weekly_compare, rival)
        b.topicCompare.setOnClickListener { compare(b.topicCompare.isChecked, false) }
        b.topicRetry.setOnClickListener { compare(true, true) }
        b.topicRefresh.setOnClickListener { refresh() }
        b.topicBack.setOnClickListener { back() }
        b.topicBand.setOnClickListener {
            choose(R.string.topic_select_band, bands.map { bandLabel(it) }) {
                band = bands[it]
                redraw()
            }
        }
    }

    fun render(load: ProgressLoad) {
        if (load != state) dialog?.dismiss()
        state = load
        redraw()
    }

    private fun redraw() {
        val snapshot = state.snapshot ?: return
        val comparison = state.comparison
        val pair = comparison.enabled
        val page = TopicPage(snapshot.topics, comparison.topics, pair, snapshot.checkedAt, anchor, band)
        val first = if (pair) owner else text(R.string.topic_current)
        val second = if (pair) rival else text(R.string.topic_previous)
        b.topicPrimary.text = period(first, page.start, page.end)
        b.topicSecondary.text = period(second, page.secondStart, page.secondEnd)
        val row = page.rows.firstOrNull { it.tag == tag }
        val selected = if (secondary) row?.secondary?.takeIf { compared == pair } else row?.primary
        val details = selected?.takeIf { it.attempts.isNotEmpty() }
        b.topicItems.removeAllViews()
        b.topicControls.isVisible = details == null
        b.topicDetails.isVisible = details != null
        b.topicMore.isVisible = false
        b.topicFewer.isVisible = false
        b.topicRefresh.isVisible = details == null && !demo
        b.topicRefresh.isEnabled = !state.loading
        b.topicSample.isVisible = if (details != null) details.eligible in 1..4
            else page.rows.any { it.primary.eligible in 1..4 || (it.secondary?.eligible ?: 0) in 1..4 }
        if (details != null) {
            showAttempts(details)
            return
        }

        tag = null
        b.topicSource.text = if (demo) text(R.string.topic_demo) else text(R.string.topic_solo_title, owner)
        b.topicCompare.isChecked = pair
        b.topicBand.text = text(R.string.topic_band, bandLabel(band))
        b.topicSecondary.isVisible = !pair || comparison.topics != null
        b.topicStatus.isVisible = pair && comparison.topics == null
        b.topicStatus.text = text(if (comparison.failed) R.string.topic_failed else R.string.topic_loading, rival)
        b.topicRetry.isVisible = pair && comparison.failed && !state.loading
        b.topicCoverage.isVisible = page.missing
        b.topicEmpty.isVisible = page.rows.isEmpty() && !page.missing
        b.topicGuide.isVisible = page.rows.isNotEmpty()
        b.topicEarlier.isEnabled = page.earlier != null
        b.topicEarlier.setOnClickListener { jump(page.earlier) }
        b.topicLater.isEnabled = page.newer != null
        b.topicLater.setOnClickListener { jump(page.newer) }
        b.topicLatest.isVisible = page.latest != null && (page.rows.isEmpty() ||
            (page.latest != page.newer && page.latest != page.earlier))
        b.topicLatest.setOnClickListener { jump(page.latest) }
        for (item in page.rows) {
            val card = ItemTopicBinding.inflate(inflater, b.topicItems, false)
            card.topicName.text = item.tag
            ViewCompat.setAccessibilityHeading(card.topicName, true)
            bindBar(card.firstBar, item.tag, first, item.primary, false)
            card.secondBar.root.isVisible = item.secondary != null
            item.secondary?.let { bindBar(card.secondBar, item.tag, second, it, true) }
            b.topicItems.addView(card.root)
        }
    }

    private fun bindBar(view: TopicBarBinding, topic: String, label: String, bar: TopicBar, other: Boolean) {
        val score = score(bar)
        val accent = accent(other)
        view.barLabel.text = text(R.string.topic_label, label, score)
        view.barLabel.setTextColor(accent)
        view.barProgress.isVisible = bar.percent != null
        view.barProgress.progressTintList = ColorStateList.valueOf(accent)
        view.barProgress.progress = bar.percent ?: 0
        view.root.tag = topic + if (other) ":secondary" else ":primary"
        view.root.contentDescription = text(R.string.topic_label, topic, view.barLabel.text)
        if (bar.attempts.isEmpty()) return
        view.root.contentDescription = text(R.string.topic_open_list, topic, label, score)
        view.root.isFocusable = true
        view.root.setOnClickListener {
            overviewY = b.root.scrollY
            tag = topic
            secondary = other
            compared = state.comparison.enabled
            filter = null
            offset = 0
            redraw()
            scroll(0)
        }
    }

    private fun showAttempts(bar: TopicBar) {
        b.topicTitle.text = text(R.string.topic_label, tag.orEmpty(), bandLabel(band))
        val period = if (secondary) b.topicSecondary.text else b.topicPrimary.text
        b.topicPeriod.text = if (demo) text(R.string.topic_label, text(R.string.topic_demo), period) else period
        b.topicSummary.setTextColor(accent(secondary))
        b.topicSummary.text = score(bar)
        val counts = bar.attempts.groupingBy { it.outcome }.eachCount()
        fun count(value: TopicOutcome?) = if (value == null) bar.attempts.size else counts[value] ?: 0
        val choices = outcomes.filter { count(it) > 0 }
        if (filter !in choices) filter = null
        b.topicFilter.text = text(R.string.topic_filter, outcome(filter), count(filter))
        b.topicFilter.setOnClickListener {
            choose(R.string.topic_select_outcome, choices.map { text(R.string.topic_choice, outcome(it), count(it)) }) {
                filter = choices[it]
                changePage(0)
            }
        }
        val items = bar.attempts.filter { filter == null || it.outcome == filter }
        offset = offset.coerceIn(0, items.lastIndex / PAGE_SIZE * PAGE_SIZE)
        val end = minOf(offset + PAGE_SIZE, items.size)
        b.topicPage.isVisible = items.size > PAGE_SIZE
        b.topicPage.text = text(R.string.topic_range, offset + 1, end, items.size)
        b.topicMore.isVisible = end < items.size
        b.topicMore.setOnClickListener { changePage(end) }
        b.topicFewer.isVisible = offset > 0
        b.topicFewer.setOnClickListener { changePage(offset - PAGE_SIZE) }
        // The previous period is also the owner. Only the second bar in rival mode is read-only.
        val other = secondary && compared
        val saved = if (other) null else queue.readForDisplay()
        val notice = when {
            other -> R.string.saved_topic_rival
            saved == null -> R.string.saved_unreadable
            state.loading -> R.string.saved_loading
            state.failed || state.snapshot?.practice == null -> R.string.saved_topic_evidence
            else -> null
        }
        b.topicQueueNotice.isVisible = notice != null
        if (notice != null) b.topicQueueNotice.setText(notice)
        for (item in items.subList(offset, end)) {
            val found = saved?.any { it.matches(item.problem.contestId, item.problem.index) } == true
            addProblem(item, found, notice == null)
        }
        returnY?.let { y ->
            returnY = null
            scroll(y)
        }
    }

    private fun addProblem(item: TopicAttempt, saved: Boolean, writable: Boolean) {
        val card = ItemTopicProblemBinding.inflate(inflater, b.topicItems, false)
        val problem = item.problem
        val id = problem.contestId.toString() + problem.index
        val rating = problem.rating?.toString() ?: DifficultyBand.UNRATED.label
        card.score.text = text(R.string.topic_label, rating, outcome(item.outcome))
        card.score.setTextColor(accent(secondary))
        card.problemTitle.text = text(R.string.topic_label, id, problem.name)
        fun timestamp(key: Int, seconds: Long) = text(key, time.format(Date(seconds * 1000)))
        card.whenPlayed.text = listOfNotNull(
            timestamp(R.string.topic_attempt, item.firstAttempt),
            item.firstSolve?.let { timestamp(R.string.topic_accepted, it) },
            if (item.outcome == TopicOutcome.PENDING)
                timestamp(R.string.topic_followup, item.firstAttempt + WeeklyProgress.WEEK) else null
        ).joinToString("\n")
        card.topicOpenProblem.contentDescription = text(
            R.string.saved_topic_link, card.problemTitle.text, card.score.text, card.whenPlayed.text
        )
        card.topicOpenProblem.setOnClickListener { context.openCodeforcesProblem(problem.contestId, problem.index) }
        b.topicItems.addView(card.root)
        val evidence = state.snapshot?.practice
        val eligible = writable && item.firstSolve == null && item.outcome != TopicOutcome.UNKNOWN &&
            evidence?.canSave(if (demo) "demo" else owner, problem) == true
        if (!saved && !eligible) return

        val action = card.topicSaveRetry
        action.isVisible = true
        var inQueue = saved
        fun label() {
            action.setText(if (inQueue) R.string.saved_view else R.string.saved_add)
            action.setIconResource(if (inQueue) R.drawable.ic_bookmark_done else R.drawable.ic_bookmark)
            action.contentDescription = text(
                R.string.saved_topic_action, action.text, problem.name, problem.index, problem.contestId
            )
        }
        label()
        action.setOnClickListener {
            if (inQueue) {
                returnY = b.root.scrollY
                viewSaved(problem.contestId, problem.index)
            } else if (eligible && queue.savePractice(evidence, problem)) {
                inQueue = true
                label()
                Toast.makeText(context, R.string.saved_confirmation, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, R.string.saved_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun score(bar: TopicBar): String {
        val main = when {
            bar.percent != null -> text(R.string.topic_score, bar.solved, bar.eligible, bar.percent)
            bar.uncertain -> text(R.string.topic_uncertain, bar.solved, bar.eligible)
            bar.attempts.isEmpty() -> text(R.string.topic_none)
            else -> text(R.string.topic_waiting)
        }
        return listOfNotNull(main,
            bar.pending.takeIf { it > 0 }?.let { text(R.string.topic_pending_count, it) },
            bar.unknown.takeIf { it > 0 }?.let { text(R.string.topic_unknown_count, it) }
        ).joinToString(" · ")
    }

    private fun outcome(value: TopicOutcome?) = text(when (value) {
        null -> R.string.topic_filter_all
        TopicOutcome.ON_TIME -> R.string.topic_on_time
        TopicOutcome.LATE -> R.string.topic_late
        TopicOutcome.OPEN -> R.string.topic_open
        TopicOutcome.PENDING -> R.string.topic_pending
        TopicOutcome.UNKNOWN -> R.string.topic_unknown
    })

    private fun choose(title: Int, choices: List<String>, select: (Int) -> Unit) {
        dialog?.dismiss()
        dialog = MaterialAlertDialogBuilder(context).setTitle(title)
            .setItems(choices.toTypedArray()) { _, i -> select(i) }.show()
    }

    private fun accent(other: Boolean) = context.getColor(if (other) R.color.rating_rival else R.color.rating_owner)
    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)
    private fun bandLabel(value: DifficultyBand?) = value?.label ?: text(R.string.topic_all)
    private fun period(label: String, start: Long, end: Long) = text(
        R.string.topic_dates, label, date.format(Date(start * 1000)), date.format(Date((end - 1) * 1000))
    )

    private fun jump(end: Long?) {
        anchor = end
        redraw()
    }

    private fun changePage(start: Int) {
        offset = start
        redraw()
        scroll(0)
    }

    private fun scroll(y: Int) = b.root.post { b.root.scrollTo(0, y) }

    fun back(): Boolean {
        if (tag == null) return false
        tag = null
        redraw()
        scroll(overviewY)
        return true
    }

    fun saveState(out: Bundle) {
        out.putInt("topicBand", bands.indexOf(band))
        anchor?.let { out.putLong("topicEnd", it) }
        out.putString("topicName", tag)
        out.putBoolean("topicSecond", secondary)
        out.putBoolean("topicCompared", compared)
        out.putInt("topicOutcome", outcomes.indexOf(filter))
        out.putInt("topicOffset", offset)
        out.putInt("topicY", overviewY)
        returnY?.let { out.putInt("topicReturnY", it) }
    }

    fun close() { dialog?.dismiss() }

    private companion object { const val PAGE_SIZE = 8 }
}
