package com.example.cfrivals.Fragments

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.cfrivals.Models.ReviewOutcome
import com.example.cfrivals.Models.ReviewedRound
import com.example.cfrivals.R
import com.example.cfrivals.databinding.ItemWeekRoundsBinding

/** Part of the scrolling list so extra-large text leaves room for the difficulty groups. */
internal class WeeklyRoundsAdapter(
    private val rounds: List<ReviewedRound>,
    private val incomplete: Boolean,
    private val review: () -> Unit
) : RecyclerView.Adapter<WeeklyRoundsAdapter.Holder>() {
    class Holder(val binding: ItemWeekRoundsBinding) : RecyclerView.ViewHolder(binding.root)

    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemWeekRoundsBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.binding) {
        val context = root.context
        val only = rounds.singleOrNull()
        weekRoundsTitle.text = only?.name ?: context.getString(R.string.review_week_title)
        ViewCompat.setAccessibilityHeading(weekRoundsTitle, true)
        val open = rounds.sumOf { round -> round.problems.count { it.outcome == ReviewOutcome.OPEN } }
        val timing = context.getString(if (incomplete) R.string.review_week_partial else R.string.review_week_start)
        weekRoundsHint.text = if (open == 0) timing else context.getString(
            R.string.review_week_hint, timing, context.resources.getQuantityString(R.plurals.review_week_open, open, open)
        )
        weekRounds.text = if (only == null) context.getString(R.string.review_week_many, rounds.size)
            else context.getString(R.string.review_week_one)
        weekRounds.contentDescription = if (only == null) weekRounds.text
            else context.getString(R.string.review_action_label, weekRounds.text, only.name)
        weekRounds.setOnClickListener { review() }
    }
}
