package com.paceandreset.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.paceandreset.app.R
import com.paceandreset.app.data.SessionStore
import com.paceandreset.app.databinding.ActivityHistoryBinding
import com.paceandreset.app.databinding.DialogEditActivityBinding
import com.paceandreset.app.net.ActivityDto
import com.paceandreset.app.net.ApiClient
import com.paceandreset.app.net.UpsertActivityRequest
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * History for both runs and sleep. Supports:
 *  - All / Runs / Sleep filter chips (filter is applied server-side via ?type=)
 *  - Add (choose run or sleep) using a shared dialog
 *  - Tap a row to edit or delete (delete asks for confirmation)
 *
 * All calls carry the stored bearer token and are scoped to the signed-in user
 * on the server. A 401 clears the token and returns to sign in.
 */
class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryBinding
    private lateinit var session: SessionStore
    private val adapter = ActivityAdapter(onClick = ::showRowActions)

    // null = all; otherwise "run" or "sleep".
    private var currentFilter: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = SessionStore(this)

        if (!session.isSignedIn()) {
            goToLogin()
            return
        }

        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.activityList.layoutManager = LinearLayoutManager(this)
        binding.activityList.adapter = adapter

        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_assistant -> {
                    startActivity(Intent(this, AssistantActivity::class.java)); true
                }
                R.id.action_sign_out -> { signOut(); true }
                else -> false
            }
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

    private fun loadActivities() {
        setLoading(true)
        lifecycleScope.launch {
            try {
                val response = ApiClient.service.listActivities(
                    ApiClient.bearer(session.token!!), currentFilter
                )
                when {
                    response.code() == 401 -> handleExpiredSession()
                    response.isSuccessful -> {
                        val items = response.body().orEmpty()
                        adapter.submit(items)
                        binding.emptyView.visibility =
                            if (items.isEmpty()) View.VISIBLE else View.GONE
                    }
                    else -> toast(getString(R.string.load_activities_failed))
                }
            } catch (e: Exception) {
                toast(getString(R.string.load_activities_failed) + "\n" + (e.message ?: ""))
            } finally {
                setLoading(false)
            }
        }
    }

    // ---- Add ----

    private fun showAddTypePicker() {
        val options = arrayOf(getString(R.string.add_run), getString(R.string.add_sleep))
        AlertDialog.Builder(this)
            .setTitle(R.string.add_title)
            .setItems(options) { _, which ->
                val type = if (which == 0) "run" else "sleep"
                showEditDialog(type = type, existing = null)
            }
            .show()
    }

    // ---- Shared create/edit dialog ----

    private fun showEditDialog(type: String, existing: ActivityDto?) {
        val dialogBinding = DialogEditActivityBinding.inflate(layoutInflater)
        val isRun = type == "run"

        // Distance only applies to runs.
        dialogBinding.distanceLayout.visibility = if (isRun) View.VISIBLE else View.GONE

        if (existing != null) {
            dialogBinding.dateInput.setText(existing.date)
            dialogBinding.durationInput.setText(existing.durationMin.toString())
            if (isRun) dialogBinding.distanceInput.setText(
                (existing.distanceKm ?: 0.0).toString()
            )
        } else {
            dialogBinding.dateInput.setText(LocalDate.now().toString())
        }

        val titleRes = when {
            existing != null && isRun -> R.string.edit_run_title
            existing != null -> R.string.edit_sleep_title
            isRun -> R.string.save_run_title
            else -> R.string.save_sleep_title
        }

        AlertDialog.Builder(this)
            .setTitle(titleRes)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.save) { _, _ ->
                submitActivity(type, existing?.id, dialogBinding)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun submitActivity(type: String, existingId: Long?, dialogBinding: DialogEditActivityBinding) {
        val isRun = type == "run"
        val date = dialogBinding.dateInput.text?.toString()?.trim().orEmpty()
        val duration = dialogBinding.durationInput.text?.toString()?.trim()?.toIntOrNull()
        val distance = if (isRun) {
            dialogBinding.distanceInput.text?.toString()?.trim()?.toDoubleOrNull()
        } else null

        val valid = isValidDate(date) &&
            duration != null && duration > 0 &&
            (!isRun || (distance != null && distance > 0.0))
        if (!valid) {
            toast(getString(if (isRun) R.string.invalid_run_input else R.string.invalid_sleep_input))
            return
        }

        val body = UpsertActivityRequest(
            type = type,
            date = date,
            distanceKm = if (isRun) distance else null,
            durationMin = duration!!
        )

        setLoading(true)
        lifecycleScope.launch {
            try {
                val response = if (existingId == null) {
                    ApiClient.service.createActivity(ApiClient.bearer(session.token!!), body)
                } else {
                    ApiClient.service.updateActivity(ApiClient.bearer(session.token!!), existingId, body)
                }
                when {
                    response.code() == 401 -> handleExpiredSession()
                    response.isSuccessful -> {
                        toast(getString(R.string.activity_saved))
                        loadActivities()
                    }
                    else -> { setLoading(false); toast(getString(R.string.save_activity_failed)) }
                }
            } catch (e: Exception) {
                setLoading(false)
                toast(getString(R.string.save_activity_failed) + "\n" + (e.message ?: ""))
            }
        }
    }

    // ---- Row actions: edit or delete ----

    private fun showRowActions(item: ActivityDto) {
        val options = arrayOf(getString(R.string.edit), getString(R.string.delete))
        AlertDialog.Builder(this)
            .setItems(options) { _, which ->
                if (which == 0) showEditDialog(item.type, item)
                else confirmDelete(item)
            }
            .show()
    }

    private fun confirmDelete(item: ActivityDto) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_title)
            .setMessage(R.string.delete_message)
            .setPositiveButton(R.string.delete) { _, _ -> deleteActivity(item.id) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun deleteActivity(id: Long) {
        setLoading(true)
        lifecycleScope.launch {
            try {
                val response = ApiClient.service.deleteActivity(ApiClient.bearer(session.token!!), id)
                when {
                    response.code() == 401 -> handleExpiredSession()
                    response.isSuccessful -> {
                        toast(getString(R.string.activity_deleted))
                        loadActivities()
                    }
                    else -> { setLoading(false); toast(getString(R.string.delete_failed)) }
                }
            } catch (e: Exception) {
                setLoading(false)
                toast(getString(R.string.delete_failed) + "\n" + (e.message ?: ""))
            }
        }
    }

    // ---- Session / nav ----

    private fun signOut() {
        lifecycleScope.launch {
            try {
                session.token?.let { ApiClient.service.logout(ApiClient.bearer(it)) }
            } catch (_: Exception) { /* offline logout still clears locally */ }
            session.clear()
            goToLogin()
        }
    }

    private fun handleExpiredSession() {
        session.clear()
        toast(getString(R.string.login_failed))
        goToLogin()
    }

    private fun isValidDate(value: String): Boolean = try {
        LocalDate.parse(value); true
    } catch (_: Exception) { false }

    private fun setLoading(loading: Boolean) {
        binding.progress.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun goToLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }
}
