package com.curtainglyph.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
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
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var credentialsManager: CredentialsManager
    
    private var mqttService: MqttConnectionService? = null
    private var isBound = false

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

        credentialsManager = CredentialsManager(this)

        setupUI()
        checkCredentials()
    }

    override fun onStart() {
        super.onStart()
        if (credentialsManager.hasCredentials) {
            startAndBindService()
        }
    }

    override fun onStop() {
        super.onStop()
        if (isBound) {
            unbindService(serviceConnection)
            isBound = false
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
    }

    private fun checkCredentials() {
        if (!credentialsManager.hasCredentials) {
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

    private fun startAndBindService() {
        val intent = Intent(this, MqttConnectionService::class.java)
        startForegroundService(intent)
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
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
    }

    private fun updateConnectionUI(state: CurtainMqttClient.ConnectionState) {
        val (statusText, statusColor) = when (state) {
            CurtainMqttClient.ConnectionState.CONNECTED -> 
                "Connected" to getColor(android.R.color.holo_green_dark)
            CurtainMqttClient.ConnectionState.CONNECTING -> 
                "Connecting..." to getColor(android.R.color.holo_orange_dark)
            CurtainMqttClient.ConnectionState.DISCONNECTED -> 
                "Disconnected" to getColor(android.R.color.darker_gray)
            CurtainMqttClient.ConnectionState.ERROR -> 
                "Connection Error" to getColor(android.R.color.holo_red_dark)
        }
        
        binding.textConnectionStatus.text = statusText
        binding.textConnectionStatus.setTextColor(statusColor)
        binding.indicatorConnection.setColorFilter(statusColor)

        // Enable controls only when connected
        val enabled = state == CurtainMqttClient.ConnectionState.CONNECTED
        binding.buttonOpen.isEnabled = enabled
        binding.buttonStop.isEnabled = enabled
        binding.buttonClose.isEnabled = enabled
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
