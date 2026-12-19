package com.paceandreset.app.net

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Retrofit interface for the Pace & Reset API. The bearer token is passed per
 * call via the Authorization header so the single session token flows through
 * explicitly. Activities cover both runs and sleep.
 */
interface ApiService {

    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): Response<LoginResponse>

    @POST("auth/logout")
    suspend fun logout(@Header("Authorization") bearer: String): Response<Unit>

    // type is null for all, or "run" / "sleep" to filter.
    @GET("activities")
    suspend fun listActivities(
        @Header("Authorization") bearer: String,
        @Query("type") type: String?
    ): Response<List<ActivityDto>>

    @POST("activities")
    suspend fun createActivity(
        @Header("Authorization") bearer: String,
        @Body body: UpsertActivityRequest
    ): Response<ActivityDto>

    @PUT("activities/{id}")
    suspend fun updateActivity(
        @Header("Authorization") bearer: String,
        @Path("id") id: Long,
        @Body body: UpsertActivityRequest
    ): Response<ActivityDto>

    @DELETE("activities/{id}")
    suspend fun deleteActivity(
        @Header("Authorization") bearer: String,
        @Path("id") id: Long
    ): Response<Unit>

    // Assistant: send a wellness question, get a reply from the local model.
    @POST("chat")
    suspend fun chat(
        @Header("Authorization") bearer: String,
        @Body body: ChatRequest
    ): Response<ChatResponse>

    // Running goal (Milestone 4).
    @GET("goal")
    suspend fun getGoal(@Header("Authorization") bearer: String): Response<GoalDto>

    @PUT("goal")
    suspend fun updateGoal(
        @Header("Authorization") bearer: String,
        @Body body: UpdateGoalRequest
    ): Response<GoalDto>

    // Analyse My Sleep (Milestone 6).
    @GET("sleep/goal")
    suspend fun getSleepGoal(@Header("Authorization") bearer: String): Response<SleepGoalDto>

    @PUT("sleep/target")
    suspend fun updateSleepTarget(
        @Header("Authorization") bearer: String,
        @Body body: UpdateSleepTargetRequest
    ): Response<SleepGoalDto>

    // Runs the local tool-calling agent; can take a few minutes on this machine.
    @POST("sleep/analyse")
    suspend fun analyseSleep(
        @Header("Authorization") bearer: String
    ): Response<SleepAnalysisResultDto>

    // Food log. Dates are "YYYY-MM-DD".

    // Author: Quek Xin Xian (With Claude)
    /** Pass date for one day, or from/to for an inclusive range; all null = every entry. */
    @GET("food")
    suspend fun listFood(
        @Header("Authorization") bearer: String,
        @Query("date") date: String? = null,
        @Query("from") from: String? = null,
        @Query("to") to: String? = null
    ): Response<List<FoodLogDto>>

    // Author: Quek Xin Xian (With Claude)
    @GET("food/{id}")
    suspend fun getFood(
        @Header("Authorization") bearer: String,
        @Path("id") id: Long
    ): Response<FoodLogDto>

    // Author: Quek Xin Xian (With Claude)
    @POST("food")
    suspend fun createFood(
        @Header("Authorization") bearer: String,
        @Body body: UpsertFoodLogRequest
    ): Response<FoodLogDto>

    // Author: Quek Xin Xian (With Claude)
    @PUT("food/{id}")
    suspend fun updateFood(
        @Header("Authorization") bearer: String,
        @Path("id") id: Long,
        @Body body: UpsertFoodLogRequest
    ): Response<FoodLogDto>

    // Author: Quek Xin Xian (With Claude)
    @DELETE("food/{id}")
    suspend fun deleteFood(
        @Header("Authorization") bearer: String,
        @Path("id") id: Long
    ): Response<Unit>

    // Author: Quek Xin Xian (With Claude)
    @GET("food/summary")
    suspend fun getFoodSummary(
        @Header("Authorization") bearer: String,
        @Query("date") date: String
    ): Response<FoodDaySummaryDto>
}
