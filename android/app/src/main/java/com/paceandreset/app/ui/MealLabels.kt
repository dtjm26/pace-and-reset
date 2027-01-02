// Author: Quek Xin Xian

package com.paceandreset.app.ui

import com.paceandreset.app.R
import java.time.LocalTime

// Author: Quek Xin Xian (With Claude)
/** Maps food-log mealType codes to display strings and dialog chips, in day order. */
object MealLabels {

    /** API codes in the order meals are shown (matches the summary's ordering). */
    val codes = listOf("breakfast", "lunch", "dinner", "snack")

    // Author: Quek Xin Xian (With Claude)
    /** code -> string resource id. */
    fun labelRes(code: String): Int = when (code) {
        "breakfast" -> R.string.meal_breakfast
        "lunch" -> R.string.meal_lunch
        "dinner" -> R.string.meal_dinner
        else -> R.string.meal_snack
    }

    // Author: Quek Xin Xian (With Claude)
    /** code -> chip id in dialog_edit_food.xml. */
    fun chipId(code: String): Int = when (code) {
        "breakfast" -> R.id.chipBreakfast
        "lunch" -> R.id.chipLunch
        "dinner" -> R.id.chipDinner
        else -> R.id.chipSnack
    }

    // Author: Quek Xin Xian (With Claude)
    /** chip id -> code. */
    fun codeForChip(chipId: Int): String = when (chipId) {
        R.id.chipBreakfast -> "breakfast"
        R.id.chipLunch -> "lunch"
        R.id.chipDinner -> "dinner"
        else -> "snack"
    }

    // Author: Quek Xin Xian (With Claude)
    /** Sensible default meal for a new entry based on the time of day. */
    fun suggestFor(time: LocalTime): String = when (time.hour) {
        in 4..10 -> "breakfast"
        in 11..14 -> "lunch"
        in 17..21 -> "dinner"
        else -> "snack"
    }
}
