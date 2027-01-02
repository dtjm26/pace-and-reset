// Author: Tay Jun Ming, Dominic

package com.paceandreset.app.net

import com.paceandreset.app.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

/** Builds a single shared ApiService pointed at BuildConfig.API_BASE_URL. */
object ApiClient {

    val service: ApiService by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BODY
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }

        // Read/call timeouts are generous because features call a local LLM. The
        // Assistant does a single Ollama call (~1 min); "Analyse My Sleep" runs a
        // multi-step tool loop through the local agent and can take a few minutes
        // on this machine. The backend caps its own agent call at 240s
        // (SleepAgent:TimeoutSeconds), so keep the client above that so the
        // server's clearer error wins over a client timeout.
        val http = OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)
            .callTimeout(310, TimeUnit.SECONDS)
            .build()

        val moshi = Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()

        Retrofit.Builder()
            .baseUrl(BuildConfig.API_BASE_URL)
            .client(http)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(ApiService::class.java)
    }

    /** Formats a raw token as an Authorization header value. */
    fun bearer(token: String) = "Bearer $token"
}
