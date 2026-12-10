package com.paceandreset.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.paceandreset.app.R
import com.paceandreset.app.data.SessionStore
import com.paceandreset.app.databinding.ActivityAssistantBinding
import com.paceandreset.app.net.ApiClient
import com.paceandreset.app.net.ChatRequest
import kotlinx.coroutines.launch

/**
 * Assistant screen. The user types a wellness question and taps Send; the reply
 * comes from the backend, which calls a local Ollama model. Shows a loading
 * state while waiting and a retry message if the request fails (e.g. the model
 * is down). The last typed question is kept on failure so Send retries it.
 *
 * A 401 means the session expired/was revoked, so we clear it and return to
 * sign in, matching HistoryActivity.
 */
class AssistantActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAssistantBinding
    private lateinit var session: SessionStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = SessionStore(this)

        if (!session.isSignedIn()) {
            goToLogin()
            return
        }

        binding = ActivityAssistantBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.sendButton.setOnClickListener { send() }
    }

    private fun send() {
        val question = binding.questionInput.text?.toString()?.trim().orEmpty()
        if (question.isEmpty()) {
            binding.replyText.text = getString(R.string.assistant_empty_question)
            return
        }

        setLoading(true)
        binding.replyText.text = ""

        lifecycleScope.launch {
            try {
                val response = ApiClient.service.chat(
                    ApiClient.bearer(session.token!!),
                    ChatRequest(question)
                )
                when {
                    response.code() == 401 -> handleExpiredSession()
                    response.isSuccessful -> {
                        val reply = response.body()?.reply.orEmpty()
                        binding.replyText.text = reply
                        binding.questionInput.text?.clear()
                    }
                    // 503 (retryable) and any other error: show the retry message.
                    // The question stays in the field so tapping Send retries it.
                    else -> binding.replyText.text = getString(R.string.assistant_retry)
                }
            } catch (e: Exception) {
                // Network/timeout failures are also retryable.
                binding.replyText.text = getString(R.string.assistant_retry)
            } finally {
                setLoading(false)
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.loadingRow.visibility = if (loading) View.VISIBLE else View.GONE
        binding.sendButton.isEnabled = !loading
        binding.questionInput.isEnabled = !loading
    }

    private fun handleExpiredSession() {
        session.clear()
        goToLogin()
    }

    private fun goToLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }
}
