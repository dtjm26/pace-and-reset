// Author: Tay Jun Ming, Koh Xiu Ming, Chloe Kwek, Hafizah, Quek Xin Xian

package com.paceandreset.app.net

import com.squareup.moshi.JsonClass

/** Request/response bodies that mirror the ASP.NET Core API DTOs. */

@JsonClass(generateAdapter = true)
data class LoginRequest(
    val email: String,
    val password: String
)

@JsonClass(generateAdapter = true)
data class UserDto(
    val id: Long,
    val email: String,
    val displayName: String
)

@JsonClass(generateAdapter = true)
data class LoginResponse(
    val token: String,
    val expiresAt: String,
    val user: UserDto
)

/** type is "run" or "sleep". Distance is null for sleep. */
@JsonClass(generateAdapter = true)
data class UpsertActivityRequest(
    val type: String,
    val distanceKm: Double?,
    val startAt: String,
    val endAt: String
)

@JsonClass(generateAdapter = true)
data class ActivityDto(
    val id: Long,
    val type: String,
    val date: String,
    val distanceKm: Double?,
    val durationMin: Int,
    val startAt: String?,
    val endAt: String?,
    val createdAt: String
) {
    val isRun: Boolean get() = type == "run"
    val isSleep: Boolean get() = type == "sleep"
}

/** Assistant chat (Milestone 3). */
@JsonClass(generateAdapter = true)
data class ChatRequest(
    val question: String
)

@JsonClass(generateAdapter = true)
data class ChatResponse(
    val reply: String,
    val model: String
)

/** Running goal (Milestone 4). goalType: general | 5k | 10k | half | full. */
@JsonClass(generateAdapter = true)
data class GoalDto(
    val goalType: String,
    val raceDate: String?   // "YYYY-MM-DD" or null
)

@JsonClass(generateAdapter = true)
data class UpdateGoalRequest(
    val goalType: String,
    val raceDate: String?   // null clears the race date
)

/** Analyse My Sleep (Milestone 6). */

@JsonClass(generateAdapter = true)
data class SleepGoalDto(
    val targetMinutes: Int,
    val goalType: String
)

@JsonClass(generateAdapter = true)
data class UpdateSleepTargetRequest(
    val targetMinutes: Int
)

/** One entry in the agent's tool-call trace, shown in the results sheet. */
@JsonClass(generateAdapter = true)
data class ToolCallTraceDto(
    val tool: String,
    val arguments: String,
    val result: String
)

/**
 * Result of POST /sleep/analyse.
 * status: "saved" | "no_action" | "insufficient_data" | "unavailable".
 * recommendation is null when nothing was saved.
 */
@JsonClass(generateAdapter = true)
data class SleepAnalysisResultDto(
    val status: String,
    val summary: String,
    val recommendation: String?,
    val saved: Boolean,
    val toolCalls: List<ToolCallTraceDto>,
    val model: String
)

/**
 * Food log. mealType is one of breakfast | lunch | dinner | snack.
 * The API omits null fields from its JSON, so every optional field defaults to null.
 */

// Author: Quek Xin Xian (With Claude)
/** POST /food and PUT /food/{id} body. Macros are grams. */
@JsonClass(generateAdapter = true)
data class UpsertFoodLogRequest(
    val date: String,          // "YYYY-MM-DD"
    val mealType: String,
    val foodName: String,      // 1–200 chars
    val serving: String? = null,   // ≤100 chars, e.g. "1 plate"
    val calories: Int,         // 0–10000
    val proteinG: Double? = null,  // 0–1000
    val carbsG: Double? = null,    // 0–1000
    val fatG: Double? = null       // 0–1000
)

// Author: Quek Xin Xian (With Claude)
/** One food entry returned by the API. */
@JsonClass(generateAdapter = true)
data class FoodLogDto(
    val id: Long,
    val date: String,          // "YYYY-MM-DD"
    val mealType: String,
    val foodName: String,
    val serving: String? = null,
    val calories: Int,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val createdAt: String? = null
)

// Author: Quek Xin Xian (With Claude)
/** Totals for one meal on one day. Missing macros count as 0. */
@JsonClass(generateAdapter = true)
data class MealTotalsDto(
    val mealType: String,
    val calories: Int,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val entryCount: Int
)

// Author: Quek Xin Xian (With Claude)
/**
 * GET /food/summary result. meals only includes meals with entries, ordered
 * breakfast, lunch, dinner, snack. An empty day returns zeros and no meals.
 */
@JsonClass(generateAdapter = true)
data class FoodDaySummaryDto(
    val date: String,
    val totalCalories: Int,
    val totalProteinG: Double,
    val totalCarbsG: Double,
    val totalFatG: Double,
    val meals: List<MealTotalsDto> = emptyList()
)
