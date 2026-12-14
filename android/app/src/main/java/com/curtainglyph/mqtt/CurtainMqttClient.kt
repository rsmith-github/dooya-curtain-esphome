package com.curtainglyph.mqtt

import android.util.Log
import com.curtainglyph.model.CurtainCommand
import com.curtainglyph.model.CurtainState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.util.UUID
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import java.security.KeyStore

/**
 * MQTT client for curtain control system.
 * Handles connection, subscription, and state updates.
 */
class CurtainMqttClient(
    private val credentialsManager: CredentialsManager
) {
    private var client: MqttAsyncClient? = null
    
    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _curtainState = MutableStateFlow(CurtainState.UNKNOWN)
    val curtainState: StateFlow<CurtainState> = _curtainState.asStateFlow()

    // Cached state values from individual topic messages
    private var cachedPosition: String? = null
    private var cachedPositionKnown: String? = null
    private var cachedMovement: String? = null
    private var cachedAvailability: String? = null

    enum class ConnectionState {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        ERROR
    }

    private val callback = object : MqttCallbackExtended {
        override fun connectionLost(cause: Throwable?) {
            Log.w(TAG, "Connection lost", cause)
            _connectionState.value = ConnectionState.DISCONNECTED
            updateCurtainState(online = false)
        }

        override fun messageArrived(topic: String, message: MqttMessage) {
            val payload = message.payload.decodeToString()
            Log.d(TAG, "Message: $topic = $payload")
            handleMessage(topic, payload)
        }

        override fun deliveryComplete(token: IMqttDeliveryToken?) {}

        override fun connectComplete(reconnect: Boolean, serverURI: String?) {
            Log.i(TAG, "Connected to $serverURI (reconnect=$reconnect)")
            _connectionState.value = ConnectionState.CONNECTED
            subscribeToTopics()
        }
    }

    private fun handleMessage(topic: String, payload: String) {
        when (topic) {
            MqttTopics.CURTAIN_AVAILABILITY -> cachedAvailability = payload
            MqttTopics.CURTAIN_POSITION -> cachedPosition = payload
            MqttTopics.CURTAIN_POSITION_KNOWN -> cachedPositionKnown = payload
            MqttTopics.CURTAIN_MOVEMENT -> cachedMovement = payload
        }
        updateCurtainState()
    }

    private fun updateCurtainState(online: Boolean? = null) {
        val newState = CurtainState.parse(
            position = cachedPosition,
            positionKnown = cachedPositionKnown,
            movement = cachedMovement,
            availability = online?.let { if (it) "online" else "offline" } ?: cachedAvailability
        )
        _curtainState.value = newState
    }

    suspend fun connect() = withContext(Dispatchers.IO) {
        if (!credentialsManager.hasCredentials) {
            Log.w(TAG, "No credentials configured")
            _connectionState.value = ConnectionState.ERROR
            return@withContext
        }

        _connectionState.value = ConnectionState.CONNECTING

        try {
            val broker = credentialsManager.broker
            val port = credentialsManager.port
            val serverUri = "ssl://$broker:$port"
            val clientId = "curtain-glyph-${UUID.randomUUID().toString().take(8)}"

            client = MqttAsyncClient(serverUri, clientId, MemoryPersistence()).apply {
                setCallback(callback)
            }

            val options = MqttConnectOptions().apply {
                userName = credentialsManager.username
                password = credentialsManager.password.toCharArray()
                isCleanSession = true
                connectionTimeout = 30
                keepAliveInterval = 60
                isAutomaticReconnect = true
                socketFactory = getSSLSocketFactory()
            }

            client?.connect(options)?.waitForCompletion()
            Log.i(TAG, "Connected successfully")

        } catch (e: Exception) {
            Log.e(TAG, "Connection failed", e)
            _connectionState.value = ConnectionState.ERROR
        }
    }

    private fun subscribeToTopics() {
        try {
            client?.subscribe(MqttTopics.CURTAIN_STATE_WILDCARD, 1)
            Log.i(TAG, "Subscribed to ${MqttTopics.CURTAIN_STATE_WILDCARD}")
        } catch (e: Exception) {
            Log.e(TAG, "Subscribe failed", e)
        }
    }

    suspend fun sendCommand(command: CurtainCommand) = withContext(Dispatchers.IO) {
        try {
            val message = MqttMessage(command.payload.toByteArray()).apply {
                qos = 1
                isRetained = false
            }
            client?.publish(MqttTopics.CURTAIN_COMMAND, message)?.waitForCompletion()
            Log.i(TAG, "Sent command: ${command.payload}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send command", e)
        }
    }

    fun disconnect() {
        try {
            client?.disconnect()
            client?.close()
            client = null
            _connectionState.value = ConnectionState.DISCONNECTED
            Log.i(TAG, "Disconnected")
        } catch (e: Exception) {
            Log.e(TAG, "Disconnect error", e)
        }
    }

    private fun getSSLSocketFactory(): SSLSocketFactory {
        // Use default trust store which includes DigiCert Global Root CA
        val trustManagerFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trustManagerFactory.init(null as KeyStore?)
        
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, trustManagerFactory.trustManagers, null)
        
        return sslContext.socketFactory
    }

    companion object {
        private const val TAG = "CurtainMqttClient"
    }
}
