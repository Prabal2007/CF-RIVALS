package com.example.cfrivals.Fragments

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.cfrivals.Adapter.ProblemAdapter
import com.example.cfrivals.Models.BattleLogViewModel
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.PracticeState
import com.example.cfrivals.R
import com.example.cfrivals.databinding.FragmentBattleLogBinding

class BattleLogFragment : Fragment() {
    private val model: BattleLogViewModel by viewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FragmentBattleLogBinding.inflate(inflater, container, false).root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentBattleLogBinding.bind(view)
        val prefs = requireContext().getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
        val profile = PracticeProfile.read(prefs)
        if (!profile.isPair) {
            binding.lblCatchUp.setText(R.string.unfinished_title)
            binding.txtBattleSubtitle.text = if (profile.demo) getString(R.string.sample_subtitle)
                else getString(R.string.solo_subtitle, profile.handle)
            binding.txtEmptyState.setText(R.string.solo_no_problems)
        }
        binding.rvNotSolved.layoutManager = LinearLayoutManager(requireContext())
        binding.swipeRefresh.isEnabled = profile.isReady && !profile.demo
        binding.swipeRefresh.setOnRefreshListener { model.load(profile, refresh = true) }
        binding.btnRetry.setOnClickListener { model.load(profile, refresh = true) }
        if (!profile.isReady) {
            binding.txtEmptyState.setText(R.string.enter_one_handle)
            binding.txtEmptyState.isVisible = true
            return
        }
        model.state.observe(viewLifecycleOwner) { state ->
            val problems = (state as? PracticeState.Ready)?.problems
            val error = (state as? PracticeState.Failed)?.message
            binding.progressBar.isVisible = state == PracticeState.Loading && !binding.swipeRefresh.isRefreshing
            if (state != PracticeState.Loading) binding.swipeRefresh.isRefreshing = false
            binding.txtEmptyState.isVisible = problems?.isEmpty() == true
            binding.rvNotSolved.isVisible = !problems.isNullOrEmpty()
            if (problems != null) binding.rvNotSolved.adapter = ProblemAdapter(problems)
            binding.txtErrorState.text = error
            binding.txtErrorState.isVisible = error != null
            binding.btnRetry.isVisible = error != null
        }
        model.load(profile)
    }
}
