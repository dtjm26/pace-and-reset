// Author: Koh Xiu Ming

package com.paceandreset.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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

import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.paceandreset.app.databinding.DialogDurationPickerBinding

/**
 * "Analyse My Sleep" results sheet. Opening it runs the local tool-calling agent
 * once; the sheet shows the agent's status, its summary, a saved recommendation
 * (when one was saved), and the tool-call trace. The nightly target the analysis
 * compares against is editable here — it's the user's own demo target, not
 * medical advice. Retry re-runs the analysis; the backend de-duplicates so a
 * retry never saves a second recommendation.
 *
 * TS-119: Improved Sleep Analysis UI.
 *  *
 *  * Features:
 *  * - Scrollable results with a fixed Analyse button
 *  * - Separate summary and recommendation cards
 *  * - Expandable AI agent execution details
 *  * - Hours and minutes picker for sleep targets
 *  * - Validation and error handling
 *  * - Existing API integration preserved
 */
class SleepAnalysisSheet : BottomSheetDialogFragment() {

    private var _binding: SheetSleepAnalysisBinding? = null
    private val binding get() = _binding!!

    private lateinit var session: SessionStore

    private var currentTargetMinutes = 480
    private var agentDetailsExpanded = false
    private var analysisInProgress = false

    // Prevent editing or analysing before the saved target is loaded.
    private var targetLoaded = false

    // Prevent duplicate requests while saving the target.
    private var targetSaveInProgress = false

    // Remember whether a successful analysis has been displayed.
    private var hasResult = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetSleepAnalysisBinding.inflate(
            inflater,
            container,
            false
        )

