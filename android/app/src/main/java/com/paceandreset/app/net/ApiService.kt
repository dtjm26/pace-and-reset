package com.paceandreset.app.net

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

/**
 * Retrofit interface for the Pace & Reset API. The bearer token is passed per
 * call via the Authorization header so the single session token flows through
 * explicitly.
 */
interface ApiService {

    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): Response<LoginResponse>

    @POST("auth/logout")
    suspend fun logout(@Header("Authorization") bearer: String): Response<Unit>

    @GET("runs")
    suspend fun listRuns(@Header("Authorization") bearer: String): Response<List<RunDto>>

    @POST("runs")
    suspend fun createRun(
        @Header("Authorization") bearer: String,
        @Body body: CreateRunRequest
    ): Response<RunDto>
}
