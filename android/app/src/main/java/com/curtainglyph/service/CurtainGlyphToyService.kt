package com.curtainglyph.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.util.Log
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.curtainglyph.model.CurtainState
import com.curtainglyph.model.CurtainToggleLogic
import com.curtainglyph.mqtt.CurtainMqttClient
import com.curtainglyph.mqtt.MqttConnectionService
import com.nothing.ketchum.GlyphMatrixFrame
import com.nothing.ketchum.GlyphMatrixManager
import com.nothing.ketchum.GlyphMatrixObject
import com.nothing.ketchum.GlyphToy
import com.nothing.ketchum.Glyph
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Glyph Toy Service that displays curtain status on the Glyph Matrix
 * and responds to long-press events to toggle curtain control.
 * 
 * Binds to MqttConnectionService while the toy is active (onBind to onUnbind).
 * 
 * Behavior:
 * - On (re)connect, shows syncing spinner until fresh MQTT data arrives
 * - Toggle blocked during syncing to prevent stale decisions
 * - Press while disconnected triggers reconnect and shows connecting animation
 * - Estimated positions during movement are visually marked
 */
class CurtainGlyphToyService : LifecycleService() {

    private var glyphManager: GlyphMatrixManager? = null
    private var mqttService: MqttConnectionService? = null
    private var isMqttBound = false
    
    private var animator: GlyphAnimator? = null
    
    private var animationJob: Job? = null
    private var movementStartTime: Long = 0
    private var movementStartPosition: Int? = null
    
    // Track if we're showing a connecting animation after press
    private var showingConnectingAnimation = false

    private val glyphCallback = object : GlyphMatrixManager.Callback {
        override fun onServiceConnected(name: ComponentName?) {
            Log.i(TAG, "Glyph service connected")
            try {
                glyphManager?.register(Glyph.DEVICE_23112)
                startAnimationLoop()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to register with Glyph", e)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            Log.i(TAG, "Glyph service disconnected")
        }
    }

    private val mqttConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            try {
                mqttService = (service as MqttConnectionService.LocalBinder).getService()
                isMqttBound = true
                Log.i(TAG, "MQTT service bound")
                observeState()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to bind MQTT service", e)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            mqttService = null
            isMqttBound = false
            Log.i(TAG, "MQTT service unbound")
        }
    }

