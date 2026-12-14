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
 */
class CurtainGlyphToyService : LifecycleService() {

    private var glyphManager: GlyphMatrixManager? = null
    private var mqttService: MqttConnectionService? = null
    private var isBound = false
    
    private lateinit var animator: GlyphAnimator
    
    private var animationJob: Job? = null
    private var movementStartTime: Long = 0

    private val glyphCallback = object : GlyphMatrixManager.Callback {
        override fun onServiceConnected(name: ComponentName?) {
            Log.i(TAG, "Glyph service connected")
            glyphManager?.register(Glyph.DEVICE_23112)
            startAnimationLoop()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            Log.i(TAG, "Glyph service disconnected")
        }
    }

    private val mqttConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            mqttService = (service as MqttConnectionService.LocalBinder).getService()
            isBound = true
            Log.i(TAG, "MQTT service bound")
            
            // Start observing state changes
            observeState()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            mqttService = null
            isBound = false
            Log.i(TAG, "MQTT service unbound")
        }
    }

    // Handler for Glyph Button events
    private val serviceHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                GlyphToy.MSG_GLYPH_TOY -> {
                    val bundle = msg.data
                    val event = bundle.getString(GlyphToy.MSG_GLYPH_TOY_DATA)
                    Log.d(TAG, "Glyph event: $event")
                    
                    when (event) {
                        GlyphToy.EVENT_CHANGE -> {
                            // Long press - toggle curtain
                            handleToggle()
                        }
                        // Could handle EVENT_ACTION_DOWN/UP for hold gestures
                    }
                }
                else -> super.handleMessage(msg)
            }
        }
    }

    private val serviceMessenger = Messenger(serviceHandler)

    override fun onCreate() {
        super.onCreate()
        animator = GlyphAnimator(this)
        Log.i(TAG, "Toy service created")
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        Log.i(TAG, "Toy service bound")
        
        // Initialize Glyph Matrix
        initGlyphManager()
        
        // Start MQTT service and bind to it
        startMqttService()
        
        return serviceMessenger.binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.i(TAG, "Toy service unbound")
        
        // Stop animation
        animationJob?.cancel()
        
        // Clear the matrix
        glyphManager?.turnOff()
        
        // Cleanup Glyph
        glyphManager?.unInit()
        glyphManager = null
        
        // Unbind from MQTT service (but don't stop it - leave connection for quick reconnect)
        if (isBound) {
            unbindService(mqttConnection)
            isBound = false
        }
        
        return false
    }

    private fun initGlyphManager() {
        glyphManager = GlyphMatrixManager.getInstance(applicationContext)
        glyphManager?.init(glyphCallback)
    }

    private fun startMqttService() {
        val intent = Intent(this, MqttConnectionService::class.java)
        startForegroundService(intent)
        bindService(intent, mqttConnection, Context.BIND_AUTO_CREATE)
    }

    private fun observeState() {
        lifecycleScope.launch {
            mqttService?.curtainState?.collectLatest { state ->
                // Track movement start for animation
                if (state.isMoving && movementStartTime == 0L) {
                    movementStartTime = System.currentTimeMillis()
                } else if (!state.isMoving) {
                    movementStartTime = 0
                }
            }
        }
    }

    private fun startAnimationLoop() {
        animationJob?.cancel()
        animationJob = lifecycleScope.launch {
            while (true) {
                updateGlyphDisplay()
                delay(100) // 10 FPS refresh rate
            }
        }
    }

    private fun updateGlyphDisplay() {
        val service = mqttService ?: return
        val manager = glyphManager ?: return

        val state = service.curtainState.value
        val connectionState = service.connectionState.value

        val bitmap: Bitmap = when {
            state.isMoving -> {
                animator.createMovingFrame(state, movementStartTime, System.currentTimeMillis())
            }
            else -> {
                animator.createCurtainFrame(state, connectionState)
            }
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
        val service = mqttService ?: return
        val state = service.curtainState.value

        // Show confirmation flash
        showFlash()

        // Determine and send command using pure toggle logic
        val command = CurtainToggleLogic.determineToggleCommand(state)
        Log.i(TAG, "Toggle: state=$state, sending=$command")
        
        service.sendCommand(command)
    }

    private fun showFlash() {
        lifecycleScope.launch {
            val manager = glyphManager ?: return@launch
            val flashBitmap = animator.createFlashFrame()
            displayBitmap(manager, flashBitmap)
            delay(GlyphAnimator.FLASH_DURATION_MS)
            // Normal display will resume in next animation loop
        }
    }

    companion object {
        private const val TAG = "CurtainGlyphToy"
    }
}
