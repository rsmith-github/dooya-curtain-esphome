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
 * No foreground service needed - connection is lifecycle-scoped.
 */
class CurtainGlyphToyService : LifecycleService() {

    private var glyphManager: GlyphMatrixManager? = null
    private var mqttService: MqttConnectionService? = null
    private var isMqttBound = false
    
    private var animator: GlyphAnimator? = null
    
    private var animationJob: Job? = null
    private var movementStartTime: Long = 0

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

    // Handler for Glyph Button events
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
                                // Long press - toggle curtain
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
            // Initialize Glyph Matrix
            initGlyphManager()
            
            // Bind to MQTT service (connects on bind)
            bindToMqttService()
        } catch (e: Exception) {
            Log.e(TAG, "Error during onBind", e)
        }
        
        return serviceMessenger.binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.i(TAG, "Toy service unbound")
        
        try {
            // Stop animation
            animationJob?.cancel()
            animationJob = null
            
            // Clear the matrix
            try {
                glyphManager?.turnOff()
            } catch (e: Exception) {
                Log.e(TAG, "Error turning off Glyph", e)
            }
            
            // Cleanup Glyph
            try {
                glyphManager?.unInit()
            } catch (e: Exception) {
                Log.e(TAG, "Error uninitializing Glyph", e)
            }
            glyphManager = null
            
            // Unbind from MQTT service (disconnects when last client unbinds)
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
                    // Track movement start for animation
                    if (state.isMoving && movementStartTime == 0L) {
                        movementStartTime = System.currentTimeMillis()
                    } else if (!state.isMoving) {
                        movementStartTime = 0
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error observing state", e)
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
                delay(100) // 10 FPS refresh rate
            }
        }
    }

    private fun updateGlyphDisplay() {
        val service = mqttService
        val manager = glyphManager ?: return
        val anim = animator ?: return

        // If MQTT not connected yet, show disconnected state
        val state = service?.curtainState?.value ?: CurtainState.UNKNOWN
        val connectionState = service?.connectionState?.value 
            ?: CurtainMqttClient.ConnectionState.DISCONNECTED

        val bitmap: Bitmap = try {
            when {
                state.isMoving -> {
                    anim.createMovingFrame(state, movementStartTime, System.currentTimeMillis())
                }
                else -> {
                    anim.createCurtainFrame(state, connectionState)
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
            val service = mqttService ?: return
            val state = service.curtainState.value

            // Show confirmation flash
            showFlash()

            // Determine and send command using pure toggle logic
            val command = CurtainToggleLogic.determineToggleCommand(state)
            Log.i(TAG, "Toggle: state=$state, sending=$command")
            
            service.sendCommand(command)
        } catch (e: Exception) {
            Log.e(TAG, "Error handling toggle", e)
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
