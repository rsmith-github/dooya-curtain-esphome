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
 * Tracks sync state to distinguish fresh data from stale cache.
 */
class CurtainMqttClient(
    private val credentialsManager: CredentialsManager?
) {
    private var client: MqttAsyncClient? = null
    
    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _curtainState = MutableStateFlow(CurtainState.UNKNOWN)
    val curtainState: StateFlow<CurtainState> = _curtainState.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()
    
    private val _syncState = MutableStateFlow(SyncState.NOT_SYNCED)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    // Cached state values from individual topic messages
    private var cachedPosition: String? = null
    private var cachedPositionKnown: String? = null
    private var cachedMovement: String? = null
    private var cachedAvailability: String? = null
    
    // Track when we connected and received first message
    private var connectTimeMs: Long = 0
    private var firstMessageReceivedMs: Long = 0
    private var messagesReceivedSinceConnect = 0

    enum class ConnectionState {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        ERROR
    }
    
    enum class SyncState {
        NOT_SYNCED,  // No fresh data since (re)connect
        SYNCING,     // Connected, waiting for retained messages
        SYNCED       // Fresh data received
    }

    private val callback = object : MqttCallbackExtended {
        override fun connectionLost(cause: Throwable?) {
            Log.w(TAG, "Connection lost", cause)
            _connectionState.value = ConnectionState.DISCONNECTED
            _syncState.value = SyncState.NOT_SYNCED
            _lastError.value = "Connection lost: ${cause?.message ?: "unknown reason"}"
            // Mark current state as stale
            _curtainState.value = _curtainState.value.markStale()
            updateCurtainState(online = false)
        }

        override fun messageArrived(topic: String, message: MqttMessage) {
            try {
                val payload = message.payload.decodeToString()
                Log.d(TAG, "Message: $topic = $payload")
                handleMessage(topic, payload)
            } catch (e: Exception) {
                Log.e(TAG, "Error handling message", e)
            }
        }

        override fun deliveryComplete(token: IMqttDeliveryToken?) {}

        override fun connectComplete(reconnect: Boolean, serverURI: String?) {
            Log.i(TAG, "Connected to $serverURI (reconnect=$reconnect)")
            connectTimeMs = System.currentTimeMillis()
            messagesReceivedSinceConnect = 0
            _connectionState.value = ConnectionState.CONNECTED
            _syncState.value = SyncState.SYNCING
            _lastError.value = null
            
            // Mark current state as stale until fresh data arrives
            _curtainState.value = _curtainState.value.markStale()
            
            subscribeToTopics()
        }
    }

    private fun handleMessage(topic: String, payload: String) {
        val now = System.currentTimeMillis()
        
        when (topic) {
            MqttTopics.CURTAIN_AVAILABILITY -> cachedAvailability = payload
            MqttTopics.CURTAIN_POSITION -> cachedPosition = payload
            MqttTopics.CURTAIN_POSITION_KNOWN -> cachedPositionKnown = payload
            MqttTopics.CURTAIN_MOVEMENT -> cachedMovement = payload
        }
        
        // Track messages for sync state
        messagesReceivedSinceConnect++
        if (firstMessageReceivedMs == 0L) {
            firstMessageReceivedMs = now
        }
        
        // After receiving messages, consider synced
        // (retained messages arrive quickly after subscribe)
        if (_syncState.value == SyncState.SYNCING && messagesReceivedSinceConnect >= 2) {
            Log.i(TAG, "Synced after $messagesReceivedSinceConnect messages")
            _syncState.value = SyncState.SYNCED
        }
        
        updateCurtainState(isFresh = true, timestamp = now)
    }

    private fun updateCurtainState(
        online: Boolean? = null,
        isFresh: Boolean = _syncState.value == SyncState.SYNCED,
        timestamp: Long = System.currentTimeMillis()
    ) {
        try {
            val newState = CurtainState.parse(
                position = cachedPosition,
                positionKnown = cachedPositionKnown,
                movement = cachedMovement,
                availability = online?.let { if (it) "online" else "offline" } ?: cachedAvailability,
                isFresh = isFresh,
                timestamp = timestamp
            )
            _curtainState.value = newState
        } catch (e: Exception) {
            Log.e(TAG, "Error updating curtain state", e)
        }
    }
    
    /** Force transition to synced state (e.g., after timeout) */
    fun forceSynced() {
        if (_syncState.value == SyncState.SYNCING) {
            Log.i(TAG, "Force-synced after timeout")
            _syncState.value = SyncState.SYNCED
            // Mark current cached state as fresh enough to act on
            _curtainState.value = _curtainState.value.copy(isFresh = true)
        }
    }

    suspend fun connect() = withContext(Dispatchers.IO) {
        val creds = credentialsManager
        if (creds == null) {
            Log.w(TAG, "No credentials manager")
            _connectionState.value = ConnectionState.ERROR
            _lastError.value = "Credentials not available"
            return@withContext
        }

        if (!creds.hasCredentials) {
            Log.w(TAG, "No credentials configured")
            _connectionState.value = ConnectionState.ERROR
            _lastError.value = "Please configure MQTT credentials in Settings"
            return@withContext
        }

        _connectionState.value = ConnectionState.CONNECTING
        _syncState.value = SyncState.NOT_SYNCED
        _lastError.value = null
        
        // Reset sync tracking
        connectTimeMs = 0
        firstMessageReceivedMs = 0
        messagesReceivedSinceConnect = 0

        try {
            // Disconnect existing client if any
            try {
                client?.disconnect()?.waitForCompletion(1000)
                client?.close()
            } catch (e: Exception) {
                Log.d(TAG, "Error closing previous client", e)
            }
            client = null

            val broker = creds.broker
            val port = creds.port
            val serverUri = "ssl://$broker:$port"
            val clientId = "curtain-glyph-${UUID.randomUUID().toString().take(8)}"

            Log.i(TAG, "Connecting to $serverUri as $clientId")

            client = MqttAsyncClient(serverUri, clientId, MemoryPersistence()).apply {
                setCallback(callback)
            }

            val options = MqttConnectOptions().apply {
                userName = creds.username
                password = creds.password.toCharArray()
                isCleanSession = true
                connectionTimeout = 30
                keepAliveInterval = 60
                isAutomaticReconnect = true
                socketFactory = getSSLSocketFactory()
            }

            client?.connect(options)?.waitForCompletion(30000)
            Log.i(TAG, "Connected successfully")

        } catch (e: MqttSecurityException) {
            Log.e(TAG, "Authentication failed", e)
            _connectionState.value = ConnectionState.ERROR
            _lastError.value = "Authentication failed: check username/password"
        } catch (e: MqttException) {
            Log.e(TAG, "MQTT connection failed", e)
            _connectionState.value = ConnectionState.ERROR
            _lastError.value = "Connection failed: ${e.message}"
        } catch (e: Exception) {
            Log.e(TAG, "Connection failed", e)
            _connectionState.value = ConnectionState.ERROR
            _lastError.value = "Connection error: ${e.message}"
        }
    }

    private fun subscribeToTopics() {
        try {
            client?.subscribe(MqttTopics.CURTAIN_STATE_WILDCARD, 1)
            Log.i(TAG, "Subscribed to ${MqttTopics.CURTAIN_STATE_WILDCARD}")
        } catch (e: Exception) {
            Log.e(TAG, "Subscribe failed", e)
            _lastError.value = "Subscribe failed: ${e.message}"
        }
    }

    suspend fun sendCommand(command: CurtainCommand) = withContext(Dispatchers.IO) {
        try {
            if (_connectionState.value != ConnectionState.CONNECTED) {
                Log.w(TAG, "Not connected, cannot send command")
                _lastError.value = "Not connected"
                return@withContext
            }

            val message = MqttMessage(command.payload.toByteArray()).apply {
                qos = 1
                isRetained = false
            }
            client?.publish(MqttTopics.CURTAIN_COMMAND, message)?.waitForCompletion(5000)
            Log.i(TAG, "Sent command: ${command.payload}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send command", e)
            _lastError.value = "Command failed: ${e.message}"
        }
    }

    fun disconnect() {
        try {
            _syncState.value = SyncState.NOT_SYNCED
            client?.disconnect()?.waitForCompletion(2000)
            client?.close()
            client = null
            _connectionState.value = ConnectionState.DISCONNECTED
            Log.i(TAG, "Disconnected")
        } catch (e: Exception) {
            Log.e(TAG, "Disconnect error", e)
        }
    }

    private fun getSSLSocketFactory(): SSLSocketFactory {
        val trustManagerFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trustManagerFactory.init(null as KeyStore?)
        
        val sslContext = SSLContext.getInstance("TLSv1.2")
        sslContext.init(null, trustManagerFactory.trustManagers, null)
        
        return sslContext.socketFactory
    }

    companion object {
        private const val TAG = "CurtainMqttClient"
    }
}
