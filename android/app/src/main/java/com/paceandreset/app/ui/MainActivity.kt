// Author: Quek Xin Xian

package com.paceandreset.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.paceandreset.app.R
import com.paceandreset.app.data.SessionStore
import com.paceandreset.app.databinding.ActivityMainBinding

/**
 * Single host for the four persistent bottom tabs: Overview, History, Food, and
 * Assistant. Each tab is a fragment that reuses the existing screen logic.
 * Switching tabs keeps each fragment instance so state (filters, typed question)
 * is preserved. Overview refreshes itself in onResume so it reflects record
 * changes made on the History tab.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var session: SessionStore

    // After a rotation or process restart, Android restores the old fragments
    // itself. Reuse those by tag; only create a fragment when none was restored.
    private val overview by lazy {
        supportFragmentManager.findFragmentByTag(TAG_OVERVIEW) as? OverviewFragment ?: OverviewFragment()
    }
    private val history by lazy {
        supportFragmentManager.findFragmentByTag(TAG_HISTORY) as? HistoryFragment ?: HistoryFragment()
    }
    private val food by lazy {
        supportFragmentManager.findFragmentByTag(TAG_FOOD) as? FoodFragment ?: FoodFragment()
    }
    private val assistant by lazy {
        supportFragmentManager.findFragmentByTag(TAG_ASSISTANT) as? AssistantFragment ?: AssistantFragment()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = SessionStore(this)

        if (!session.isSignedIn()) {
            goToLogin()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (savedInstanceState == null) {
            // Add all four once; show Overview first.
            supportFragmentManager.beginTransaction()
                .add(R.id.fragmentContainer, assistant, TAG_ASSISTANT).hide(assistant)
                .add(R.id.fragmentContainer, food, TAG_FOOD).hide(food)
                .add(R.id.fragmentContainer, history, TAG_HISTORY).hide(history)
                .add(R.id.fragmentContainer, overview, TAG_OVERVIEW)
                .commit()
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            val target = when (item.itemId) {
                R.id.tab_overview -> overview
                R.id.tab_history -> history
                R.id.tab_food -> food
                R.id.tab_assistant -> assistant
                else -> return@setOnItemSelectedListener false
            }
            show(target)
            true
        }
    }

    private fun show(target: Fragment) {
        val tx = supportFragmentManager.beginTransaction()
        for (f in listOf(overview, history, food, assistant)) {
            if (f === target) tx.show(f) else tx.hide(f)
        }
        tx.commit()
    }

    /** Called by History and Food after a create/edit/delete so Overview is fresh. */
    fun refreshOverview() = overview.reload()

    /** Lets Overview's "Log activity" button jump to the History tab + add flow. */
    fun openLogActivity() {
        binding.bottomNav.selectedItemId = R.id.tab_history
        history.openAddFlow()
    }

    // Author: Quek Xin Xian (With Claude)
    /** Lets Overview's food card open the Food tab on today. */
    fun openFoodToday() {
        binding.bottomNav.selectedItemId = R.id.tab_food
        food.showToday()
    }

    private fun goToLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    companion object {
        private const val TAG_OVERVIEW = "overview"
        private const val TAG_HISTORY = "history"
        private const val TAG_FOOD = "food"
        private const val TAG_ASSISTANT = "assistant"
    }
}
