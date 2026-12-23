package com.paceandreset.app.ui

import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.paceandreset.app.R
import com.paceandreset.app.data.SessionStore
import com.paceandreset.app.databinding.DialogEditFoodBinding
import com.paceandreset.app.databinding.FragmentFoodBinding
import com.paceandreset.app.net.ApiClient
import com.paceandreset.app.net.FoodDaySummaryDto
import com.paceandreset.app.net.FoodLogDto
import com.paceandreset.app.net.UpsertFoodLogRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import retrofit2.Response
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// Author: Quek Xin Xian (With Claude)
/**
 * Food tab: pick a day (default today, previous/next or calendar), see that
 * day's calorie and macro summary with a per-meal breakdown, and the entries
 * grouped by meal. + adds an entry; tapping an entry edits it, and the edit
 * dialog can delete it after a confirmation. The list and summary reload after
 * every create, edit or delete. Follows HistoryFragment's patterns for the
 * account menu, expired sessions and loading.
 */
class FoodFragment : Fragment() {

    private var _binding: FragmentFoodBinding? = null
    private val binding get() = _binding!!
    private lateinit var session: SessionStore
    private val adapter = FoodAdapter(onClick = { showEditDialog(it) })

    private var selectedDate: LocalDate = LocalDate.now()

    // The date that counted as "today" when the screen was last updated.
    private var currentDay: LocalDate = LocalDate.now()
    private var loadJob: Job? = null

    private val displayDateFormatter =
        DateTimeFormatter.ofPattern("EEE, dd MMM yyyy", Locale.ENGLISH)

