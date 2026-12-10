package com.paceandreset.app.net

import com.squareup.moshi.Json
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

@JsonClass(generateAdapter = true)
data class CreateRunRequest(
    val date: String,        // "YYYY-MM-DD"
    val distanceKm: Double,
    val durationMin: Int
)

@JsonClass(generateAdapter = true)
data class RunDto(
    val id: Long,
    val date: String,        // "YYYY-MM-DD"
    val distanceKm: Double,
    val durationMin: Int,
    val createdAt: String
)
