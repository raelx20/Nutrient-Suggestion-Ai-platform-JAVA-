package com.vitaledge.mobile.networking

import com.vitaledge.mobile.domain.product.ProductPage
import com.vitaledge.mobile.security.TokenStore
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals

/**
 * JVM unit test for {@link ProductClient} (N3). Uses MockWebServer to simulate
 * the local backend and verifies JSON decoding of the product list and detail
 * endpoints. No Android framework classes are used, so this runs on a plain JVM
 * once the Android Gradle plugin / SDK are available.
 */
class ProductClientTest {

    private lateinit var server: MockWebServer
    private lateinit var apiClient: ApiClient
    private lateinit var productClient: ProductClient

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
        apiClient = ApiClient(server.url("/").toString(), tokenStore, authRepository = null)
        productClient = ProductClient(server.url("/").toString(), apiClient)
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `listProducts parses a paginated product page`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""
                    {"content":[{"id":"p1","name":"Omega-3 Fish Oil","sku":"SKU-0001","category":"supplements","ageGroup":"adults","status":"ACTIVE","description":"omega-3","allergens":["fish"],"dietaryTags":["gluten-free"],"createdAt":"2024-01-15T10:30:00Z","updatedAt":"2024-01-15T10:30:00Z"}],"totalElements":1,"totalPages":1,"number":0,"size":20}
                """.trimIndent())
        )

        val page = productClient.listProducts(0, 20)
        assertEquals(1, page.totalElements)
        assertEquals(1, page.content.size)
        assertEquals("Omega-3 Fish Oil", page.content[0].name)
        assertEquals("SKU-0001", page.content[0].sku)
        assertEquals("supplements", page.content[0].category)
    }

    @Test
    fun `getProduct parses a single product`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""
                    {"id":"p1","name":"Omega-3 Fish Oil","sku":"SKU-0001","category":"supplements","ageGroup":"adults","status":"ACTIVE","description":"omega-3","createdAt":"2024-01-15T10:30:00Z","updatedAt":"2024-01-15T10:30:00Z"}
                """.trimIndent())
        )

        val product = productClient.getProduct("p1")
        assertEquals("p1", product.id)
        assertEquals("Omega-3 Fish Oil", product.name)
        assertEquals("SKU-0001", product.sku)
        assertEquals("supplements", product.category)
    }
}
