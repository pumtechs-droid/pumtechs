package com.pumtechs.guard.secure

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom

class PumGuardSecureStore private constructor(private val prefs: SharedPreferences) {
    companion object {
        private const val NAME = "pum_guard_secure"
        fun from(context: Context): PumGuardSecureStore {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val prefs = EncryptedSharedPreferences.create(
                context, NAME, masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            return PumGuardSecureStore(prefs)
        }
    }

    fun smsSecret(): String? = prefs.getString("sms_secret", null)
    fun ensureSmsSecret(): String {
        prefs.getString("sms_secret", null)?.let { return it }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val secret = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString("sms_secret", secret).apply()
        return secret
    }

    fun setSession(access: String, refresh: String?) {
        prefs.edit().putString("access_token", access)
            .putString("refresh_token", refresh).apply()
    }
    fun accessToken(): String? = prefs.getString("access_token", null)
    fun refreshToken(): String? = prefs.getString("refresh_token", null)
    fun clearSession() { prefs.edit().remove("access_token").remove("refresh_token").apply() }

    fun setLostMode(enabled: Boolean) { prefs.edit().putBoolean("is_lost_mode", enabled).apply() }
    fun isLostMode(): Boolean = prefs.getBoolean("is_lost_mode", false)
    fun setLostToken(token: String?, expiresAt: String? = null) { prefs.edit().putString("lost_token", token).putString("lost_token_expires_at", expiresAt).apply() }
    fun lostTokenExpiresAt(): String? = prefs.getString("lost_token_expires_at", null)
    fun lostToken(): String? = prefs.getString("lost_token", null)

    fun setApiConfig(apiUrl: String, apiKey: String, deviceId: String) {
        prefs.edit().putString("api_url", apiUrl.trimEnd('/'))
            .putString("api_key", apiKey).putString("device_id", deviceId).apply()
    }
    fun apiUrl(): String? = prefs.getString("api_url", null)
    fun apiKey(): String? = prefs.getString("api_key", null)
    fun deviceId(): String? = prefs.getString("device_id", null)

    @Synchronized
    fun consumeSmsTimestamp(timestamp: Long): Boolean {
        val previous = prefs.getLong("last_sms_timestamp", 0)
        if (timestamp <= previous) return false
        return prefs.edit().putLong("last_sms_timestamp", timestamp).commit()
    }
}

