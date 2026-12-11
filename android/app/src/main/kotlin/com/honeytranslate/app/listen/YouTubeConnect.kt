package com.honeytranslate.app.listen

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.honeytranslate.app.BuildConfig
import com.honeytranslate.core.YouTubeLikes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * "Connect YouTube": asks Google for read-only access to the listener's YouTube
 * account with Android's own authorization screen (Google blocks sign-in inside
 * web views), then reads their liked music from the phone. No Google password or
 * token ever reaches our server, and the token is not stored by the app.
 *
 * Needs an Android OAuth client in the developer's Google Cloud project (package
 * name + signing SHA-1, YouTube Data API v3 enabled). See docs/youtube-connect.md.
 */
object YouTubeConnect {

    /** Shown in release builds only when the build was set up for it (honey.youtubeConnect=true). */
    fun offered(context: Context): Boolean =
        BuildConfig.YOUTUBE_CONNECT || context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    private val request: AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(YouTubeLikes.SCOPE))).build()

    sealed interface Step {
        /** Google must show its consent screen first. */
        data class AskUser(val intent: PendingIntent) : Step
        data class Token(val token: String) : Step
    }

    class NotSetUp : Exception("YouTube connection isn't set up in this version of the app yet.")

    /** Gets a token silently if access was granted before, else the consent screen to show. */
    suspend fun authorize(context: Context): Step {
        val result = try {
            Identity.getAuthorizationClient(context).authorize(request).await()
        } catch (e: ApiException) {
            throw friendly(e)
        }
        return toStep(result)
    }

    /** The consent screen's answer. Null when the listener backed out. */
    fun fromConsent(context: Context, data: Intent?): String? = try {
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data).accessToken
    } catch (e: ApiException) {
        if (e.statusCode == CommonStatusCodes.CANCELED) null else throw friendly(e)
    }

    private fun toStep(r: AuthorizationResult): Step {
        r.pendingIntent?.takeIf { r.hasResolution() }?.let { return Step.AskUser(it) }
        return Step.Token(r.accessToken ?: throw IllegalStateException("Google gave no access."))
    }

    /** Drops a token Google cached for us (after YouTube said it expired). */
    suspend fun clearToken(context: Context, token: String) {
        runCatching {
            Identity.getAuthorizationClient(context)
                .clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
        }
    }

    /**
     * Disconnect: takes back the app's access to the YouTube account at Google (the
     * same as removing it at myaccount.google.com > Security > Third-party apps).
     */
    suspend fun revoke(context: Context) {
        val step = runCatching { authorize(context) }.getOrNull() as? Step.Token ?: return
        withContext(Dispatchers.IO) {
            runCatching {
                val c = URL("https://oauth2.googleapis.com/revoke").openConnection() as HttpURLConnection
                try {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.connectTimeout = 10_000
                    c.readTimeout = 10_000
                    c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    c.outputStream.use { it.write("token=${URLEncoder.encode(step.token, "UTF-8")}".toByteArray()) }
                    c.responseCode
                } finally {
                    c.disconnect()
                }
            }
        }
        clearToken(context, step.token)
    }

    private fun friendly(e: ApiException): Exception = when (e.statusCode) {
        // DEVELOPER_ERROR: no OAuth client matches this app's package and signing key.
        CommonStatusCodes.DEVELOPER_ERROR -> NotSetUp()
        CommonStatusCodes.NETWORK_ERROR -> Exception("Can't reach Google right now. Check your connection and try again.")
        else -> Exception("Google didn't connect YouTube (code ${e.statusCode}). Try again later.")
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }
}
