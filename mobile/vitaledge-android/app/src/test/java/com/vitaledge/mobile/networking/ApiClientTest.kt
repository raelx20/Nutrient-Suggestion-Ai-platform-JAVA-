package com.vitaledge.mobile.networking

import com.vitaledge.mobile.security.TokenStore
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue

class ApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var apiClient: ApiClient

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
        val tokenStore = object : TokenStore {
            override var accessToken: String? = null
                get() = field
                set(value) { field = value }
            override var refreshToken: String? = null
                get() = field
                set(value) { field = value }
            override fun storeTokens(accessToken: String, refreshToken: String) {}
            override fun clearTokens() {}
            override fun storeAccessToken(accessToken: String) {}
        }
        apiClient = ApiClient(server.url("/").toString(), tokenStore, authRepository = null, appVersion = "1.0.0")
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `detects outdated client when X-Minimum-Client-Version is higher`() {
        server.enqueue(MockResponse()
            .setResponseCode(403)
            .setHeader("X-Minimum-Client-Version", "2.0.0")
            .setBody("""{"type":"https://api.vitaledge.local/probs/upgrade_required","title":"Upgrade required","status":403}"""))

        val response = apiClient.get("test")
        assertTrue(apiClient.isClientOutdated(response))
    }

    @Test
    fun `does not consider client outdated when version is equal`() {
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setHeader("X-Minimum-Client-Version", "1.0.0")
            .setBody("{}"))

        val response = apiClient.get("test")
        assertFalse(apiClient.isClientOutdated(response))
    }

    @Test
    fun `does not consider client outdated when server version is lower`() {
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setHeader("X-Minimum-Client-Version", "0.9.0")
            .setBody("{}"))

        val response = apiClient.get("test")
        assertFalse(apiClient.isClientOutdated(response))
    }

    @Test
    fun `returns false when no X-Minimum-Client-Version header`() {
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setBody("{}"))

        val response = apiClient.get("test")
        assertFalse(apiClient.isClientOutdated(response))
    }
}
