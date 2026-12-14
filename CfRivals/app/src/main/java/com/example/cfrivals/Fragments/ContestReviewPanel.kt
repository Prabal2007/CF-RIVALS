package com.example.cfrivals.Fragments

import android.icu.text.DateIntervalFormat
import android.icu.util.DateInterval
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.example.cfrivals.Models.ContestReview
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.RetryQueue
import com.example.cfrivals.Models.ReviewOutcome
import com.example.cfrivals.Models.ReviewedProblem
import com.example.cfrivals.Models.ReviewedRound
import com.example.cfrivals.Models.Submission
import com.example.cfrivals.R
import com.example.cfrivals.databinding.ContestReviewBinding
import com.example.cfrivals.databinding.ItemReviewProblemBinding
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal class ContestReviewPanel(
    private val binding: ContestReviewBinding,
    profile: PracticeProfile,
    savedState: Bundle?,
    private val queue: RetryQueue = RetryQueue(binding.root.context, profile),
    private val viewSaved: (Int, String) -> Unit = { _, _ -> },
    refresh: () -> Unit
) {
    private val context = binding.root.context
    private val inflater = LayoutInflater.from(context)
    private val timestamp = SimpleDateFormat("d MMM yyyy, HH:mm:ss", Locale.getDefault()).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    private val interval = DateIntervalFormat.getInstance("yMMMdHm").apply {
        timeZone = android.icu.util.TimeZone.getTimeZone("UTC")
    }
    private var roundId = savedState?.getInt("reviewRound")
    private var filter = Filter.entries.firstOrNull { it.name == savedState?.getString("reviewFilter") } ?: Filter.ALL
    private val expanded = savedState?.getStringArrayList("reviewExpanded").orEmpty().toMutableSet()
    private var picker: AlertDialog? = null
    private var displayed: ContestReview? = null
    private var savedKeys = emptySet<Pair<Int, String>>()
    private var checkedAt = 0L

    init {
        ViewCompat.setAccessibilityHeading(binding.reviewTitle, true)
        ViewCompat.setAccessibilityHeading(binding.roundName, true)
        binding.reviewSource.text = if (profile.demo) context.getString(R.string.review_demo)
            else context.getString(R.string.review_source, profile.handle)
        binding.refreshReview.isVisible = !profile.demo
        binding.refreshReview.setOnClickListener { refresh() }
    }

    fun render(review: ContestReview, loading: Boolean, checkedAt: Long = 0L) {
        binding.refreshReview.isEnabled = !loading
        this.checkedAt = checkedAt
        val keys = queue.read().mapTo(mutableSetOf()) { it.contestId to it.index }
        if (displayed === review && savedKeys == keys) return
        savedKeys = keys
        picker?.dismiss()
        displayed = review
        binding.coverage.isVisible = review.incomplete
        binding.noRounds.isVisible = review.rounds.isEmpty() && !review.incomplete
        binding.roundContent.isVisible = review.rounds.isNotEmpty()
        val round = review.rounds.find { it.id == roundId } ?: review.rounds.firstOrNull() ?: return
        binding.chooseRound.isVisible = review.rounds.size > 1
        binding.chooseRound.setOnClickListener { chooseRound(review.rounds) }
        showRound(round)
    }

    private fun chooseRound(rounds: List<ReviewedRound>) {
        val labels = rounds.map { round ->
            context.getString(R.string.review_picker_row, round.name, dateRange(round))
        }
        picker = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.review_choose)
            .setAdapter(ArrayAdapter(context, R.layout.item_round_choice, labels)) { _, index ->
                showRound(rounds[index])
                binding.root.scrollTo(0, 0)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showRound(round: ReviewedRound) {
        if (round.id != roundId) {
            filter = Filter.ALL
            expanded.clear()
        }
        roundId = round.id
        binding.roundName.text = round.name
        binding.roundDate.text = dateRange(round)
        binding.followUp.text = followUp(round)
        val groups = linkedMapOf(Filter.ALL to round.problems)
        for (outcome in ReviewOutcome.entries) {
            val matches = round.problems.filter { it.outcome == outcome }
            if (matches.isNotEmpty()) groups[Filter.forOutcome(outcome)] = matches
        }
        if (round.outstanding.isNotEmpty()) {
            groups[Filter.AT_FINISH] = round.outstanding
            groups[Filter.SEVEN_DAYS] = round.outstanding.filter { it.withinSevenDays == true }
        }
        if (filter !in groups) filter = Filter.ALL
        binding.outcomes.removeAllViews()
        for ((option, tasks) in groups) {
            val chip = inflater.inflate(R.layout.item_review_filter, binding.outcomes, false) as Chip
            chip.text = context.getString(R.string.review_filter, context.getString(option.label), tasks.size)
            binding.outcomes.addView(chip)
            chip.isChecked = option == filter
            chip.setOnClickListener {
                filter = option
                showProblems(round, tasks)
            }
        }
        showProblems(round, groups.getValue(filter))
    }

    private fun followUp(round: ReviewedRound): String {
        val open = round.outstanding
        val lines = mutableListOf<String>()
        if (open.isEmpty()) {
            lines.add(context.getString(R.string.review_none_open))
        } else {
            val solved = open.count { it.withinSevenDays == true }
            lines.add(context.getString(R.string.review_follow_up, solved, open.size))
            if (!round.followUpComplete) {
                lines.add(context.getString(R.string.review_follow_pending))
            } else if (open.any { it.withinSevenDays == null }) {
                lines.add(context.getString(R.string.review_follow_uncertain))
            }
        }
        if (round.problems.any { it.outcome == ReviewOutcome.UNCERTAIN }) {
            lines.add(context.getString(R.string.review_unknown))
        }
        return lines.joinToString("\n")
    }

    private fun showProblems(round: ReviewedRound, tasks: List<ReviewedProblem>) {
        binding.reviewProblems.removeAllViews()
        binding.noMatches.isVisible = tasks.isEmpty()
        for (task in tasks) {
            val item = ItemReviewProblemBinding.inflate(inflater, binding.reviewProblems, false)
            val problem = task.problem
            val title = context.getString(R.string.review_problem, problem.index, problem.name)
            item.problemName.text = title
            ViewCompat.setAccessibilityHeading(item.problemName, true)
            val rating = problem.rating?.let { context.getString(R.string.progress_rating, it) }
                ?: context.getString(R.string.progress_unrated)
            val outcome = context.getString(Filter.forOutcome(task.outcome).label)
            item.problemStatus.text = context.getString(R.string.review_rating, outcome, rating)
            val color = when (task.outcome) {
                ReviewOutcome.IN_ROUND, ReviewOutcome.LATER -> context.getColor(R.color.you_green)
                ReviewOutcome.OPEN -> MaterialColors.getColor(item.root, R.attr.neon_accent)
                ReviewOutcome.UNCERTAIN -> MaterialColors.getColor(item.root, R.attr.app_text_secondary)
            }
            item.problemStatus.setTextColor(color)
            item.acceptance.text = summary(task)
            fun updateTimeline() {
                val visible = problem.index in expanded
                item.timeline.isVisible = visible
                if (visible) item.timeline.text = task.events.joinToString("\n\n") { eventLabel(it) }
                item.toggleTimeline.setText(if (visible) R.string.review_hide_attempts else R.string.review_list_attempts)
                item.toggleTimeline.contentDescription = context.getString(
                    R.string.review_action_label, item.toggleTimeline.text, title
                )
            }
            updateTimeline()
            item.toggleTimeline.setOnClickListener {
                if (!expanded.add(problem.index)) expanded.remove(problem.index)
                updateTimeline()
            }
            item.openProblem.setText(
                if (task.outcome == ReviewOutcome.OPEN) R.string.review_retry_task else R.string.review_open_task
            )
            item.openProblem.contentDescription = context.getString(R.string.review_action_label, item.openProblem.text, title)
            item.openProblem.setOnClickListener { context.openCodeforcesProblem(round.id, problem.index) }
            val key = round.id to problem.index
            if (task.outcome == ReviewOutcome.OPEN || key in savedKeys) {
                item.saveRetry.isVisible = true
                fun updateAction() {
                    val saved = key in savedKeys
                    item.saveRetry.setText(if (saved) R.string.saved_view else R.string.saved_add)
                    item.saveRetry.setIconResource(if (saved) R.drawable.ic_bookmark_done else R.drawable.ic_bookmark)
                    item.saveRetry.contentDescription = context.getString(
                        R.string.review_action_label, item.saveRetry.text, title
                    )
                }
                updateAction()
                item.saveRetry.setOnClickListener {
                    if (key in savedKeys) {
                        viewSaved(round.id, problem.index)
                    } else if (queue.save(round, task, checkedAt)) {
                        savedKeys = savedKeys + key
                        updateAction()
                        Toast.makeText(context, R.string.saved_confirmation, Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, R.string.saved_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            binding.reviewProblems.addView(item.root)
        }
    }

    private fun summary(task: ReviewedProblem): String {
        val lines = mutableListOf<String>()
        task.firstInRound?.let { lines.add(context.getString(R.string.review_first_round, time(it.creationTimeSeconds))) }
        task.firstAfter?.let { lines.add(context.getString(R.string.review_first_after, time(it.creationTimeSeconds))) }
        if (task.firstAfter != null && task.withinSevenDays == false) {
            lines.add(context.getString(R.string.review_late))
        }
        if (lines.isEmpty()) {
            lines.add(context.getString(R.string.review_final_attempt, time(task.events.last().creationTimeSeconds)))
        }
        return lines.joinToString("\n")
    }

    private fun eventLabel(event: Submission): String {
        val mode = if (event.author?.participantType == "CONTESTANT") R.string.review_during else R.string.review_event_practice
        val verdict = event.verdict?.replace('_', ' ') ?: context.getString(R.string.review_verdict_pending)
        val result = when (event.testset) {
            "TESTS" -> verdict
            null -> context.getString(R.string.review_testset_unverified, verdict)
            else -> context.getString(R.string.review_testset, verdict, event.testset)
        }
        return context.getString(R.string.review_event, time(event.creationTimeSeconds), context.getString(mode), result)
    }

    private fun time(seconds: Long): String = timestamp.format(Date(seconds * 1000))
    private fun dateRange(round: ReviewedRound): String {
        val range = DateInterval(round.start * 1000, round.end * 1000)
        return context.getString(R.string.review_range, interval.format(range))
    }

    fun saveState(out: Bundle) {
        roundId?.let { out.putInt("reviewRound", it) }
        out.putString("reviewFilter", filter.name)
        out.putStringArrayList("reviewExpanded", ArrayList(expanded))
    }

    fun close() {
        picker?.dismiss()
    }

    private enum class Filter(val label: Int, val outcome: ReviewOutcome? = null) {
        ALL(R.string.review_all),
        IN_ROUND(R.string.review_during, ReviewOutcome.IN_ROUND),
        LATER(R.string.review_later, ReviewOutcome.LATER),
        OPEN(R.string.review_open, ReviewOutcome.OPEN),
        UNCERTAIN(R.string.review_uncertain, ReviewOutcome.UNCERTAIN),
        AT_FINISH(R.string.review_outstanding),
        SEVEN_DAYS(R.string.review_seven);

        companion object {
            fun forOutcome(outcome: ReviewOutcome) = entries.first { it.outcome == outcome }
        }
    }
}
