package com.example.cfrivals.Fragments

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.RetryChange
import com.example.cfrivals.Models.RetryQueue
import com.example.cfrivals.Models.ReviewOutcome
import com.example.cfrivals.Models.SavedPage
import com.example.cfrivals.Models.SavedRetry
import com.example.cfrivals.R
import com.example.cfrivals.databinding.ItemSavedRetryBinding
import com.example.cfrivals.databinding.SavedRetriesBinding
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.DateFormat
import java.util.Date

internal fun Context.openCodeforcesProblem(contestId: Int, index: String) {
    val uri = Uri.parse("https://codeforces.com/contest/$contestId/problem").buildUpon().appendPath(index).build()
    try {
        startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.review_no_browser, Toast.LENGTH_SHORT).show()
    }
}

internal class SavedRetriesPanel(
    private val binding: SavedRetriesBinding,
    private val profile: PracticeProfile,
    private val queue: RetryQueue,
    savedState: Bundle?,
    browse: () -> Unit,
    topics: () -> Unit,
    refresh: () -> Unit
) {
    private enum class Filter(val label: Int) {
        ALL(R.string.saved_all), OPEN(R.string.review_open),
        UNCERTAIN(R.string.review_uncertain), SOLVED(R.string.saved_solved)
    }

    private val context = binding.root.context
    private val inflater = LayoutInflater.from(context)
    private val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    private var filter = Filter.entries.find { it.name == savedState?.getString("savedFilter") } ?: Filter.ALL
    private var page = savedState?.getInt("savedPage") ?: 0
    private var changesOnly = savedState?.getBoolean("savedChangesOnly") == true
    private var latestRefresh = 0L
    private var dialog: AlertDialog? = null
    private var target = savedState?.getString("savedProblemIndex")?.let {
        savedState.getInt("savedContestId") to it
    }

    init {
        ViewCompat.setAccessibilityHeading(binding.savedHeading, true)
        binding.savedOwner.text = if (profile.demo) context.getString(R.string.saved_demo)
            else context.getString(R.string.saved_owner, profile.handle)
        binding.browseContests.setOnClickListener { browse() }
        binding.browseTopics.setOnClickListener { topics() }
        binding.refreshSaved.setOnClickListener { refresh() }
        binding.savedChanges.setOnClickListener {
            changesOnly = !changesOnly
            filter = Filter.ALL
            page = 0
            target = null
            renderList()
        }
    }

    fun reveal(contestId: Int, index: String) {
        filter = Filter.ALL
        changesOnly = false
        page = 0
        target = contestId to index
    }

    fun render(loading: Boolean, failed: Boolean) {
        binding.refreshSaved.isEnabled = !loading
        binding.refreshSaved.isVisible = !profile.demo && !failed
        renderList()
    }

    private fun renderList() {
        val items = queue.readForDisplay()
        renderSummary(items.orEmpty())
        if (items.isNullOrEmpty()) binding.refreshSaved.isVisible = false
        binding.savedEmpty.isVisible = items.isNullOrEmpty()
        binding.savedEmpty.setText(if (items == null) R.string.saved_unreadable else R.string.saved_empty)
        binding.savedHint.isVisible = items != null && items.isEmpty()
        binding.browseContests.isVisible = binding.savedHint.isVisible
        binding.browseTopics.isVisible = binding.savedHint.isVisible
        binding.savedFilters.removeAllViews()
        binding.savedFilters.isVisible = false
        if (items.isNullOrEmpty()) {
            filter = Filter.ALL
            display(emptyList())
            return
        }

        val groups = items.groupBy {
            when {
                it.uncertain -> Filter.UNCERTAIN
                it.outcome == ReviewOutcome.OPEN -> Filter.OPEN
                else -> Filter.SOLVED
            }
        }
        val ordered = Filter.entries.flatMap { groups[it].orEmpty() }
        if (changesOnly) {
            display(ordered.filter { it.latestChange() != null })
            return
        }
        if (groups.size == 1) {
            filter = Filter.ALL
            display(ordered)
            return
        }
        binding.savedFilters.isVisible = true
        val choices = linkedMapOf(Filter.ALL to ordered)
        Filter.entries.forEach { option -> groups[option]?.let { choices[option] = it } }
        if (filter !in choices) filter = Filter.ALL
        for ((option, tasks) in choices) {
            val chip = inflater.inflate(R.layout.item_review_filter, binding.savedFilters, false) as Chip
            chip.text = context.getString(R.string.review_filter, context.getString(option.label), tasks.size)
            binding.savedFilters.addView(chip)
            chip.isChecked = filter == option
            chip.setOnClickListener {
                filter = option
                page = 0
                target = null
                display(tasks)
            }
        }
        display(choices.getValue(filter))
    }

    private fun SavedRetry.latestChange() =
        change?.takeIf { latestRefresh > 0 && lastRefreshAt == latestRefresh }

    private fun renderSummary(items: List<SavedRetry>) {
        latestRefresh = items.maxOfOrNull { it.lastRefreshAt } ?: 0L
        val counts = items.mapNotNull { it.latestChange() }.groupingBy { it }.eachCount()
        if (counts.isEmpty()) changesOnly = false
        binding.savedSummaryCard.isVisible = latestRefresh > 0
        binding.savedChanges.isVisible = counts.isNotEmpty()
        if (latestRefresh <= 0) {
            binding.savedSummary.text = null
            return
        }

        val summary = RetryChange.entries.mapNotNull { change ->
            val count = counts[change] ?: return@mapNotNull null
            val label = when (change) {
                RetryChange.SOLVED -> R.string.saved_count_solved
                RetryChange.REOPENED -> R.string.saved_count_reopened
                RetryChange.UNCONFIRMED -> R.string.saved_count_unconfirmed
                RetryChange.VERIFIED -> R.string.saved_count_verified
                RetryChange.ATTEMPTED -> R.string.saved_count_attempted
            }
            context.getString(label, count)
        }.joinToString(" · ").ifEmpty { context.getString(R.string.saved_no_changes) }
        binding.savedSummary.text = context.getString(
            R.string.saved_summary, date.format(Date(latestRefresh * 1000)), summary
        )
        binding.savedChanges.setText(if (changesOnly) R.string.saved_show_all else R.string.saved_show_changes)
    }

    private fun display(tasks: List<SavedRetry>) {
        val visible = SavedPage(tasks, page, target)
        page = visible.number
        if (visible.targetRow == null) target = null
        binding.savedItems.removeAllViews()
        for (saved in visible.rows) {
            val item = ItemSavedRetryBinding.inflate(inflater, binding.savedItems, false)
            bind(item, saved)
            binding.savedItems.addView(item.root)
        }
        binding.previousSaved.isVisible = visible.start > 0
        binding.showMoreSaved.isVisible = visible.end < tasks.size
        binding.savedRange.isVisible = visible.rows.size < tasks.size
        if (binding.savedRange.isVisible) {
            binding.savedRange.text = context.getString(
                R.string.saved_range, visible.start + 1, visible.end, tasks.size
            )
        }
        fun moveTo(number: Int) {
            target = null
            page = number
            display(tasks)
            binding.root.doOnNextLayout { it.scrollTo(0, binding.savedRange.top) }
        }
        binding.previousSaved.setOnClickListener { moveTo(visible.number - 1) }
        binding.showMoreSaved.setOnClickListener { moveTo(visible.number + 1) }
        visible.targetRow?.let { index ->
            val row = binding.savedItems.getChildAt(index)
            binding.root.doOnNextLayout {
                if (row.parent == binding.savedItems) it.scrollTo(0, binding.savedItems.top + row.top)
            }
        }
    }

    private fun bind(row: ItemSavedRetryBinding, saved: SavedRetry) {
        val title = context.getString(R.string.saved_title, saved.contestId, saved.index, saved.title)
        row.savedTitle.text = title
        ViewCompat.setAccessibilityHeading(row.savedTitle, true)
        val open = saved.outcome == ReviewOutcome.OPEN
        val rating = saved.rating?.let { context.getString(R.string.progress_rating, it) }
            ?: context.getString(R.string.progress_unrated)
        val status = context.getString(when {
            saved.awaitingAttempt -> R.string.saved_not_tried
            open -> R.string.review_open
            else -> R.string.saved_solved
        })
        val label = if (saved.uncertain) context.getString(R.string.saved_uncertain, status) else status
        row.savedStatus.text = context.getString(R.string.review_rating, label, rating)
        row.savedStatus.setTextColor(when {
            saved.uncertain -> MaterialColors.getColor(row.root, R.attr.app_text_primary)
            open -> MaterialColors.getColor(row.root, R.attr.neon_accent)
            else -> context.getColor(R.color.you_green)
        })
        val change = saved.latestChange()
        row.savedChange.isVisible = change != null
        if (change != null) row.savedChange.setText(when (change) {
            RetryChange.SOLVED -> R.string.saved_change_solved
            RetryChange.REOPENED -> R.string.saved_change_reopened
            RetryChange.UNCONFIRMED -> R.string.saved_change_unconfirmed
            RetryChange.VERIFIED -> R.string.saved_change_verified
            RetryChange.ATTEMPTED -> R.string.saved_change_attempted
        })
        val reason = when {
            saved.challenge -> R.string.saved_level_reason
            saved.practice -> R.string.saved_practice_reason
            else -> R.string.saved_reason
        }
        row.savedReason.text = context.getString(reason, saved.roundName)
        row.savedEvidence.text = when {
            saved.uncertain && change != RetryChange.UNCONFIRMED -> context.getString(R.string.saved_uncertain_hint)
            saved.acceptedAt != null -> context.getString(R.string.saved_accepted, date.format(Date(saved.acceptedAt * 1000)))
            else -> null
        }
        row.savedEvidence.isVisible = row.savedEvidence.text.isNotEmpty()
        val checked = date.format(Date(saved.checkedAt * 1000))
        row.savedDates.text = listOf(
            context.getString(R.string.saved_time, date.format(Date(saved.savedAt * 1000))),
            context.getString(R.string.saved_checked, checked)
        ).joinToString("\n")
        val retry = open && !saved.uncertain && !saved.awaitingAttempt
        row.openSaved.setText(if (retry) R.string.review_retry_task else R.string.review_open_task)
        for (button in listOf(row.openSaved, row.removeSaved)) {
            button.contentDescription = context.getString(R.string.review_action_label, button.text, title)
        }
        row.openSaved.setOnClickListener { context.openCodeforcesProblem(saved.contestId, saved.index) }
        row.removeSaved.setOnClickListener {
            dialog = MaterialAlertDialogBuilder(context)
                .setTitle(R.string.saved_remove_title)
                .setMessage(context.getString(R.string.saved_remove_detail, title))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.saved_remove) { _, _ ->
                    if (queue.remove(saved)) {
                        renderList()
                    } else {
                        Toast.makeText(context, R.string.saved_failed, Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        }
    }

    fun saveState(out: Bundle) {
        out.putString("savedFilter", filter.name)
        out.putInt("savedPage", page)
        target?.let { (id, index) ->
            out.putInt("savedContestId", id)
            out.putString("savedProblemIndex", index)
        }
        out.putBoolean("savedChangesOnly", changesOnly)
    }

    fun close() {
        dialog?.dismiss()
    }
}
