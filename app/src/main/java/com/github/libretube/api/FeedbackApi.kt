package com.github.libretube.api

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import com.github.libretube.BuildConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * In-app feedback: each note is a file feedback/<stamp>-android.json in a private GitHub repo.
 * Claude writes "status" / "doneIn" / "reply" back into the same file.
 */
object FeedbackApi {
    const val FEEDBACK_REPO = "MShemur/libretube-feedback"
    const val FEEDBACK_BRANCH = "main"
    private const val API = "https://api.github.com/repos/$FEEDBACK_REPO"
    private const val MAX_PICTURES = 4
    private const val MAX_SIDE = 1600

    class FeedbackException(val code: Int, message: String) : Exception(message)

    class Item(
        val name: String,
        val time: Long,
        val text: String,
        val status: String,
        val doneIn: String,
        val reply: String,
        val imageCount: Int
    )

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private fun req(token: String, url: String) = Request.Builder().url(url)
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28")

    private fun call(r: Request): Pair<Int, String> =
        http.newCall(r).execute().use { it.code to it.body?.string().orEmpty() }

    private fun fail(code: Int, text: String): Nothing {
        val msg = runCatching { JSONObject(text).optString("message") }.getOrNull().orEmpty()
        throw FeedbackException(code, msg)
    }

    private fun putFile(token: String, path: String, bytes: ByteArray, message: String) {
        val body = JSONObject().put("message", message).put("branch", FEEDBACK_BRANCH)
            .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
        val (code, t) = call(
            req(token, "$API/contents/$path")
                .put(body.toString().toRequestBody("application/json".toMediaType())).build()
        )
        if (code !in 200..299) fail(code, t)
    }

    /** Decodes a picked picture and scales it to [MAX_SIDE], JPEG q80. Run off the main thread. */
    private fun shrink(cr: ContentResolver, uri: Uri): ByteArray {
        val bmp: Bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, uri)) { dec, info, _ ->
                val long = maxOf(info.size.width, info.size.height)
                var sample = 1
                while (long / (sample * 2) >= MAX_SIDE) sample *= 2
                dec.setTargetSampleSize(sample)
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                ?: error("no access to the file")
            val long = maxOf(bounds.outWidth, bounds.outHeight)
            if (long <= 0) error("not an image")
            var sample = 1
            while (long / (sample * 2) >= MAX_SIDE) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: error("no access to the file")
        }
        val k = MAX_SIDE.toFloat() / maxOf(bmp.width, bmp.height)
        val small = if (k < 1f) {
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * k).roundToInt().coerceAtLeast(1),
                (bmp.height * k).roundToInt().coerceAtLeast(1),
                true
            )
        } else bmp
        val out = ByteArrayOutputStream()
        val ok = small.compress(Bitmap.CompressFormat.JPEG, 80, out)
        if (small !== bmp) small.recycle()
        bmp.recycle()
        if (!ok) error("cannot compress the image")
        return out.toByteArray()
    }

    /**
     * Sends the note with its pictures. Returns the numbers (1..4) of pictures that failed to upload;
     * the note is sent anyway.
     */
    fun send(token: String, text: String, log: String?, cr: ContentResolver, pictures: List<Uri>): List<Int> {
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))
        val images = mutableListOf<String>()
        val failed = mutableListOf<Int>()
        pictures.take(MAX_PICTURES).forEachIndexed { i, uri ->
            val n = i + 1
            val path = "feedback/$stamp-android-$n.jpg"
            try {
                putFile(token, path, shrink(cr, uri), "feedback image $stamp")
                images += path
            } catch (e: Throwable) {
                failed += n
            }
        }
        val o = JSONObject().put("t", now).put("device", "android")
            .put("model", Build.MANUFACTURER + " " + Build.MODEL)
            .put("android", Build.VERSION.RELEASE)
            .put("version", BuildConfig.VERSION_NAME)
            .put("text", text.trim()).put("status", "new").put("images", JSONArray(images))
        if (!log.isNullOrBlank()) o.put("log", log.takeLast(60_000))
        putFile(token, "feedback/$stamp-android.json", o.toString(2).toByteArray(), "feedback $stamp")
        return failed
    }

    /** The latest notes, newest first. */
    fun list(token: String, max: Int = 30): List<Item> {
        val (code, t) = call(req(token, "$API/contents/feedback?ref=$FEEDBACK_BRANCH").build())
        if (code == 404) {
            // 404 on the folder is normal while there are no notes, but also what a token without access gets
            val repo = call(req(token, API).build())
            if (repo.first == 200) return emptyList()
            fail(repo.first, repo.second)
        }
        if (code != 200) fail(code, t)
        val a = JSONArray(t)
        val names = (0 until a.length()).map { a.getJSONObject(it).optString("name") }
            .filter { it.endsWith(".json") }.sortedDescending().take(max)
        return names.mapNotNull { n ->
            val (c, x) = call(
                req(token, "$API/contents/feedback/$n?ref=$FEEDBACK_BRANCH")
                    .header("Accept", "application/vnd.github.raw").build()
            )
            if (c != 200) return@mapNotNull null
            runCatching {
                val o = JSONObject(x)
                Item(
                    n, o.optLong("t"), o.optString("text"), o.optString("status", "new"),
                    o.optString("doneIn"), o.optString("reply"), o.optJSONArray("images")?.length() ?: 0
                )
            }.getOrNull()
        }
    }
}
