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

/** type is "run" or "sleep". distanceKm is null for sleep. */
@JsonClass(generateAdapter = true)
data class UpsertActivityRequest(
    val type: String,
    val date: String,          // "YYYY-MM-DD"
    val distanceKm: Double?,   // null for sleep
    val durationMin: Int
)

@JsonClass(generateAdapter = true)
data class ActivityDto(
    val id: Long,
    val type: String,
    val date: String,          // "YYYY-MM-DD"
    val distanceKm: Double?,   // null for sleep
    val durationMin: Int,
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
