package com.paceandreset.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.paceandreset.app.R
import com.paceandreset.app.data.SessionStore
import com.paceandreset.app.databinding.ItemToolCallBinding
import com.paceandreset.app.databinding.SheetSleepAnalysisBinding
import com.paceandreset.app.net.ApiClient
import com.paceandreset.app.net.SleepAnalysisResultDto
import com.paceandreset.app.net.UpdateSleepTargetRequest
import kotlinx.coroutines.launch

/**
 * "Analyse My Sleep" results sheet. Opening it runs the local tool-calling agent
 * once; the sheet shows the agent's status, its summary, a saved recommendation
 * (when one was saved), and the tool-call trace. The nightly target the analysis
 * compares against is editable here — it's the user's own demo target, not
 * medical advice. Retry re-runs the analysis; the backend de-duplicates so a
 * retry never saves a second recommendation.
 */
class SleepAnalysisSheet : BottomSheetDialogFragment() {

    private var _binding: SheetSleepAnalysisBinding? = null
    private val binding get() = _binding!!
    private lateinit var session: SessionStore

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = SheetSleepAnalysisBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        session = SessionStore(requireContext())

        binding.retryButton.setOnClickListener { runAnalysis() }
        binding.editTargetButton.setOnClickListener { showEditTarget() }

        loadTarget()
        runAnalysis()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun loadTarget() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val resp = ApiClient.service.getSleepGoal(ApiClient.bearer(session.token!!))
                if (resp.code() == 401) { AccountActions.handleExpiredSession(this@SleepAnalysisSheet, session); return@launch }
                if (resp.isSuccessful) renderTarget(resp.body()?.targetMinutes ?: 480)
            } catch (_: Exception) { /* leave target blank; analysis still works */ }
        }
    }

    private fun renderTarget(minutes: Int) {
        if (_binding == null) return
        binding.targetValue.text = getString(R.string.analyse_sleep_target_fmt, minutes / 60, minutes % 60)
    }

    private fun runAnalysis() {
        if (_binding == null) return
        setLoading(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val resp = ApiClient.service.analyseSleep(ApiClient.bearer(session.token!!))
                when {
                    resp.code() == 401 -> AccountActions.handleExpiredSession(this@SleepAnalysisSheet, session)
                    resp.isSuccessful && resp.body() != null -> renderResult(resp.body()!!)
                    else -> showError()
                }
            } catch (e: Exception) {
                showError()
            } finally {
                if (_binding != null) setLoading(false)
            }
        }
    }

    private fun renderResult(result: SleepAnalysisResultDto) {
        if (_binding == null) return
        binding.errorText.visibility = View.GONE
        binding.resultContent.visibility = View.VISIBLE

        val (label, color) = when (result.status) {
            "saved" -> getString(R.string.analyse_sleep_saved) to R.color.mint
            "insufficient_data" -> getString(R.string.analyse_sleep_not_enough) to R.color.text_secondary
            else -> getString(R.string.analyse_sleep_on_track) to R.color.lavender
        }
        binding.statusText.text = label.uppercase()
        binding.statusText.setTextColor(resources.getColor(color, null))
        binding.summaryText.text = result.summary

        if (result.saved && !result.recommendation.isNullOrBlank()) {
            binding.recommendationCard.visibility = View.VISIBLE
            binding.recommendationText.text = result.recommendation
        } else {
            binding.recommendationCard.visibility = View.GONE
        }

        // Render the tool-call trace for the demo.
        binding.toolTraceContainer.removeAllViews()
        for (call in result.toolCalls) {
            val row = ItemToolCallBinding.inflate(layoutInflater, binding.toolTraceContainer, false)
            row.toolName.text = call.tool
            row.toolArgs.text = getString(R.string.tool_args_fmt, call.arguments)
            row.toolResult.text = getString(R.string.tool_result_fmt, truncate(call.result))
            binding.toolTraceContainer.addView(row.root)
        }

        binding.retryButton.text = getString(R.string.analyse_sleep_run)
    }

    private fun showError() {
        if (_binding == null) return
        binding.resultContent.visibility = View.GONE
        binding.errorText.visibility = View.VISIBLE
        binding.errorText.text = getString(R.string.analyse_sleep_unavailable)
    }

    private fun setLoading(loading: Boolean) {
        if (_binding == null) return
        binding.loadingRow.visibility = if (loading) View.VISIBLE else View.GONE
        binding.retryButton.isEnabled = !loading
        binding.editTargetButton.isEnabled = !loading
        if (loading) binding.errorText.visibility = View.GONE
    }

    private fun showEditTarget() {
        val input = EditText(requireContext()).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            hint = getString(R.string.analyse_sleep_target_hint)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.analyse_sleep_target_title)
            .setView(input)
            .setPositiveButton(R.string.save) { _, _ ->
                val minutes = input.text?.toString()?.trim()?.toIntOrNull()
                if (minutes == null || minutes < 60 || minutes > 1440) {
                    toast(getString(R.string.analyse_sleep_target_failed)); return@setPositiveButton
                }
                saveTarget(minutes)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun saveTarget(minutes: Int) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val resp = ApiClient.service.updateSleepTarget(
                    ApiClient.bearer(session.token!!), UpdateSleepTargetRequest(minutes))
                when {
                    resp.code() == 401 -> AccountActions.handleExpiredSession(this@SleepAnalysisSheet, session)
                    resp.isSuccessful -> {
                        renderTarget(resp.body()?.targetMinutes ?: minutes)
                        toast(getString(R.string.analyse_sleep_target_saved))
                        runAnalysis() // re-analyse against the new target
                    }
                    else -> toast(getString(R.string.analyse_sleep_target_failed))
                }
            } catch (e: Exception) {
                toast(getString(R.string.analyse_sleep_target_failed))
            }
        }
    }

    private fun truncate(s: String): String = if (s.length > 200) s.take(200) + "…" else s
    private fun toast(msg: String) = Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()

    companion object {
        const val TAG = "SleepAnalysisSheet"
    }
}
