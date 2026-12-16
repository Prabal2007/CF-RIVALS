package com.example.cfrivals.Fragments

import android.content.res.ColorStateList
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.example.cfrivals.Models.ComparisonLoad
import com.example.cfrivals.Models.ContestResult
import com.example.cfrivals.Models.ContestReview
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.RatingScreen
import com.example.cfrivals.Models.ReviewedProblem
import com.example.cfrivals.Models.SharedContest
import com.example.cfrivals.Models.SharedContests
import com.example.cfrivals.Models.contestRatingDemo
import com.example.cfrivals.R
import com.example.cfrivals.databinding.ContestReviewBinding
import com.example.cfrivals.databinding.ItemContestResultBinding
import com.google.android.material.color.MaterialColors
import kotlin.math.roundToInt

/** Optional standings. The host always retains the student's own review and retry queue. */
internal class SharedContestPanel(
    private val b: ContestReviewBinding,
    profile: PracticeProfile,
    request: (Boolean, Boolean) -> Unit
) {
    private val context = b.root.context
    private val demo = profile.demo
    private val owner = if (demo) text(R.string.weekly_sample_owner) else profile.handle.orEmpty()
    private val rival = if (demo) text(R.string.weekly_sample_rival) else profile.rival.orEmpty()
    private val available = (demo || profile.isPair) && !owner.equals(rival, ignoreCase = true)

    init {
        b.sharedCompare.text = text(R.string.shared_switch, rival)
        b.sharedCompare.setOnClickListener { request(b.sharedCompare.isChecked, false) }
        b.sharedRetry.setOnClickListener { request(true, true) }
        ViewCompat.setAccessibilityHeading(b.sharedTimeline, true)
    }

    fun matches(
        mine: ContestReview, comparison: ComparisonLoad, ratings: RatingScreen?,
        loading: Boolean, failed: Boolean
    ): List<SharedContest> {
        b.sharedCompare.isVisible = available && mine.rounds.isNotEmpty()
        val enabled = b.sharedCompare.isVisible && comparison.enabled
        b.sharedCompare.isChecked = enabled
        b.sharedStatus.isVisible = enabled
        b.sharedRetry.isVisible = false
        b.sharedCards.isVisible = false
        if (!enabled) return emptyList()
        val other = comparison.review
        val results = if (demo) contestRatingDemo(mine) else ratings
        val left = results?.owner
        val right = results?.rival
        val pairs = when {
            loading || failed || comparison.loading || comparison.failed || other == null || results == null ->
                emptyList()
            else -> SharedContests.match(if (demo) "demo" else owner, rival, mine, other, results)
        }
        b.sharedStatus.text = when {
            failed || comparison.failed || left?.failed == true || right?.failed == true -> {
                // A failed owner refresh already has its own retry in the enclosing screen.
                b.sharedRetry.isVisible = !failed && !loading
                text(R.string.shared_failed)
            }
            loading || comparison.loading || other == null || left?.loading == true || right?.loading == true ||
                left?.events == null || right?.events == null -> text(R.string.shared_loading)
            left.events.isEmpty() || right.events.isEmpty() -> text(R.string.shared_unrated)
            pairs.isEmpty() -> text(R.string.shared_missing)
            else -> text(R.string.shared_status, pairs.size)
        }
        return pairs
    }

    fun draw(pair: SharedContest?, viewingRival: Boolean, choose: (Boolean) -> Unit) {
        b.sharedCards.isVisible = pair != null
        b.followUp.isVisible = pair == null
        b.chooseRound.setText(if (pair == null) R.string.review_choose else R.string.shared_choose)
        if (pair == null) return
        result(b.sharedOwner, pair.owner, owner, R.color.rating_owner, !viewingRival) { choose(false) }
        result(b.sharedRival, pair.rival, rival, R.color.rating_rival, viewingRival) { choose(true) }
        b.sharedTimeline.text = if (viewingRival) text(R.string.shared_readonly, rival) else text(R.string.shared_mine, owner)
    }

    private fun result(
        card: ItemContestResultBinding, result: ContestResult, handle: String,
        color: Int, selected: Boolean, select: () -> Unit
    ) {
        val accent = context.getColor(color)
        val delta = result.rating.delta.let { if (it > 0) "+$it" else it.toString() }
        card.standing.text = text(R.string.shared_rank, handle, result.rating.rank, delta)
        card.standing.setTextColor(accent)
        val round = result.round
        val solved = result.solved
        fun indices(tasks: List<ReviewedProblem>) = tasks.joinToString(", ") { it.problem.index }
        card.solves.text = if (solved.isEmpty()) text(R.string.shared_no_solve, round.problems.size)
            else text(R.string.shared_solved, solved.size, round.problems.size, indices(solved))
        card.elapsed.isVisible = result.firstSeconds != null
        card.elapsed.text = result.firstSeconds?.let { text(R.string.shared_elapsed, it / 60, it % 60) }
        val open = round.outstanding
        val upsolved = result.upsolved
        val followUp = text(R.string.shared_upsolved, upsolved.size, open.size)
        card.week.text = when {
            open.isEmpty() -> text(R.string.review_none_open)
            upsolved.isEmpty() -> followUp
            else -> text(R.string.shared_tasks, followUp, indices(upsolved))
        }
        if (open.isNotEmpty()) {
            val caveat = when {
                !round.followUpComplete -> R.string.shared_pending
                open.any { it.withinSevenDays == null } -> R.string.shared_unknown
                else -> null
            }
            if (caveat != null) card.week.append("\n" + text(caveat))
        }
        card.viewAttempts.text = text(if (selected) R.string.shared_viewing else R.string.shared_pick, handle)
        card.viewAttempts.setTextColor(accent)
        val border = if (selected) accent else MaterialColors.getColor(card.root, R.attr.app_border)
        card.root.setStrokeColor(ColorStateList.valueOf(border))
        card.root.strokeWidth = ((if (selected) 2 else 1) * context.resources.displayMetrics.density).roundToInt()
        card.root.isSelected = selected
        card.root.contentDescription = listOf(card.standing, card.solves, card.elapsed, card.week, card.viewAttempts)
            .filter { it.isVisible }.joinToString(". ") { it.text }
        card.root.setOnClickListener { select() }
    }

    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)
}
