package com.example.cfrivals.Fragments

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.net.toUri
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.findFragment
import com.example.cfrivals.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal fun View.openCodeforcesProblem(contestId: Int, index: String) {
    val uri = "https://codeforces.com/contest/$contestId/problem".toUri().buildUpon().appendPath(index).build()
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: ActivityNotFoundException) {
        showProblemLink(uri)
    } catch (_: SecurityException) {
        showProblemLink(uri)
    }
}

private fun View.showProblemLink(uri: Uri) {
    val manager = findFragment<Fragment>().childFragmentManager
    if (manager.isStateSaved || manager.findFragmentByTag("problemLink") != null) return
    ProblemLinkDialog().apply {
        arguments = Bundle().apply { putString("url", uri.toString()) }
    }.showNow(manager, "problemLink")
}

class ProblemLinkDialog : DialogFragment() {
    private val url get() = requireNotNull(requireArguments().getString("url"))

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext(), R.style.SessionDialog)
            .setTitle(R.string.problem_link_unavailable)
            .setMessage(url)
            .setNegativeButton(R.string.problem_link_close, null)
            .setPositiveButton(R.string.problem_link_copy, null)
            .create()

    override fun onStart() {
        super.onStart()
        val dialog = requireDialog() as AlertDialog
        dialog.findViewById<TextView>(android.R.id.message)?.setTextIsSelectable(true)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val context = requireContext()
            if (!copyLink()) {
                Toast.makeText(context, R.string.problem_link_copy_failed, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            if (Build.VERSION.SDK_INT < 33) {
                Toast.makeText(context, R.string.problem_link_copied, Toast.LENGTH_SHORT).show()
            }
            dismiss()
        }
    }

    private fun copyLink(): Boolean {
        val clipboard = requireContext().getSystemService(ClipboardManager::class.java) ?: return false
        return try {
            clipboard.setPrimaryClip(ClipData.newPlainText("Codeforces", url))
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
