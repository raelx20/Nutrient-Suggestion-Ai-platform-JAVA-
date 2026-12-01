package com.vitaledge.mobile.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitaledge.mobile.domain.auth.AuthRepository
import kotlinx.coroutines.launch

/**
 * ViewModel for the sign-in screen (N3).
 *
 * Delegates to {@link AuthRepository} (N2) which validates credentials against
 * {@code POST /api/v1/auth/login}, stores the access token in memory and the
 * refresh token in Keystore-backed storage.
 */
class AuthViewModel(private val authRepository: AuthRepository) : ViewModel() {

    var loginResult: AuthRepository.LoginResult? = null
        private set

    var isLoggingIn = false
        private set

    fun login(email: String, password: String) {
        viewModelScope.launch {
            isLoggingIn = true
            try {
                loginResult = authRepository.login(email, password)
            } finally {
                isLoggingIn = false
            }
        }
    }
}
