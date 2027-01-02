//Author: Koh Xiu Ming

package com.paceandreset.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.paceandreset.app.R
import com.paceandreset.app.data.SessionStore
import com.paceandreset.app.databinding.FragmentAssistantBinding
import com.paceandreset.app.net.ApiClient
import com.paceandreset.app.net.ChatRequest
import kotlinx.coroutines.launch
import io.noties.markwon.Markwon

/**
 * Assistant tab: type a wellness question, tap Send, see a reply from the local
 * Ollama model. Loading state while waiting; a retry message on failure (the
 * question is kept so Send retries it). Ported from AssistantActivity; it is now
 * a persistent tab reached directly from the bottom navigation.
 */
class AssistantFragment : Fragment() {

    private var _binding: FragmentAssistantBinding? = null
    private val binding get() = _binding!!
    private lateinit var session: SessionStore

    // TS-112: Markdown renderer for chatbot responses.
    private lateinit var markwon: Markwon

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAssistantBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?
    ) {
        super.onViewCreated(view, savedInstanceState)

        session = SessionStore(requireContext())

        // TS-112: Initialize Markdown renderer.
        markwon = Markwon.create(requireContext())

        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_sign_out) {
                AccountActions.signOut(this, session)
                true
            } else {
                false
            }
        }

        binding.sendButton.setOnClickListener {
            send()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun send() {
        val question = binding.questionInput.text?.toString()?.trim().orEmpty()
        if (question.isEmpty()) {
            binding.replyText.text = getString(R.string.assistant_empty_question)
            return
        }

        setLoading(true)
        binding.replyText.text = ""

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.service.chat(ApiClient.bearer(session.token!!), ChatRequest(question))
                when {
                    response.code() == 401 -> AccountActions.handleExpiredSession(this@AssistantFragment, session)
                    response.isSuccessful -> {

                        // Retrieve the chatbot response.
                        val reply = response.body()?.reply.orEmpty()

                        // TS-112: Render Markdown instead of displaying raw syntax.
                        markwon.setMarkdown(
                            binding.replyText,
                            reply
                        )

                        // Scroll to the beginning of the new response.
                        binding.replyScroll.post {
                            binding.replyScroll.scrollTo(0, 0)
                        }

                        // Clear the question after a successful response.
                        binding.questionInput.text?.clear()
                    }
                    else -> binding.replyText.text = getString(R.string.assistant_retry)
                }
            } catch (e: Exception) {
                binding.replyText.text = getString(R.string.assistant_retry)
            } finally {
                if (_binding != null) setLoading(false)
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.loadingRow.visibility = if (loading) View.VISIBLE else View.GONE
        binding.sendButton.isEnabled = !loading
        binding.questionInput.isEnabled = !loading
    }
}
