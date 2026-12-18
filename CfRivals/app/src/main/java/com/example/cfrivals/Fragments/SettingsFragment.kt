package com.example.cfrivals.Fragments

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.example.cfrivals.Api.RetrofitClient
import com.example.cfrivals.Appearance
import com.example.cfrivals.MainActivity
import com.example.cfrivals.Models.EndState
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.SESSION_VERSION
import com.example.cfrivals.Models.SessionEnd
import com.example.cfrivals.R
import com.example.cfrivals.databinding.FragmentSettingsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class SettingsFragment : Fragment() {
    private var _binding: FragmentSettingsBinding? = null
    private val prefs get() = requireContext().getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val sessionEnd by activityViewModels<SessionEnd>()
    private var confirmation: AlertDialog? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val binding = FragmentSettingsBinding.inflate(inflater, container, false)
        _binding = binding
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = requireNotNull(_binding)
        binding.themeOptions.check(Appearance.current(requireContext()).buttonId)
        for (choice in Appearance.entries) {
            binding.themeOptions.findViewById<RadioButton>(choice.buttonId).setOnClickListener {
                choice.select(requireContext())
            }
        }
        val profile = PracticeProfile.read(prefs)
        if (!profile.demo) {
            binding.editUserHandle.setText(profile.handle)
            binding.editRivalHandle.setText(profile.rival)
        }
        binding.btnDemo.isVisible = !profile.demo
        binding.sessionCard.isVisible = profile.isReady
        val owner = if (profile.demo) getString(R.string.session_demo) else profile.handle.orEmpty()
        binding.sessionOwner.text = getString(R.string.session_owner, owner)
        ViewCompat.setAccessibilityHeading(binding.sessionOwner, true)
        binding.sessionHint.setText(if (profile.demo) R.string.session_demo_hint else R.string.session_keep_hint)
        fun finish(removeData: Boolean) {
            (requireActivity() as MainActivity).clearPracticeSession()
            sessionEnd.finish(profile, removeData)
        }
        binding.btnClear.setOnClickListener { finish(false) }
        binding.btnForget.setOnClickListener {
            confirmation?.dismiss()
            // The standard dialog title can truncate similar handles at larger font scales.
            val detail = if (profile.demo) getString(R.string.session_remove_demo)
                else getString(R.string.session_remove_detail, owner)
            confirmation = MaterialAlertDialogBuilder(requireContext(), R.style.SessionDialog)
                .setTitle(R.string.session_remove_title)
                .setMessage(detail)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.session_confirm) { _, _ -> finish(true) }
                .show()
        }
        sessionEnd.state.observe(viewLifecycleOwner) { state ->
            val writing = state == EndState.WRITING
            setBusy(binding, writing, validating = false)
            binding.sessionMessage.isVisible = writing || state == EndState.FAILED
            binding.sessionMessage.setText(if (writing) R.string.session_ending else R.string.session_failed)
            if (state == EndState.ENDED) {
                profileChanged()
            }
        }
        binding.btnDemo.setOnClickListener {
            // The sample can be explored without replacing previously saved handles.
            prefs.edit {
                putBoolean("practice_demo", true)
                putLong(SESSION_VERSION, prefs.getLong(SESSION_VERSION, 0) + 1)
            }
            profileChanged()
        }
        binding.btnSave.setOnClickListener {
            val mine = binding.editUserHandle.text.toString().trim()
            val rival = binding.editRivalHandle.text.toString().trim()
            binding.userHandle.error = null
            binding.rivalHandle.error = null
            if (mine.isEmpty() || ';' in mine) {
                binding.userHandle.error = getString(R.string.enter_one_handle)
                return@setOnClickListener
            }
            if (rival.isNotEmpty() && (';' in rival || mine.equals(rival, ignoreCase = true))) {
                binding.rivalHandle.error = getString(R.string.enter_distinct_rival)
                return@setOnClickListener
            }

            viewLifecycleOwner.lifecycleScope.launch {
                setBusy(binding, true)
                try {
                    val handles = listOf(mine, rival).filter { it.isNotEmpty() }
                    val response = RetrofitClient.instance.getUsers(handles.joinToString(";"))
                    val users = response.body()?.result.orEmpty()
                    val canonical = handles.map { input -> users.find { it.handle.equals(input, true) }?.handle }
                    if (!response.isSuccessful || response.body()?.status != "OK" || canonical.any { it == null }) {
                        binding.userHandle.error = getString(R.string.handle_check_failed)
                        return@launch
                    }
                    prefs.edit {
                        putString("my_handle", canonical.first())
                        putString("rival_handle", canonical.getOrNull(1))
                        remove("practice_demo")
                        putLong(SESSION_VERSION, prefs.getLong(SESSION_VERSION, 0) + 1)
                    }
                    profileChanged()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: java.io.IOException) {
                    binding.userHandle.error = getString(R.string.handle_connection_error)
                } finally {
                    _binding?.let { setBusy(it, false) }
                }
            }
        }
    }

    private fun setBusy(binding: FragmentSettingsBinding, busy: Boolean, validating: Boolean = true) {
        binding.btnSave.isEnabled = !busy
        binding.btnSave.setText(if (busy && validating) R.string.checking_handles else R.string.start_practice)
        binding.btnDemo.isEnabled = !busy
        binding.btnClear.isEnabled = !busy
        binding.btnForget.isEnabled = !busy
        binding.editUserHandle.isEnabled = !busy
        binding.editRivalHandle.isEnabled = !busy
        for (i in 0 until binding.themeOptions.childCount) binding.themeOptions.getChildAt(i).isEnabled = !busy
    }

    private fun profileChanged() {
        sessionEnd.acknowledge()
        (requireActivity() as MainActivity).onPracticeProfileChanged()
    }

    override fun onDestroyView() {
        confirmation?.dismiss()
        confirmation = null
        _binding = null
        super.onDestroyView()
    }
}
