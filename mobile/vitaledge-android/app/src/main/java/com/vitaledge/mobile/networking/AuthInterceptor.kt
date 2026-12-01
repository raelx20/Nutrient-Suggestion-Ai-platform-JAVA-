package com.vitaledge.mobile.networking

import com.vitaledge.mobile.domain.auth.AuthRepository
import com.vitaledge.mobile.security.TokenStore
import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import kotlinx.coroutines.runBlocking

/**
 * Auth interceptor: injects the Bearer access token and performs single-flight
 * token refresh on 401 (coordinated by {@link AuthRepository}).
 *
 * <p>Refresh is performed with {@code runBlocking} because an OkHttp interceptor
 * is not a suspending context. This blocks the calling thread for the duration of
 * the refresh, which is acceptable for the N3 vertical slice.</p>
 */
class AuthInterceptor(
    private val tokenStore: TokenStore,
    private val authRepository: AuthRepository?
) : Interceptor {

    @Throws(IOException::class)
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()

        // Inject the access token when available.
        val authorizedRequest = tokenStore.accessToken?.let { token ->
            request.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } ?: request

        var response = chain.proceed(authorizedRequest)

        // On 401, attempt single-flight refresh and retry once.
        if (response.code == 401 && tokenStore.refreshToken != null && authRepository != null) {
            val newToken = runBlocking { authRepository.refreshAccessToken() }
            if (newToken != null) {
                tokenStore.storeAccessToken(newToken)
                val retryRequest = authorizedRequest.newBuilder()
                    .header("Authorization", "Bearer $newToken")
                    .build()
                response = chain.proceed(retryRequest)
            }
        }

        return response
    }
}

/** Helper to build a JSON request body. */
fun jsonRequestBody(json: String): okhttp3.RequestBody =
    okhttp3.RequestBody.create(contentType = null, content = json)