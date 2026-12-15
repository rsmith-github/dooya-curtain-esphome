package com.curtainglyph.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.curtainglyph.databinding.ActivitySettingsBinding
import com.curtainglyph.mqtt.CredentialsManager
import com.curtainglyph.mqtt.MqttTopics

/**
 * Settings activity for configuring MQTT credentials.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var credentialsManager: CredentialsManager? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        try {
            credentialsManager = CredentialsManager.create(this)
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to initialize: ${e.message}", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        setupUI()
        loadCurrentSettings()
    }

    private fun setupUI() {
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "MQTT Settings"

        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        binding.buttonSave.setOnClickListener {
            saveSettings()
        }

        binding.buttonReset.setOnClickListener {
            resetToDefaults()
        }
    }

    private fun loadCurrentSettings() {
        val creds = credentialsManager ?: return
        binding.editBroker.setText(creds.broker)
        binding.editPort.setText(creds.port.toString())
        binding.editUsername.setText(creds.username)
        binding.editPassword.setText(creds.password)
        
        // Note: If encryption failed, credentials are stored unencrypted
        // This is logged but not shown in UI to avoid confusion
    }

    private fun saveSettings() {
        val creds = credentialsManager
        if (creds == null) {
            Toast.makeText(this, "Settings not available", Toast.LENGTH_SHORT).show()
            return
        }

        val broker = binding.editBroker.text.toString().trim()
        val portStr = binding.editPort.text.toString().trim()
        val username = binding.editUsername.text.toString().trim()
        val password = binding.editPassword.text.toString()

        // Validation
        if (broker.isBlank()) {
            binding.editBroker.error = "Broker address is required"
            return
        }

        val port = portStr.toIntOrNull()
        if (port == null || port < 1 || port > 65535) {
            binding.editPort.error = "Valid port number required (1-65535)"
            return
        }

        if (username.isBlank()) {
            binding.editUsername.error = "Username is required"
            return
        }

        if (password.isBlank()) {
            binding.editPassword.error = "Password is required"
            return
        }

        // Save credentials
        try {
            creds.broker = broker
            creds.port = port
            creds.username = username
            creds.password = password

            Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to save: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun resetToDefaults() {
        binding.editBroker.setText(MqttTopics.DEFAULT_BROKER)
        binding.editPort.setText(MqttTopics.DEFAULT_PORT.toString())
        binding.editUsername.setText("")
        binding.editPassword.setText("")
    }
}
