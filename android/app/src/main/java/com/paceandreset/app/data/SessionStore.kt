package com.paceandreset.app.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Persists the session token so it survives an app restart. Uses plain
 * SharedPreferences, which is private to the app sandbox. (EncryptedSharedPreferences
 * from androidx.security is a drop-in upgrade and is noted in the roadmap; it is
 * omitted here to keep Milestone 1 dependency-light and reproducible.)
 * 
 * Author: Tay Jun Ming, Dominic
 */
class SessionStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var token: String?
        get() = prefs.getString(KEY_TOKEN, null)
        set(value) = prefs.edit().apply {
            if (value == null) remove(KEY_TOKEN) else putString(KEY_TOKEN, value)
        }.apply()

    var displayName: String?
        get() = prefs.getString(KEY_NAME, null)
        set(value) = prefs.edit().putString(KEY_NAME, value).apply()

    fun isSignedIn(): Boolean = !token.isNullOrBlank()

    fun clear() = prefs.edit().clear().apply()

    companion object {
        private const val PREFS = "pace_and_reset_session"
        private const val KEY_TOKEN = "token"
        private const val KEY_NAME = "display_name"
    }
}
