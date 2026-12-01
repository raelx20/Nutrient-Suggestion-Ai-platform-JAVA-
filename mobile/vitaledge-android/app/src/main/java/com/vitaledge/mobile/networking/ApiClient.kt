package com.vitaledge.mobile.networking

import com.vitaledge.mobile.domain.auth.AuthRepository
import com.vitaledge.mobile.security.TokenStore
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Minimal API client typed against the OpenAPI spec (docs/openapi.yaml).
 *
 * Features:
 * - Base URL, auth header injection (via {@link AuthInterceptor} installed on
 *   the OkHttp client), error mapping per C3 (RFC 9457)
 * - Request cancellation via OkHttp {@code Call.cancel()}
 * - Minimum-version handling: compares {@code X-Minimum-Client-Version} response
 *   header against the app's build version
 */
class ApiClient(
    val baseUrl: String,
    private val tokenStore: TokenStore,
    private val authRepository: AuthRepository?,
    val client: OkHttpClient = OkHttpClientFactory.create(LoggingInterceptor.create())
        .newBuilder()
        .addInterceptor(AuthInterceptor(tokenStore, authRepository))
        .build(),
    private val appVersion: String = "1.0.0"
) {

    /** Execute a request and return the raw Response. Callers parse the body. */
    fun execute(request: Request): Response {
        val versionedRequest = request.newBuilder()
            .header("X-Client-Version", appVersion)
            .build()
        return client.newCall(versionedRequest).execute()
    }

    /** Shorthand GET. */
    fun get(url: String): Response = execute(Request.Builder().url(url).get().build())

    /** Shorthand POST with a pre-built JSON body. */
    fun post(url: String, body: okhttp3.RequestBody): Response =
        execute(Request.Builder().url(url).post(body).build())

    /** Shorthand PUT with a pre-built JSON body. */
    fun put(url: String, body: okhttp3.RequestBody): Response =
        execute(Request.Builder().url(url).put(body).build())

    /** Shorthand DELETE. */
    fun delete(url: String): Response = execute(Request.Builder().url(url).delete().build())

    /**
     * Check whether the server requires a newer client version. Returns true if
     * {@code X-Minimum-Client-Version} is present and greater than the app version.
     */
    fun isClientOutdated(response: Response): Boolean {
        val minVersion = response.header("X-Minimum-Client-Version") ?: return false
        return compareVersions(minVersion, appVersion) > 0
    }

    private fun compareVersions(a: String, b: String): Int {
        val aParts = a.split(".").map { it.toIntOrNull() ?: 0 }
        val bParts = b.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            val av = if (i < aParts.size) aParts[i] else 0
            val bv = if (i < bParts.size) bParts[i] else 0
            if (av != bv) return av - bv
        }
        return 0
    }
}

/** Error response parsed from RFC 9457 Problem Details body. */
data class ApiError(
    val status: Int,
    val code: String,
    val message: String,
    val details: List<ErrorDetail> = emptyList()
)

data class ErrorDetail(
    val field: String?,
    val message: String?,
    val code: String?
)

/** Exception thrown for non-success HTTP responses. */
class ApiException(
    val status: Int,
    val error: ApiError
) : Exception("API error $status: ${error.message} (${error.code})")
