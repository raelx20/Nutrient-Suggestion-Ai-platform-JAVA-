package com.vitaledge.mobile.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitaledge.mobile.domain.product.Product
import com.vitaledge.mobile.domain.product.ProductPage
import com.vitaledge.mobile.networking.ProductClient
import kotlinx.coroutines.launch

/**
 * ViewModel for the paginated product list screen (N3).
 *
 * Loads pages from {@code GET /api/v1/products} and appends them, exposing the
 * accumulated list plus loading/pagination state to the UI.
 */
class ProductListViewModel(private val productClient: ProductClient) : ViewModel() {

    var products: List<Product> = emptyList()
        private set

    var loading = false
        private set

    var page = 0
        private set

    var hasMore = true
        private set

    fun loadMore() {
        if (loading || !hasMore) return
        viewModelScope.launch {
            loading = true
            try {
                val currentPage = this@ProductListViewModel.page
                val result: ProductPage = productClient.listProducts(currentPage, 20)
                this@ProductListViewModel.products += result.content
                this@ProductListViewModel.hasMore = result.number < result.totalPages - 1
                this@ProductListViewModel.page = currentPage + 1
            } finally {
                loading = false
            }
        }
    }

    fun refresh() {
        products = emptyList()
        page = 0
        hasMore = true
        loadMore()
    }
}
