package com.dooya.glyphcurtain.mqtt

import android.content.Context
import android.util.Log
import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import kotlin.concurrent.thread

/**
 * MQTT client for connecting to EMQX broker and managing curtain state.
 * Uses TLS with DigiCert Global Root CA for secure connection.
 */
class CurtainMqttClient(
    private val context: Context,
    private val credentials: MqttCredentials
) {
    companion object {
        private const val TAG = "CurtainMqttClient"
        private const val QOS = 1
        private const val CONNECT_TIMEOUT_SEC = 15
        private const val KEEP_ALIVE_INTERVAL_SEC = 60
    }
    
    interface Listener {
        fun onConnectionChanged(connected: Boolean)
        fun onStateChanged(state: CurtainState)
        fun onError(message: String)
    }
    
    private var client: MqttAsyncClient? = null
    private var listener: Listener? = null
    private var currentState = CurtainState()
    
    val isConnected: Boolean
        get() = client?.isConnected == true
    
    val state: CurtainState
        get() = currentState
    
    fun setListener(listener: Listener?) {
        this.listener = listener
    }
    
    /**
     * Connect to the MQTT broker.
     */
    fun connect() {
        if (!credentials.isConfigured) {
            listener?.onError("MQTT credentials not configured")
            return
        }
        
        thread {
            try {
                disconnect()
                
                val serverUri = "ssl://${credentials.host}:${credentials.port}"
                val clientId = "glyph-curtain-${System.currentTimeMillis()}"
                
                client = MqttAsyncClient(serverUri, clientId, MemoryPersistence()).apply {
                    setCallback(mqttCallback)
                }
                
                val options = MqttConnectOptions().apply {
                    isCleanSession = true
                    connectionTimeout = CONNECT_TIMEOUT_SEC
                    keepAliveInterval = KEEP_ALIVE_INTERVAL_SEC
                    userName = credentials.username
                    password = credentials.password.toCharArray()
                    socketFactory = createSslSocketFactory()
                    isAutomaticReconnect = true
                }
                
                Log.d(TAG, "Connecting to $serverUri...")
                client?.connect(options)?.waitForCompletion()
                Log.d(TAG, "Connected successfully")
                
            } catch (e: Exception) {
                Log.e(TAG, "Connection failed: ${e.message}", e)
                listener?.onError("Connection failed: ${e.message}")
                listener?.onConnectionChanged(false)
            }
        }
    }
    
    /**
     * Disconnect from the MQTT broker.
     */
    fun disconnect() {
        try {
            client?.let { mqttClient ->
                if (mqttClient.isConnected) {
                    mqttClient.disconnect()?.waitForCompletion(2000)
                }
                mqttClient.close()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error during disconnect: ${e.message}")
        } finally {
            client = null
            currentState = CurtainState()
        }
    }
    
    /**
     * Send a command to the curtain (OPEN/STOP/CLOSE).
     */
    fun sendCommand(command: String) {
        if (!isConnected) {
            listener?.onError("Not connected to broker")
            return
        }
        
        thread {
            try {
                val message = MqttMessage(command.toByteArray()).apply {
                    qos = QOS
                    isRetained = false
                }
                client?.publish(MqttTopics.CURTAIN_COMMAND, message)?.waitForCompletion()
                Log.d(TAG, "Sent command: $command")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send command: ${e.message}", e)
                listener?.onError("Failed to send command: ${e.message}")
            }
        }
    }
    
    /**
     * Send the toggle command based on current state.
     */
    fun toggle() {
        val command = currentState.getToggleCommand()
        Log.d(TAG, "Toggle action - sending $command (state: pos=${currentState.position}, known=${currentState.positionKnown}, moving=${currentState.movement})")
        sendCommand(command)
    }
    
    private val mqttCallback = object : MqttCallbackExtended {
        override fun connectComplete(reconnect: Boolean, serverURI: String) {
            Log.d(TAG, "Connection complete (reconnect=$reconnect)")
            listener?.onConnectionChanged(true)
            subscribe()
        }
        
        override fun connectionLost(cause: Throwable?) {
            Log.w(TAG, "Connection lost: ${cause?.message}")
            listener?.onConnectionChanged(false)
        }
        
        override fun messageArrived(topic: String, message: MqttMessage) {
            val payload = String(message.payload)
            Log.d(TAG, "Message received - topic: $topic, payload: $payload")
            handleMessage(topic, payload)
        }
        
        override fun deliveryComplete(token: IMqttDeliveryToken?) {
            // Not needed for this use case
        }
    }
    
    private fun subscribe() {
        try {
            // Use wildcard subscription to stay under EMQX 10-sub limit
            client?.subscribe(MqttTopics.CURTAIN_WILDCARD, QOS)?.waitForCompletion()
            Log.d(TAG, "Subscribed to ${MqttTopics.CURTAIN_WILDCARD}")
        } catch (e: Exception) {
            Log.e(TAG, "Subscribe failed: ${e.message}", e)
            listener?.onError("Subscribe failed: ${e.message}")
        }
    }
    
    private fun handleMessage(topic: String, payload: String) {
        currentState = when (topic) {
            MqttTopics.CURTAIN_AVAILABILITY -> {
                currentState.copy(
                    deviceOnline = payload == MqttTopics.AVAILABILITY_ONLINE
                )
            }
            MqttTopics.CURTAIN_POSITION -> {
                currentState.copy(
                    position = payload.toIntOrNull() ?: currentState.position
                )
            }
            MqttTopics.CURTAIN_POSITION_KNOWN -> {
                currentState.copy(
                    positionKnown = payload == MqttTopics.POSITION_KNOWN_TRUE
                )
            }
            MqttTopics.CURTAIN_MOVEMENT -> {
                currentState.copy(
                    movement = CurtainState.Movement.fromString(payload)
                )
            }
            MqttTopics.CURTAIN_MOVEMENT_START_MS -> {
                currentState.copy(
                    movementStartMs = payload.toLongOrNull()
                )
            }
            else -> currentState
        }
        
        listener?.onStateChanged(currentState)
    }
    
    /**
     * Create SSL socket factory with DigiCert Global Root CA for EMQX Cloud.
     */
    private fun createSslSocketFactory(): SSLSocketFactory {
        // Load the DigiCert Global Root CA certificate
        val certInputStream: InputStream = context.assets.open("digicert_global_root_ca.crt")
        val cf = CertificateFactory.getInstance("X.509")
        val ca: X509Certificate = certInputStream.use {
            cf.generateCertificate(it) as X509Certificate
        }
        
        // Create a KeyStore containing the CA
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("ca", ca)
        }
        
        // Create TrustManager that trusts the CA
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }
        
        // Create SSL context
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, tmf.trustManagers, null)
        }
        
        return sslContext.socketFactory
    }
}
