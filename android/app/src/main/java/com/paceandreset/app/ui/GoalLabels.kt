// Koh Xiu Ming

package com.paceandreset.app.ui

import com.paceandreset.app.R

/** Maps goal_type codes to their display string resources, both directions. */
object GoalLabels {

    // code -> string resource id
    fun labelRes(code: String): Int = when (code) {
        "5k" -> R.string.goal_5k
        "10k" -> R.string.goal_10k
        "half" -> R.string.goal_half
        "full" -> R.string.goal_full
        else -> R.string.goal_general
    }

    val codes = listOf("general", "5k", "10k", "half", "full")
}
