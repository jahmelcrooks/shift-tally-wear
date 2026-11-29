package com.shifttally.wear.net

import com.shifttally.wear.BuildConfig
import com.shifttally.wear.data.DriveAuth
import com.shifttally.wear.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

/**
 * Google sign-in built for a watch: the "device code" flow (like signing in a smart TV).
 * The watch shows a short code; you enter it at google.com/device on your phone.
 * Only asks for drive.file, so the app can see just the files it created itself.
 */
object GoogleAuth {
    private const val DEVICE_URL = "https://oauth2.googleapis.com/device/code"
    private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
    private const val SCOPE = "https://www.googleapis.com/auth/drive.file"

    data class DeviceCode(
        val deviceCode: String,
        val userCode: String,
        val verificationUrl: String,
        val expiresInSec: Int,
        val intervalSec: Int,
    )

    sealed interface PollResult {
        data object Pending : PollResult
        data object SlowDown : PollResult
        data class Done(val auth: DriveAuth) : PollResult
        data class Failed(val message: String) : PollResult
    }

    fun isConfigured(): Boolean =
        BuildConfig.GOOGLE_CLIENT_ID.isNotBlank() && BuildConfig.GOOGLE_CLIENT_SECRET.isNotBlank()

    private fun parse(body: String): JSONObject = runCatching { JSONObject(body) }.getOrDefault(JSONObject())

    suspend fun requestDeviceCode(): DeviceCode = withContext(Dispatchers.IO) {
        val r = Http.request(
            DEVICE_URL, "POST",
            body = Http.form(mapOf("client_id" to BuildConfig.GOOGLE_CLIENT_ID, "scope" to SCOPE)),
            contentType = Http.FORM,
        )
        val o = parse(r.body)
        if (!r.ok) throw IOException(o.optString("error_description", o.optString("error", "HTTP ${r.code}")))
        DeviceCode(
            deviceCode = o.getString("device_code"),
            userCode = o.getString("user_code"),
            verificationUrl = o.optString("verification_url", o.optString("verification_uri", "https://www.google.com/device")),
            expiresInSec = o.optInt("expires_in", 1800),
            intervalSec = o.optInt("interval", 5),
        )
    }

    suspend fun poll(code: DeviceCode): PollResult = withContext(Dispatchers.IO) {
        try {
            val r = Http.request(
                TOKEN_URL, "POST",
                body = Http.form(
                    mapOf(
                        "client_id" to BuildConfig.GOOGLE_CLIENT_ID,
                        "client_secret" to BuildConfig.GOOGLE_CLIENT_SECRET,
                        "device_code" to code.deviceCode,
                        "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                    )
                ),
                contentType = Http.FORM,
            )
            val o = parse(r.body)
            if (r.ok) {
                val refresh = o.optString("refresh_token")
                if (refresh.isBlank()) return@withContext PollResult.Failed("Google didn't return a refresh token")
                PollResult.Done(
                    DriveAuth(
                        refreshToken = refresh,
                        accessToken = o.optString("access_token"),
                        accessExpiresAt = System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000,
                    )
                )
            } else when (o.optString("error")) {
                "authorization_pending" -> PollResult.Pending
                "slow_down" -> PollResult.SlowDown
                "access_denied" -> PollResult.Failed("Access was denied on the phone")
                "expired_token" -> PollResult.Failed("Code expired, try again")
                else -> PollResult.Failed(o.optString("error_description", "Sign-in failed (${r.code})"))
            }
        } catch (e: IOException) {
            PollResult.Pending // flaky watch network: just try again next round
        }
    }

    /** A valid access token, refreshed when needed. */
    suspend fun accessToken(): String = withContext(Dispatchers.IO) {
        val auth = Store.state.value.auth ?: throw IOException("Not connected to Google Drive")
        val cached = auth.accessToken
        if (!cached.isNullOrBlank() && auth.accessExpiresAt > System.currentTimeMillis() + 60_000) {
            return@withContext cached
        }
        val r = Http.request(
            TOKEN_URL, "POST",
            body = Http.form(
                mapOf(
                    "client_id" to BuildConfig.GOOGLE_CLIENT_ID,
                    "client_secret" to BuildConfig.GOOGLE_CLIENT_SECRET,
                    "refresh_token" to auth.refreshToken,
                    "grant_type" to "refresh_token",
                )
            ),
            contentType = Http.FORM,
        )
        val o = parse(r.body)
        if (!r.ok) {
            if (o.optString("error") == "invalid_grant") {
                Store.update { it.copy(auth = null) }
                throw IOException("Google sign-in expired. Reconnect in Sync.")
            }
            throw IOException(o.optString("error_description", "Token refresh failed (${r.code})"))
        }
        val token = o.getString("access_token")
        val expires = System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000
        Store.update { s -> s.copy(auth = s.auth?.copy(accessToken = token, accessExpiresAt = expires)) }
        token
    }
}
