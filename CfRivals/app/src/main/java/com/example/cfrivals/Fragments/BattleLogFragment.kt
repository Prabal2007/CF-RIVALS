package com.example.cfrivals.Fragments

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.cfrivals.Adapter.ProblemAdapter
import com.example.cfrivals.Models.BattleLogViewModel
import com.example.cfrivals.Models.BattlePhase
import com.example.cfrivals.Models.BattleResult
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.PracticeState
import com.example.cfrivals.Models.Problem
import com.example.cfrivals.R
import com.example.cfrivals.databinding.FragmentBattleLogBinding
import com.google.android.material.color.MaterialColors
import java.text.DateFormat
import java.util.Date

class BattleLogFragment : Fragment() {
    private val model: BattleLogViewModel by viewModels()
    internal var loader: (suspend (PracticeProfile, Boolean) -> BattleResult)? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        FragmentBattleLogBinding.inflate(inflater, container, false).root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentBattleLogBinding.bind(view)
        val prefs = requireContext().getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
        val profile = PracticeProfile.read(prefs)
        ViewCompat.setAccessibilityHeading(binding.lblCatchUp, true)
        if (!profile.isReady) {
            binding.txtEmptyState.setText(R.string.enter_one_handle)
            binding.txtEmptyState.isVisible = true
            binding.swipeRefresh.isEnabled = false
            return
        }
        if (!profile.isPair) binding.lblCatchUp.setText(R.string.unfinished_title)
        if (profile.demo) binding.battleUncertain.setText(R.string.sample_unconfirmed)
        binding.pairScope.isVisible = profile.isPair
        binding.txtBattleSubtitle.text = when {
            profile.demo -> getString(R.string.sample_subtitle)
            profile.isPair -> getString(R.string.battle_pair, profile.rival, profile.handle)
            else -> getString(R.string.solo_subtitle, profile.handle)
        }
        binding.rvNotSolved.layoutManager = LinearLayoutManager(requireContext())
        binding.battleControls.isVisible = !profile.demo
        binding.swipeRefresh.setOnRefreshListener {
            // The fixed progress indicator leaves the top row available while loading.
            binding.swipeRefresh.isRefreshing = false
            model.load(profile, refresh = true)
        }
        binding.btnRetry.setOnClickListener {
            if (model.state.value?.phase == BattlePhase.LOADING) model.cancel()
            else model.load(profile, refresh = true)
        }
        loader?.let { model.loader = it }
        model.load(profile)
        var displayed: List<Problem>? = null
        model.state.observe(viewLifecycleOwner) { state ->
            if (state.profile != profile) return@observe
            val problems = state.problems
            binding.pairExclusions.isVisible = profile.isPair && state.excluded
            binding.battleUncertain.isVisible = state.uncertain
            // Keep the same adapter on refresh, cancellation and failure to preserve scroll and focus.
            if (displayed !== problems) {
                binding.rvNotSolved.adapter = problems?.let { ProblemAdapter(it, showId = true) }
                displayed = problems
            }
            binding.rvNotSolved.isVisible = !problems.isNullOrEmpty()
            binding.txtEmptyState.isVisible = problems?.isEmpty() == true
            binding.txtEmptyState.setText(when {
                state.uncertain -> R.string.battle_incomplete_empty
                state.phase != BattlePhase.READY -> R.string.battle_last_empty
                profile.isPair -> R.string.battle_pair_empty
                else -> R.string.solo_no_problems
            })
            val loading = state.phase == BattlePhase.LOADING
            binding.swipeRefresh.isEnabled = !profile.demo && !loading
            if (!profile.demo) renderControls(binding, state)
        }
    }

    private fun renderControls(binding: FragmentBattleLogBinding, state: PracticeState) {
        val previous = state.problems != null
        binding.soloSync.isVisible = state.syncedAt != null
        binding.soloSync.text = state.syncedAt?.let { at ->
            val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            val label = if (state.offlineSaveFailed) R.string.solo_not_saved else R.string.solo_last_sync
            getString(label, time.format(Date(at)))
        }
        binding.btnRetry.isEnabled = !state.restoring
        binding.progressBar.isVisible = state.phase == BattlePhase.LOADING
        binding.btnRetry.setText(when (state.phase) {
            BattlePhase.LOADING -> R.string.battle_cancel
            BattlePhase.READY -> R.string.battle_refresh
            BattlePhase.FAILED, BattlePhase.CANCELLED -> R.string.battle_retry
        })
        val color = if (state.phase == BattlePhase.FAILED) androidx.appcompat.R.attr.colorError else R.attr.app_text_primary
        binding.battleStatus.setTextColor(MaterialColors.getColor(binding.root, color))
        binding.battleStatus.text = when (state.phase) {
            BattlePhase.LOADING -> getString(if (previous) R.string.battle_refreshing else R.string.battle_loading)
            BattlePhase.FAILED -> getString(if (previous) R.string.battle_failed else R.string.battle_first_failed)
            BattlePhase.CANCELLED -> getString(if (previous) R.string.battle_cancelled else R.string.battle_first_cancelled)
            BattlePhase.READY -> {
                val count = requireNotNull(state.problems).size
                when {
                    state.uncertain && count == 0 -> getString(R.string.battle_incomplete_status)
                    state.uncertain -> getString(R.string.battle_confirmed_count, count)
                    else -> resources.getQuantityString(R.plurals.battle_total, count, count)
                }
            }
        }
    }
}