        return binding.root
    }

    override fun onStart() {
        super.onStart()

        val bottomSheetDialog = dialog as? BottomSheetDialog
            ?: return

        bottomSheetDialog.behavior.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?
    ) {
        super.onViewCreated(view, savedInstanceState)

        session = SessionStore(requireContext())

        binding.retryButton.setOnClickListener {
            runAnalysis()
        }

        binding.editTargetButton.setOnClickListener {
            showEditTarget()
        }

        binding.toggleAgentDetailsButton.setOnClickListener {
            toggleAgentDetails()
        }

        // Do not display the default target as though it were saved.
        binding.targetValue.text = "..."

        binding.retryButton.isEnabled = false
        binding.editTargetButton.isEnabled = false

        // Load the saved target first.
        // The analysis starts only after loading succeeds.
        loadTarget()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    /**
     * Retrieve the user's current sleep target.
     */
    private fun loadTarget() {

        viewLifecycleOwner.lifecycleScope.launch {

            try {
                val response = ApiClient.service.getSleepGoal(
                    ApiClient.bearer(session.token!!)
                )

                if (_binding == null) return@launch

                when {
                    response.code() == 401 -> {
                        AccountActions.handleExpiredSession(
                            this@SleepAnalysisSheet,
                            session
                        )
                    }

                    response.isSuccessful && response.body() != null -> {

                        currentTargetMinutes =
                            response.body()!!.targetMinutes

                        targetLoaded = true

                        renderTarget(currentTargetMinutes)

                        binding.retryButton.isEnabled = true
                        binding.editTargetButton.isEnabled = true

                        // Start the analysis only after the target is loaded.
                        runAnalysis()
                    }

                    else -> {
                        showTargetLoadError()
                    }
                }

            } catch (e: Exception) {

                if (_binding != null) {
                    showTargetLoadError()
                }
            }
        }
    }

    private fun showTargetLoadError() {

        if (_binding == null) return

        targetLoaded = false

        binding.targetValue.text = "--"

        binding.retryButton.isEnabled = false
        binding.editTargetButton.isEnabled = false

        binding.loadingRow.visibility = View.GONE
        binding.resultContent.visibility = View.GONE

        binding.errorText.visibility = View.VISIBLE
        binding.errorText.text =
            getString(R.string.analyse_sleep_unavailable)
    }

    /**
     * Display target in hours and minutes.
     */
    private fun renderTarget(minutes: Int) {

        if (_binding == null) return

        binding.targetValue.text = getString(
            R.string.analyse_sleep_target_fmt,
            minutes / 60,
            minutes % 60
        )
    }

    /**
     * Run sleep analysis.
     *
     * Prevents multiple simultaneous requests.
     */
    private fun runAnalysis() {

        if (_binding == null ||
            !targetLoaded ||
            analysisInProgress ||
            targetSaveInProgress) return

        analysisInProgress = true

        setLoading(true)

        viewLifecycleOwner.lifecycleScope.launch {

            try {

                val response = ApiClient.service.analyseSleep(
                    ApiClient.bearer(session.token!!)
                )

                when {

                    response.code() == 401 -> {
                        AccountActions.handleExpiredSession(
                            this@SleepAnalysisSheet,
                            session
                        )
                    }

                    response.isSuccessful && response.body() != null -> {

                        renderResult(response.body()!!)

                        hasResult = true
                    }

                    else -> showError()
                }

            } catch (_: Exception) {

                showError()

            } finally {

                analysisInProgress = false

                if (_binding != null) {
                    setLoading(false)
                }
            }
        }
    }

    /**
     * Display the analysis summary and recommendation.
     */
    private fun renderResult(result: SleepAnalysisResultDto) {

        if (_binding == null) return

        binding.errorText.visibility = View.GONE
        binding.resultContent.visibility = View.VISIBLE

        val (label, color) = when (result.status) {

            "saved" ->
                getString(R.string.analyse_sleep_saved) to R.color.mint

            "insufficient_data" ->
                getString(R.string.analyse_sleep_not_enough) to R.color.text_secondary

            else ->
                getString(R.string.analyse_sleep_on_track) to R.color.lavender
        }

        binding.statusText.text = label.uppercase()

        binding.statusText.setTextColor(
            resources.getColor(color, null)
        )

        binding.summaryText.text = result.summary

        // Display recommendation only when available.
        if (
            result.saved &&
            !result.recommendation.isNullOrBlank()
        ) {

            binding.recommendationCard.visibility = View.VISIBLE

            binding.recommendationText.text =
                result.recommendation

        } else {

            binding.recommendationCard.visibility = View.GONE
        }

        renderAgentDetails(result)

        // Start with technical details collapsed.
        agentDetailsExpanded = false
        updateAgentDetailsVisibility()
    }

    /**
     * Render the agent tool execution trace.
     *
     * Preserves existing functionality for CA demonstration.
     */
    private fun renderAgentDetails(result: SleepAnalysisResultDto) {

        binding.toolTraceContainer.removeAllViews()

        for (call in result.toolCalls) {

            val row = ItemToolCallBinding.inflate(
                layoutInflater,
                binding.toolTraceContainer,
                false
            )

            row.toolName.text = call.tool

            row.toolArgs.text = getString(
                R.string.tool_args_fmt,
                call.arguments
            )

            row.toolResult.text = getString(
                R.string.tool_result_fmt,
                truncate(call.result)
            )

            binding.toolTraceContainer.addView(row.root)
        }

        binding.toggleAgentDetailsButton.visibility =
            if (result.toolCalls.isNotEmpty()) {
                View.VISIBLE
            } else {
                View.GONE
            }
    }

    /**
     * Expand or collapse technical agent details.
     */
    private fun toggleAgentDetails() {

        agentDetailsExpanded = !agentDetailsExpanded

        updateAgentDetailsVisibility()
    }

    private fun updateAgentDetailsVisibility() {

        binding.toolTraceContainer.visibility =
            if (agentDetailsExpanded) {
                View.VISIBLE
            } else {
                View.GONE
            }

        binding.toggleAgentDetailsButton.setText(
            if (agentDetailsExpanded) {
                R.string.analyse_sleep_hide_agent_details
            } else {
                R.string.analyse_sleep_show_agent_details
            }
        )
    }

    /**
     * Display error without removing previous successful results.
     */
    private fun showError() {

        if (_binding == null) return

        if (!hasResult) {
            binding.resultContent.visibility = View.GONE
        }

        binding.errorText.visibility = View.VISIBLE

        binding.errorText.text = getString(
            R.string.analyse_sleep_unavailable
        )
    }

    /**
     * Update loading indicators and prevent duplicate requests.
     */
    private fun setLoading(loading: Boolean) {

        if (_binding == null) return

        binding.loadingRow.visibility =
            if (loading) View.VISIBLE else View.GONE

        binding.retryButton.isEnabled = !loading

        binding.editTargetButton.isEnabled = !loading

        if (loading) {
            binding.errorText.visibility = View.GONE
        }
    }

    /**
     * Reuse TS-117 Hours and Minutes picker.
     */
    private fun showEditTarget() {

        val pickerBinding = DialogDurationPickerBinding.inflate(
            layoutInflater
        )

        val hoursPicker = pickerBinding.hoursPicker
        val minutesPicker = pickerBinding.minutesPicker

        // Sleep target: 1 hour to 24 hours.
        hoursPicker.minValue = 0
        hoursPicker.maxValue = 24

        minutesPicker.minValue = 0
        minutesPicker.maxValue = 59

        hoursPicker.value = currentTargetMinutes / 60
        minutesPicker.value = currentTargetMinutes % 60

        // Prevent invalid values above 24 hours.
        fun updateMinuteLimit() {

            if (hoursPicker.value == 24) {

                minutesPicker.maxValue = 0
                minutesPicker.value = 0

            } else {

                minutesPicker.maxValue = 59
            }
        }

        updateMinuteLimit()

        hoursPicker.setOnValueChangedListener { _, _, _ ->
            updateMinuteLimit()
        }

        val dialog = AlertDialog.Builder(requireContext())
            .setTitle(R.string.analyse_sleep_target_title)
            .setView(pickerBinding.root)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.setOnShowListener {

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {

                    val hours = hoursPicker.value
                    val minutes = minutesPicker.value

                    val totalMinutes = hours * 60 + minutes

                    if (totalMinutes !in 60..1440) {

                        toast(
                            getString(
                                R.string.analyse_sleep_target_invalid
                            )
                        )

                        return@setOnClickListener
                    }

                    // Keep the dialog open while the backend saves the target.
                    saveTarget(
                        minutes = totalMinutes,
                        dialog = dialog
                    )
                }
        }

        dialog.show()
    }

    /**
     * Save the new target and re-run analysis.
     */
    private fun saveTarget(
        minutes: Int,
        dialog: AlertDialog
    ) {
        var shouldRunAnalysis = false

        if (targetSaveInProgress) return

        targetSaveInProgress = true

        val saveButton =
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)

        val cancelButton =
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)

        // Prevent repeated submissions while saving.
        saveButton.isEnabled = false
        cancelButton.isEnabled = false

        binding.editTargetButton.isEnabled = false
        binding.retryButton.isEnabled = false

        viewLifecycleOwner.lifecycleScope.launch {

            try {

                val response = ApiClient.service.updateSleepTarget(
                    ApiClient.bearer(session.token!!),
                    UpdateSleepTargetRequest(minutes)
                )

                if (_binding == null) return@launch

                when {

                    response.code() == 401 -> {

                        AccountActions.handleExpiredSession(
                            this@SleepAnalysisSheet,
                            session
                        )
                    }

                    response.isSuccessful -> {

                        currentTargetMinutes =
                            response.body()?.targetMinutes ?: minutes

                        renderTarget(currentTargetMinutes)

                        toast(
                            getString(
                                R.string.analyse_sleep_target_saved
                            )
                        )

                        // Close only after successful saving.
                        dialog.dismiss()
                        shouldRunAnalysis = true
                        // The updated target is now available for analysis.
//                        runAnalysis()
                    }

                    else -> {

                        toast(
                            getString(
                                R.string.analyse_sleep_target_failed
                            )
                        )
                    }
                }

            } catch (e: Exception) {

                if (_binding != null) {

                    toast(
                        getString(
                            R.string.analyse_sleep_target_failed
                        )
                    )
                }

            } finally {

                targetSaveInProgress = false

                if (_binding != null) {

                    binding.editTargetButton.isEnabled = true
                    binding.retryButton.isEnabled = true

                    if (dialog.isShowing) {
                        saveButton.isEnabled = true
                        cancelButton.isEnabled = true
                    }
                }

                if (shouldRunAnalysis && _binding != null) {
                    runAnalysis()
                }
            }
        }
    }

    private fun truncate(value: String): String {

        return if (value.length > 200) {
            value.take(200) + "…"
        } else {
            value
        }
    }

    private fun toast(message: String) {

        Toast.makeText(
            requireContext(),
            message,
            Toast.LENGTH_LONG
        ).show()
    }

    companion object {
        const val TAG = "SleepAnalysisSheet"
    }
}
