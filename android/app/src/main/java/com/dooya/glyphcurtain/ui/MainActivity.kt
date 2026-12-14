package com.dooya.glyphcurtain.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.dooya.glyphcurtain.R
import com.dooya.glyphcurtain.databinding.ActivityMainBinding
import com.dooya.glyphcurtain.mqtt.CurtainMqttClient
import com.dooya.glyphcurtain.mqtt.CurtainState
import com.dooya.glyphcurtain.mqtt.MqttCredentials
import com.dooya.glyphcurtain.mqtt.MqttTopics

/**
 * Main activity showing curtain status and control buttons.
 * Provides a simple phone-side UI for testing and monitoring.
 */
class MainActivity : AppCompatActivity(), CurtainMqttClient.Listener {
    
    private lateinit var binding: ActivityMainBinding
    private lateinit var credentials: MqttCredentials
    private var mqttClient: CurtainMqttClient? = null
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
        credentials = MqttCredentials(this)
        setupUI()
    }
    
    override fun onResume() {
        super.onResume()
        checkCredentialsAndConnect()
    }
    
    override fun onPause() {
        super.onPause()
        mqttClient?.setListener(null)
        mqttClient?.disconnect()
        mqttClient = null
    }
    
    private fun setupUI() {
        // Settings button
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        
        // Control buttons
        binding.btnOpen.setOnClickListener {
            mqttClient?.sendCommand(MqttTopics.CMD_OPEN)
        }
        
        binding.btnStop.setOnClickListener {
            mqttClient?.sendCommand(MqttTopics.CMD_STOP)
        }
        
        binding.btnClose.setOnClickListener {
            mqttClient?.sendCommand(MqttTopics.CMD_CLOSE)
        }
        
        // Configure button for when MQTT is not set up
        binding.btnConfigure.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        
        updateUIState(null)
    }
    
    private fun checkCredentialsAndConnect() {
        if (!credentials.isConfigured) {
            showNotConfigured()
            return
        }
        
        showConfigured()
        connectMqtt()
    }
    
    private fun showNotConfigured() {
        binding.layoutNotConfigured.visibility = View.VISIBLE
        binding.layoutConfigured.visibility = View.GONE
    }
    
    private fun showConfigured() {
        binding.layoutNotConfigured.visibility = View.GONE
        binding.layoutConfigured.visibility = View.VISIBLE
    }
    
    private fun connectMqtt() {
        updateConnectionStatus(connecting = true)
        
        mqttClient = CurtainMqttClient(this, credentials).apply {
            setListener(this@MainActivity)
            connect()
        }
    }
    
    private fun updateConnectionStatus(connecting: Boolean = false, connected: Boolean = false) {
        runOnUiThread {
            when {
                connecting -> {
                    binding.tvConnectionStatus.text = getString(R.string.status_connecting)
                    binding.connectionIndicator.setBackgroundColor(
                        ContextCompat.getColor(this, R.color.warning)
                    )
                }
                connected -> {
                    binding.tvConnectionStatus.text = getString(R.string.status_online)
                    binding.connectionIndicator.setBackgroundColor(
                        ContextCompat.getColor(this, R.color.success)
                    )
                }
                else -> {
                    binding.tvConnectionStatus.text = getString(R.string.status_disconnected)
                    binding.connectionIndicator.setBackgroundColor(
                        ContextCompat.getColor(this, R.color.error)
                    )
                }
            }
            
            // Enable/disable buttons based on connection
            val enabled = connected
            binding.btnOpen.isEnabled = enabled
            binding.btnStop.isEnabled = enabled
            binding.btnClose.isEnabled = enabled
        }
    }
    
    private fun updateUIState(state: CurtainState?) {
        runOnUiThread {
            if (state == null) {
                binding.tvPosition.text = getString(R.string.position_unknown)
                binding.tvMovement.text = ""
                binding.tvDeviceStatus.text = getString(R.string.status_offline)
                binding.curtainVisualization.setPosition(0, false)
                return@runOnUiThread
            }
            
            // Device online status
            binding.tvDeviceStatus.text = if (state.deviceOnline) {
                getString(R.string.status_online)
            } else {
                getString(R.string.status_offline)
            }
            
            // Position
            if (state.positionKnown) {
                binding.tvPosition.text = getString(R.string.position_format, state.position)
            } else {
                binding.tvPosition.text = getString(R.string.position_unknown)
            }
            
            // Movement state
            binding.tvMovement.text = when (state.movement) {
                CurtainState.Movement.OPENING -> getString(R.string.movement_opening)
                CurtainState.Movement.CLOSING -> getString(R.string.movement_closing)
                CurtainState.Movement.STOPPED -> getString(R.string.movement_stopped)
            }
            
            // Update visualization
            binding.curtainVisualization.setPosition(
                state.position,
                state.positionKnown
            )
            binding.curtainVisualization.setMoving(state.isMoving)
        }
    }
    
    // CurtainMqttClient.Listener implementation
    
    override fun onConnectionChanged(connected: Boolean) {
        updateConnectionStatus(connected = connected)
    }
    
    override fun onStateChanged(state: CurtainState) {
        updateUIState(state)
    }
    
    override fun onError(message: String) {
        runOnUiThread {
            binding.tvError.text = message
            binding.tvError.visibility = View.VISIBLE
        }
    }
}
