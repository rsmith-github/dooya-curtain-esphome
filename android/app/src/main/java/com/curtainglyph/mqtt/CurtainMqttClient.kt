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
    
    // Connection history for debugging
    private val _connectionLog = MutableStateFlow<List<String>>(emptyList())
    val connectionLog: StateFlow<List<String>> = _connectionLog.asStateFlow()

    // Cached state values from individual topic messages
    private var cachedPosition: String? = null
    private var cachedPositionKnown: String? = null
    private var cachedMovement: String? = null
    private var cachedAvailability: String? = null
    
    // Track when we connected and received first message
    private var connectTimeMs: Long = 0
    private var firstMessageReceivedMs: Long = 0
    private var messagesReceivedSinceConnect = 0
    
    // Reconnection state
    @Volatile private var shouldReconnect = false
    private var reconnectAttempts = 0
    private var lastConnectAttemptMs: Long = 0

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
    
    private fun log(message: String) {
        val timestamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date())
        val entry = "[$timestamp] $message"
        Log.i(TAG, message)
        _connectionLog.value = (_connectionLog.value + entry).takeLast(50)
    }

    private val callback = object : MqttCallbackExtended {
        override fun connectionLost(cause: Throwable?) {
            log("Connection lost: ${cause?.message ?: "unknown"}")
            _connectionState.value = ConnectionState.DISCONNECTED
            _syncState.value = SyncState.NOT_SYNCED
            _lastError.value = "Connection lost: ${cause?.message ?: "unknown reason"}"
            _curtainState.value = _curtainState.value.markStale()
            updateCurtainState(online = false)
            
            // Note: Paho auto-reconnect is enabled but we also track state
            // If shouldReconnect is true, reconnectIfNeeded() will be called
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
            log("Connected to $serverURI (reconnect=$reconnect)")
            connectTimeMs = System.currentTimeMillis()
            messagesReceivedSinceConnect = 0
            reconnectAttempts = 0
            _connectionState.value = ConnectionState.CONNECTED
            _syncState.value = SyncState.SYNCING
            _lastError.value = null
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
        
        messagesReceivedSinceConnect++
        if (firstMessageReceivedMs == 0L) {
            firstMessageReceivedMs = now
        }
        
        if (_syncState.value == SyncState.SYNCING && messagesReceivedSinceConnect >= 2) {
            log("Synced after $messagesReceivedSinceConnect messages")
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
    
    fun forceSynced() {
        if (_syncState.value == SyncState.SYNCING) {
            log("Force-synced after timeout")
            _syncState.value = SyncState.SYNCED
            _curtainState.value = _curtainState.value.copy(isFresh = true)
        }
    }
    
    /** Check if connected and working */
    fun isConnected(): Boolean = client?.isConnected == true
    
    /** Enable/disable automatic reconnection attempts */
    fun setShouldReconnect(enable: Boolean) {
        shouldReconnect = enable
        if (enable) {
            log("Auto-reconnect enabled")
        } else {
            log("Auto-reconnect disabled")
            reconnectAttempts = 0
        }
    }
    
    /** Calculate backoff delay for reconnection */
    private fun getReconnectDelayMs(): Long {
        // Exponential backoff: 1s, 2s, 4s, 8s, 15s max
        val baseDelay = 1000L
        val maxDelay = 15000L
        val delay = (baseDelay * (1 shl reconnectAttempts.coerceAtMost(4))).coerceAtMost(maxDelay)
        return delay
    }
    
    /** Check if enough time has passed for a reconnect attempt */
    fun canAttemptReconnect(): Boolean {
        if (!shouldReconnect) return false
        if (_connectionState.value == ConnectionState.CONNECTING) return false
        if (_connectionState.value == ConnectionState.CONNECTED) return false
        
        val timeSinceLastAttempt = System.currentTimeMillis() - lastConnectAttemptMs
        return timeSinceLastAttempt >= getReconnectDelayMs()
    }

    suspend fun connect() = withContext(Dispatchers.IO) {
        val creds = credentialsManager
        if (creds == null) {
            log("No credentials manager")
            _connectionState.value = ConnectionState.ERROR
            _lastError.value = "Credentials not available"
            return@withContext
        }

        if (!creds.hasCredentials) {
            log("No credentials configured")
            _connectionState.value = ConnectionState.ERROR
            _lastError.value = "Please configure MQTT credentials in Settings"
            return@withContext
        }
        
        // Check if already connected
        if (client?.isConnected == true) {
            log("Already connected, skipping connect")
            return@withContext
        }

        lastConnectAttemptMs = System.currentTimeMillis()
        _connectionState.value = ConnectionState.CONNECTING
        _syncState.value = SyncState.NOT_SYNCED
        _lastError.value = null
        
        connectTimeMs = 0
        firstMessageReceivedMs = 0
        messagesReceivedSinceConnect = 0

        try {
            // Disconnect existing client if any
            try {
                client?.disconnectForcibly(1000, 1000)
                client?.close(true)
            } catch (e: Exception) {
                Log.d(TAG, "Error closing previous client", e)
            }
            client = null

            val broker = creds.broker
            val port = creds.port
            val serverUri = "ssl://$broker:$port"
            val clientId = "curtain-glyph-${UUID.randomUUID().toString().take(8)}"

            log("Connecting to $serverUri (attempt ${reconnectAttempts + 1})")

            client = MqttAsyncClient(serverUri, clientId, MemoryPersistence()).apply {
                setCallback(callback)
            }

            val options = MqttConnectOptions().apply {
                userName = creds.username
                password = creds.password.toCharArray()
                isCleanSession = true
                connectionTimeout = 15
                keepAliveInterval = 30
                isAutomaticReconnect = true
                socketFactory = getSSLSocketFactory()
                // Set max reconnect delay for Paho's auto-reconnect
                maxReconnectDelay = 15000
            }

            client?.connect(options)?.waitForCompletion(20000)
            log("Connected successfully")
            reconnectAttempts = 0

        } catch (e: MqttSecurityException) {
            log("Auth failed: ${e.message}")
            _connectionState.value = ConnectionState.ERROR
            _lastError.value = "Authentication failed: check username/password"
            reconnectAttempts++
        } catch (e: MqttException) {
            log("MQTT error: ${e.message}")
            _connectionState.value = ConnectionState.ERROR
            _lastError.value = "Connection failed: ${e.message}"
            reconnectAttempts++
        } catch (e: Exception) {
            log("Error: ${e.message}")
            _connectionState.value = ConnectionState.ERROR
            _lastError.value = "Connection error: ${e.message}"
            reconnectAttempts++
        }
    }

    private fun subscribeToTopics() {
        try {
            client?.subscribe(MqttTopics.CURTAIN_STATE_WILDCARD, 1)
            log("Subscribed to ${MqttTopics.CURTAIN_STATE_WILDCARD}")
        } catch (e: Exception) {
            log("Subscribe failed: ${e.message}")
            _lastError.value = "Subscribe failed: ${e.message}"
        }
    }

    suspend fun sendCommand(command: CurtainCommand) = withContext(Dispatchers.IO) {
        try {
            if (_connectionState.value != ConnectionState.CONNECTED) {
                log("Not connected, cannot send ${command.payload}")
                _lastError.value = "Not connected"
                return@withContext false
            }

            val message = MqttMessage(command.payload.toByteArray()).apply {
                qos = 1
                isRetained = false
            }
            client?.publish(MqttTopics.CURTAIN_COMMAND, message)?.waitForCompletion(5000)
            log("Sent: ${command.payload}")
            return@withContext true
        } catch (e: Exception) {
            log("Send failed: ${e.message}")
            _lastError.value = "Command failed: ${e.message}"
            return@withContext false
        }
    }

    fun disconnect() {
        try {
            shouldReconnect = false
            _syncState.value = SyncState.NOT_SYNCED
            client?.disconnectForcibly(1000, 1000)
            client?.close(true)
            client = null
            _connectionState.value = ConnectionState.DISCONNECTED
            log("Disconnected")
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
