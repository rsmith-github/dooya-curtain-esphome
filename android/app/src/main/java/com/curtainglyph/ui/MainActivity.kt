package com.curtainglyph.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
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
    private var powerManager: PowerManager? = null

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

        powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager

        checkForCrashLog()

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
        checkPowerSaveMode()
    }

    override fun onStop() {
        super.onStop()
        unbindFromService()
    }
    
    override fun onResume() {
        super.onResume()
        checkPowerSaveMode()
        checkBatteryOptimization()
    }

    private fun checkForCrashLog() {
        if (CurtainGlyphApp.hasCrashLog(this)) {
            startActivity(Intent(this, CrashReportActivity::class.java))
        }
    }
    
    private fun checkPowerSaveMode() {
        val isPowerSave = powerManager?.isPowerSaveMode == true
        if (isPowerSave) {
            binding.textPowerSaveWarning?.visibility = View.VISIBLE
            binding.textPowerSaveWarning?.text = "Battery Saver is ON - connection may be unstable"
        } else {
            binding.textPowerSaveWarning?.visibility = View.GONE
        }
    }
    
    private fun checkBatteryOptimization() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val packageName = packageName
            val isIgnoring = powerManager?.isIgnoringBatteryOptimizations(packageName) == true
            
            if (!isIgnoring) {
                binding.buttonBatteryOptimization?.visibility = View.VISIBLE
                binding.buttonBatteryOptimization?.setOnClickListener {
                    showBatteryOptimizationDialog()
                }
            } else {
                binding.buttonBatteryOptimization?.visibility = View.GONE
            }
        }
    }
    
    private fun showBatteryOptimizationDialog() {
        AlertDialog.Builder(this)
            .setTitle("Battery Optimization")
            .setMessage("To keep the curtain connection reliable, consider exempting this app from battery optimization. This may help if the connection drops when the screen is off.")
            .setPositiveButton("Open Settings") { _, _ ->
                try {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                } catch (e: Exception) {
                    // Fallback to general battery settings
                    try {
                        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    } catch (e2: Exception) {
                        Toast.makeText(this, "Could not open settings", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Not Now", null)
            .show()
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
            val state = mqttService?.connectionState?.value
            if (state != CurtainMqttClient.ConnectionState.CONNECTED) {
                mqttService?.triggerReconnect()
                Toast.makeText(this, "Reconnecting...", Toast.LENGTH_SHORT).show()
            }
        }
        
        // Long press to show connection log
        binding.cardStatus.setOnLongClickListener {
            showConnectionLog()
            true
        }
    }
    
    private fun showConnectionLog() {
        val log = mqttService?.connectionLog?.value ?: emptyList()
        val logText = if (log.isEmpty()) {
            "No connection events logged"
        } else {
            log.joinToString("\n")
        }
        
        AlertDialog.Builder(this)
            .setTitle("Connection Log")
            .setMessage(logText)
            .setPositiveButton("Close", null)
            .setNeutralButton("Copy") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val clip = android.content.ClipData.newPlainText("Connection Log", logText)
                clipboard.setPrimaryClip(clip)
                Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show()
            }
            .show()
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
                    updateErrorDisplay(error)
                }
            }
        }
        
        lifecycleScope.launch {
            service.syncState.collectLatest { state ->
                updateSyncUI(state)
            }
        }
    }

    private fun updateConnectionUI(state: CurtainMqttClient.ConnectionState) {
        val isPowerSave = powerManager?.isPowerSaveMode == true
        
        val (statusText, statusColor) = when (state) {
            CurtainMqttClient.ConnectionState.CONNECTED -> {
                lastError = null
                "Connected" to getColor(android.R.color.holo_green_dark)
            }
            CurtainMqttClient.ConnectionState.CONNECTING -> 
                "Connecting..." to getColor(android.R.color.holo_orange_dark)
            CurtainMqttClient.ConnectionState.DISCONNECTED -> {
                val reason = when {
                    isPowerSave -> "Disconnected (Battery Saver active)"
                    lastError != null -> "Disconnected"
                    else -> "Disconnected"
                }
                reason to getColor(android.R.color.darker_gray)
            }
            CurtainMqttClient.ConnectionState.ERROR -> {
                val errorText = lastError?.let { "Error: ${it.take(40)}" } ?: "Connection Error"
                errorText to getColor(android.R.color.holo_red_dark)
            }
        }
        
        binding.textConnectionStatus.text = statusText
        binding.textConnectionStatus.setTextColor(statusColor)
        binding.indicatorConnection.setColorFilter(statusColor)

        val enabled = state == CurtainMqttClient.ConnectionState.CONNECTED
        binding.buttonOpen.isEnabled = enabled
        binding.buttonStop.isEnabled = enabled
        binding.buttonClose.isEnabled = enabled
        
        if (state == CurtainMqttClient.ConnectionState.ERROR || 
            state == CurtainMqttClient.ConnectionState.DISCONNECTED) {
            binding.textConnectionHint?.visibility = View.VISIBLE
            binding.textConnectionHint?.text = "Tap to retry connection"
        } else {
            binding.textConnectionHint?.visibility = View.GONE
        }
    }
    
    private fun updateSyncUI(state: CurtainMqttClient.SyncState) {
        when (state) {
            CurtainMqttClient.SyncState.SYNCING -> {
                binding.textSyncStatus?.visibility = View.VISIBLE
                binding.textSyncStatus?.text = "Syncing state..."
            }
            else -> {
                binding.textSyncStatus?.visibility = View.GONE
            }
        }
    }
    
    private fun updateErrorDisplay(error: String) {
        binding.textLastError?.visibility = View.VISIBLE
        binding.textLastError?.text = error
        
        // Auto-hide after 10 seconds
        binding.textLastError?.postDelayed({
            binding.textLastError?.visibility = View.GONE
        }, 10000)
    }

    private fun updateCurtainUI(state: CurtainState) {
        binding.textPosition.text = when {
            !state.online -> "Offline"
            !state.positionKnown || state.position == null -> "Unknown"
            else -> "${state.position}%"
        }

        binding.textMovement.text = when (state.movement) {
            CurtainState.Movement.OPENING -> "Opening..."
            CurtainState.Movement.CLOSING -> "Closing..."
            CurtainState.Movement.STOPPED -> "Stopped"
        }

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
            try {
                val intent = Intent(android.provider.Settings.ACTION_SETTINGS)
                startActivity(intent)
            } catch (e2: Exception) {
                binding.textToyHint.text = "Could not open Glyph settings. Please enable the toy manually in Settings > Glyph Interface > Manage Glyph Toys."
            }
        }
    }
}
