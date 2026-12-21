package com.github.libretube.util

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.fragment.app.FragmentActivity
import com.github.libretube.BuildConfig
import com.github.libretube.R
import com.github.libretube.api.RetrofitInstance
import com.github.libretube.constants.IntentData.appUpdateApkName
import com.github.libretube.constants.IntentData.appUpdateApkUrl
import com.github.libretube.constants.IntentData.appUpdateCode
import com.github.libretube.constants.IntentData.appUpdateChangelog
import com.github.libretube.constants.IntentData.appUpdateURL
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.ui.dialogs.UpdateAvailableDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class UpdateChecker(private val context: Context) {
    suspend fun checkUpdate(isManualCheck: Boolean = false) {
        try {
            val response = RetrofitInstance.externalApi.getLatestRelease()
            // tag is in the format "v32.1-msh.1005", the code is the number after the last dot
            val releaseCode = response.tagName?.substringAfterLast('.')?.toIntOrNull()
            val apk = response.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }

            if (releaseCode != null && apk != null && releaseCode > BuildConfig.VERSION_CODE) {
                val args = Bundle().apply {
                    putString(appUpdateChangelog, sanitizeChangelog(response.body.orEmpty()))
                    putString(appUpdateURL, response.htmlUrl)
                    putString(appUpdateApkUrl, apk.browserDownloadUrl)
                    putString(appUpdateApkName, apk.name)
                    putInt(appUpdateCode, releaseCode)
                }
                // kept for the toolbar update icon, also after "Later"
                pending = args
                if (!isManualCheck && releaseCode == dismissedCode) return
                withContext(Dispatchers.Main) {
                    showUpdateAvailableDialog(context, args)
                }
                Log.i(TAG(), response.toString())
            } else if (isManualCheck) {
                context.toastFromMainDispatcher(R.string.app_uptodate)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            if (isManualCheck) {
                try {
                    context.toastFromMainDispatcher(R.string.update_check_failed)
                } catch (_: Exception) {
                }
            }
        }
    }

    companion object {
        private const val DIALOG_TAG = "UpdateAvailableDialog"
        const val AUTO_CHECK_INTERVAL_MS = 5 * 60 * 1000L

        /** dialog arguments of the newest release found, newer than this build */
        @Volatile
        var pending: Bundle? = null
            private set

        val hasPendingUpdate: Boolean
            get() = (pending?.getInt(appUpdateCode) ?: 0) > BuildConfig.VERSION_CODE

        /** Opens the update dialog for the release found by the last check (toolbar icon). */
        fun showPending(context: Context) {
            val args = pending ?: return
            showUpdateAvailableDialog(context, Bundle(args))
        }

        private fun showUpdateAvailableDialog(context: Context, args: Bundle) {
            val fragmentManager = (context as? FragmentActivity)?.supportFragmentManager ?: return
            // don't stack dialogs
            if (fragmentManager.isStateSaved ||
                fragmentManager.findFragmentByTag(DIALOG_TAG) != null
            ) return

            val dialog = UpdateAvailableDialog()
            dialog.arguments = args
            dialog.show(fragmentManager, DIALOG_TAG)
        }

        @Volatile
        private var lastAutoCheck = 0L

        /** release code the user dismissed with "Later" during this process */
        @Volatile
        var dismissedCode = 0

        /** Returns true at most once per interval per process. */
        @Synchronized
        fun shouldAutoCheck(): Boolean {
            val now = android.os.SystemClock.elapsedRealtime()
            if (lastAutoCheck != 0L && now - lastAutoCheck < AUTO_CHECK_INTERVAL_MS) return false
            lastAutoCheck = now
            return true
        }
    }

    private fun sanitizeChangelog(changelog: String): String {
        return changelog.substringBeforeLast("**Full Changelog**")
            .replace(Regex("in https://github\\.com/\\S+"), "")
            .lines().joinToString("\n") { line ->
                if (line.startsWith("##")) line.uppercase(Locale.ROOT) + " :" else line
            }
            .replace("## ", "")
            .replace(">", "")
            .replace("*", "•")
            .lines()
            .joinToString("\n") { it.trim() }
    }
}
