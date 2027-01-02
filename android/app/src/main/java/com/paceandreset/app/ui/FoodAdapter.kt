//Author: Quek Xin Xian

package com.paceandreset.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.paceandreset.app.R
import com.paceandreset.app.databinding.ItemFoodEmptyBinding
import com.paceandreset.app.databinding.ItemFoodEntryBinding
import com.paceandreset.app.databinding.ItemFoodHeaderBinding
import com.paceandreset.app.databinding.ItemFoodMealTotalBinding
import com.paceandreset.app.databinding.ItemFoodSummaryBinding
import com.paceandreset.app.net.FoodDaySummaryDto
import com.paceandreset.app.net.FoodLogDto

// Author: Quek Xin Xian (With Claude)
/**
 * Renders the Food tab as one list: the day's summary card first, then the
 * entries grouped under a heading per meal (breakfast, lunch, dinner, snack),
 * or an empty-state message when the day has nothing logged. Tapping an entry
 * invokes onClick so the screen can open the edit dialog.
 */
class FoodAdapter(
    private val onClick: (FoodLogDto) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    // Author: Quek Xin Xian (With Claude)
    /** One row in the list. */
    sealed class Row {
        data class Summary(val summary: FoodDaySummaryDto, val entries: List<FoodLogDto>) : Row()
        data class Header(val mealType: String) : Row()
        data class Entry(val item: FoodLogDto) : Row()
        object Empty : Row()
    }

    private var rows: List<Row> = emptyList()

    // Author: Quek Xin Xian (With Claude)
    /** Rebuilds the rows for one day from its summary and entries. */
    fun submit(summary: FoodDaySummaryDto, entries: List<FoodLogDto>) {
        val newRows = mutableListOf<Row>(Row.Summary(summary, entries))
        if (entries.isEmpty()) {
            newRows += Row.Empty
        } else {
            val byMeal = entries.groupBy { it.mealType }
            // Known meals in day order, then anything unexpected at the end.
            val mealOrder = MealLabels.codes + (byMeal.keys - MealLabels.codes.toSet())
            for (meal in mealOrder) {
                val items = byMeal[meal] ?: continue
                newRows += Row.Header(meal)
                items.forEach { newRows += Row.Entry(it) }
            }
        }
        rows = newRows
        notifyDataSetChanged()
    }

    // Author: Quek Xin Xian (With Claude)
    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is Row.Summary -> TYPE_SUMMARY
        is Row.Header -> TYPE_HEADER
        is Row.Entry -> TYPE_ENTRY
        Row.Empty -> TYPE_EMPTY
    }

    // Author: Quek Xin Xian (With Claude)
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_SUMMARY -> SummaryViewHolder(ItemFoodSummaryBinding.inflate(inflater, parent, false))
            TYPE_HEADER -> HeaderViewHolder(ItemFoodHeaderBinding.inflate(inflater, parent, false))
            TYPE_ENTRY -> EntryViewHolder(ItemFoodEntryBinding.inflate(inflater, parent, false), onClick)
            else -> EmptyViewHolder(ItemFoodEmptyBinding.inflate(inflater, parent, false))
        }
    }

    // Author: Quek Xin Xian (With Claude)
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Summary -> (holder as SummaryViewHolder).bind(row.summary, row.entries)
            is Row.Header -> (holder as HeaderViewHolder).bind(row.mealType)
            is Row.Entry -> (holder as EntryViewHolder).bind(row.item)
            Row.Empty -> Unit
        }
    }

    override fun getItemCount(): Int = rows.size

    // Author: Quek Xin Xian (With Claude)
    /**
     * Day totals plus a line per meal that has entries. The API sums missing
     * macros as 0, so the entries are used to tell "not recorded" from a real 0.
     */
    class SummaryViewHolder(
        private val binding: ItemFoodSummaryBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        // Author: Quek Xin Xian (With Claude)
        fun bind(summary: FoodDaySummaryDto, entries: List<FoodLogDto>) {
            val ctx = binding.root.context
            binding.totalCaloriesText.text = ctx.getString(R.string.food_kcal_fmt, summary.totalCalories)
            binding.proteinText.text = grams(ctx, summary.totalProteinG, entries.any { it.proteinG != null })
            binding.carbsText.text = grams(ctx, summary.totalCarbsG, entries.any { it.carbsG != null })
            binding.fatText.text = grams(ctx, summary.totalFatG, entries.any { it.fatG != null })

            binding.mealsContainer.removeAllViews()
            binding.mealsSection.visibility = if (summary.meals.isEmpty()) View.GONE else View.VISIBLE
            val inflater = LayoutInflater.from(ctx)
            for (meal in summary.meals) {
                val line = ItemFoodMealTotalBinding.inflate(inflater, binding.mealsContainer, false)
                val count = ctx.resources.getQuantityString(
                    R.plurals.food_item_count, meal.entryCount, meal.entryCount
                )
                line.mealNameText.text = ctx.getString(
                    R.string.food_meal_name_count_fmt, ctx.getString(MealLabels.labelRes(meal.mealType)), count
                )
                val mealEntries = entries.filter { it.mealType == meal.mealType }
                line.mealMacrosText.text = ctx.getString(
                    R.string.food_macros_fmt,
                    grams(ctx, meal.proteinG, mealEntries.any { it.proteinG != null }),
                    grams(ctx, meal.carbsG, mealEntries.any { it.carbsG != null }),
                    grams(ctx, meal.fatG, mealEntries.any { it.fatG != null })
                )
                line.mealCaloriesText.text = ctx.getString(R.string.food_kcal_fmt, meal.calories)
                binding.mealsContainer.addView(line.root)
            }
        }

        // Author: Quek Xin Xian (With Claude)
        /** "12.5 g", or a dash when no entry recorded this macro. */
        private fun grams(ctx: Context, total: Double, recorded: Boolean): String =
            if (recorded) ctx.getString(R.string.food_grams_fmt, total)
            else ctx.getString(R.string.food_grams_unknown)
    }

    // Author: Quek Xin Xian (With Claude)
    /** Meal group heading. */
    class HeaderViewHolder(
        private val binding: ItemFoodHeaderBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        // Author: Quek Xin Xian (With Claude)
        fun bind(mealType: String) {
            binding.mealHeaderText.setText(MealLabels.labelRes(mealType))
        }
    }

    // Author: Quek Xin Xian (With Claude)
    /** One food entry: name, serving (hidden when absent) and calories. */
    class EntryViewHolder(
        private val binding: ItemFoodEntryBinding,
        private val onClick: (FoodLogDto) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        // Author: Quek Xin Xian (With Claude)
        fun bind(item: FoodLogDto) {
            val ctx = binding.root.context
            binding.foodNameText.text = item.foodName
            binding.servingText.text = item.serving.orEmpty()
            binding.servingText.visibility =
                if (item.serving.isNullOrBlank()) View.GONE else View.VISIBLE
            binding.caloriesText.text = ctx.getString(R.string.food_kcal_fmt, item.calories)
            binding.root.setOnClickListener { onClick(item) }
        }
    }

    // Author: Quek Xin Xian (With Claude)
    /** Static empty-state message. */
    class EmptyViewHolder(binding: ItemFoodEmptyBinding) : RecyclerView.ViewHolder(binding.root)

    private companion object {
        const val TYPE_SUMMARY = 0
        const val TYPE_HEADER = 1
        const val TYPE_ENTRY = 2
        const val TYPE_EMPTY = 3
    }
}
