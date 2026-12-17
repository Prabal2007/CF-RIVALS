package com.example.cfrivals.Fragments

import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.example.cfrivals.Models.LevelAttempt
import com.example.cfrivals.Models.LevelBand
import com.example.cfrivals.Models.LevelChoices
import com.example.cfrivals.Models.LevelFilter
import com.example.cfrivals.Models.LevelPage
import com.example.cfrivals.Models.Problem
import com.example.cfrivals.Models.ProgressLoad
import com.example.cfrivals.Models.RetryQueue
import com.example.cfrivals.Models.TopicOutcome
import com.example.cfrivals.Models.WeeklyProgress
import com.example.cfrivals.R
import com.example.cfrivals.databinding.ItemTopicBinding
import com.example.cfrivals.databinding.ItemTopicProblemBinding
import com.example.cfrivals.databinding.PracticeLevelsBinding
import com.example.cfrivals.databinding.TopicBarBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone
import kotlin.math.roundToInt

internal class LevelPanel(
    private val b: PracticeLevelsBinding,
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
    private val handle = if (demo) "demo" else owner.trim()
    private val key = if (demo) "demo" else "handle/" + handle.lowercase()
    private val prefs = context.getSharedPreferences("practice_levels", Context.MODE_PRIVATE)
    private val restore = saved?.takeIf { it.getString("levelOwner") == key && it.getString("levelRival") == rival }
    private val ranges = (800..3400 step 100).toList()
    private var base = (prefs.all[key] as? Int)?.takeIf { it in ranges } ?: if (demo) 1100 else 1200
    private val date = DateFormat.getDateInstance(DateFormat.MEDIUM).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        .apply { timeZone = date.timeZone }
    private var state = ProgressLoad()
    private var anchor = restore?.getLong("levelEnd")?.takeIf { it > 0 }
    private var detail = restore?.getInt("levelSelected", -1) ?: -1
    private var secondary = restore?.getBoolean("levelSecondary") == true
    private var filter = LevelFilter.entries.getOrNull(restore?.getInt("levelFilter") ?: 0) ?: LevelFilter.ALL
    private var offset = restore?.getInt("levelOffset") ?: 0
    private var overviewY = restore?.getInt("levelY") ?: 0
    private var returnY = restore?.getInt("levelReturn", -1)?.takeIf { it >= 0 }
    private var dialog: AlertDialog? = null

    init {
        listOf(b.levelHeading, b.levelTitle, b.levelNext).forEach { ViewCompat.setAccessibilityHeading(it, true) }
        b.levelCompare.isVisible = rival.isNotBlank()
        b.levelCompare.text = text(R.string.weekly_compare, rival)
        b.levelCompare.setOnClickListener { compare(b.levelCompare.isChecked, false) }
        b.levelRetry.setOnClickListener { compare(true, true) }
        b.levelRefresh.setOnClickListener { refresh() }
        b.levelBack.setOnClickListener { back() }
        b.levelOwner.text = if (demo) text(R.string.topic_demo) else text(R.string.topic_solo_title, owner)
        b.levelBand.setOnClickListener {
            choose(R.string.level_select, ranges.map(::pair), ranges.indexOf(base)) {
                base = ranges[it]
                prefs.edit().putInt(key, base).apply()
                draw()
            }
        }
    }

    fun fromWeek(end: Long?) {
        detail = -1
        anchor = end
        returnY = 0
    }

    fun render(load: ProgressLoad) {
        if (load != state) dialog?.dismiss()
        state = load
        draw()
    }

    private fun draw() {
        val snapshot = state.snapshot ?: return
        val comparison = state.comparison
        val other = comparison.levels.takeIf { comparison.enabled }
        val page = LevelPage(snapshot.levels, other, snapshot.checkedAt, anchor, base)
        val rows = if (secondary) page.rival else page.mine
        val selected = rows?.firstOrNull { it.lower == detail && it.attempts.isNotEmpty() }
        val inDetail = selected != null
        b.levelControls.isVisible = !inDetail
        b.levelDetails.isVisible = inDetail
        b.levelSource.isVisible = !inDetail
        b.levelMore.isVisible = false
        b.levelFewer.isVisible = false
        b.levelNoRetry.isVisible = false
        b.levelNoNew.isVisible = false
        b.levelRefresh.isVisible = !demo && !inDetail
        b.levelRefresh.isEnabled = !state.loading
        b.levelRows.removeAllViews()
        b.levelItems.removeAllViews()
        val saved = if (inDetail && secondary) null else queue.readForDisplay()
        val keys = saved.orEmpty().mapTo(mutableSetOf()) { it.contestId to it.index }
        val writable = saved != null && !state.loading && !state.failed
        val notice = when {
            inDetail && secondary -> R.string.saved_topic_rival
            saved == null -> R.string.saved_unreadable
            !writable -> R.string.saved_topic_evidence
            else -> null
        }
        b.levelNotice.isVisible = notice != null
        notice?.let { b.levelNotice.setText(it) }
        val dates = text(R.string.level_date, date.format(Date(page.start * 1000)), date.format(Date((page.end - 1) * 1000)))
        if (selected != null) {
            showList(selected, dates, writable, keys)
        } else {
            if (!secondary || !comparison.loading) detail = -1
            showOverview(page, dates)
            if (!state.loading && !state.failed) {
                val choices = LevelChoices(handle, snapshot, page)
                b.levelNoRetry.isVisible = choices.retry == null
                b.levelNoRetry.text = text(R.string.level_no_retry, base)
                b.levelNoNew.isVisible = choices.challenge == null
                b.levelNoNew.text = text(R.string.level_no_new, base + 100)
                choices.retry?.let {
                    addProblem(it, text(R.string.level_retry, it.rating!!), text(R.string.level_reason_retry),
                        writable, keys, challenge = false)
                }
                choices.challenge?.let {
                    addProblem(it, text(R.string.level_new, it.rating!!), text(R.string.level_reason_new),
                        writable, keys, challenge = true)
                }
            }
        }
        returnY?.let { scroll(it) }
        returnY = null
    }

    private fun showOverview(page: LevelPage, dates: String) {
        val comparison = state.comparison
        b.levelBand.text = text(R.string.level_change, pair(base))
        b.levelCompare.isChecked = comparison.enabled
        b.levelStatus.isVisible = comparison.enabled && page.rival == null
        b.levelStatus.text = text(if (comparison.failed) R.string.topic_failed else R.string.topic_loading, rival)
        b.levelRetry.isVisible = comparison.enabled && comparison.failed && !state.loading
        b.levelDates.text = dates
        b.levelPaging.isVisible = page.earlier != null || page.newer != null
        b.levelEarlier.isEnabled = page.earlier != null
        b.levelEarlier.setOnClickListener { move(page.earlier) }
        b.levelLater.isEnabled = page.newer != null
        b.levelLater.setOnClickListener { move(page.newer) }
        val empty = (page.mine + page.rival.orEmpty()).all { it.attempts.isEmpty() }
        b.levelLatest.isVisible = page.latest != null && (empty || (page.latest != page.earlier && page.latest != page.newer))
        b.levelLatest.setOnClickListener { move(page.latest) }
        b.levelToday.isVisible = page.canResetDates
        b.levelToday.setOnClickListener { move(null) }
        b.levelEmpty.isVisible = empty && !page.incomplete
        b.levelGuide.isVisible = !empty
        val coverage = buildList {
            if (page.incomplete) add(text(R.string.level_coverage))
            if (page.unrated > 0) add(text(R.string.level_unrated, owner, page.unrated))
            if (page.rivalUnrated > 0) add(text(R.string.level_unrated, rival, page.rivalUnrated))
        }
        b.levelCoverage.isVisible = coverage.isNotEmpty()
        b.levelCoverage.text = coverage.joinToString("\n")
        if (!empty) page.mine.forEachIndexed { index, band ->
            val card = ItemTopicBinding.inflate(inflater, b.levelRows, false)
            card.topicName.text = range(band)
            ViewCompat.setAccessibilityHeading(card.topicName, true)
            bindBar(card.firstBar, band, false)
            card.secondBar.root.isVisible = page.rival != null
            page.rival?.get(index)?.let { bindBar(card.secondBar, it, true) }
            b.levelRows.addView(card.root)
        }
    }

    private fun bindBar(view: TopicBarBinding, band: LevelBand, other: Boolean) {
        val name = if (other) rival else owner
        val label = summary(band)
        view.barLabel.text = text(R.string.topic_label, name, label)
        view.barLabel.setTextColor(accent(other))
        view.barProgress.isVisible = band.eligible > 0 && !band.uncertain
        view.barProgress.progressTintList = ColorStateList.valueOf(accent(other))
        if (band.eligible > 0) view.barProgress.progress = (100.0 * band.solved / band.eligible).roundToInt()
        view.root.tag = "level:" + band.lower + if (other) ":rival" else ":owner"
        if (band.attempts.isEmpty()) {
            view.root.contentDescription = text(R.string.topic_label, range(band), view.barLabel.text)
            return
        }
        view.root.contentDescription = text(R.string.topic_open_list, range(band), name, label)
        view.root.isFocusable = true
        view.root.setOnClickListener {
            overviewY = b.root.scrollY
            detail = band.lower
            secondary = other
            filter = LevelFilter.ALL
            changePage(0)
        }
    }

    private fun summary(band: LevelBand): String {
        if (band.attempts.isEmpty()) return text(if (band.uncertain) R.string.level_none else R.string.topic_none)
        val score = if (band.eligible > 0) text(R.string.level_ratio, band.solved, band.eligible)
            else text(R.string.topic_waiting)
        val facts = buildList {
            add(text(R.string.level_tried, band.attempts.size, band.open))
            if (band.pending > 0) add(text(R.string.topic_pending_count, band.pending))
            if (band.unknown > 0) add(text(R.string.topic_unknown_count, band.unknown))
            if (band.smallSample) add(text(R.string.level_small))
        }
        return score + "\n" + facts.joinToString(" · ")
    }

    private fun showList(band: LevelBand, dates: String, writable: Boolean, keys: Set<Pair<Int, String>>) {
        b.levelTitle.text = text(R.string.topic_label, if (secondary) rival else owner, range(band))
        b.levelPeriod.text = dates
        b.levelSummary.text = summary(band)
        b.levelSummary.setTextColor(accent(secondary))
        val choices = LevelFilter.entries.filter { band.attempts.any(it::matches) }
        if (filter !in choices) filter = LevelFilter.ALL
        val items = band.attempts.filter(filter::matches)
        b.levelFilter.text = text(R.string.topic_filter, label(filter), items.size)
        b.levelFilter.setOnClickListener {
            val labels = choices.map { text(R.string.topic_choice, label(it), band.attempts.count(it::matches)) }
            choose(R.string.topic_select_outcome, labels, choices.indexOf(filter)) {
                filter = choices[it]
                changePage(0)
            }
        }
        offset = offset.coerceIn(0, items.lastIndex / PAGE_SIZE * PAGE_SIZE)
        val end = minOf(offset + PAGE_SIZE, items.size)
        b.levelPage.isVisible = items.size > PAGE_SIZE
        b.levelPage.text = text(R.string.topic_range, offset + 1, end, items.size)
        b.levelMore.isVisible = end < items.size
        b.levelMore.setOnClickListener { changePage(end) }
        b.levelFewer.isVisible = offset > 0
        b.levelFewer.setOnClickListener { changePage(offset - PAGE_SIZE) }
        for (item in items.subList(offset, end)) {
            val problem = item.problem
            val label = text(R.string.topic_label, problem.rating.toString(), outcome(item))
            val allowed = writable && item.isOpen && item.outcome != TopicOutcome.UNKNOWN &&
                state.snapshot?.practice?.canSave(handle, problem) == true
            addProblem(problem, label, timing(item), allowed, keys, challenge = false)
        }
    }

    private fun addProblem(
        problem: Problem, label: String, body: String, writable: Boolean, keys: Set<Pair<Int, String>>,
        challenge: Boolean
    ) {
        val snapshot = state.snapshot ?: return
        val card = ItemTopicProblemBinding.inflate(inflater, b.levelItems, false)
        val id = problem.contestId.toString() + problem.index
        card.score.text = label
        card.score.setTextColor(accent(secondary && detail != -1))
        card.problemTitle.text = text(R.string.topic_label, id, problem.name)
        card.whenPlayed.text = body
        card.topicOpenProblem.contentDescription = text(R.string.saved_topic_link, card.problemTitle.text, label, body)
        card.topicOpenProblem.setOnClickListener { context.openCodeforcesProblem(problem.contestId, problem.index) }
        b.levelItems.addView(card.root)
        var inQueue = (problem.contestId to problem.index) in keys
        if (!inQueue && !writable) return
        val action = card.topicSaveRetry
        action.tag = "save:" + id
        action.isVisible = true
        fun update() {
            action.setText(if (inQueue) R.string.saved_view else R.string.saved_add)
            action.setIconResource(if (inQueue) R.drawable.ic_bookmark_done else R.drawable.ic_bookmark)
            action.contentDescription = text(R.string.saved_topic_action, action.text, problem.name, problem.index, problem.contestId)
        }
        update()
        action.setOnClickListener {
            if (inQueue) {
                returnY = b.root.scrollY
                viewSaved(problem.contestId, problem.index)
                return@setOnClickListener
            }
            val added = if (challenge) queue.saveChallenge(snapshot.levels, problem, snapshot.checkedAt)
                else snapshot.practice?.let { queue.savePractice(it, problem) } == true
            if (added) {
                inQueue = true
                update()
            }
            Toast.makeText(context, if (added) R.string.saved_confirmation else R.string.saved_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun timing(item: LevelAttempt): String {
        fun stamp(key: Int, at: Long) = text(key, time.format(Date(at * 1000)))
        return buildList {
            add(stamp(R.string.topic_attempt, item.firstAttempt))
            item.firstSolve?.let { add(stamp(R.string.topic_accepted, it)) }
            if (item.outcome == TopicOutcome.PENDING) add(stamp(R.string.topic_followup, item.firstAttempt + WeeklyProgress.WEEK))
            if (item.firstSolve == null) add(text(if (item.isOpen) R.string.level_current else R.string.level_unknown_now))
        }.joinToString("\n")
    }

    private fun outcome(item: LevelAttempt) = text(when (item.outcome) {
        TopicOutcome.ON_TIME -> R.string.topic_on_time
        TopicOutcome.OPEN -> R.string.level_missed
        TopicOutcome.LATE -> R.string.topic_late
        TopicOutcome.PENDING -> R.string.level_outcome_pending
        TopicOutcome.UNKNOWN -> R.string.topic_unknown
    })

    private fun label(value: LevelFilter) = text(when (value) {
        LevelFilter.ALL -> R.string.topic_filter_all
        LevelFilter.MATURE -> R.string.level_mature
        LevelFilter.SOLVED -> R.string.level_solved
        LevelFilter.OPEN -> R.string.topic_open
        LevelFilter.LATE -> R.string.topic_late
        LevelFilter.PENDING -> R.string.topic_pending
        LevelFilter.UNKNOWN -> R.string.topic_unknown
    })

    private fun choose(title: Int, options: List<String>, current: Int, selected: (Int) -> Unit) {
        dialog?.dismiss()
        dialog = MaterialAlertDialogBuilder(context).setTitle(title)
            .setSingleChoiceItems(options.toTypedArray(), current) { d, i ->
                d.dismiss()
                selected(i)
            }.show()
    }

    private fun pair(lower: Int) = text(R.string.level_pair, lower, lower + 100)
    private fun range(band: LevelBand) = text(R.string.level_range, band.lower, band.lower + 99)
    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)
    private fun accent(other: Boolean) = context.getColor(if (other) R.color.rating_rival else R.color.rating_owner)
    private fun scroll(y: Int) = b.root.post { b.root.scrollTo(0, y) }
    private fun move(end: Long?) { anchor = end; draw() }
    private fun changePage(start: Int) { offset = start; draw(); scroll(0) }

    fun back(): Boolean {
        if (detail == -1) return false
        detail = -1
        secondary = false
        draw()
        scroll(overviewY)
        return true
    }

    fun saveState(out: Bundle) {
        out.putString("levelOwner", key)
        out.putString("levelRival", rival)
        anchor?.let { out.putLong("levelEnd", it) }
        out.putInt("levelSelected", detail)
        out.putBoolean("levelSecondary", secondary)
        out.putInt("levelFilter", filter.ordinal)
        out.putInt("levelOffset", offset)
        out.putInt("levelY", overviewY)
        out.putInt("levelReturn", returnY ?: b.root.scrollY)
    }

    fun close() { dialog?.dismiss() }

    private companion object { const val PAGE_SIZE = 8 }
}
