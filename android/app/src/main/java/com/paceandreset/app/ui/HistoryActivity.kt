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
import com.paceandreset.app.databinding.DialogAddRunBinding
import com.paceandreset.app.net.ApiClient
import com.paceandreset.app.net.CreateRunRequest
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Shows the signed-in user's runs in a RecyclerView and lets them save a new run
 * via a dialog. All calls carry the stored bearer token. A 401 means the session
 * expired or was revoked, so the user is sent back to sign in.
 */
class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryBinding
    private lateinit var session: SessionStore
    private val adapter = RunAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = SessionStore(this)

        if (!session.isSignedIn()) {
            goToLogin()
            return
        }

        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.runsList.layoutManager = LinearLayoutManager(this)
        binding.runsList.adapter = adapter

        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_sign_out) {
                signOut(); true
            } else false
        }

        binding.addRunFab.setOnClickListener { showAddRunDialog() }

        loadRuns()
    }

    private fun loadRuns() {
        setLoading(true)
        lifecycleScope.launch {
            try {
                val response = ApiClient.service.listRuns(ApiClient.bearer(session.token!!))
                when {
                    response.code() == 401 -> handleExpiredSession()
                    response.isSuccessful -> {
                        val runs = response.body().orEmpty()
                        adapter.submit(runs)
                        binding.emptyView.visibility =
                            if (runs.isEmpty()) View.VISIBLE else View.GONE
                    }
                    else -> toast(getString(R.string.load_runs_failed))
                }
            } catch (e: Exception) {
                toast(getString(R.string.load_runs_failed) + "\n" + (e.message ?: ""))
            } finally {
                setLoading(false)
            }
        }
    }

    private fun showAddRunDialog() {
        val dialogBinding = DialogAddRunBinding.inflate(layoutInflater)
        dialogBinding.dateInput.setText(LocalDate.now().toString()) // prefill today, YYYY-MM-DD

        AlertDialog.Builder(this)
            .setTitle(R.string.save_run_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.save) { _, _ -> saveRun(dialogBinding) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun saveRun(dialogBinding: DialogAddRunBinding) {
        val date = dialogBinding.dateInput.text?.toString()?.trim().orEmpty()
        val distance = dialogBinding.distanceInput.text?.toString()?.trim()?.toDoubleOrNull()
        val duration = dialogBinding.durationInput.text?.toString()?.trim()?.toIntOrNull()

        if (!isValidDate(date) || distance == null || distance <= 0.0 || duration == null || duration <= 0) {
            toast(getString(R.string.invalid_input))
            return
        }

        setLoading(true)
        lifecycleScope.launch {
            try {
                val response = ApiClient.service.createRun(
                    ApiClient.bearer(session.token!!),
                    CreateRunRequest(date = date, distanceKm = distance, durationMin = duration)
                )
                when {
                    response.code() == 401 -> handleExpiredSession()
                    response.isSuccessful -> {
                        toast(getString(R.string.run_saved))
                        loadRuns()
                    }
                    else -> { setLoading(false); toast(getString(R.string.save_run_failed)) }
                }
            } catch (e: Exception) {
                setLoading(false)
                toast(getString(R.string.save_run_failed) + "\n" + (e.message ?: ""))
            }
        }
    }

    private fun signOut() {
        lifecycleScope.launch {
            // Best-effort server-side revoke; the local token is cleared regardless.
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
