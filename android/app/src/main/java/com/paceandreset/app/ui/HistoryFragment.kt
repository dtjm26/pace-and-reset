// Author: Koh Xiu Ming, Chloe Kwek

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
import android.app.TimePickerDialog
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.Duration
import java.time.format.DateTimeParseException
import org.json.JSONObject
import retrofit2.Response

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

    private val displayDateTimeFormatter =
        DateTimeFormatter.ofPattern(
            "dd MMM yyyy, HH:mm",
            Locale.ENGLISH
        )

    private val apiDateTimeFormatter =
        DateTimeFormatter.ISO_OFFSET_DATE_TIME

    private fun formatDateTime(dateTime: ZonedDateTime): String =
        dateTime.format(displayDateTimeFormatter)

    private fun toApiTimestamp(dateTime: ZonedDateTime): String =
        dateTime.format(apiDateTimeFormatter)

    private fun parseApiTimestamp(value: String?): ZonedDateTime? {
        if (value.isNullOrBlank()) return null

        return try {
            OffsetDateTime.parse(value)
                .atZoneSameInstant(ZoneId.systemDefault())
        } catch (_: DateTimeParseException) {
            null
        }
    }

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


    private fun showEditDialog(
        type: String,
        existing: ActivityDto?
    ) {
        val dialogBinding =
            DialogEditActivityBinding.inflate(layoutInflater)

        val isRun = type == "run"

        dialogBinding.distanceLayout.visibility =
            if (isRun) View.VISIBLE else View.GONE

        // Current time rounded down to the nearest minute.
        val now = ZonedDateTime.now()
            .withSecond(0)
            .withNano(0)

        // Existing records use their saved timestamps.
        // Legacy records have null timestamps.
        var selectedStart: ZonedDateTime? =
            if (existing != null)
                parseApiTimestamp(existing.startAt)
            else
                now.minusHours(1)

        var selectedEnd: ZonedDateTime? =
            if (existing != null)
                parseApiTimestamp(existing.endAt)
            else
                now

        // Populate the distance field for existing runs.
        if (existing != null && isRun) {
            dialogBinding.distanceInput.setText(
                existing.distanceKm?.toString().orEmpty()
            )
        }

        fun updateDisplays() {
            dialogBinding.startInput.setText(
                selectedStart?.let(::formatDateTime).orEmpty()
            )

            dialogBinding.endInput.setText(
                selectedEnd?.let(::formatDateTime).orEmpty()
            )

            val start = selectedStart
            val end = selectedEnd

            val duration = if (start != null && end != null) {
                Duration.between(
                    start.toInstant(),
                    end.toInstant()
                ).toMinutes()
            } else {
                0L
            }

            dialogBinding.calculatedDurationText.text =
                getString(
                    R.string.calculated_duration,
                    if (duration in 1..1439) {
                        formatDuration(duration.toInt())
                    } else {
                        "—"
                    }
                )
        }

        updateDisplays()

        dialogBinding.startInput.setOnClickListener {
            showDateTimePicker(selectedStart ?: now) {
                selectedStart = it
                updateDisplays()
            }
        }

        dialogBinding.endInput.setOnClickListener {
            showDateTimePicker(selectedEnd ?: now) {
                selectedEnd = it
                updateDisplays()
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
            val saveButton =
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)

            saveButton.setOnClickListener {
                val start = selectedStart
                val end = selectedEnd

                if (start == null || end == null) {
                    toast(getString(R.string.activity_times_required))
                    return@setOnClickListener
                }

                val duration = Duration.between(
                    start.toInstant(),
                    end.toInstant()
                )

                if (duration.isNegative || duration.isZero) {
                    toast(getString(R.string.activity_end_after_start))
                    return@setOnClickListener
                }

                if (duration.toMinutes() !in 1..1439) {
                    toast(
                        if (isRun)
                            getString(R.string.invalid_exercise_duration)
                        else
                            getString(R.string.invalid_sleep_duration)
                    )
                    return@setOnClickListener
                }

                val distance = if (isRun) {
                    dialogBinding.distanceInput.text
                        ?.toString()
                        ?.trim()
                        ?.toDoubleOrNull()
                } else {
                    null
                }

                if (isRun && (
                            distance == null ||
                                    !distance.isFinite() ||
                                    distance <= 0.0 ||
                                    distance > 1000.0
                            )) {
                    dialogBinding.distanceInput.error =
                        "Enter a valid distance greater than 0 and at most 1000 km."
                    return@setOnClickListener
                }

                val body = UpsertActivityRequest(
                    type = type,
                    distanceKm = distance,
                    startAt = toApiTimestamp(start),
                    endAt = toApiTimestamp(end)
                )

                saveButton.isEnabled = false

                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        val bearer =
                            ApiClient.bearer(session.token!!)

                        val response = if (existing == null) {
                            ApiClient.service.createActivity(
                                bearer, body
                            )
                        } else {
                            ApiClient.service.updateActivity(
                                bearer, existing.id, body
                            )
                        }

                        when {
                            response.code() == 401 -> {
                                dialog.dismiss()
                                AccountActions.handleExpiredSession(
                                    this@HistoryFragment,
                                    session
                                )
                            }

                            response.isSuccessful -> {
                                dialog.dismiss()
                                toast(getString(R.string.activity_saved))
                                loadActivities()
                                (activity as? MainActivity)
                                    ?.refreshOverview()
                            }

                            else -> {
                                toast(
                                    extractActivityError(response)
                                )
                            }
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) {
                            throw e
                        }
                        toast(getString(R.string.save_activity_failed))
                    } finally {
                        if (dialog.isShowing) {
                            saveButton.isEnabled = true
                        }
                    }
                }
            }
        }

        dialog.show()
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

    private fun showDateTimePicker(
        initial: ZonedDateTime,
        onSelected: (ZonedDateTime) -> Unit
    ) {
        val context = requireContext()

        val datePicker = DatePickerDialog(
            context,
            { _, year, month, day ->

                val selectedDate = LocalDate.of(
                    year,
                    month + 1,
                    day
                )

                val timePicker = TimePickerDialog(
                    context,
                    { _, hour, minute ->

                        val localDateTime = LocalDateTime.of(
                            selectedDate,
                            java.time.LocalTime.of(hour, minute)
                        )

                        val zone = ZoneId.systemDefault()

                        // Resolve the selected wall-clock time in
                        // the device's timezone.
                        val selectedDateTime =
                            localDateTime.atZone(zone)

                        onSelected(selectedDateTime)
                    },
                    initial.hour,
                    initial.minute,
                    true
                )

                timePicker.show()
            },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth
        )

        datePicker.datePicker.maxDate =
            System.currentTimeMillis()

        datePicker.show()
    }

    private fun extractActivityError(
        response: Response<*>
    ): String {
        val raw = response.errorBody()?.string()

        if (raw.isNullOrBlank()) {
            return getString(R.string.save_activity_failed)
        }

        return try {
            val json = JSONObject(raw)

            json.optString("error")
                .ifBlank {
                    // ASP.NET Core automatic model validation
                    // may return ValidationProblemDetails.
                    val errors = json.optJSONObject("errors")

                    if (errors != null) {
                        val keys = errors.keys()
                        if (keys.hasNext()) {
                            val key = keys.next()
                            errors.optJSONArray(key)
                                ?.optString(0)
                                .orEmpty()
                        } else {
                            ""
                        }
                    } else {
                        ""
                    }
                }
                .ifBlank {
                    getString(R.string.save_activity_failed)
                }
        } catch (_: Exception) {
            getString(R.string.save_activity_failed)
        }
    }

    private fun setLoading(loading: Boolean) { binding.progress.visibility = if (loading) View.VISIBLE else View.GONE }
    private fun toast(msg: String) = Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
}
