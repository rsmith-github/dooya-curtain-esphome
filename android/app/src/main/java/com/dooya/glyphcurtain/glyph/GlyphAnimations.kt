package com.dooya.glyphcurtain.glyph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.dooya.glyphcurtain.mqtt.CurtainState

/**
 * Generates Glyph Matrix frames for curtain visualization.
 * The 25x25 matrix shows two curtain panels with a gap representing openness.
 * 
 * Layout concept (25x25 grid):
 * - Left panel: columns 0-11 (when fully closed)
 * - Gap: center area (grows with openness)
 * - Right panel: columns 13-24 (when fully closed)
 * - Window frame: top/bottom rows
 */
object GlyphAnimations {
    
    private const val MATRIX_SIZE = 25
    private const val BRIGHTNESS_FULL = 255
    private const val BRIGHTNESS_DIM = 100
    private const val BRIGHTNESS_PULSE_MIN = 60
    private const val BRIGHTNESS_PULSE_MAX = 200
    
    // Animation timing
    private const val TRAVEL_TIME_MS = 40_000L  // 40 seconds for full travel
    private const val PULSE_CYCLE_MS = 2000L   // 2 second pulse cycle
    private const val FLASH_DURATION_MS = 300L
    
    /**
     * Generate a curtain frame based on current state.
     * @param state The current curtain state
     * @param animationTimeMs Current animation time (for pulse/movement effects)
     * @return 25x25 bitmap for the Glyph Matrix
     */
    fun generateCurtainFrame(state: CurtainState, animationTimeMs: Long = System.currentTimeMillis()): Bitmap {
        val bitmap = Bitmap.createBitmap(MATRIX_SIZE, MATRIX_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        
        // Calculate effective position for animation
        val displayPosition = calculateDisplayPosition(state, animationTimeMs)
        
        // Calculate brightness (for pulse effect when position unknown)
        val brightness = if (!state.positionKnown && !state.isMoving) {
            calculatePulseBrightness(animationTimeMs)
        } else {
            BRIGHTNESS_FULL
        }
        
        // Draw window frame (top and bottom borders)
        paint.color = colorWithBrightness(brightness / 2)
        for (x in 0 until MATRIX_SIZE) {
            canvas.drawPoint(x.toFloat(), 0f, paint)
            canvas.drawPoint(x.toFloat(), 1f, paint)
            canvas.drawPoint(x.toFloat(), (MATRIX_SIZE - 2).toFloat(), paint)
            canvas.drawPoint(x.toFloat(), (MATRIX_SIZE - 1).toFloat(), paint)
        }
        
        // Draw curtain panels
        paint.color = colorWithBrightness(brightness)
        drawCurtainPanels(canvas, paint, displayPosition, brightness)
        
        return bitmap
    }
    
    /**
     * Generate a brief confirmation flash frame.
     */
    fun generateFlashFrame(): Bitmap {
        val bitmap = Bitmap.createBitmap(MATRIX_SIZE, MATRIX_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply {
            color = colorWithBrightness(BRIGHTNESS_FULL)
        }
        
        // Flash the entire matrix briefly
        for (y in 0 until MATRIX_SIZE) {
            for (x in 0 until MATRIX_SIZE) {
                canvas.drawPoint(x.toFloat(), y.toFloat(), paint)
            }
        }
        
        return bitmap
    }
    
    /**
     * Generate a disconnected/error frame showing an X pattern.
     */
    fun generateErrorFrame(): Bitmap {
        val bitmap = Bitmap.createBitmap(MATRIX_SIZE, MATRIX_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply {
            color = colorWithBrightness(BRIGHTNESS_DIM)
            strokeWidth = 2f
        }
        
        // Draw X pattern
        for (i in 0 until MATRIX_SIZE) {
            canvas.drawPoint(i.toFloat(), i.toFloat(), paint)
            canvas.drawPoint(i.toFloat(), (MATRIX_SIZE - 1 - i).toFloat(), paint)
        }
        
        return bitmap
    }
    
    /**
     * Calculate display position considering animation during movement.
     */
    private fun calculateDisplayPosition(state: CurtainState, animationTimeMs: Long): Int {
        if (!state.isMoving || state.movementStartMs == null) {
            return if (state.positionKnown) state.position else 50
        }
        
        // Calculate elapsed time and interpolate position
        val elapsed = animationTimeMs - state.movementStartMs
        val travelProgress = (elapsed.toFloat() / TRAVEL_TIME_MS).coerceIn(0f, 1f)
        
        return when (state.movement) {
            CurtainState.Movement.OPENING -> {
                val startPos = if (state.positionKnown) state.position else 0
                (startPos + (100 - startPos) * travelProgress).toInt().coerceIn(0, 100)
            }
            CurtainState.Movement.CLOSING -> {
                val startPos = if (state.positionKnown) state.position else 100
                (startPos - startPos * travelProgress).toInt().coerceIn(0, 100)
            }
            else -> state.position
        }
    }
    
    /**
     * Calculate pulsing brightness for standby state.
     */
    private fun calculatePulseBrightness(animationTimeMs: Long): Int {
        val phase = (animationTimeMs % PULSE_CYCLE_MS).toFloat() / PULSE_CYCLE_MS
        val sineValue = kotlin.math.sin(phase * 2 * Math.PI).toFloat()
        val normalized = (sineValue + 1f) / 2f // 0 to 1
        return (BRIGHTNESS_PULSE_MIN + normalized * (BRIGHTNESS_PULSE_MAX - BRIGHTNESS_PULSE_MIN)).toInt()
    }
    
    /**
     * Draw the two curtain panels with gap based on openness.
     */
    private fun drawCurtainPanels(canvas: Canvas, paint: Paint, openPercent: Int, brightness: Int) {
        // Calculate gap size (0% = no gap, 100% = full gap)
        val maxGap = MATRIX_SIZE - 4  // Leave 2 pixels on each side minimum
        val gapSize = (maxGap * openPercent / 100f).toInt()
        val halfGap = gapSize / 2
        
        val center = MATRIX_SIZE / 2
        val leftEnd = center - halfGap - 1
        val rightStart = center + halfGap
        
        // Draw curtain panels (between top and bottom frame)
        for (y in 2 until MATRIX_SIZE - 2) {
            // Left panel
            paint.color = colorWithBrightness(brightness)
            for (x in 0..leftEnd.coerceAtLeast(0)) {
                canvas.drawPoint(x.toFloat(), y.toFloat(), paint)
            }
            
            // Right panel
            for (x in rightStart.coerceAtMost(MATRIX_SIZE - 1) until MATRIX_SIZE) {
                canvas.drawPoint(x.toFloat(), y.toFloat(), paint)
            }
            
            // Draw curtain texture (vertical lines every 3 pixels)
            paint.color = colorWithBrightness(brightness * 7 / 10)
            for (x in 0..leftEnd.coerceAtLeast(0) step 3) {
                canvas.drawPoint(x.toFloat(), y.toFloat(), paint)
            }
            for (x in rightStart.coerceAtMost(MATRIX_SIZE - 1) until MATRIX_SIZE step 3) {
                canvas.drawPoint(x.toFloat(), y.toFloat(), paint)
            }
        }
    }
    
    /**
     * Create a grayscale color with given brightness (0-255).
     */
    private fun colorWithBrightness(brightness: Int): Int {
        val b = brightness.coerceIn(0, 255)
        return Color.rgb(b, b, b)
    }
}
