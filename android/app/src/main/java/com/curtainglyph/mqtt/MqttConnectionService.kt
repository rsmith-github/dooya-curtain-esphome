package com.curtainglyph.mqtt

import android.app.Service
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Binder
import android.os.IBinder
import android.util.Log
import com.curtainglyph.model.CurtainCommand
import com.curtainglyph.model.CurtainState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Bound service that maintains the MQTT connection.
 * 
 * Connection lifecycle:
 * - Connects when first client binds (MainActivity or GlyphToyService)
 * - Stays connected while any client is bound
 * - Auto-reconnects with exponential backoff on disconnect
 * - Reconnects immediately when network becomes available
 * - Disconnects when all clients unbind
 */
class MqttConnectionService : Service() {

    private val binder = LocalBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    
    private var credentialsManager: CredentialsManager? = null
    private var mqttClient: CurtainMqttClient? = null
    private var bindCount = 0
    private var syncTimeoutJob: Job? = null
    private var reconnectJob: Job? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    
    private val _connectionState = MutableStateFlow(CurtainMqttClient.ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<CurtainMqttClient.ConnectionState> = _connectionState.asStateFlow()

    private val _curtainState = MutableStateFlow(CurtainState.UNKNOWN)
    val curtainState: StateFlow<CurtainState> = _curtainState.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()
    
    private val _syncState = MutableStateFlow(CurtainMqttClient.SyncState.NOT_SYNCED)
    val syncState: StateFlow<CurtainMqttClient.SyncState> = _syncState.asStateFlow()
    
    /** Connection log for debugging */
    val connectionLog: StateFlow<List<String>>
        get() = mqttClient?.connectionLog ?: MutableStateFlow(emptyList())
    
    /** True if safe to act on curtain state (synced or timed out) */
    val isSynced: Boolean
        get() = _syncState.value == CurtainMqttClient.SyncState.SYNCED

    inner class LocalBinder : Binder() {
        fun getService(): MqttConnectionService = this@MqttConnectionService
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "Service onCreate")
        
        try {
            credentialsManager = CredentialsManager.create(this)
            mqttClient = CurtainMqttClient(credentialsManager!!)
            
            // Set up network connectivity listener
            setupNetworkCallback()
            
            // Forward state from MQTT client to our exposed flows
            scope.launch {
                mqttClient?.connectionState?.collect { state ->
                    Log.i(TAG, "Connection state: $state")
                    _connectionState.value = state
                    
                    // Start reconnect loop if disconnected while clients are bound
                    if (state == CurtainMqttClient.ConnectionState.DISCONNECTED ||
                        state == CurtainMqttClient.ConnectionState.ERROR) {
                        if (bindCount > 0) {
                            startReconnectLoop()
                        }
                    } else if (state == CurtainMqttClient.ConnectionState.CONNECTED) {
                        stopReconnectLoop()
                    }
                }
            }
            scope.launch {
                mqttClient?.curtainState?.collect { state ->
                    _curtainState.value = state
                }
            }
            scope.launch {
                mqttClient?.lastError?.collect { error ->
                    if (error != null) {
                        _errorMessage.value = error
                    }
                }
            }
            scope.launch {
                mqttClient?.syncState?.collect { state ->
                    _syncState.value = state
                    
                    if (state == CurtainMqttClient.SyncState.SYNCING) {
                        startSyncTimeout()
                    } else {
                        syncTimeoutJob?.cancel()
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize service", e)
            _errorMessage.value = "Service initialization failed: ${e.message}"
        }
    }
    
    private fun setupNetworkCallback() {
        try {
            connectivityManager = getSystemService(ConnectivityManager::class.java)
            
            networkCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    Log.i(TAG, "Network available")
                    // Reconnect if we have clients and aren't connected
                    if (bindCount > 0 && 
                        _connectionState.value != CurtainMqttClient.ConnectionState.CONNECTED &&
                        _connectionState.value != CurtainMqttClient.ConnectionState.CONNECTING) {
                        scope.launch {
                            Log.i(TAG, "Network available, triggering reconnect")
                            mqttClient?.connect()
                        }
                    }
                }
                
                override fun onLost(network: Network) {
                    Log.i(TAG, "Network lost")
                }
            }
            
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            
            connectivityManager?.registerNetworkCallback(request, networkCallback!!)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to setup network callback", e)
        }
    }
    
    private fun startSyncTimeout() {
        syncTimeoutJob?.cancel()
        syncTimeoutJob = scope.launch {
            delay(SYNC_TIMEOUT_MS)
            if (_syncState.value == CurtainMqttClient.SyncState.SYNCING) {
                Log.w(TAG, "Sync timeout - forcing synced state")
                mqttClient?.forceSynced()
            }
        }
    }
    
    private fun startReconnectLoop() {
        if (reconnectJob?.isActive == true) return
        
        mqttClient?.setShouldReconnect(true)
        
        reconnectJob = scope.launch {
            Log.i(TAG, "Starting reconnect loop")
            while (isActive && bindCount > 0) {
                val client = mqttClient
                if (client != null && client.canAttemptReconnect()) {
                    Log.i(TAG, "Attempting reconnect...")
                    client.connect()
                }
                delay(1000) // Check every second
            }
            Log.i(TAG, "Reconnect loop ended")
        }
    }
    
    private fun stopReconnectLoop() {
        reconnectJob?.cancel()
        reconnectJob = null
    }

    override fun onBind(intent: Intent?): IBinder {
        Log.i(TAG, "Service onBind (bindCount was $bindCount)")
        bindCount++
        
        // Always try to connect when binding
        if (bindCount >= 1) {
            mqttClient?.setShouldReconnect(true)
            if (_connectionState.value != CurtainMqttClient.ConnectionState.CONNECTED &&
                _connectionState.value != CurtainMqttClient.ConnectionState.CONNECTING) {
                connect()
            }
        }
        
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        bindCount--
        Log.i(TAG, "Service onUnbind (bindCount now $bindCount)")
        
        if (bindCount <= 0) {
            bindCount = 0
            stopReconnectLoop()
            mqttClient?.setShouldReconnect(false)
            disconnect()
        }
        
        return true // Receive onRebind calls
    }

    override fun onRebind(intent: Intent?) {
        Log.i(TAG, "Service onRebind (bindCount was $bindCount)")
        bindCount++
        
        // Always reconnect on rebind if not connected
        mqttClient?.setShouldReconnect(true)
        if (_connectionState.value != CurtainMqttClient.ConnectionState.CONNECTED) {
            Log.i(TAG, "Rebind: triggering reconnect")
            connect()
        }
    }

    override fun onDestroy() {
        Log.i(TAG, "Service onDestroy")
        super.onDestroy()
        
        // Unregister network callback
        try {
            networkCallback?.let { connectivityManager?.unregisterNetworkCallback(it) }
        } catch (e: Exception) {
            Log.e(TAG, "Error unregistering network callback", e)
        }
        
        stopReconnectLoop()
        syncTimeoutJob?.cancel()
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
                _errorMessage.value = null
                mqttClient?.connect()
            } catch (e: Exception) {
                Log.e(TAG, "Connect failed", e)
                _errorMessage.value = "Connection failed: ${e.message}"
            }
        }
    }

    fun reconnect() {
        scope.launch {
            try {
                _errorMessage.value = null
                mqttClient?.disconnect()
                delay(500)
                mqttClient?.connect()
            } catch (e: Exception) {
                Log.e(TAG, "Reconnect failed", e)
                _errorMessage.value = "Reconnection failed: ${e.message}"
            }
        }
    }
    
    /** Trigger immediate reconnect attempt (e.g., from user action) */
    fun triggerReconnect() {
        scope.launch {
            Log.i(TAG, "User-triggered reconnect")
            mqttClient?.connect()
        }
    }

    fun disconnect() {
        stopReconnectLoop()
        syncTimeoutJob?.cancel()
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

    companion object {
        private const val TAG = "MqttConnectionService"
        private const val SYNC_TIMEOUT_MS = 2500L
    }
}
