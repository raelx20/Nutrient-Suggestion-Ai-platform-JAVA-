package com.vitaledge.mobile.domain.product

import kotlinx.serialization.Serializable

/**
 * Domain model for a product, mirroring the backend {@link ProductResponse}
 * (GET /api/v1/products and GET /api/v1/products/{id}).
 *
 * Fields use the same names as the JSON produced by the backend (camelCase),
 * so kotlinx.serialization can map them without custom serializers.
 */
@Serializable
data class Product(
    val id: String,
    val name: String,
    val sku: String,
    val category: String?,
    val ageGroup: String?,
    val status: String?,
    val description: String?,
    val allergens: List<String> = emptyList(),
    val dietaryTags: List<String> = emptyList(),
    val createdAt: String?,
    val updatedAt: String?
)

/**
 * Paginated product list, mirroring the Spring {@code Page} envelope returned by
 * GET /api/v1/products ({@code content, totalElements, totalPages, number, size}).
 */
@Serializable
data class ProductPage(
    val content: List<Product> = emptyList(),
    val totalElements: Int = 0,
    val totalPages: Int = 0,
    val number: Int = 0,
    val size: Int = 0
)
