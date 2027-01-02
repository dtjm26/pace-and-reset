//Author: Koh Xiu Ming

package com.paceandreset.app.ui

import android.content.Intent
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.paceandreset.app.data.SessionStore
import com.paceandreset.app.net.ApiClient
import kotlinx.coroutines.launch

/**
 * Sign-out and expired-session handling, shared by every tab so the behaviour is
 * identical wherever the account menu is opened. Logout best-effort revokes the
 * session server-side, then clears the local token and returns to sign in.
 */
object AccountActions {

    fun signOut(fragment: Fragment, session: SessionStore) {
        fragment.lifecycleScope.launch {
            try {
                session.token?.let { ApiClient.service.logout(ApiClient.bearer(it)) }
            } catch (_: Exception) { /* offline logout still clears locally */ }
            session.clear()
            goToLogin(fragment)
        }
    }

    fun handleExpiredSession(fragment: Fragment, session: SessionStore) {
        session.clear()
        goToLogin(fragment)
    }

    private fun goToLogin(fragment: Fragment) {
        val activity = fragment.activity ?: return
        activity.startActivity(Intent(activity, LoginActivity::class.java))
        activity.finish()
    }
}
