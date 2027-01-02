// Author: Quek Xin Xian

package com.paceandreset.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.paceandreset.app.R
import com.paceandreset.app.data.SessionStore
import com.paceandreset.app.databinding.DialogGoalBinding
import com.paceandreset.app.databinding.FragmentOverviewBinding
import com.paceandreset.app.net.ActivityDto
import com.paceandreset.app.net.ApiClient
import com.paceandreset.app.net.FoodDaySummaryDto
import com.paceandreset.app.net.UpdateGoalRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import retrofit2.Response
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Overview tab. Computes this-week stats from the user's own records:
 *  - distance this week (sum of run km, Mon–Sun of the current week)
 *  - run count this week
 *  - average sleep this week (over logged sleep entries only; "No sleep logged"
 *    when there are none)
 *  - latest entry (most recent record of any type, all-time)
 *  - current goal (+ optional race date)
 *  - calories logged today (from the food log)
 *
 * reload() re-fetches and recomputes; the host calls it after create/edit/delete,
 * and onResume() covers tab switches.
 */
class OverviewFragment : Fragment() {

    private var _binding: FragmentOverviewBinding? = null
    private val binding get() = _binding!!
    private lateinit var session: SessionStore

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentOverviewBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        session = SessionStore(requireContext())

        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_sign_out) { AccountActions.signOut(this, session); true } else false
        }

        // Log activity -> switch to History tab and open the add flow there.
        binding.logActivityButton.setOnClickListener {
            (activity as? MainActivity)?.openLogActivity()
        }

        binding.editGoalButton.setOnClickListener { showGoalDialog() }

        // Food today -> open the Food tab on today.
        binding.foodTodayCard.setOnClickListener {
            (activity as? MainActivity)?.openFoodToday()
        }

        // Analyse My Sleep: open the results sheet, which runs the local agent.
        binding.analyseSleepButton.setOnClickListener {
            SleepAnalysisSheet().show(parentFragmentManager, SleepAnalysisSheet.TAG)
        }

        reload()
    }

    override fun onResume() {
        super.onResume()
        // Refresh when returning to this tab (e.g. after logging on History).
        if (_binding != null) reload()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    fun reload() {
        if (_binding == null) return
        binding.progress.visibility = View.VISIBLE
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val bearer = ApiClient.bearer(session.token!!)
                val actResp = ApiClient.service.listActivities(bearer, null)
                val goalResp = ApiClient.service.getGoal(bearer)
                val foodResp = fetchFoodToday(bearer)

                if (actResp.code() == 401 || goalResp.code() == 401 || foodResp?.code() == 401) {
                    AccountActions.handleExpiredSession(this@OverviewFragment, session)
                    return@launch
                }
                renderFoodToday(foodResp?.takeIf { it.isSuccessful }?.body())
                if (!actResp.isSuccessful || !goalResp.isSuccessful) {
                    toast(getString(R.string.overview_load_failed)); return@launch
                }

                val items = actResp.body().orEmpty()
                renderStats(items)
                renderGoal(goalResp.body()?.goalType ?: "general", goalResp.body()?.raceDate)
            } catch (e: Exception) {
                toast(getString(R.string.overview_load_failed))
            } finally {
                if (_binding != null) binding.progress.visibility = View.GONE
            }
        }
    }

    private fun renderStats(items: List<ActivityDto>) {
        val today = LocalDate.now()
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekEnd = weekStart.plusDays(6)

        fun inThisWeek(dateStr: String): Boolean = try {
            val d = LocalDate.parse(dateStr)
            !d.isBefore(weekStart) && !d.isAfter(weekEnd)
        } catch (_: Exception) { false }

        val runsThisWeek = items.filter { it.isRun && inThisWeek(it.date) }
        val sleepThisWeek = items.filter { it.isSleep && inThisWeek(it.date) }

        val distanceKm = runsThisWeek.sumOf { it.distanceKm ?: 0.0 }
        val runCount = runsThisWeek.size
        val runsLabel = resources.getQuantityString(R.plurals.run_count, runCount, runCount)
        binding.distanceValue.text = getString(R.string.distance_value_fmt, distanceKm)
        binding.runCountValue.text = runsLabel

        // "At a glance" running line mirrors the week totals in one row.
        binding.glanceRunning.text =
            getString(R.string.distance_value_fmt, distanceKm) + " · " + runsLabel

        // Average only over logged sleep entries this week.
        if (sleepThisWeek.isEmpty()) {
            binding.avgSleepValue.text = getString(R.string.no_sleep_logged)
            binding.glanceSleep.text = getString(R.string.no_sleep_logged)
        } else {
            val avgMin = sleepThisWeek.sumOf { it.durationMin } / sleepThisWeek.size
            binding.avgSleepValue.text = getString(R.string.sleep_duration_fmt, avgMin / 60, avgMin % 60)
            binding.glanceSleep.text = getString(R.string.glance_sleep_fmt, avgMin / 60, avgMin % 60)
        }

        // Latest entry across all time (list is newest-first from the API).
        val latest = items.firstOrNull()
        binding.latestValue.text = when {
            latest == null -> getString(R.string.no_entries)
            latest.isRun -> getString(R.string.latest_run_fmt, latest.distanceKm ?: 0.0, latest.date)
            else -> getString(
                R.string.latest_sleep_fmt,
                latest.durationMin / 60, latest.durationMin % 60, latest.date
            )
        }
    }

    // Author: Quek Xin Xian (With Claude)
    /**
     * Today's food totals, or null if the request failed. Handled separately so a
     * food log problem never hides the running, sleep and goal stats.
     */
    private suspend fun fetchFoodToday(bearer: String): Response<FoodDaySummaryDto>? = try {
        ApiClient.service.getFoodSummary(bearer, LocalDate.now().toString())
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    // Author: Quek Xin Xian (With Claude)
    /** Shows today's calories and item count, or why there are none to show. */
    private fun renderFoodToday(summary: FoodDaySummaryDto?) {
        val items = summary?.meals.orEmpty().sumOf { it.entryCount }
        binding.foodTodayValue.text = when {
            summary == null -> getString(R.string.food_today_unavailable)
            items == 0 -> getString(R.string.food_today_none)
            else -> getString(R.string.food_kcal_fmt, summary.totalCalories)
        }
        binding.foodTodayDetail.text =
            if (items == 0) getString(R.string.food_today_open)
            else resources.getQuantityString(R.plurals.food_item_count, items, items)
    }

    private fun renderGoal(goalType: String, raceDate: String?) {
        binding.goalValue.text = getString(GoalLabels.labelRes(goalType))
        binding.goalRaceDate.text = if (raceDate.isNullOrBlank()) {
            getString(R.string.goal_no_race_date)
        } else {
            getString(R.string.goal_race_date_fmt, raceDate)
        }
    }

    private fun showGoalDialog() {
        val dialogBinding = DialogGoalBinding.inflate(layoutInflater)

        // Preselect the current goal + race date.
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val goal = ApiClient.service.getGoal(ApiClient.bearer(session.token!!)).body()
                val checkedId = when (goal?.goalType) {
                    "5k" -> R.id.goal5k
                    "10k" -> R.id.goal10k
                    "half" -> R.id.goalHalf
                    "full" -> R.id.goalFull
                    else -> R.id.goalGeneral
                }
                dialogBinding.goalGroup.check(checkedId)
                if (!goal?.raceDate.isNullOrBlank()) dialogBinding.raceDateInput.setText(goal?.raceDate)
            } catch (_: Exception) {
                dialogBinding.goalGroup.check(R.id.goalGeneral)
            }
        }

        dialogBinding.clearDateButton.setOnClickListener { dialogBinding.raceDateInput.text?.clear() }

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.goal_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.save) { _, _ -> saveGoal(dialogBinding) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun saveGoal(dialogBinding: DialogGoalBinding) {
        val goalType = when (dialogBinding.goalGroup.checkedRadioButtonId) {
            R.id.goal5k -> "5k"
            R.id.goal10k -> "10k"
            R.id.goalHalf -> "half"
            R.id.goalFull -> "full"
            else -> "general"
        }
        val raceDateRaw = dialogBinding.raceDateInput.text?.toString()?.trim().orEmpty()
        val raceDate = raceDateRaw.ifBlank { null }
        // Reject an obviously invalid date rather than sending it.
        if (raceDate != null && !isValidDate(raceDate)) {
            toast(getString(R.string.goal_save_failed)); return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val resp = ApiClient.service.updateGoal(
                    ApiClient.bearer(session.token!!), UpdateGoalRequest(goalType, raceDate)
                )
                when {
                    resp.code() == 401 -> AccountActions.handleExpiredSession(this@OverviewFragment, session)
                    resp.isSuccessful -> {
                        toast(getString(R.string.goal_saved))
                        renderGoal(resp.body()?.goalType ?: goalType, resp.body()?.raceDate)
                    }
                    else -> toast(getString(R.string.goal_save_failed))
                }
            } catch (e: Exception) {
                toast(getString(R.string.goal_save_failed))
            }
        }
    }

    private fun isValidDate(value: String): Boolean = try { LocalDate.parse(value); true } catch (_: Exception) { false }
    private fun toast(msg: String) = Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
}
