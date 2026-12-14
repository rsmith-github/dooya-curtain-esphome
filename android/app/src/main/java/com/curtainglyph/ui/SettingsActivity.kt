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
    private lateinit var credentialsManager: CredentialsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        credentialsManager = CredentialsManager(this)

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
        binding.editBroker.setText(credentialsManager.broker)
        binding.editPort.setText(credentialsManager.port.toString())
        binding.editUsername.setText(credentialsManager.username)
        binding.editPassword.setText(credentialsManager.password)
    }

    private fun saveSettings() {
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
        credentialsManager.broker = broker
        credentialsManager.port = port
        credentialsManager.username = username
        credentialsManager.password = password

        Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun resetToDefaults() {
        binding.editBroker.setText(MqttTopics.DEFAULT_BROKER)
        binding.editPort.setText(MqttTopics.DEFAULT_PORT.toString())
        binding.editUsername.setText("")
        binding.editPassword.setText("")
    }
}