    // Author: Quek Xin Xian (With Claude)
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentFoodBinding.inflate(inflater, container, false)
        return binding.root
    }

    // Author: Quek Xin Xian (With Claude)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        session = SessionStore(requireContext())
        savedInstanceState?.getString(KEY_DATE)?.let { selectedDate = LocalDate.parse(it) }
        savedInstanceState?.getString(KEY_CURRENT_DAY)?.let { currentDay = LocalDate.parse(it) }

        binding.foodList.layoutManager = LinearLayoutManager(requireContext())
        binding.foodList.adapter = adapter

        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_sign_out) { AccountActions.signOut(this, session); true }
            else false
        }

        binding.prevDayButton.setOnClickListener { changeDate(selectedDate.minusDays(1)) }
        binding.nextDayButton.setOnClickListener { changeDate(selectedDate.plusDays(1)) }
        binding.dateText.setOnClickListener { showDatePicker() }
        binding.addFab.setOnClickListener { showEditDialog(existing = null) }
        binding.calculatorLink.setOnClickListener {
            val url = getString(R.string.food_calculator_url)
            try{
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(requireContext(), R.string.food_no_browser, Toast.LENGTH_SHORT).show()
            }
        }

        binding.retryButton.setOnClickListener { loadDay() }

        followToday()
        updateDateHeader()
        loadDay()
    }

    // Author: Quek Xin Xian (With Claude)
    /** Catches the app being reopened on a later day than it was left. */
    override fun onResume() {
        super.onResume()
        if (followToday()) {
            updateDateHeader()
            loadDay()
        }
    }

    // Author: Quek Xin Xian (With Claude)
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_DATE, selectedDate.toString())
        outState.putString(KEY_CURRENT_DAY, currentDay.toString())
    }

    // Author: Quek Xin Xian (With Claude)
    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    // Author: Quek Xin Xian (With Claude)
    /**
     * If midnight has passed, moves a screen that was showing "today" to the new
     * day, so new entries are not saved to yesterday. A past day the user picked
     * stays selected. Returns true when the day has changed.
     */
    private fun followToday(): Boolean {
        val today = LocalDate.now()
        if (today == currentDay) return false
        if (selectedDate == currentDay) selectedDate = today
        currentDay = today
        return true
    }

    // Author: Quek Xin Xian (With Claude)
    /** Public so Overview's food card can open this tab on today. */
    fun showToday() {
        if (_binding != null) changeDate(LocalDate.now())
    }

    // Author: Quek Xin Xian (With Claude)
    /** Moves to another day (never past today) and reloads. */
    private fun changeDate(date: LocalDate) {
        val today = LocalDate.now()
        selectedDate = if (date.isAfter(today)) today else date
        currentDay = today
        updateDateHeader()
        loadDay()
    }

    // Author: Quek Xin Xian (With Claude)
    /** "Today", "Yesterday" or the full date; next is disabled on today. */
    private fun updateDateHeader() {
        val today = LocalDate.now()
        binding.dateText.text = when (selectedDate) {
            today -> getString(R.string.food_today)
            today.minusDays(1) -> getString(R.string.food_yesterday)
            else -> selectedDate.format(displayDateFormatter)
        }
        // Screen readers hear the selected date as well as what tapping does.
        binding.dateText.contentDescription =
            getString(R.string.food_pick_date_desc_fmt, binding.dateText.text)
        val canGoForward = selectedDate.isBefore(today)
        binding.nextDayButton.isEnabled = canGoForward
        binding.nextDayButton.alpha = if (canGoForward) 1f else 0.3f
    }

    // Author: Quek Xin Xian (With Claude)
    /** Calendar picker for jumping to a day; future dates are blocked. */
    private fun showDatePicker() {
        val picker = DatePickerDialog(
            requireContext(),
            { _, year, month, day -> changeDate(LocalDate.of(year, month + 1, day)) },
            selectedDate.year,
            selectedDate.monthValue - 1,
            selectedDate.dayOfMonth
        )
        picker.datePicker.maxDate = System.currentTimeMillis()
        picker.show()
    }

    // Author: Quek Xin Xian (With Claude)
    /**
     * Loads the selected day's entries and summary together. A newer load
     * cancels an older one so quick prev/next taps never show a stale day.
     */
    private fun loadDay() {
        loadJob?.cancel()
        val date = selectedDate.toString()
        val bearer = ApiClient.bearer(session.token!!)
        binding.errorView.visibility = View.GONE
        setLoading(true)
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val (entries, summary) = coroutineScope {
                    val e = async { ApiClient.service.listFood(bearer, date = date) }
                    val s = async { ApiClient.service.getFoodSummary(bearer, date) }
                    e.await() to s.await()
                }
                when {
                    entries.code() == 401 || summary.code() == 401 ->
                        AccountActions.handleExpiredSession(this@FoodFragment, session)
                    entries.isSuccessful && summary.isSuccessful && summary.body() != null ->
                        showDay(summary.body()!!, entries.body().orEmpty())
                    else -> showLoadError()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showLoadError()
            } finally {
                // A cancelled load was replaced by a newer one that owns the spinner.
                if (isActive) setLoading(false)
            }
        }
    }

    // Author: Quek Xin Xian (With Claude)
    /** Shows a loaded day. */
    private fun showDay(summary: FoodDaySummaryDto, entries: List<FoodLogDto>) {
        adapter.submit(summary, entries)
        binding.foodList.visibility = View.VISIBLE
    }

    // Author: Quek Xin Xian (With Claude)
    /**
     * Replaces the list with a message and a retry button. Hiding the list also
     * avoids showing the previous day's entries under the new date.
     */
    private fun showLoadError() {
        val b = _binding ?: return
        b.foodList.visibility = View.GONE
        b.errorView.visibility = View.VISIBLE
    }

    // Author: Quek Xin Xian (With Claude)
    /**
     * Shared add/edit dialog. New entries are logged on the selected day; edits
     * keep the entry's own date. Save validates on the client first and only
     * closes the dialog once the API accepts it, so a server error can be fixed
     * in place. Edit mode adds a Delete button that asks for confirmation.
     */
    private fun showEditDialog(existing: FoodLogDto?) {
        val d = DialogEditFoodBinding.inflate(layoutInflater)

        val initialMeal = existing?.mealType ?: MealLabels.suggestFor(LocalTime.now())
        d.mealGroup.check(MealLabels.chipId(initialMeal))

        if (existing != null) {
            d.nameInput.setText(existing.foodName)
            d.servingInput.setText(existing.serving.orEmpty())
            d.caloriesInput.setText(existing.calories.toString())
            existing.proteinG?.let { d.proteinInput.setText(formatGrams(it)) }
            existing.carbsG?.let { d.carbsInput.setText(formatGrams(it)) }
            existing.fatG?.let { d.fatInput.setText(formatGrams(it)) }
        }

        val builder = AlertDialog.Builder(requireContext())
            .setTitle(if (existing == null) R.string.food_add else R.string.food_edit)
            .setView(d.root)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
        if (existing != null) builder.setNeutralButton(R.string.delete, null)
        val dialog = builder.create()

        dialog.setOnShowListener {
            val saveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            saveButton.setOnClickListener {
                val body = buildRequest(d, existing?.date ?: selectedDate.toString())
                    ?: return@setOnClickListener
                saveButton.isEnabled = false
                submitFood(existing?.id, body) { ok ->
                    if (ok) dialog.dismiss() else saveButton.isEnabled = true
                }
            }
            if (existing != null) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).apply {
                    setTextColor(requireContext().getColor(R.color.danger))
                    setOnClickListener { confirmDelete(existing) { dialog.dismiss() } }
                }
            }
        }
        dialog.show()
    }

    // Author: Quek Xin Xian (With Claude)
    /**
     * Reads and validates the dialog using the API's limits, showing an error
     * on each bad field. Returns null when anything is invalid.
     */
    private fun buildRequest(d: DialogEditFoodBinding, date: String): UpsertFoodLogRequest? {
        listOf(d.nameLayout, d.servingLayout, d.caloriesLayout, d.proteinLayout, d.carbsLayout, d.fatLayout)
            .forEach { it.error = null }
        var valid = true

        val name = d.nameInput.text?.toString()?.trim().orEmpty()
        when {
            name.isEmpty() -> { d.nameLayout.error = getString(R.string.food_error_name_required); valid = false }
            name.length > MAX_NAME -> { d.nameLayout.error = getString(R.string.food_error_name_too_long); valid = false }
        }

        val serving = d.servingInput.text?.toString()?.trim().orEmpty()
        if (serving.length > MAX_SERVING) {
            d.servingLayout.error = getString(R.string.food_error_serving_too_long); valid = false
        }

        val calories = d.caloriesInput.text?.toString()?.trim()?.toIntOrNull()
        if (calories == null || calories !in 0..MAX_CALORIES) {
            d.caloriesLayout.error = getString(R.string.food_error_calories); valid = false
        }

        val protein = readGrams(d.proteinInput, d.proteinLayout)
        val carbs = readGrams(d.carbsInput, d.carbsLayout)
        val fat = readGrams(d.fatInput, d.fatLayout)
        if (protein == INVALID || carbs == INVALID || fat == INVALID) valid = false

        if (!valid) return null
        return UpsertFoodLogRequest(
            date = date,
            mealType = MealLabels.codeForChip(d.mealGroup.checkedChipId),
            foodName = name,
            serving = serving.ifEmpty { null },
            calories = calories!!,
            proteinG = protein,
            carbsG = carbs,
            fatG = fat
        )
    }

    // Author: Quek Xin Xian (With Claude)
    /** Optional grams field: blank -> null, 0–1000 -> value, otherwise INVALID with an error shown. */
    private fun readGrams(input: TextInputEditText, layout: TextInputLayout): Double? {
        val raw = input.text?.toString()?.trim()?.replace(',', '.').orEmpty()
        if (raw.isEmpty()) return null
        val value = raw.toDoubleOrNull()
        if (value == null || value < 0.0 || value > MAX_GRAMS) {
            layout.error = getString(R.string.food_error_grams)
            return INVALID
        }
        return value
    }

    // Author: Quek Xin Xian (With Claude)
    /** Creates or updates an entry, then reloads the day. onDone(true) on success. */
    private fun submitFood(existingId: Long?, body: UpsertFoodLogRequest, onDone: (Boolean) -> Unit) {
        val bearer = ApiClient.bearer(session.token!!)
        setLoading(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = if (existingId == null) {
                    ApiClient.service.createFood(bearer, body)
                } else {
                    ApiClient.service.updateFood(bearer, existingId, body)
                }
                when {
                    response.code() == 401 -> {
                        onDone(true)
                        AccountActions.handleExpiredSession(this@FoodFragment, session)
                    }
                    response.isSuccessful -> {
                        onDone(true)
                        toast(getString(R.string.food_saved))
                        // Jump to the entry's day so the user sees what they saved.
                        changeDate(LocalDate.parse(body.date))
                        (activity as? MainActivity)?.refreshOverview()
                    }
                    else -> {
                        setLoading(false)
                        onDone(false)
                        val detail = apiErrorMessage(response)
                        toast(
                            if (detail != null) getString(R.string.food_save_failed_fmt, detail)
                            else getString(R.string.food_save_failed)
                        )
                    }
                }
            } catch (e: Exception) {
                setLoading(false)
                onDone(false)
                toast(getString(R.string.food_save_failed))
            }
        }
    }

    // Author: Quek Xin Xian (With Claude)
    /** Delete confirmation, as on History. onDeleted closes the edit dialog. */
    private fun confirmDelete(item: FoodLogDto, onDeleted: () -> Unit) {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.food_delete_title)
            .setMessage(R.string.delete_message)
            .setPositiveButton(R.string.delete) { _, _ -> onDeleted(); deleteFood(item.id) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // Author: Quek Xin Xian (With Claude)
    /** Deletes an entry, then reloads the day. */
    private fun deleteFood(id: Long) {
        setLoading(true)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = ApiClient.service.deleteFood(ApiClient.bearer(session.token!!), id)
                when {
                    response.code() == 401 -> AccountActions.handleExpiredSession(this@FoodFragment, session)
                    response.isSuccessful -> {
                        toast(getString(R.string.food_deleted))
                        loadDay()
                        (activity as? MainActivity)?.refreshOverview()
                    }
                    else -> { setLoading(false); toast(getString(R.string.delete_failed)) }
                }
            } catch (e: Exception) {
                setLoading(false); toast(getString(R.string.delete_failed))
            }
        }
    }

    // Author: Quek Xin Xian (With Claude)
    /**
     * Pulls a readable message out of a 400 body: either {"error": "..."} or
     * ASP.NET validation {"errors": {"Field": ["..."]}}. Null if there is none.
     */
    private fun apiErrorMessage(response: Response<*>): String? = try {
        val raw = response.errorBody()?.string()
        if (raw.isNullOrBlank()) null else {
            val json = JSONObject(raw)
            json.optString("error").takeIf { it.isNotBlank() }
                ?: json.optJSONObject("errors")?.let { errors ->
                    errors.keys().asSequence()
                        .mapNotNull { key -> errors.optJSONArray(key)?.optString(0) }
                        .firstOrNull { it.isNotBlank() }
                }
        }
    } catch (_: Exception) {
        null
    }

    // Author: Quek Xin Xian (With Claude)
    /** 12.0 -> "12", 12.5 -> "12.5" for prefilling the edit dialog. */
    private fun formatGrams(value: Double): String =
        if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

    private fun setLoading(loading: Boolean) {
        _binding?.progress?.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun toast(msg: String) {
        context?.let { Toast.makeText(it, msg, Toast.LENGTH_LONG).show() }
    }

    private companion object {
        const val KEY_DATE = "food_selected_date"
        const val KEY_CURRENT_DAY = "food_current_day"
        const val MAX_NAME = 200
        const val MAX_SERVING = 100
        const val MAX_CALORIES = 10_000
        const val MAX_GRAMS = 1000.0
        // Sentinel for an invalid grams field (real values are 0–1000).
        const val INVALID = -1.0
    }
}
