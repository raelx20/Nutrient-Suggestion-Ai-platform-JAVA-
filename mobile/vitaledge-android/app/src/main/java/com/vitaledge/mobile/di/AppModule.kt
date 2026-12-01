package com.vitaledge.mobile.di

import com.vitaledge.mobile.domain.auth.AuthRepository
import com.vitaledge.mobile.networking.ApiClient
import com.vitaledge.mobile.networking.ProductClient
import com.vitaledge.mobile.security.EncryptedTokenStore
import com.vitaledge.mobile.security.TokenStore
import com.vitaledge.mobile.ui.viewmodel.AuthViewModel
import com.vitaledge.mobile.ui.viewmodel.ProductDetailViewModel
import com.vitaledge.mobile.ui.viewmodel.ProductListViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.dsl.single
import org.koin.androidx.viewmodel.dsl.viewModel

/**
 * Base URL of the local backend used during N3 development. Points at the
 * Android emulator's loopback (10.0.2.2) so the app can reach the backend
 * running on the development machine. Production builds must use the
 * configured production origin over HTTPS (see D7 / R6).
 */
private const val API_BASE_URL = "http://10.0.2.2:8080"

/** Koin module wiring the N3 vertical slice. */
val appModule: Module = module {

    single<TokenStore> { EncryptedTokenStore(androidContext()) }

    single<CoroutineScope> {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    single {
        ApiClient(
            baseUrl = API_BASE_URL,
            tokenStore = get(),
            authRepository = get()
        )
    }

    single {
        AuthRepository(
            apiClient = get(),
            tokenStore = get(),
            scope = get()
        )
    }

    single { ProductClient(baseUrl = API_BASE_URL, apiClient = get()) }

    viewModel { AuthViewModel(authRepository = get()) }
    viewModel { ProductListViewModel(productClient = get()) }
    viewModel { ProductDetailViewModel(productClient = get()) }
}
