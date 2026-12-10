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
