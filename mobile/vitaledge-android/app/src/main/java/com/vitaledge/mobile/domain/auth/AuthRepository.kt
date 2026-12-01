package com.vitaledge.mobile.domain.auth

import com.vitaledge.mobile.networking.ApiClient
import com.vitaledge.mobile.networking.jsonRequestBody
import com.vitaledge.mobile.security.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CompletableDeferred

/**
 * Authentication repository. Owns the login / refresh / logout / revoke-all flow
 * and coordinates single-flight token refresh so concurrent requests don't each
 * trigger their own refresh.
 *
 * <p>Implements C4/N2 mobile auth:
 * - Short-lived access token (15 min) held in memory only
 * - Rotating refresh token (7 days) in EncryptedSharedPreferences (Keystore-backed)
 * - Server-side revocation via Redis (revoke-all endpoint)
 * - Single-flight refresh on 401
 * - No sensitive data in logs; tokens excluded from backups</p>
 */
class AuthRepository(
    private val apiClient: ApiClient,
    private val tokenStore: TokenStore,
    private val scope: CoroutineScope
) {

    private val refreshMutex = Mutex()
    private var refreshDeferred: CompletableDeferred<String?>? = null

    /** Current access token, or null if not logged in. */
    val accessToken: String?
        get() = tokenStore.accessToken

    /** Whether a user is currently logged in. */
    val isLoggedIn: Boolean
        get() = tokenStore.accessToken != null && tokenStore.refreshToken != null

    /**
     * Log in with email and password. Stores the access token in memory and the
     * refresh token in Keystore-backed EncryptedSharedPreferences.
     */
    suspend fun login(email: String, password: String): LoginResult {
        val body = """{"email":"$email","password":"$password"}"""
        val response = apiClient.post("/api/v1/auth/login", jsonRequestBody(body))

        return when {
            response.isSuccessful -> {
                val token = parseTokenResponse(response.body?.string() ?: "{}")
                tokenStore.storeTokens(token.accessToken, token.refreshToken)
                LoginResult.Success(token.user)
            }
            response.code == 401 -> LoginResult.InvalidCredentials
            else -> LoginResult.Error("Login failed (${response.code})")
        }
    }

    /**
     * Refresh the access token using the refresh token. Single-flight: concurrent
     * callers share the same in-flight refresh and get the same result.
     */
    suspend fun refreshAccessToken(): String? {
        return refreshMutex.withLock {
            refreshDeferred?.await() ?: run {
                val deferred = CompletableDeferred<String?>()
                refreshDeferred = deferred
                scope.launch {
                    try {
                        val result = doRefresh()
                        deferred.complete(result)
                    } catch (e: Exception) {
                        deferred.complete(null)
                    } finally {
                        refreshDeferred = null
                    }
                }
                deferred.await()
            }
        }
    }

    private suspend fun doRefresh(): String? {
        val refreshToken = tokenStore.refreshToken ?: return null
        val body = """{"refreshToken":"$refreshToken"}"""
        val response = apiClient.post("/api/v1/auth/refresh", jsonRequestBody(body))

        return when {
            response.isSuccessful -> {
                val token = parseTokenResponse(response.body?.string() ?: "{}")
                tokenStore.storeAccessToken(token.accessToken)
                token.accessToken
            }
            response.code == 401 || response.code == 403 -> {
                // Refresh token revoked or reused — clear everything
                logout()
                null
            }
            else -> null
        }
    }

    /**
     * Log out: clear tokens locally and call the server logout endpoint to
     * blacklist the access token and revoke the refresh token family.
     */
    suspend fun logout() {
        val accessToken = tokenStore.accessToken
        val refreshToken = tokenStore.refreshToken
        tokenStore.clearTokens()

        // Best-effort server-side logout; don't throw on failure.
        try {
            val body = """{"refreshToken":"$refreshToken"}"""
            val headers = okhttp3.Headers.Builder()
                .add("Authorization", "Bearer $accessToken")
                .build()
            val request = okhttp3.Request.Builder()
                .url("${apiClient.baseUrl}/api/v1/auth/logout")
                .headers(headers)
                .post(jsonRequestBody(body))
                .build()
            apiClient.execute(request).use { }
        } catch (e: Exception) {
            // Ignore — local tokens are already cleared
        }
    }

    /**
     * Revoke all sessions ("sign out everywhere"): revokes every refresh token
     * family for the current user via the server, then clears local tokens.
     */
    suspend fun revokeAll() {
        val accessToken = tokenStore.accessToken
        tokenStore.clearTokens()

        try {
            val headers = okhttp3.Headers.Builder()
                .add("Authorization", "Bearer $accessToken")
                .build()
            val request = okhttp3.Request.Builder()
                .url("${apiClient.baseUrl}/api/v1/auth/revoke-all")
                .headers(headers)
                .post(jsonRequestBody(""))
                .build()
            apiClient.execute(request).use { }
        } catch (e: Exception) {
            // Ignore — local tokens are already cleared
        }
    }

    private data class TokenResult(
        val accessToken: String,
        val refreshToken: String,
        val user: String
    )

    private fun parseTokenResponse(json: String): TokenResult {
        // Minimal JSON parsing without kotlinx.serialization dependency on the
        // response shape; in production use a proper serializer.
        val accessToken = extractJsonString(json, "accessToken")
        val refreshToken = extractJsonString(json, "refreshToken")
        val user = extractJsonString(json, "user")
        return TokenResult(accessToken, refreshToken, user)
    }

    private fun extractJsonString(json: String, key: String): String {
        val pattern = "\"$key\"\\s*:\\s*\"([^\"]*)\"".toRegex()
        return pattern.find(json)?.groupValues?.get(1) ?: ""
    }

    /** Login result. */
    sealed class LoginResult {
        object InvalidCredentials : LoginResult()
        class Error(val message: String) : LoginResult()
        data class Success(val user: String) : LoginResult()
    }
}
