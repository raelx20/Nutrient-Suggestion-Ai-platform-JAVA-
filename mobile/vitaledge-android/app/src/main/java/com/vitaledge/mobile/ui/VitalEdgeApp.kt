package com.vitaledge.mobile.ui

/**
 * Root navigation container for the N3 vertical slice.
 *
 * Placeholder until the Compose toolchain is available in the build
 * environment. When available, implement navigation between:
 *   - SignInScreen (AuthViewModel -> POST /api/v1/auth/login)
 *   - ProductListScreen (ProductListViewModel -> GET /api/v1/products)
 *   - ProductDetailScreen (ProductDetailViewModel -> GET /api/v1/products/{id})
 */

/** Navigation destinations for the N3 slice. */
sealed class Screen {
    object SignIn : Screen()
    object ProductList : Screen()
    data class ProductDetail(val id: String) : Screen()
}
