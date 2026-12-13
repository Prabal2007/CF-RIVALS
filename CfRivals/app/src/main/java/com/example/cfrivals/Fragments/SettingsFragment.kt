package com.example.cfrivals.Fragments

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.cfrivals.Api.RetrofitClient
import com.example.cfrivals.Appearance
import com.example.cfrivals.MainActivity
import com.example.cfrivals.Models.CFSessionCache
import com.example.cfrivals.Models.PracticeProfile
import com.example.cfrivals.R
import com.example.cfrivals.databinding.FragmentSettingsBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class SettingsFragment : Fragment() {
    private var _binding: FragmentSettingsBinding? = null
    private val prefs get() = requireContext().getSharedPreferences("CF_PREFS", Context.MODE_PRIVATE)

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
        binding.editUserHandle.setText(profile.handle)
        binding.editRivalHandle.setText(profile.rival)
        binding.btnClear.visibility = if (profile.isReady) View.VISIBLE else View.GONE
        binding.btnClear.setOnClickListener {
            prefs.edit { remove("my_handle"); remove("rival_handle"); remove("practice_demo") }
            profileChanged()
        }
        binding.btnDemo.setOnClickListener {
            // The sample can be explored without replacing previously saved handles.
            prefs.edit { putBoolean("practice_demo", true) }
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
                setValidating(binding, true)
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
                    }
                    profileChanged()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: java.io.IOException) {
                    binding.userHandle.error = getString(R.string.handle_connection_error)
                } finally {
                    _binding?.let { setValidating(it, false) }
                }
            }
        }
    }

    private fun setValidating(binding: FragmentSettingsBinding, busy: Boolean) {
        binding.btnSave.isEnabled = !busy
        binding.btnSave.setText(if (busy) R.string.checking_handles else R.string.start_practice)
        binding.btnDemo.isEnabled = !busy
        binding.btnClear.isEnabled = !busy
        binding.editUserHandle.isEnabled = !busy
        binding.editRivalHandle.isEnabled = !busy
        for (i in 0 until binding.themeOptions.childCount) binding.themeOptions.getChildAt(i).isEnabled = !busy
    }

    private fun profileChanged() {
        CFSessionCache.clear()
        (requireActivity() as MainActivity).onPracticeProfileChanged()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
