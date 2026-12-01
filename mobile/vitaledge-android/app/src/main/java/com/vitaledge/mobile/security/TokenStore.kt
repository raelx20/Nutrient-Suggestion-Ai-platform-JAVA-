package com.vitaledge.mobile.security

/** Secure token storage backed by Android Keystore via EncryptedSharedPreferences. */
interface TokenStore {

    /** Returns the access token, or null if none. */
    val accessToken: String?

    /** Returns the refresh token, or null if none. */
    val refreshToken: String?

    /** Stores both tokens. */
    fun storeTokens(accessToken: String, refreshToken: String)

    /** Clears both tokens (logout). */
    fun clearTokens()

    /** Stores only the access token (used after refresh). */
    fun storeAccessToken(accessToken: String)
}
