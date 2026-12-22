package com.example.cfrivals.Fragments

import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import coil3.load
import coil3.request.crossfade
import coil3.request.error
import coil3.request.placeholder
import com.example.cfrivals.Models.HomeComparison
import com.example.cfrivals.Models.HomePhase
import com.example.cfrivals.Models.HomeViewModel
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.RivalComparisonCalculator
import com.example.cfrivals.R
import com.example.cfrivals.databinding.FragmentHomeBinding
import com.google.android.material.color.MaterialColors

class HomeFragment : Fragment(R.layout.fragment_home) {
    private val model by viewModels<HomeViewModel>()
    internal var loader: (suspend (PracticeProfile) -> HomeComparison)? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = FragmentHomeBinding.bind(view)
        val prefs = requireContext().getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
        val profile = PracticeProfile.read(prefs)
        ViewCompat.setAccessibilityHeading(b.homeTitle, true)
        if (!profile.isPair || profile.handle.equals(profile.rival, ignoreCase = true)) {
            b.pairCard.isVisible = false
            b.homeStatus.setText(R.string.home_pair_required)
            return
        }

        b.txtUserHandle.bindHandle(R.string.home_you, requireNotNull(profile.handle))
        b.txtRivalHandle.bindHandle(R.string.home_rival, requireNotNull(profile.rival))
        var retryByKeyboard = false
        b.btnRetry.setOnClickListener {
            retryByKeyboard = it.hasFocus() && !it.isInTouchMode
            model.load(profile, retry = true)
        }

        loader?.let { model.loader = it }
        model.load(profile)
        model.state.observe(viewLifecycleOwner) { state ->
            if (state.profile != profile) return@observe
            val ready = state.phase == HomePhase.READY
            val loading = state.phase == HomePhase.LOADING
            val failed = !ready && !loading
            b.statsCard.isVisible = ready
            b.statusCard.isVisible = !ready
            b.homeStatus.isVisible = !ready
            b.progressBar.isVisible = loading
            b.btnRetry.isVisible = failed
            if (ready) {
                showComparison(b, requireNotNull(state.comparison))
                return@observe
            }

            val color = if (failed) androidx.appcompat.R.attr.colorError else R.attr.app_text_primary
            b.homeStatus.setTextColor(MaterialColors.getColor(view, color))
            b.homeStatus.setText(when (state.phase) {
                HomePhase.OFFLINE -> R.string.home_offline
                HomePhase.UNAVAILABLE -> R.string.home_unavailable
                else -> R.string.home_loading
            })
            if (failed && retryByKeyboard && !view.isInTouchMode && view.rootView.findFocus() == null) {
                b.btnRetry.requestFocus()
            }
        }
    }

    private fun TextView.bindHandle(role: Int, handle: String) {
        text = handle
        contentDescription = getString(R.string.home_handle, getString(role), handle)
    }

    private fun TextView.metric(handle: String, label: Int, value: Int?) {
        text = value?.toString() ?: getString(R.string.progress_unrated)
        contentDescription = getString(R.string.home_value, handle, getString(label), text)
    }

    private fun TextView.solves(handle: String, count: Int, uncertain: Boolean) {
        // With incomplete evidence, zero confirmed solves cannot establish a true zero.
        val spoken = when {
            !uncertain -> count.toString()
            count == 0 -> getString(R.string.home_unknown_spoken)
            else -> getString(R.string.home_minimum_spoken, count)
        }
        text = when {
            !uncertain -> spoken
            count == 0 -> getString(R.string.home_unknown_count)
            else -> getString(R.string.home_minimum_count, count)
        }
        contentDescription = getString(R.string.home_value, handle, getString(R.string.pair_scope), spoken)
    }

    private fun showComparison(b: FragmentHomeBinding, data: HomeComparison) {
        val (me, rival, mine, theirs) = data
        for ((avatar, user) in listOf(b.imgMe to me, b.imgRival to rival)) {
            if (!user.titlePhoto.isNullOrBlank()) {
                avatar.load(user.titlePhoto) {
                    crossfade(true)
                    placeholder(R.drawable.ic_avatar)
                    error(R.drawable.ic_avatar)
                }
            }
        }
        b.txtMeRating.metric(me.handle, R.string.home_rating, me.rating)
        b.txtRivalRating.metric(rival.handle, R.string.home_rating, rival.rating)
        b.txtMeSolved.solves(me.handle, mine, data.myCountUncertain)
        b.txtRivalSolved.solves(rival.handle, theirs, data.rivalCountUncertain)
        b.pairExclusions.isVisible = data.excluded
        b.txtSolvedGap.text = when {
            data.uncertain -> getString(R.string.home_incomplete)
            mine > theirs -> resources.getQuantityString(R.plurals.home_solved_ahead, mine - theirs, mine - theirs)
            theirs > mine -> resources.getQuantityString(R.plurals.home_solved_behind, theirs - mine, theirs - mine)
            mine == 0 -> getString(R.string.home_no_solves)
            else -> getString(R.string.home_solved_tie)
        }

        // A missing rating must never contribute a synthetic zero to the score.
        val myRating = me.rating
        val otherRating = rival.rating
        if (myRating == null || otherRating == null) {
            b.dominanceGroup.isVisible = false
            b.txtRatingGap.setText(R.string.home_rating_missing)
            return
        }
        val gap = myRating - otherRating
        b.txtRatingGap.text = when {
            gap > 0 -> getString(R.string.home_rating_ahead, gap)
            gap < 0 -> getString(R.string.home_rating_behind, -gap)
            else -> getString(R.string.home_rating_tie)
        }

        if (data.uncertain) {
            b.dominanceGroup.isVisible = false
            return
        }
        val share = RivalComparisonCalculator.compare(myRating, otherRating, mine, theirs).myDominancePercentage
        b.dominanceGroup.isVisible = share in 0..100
        b.dominanceYou.updateLayoutParams<LinearLayout.LayoutParams> { weight = share.toFloat() }
        b.dominanceRival.updateLayoutParams<LinearLayout.LayoutParams> { weight = (100 - share).toFloat() }
        b.txtYouDominance.text = getString(R.string.home_score_share, getString(R.string.home_you), share)
        b.txtRivalDominance.text = getString(R.string.home_score_share, getString(R.string.home_rival), 100 - share)
    }
}
