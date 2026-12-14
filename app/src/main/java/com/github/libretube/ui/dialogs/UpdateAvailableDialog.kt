package com.github.libretube.ui.dialogs

import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.net.toUri
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.github.libretube.R
import com.github.libretube.constants.IntentData.appUpdateApkName
import com.github.libretube.constants.IntentData.appUpdateApkUrl
import com.github.libretube.constants.IntentData.appUpdateChangelog
import com.github.libretube.constants.IntentData.appUpdateCode
import com.github.libretube.constants.IntentData.appUpdateURL
import com.github.libretube.util.ApkUpdater
import com.github.libretube.util.UpdateChecker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class UpdateAvailableDialog : DialogFragment() {
    private var changelog: String? = null
    private var releaseUrl: String? = null
    private var apkUrl: String? = null
    private var apkName: String = "update.apk"
    private var code: Int = 0

    private var downloadJob: Job? = null
    private var downloadFailed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.run {
            changelog = getString(appUpdateChangelog)
            releaseUrl = getString(appUpdateURL)
            apkUrl = getString(appUpdateApkUrl)
            apkName = getString(appUpdateApkName) ?: apkName
            code = getInt(appUpdateCode)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.update_available)
            .setMessage(changelog)
            .setPositiveButton(R.string.update_action, null)
            .setNegativeButton(R.string.tooltip_dismiss) { _, _ ->
                UpdateChecker.dismissedCode = code
            }
            .setCancelable(false)
            .create()

        // set the click listener after show() so that the dialog isn't dismissed automatically
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                onPositiveClicked(dialog)
            }
        }
        return dialog
    }

    private fun onPositiveClicked(dialog: AlertDialog) {
        if (downloadFailed) {
            releaseUrl?.let {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) }
            }
            dismissAllowingStateLoss()
            return
        }
        val url = apkUrl ?: return
        if (downloadJob?.isActive == true) return

        val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        positive.isEnabled = false
        dialog.setMessage(getString(R.string.update_downloading, "0%"))

        val appContext = requireContext().applicationContext
        downloadJob = lifecycleScope.launch {
            try {
                val file = ApkUpdater.download(appContext, url, apkName) { percent ->
                    val text = if (percent >= 0) "$percent%" else ""
                    dialog.setMessage(appContext.getString(R.string.update_downloading, text))
                }
                when (ApkUpdater.install(appContext, file)) {
                    ApkUpdater.InstallResult.STARTED -> dismissAllowingStateLoss()
                    ApkUpdater.InstallResult.NEEDS_PERMISSION -> {
                        Toast.makeText(appContext, R.string.update_allow_install, Toast.LENGTH_LONG)
                            .show()
                        dialog.setMessage(changelog)
                        positive.isEnabled = true
                    }
                    ApkUpdater.InstallResult.FAILED -> {
                        Toast.makeText(appContext, R.string.update_install_failed, Toast.LENGTH_LONG)
                            .show()
                        showDownloadError(dialog)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                showDownloadError(dialog)
            }
        }
    }

    private fun showDownloadError(dialog: AlertDialog) {
        downloadFailed = true
        dialog.setMessage(getString(R.string.update_download_failed))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            setText(R.string.update_open_release_page)
            isEnabled = true
        }
    }
}
