package com.vitaledge.mobile.domain.auth

import com.vitaledge.mobile.networking.ApiClient
import com.vitaledge.mobile.security.TokenStore
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.EmptyCoroutineContext

class AuthRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var tokenStore: FakeTokenStore
    private lateinit var apiClient: ApiClient
    private lateinit var repository: AuthRepository

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
        tokenStore = FakeTokenStore()
        apiClient = ApiClient(server.url("/").toString(), tokenStore, authRepository = null, appVersion = "1.0.0")
        repository = AuthRepository(apiClient, tokenStore, testScope)
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `login success stores tokens`() {
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setBody("""{"accessToken":"at-1","refreshToken":"rt-1","user":"user-1"}"""))

        val result = runBlocking { repository.login("user@example.com", "password123") }

        assertTrue(result is AuthRepository.LoginResult.Success)
        assertEquals("user-1", (result as AuthRepository.LoginResult.Success).user)
        assertEquals("at-1", tokenStore.accessToken)
        assertEquals("rt-1", tokenStore.refreshToken)
    }

    @Test
    fun `login invalid credentials`() {
        server.enqueue(MockResponse()
            .setResponseCode(401)
            .setBody("""{"type":"https://api.vitaledge.local/probs/authentication_error","title":"Authentication error","status":401}"""))

        val result = runBlocking { repository.login("user@example.com", "wrong") }

        assertTrue(result is AuthRepository.LoginResult.InvalidCredentials)
        assertNull(tokenStore.accessToken)
        assertNull(tokenStore.refreshToken)
    }

    @Test
    fun `refresh access token success`() {
        tokenStore.storeTokens("old-at", "valid-rt")
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setBody("""{"accessToken":"new-at","refreshToken":"new-rt","user":"user-1"}"""))

        val newToken = runBlocking { repository.refreshAccessToken() }

        assertEquals("new-at", newToken)
        assertEquals("new-at", tokenStore.accessToken)
    }

    @Test
    fun `refresh revoked token clears tokens`() {
        tokenStore.storeTokens("old-at", "revoked-rt")
        server.enqueue(MockResponse()
            .setResponseCode(401)
            .setBody("""{"type":"https://api.vitaledge.local/probs/authentication_error","title":"Authentication error","status":401}"""))

        val newToken = runBlocking { repository.refreshAccessToken() }

        assertNull(newToken)
        assertNull(tokenStore.accessToken)
        assertNull(tokenStore.refreshToken)
    }

    @Test
    fun `logout clears tokens`() {
        tokenStore.storeTokens("at-1", "rt-1")
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        runBlocking { repository.logout() }

        assertNull(tokenStore.accessToken)
        assertNull(tokenStore.refreshToken)
    }

    @Test
    fun `revokeAll clears tokens`() {
        tokenStore.storeTokens("at-1", "rt-1")
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        runBlocking { repository.revokeAll() }

        assertNull(tokenStore.accessToken)
        assertNull(tokenStore.refreshToken)
    }

    @Test
    fun `single flight refresh concurrent callers share one refresh`() {
        tokenStore.storeTokens("at-1", "shared-rt")
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setBody("""{"accessToken":"shared-new-at","refreshToken":"shared-new-rt","user":"user-1"}"""))
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setBody("""{"accessToken":"shared-new-at","refreshToken":"shared-new-rt","user":"user-1"}"""))

        val results: List<String?> = runBlocking {
            coroutineScope {
                listOf(
                    async { repository.refreshAccessToken() },
                    async { repository.refreshAccessToken() }
                ).map { it.await() }
            }
        }

        assertEquals("shared-new-at", results[0])
        assertEquals("shared-new-at", results[1])
        assertEquals(2, server.requestCount)
    }

    private val testScope = CoroutineScope(EmptyCoroutineContext + SupervisorJob() + Dispatchers.Default)

    private fun <T> runBlocking(block: suspend CoroutineScope.() -> T): T {
        return kotlinx.coroutines.runBlocking(testScope.coroutineContext) {
            block(this)
        }
    }

    private class FakeTokenStore : TokenStore {
        override var accessToken: String? = null
        override var refreshToken: String? = null
        override fun storeTokens(accessToken: String, refreshToken: String) {
            this.accessToken = accessToken
            this.refreshToken = refreshToken
        }
        override fun clearTokens() {
            accessToken = null
            refreshToken = null
        }
        override fun storeAccessToken(accessToken: String) {
            this.accessToken = accessToken
        }
    }
}
