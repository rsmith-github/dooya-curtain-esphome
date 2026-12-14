package com.curtainglyph.mqtt

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.curtainglyph.R
import com.curtainglyph.model.CurtainCommand
import com.curtainglyph.model.CurtainState
import com.curtainglyph.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Foreground service that maintains the MQTT connection.
 * Runs when the Glyph Toy is active or the app is in use.
 */
class MqttConnectionService : Service() {

    private val binder = LocalBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    
    private var credentialsManager: CredentialsManager? = null
    private var mqttClient: CurtainMqttClient? = null
    
    // Expose state flows that are safe to access before onCreate
    private val _connectionState = MutableStateFlow(CurtainMqttClient.ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<CurtainMqttClient.ConnectionState> = _connectionState.asStateFlow()

    private val _curtainState = MutableStateFlow(CurtainState.UNKNOWN)
    val curtainState: StateFlow<CurtainState> = _curtainState.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    inner class LocalBinder : Binder() {
        fun getService(): MqttConnectionService = this@MqttConnectionService
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "Service onCreate")
        
        try {
            credentialsManager = CredentialsManager.create(this)
            mqttClient = CurtainMqttClient(credentialsManager!!)
            
            // Forward state from MQTT client to our exposed flows
            scope.launch {
                mqttClient?.connectionState?.collect { state ->
                    _connectionState.value = state
                }
            }
            scope.launch {
                mqttClient?.curtainState?.collect { state ->
                    _curtainState.value = state
                }
            }
            
            createNotificationChannel()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize service", e)
            _errorMessage.value = "Service initialization failed: ${e.message}"
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "Service onStartCommand")
        
        try {
            // Create notification channel first (required before startForeground)
            createNotificationChannel()
            
            // Check notification permission on Android 13+
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) 
                    != PackageManager.PERMISSION_GRANTED) {
                    Log.w(TAG, "POST_NOTIFICATIONS permission not granted")
                    // Continue anyway - notification may not show but service can still run
                }
            }
            
            // Start foreground immediately to avoid ANR
            startForeground(NOTIFICATION_ID, createNotification())
            
            // Connect to MQTT in background
            scope.launch {
                try {
                    mqttClient?.connect()
                } catch (e: Exception) {
                    Log.e(TAG, "MQTT connect failed", e)
                    _errorMessage.value = "Connection failed: ${e.message}"
                    _connectionState.value = CurtainMqttClient.ConnectionState.ERROR
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "onStartCommand failed", e)
            _errorMessage.value = "Service start failed: ${e.message}"
            // Try to stop gracefully
            stopSelf()
        }
        
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder {
        Log.i(TAG, "Service onBind")
        return binder
    }

    override fun onDestroy() {
        Log.i(TAG, "Service onDestroy")
        super.onDestroy()
        try {
            mqttClient?.disconnect()
        } catch (e: Exception) {
            Log.e(TAG, "Error during disconnect", e)
        }
        scope.cancel()
    }

    fun connect() {
        scope.launch {
            try {
                mqttClient?.connect()
            } catch (e: Exception) {
                Log.e(TAG, "Connect failed", e)
                _errorMessage.value = "Connection failed: ${e.message}"
            }
        }
    }

    fun disconnect() {
        try {
            mqttClient?.disconnect()
        } catch (e: Exception) {
            Log.e(TAG, "Disconnect failed", e)
        }
    }

    fun sendCommand(command: CurtainCommand) {
        scope.launch {
            try {
                mqttClient?.sendCommand(command)
            } catch (e: Exception) {
                Log.e(TAG, "Send command failed", e)
                _errorMessage.value = "Command failed: ${e.message}"
            }
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Curtain Control",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "MQTT connection for curtain control"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Curtain Control")
            .setContentText("Connected to curtain system")
            .setSmallIcon(R.drawable.ic_curtain)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val TAG = "MqttConnectionService"
        private const val CHANNEL_ID = "curtain_mqtt_channel"
        private const val NOTIFICATION_ID = 1
    }
}
