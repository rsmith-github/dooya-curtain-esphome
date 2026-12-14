package com.dooya.glyphcurtain.glyph

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.util.Log
import com.dooya.glyphcurtain.mqtt.CurtainMqttClient
import com.dooya.glyphcurtain.mqtt.CurtainState
import com.dooya.glyphcurtain.mqtt.MqttCredentials
import com.nothing.ketchum.GlyphMatrixFrame
import com.nothing.ketchum.GlyphMatrixManager
import com.nothing.ketchum.GlyphMatrixObject
import com.nothing.ketchum.GlyphToy
import com.nothing.ketchum.Glyph

/**
 * Glyph Toy Service for curtain control.
 * 
 * When selected via short press on Glyph Button:
 * - Connects to MQTT broker
 * - Displays curtain state on Glyph Matrix
 * - Animates position changes
 * 
 * On long press (EVENT_CHANGE):
 * - Toggles curtain: OPEN if closed/unknown, CLOSE if open, STOP if moving
 */
class CurtainGlyphToyService : Service(), CurtainMqttClient.Listener {
    
    companion object {
        private const val TAG = "CurtainGlyphToy"
        private const val FRAME_INTERVAL_MS = 100L  // ~10 FPS for smooth animation
        private const val FLASH_DURATION_MS = 300L
    }
    
    private var glyphManager: GlyphMatrixManager? = null
    private var managerCallback: GlyphMatrixManager.Callback? = null
    private var mqttClient: CurtainMqttClient? = null
    private var credentials: MqttCredentials? = null
    
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isActive = false
    private var showingFlash = false
    private var lastConnectionState = false
    
    override fun onBind(intent: Intent): IBinder {
        Log.d(TAG, "onBind - Toy selected")
        init()
        return serviceMessenger.binder
    }
    
    override fun onUnbind(intent: Intent): Boolean {
        Log.d(TAG, "onUnbind - Toy deselected")
        cleanup()
        return false
    }
    
    private fun init() {
        isActive = true
        credentials = MqttCredentials(this)
        
        // Initialize Glyph Matrix Manager
        glyphManager = GlyphMatrixManager.getInstance(applicationContext)
        managerCallback = object : GlyphMatrixManager.Callback {
            override fun onServiceConnected(componentName: ComponentName) {
                Log.d(TAG, "Glyph Matrix service connected")
                glyphManager?.register(Glyph.DEVICE_23112)  // Phone (3)
                startMqttAndAnimation()
            }
            
            override fun onServiceDisconnected(componentName: ComponentName) {
                Log.d(TAG, "Glyph Matrix service disconnected")
            }
        }
        glyphManager?.init(managerCallback)
    }
    
    private fun startMqttAndAnimation() {
        // Check if credentials are configured
        if (credentials?.isConfigured != true) {
            Log.w(TAG, "MQTT credentials not configured - showing error frame")
            displayFrame(GlyphAnimations.generateErrorFrame())
            return
        }
        
        // Initialize MQTT client
        mqttClient = CurtainMqttClient(this, credentials!!).apply {
            setListener(this@CurtainGlyphToyService)
            connect()
        }
        
        // Start animation loop
        startAnimationLoop()
    }
    
    private fun cleanup() {
        isActive = false
        stopAnimationLoop()
        
        mqttClient?.let {
            it.setListener(null)
            it.disconnect()
        }
        mqttClient = null
        
        glyphManager?.let {
            it.turnOff()
            it.unInit()
        }
        glyphManager = null
        managerCallback = null
    }
    
    // Handler for Glyph Button events
    private val serviceHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                GlyphToy.MSG_GLYPH_TOY -> {
                    val bundle = msg.data
                    val event = bundle.getString(GlyphToy.MSG_GLYPH_TOY_DATA)
                    Log.d(TAG, "Received Glyph event: $event")
                    
                    when (event) {
                        GlyphToy.EVENT_CHANGE -> {
                            // Long press - toggle curtain
                            handleToggle()
                        }
                        GlyphToy.EVENT_ACTION_DOWN -> {
                            // Touch down - could add visual feedback here
                        }
                        GlyphToy.EVENT_ACTION_UP -> {
                            // Touch up
                        }
                    }
                }
                else -> super.handleMessage(msg)
            }
        }
    }
    
    private val serviceMessenger = Messenger(serviceHandler)
    
    private fun handleToggle() {
        Log.d(TAG, "Toggle action triggered")
        
        // Show confirmation flash
        showFlash()
        
        // Send toggle command via MQTT
        mqttClient?.toggle() ?: run {
            Log.w(TAG, "MQTT client not available for toggle")
        }
    }
    
    private fun showFlash() {
        showingFlash = true
        displayFrame(GlyphAnimations.generateFlashFrame())
        
        mainHandler.postDelayed({
            showingFlash = false
        }, FLASH_DURATION_MS)
    }
    
    // Animation loop
    private val animationRunnable = object : Runnable {
        override fun run() {
            if (!isActive) return
            
            if (!showingFlash) {
                updateDisplay()
            }
            
            mainHandler.postDelayed(this, FRAME_INTERVAL_MS)
        }
    }
    
    private fun startAnimationLoop() {
        mainHandler.post(animationRunnable)
    }
    
    private fun stopAnimationLoop() {
        mainHandler.removeCallbacks(animationRunnable)
    }
    
    private fun updateDisplay() {
        val client = mqttClient ?: return
        
        val frame = if (!client.isConnected && !lastConnectionState) {
            // Show error frame when disconnected
            GlyphAnimations.generateErrorFrame()
        } else {
            // Show curtain state
            GlyphAnimations.generateCurtainFrame(client.state)
        }
        
        displayFrame(frame)
    }
    
    private fun displayFrame(bitmap: android.graphics.Bitmap) {
        try {
            val glyphObject = GlyphMatrixObject.Builder()
                .setImageSource(bitmap)
                .setPosition(0, 0)
                .setScale(100)
                .setBrightness(255)
                .build()
            
            val frame = GlyphMatrixFrame.Builder()
                .addTop(glyphObject)
                .build(applicationContext)
            
            glyphManager?.setMatrixFrame(frame.render())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to display frame: ${e.message}", e)
        }
    }
    
    // CurtainMqttClient.Listener implementation
    
    override fun onConnectionChanged(connected: Boolean) {
        Log.d(TAG, "MQTT connection changed: $connected")
        lastConnectionState = connected
    }
    
    override fun onStateChanged(state: CurtainState) {
        Log.d(TAG, "Curtain state changed: position=${state.position}, known=${state.positionKnown}, movement=${state.movement}")
        // Animation loop will pick up the new state
    }
    
    override fun onError(message: String) {
        Log.e(TAG, "MQTT error: $message")
    }
}
