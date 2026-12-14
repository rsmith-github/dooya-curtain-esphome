package com.dooya.glyphcurtain.mqtt

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Securely stores and retrieves MQTT credentials using EncryptedSharedPreferences.
 */
class MqttCredentials(context: Context) {
    
    companion object {
        private const val PREFS_NAME = "mqtt_credentials"
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        private const val KEY_USERNAME = "username"
        private const val KEY_PASSWORD = "password"
        
        // Default broker (pre-filled but credentials must be entered by user)
        const val DEFAULT_HOST = "se110229.ala.asia-southeast1.emqxsl.com"
        const val DEFAULT_PORT = 8883
    }
    
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()
    
    private val prefs = EncryptedSharedPreferences.create(
        context,
        PREFS_NAME,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    
    var host: String
        get() = prefs.getString(KEY_HOST, DEFAULT_HOST) ?: DEFAULT_HOST
        set(value) = prefs.edit().putString(KEY_HOST, value).apply()
    
    var port: Int
        get() = prefs.getInt(KEY_PORT, DEFAULT_PORT)
        set(value) = prefs.edit().putInt(KEY_PORT, value).apply()
    
    var username: String
        get() = prefs.getString(KEY_USERNAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_USERNAME, value).apply()
    
    var password: String
        get() = prefs.getString(KEY_PASSWORD, "") ?: ""
        set(value) = prefs.edit().putString(KEY_PASSWORD, value).apply()
    
    /**
     * Whether credentials have been configured.
     */
    val isConfigured: Boolean
        get() = username.isNotBlank() && password.isNotBlank()
    
    /**
     * Save all credentials at once.
     */
    fun save(host: String, port: Int, username: String, password: String) {
        prefs.edit()
            .putString(KEY_HOST, host)
            .putInt(KEY_PORT, port)
            .putString(KEY_USERNAME, username)
            .putString(KEY_PASSWORD, password)
            .apply()
    }
    
    /**
     * Clear all stored credentials.
     */
    fun clear() {
        prefs.edit().clear().apply()
    }
}
