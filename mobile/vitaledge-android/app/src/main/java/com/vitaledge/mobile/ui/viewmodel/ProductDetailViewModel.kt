package com.vitaledge.mobile.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitaledge.mobile.domain.product.Product
import com.vitaledge.mobile.networking.ProductClient
import kotlinx.coroutines.launch

/**
 * ViewModel for the product detail screen (N3).
 *
 * Loads a single product from {@code GET /api/v1/products/{id}}.
 */
class ProductDetailViewModel(private val productClient: ProductClient) : ViewModel() {

    var product: Product? = null
        private set

    var loading = false
        private set

    fun load(id: String) {
        viewModelScope.launch {
            loading = true
            try {
                product = productClient.getProduct(id)
            } finally {
                loading = false
            }
        }
    }
}
