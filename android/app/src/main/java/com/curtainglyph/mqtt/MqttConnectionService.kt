package com.curtainglyph.mqtt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.curtainglyph.R
import com.curtainglyph.model.CurtainCommand
import com.curtainglyph.model.CurtainState
import com.curtainglyph.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.StateFlow

/**
 * Foreground service that maintains the MQTT connection.
 * Runs when the Glyph Toy is active or the app is in use.
 */
class MqttConnectionService : Service() {

    private val binder = LocalBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    
    private lateinit var credentialsManager: CredentialsManager
    private lateinit var mqttClient: CurtainMqttClient

    val connectionState: StateFlow<CurtainMqttClient.ConnectionState>
        get() = mqttClient.connectionState

    val curtainState: StateFlow<CurtainState>
        get() = mqttClient.curtainState

    inner class LocalBinder : Binder() {
        fun getService(): MqttConnectionService = this@MqttConnectionService
    }

    override fun onCreate() {
        super.onCreate()
        credentialsManager = CredentialsManager(this)
        mqttClient = CurtainMqttClient(credentialsManager)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, createNotification())
        
        scope.launch {
            mqttClient.connect()
        }
        
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        super.onDestroy()
        mqttClient.disconnect()
        scope.cancel()
    }

    fun connect() {
        scope.launch {
            mqttClient.connect()
        }
    }

    fun disconnect() {
        mqttClient.disconnect()
    }

    fun sendCommand(command: CurtainCommand) {
        scope.launch {
            mqttClient.sendCommand(command)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Curtain Control",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "MQTT connection for curtain control"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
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
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "curtain_mqtt_channel"
        private const val NOTIFICATION_ID = 1
    }
}
