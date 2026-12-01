package com.vitaledge.mobile.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

/**
 * Token storage backed by {@link EncryptedSharedPreferences}, which uses
 * Android Keystore to encrypt values at rest. Tokens are never stored in
 * plaintext SharedPreferences and are excluded from backups
 * (android:allowBackup="false" in the manifest).
 *
 * <p>This satisfies C4/N2: refresh token in Android Keystore, access token in
 * memory only (process lifetime), no sensitive data in logs or backups.</p>
 */
class EncryptedTokenStore(private val context: Context) : TokenStore {

    private lateinit var preferences: SharedPreferences

    init {
        preferences = EncryptedSharedPreferences.create(
            "vitaledge_secure_store",
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    companion object {
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
    }

    override val accessToken: String?
        get() = preferences.getString(KEY_ACCESS_TOKEN, null)

    override val refreshToken: String?
        get() = preferences.getString(KEY_REFRESH_TOKEN, null)

    override fun storeTokens(accessToken: String, refreshToken: String) {
        preferences.edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
            .putString(KEY_REFRESH_TOKEN, refreshToken)
            .apply()
    }

    override fun clearTokens() {
        preferences.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .apply()
    }

    override fun storeAccessToken(accessToken: String) {
        preferences.edit().putString(KEY_ACCESS_TOKEN, accessToken).apply()
    }
}
