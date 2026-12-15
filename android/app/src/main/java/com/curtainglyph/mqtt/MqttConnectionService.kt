package com.curtainglyph.mqtt

import android.app.Service
import android.content.Intent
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
 * - Disconnects when all clients unbind
 * 
 * Sync state:
 * - On connect/reconnect, state is SYNCING until fresh retained messages arrive
 * - After ~2s timeout or receiving messages, transitions to SYNCED
 * - Toggle commands are blocked during SYNCING to prevent stale decisions
 */
class MqttConnectionService : Service() {

    private val binder = LocalBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    
    private var credentialsManager: CredentialsManager? = null
    private var mqttClient: CurtainMqttClient? = null
    private var bindCount = 0
    private var syncTimeoutJob: Job? = null
    
    private val _connectionState = MutableStateFlow(CurtainMqttClient.ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<CurtainMqttClient.ConnectionState> = _connectionState.asStateFlow()

    private val _curtainState = MutableStateFlow(CurtainState.UNKNOWN)
    val curtainState: StateFlow<CurtainState> = _curtainState.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()
    
    private val _syncState = MutableStateFlow(CurtainMqttClient.SyncState.NOT_SYNCED)
    val syncState: StateFlow<CurtainMqttClient.SyncState> = _syncState.asStateFlow()
    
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
                    
                    // Start sync timeout when entering SYNCING state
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
    
    private fun startSyncTimeout() {
        syncTimeoutJob?.cancel()
        syncTimeoutJob = scope.launch {
            delay(SYNC_TIMEOUT_MS)
            // If still syncing after timeout, force synced
            if (_syncState.value == CurtainMqttClient.SyncState.SYNCING) {
                Log.w(TAG, "Sync timeout - forcing synced state")
                mqttClient?.forceSynced()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder {
        Log.i(TAG, "Service onBind (bindCount was $bindCount)")
        bindCount++
        
        // Connect on first bind
        if (bindCount == 1) {
            connect()
        }
        
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        bindCount--
        Log.i(TAG, "Service onUnbind (bindCount now $bindCount)")
        
        // Disconnect when last client unbinds
        if (bindCount <= 0) {
            bindCount = 0
            disconnect()
        }
        
        // Return true to receive onRebind calls
        return true
    }

    override fun onRebind(intent: Intent?) {
        Log.i(TAG, "Service onRebind (bindCount was $bindCount)")
        bindCount++
        
        // Reconnect if needed
        if (bindCount == 1 && _connectionState.value != CurtainMqttClient.ConnectionState.CONNECTED) {
            connect()
        }
    }

    override fun onDestroy() {
        Log.i(TAG, "Service onDestroy")
        super.onDestroy()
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

    fun disconnect() {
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
        private const val SYNC_TIMEOUT_MS = 2500L  // Max wait for retained messages
    }
}
