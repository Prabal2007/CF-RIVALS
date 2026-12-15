package com.example.cfrivals.Fragments

import android.graphics.Rect
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.RatingEvent
import com.example.cfrivals.Models.RatingLoad
import com.example.cfrivals.Models.RatingScreen
import com.example.cfrivals.R
import com.example.cfrivals.databinding.ItemRatingRoundBinding
import com.example.cfrivals.databinding.RatingHistoryBinding
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

/** List, point selection and detail use the same contest and handle, even for a shared round. */
internal class RatingHistoryPanel(
    private val b: RatingHistoryBinding,
    profile: PracticeProfile,
    saved: Bundle?,
    private val request: (compare: Boolean, refresh: Boolean) -> Unit,
    weekly: () -> Unit
) {
    private data class Round(val event: RatingEvent, val handle: String, val rival: Boolean)
    private val context = b.root.context
    private val inflater = LayoutInflater.from(context)
    private val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    private val demo = profile.demo
    private val other = if (demo) context.getString(R.string.weekly_sample_rival) else profile.rival
    private var compare = (demo || profile.isPair) && saved?.getBoolean("ratingCompare") == true
    private var contest = saved?.getInt("ratingContest") ?: 0
    private var selectedRival = saved?.getBoolean("ratingRival") == true
    private var start = saved?.getInt("ratingStart") ?: 0
    private var owner = emptyList<RatingEvent>()
    private var rival = emptyList<RatingEvent>()
    private var rounds = emptyList<Round>()

    init {
        ViewCompat.setAccessibilityHeading(b.ratingHeading, true)
        ViewCompat.setAccessibilityHeading(b.ratingListHeading, true)
        b.ratingSource.setText(if (demo) R.string.rating_demo else R.string.rating_source)
        b.ratingCompare.isVisible = demo || profile.isPair
        b.ratingCompare.text = context.getString(R.string.rating_compare, other.orEmpty())
        b.ratingCompare.isChecked = compare
        b.ratingCompare.setOnClickListener {
            compare = b.ratingCompare.isChecked
            start = 0
            if (!compare && selectedRival) {
                selectedRival = false
                contest = 0
            }
            enter()
        }
        b.ratingRefresh.setOnClickListener { request(compare, true) }
        b.ratingWeekly.setOnClickListener { weekly() }
        b.ratingOlder.setOnClickListener { page(start + PAGE) }
        b.ratingNewer.setOnClickListener { page(start - PAGE) }
    }

    fun enter() = request(compare, false)

    fun saveState(out: Bundle) {
        out.putBoolean("ratingCompare", compare)
        out.putBoolean("ratingRival", selectedRival)
        out.putInt("ratingContest", contest)
        out.putInt("ratingStart", start)
    }

    private fun status(load: RatingLoad): String? {
        val message = when {
            load.loading -> R.string.rating_loading
            load.failed && load.events != null -> R.string.rating_stale
            load.failed -> R.string.rating_failed
            load.events?.isEmpty() == true -> R.string.rating_unrated
            else -> return null
        }
        return context.getString(message, load.handle)
    }

    fun render(screen: RatingScreen) {
        val loads = listOfNotNull(screen.owner, screen.rival)
        val busy = loads.any { it.loading }
        val messages = loads.mapNotNull(::status)
        b.ratingNotice.isVisible = messages.isNotEmpty()
        b.ratingSpinner.isVisible = busy
        b.ratingStatus.text = messages.joinToString("\n")
        b.ratingWeekly.isVisible = loads.any { it.events?.isEmpty() == true }
        b.ratingRefresh.isVisible = !demo
        b.ratingRefresh.isEnabled = !busy
        b.ratingRefresh.setText(if (loads.any { it.failed }) R.string.rating_retry else R.string.rating_refresh)
        owner = screen.owner.events.orEmpty()
        rival = screen.rival?.events.orEmpty()
        rounds = (owner.map { Round(it, screen.owner.handle, false) } +
            rival.map { Round(it, requireNotNull(screen.rival).handle, true) })
            .sortedByDescending { it.event.dateSeconds }
        b.ratingContent.isVisible = rounds.isNotEmpty()
        if (rounds.isEmpty()) return
        fun label(view: TextView, series: RatingLoad?, marker: String) {
            val events = series?.events.orEmpty()
            view.isVisible = events.isNotEmpty()
            view.text = if (events.isEmpty()) null else context.getString(
                R.string.rating_summary, marker, series?.handle, events.last().newRating, events.maxOf { it.newRating }
            )
        }
        label(b.ratingOwner, screen.owner, "●")
        label(b.ratingRival, screen.rival, "■")
        b.ratingHint.setText(if (screen.rival == null) R.string.rating_hint else R.string.rating_pair_hint)
        b.ratingFallback.isVisible = rounds.any { it.event.updateDate }
        val summary = listOf(b.ratingOwner, b.ratingRival).filter { it.isVisible }.joinToString(". ") { it.text }
        b.ratingChart.contentDescription = context.getString(R.string.rating_description, summary)
        // An owner's result can arrive while the selected rival is still loading on recreation.
        val picked = rounds.find { it.event.contestId == contest && it.rival == selectedRival }
        val waiting = selectedRival && screen.rival?.loading == true && rival.isEmpty()
        val active = picked ?: if (waiting) null else rounds.firstOrNull { !it.rival } ?: rounds.first()
        display(active)
    }

    private fun display(active: Round?) {
        b.ratingDetail.isVisible = active != null
        if (active != null) {
            contest = active.event.contestId
            selectedRival = active.rival
            val e = active.event
            b.ratingParticipant.setTextColor(color(active))
            b.ratingParticipant.text = context.getString(R.string.rating_participant, active.handle, e.rank)
            b.ratingContest.text = e.contestName
            b.ratingDate.text = whenPlayed(e)
            b.ratingChange.text = context.getString(R.string.rating_value, e.oldRating, e.newRating, change(e))
            b.ratingDetail.contentDescription = listOf(
                b.ratingParticipant, b.ratingContest, b.ratingDate, b.ratingChange
            ).joinToString(". ") { it.text }
        }
        b.ratingChart.bind(owner, rival, active?.event, active?.rival == true) { e, other ->
            choose(rounds.first { it.rival == other && it.event == e })
        }
        renderPage()
    }

    private fun choose(round: Round) {
        start = rounds.indexOf(round) / PAGE * PAGE
        display(round)
        reveal(b.ratingDetail)
    }

    private fun reveal(view: View) {
        view.post {
            if (view.isShown) view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true)
        }
    }

    private fun page(offset: Int) {
        start = offset
        renderPage()
        reveal(b.ratingListHeading)
    }

    private fun renderPage() {
        start = start.coerceIn(0, rounds.lastIndex / PAGE * PAGE)
        val end = minOf(start + PAGE, rounds.size)
        b.ratingPage.text = context.getString(R.string.rating_page, start + 1, end, rounds.size)
        b.ratingItems.removeAllViews()
        for (round in rounds.subList(start, end)) {
            val e = round.event
            val row = ItemRatingRoundBinding.inflate(inflater, b.ratingItems, false)
            row.score.text = context.getString(R.string.rating_item, round.handle, e.newRating, change(e))
            row.score.setTextColor(color(round))
            row.round.text = e.contestName
            row.whenPlayed.text = whenPlayed(e)
            row.root.contentDescription = listOf(row.round, row.whenPlayed, row.score).joinToString(". ") { it.text }
            row.root.isSelected = selectedRival == round.rival && contest == e.contestId
            if (row.root.isSelected) row.root.strokeColor = color(round)
            row.root.setOnClickListener { choose(round) }
            b.ratingItems.addView(row.root)
        }
        b.ratingOlder.isVisible = rounds.size > PAGE
        b.ratingNewer.isVisible = rounds.size > PAGE
        b.ratingOlder.isEnabled = end < rounds.size
        b.ratingNewer.isEnabled = start > 0
    }

    private fun color(round: Round) = context.getColor(if (round.rival) R.color.rating_rival else R.color.rating_owner)
    private fun whenPlayed(event: RatingEvent): String = context.getString(
        if (event.updateDate) R.string.rating_updated else R.string.rating_when,
        date.format(Date(event.dateSeconds * 1000L))
    )

    private fun change(e: RatingEvent) = when {
        e.delta > 0 -> "+${e.delta}"
        e.delta < 0 -> e.delta.toString()
        else -> context.getString(R.string.rating_flat)
    }

    private companion object { const val PAGE = 6 }
}
