package com.example.cfrivals.Fragments

import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.RadioButton
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.example.cfrivals.Api.RetrofitClient
import com.example.cfrivals.Appearance
import com.example.cfrivals.BuildConfig
import com.example.cfrivals.MainActivity
import com.example.cfrivals.Models.EndState
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.Models.ProfileResult
import com.example.cfrivals.Models.ProfileResult.Problem
import com.example.cfrivals.Models.SESSION_VERSION
import com.example.cfrivals.Models.SessionEnd
import com.example.cfrivals.Models.lookupProfile
import com.example.cfrivals.R
import com.example.cfrivals.databinding.FragmentSettingsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

class SettingsFragment : Fragment() {
    private var _binding: FragmentSettingsBinding? = null
    private val prefs get() = requireContext().getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)
    private val sessionEnd by activityViewModels<SessionEnd>()
    private var confirmation: AlertDialog? = null
    private var problem: Problem? = null

    internal var lookup: suspend (String, String) -> ProfileResult = { owner, rival ->
        lookupProfile(owner, rival) { handles -> RetrofitClient.instance.getUsers(handles) }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val binding = FragmentSettingsBinding.inflate(inflater, container, false)
        _binding = binding
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = requireNotNull(_binding)
        if (BuildConfig.DEBUG) {
            binding.pilotBuild.text = getString(R.string.pilot_build, BuildConfig.VERSION_NAME)
            binding.pilotBuild.isVisible = true
            binding.pilotFeedback.isVisible = true
        }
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
        binding.btnSave.setOnClickListener { checkProfile(binding) }
        binding.editRivalHandle.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_DONE) false
            else {
                if (binding.btnSave.isEnabled) binding.btnSave.performClick()
                true
            }
        }
    }

    override fun onViewStateRestored(state: Bundle?) {
        super.onViewStateRestored(state)
        val binding = requireNotNull(_binding)
        state?.getString(LOOKUP_ERROR)?.let { name ->
            Problem.entries.find { it.name == name }?.let { showProblem(binding, it) }
        }
        // Observe edits after Android restores the draft and any field errors.
        binding.editUserHandle.doAfterTextChanged {
            when (problem) {
                Problem.RIVAL_MISSING, Problem.RIVAL_SINGLE -> Unit
                else -> clearProblem(binding)
            }
        }
        binding.editRivalHandle.doAfterTextChanged {
            when (problem) {
                Problem.OWNER_MISSING, Problem.OWNER_REQUIRED, Problem.OWNER_SINGLE -> Unit
                else -> clearProblem(binding)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        problem?.let { outState.putString(LOOKUP_ERROR, it.name) }
    }

    private fun checkProfile(binding: FragmentSettingsBinding) {
        val mine = binding.editUserHandle.text.toString()
        val rival = binding.editRivalHandle.text.toString()
        val version = prefs.getLong(SESSION_VERSION, 0)
        clearProblem(binding)
        WindowCompat.getInsetsController(requireActivity().window, binding.root)
            .hide(WindowInsetsCompat.Type.ime())
        val owner = viewLifecycleOwner
        owner.lifecycleScope.launch {
            setBusy(binding, true)
            val result = try {
                val response = lookup(mine, rival)
                // Android may have saved the activity state while the lookup was running.
                owner.lifecycle.withResumed { response }
            } finally {
                if (_binding === binding) setBusy(binding, false)
            }
            ensureActive()
            if (_binding !== binding || prefs.getLong(SESSION_VERSION, 0) != version) return@launch
            when (result) {
                is ProfileResult.Verified -> {
                    prefs.edit {
                        putString("my_handle", result.owner)
                        putString("rival_handle", result.rival)
                        remove("practice_demo")
                        putLong(SESSION_VERSION, version + 1)
                    }
                    profileChanged()
                }
                is Problem -> showProblem(binding, result)
            }
        }
    }

    private fun showProblem(binding: FragmentSettingsBinding, problem: Problem) {
        this.problem = problem
        val (field, message) = when (problem) {
            Problem.OWNER_REQUIRED -> binding.userHandle to R.string.enter_one_handle
            Problem.OWNER_SINGLE -> binding.userHandle to R.string.single_handle
            Problem.RIVAL_SINGLE -> binding.rivalHandle to R.string.single_handle
            Problem.SAME -> binding.rivalHandle to R.string.enter_distinct_rival
            Problem.OWNER_MISSING -> binding.userHandle to R.string.owner_not_found
            Problem.RIVAL_MISSING -> binding.rivalHandle to R.string.rival_not_found
            Problem.UNAVAILABLE, Problem.OFFLINE -> return showRetry(binding, problem)
        }
        field.error = getString(message)
        field.editText?.requestFocus()
        reveal(field)
    }

    private fun showRetry(binding: FragmentSettingsBinding, problem: Problem) {
        binding.practiceStatus.setText(
            if (problem == Problem.OFFLINE) R.string.handle_connection_error else R.string.handle_check_failed
        )
        binding.practiceStatus.isVisible = true
        binding.btnSave.setText(R.string.retry_profile)
        reveal(binding.btnSave, binding.practiceStatus)
    }

    private fun clearProblem(binding: FragmentSettingsBinding) {
        if (problem == null) return
        problem = null
        binding.userHandle.error = null
        binding.rivalHandle.error = null
        binding.practiceStatus.isVisible = false
        binding.btnSave.setText(R.string.start_practice)
    }

    private fun reveal(view: View, above: View? = null) {
        view.post {
            if (view.isAttachedToWindow) {
                val top = above?.let { it.top - view.top } ?: 0
                view.requestRectangleOnScreen(Rect(0, top, view.width, view.height), true)
            }
        }
    }

    private fun setBusy(binding: FragmentSettingsBinding, busy: Boolean, validating: Boolean = true) {
        binding.btnSave.isEnabled = !busy
        binding.btnSave.setText(when {
            busy && validating -> R.string.checking_handles
            binding.practiceStatus.isVisible -> R.string.retry_profile
            else -> R.string.start_practice
        })
        binding.btnDemo.isEnabled = !busy
        binding.btnClear.isEnabled = !busy
        binding.btnForget.isEnabled = !busy
        binding.editUserHandle.isEnabled = !busy
        binding.editRivalHandle.isEnabled = !busy
        for (i in 0 until binding.themeOptions.childCount) binding.themeOptions.getChildAt(i).isEnabled = !busy
    }

    private fun profileChanged() {
        sessionEnd.profileChanged(prefs.getLong(SESSION_VERSION, 0))
        (requireActivity() as MainActivity).onPracticeProfileChanged()
    }

    override fun onDestroyView() {
        confirmation?.dismiss()
        confirmation = null
        _binding = null
        super.onDestroyView()
    }

    private companion object {
        const val LOOKUP_ERROR = "lookup_error"
    }
}
