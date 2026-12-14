package com.curtainglyph.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.content.ServiceConnection
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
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
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var credentialsManager: CredentialsManager? = null
    
    private var mqttService: MqttConnectionService? = null
    private var isBound = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            startAndBindServiceIfReady()
        } else {
            // Still try to start - notification may not show but service can work
            startAndBindServiceIfReady()
        }
    }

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
        requestNotificationPermissionAndStart()
    }

    override fun onStop() {
        super.onStop()
        if (isBound) {
            try {
                unbindService(serviceConnection)
            } catch (e: Exception) {
                // Ignore
            }
            isBound = false
        }
    }

    private fun checkForCrashLog() {
        if (CurtainGlyphApp.hasCrashLog(this)) {
            startActivity(Intent(this, CrashReportActivity::class.java))
        }
    }

    private fun requestNotificationPermissionAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            when {
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) 
                    == PackageManager.PERMISSION_GRANTED -> {
                    startAndBindServiceIfReady()
                }
                shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) -> {
                    // Show explanation then request
                    AlertDialog.Builder(this)
                        .setTitle("Notification Permission")
                        .setMessage("This app needs notification permission to run a background service for curtain control.")
                        .setPositiveButton("Grant") { _, _ ->
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        .setNegativeButton("Skip") { _, _ ->
                            startAndBindServiceIfReady()
                        }
                        .show()
                }
                else -> {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        } else {
            startAndBindServiceIfReady()
        }
    }

    private fun startAndBindServiceIfReady() {
        if (credentialsManager?.hasCredentials == true) {
            startAndBindService()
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

    private fun startAndBindService() {
        try {
            val intent = Intent(this, MqttConnectionService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            showError("Failed to start service: ${e.message}")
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
                if (error != null) {
                    showError(error)
                    service.clearError()
                }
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
