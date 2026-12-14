package com.github.libretube.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.github.libretube.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * Downloads the APK of a new release and hands it over to the system package installer.
 */
object ApkUpdater {
    private const val UPDATES_DIR = "updates"
    private const val APK_MIME = "application/vnd.android.package-archive"

    enum class InstallResult { STARTED, NEEDS_PERMISSION, FAILED }

    // OkHttp follows redirects (github.com -> objects.githubusercontent.com) by default
    private val client by lazy { OkHttpClient.Builder().followRedirects(true).build() }

    /**
     * Download the apk into cacheDir/updates (the folder is cleared first).
     * [onProgress] is called on the main thread with the percentage (0..100), or -1 if the size is unknown.
     * A partial file is deleted on failure or cancellation.
     */
    suspend fun download(
        context: Context,
        url: String,
        fileName: String,
        onProgress: suspend (Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, UPDATES_DIR)
        dir.deleteRecursively()
        if (!dir.mkdirs() && !dir.isDirectory) throw IOException("Can't create $dir")

        // never trust the file name from the network
        val safeName = File(fileName).name.takeIf { it.endsWith(".apk", ignoreCase = true) } ?: "update.apk"
        val target = File(dir, safeName)

        val request = Request.Builder().url(url).build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body ?: throw IOException("Empty response")
                val total = body.contentLength()
                var done = 0L
                var lastPercent = -2

                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            done += read
                            val percent = if (total > 0) (done * 100 / total).toInt() else -1
                            if (percent != lastPercent) {
                                lastPercent = percent
                                // the callback touches views: run it on the main thread
                                withContext(Dispatchers.Main) { onProgress(percent) }
                            }
                        }
                    }
                }
                if (total > 0 && done != total) throw IOException("Incomplete download")
            }
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
        target
    }

    /**
     * Open the system installer for the downloaded apk. If the app may not install packages yet,
     * the settings page for this permission is opened instead.
     */
    fun install(context: Context, apk: File): InstallResult {
        return try {
            if (!context.packageManager.canRequestPackageInstalls()) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    "package:${context.packageName}".toUri()
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return InstallResult.NEEDS_PERMISSION
            }

            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                apk
            )
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            InstallResult.STARTED
        } catch (e: Exception) {
            e.printStackTrace()
            InstallResult.FAILED
        }
    }
}