    private val serviceHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            try {
                when (msg.what) {
                    GlyphToy.MSG_GLYPH_TOY -> {
                        val bundle = msg.data
                        val event = bundle?.getString(GlyphToy.MSG_GLYPH_TOY_DATA)
                        Log.d(TAG, "Glyph event: $event")
                        
                        when (event) {
                            GlyphToy.EVENT_CHANGE -> {
                                handleToggle()
                            }
                        }
                    }
                    else -> super.handleMessage(msg)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling Glyph message", e)
            }
        }
    }

    private val serviceMessenger = Messenger(serviceHandler)

    override fun onCreate() {
        super.onCreate()
        try {
            animator = GlyphAnimator(this)
            Log.i(TAG, "Toy service created")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create animator", e)
        }
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        Log.i(TAG, "Toy service bound")
        
        try {
            initGlyphManager()
            bindToMqttService()
        } catch (e: Exception) {
            Log.e(TAG, "Error during onBind", e)
        }
        
        return serviceMessenger.binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.i(TAG, "Toy service unbound")
        
        try {
            animationJob?.cancel()
            animationJob = null
            
            try {
                glyphManager?.turnOff()
            } catch (e: Exception) {
                Log.e(TAG, "Error turning off Glyph", e)
            }
            
            try {
                glyphManager?.unInit()
            } catch (e: Exception) {
                Log.e(TAG, "Error uninitializing Glyph", e)
            }
            glyphManager = null
            
            unbindFromMqttService()
        } catch (e: Exception) {
            Log.e(TAG, "Error during onUnbind", e)
        }
        
        return false
    }

    private fun initGlyphManager() {
        try {
            glyphManager = GlyphMatrixManager.getInstance(applicationContext)
            glyphManager?.init(glyphCallback)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to init GlyphManager", e)
        }
    }

    private fun bindToMqttService() {
        try {
            val intent = Intent(this, MqttConnectionService::class.java)
            bindService(intent, mqttConnection, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to bind MQTT service", e)
        }
    }

    private fun unbindFromMqttService() {
        if (isMqttBound) {
            try {
                unbindService(mqttConnection)
            } catch (e: Exception) {
                Log.e(TAG, "Error unbinding MQTT service", e)
            }
            isMqttBound = false
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            try {
                mqttService?.curtainState?.collectLatest { state ->
                    if (state.isMoving && movementStartTime == 0L) {
                        movementStartTime = System.currentTimeMillis()
                        movementStartPosition = state.position
                    } else if (!state.isMoving) {
                        movementStartTime = 0
                        movementStartPosition = null
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error observing state", e)
            }
        }
        
        // Clear connecting animation when connected
        lifecycleScope.launch {
            try {
                mqttService?.connectionState?.collectLatest { state ->
                    if (state == CurtainMqttClient.ConnectionState.CONNECTED) {
                        showingConnectingAnimation = false
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error observing connection state", e)
            }
        }
    }

    private fun startAnimationLoop() {
        animationJob?.cancel()
        animationJob = lifecycleScope.launch {
            while (true) {
                try {
                    updateGlyphDisplay()
                } catch (e: Exception) {
                    Log.e(TAG, "Error updating display", e)
                }
                delay(100)
            }
        }
    }

    private fun updateGlyphDisplay() {
        val service = mqttService
        val manager = glyphManager ?: return
        val anim = animator ?: return
        val now = System.currentTimeMillis()

        val state = service?.curtainState?.value ?: CurtainState.UNKNOWN
        val connectionState = service?.connectionState?.value 
            ?: CurtainMqttClient.ConnectionState.DISCONNECTED
        val syncState = service?.syncState?.value
            ?: CurtainMqttClient.SyncState.NOT_SYNCED
        
        // Override to show connecting animation after press
        val effectiveConnectionState = if (showingConnectingAnimation && 
            connectionState == CurtainMqttClient.ConnectionState.DISCONNECTED) {
            CurtainMqttClient.ConnectionState.CONNECTING
        } else {
            connectionState
        }

        val bitmap: Bitmap = try {
            when {
                state.isMoving && connectionState == CurtainMqttClient.ConnectionState.CONNECTED -> {
                    val elapsed = now - movementStartTime
                    val progress = (elapsed.toFloat() / GlyphAnimator.TRAVEL_TIME_MS).coerceIn(0f, 1f)
                    val startPos = movementStartPosition ?: state.position ?: 50
                    val targetPos = when (state.movement) {
                        CurtainState.Movement.OPENING -> 100
                        CurtainState.Movement.CLOSING -> 0
                        else -> startPos
                    }
                    val estimatedPos = (startPos + (targetPos - startPos) * progress).toInt()
                    val displayState = state.withEstimate(estimatedPos, movementStartPosition)
                    anim.createMovingFrame(displayState, movementStartTime, now)
                }
                else -> {
                    anim.createCurtainFrame(state, effectiveConnectionState, syncState)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error creating frame", e)
            return
        }

        displayBitmap(manager, bitmap)
    }

    private fun displayBitmap(manager: GlyphMatrixManager, bitmap: Bitmap) {
        try {
            val obj = GlyphMatrixObject.Builder()
                .setImageSource(bitmap)
                .setPosition(0, 0)
                .setScale(100)
                .setBrightness(GlyphAnimator.BRIGHTNESS_HIGH)
                .build()

            val frame = GlyphMatrixFrame.Builder()
                .addTop(obj)
                .build(this)

            manager.setMatrixFrame(frame.render())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update Glyph display", e)
        }
    }

    private fun handleToggle() {
        try {
            val service = mqttService
            if (service == null) {
                Log.w(TAG, "Toggle: MQTT service not bound")
                return
            }
            
            val connectionState = service.connectionState.value
            val syncState = service.syncState.value
            
            // Always show visual feedback on press
            animator?.notifyPress()
            showPressRipple()
            
            // If disconnected or error, trigger reconnect
            if (connectionState == CurtainMqttClient.ConnectionState.DISCONNECTED ||
                connectionState == CurtainMqttClient.ConnectionState.ERROR) {
                Log.i(TAG, "Toggle while disconnected: triggering reconnect")
                showingConnectingAnimation = true
                service.triggerReconnect()
                return
            }
            
            // If connecting, show feedback but don't send command
            if (connectionState == CurtainMqttClient.ConnectionState.CONNECTING) {
                Log.i(TAG, "Toggle while connecting: waiting...")
                showingConnectingAnimation = true
                return
            }
            
            // If syncing, show feedback but don't send command
            if (syncState == CurtainMqttClient.SyncState.SYNCING ||
                syncState == CurtainMqttClient.SyncState.NOT_SYNCED) {
                Log.w(TAG, "Toggle while syncing: waiting for fresh data")
                return
            }

            // Connected and synced - send command
            val state = service.curtainState.value
            val command = CurtainToggleLogic.determineToggleCommand(state)
            Log.i(TAG, "Toggle: state=$state, sending=$command")
            
            showFlash()
            service.sendCommand(command)
        } catch (e: Exception) {
            Log.e(TAG, "Error handling toggle", e)
        }
    }
    
    private fun showPressRipple() {
        lifecycleScope.launch {
            try {
                val manager = glyphManager ?: return@launch
                val anim = animator ?: return@launch
                // Brief ripple effect
                val bitmap = anim.createFlashFrame()
                displayBitmap(manager, bitmap)
                delay(150)
            } catch (e: Exception) {
                Log.e(TAG, "Error showing ripple", e)
            }
        }
    }

    private fun showFlash() {
        lifecycleScope.launch {
            try {
                val manager = glyphManager ?: return@launch
                val anim = animator ?: return@launch
                val flashBitmap = anim.createFlashFrame()
                displayBitmap(manager, flashBitmap)
                delay(GlyphAnimator.FLASH_DURATION_MS)
            } catch (e: Exception) {
                Log.e(TAG, "Error showing flash", e)
            }
        }
    }

    companion object {
        private const val TAG = "CurtainGlyphToy"
    }
}
