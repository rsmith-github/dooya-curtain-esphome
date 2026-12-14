package com.curtainglyph.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.curtainglyph.CurtainGlyphApp
import com.curtainglyph.databinding.ActivityMainBinding
import com.curtainglyph.model.CurtainCommand
import com.curtainglyph.model.CurtainState
import com.curtainglyph.mqtt.CredentialsManager
import com.curtainglyph.mqtt.CurtainMqttClient
import com.curtainglyph.mqtt.MqttConnectionService
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Main activity showing curtain status and control buttons.
 * Binds to MqttConnectionService while visible (onStart to onStop).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var credentialsManager: CredentialsManager? = null
    
    private var mqttService: MqttConnectionService? = null
    private var isBound = false
    private var lastError: String? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            mqttService = (service as MqttConnectionService.LocalBinder).getService()
            isBound = true
            observeState()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            mqttService = null
            isBound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Check for crash log first
        checkForCrashLog()

        // Initialize credentials manager safely
        try {
            credentialsManager = CredentialsManager.create(this)
        } catch (e: Exception) {
            showError("Failed to initialize: ${e.message}")
        }

        setupUI()
        checkCredentials()
    }

    override fun onStart() {
        super.onStart()
        if (credentialsManager?.hasCredentials == true) {
            bindToService()
        }
    }

    override fun onStop() {
        super.onStop()
        unbindFromService()
    }

    private fun checkForCrashLog() {
        if (CurtainGlyphApp.hasCrashLog(this)) {
            startActivity(Intent(this, CrashReportActivity::class.java))
        }
    }

    private fun setupUI() {
        binding.buttonSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.buttonOpen.setOnClickListener {
            mqttService?.sendCommand(CurtainCommand.OPEN)
        }

        binding.buttonStop.setOnClickListener {
            mqttService?.sendCommand(CurtainCommand.STOP)
        }

        binding.buttonClose.setOnClickListener {
            mqttService?.sendCommand(CurtainCommand.CLOSE)
        }

        binding.buttonActivateToy.setOnClickListener {
            openGlyphToysManager()
        }

        // Tap on connection status to retry
        binding.cardStatus.setOnClickListener {
            if (mqttService?.connectionState?.value != CurtainMqttClient.ConnectionState.CONNECTED) {
                mqttService?.reconnect()
                Toast.makeText(this, "Reconnecting...", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun checkCredentials() {
        val hasCredentials = credentialsManager?.hasCredentials == true
        
        if (!hasCredentials) {
            binding.cardNoCredentials.visibility = View.VISIBLE
            binding.cardStatus.visibility = View.GONE
            binding.cardControls.visibility = View.GONE
            binding.cardToyActivation.visibility = View.GONE
        } else {
            binding.cardNoCredentials.visibility = View.GONE
            binding.cardStatus.visibility = View.VISIBLE
            binding.cardControls.visibility = View.VISIBLE
            binding.cardToyActivation.visibility = View.VISIBLE
        }
    }

    private fun bindToService() {
        try {
            val intent = Intent(this, MqttConnectionService::class.java)
            bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            showError("Failed to bind service: ${e.message}")
        }
    }

    private fun unbindFromService() {
        if (isBound) {
            try {
                unbindService(serviceConnection)
            } catch (e: Exception) {
                // Ignore
            }
            isBound = false
            mqttService = null
        }
    }

    private fun observeState() {
        val service = mqttService ?: return

        lifecycleScope.launch {
            service.connectionState.collectLatest { state ->
                updateConnectionUI(state)
            }
        }

        lifecycleScope.launch {
            service.curtainState.collectLatest { state ->
                updateCurtainUI(state)
            }
        }

        lifecycleScope.launch {
            service.errorMessage.collectLatest { error ->
                if (error != null && error != lastError) {
                    lastError = error
                    showError(error)
                }
            }
        }
    }

    private fun updateConnectionUI(state: CurtainMqttClient.ConnectionState) {
        val (statusText, statusColor) = when (state) {
            CurtainMqttClient.ConnectionState.CONNECTED -> {
                lastError = null  // Clear error on successful connect
                "Connected" to getColor(android.R.color.holo_green_dark)
            }
            CurtainMqttClient.ConnectionState.CONNECTING -> 
                "Connecting..." to getColor(android.R.color.holo_orange_dark)
            CurtainMqttClient.ConnectionState.DISCONNECTED -> 
                "Disconnected" to getColor(android.R.color.darker_gray)
            CurtainMqttClient.ConnectionState.ERROR -> {
                // Show last error in status if available
                val errorText = lastError?.let { "Error: ${it.take(50)}" } ?: "Connection Error"
                errorText to getColor(android.R.color.holo_red_dark)
            }
        }
        
        binding.textConnectionStatus.text = statusText
        binding.textConnectionStatus.setTextColor(statusColor)
        binding.indicatorConnection.setColorFilter(statusColor)

        // Enable controls only when connected
        val enabled = state == CurtainMqttClient.ConnectionState.CONNECTED
        binding.buttonOpen.isEnabled = enabled
        binding.buttonStop.isEnabled = enabled
        binding.buttonClose.isEnabled = enabled
        
        // Show hint to tap for retry when in error state
        if (state == CurtainMqttClient.ConnectionState.ERROR || 
            state == CurtainMqttClient.ConnectionState.DISCONNECTED) {
            binding.textConnectionStatus.text = statusText + "\n(tap to retry)"
        }
    }

    private fun updateCurtainUI(state: CurtainState) {
        // Position display
        binding.textPosition.text = when {
            !state.online -> "Offline"
            !state.positionKnown || state.position == null -> "Unknown"
            else -> "${state.position}%"
        }

        // Movement status
        binding.textMovement.text = when (state.movement) {
            CurtainState.Movement.OPENING -> "Opening..."
            CurtainState.Movement.CLOSING -> "Closing..."
            CurtainState.Movement.STOPPED -> "Stopped"
        }

        // Device availability
        binding.textDeviceStatus.text = if (state.online) "Device Online" else "Device Offline"
        binding.textDeviceStatus.setTextColor(
            if (state.online) getColor(android.R.color.holo_green_dark)
            else getColor(android.R.color.darker_gray)
        )
    }

    private fun showError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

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
            // Fallback: open Nothing settings
            try {
                val intent = Intent(android.provider.Settings.ACTION_SETTINGS)
                startActivity(intent)
            } catch (e2: Exception) {
                binding.textToyHint.text = "Could not open Glyph settings. Please enable the toy manually in Settings > Glyph Interface > Manage Glyph Toys."
            }
        }
    }
}
