package com.paceandreset.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.paceandreset.app.R
import com.paceandreset.app.data.SessionStore
import com.paceandreset.app.databinding.FragmentHistoryBinding
import com.paceandreset.app.databinding.DialogEditActivityBinding
import com.paceandreset.app.net.ActivityDto
import com.paceandreset.app.net.ApiClient
import com.paceandreset.app.net.UpsertActivityRequest
import kotlinx.coroutines.launch
import java.time.LocalDate
import android.app.DatePickerDialog
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.paceandreset.app.databinding.DialogDurationPickerBinding

/**
 * History tab: runs + sleep with All/Runs/Sleep filters, a shared create/edit
 * dialog, and delete with confirmation. Ported from the original HistoryActivity;
 * the only navigation change is that sign-out lives in the account menu and that
 * a successful create/edit/delete asks the host to refresh Overview.
 */
class HistoryFragment : Fragment() {

    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!
    private lateinit var session: SessionStore
    private val adapter = ActivityAdapter(onClick = ::showRowActions)

    private var currentFilter: String? = null

    private val displayDateFormatter =
        DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        session = SessionStore(requireContext())

        binding.activityList.layoutManager = LinearLayoutManager(requireContext())
        binding.activityList.adapter = adapter

        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_sign_out) { AccountActions.signOut(this, session); true }
            else false
        }

        binding.filterGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            currentFilter = when (checkedIds.firstOrNull()) {
                R.id.chipRuns -> "run"
                R.id.chipSleep -> "sleep"
                else -> null
            }
            loadActivities()
        }

        binding.addFab.setOnClickListener { showAddTypePicker() }

        loadActivities()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    /** Public so Overview's "Log activity" button can open the add flow here. */
    fun openAddFlow() = showAddTypePicker()

    private fun loadActivities() {
        setLoading(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.service.listActivities(
                    ApiClient.bearer(session.token!!), currentFilter
                )
                when {
                    response.code() == 401 -> AccountActions.handleExpiredSession(this@HistoryFragment, session)
                    response.isSuccessful -> {
                        val items = response.body().orEmpty()
                        adapter.submit(items)
                        binding.emptyView.visibility =
                            if (items.isEmpty()) View.VISIBLE else View.GONE
                    }
                    else -> toast(getString(R.string.load_activities_failed))
                }
            } catch (e: Exception) {
                toast(getString(R.string.load_activities_failed))
            } finally {
                if (_binding != null) setLoading(false)
            }
        }
    }

    private fun showAddTypePicker() {
        val options = arrayOf(getString(R.string.add_run), getString(R.string.add_sleep))
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.add_title)
            .setItems(options) { _, which ->
                showEditDialog(if (which == 0) "run" else "sleep", existing = null)
            }
            .show()
    }

    private fun showEditDialog(type: String, existing: ActivityDto?) {

        val dialogBinding = DialogEditActivityBinding.inflate(layoutInflater)

        val isRun = type == "run"

        // TS-117: Store duration as total minutes for the backend.
        var selectedDuration = existing?.durationMin ?: 0

        // Display the duration in hours and minutes.
        fun updateDurationDisplay() {

            if (selectedDuration > 0) {
                dialogBinding.durationInput.setText(
                    formatDuration(selectedDuration)
                )
            } else {
                dialogBinding.durationInput.setText("")
            }
        }

        updateDurationDisplay()

        // Open the duration picker when the field is tapped.
        dialogBinding.durationInput.setOnClickListener {

            showDurationPicker(selectedDuration) { duration ->

                selectedDuration = duration

                updateDurationDisplay()
            }
        }

        dialogBinding.distanceLayout.visibility =
            if (isRun) View.VISIBLE else View.GONE

        // Store the selected date in ISO format for the backend.
        var selectedDate = existing?.date?.let {
            LocalDate.parse(it)
        } ?: LocalDate.now()

        // Display the date in a user-friendly format.
        fun updateDateDisplay() {
            dialogBinding.dateInput.setText(
                selectedDate.format(displayDateFormatter)
            )
        }

        updateDateDisplay()

        // Open the calendar when the date field is clicked.
        dialogBinding.dateInput.setOnClickListener {

            val datePicker = DatePickerDialog(
                requireContext(),
                { _, year, month, day ->

                    selectedDate = LocalDate.of(
                        year,
                        month + 1,
                        day
                    )

                    updateDateDisplay()
                },
                selectedDate.year,
                selectedDate.monthValue - 1,
                selectedDate.dayOfMonth
            )

            // Prevent selecting future dates.
            datePicker.datePicker.maxDate =
                System.currentTimeMillis()

            datePicker.show()
        }

        // Populate existing record fields.
        if (existing != null) {

//            dialogBinding.durationInput.setText(
//                existing.durationMin.toString()
//            )

            if (isRun) {
                dialogBinding.distanceInput.setText(
                    (existing.distanceKm ?: 0.0).toString()
                )
            }
        }

        val titleRes = when {
            existing != null && isRun -> R.string.edit_run_title
            existing != null -> R.string.edit_sleep_title
            isRun -> R.string.save_run_title
            else -> R.string.save_sleep_title
        }

        val dialog = AlertDialog.Builder(requireContext())
            .setTitle(titleRes)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.setOnShowListener {

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {

                    val dateForBackend = selectedDate.toString()

                    val valid = submitActivity(
                        type,
                        existing?.id,
                        dialogBinding,
                        dateForBackend,
                        selectedDuration
                    )

                    if (valid) {
                        dialog.dismiss()
                    }
                }
        }

        dialog.show()
    }

    private fun submitActivity(
        type: String,
        existingId: Long?,
        dialogBinding: DialogEditActivityBinding,
        selectedDate: String,
        selectedDuration: Int
    ): Boolean {
        val isRun = type == "run"
        val date = selectedDate
        val duration = selectedDuration
        val distance = if (isRun) dialogBinding.distanceInput.text?.toString()?.trim()?.toDoubleOrNull() else null

        val valid =
            isValidDate(date) &&
                    duration in 1..1439 &&
                    (!isRun || (distance != null && distance > 0.0))

        if (!valid) {

            toast(
                getString(
                    if (isRun)
                        R.string.invalid_run_input
                    else
                        R.string.invalid_sleep_input
                )
            )

            return false
        }



        val body = UpsertActivityRequest(
            type,
            date,
            if (isRun) distance else null,
            duration
        )

        setLoading(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = if (existingId == null) {
                    ApiClient.service.createActivity(ApiClient.bearer(session.token!!), body)
                } else {
                    ApiClient.service.updateActivity(ApiClient.bearer(session.token!!), existingId, body)
                }
                when {
                    response.code() == 401 -> AccountActions.handleExpiredSession(this@HistoryFragment, session)
                    response.isSuccessful -> {
                        toast(getString(R.string.activity_saved))
                        loadActivities()
                        (activity as? MainActivity)?.refreshOverview()
                    }
                    else -> { setLoading(false); toast(getString(R.string.save_activity_failed)) }
                }
            } catch (e: Exception) {
                setLoading(false); toast(getString(R.string.save_activity_failed))
            }
        }
        return true
    }

    private fun showRowActions(item: ActivityDto) {
        val options = arrayOf(getString(R.string.edit), getString(R.string.delete))
        AlertDialog.Builder(requireContext())
            .setItems(options) { _, which ->
                if (which == 0) showEditDialog(item.type, item) else confirmDelete(item)
            }
            .show()
    }

    private fun confirmDelete(item: ActivityDto) {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.delete_title)
            .setMessage(R.string.delete_message)
            .setPositiveButton(R.string.delete) { _, _ -> deleteActivity(item.id) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun deleteActivity(id: Long) {
        setLoading(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.service.deleteActivity(ApiClient.bearer(session.token!!), id)
                when {
                    response.code() == 401 -> AccountActions.handleExpiredSession(this@HistoryFragment, session)
                    response.isSuccessful -> {
                        toast(getString(R.string.activity_deleted))
                        loadActivities()
                        (activity as? MainActivity)?.refreshOverview()
                    }
                    else -> { setLoading(false); toast(getString(R.string.delete_failed)) }
                }
            } catch (e: Exception) {
                setLoading(false); toast(getString(R.string.delete_failed))
            }
        }
    }

    /**
     * Converts total minutes into a readable hours/minutes string.
     *
     * Example:
     * 450 minutes -> 7h 30m
     */
    private fun formatDuration(totalMinutes: Int): String {

        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60

        return getString(
            R.string.duration_display_fmt,
            hours,
            minutes
        )
    }

    /**
     * Displays a scrollable duration picker.
     *
     * @param currentDuration Previously selected duration in minutes.
     * @param onDurationSelected Callback returning the selected duration.
     */
    private fun showDurationPicker(
        currentDuration: Int,
        onDurationSelected: (Int) -> Unit
    ) {

        val pickerBinding =
            DialogDurationPickerBinding.inflate(layoutInflater)

        // Configure the hours picker.
        pickerBinding.hoursPicker.apply {
            minValue = 0
            maxValue = 23
            value = (currentDuration / 60).coerceIn(0, 23)
            wrapSelectorWheel = false
        }

        // Configure the minutes picker.
        pickerBinding.minutesPicker.apply {
            minValue = 0
            maxValue = 59
            value = (currentDuration % 60).coerceIn(0, 59)
            wrapSelectorWheel = true
        }

        val dialog = AlertDialog.Builder(requireContext())
            .setView(pickerBinding.root)
            .setPositiveButton(R.string.confirm, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.setOnShowListener {

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {

                    val hours = pickerBinding.hoursPicker.value
                    val minutes = pickerBinding.minutesPicker.value

                    val totalMinutes = (hours * 60) + minutes

                    if (totalMinutes <= 0) {

                        toast(getString(R.string.invalid_duration))

                    } else {

                        onDurationSelected(totalMinutes)

                        dialog.dismiss()
                    }
                }
        }

        dialog.show()
    }

    private fun isValidDate(value: String): Boolean = try { LocalDate.parse(value); true } catch (_: Exception) { false }
    private fun setLoading(loading: Boolean) { binding.progress.visibility = if (loading) View.VISIBLE else View.GONE }
    private fun toast(msg: String) = Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
}
