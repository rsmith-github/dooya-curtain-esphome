package com.dooya.glyphcurtain.ui

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.dooya.glyphcurtain.R
import com.dooya.glyphcurtain.databinding.ActivitySettingsBinding
import com.dooya.glyphcurtain.mqtt.MqttCredentials

/**
 * Settings activity for configuring MQTT connection credentials.
 * Credentials are stored securely using EncryptedSharedPreferences.
 */
class SettingsActivity : AppCompatActivity() {
    
    private lateinit var binding: ActivitySettingsBinding
    private lateinit var credentials: MqttCredentials
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
        credentials = MqttCredentials(this)
        setupUI()
        loadCurrentValues()
    }
    
    private fun setupUI() {
        // Back button
        binding.btnBack.setOnClickListener {
            finish()
        }
        
        // Save button
        binding.btnSave.setOnClickListener {
            saveSettings()
        }
        
        // Open Glyph Toys manager button
        binding.btnOpenGlyphToys.setOnClickListener {
            openGlyphToysManager()
        }
    }
    
    private fun loadCurrentValues() {
        binding.etHost.setText(credentials.host)
        binding.etPort.setText(credentials.port.toString())
        binding.etUsername.setText(credentials.username)
        binding.etPassword.setText(credentials.password)
    }
    
    private fun saveSettings() {
        val host = binding.etHost.text.toString().trim()
        val portStr = binding.etPort.text.toString().trim()
        val username = binding.etUsername.text.toString().trim()
        val password = binding.etPassword.text.toString()
        
        // Validate inputs
        if (host.isBlank() || portStr.isBlank() || username.isBlank() || password.isBlank()) {
            Toast.makeText(this, R.string.settings_error, Toast.LENGTH_SHORT).show()
            return
        }
        
        val port = portStr.toIntOrNull()
        if (port == null || port < 1 || port > 65535) {
            Toast.makeText(this, "Invalid port number", Toast.LENGTH_SHORT).show()
            return
        }
        
        // Save credentials
        credentials.save(host, port, username, password)
        
        Toast.makeText(this, R.string.settings_saved, Toast.LENGTH_SHORT).show()
        finish()
    }
    
    /**
     * Open the system Glyph Toys manager so the user can enable this toy.
     */
    private fun openGlyphToysManager() {
        try {
            val intent = Intent().apply {
                component = ComponentName(
                    "com.nothing.thirdparty",
                    "com.nothing.thirdparty.matrix.toys.manager.ToysManagerActivity"
                )
            }
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Could not open Glyph Toys manager. Please open it manually from Settings > Glyph Interface.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
