package com.github.libretube.ui.activities

import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.github.libretube.R
import com.github.libretube.api.FeedbackApi
import com.github.libretube.databinding.ActivityFeedbackBinding
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.ui.base.BaseActivity
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

class FeedbackActivity : BaseActivity() {
    private lateinit var binding: ActivityFeedbackBinding
    private var pictures: List<Uri> = emptyList()
    private var busy = false

    private val picker = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_PICTURES)
    ) { uris ->
        pictures = (pictures + uris).distinct().take(MAX_PICTURES)
        updateUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFeedbackBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Edge-to-edge (forced on Android 15+): the window no longer shrinks for the keyboard,
        // so pad the screen by the bars and by the keyboard ourselves; the ScrollView then
        // shrinks above the keyboard and keeps the focused field visible.
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }

        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        binding.token.setText(PreferenceHelper.getFeedbackToken())
        binding.token.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            // saved in onPause (a synchronous prefs write on every keystroke would stall typing)
            override fun afterTextChanged(s: Editable?) = updateUi()
        })
        binding.text.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = updateUi()
        })

        val hasCrash = PreferenceHelper.getLastCrashLog().isNotBlank()
        binding.attachCrash.visibility = if (hasCrash) View.VISIBLE else View.GONE
        if (savedInstanceState == null && hasCrash && intent.getBooleanExtra(EXTRA_ATTACH_CRASH, false)) {
            binding.attachCrash.isChecked = true
        }
        val hasPlayerLog = PreferenceHelper.getPlayerErrorLog().isNotBlank()
        binding.attachPlayerLog.visibility = if (hasPlayerLog) View.VISIBLE else View.GONE
        if (savedInstanceState == null && hasPlayerLog && intent.getBooleanExtra(EXTRA_ATTACH_PLAYER_LOG, false)) {
            binding.attachPlayerLog.isChecked = true
        }

        binding.attach.setOnClickListener {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.send.setOnClickListener { send() }
        binding.refresh.setOnClickListener { reload() }

        updateUi()
        reload()
    }

    override fun onPause() {
        super.onPause()
        val typed = binding.token.text?.toString().orEmpty().trim()
        if (typed != PreferenceHelper.getFeedbackToken()) PreferenceHelper.saveFeedbackToken(typed)
    }

    private fun token() = binding.token.text?.toString().orEmpty().trim()

    private fun updateUi() {
        binding.attach.text = if (pictures.isEmpty()) getString(R.string.feedback_attach)
        else getString(R.string.feedback_attach_count, pictures.size)
        binding.attach.isEnabled = !busy && pictures.size < MAX_PICTURES
        binding.progress.visibility = if (busy) View.VISIBLE else View.GONE
        val hasToken = token().isNotBlank()
        binding.send.isEnabled = !busy && hasToken && binding.text.text.toString().isNotBlank()
        if (!hasToken) showMessage(getString(R.string.feedback_no_token), error = false)
        else if (binding.message.text.toString() == getString(R.string.feedback_no_token)) {
            binding.message.visibility = View.GONE
        }
    }

    private fun showMessage(text: String, error: Boolean) {
        binding.message.text = text
        binding.message.setTextColor(
            if (error) getColor(android.R.color.holo_red_light) else binding.text.currentHintTextColor
        )
        binding.message.visibility = View.VISIBLE
    }

    private fun errorText(e: Throwable): String = if (e is FeedbackApi.FeedbackException) {
        when (e.code) {
            401 -> getString(R.string.feedback_err_token)
            403, 404 -> getString(R.string.feedback_err_access)
            else -> getString(R.string.feedback_err_other, "HTTP ${e.code} ${e.message}")
        }
    } else getString(R.string.feedback_err_other, e.message ?: e.toString())

    private fun send() {
        if (busy) return
        val text = binding.text.text.toString()
        val crash = if (binding.attachCrash.isChecked) PreferenceHelper.getLastCrashLog() else null
        val playerLog = if (binding.attachPlayerLog.isChecked) PreferenceHelper.getPlayerErrorLog() else null
        val log = listOfNotNull(
            crash?.takeIf { it.isNotBlank() }?.let { "== crash ==\n$it" },
            playerLog?.takeIf { it.isNotBlank() }?.let { "== player errors ==\n$it" }
        ).joinToString("\n\n").ifBlank { null }
        val token = token()
        val pics = pictures
        val resolver = applicationContext.contentResolver
        busy = true
        binding.message.visibility = View.GONE
        updateUi()
        lifecycleScope.launch {
            try {
                // NonCancellable: once sent, the crash copy must be cleared even if the user left the screen
                val failed = withContext(Dispatchers.IO + NonCancellable) {
                    FeedbackApi.send(token, text, log, resolver, pics).also {
                        if (crash != null) PreferenceHelper.saveLastCrashLog("")
                        if (playerLog != null) PreferenceHelper.savePlayerErrorLog("")
                    }
                }
                binding.text.setText("")
                pictures = emptyList()
                if (crash != null) {
                    binding.attachCrash.isChecked = false
                    binding.attachCrash.visibility = View.GONE
                }
                if (playerLog != null) {
                    binding.attachPlayerLog.isChecked = false
                    binding.attachPlayerLog.visibility = View.GONE
                }
                showMessage(
                    if (failed.isEmpty()) getString(R.string.feedback_sent)
                    else getString(R.string.feedback_sent_images_failed, failed.joinToString(", ")),
                    error = false
                )
                busy = false
                updateUi()
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showMessage(errorText(e), error = true)
                busy = false
                updateUi()
            }
        }
    }

    private fun reload() {
        val token = token()
        if (token.isBlank()) return
        lifecycleScope.launch {
            try {
                val items = withContext(Dispatchers.IO) { FeedbackApi.list(token) }
                showItems(items)
            } catch (e: Throwable) {
                showMessage(errorText(e), error = true)
            }
        }
    }

    private fun showItems(items: List<FeedbackApi.Item>) {
        val list = binding.list
        list.removeAllViews()
        if (items.isEmpty()) {
            list.addView(TextView(this).apply { setText(R.string.feedback_empty) })
            return
        }
        val fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        val pad = (12 * resources.displayMetrics.density).toInt()
        items.forEach { item ->
            val status = when (item.status) {
                "work" -> getString(R.string.feedback_status_work)
                "done" -> if (item.doneIn.isNotBlank()) getString(R.string.feedback_status_done_in, item.doneIn)
                else getString(R.string.feedback_status_done)
                "no" -> getString(R.string.feedback_status_no)
                else -> getString(R.string.feedback_status_wait)
            }
            val body = buildString {
                append(fmt.format(Date(item.time))).append(" · ").append(status)
                if (item.imageCount > 0) append(" · 📎 ").append(item.imageCount)
                append("\n\n").append(item.text.trim().lines().take(6).joinToString("\n"))
                if (item.reply.isNotBlank()) append("\n\n").append(getString(R.string.feedback_reply, item.reply))
            }
            val card = MaterialCardView(this).apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = pad / 2 }
                addView(TextView(context).apply {
                    text = body
                    setPadding(pad, pad, pad, pad)
                })
            }
            list.addView(card)
        }
    }

    companion object {
        const val EXTRA_ATTACH_CRASH = "attach_crash"
        const val EXTRA_ATTACH_PLAYER_LOG = "attach_player_log"
        private const val MAX_PICTURES = 4
    }
}
