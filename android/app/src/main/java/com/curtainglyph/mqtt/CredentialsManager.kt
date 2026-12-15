package com.curtainglyph.mqtt

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Securely stores MQTT credentials using EncryptedSharedPreferences.
 * Falls back to regular SharedPreferences if encryption fails (e.g., keystore issues).
 */
class CredentialsManager private constructor(
    private val prefs: SharedPreferences,
    val isEncrypted: Boolean
) {
    var broker: String
        get() = prefs.getString(KEY_BROKER, MqttTopics.DEFAULT_BROKER) ?: MqttTopics.DEFAULT_BROKER
        set(value) = prefs.edit().putString(KEY_BROKER, value).apply()

    var port: Int
        get() = prefs.getInt(KEY_PORT, MqttTopics.DEFAULT_PORT)
        set(value) = prefs.edit().putInt(KEY_PORT, value).apply()

    var username: String
        get() = prefs.getString(KEY_USERNAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_USERNAME, value).apply()

    var password: String
        get() = prefs.getString(KEY_PASSWORD, "") ?: ""
        set(value) = prefs.edit().putString(KEY_PASSWORD, value).apply()

    val hasCredentials: Boolean
        get() = username.isNotBlank() && password.isNotBlank()

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val TAG = "CredentialsManager"
        private const val PREFS_NAME = "curtain_glyph_credentials"
        private const val FALLBACK_PREFS_NAME = "curtain_glyph_credentials_fallback"
        private const val KEY_BROKER = "mqtt_broker"
        private const val KEY_PORT = "mqtt_port"
        private const val KEY_USERNAME = "mqtt_username"
        private const val KEY_PASSWORD = "mqtt_password"

        /**
         * Creates a CredentialsManager, using encrypted storage if available.
         * Falls back to unencrypted storage if keystore access fails.
         */
        fun create(context: Context): CredentialsManager {
            return try {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()

                val encryptedPrefs = EncryptedSharedPreferences.create(
                    context,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
                Log.i(TAG, "Using encrypted credential storage")
                CredentialsManager(encryptedPrefs, isEncrypted = true)
            } catch (e: Exception) {
                Log.w(TAG, "Encrypted storage failed, using fallback", e)
                val fallbackPrefs = context.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
                CredentialsManager(fallbackPrefs, isEncrypted = false)
            }
        }
    }
}
