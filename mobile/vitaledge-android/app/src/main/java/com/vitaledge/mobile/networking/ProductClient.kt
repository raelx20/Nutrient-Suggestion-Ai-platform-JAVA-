package com.vitaledge.mobile.networking

import com.vitaledge.mobile.domain.product.Product
import com.vitaledge.mobile.domain.product.ProductPage
import kotlinx.serialization.serializer
import kotlinx.serialization.json.Json

/**
 * API client for the products vertical slice (N3).
 *
 * Wraps the lower-level {@link ApiClient} (auth header injection, single-flight
 * refresh, RFC 9457 error mapping) and decodes product JSON with
 * kotlinx.serialization. All network calls are suspending and safe to call from
 * a ViewModel's {@code viewModelScope}.
 *
 * The base URL is passed explicitly rather than read from {@link ApiClient}
 * (whose `baseUrl` is private to that class).
 */
class ProductClient(
    private val baseUrl: String,
    private val apiClient: ApiClient
) {

    /** List active products, paginated (GET /api/v1/products?page=&size=). */
    suspend fun listProducts(page: Int = 0, size: Int = 20): ProductPage {
        val response =
            apiClient.get("$baseUrl/api/v1/products?page=$page&size=$size")
        return Json.decodeFromString(ProductPage.serializer(), response.body?.string() ?: "{}")
    }

    /** Get a single active product by id (GET /api/v1/products/{id}). */
    suspend fun getProduct(id: String): Product {
        val response = apiClient.get("$baseUrl/api/v1/products/$id")
        return Json.decodeFromString(Product.serializer(), response.body?.string() ?: "{}")
    }
}
