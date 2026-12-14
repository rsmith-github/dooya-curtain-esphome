package com.curtainglyph.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.curtainglyph.model.CurtainState
import com.curtainglyph.mqtt.CurtainMqttClient

/**
 * Generates Glyph Matrix frames for curtain visualization.
 * The Phone (3) has a 25x25 LED matrix.
 */
class GlyphAnimator(private val context: Context) {

    private val paint = Paint().apply {
        isAntiAlias = false
        style = Paint.Style.FILL
    }

    companion object {
        const val MATRIX_SIZE = 25
        
        // Brightness levels (0-255)
        const val BRIGHTNESS_HIGH = 255
        const val BRIGHTNESS_MED = 180
        const val BRIGHTNESS_LOW = 100
        const val BRIGHTNESS_DIM = 50
        const val BRIGHTNESS_OFF = 0

        // Animation timing
        const val TRAVEL_TIME_MS = 40_000L
        const val PULSE_PERIOD_MS = 2000L
        const val FLASH_DURATION_MS = 300L
    }

    /**
     * Creates a bitmap showing current curtain state.
     * Two vertical panels with a gap proportional to openness.
     */
    fun createCurtainFrame(state: CurtainState, connectionState: CurtainMqttClient.ConnectionState): Bitmap {
        val bitmap = Bitmap.createBitmap(MATRIX_SIZE, MATRIX_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)

        when {
            connectionState == CurtainMqttClient.ConnectionState.ERROR ||
            connectionState == CurtainMqttClient.ConnectionState.DISCONNECTED -> {
                drawErrorIcon(canvas)
            }
            !state.online -> {
                drawOfflineIcon(canvas)
            }
            !state.positionKnown || state.position == null -> {
                drawStandbyIcon(canvas, System.currentTimeMillis())
            }
            else -> {
                drawCurtainPanels(canvas, state.position)
            }
        }

        return bitmap
    }

    /**
     * Creates an animated frame for when curtains are moving.
     * Animates the panels sliding apart/together based on movement direction.
     */
    fun createMovingFrame(
        state: CurtainState,
        movementStartTime: Long,
        currentTime: Long
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(MATRIX_SIZE, MATRIX_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)

        val elapsed = currentTime - movementStartTime
        val progress = (elapsed.toFloat() / TRAVEL_TIME_MS).coerceIn(0f, 1f)

        // Calculate animated position
        val startPosition = state.position ?: 50
        val targetPosition = when (state.movement) {
            CurtainState.Movement.OPENING -> 100
            CurtainState.Movement.CLOSING -> 0
            else -> startPosition
        }

        val animatedPosition = startPosition + ((targetPosition - startPosition) * progress).toInt()
        drawCurtainPanels(canvas, animatedPosition.coerceIn(0, 100))

        // Add movement indicator arrows
        drawMovementIndicator(canvas, state.movement)

        return bitmap
    }

    /**
     * Creates a brief confirmation flash frame.
     */
    fun createFlashFrame(): Bitmap {
        val bitmap = Bitmap.createBitmap(MATRIX_SIZE, MATRIX_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        
        paint.color = Color.rgb(BRIGHTNESS_MED, BRIGHTNESS_MED, BRIGHTNESS_MED)
        canvas.drawRect(0f, 0f, MATRIX_SIZE.toFloat(), MATRIX_SIZE.toFloat(), paint)
        
        return bitmap
    }

    /**
     * Draws two curtain panels with a gap proportional to openness.
     * 0% = panels meet in middle (closed)
     * 100% = panels at edges (fully open)
     */
    private fun drawCurtainPanels(canvas: Canvas, openPercent: Int) {
        val halfMatrix = MATRIX_SIZE / 2
        val maxGap = MATRIX_SIZE - 4 // Leave 2px border on each side
        val gapWidth = (maxGap * openPercent / 100f).toInt()
        val halfGap = gapWidth / 2

        // Left panel (from left edge to center minus half gap)
        val leftPanelEnd = halfMatrix - halfGap
        // Right panel (from center plus half gap to right edge)
        val rightPanelStart = halfMatrix + halfGap

        paint.color = Color.rgb(BRIGHTNESS_HIGH, BRIGHTNESS_HIGH, BRIGHTNESS_HIGH)

        // Draw left panel
        if (leftPanelEnd > 0) {
            canvas.drawRect(0f, 2f, leftPanelEnd.toFloat(), (MATRIX_SIZE - 2).toFloat(), paint)
        }

        // Draw right panel
        if (rightPanelStart < MATRIX_SIZE) {
            canvas.drawRect(rightPanelStart.toFloat(), 2f, MATRIX_SIZE.toFloat(), (MATRIX_SIZE - 2).toFloat(), paint)
        }

        // Draw curtain rod at top
        paint.color = Color.rgb(BRIGHTNESS_MED, BRIGHTNESS_MED, BRIGHTNESS_MED)
        canvas.drawRect(0f, 0f, MATRIX_SIZE.toFloat(), 2f, paint)
    }

    /**
     * Draws movement indicator arrows.
     */
    private fun drawMovementIndicator(canvas: Canvas, movement: CurtainState.Movement) {
        paint.color = Color.rgb(BRIGHTNESS_DIM, BRIGHTNESS_DIM, BRIGHTNESS_DIM)
        
        val centerY = MATRIX_SIZE / 2

        when (movement) {
            CurtainState.Movement.OPENING -> {
                // Arrows pointing outward (left arrow on left, right arrow on right)
                // Left arrow <
                canvas.drawRect(2f, (centerY - 1).toFloat(), 4f, (centerY + 2).toFloat(), paint)
                canvas.drawRect(4f, centerY.toFloat(), 5f, (centerY + 1).toFloat(), paint)
                // Right arrow >
                canvas.drawRect((MATRIX_SIZE - 4).toFloat(), (centerY - 1).toFloat(), (MATRIX_SIZE - 2).toFloat(), (centerY + 2).toFloat(), paint)
                canvas.drawRect((MATRIX_SIZE - 5).toFloat(), centerY.toFloat(), (MATRIX_SIZE - 4).toFloat(), (centerY + 1).toFloat(), paint)
            }
            CurtainState.Movement.CLOSING -> {
                // Arrows pointing inward
                // Right arrow on left side >
                canvas.drawRect(2f, (centerY - 1).toFloat(), 4f, (centerY + 2).toFloat(), paint)
                canvas.drawRect(4f, centerY.toFloat(), 5f, (centerY + 1).toFloat(), paint)
                // Left arrow on right side <
                canvas.drawRect((MATRIX_SIZE - 4).toFloat(), (centerY - 1).toFloat(), (MATRIX_SIZE - 2).toFloat(), (centerY + 2).toFloat(), paint)
                canvas.drawRect((MATRIX_SIZE - 5).toFloat(), centerY.toFloat(), (MATRIX_SIZE - 4).toFloat(), (centerY + 1).toFloat(), paint)
            }
            else -> {}
        }
    }

    /**
     * Draws a pulsing standby icon when position is unknown.
     * Resembles a curtain with question marks or pulsing effect.
     */
    private fun drawStandbyIcon(canvas: Canvas, currentTime: Long) {
        // Pulsing brightness
        val phase = (currentTime % PULSE_PERIOD_MS) / PULSE_PERIOD_MS.toFloat()
        val pulseValue = ((kotlin.math.sin(phase * 2 * Math.PI) + 1) / 2 * (BRIGHTNESS_MED - BRIGHTNESS_DIM) + BRIGHTNESS_DIM).toInt()

        paint.color = Color.rgb(pulseValue, pulseValue, pulseValue)

        // Draw curtain outline
        canvas.drawRect(0f, 0f, MATRIX_SIZE.toFloat(), 2f, paint) // rod
        
        // Semi-closed curtain shape
        canvas.drawRect(0f, 2f, 8f, (MATRIX_SIZE - 2).toFloat(), paint)
        canvas.drawRect((MATRIX_SIZE - 8).toFloat(), 2f, MATRIX_SIZE.toFloat(), (MATRIX_SIZE - 2).toFloat(), paint)

        // Question mark in center
        val qx = MATRIX_SIZE / 2
        val qy = MATRIX_SIZE / 2
        canvas.drawRect((qx - 2).toFloat(), (qy - 4).toFloat(), (qx + 2).toFloat(), (qy - 2).toFloat(), paint) // top
        canvas.drawRect((qx + 1).toFloat(), (qy - 2).toFloat(), (qx + 2).toFloat(), qy.toFloat(), paint) // right
        canvas.drawRect((qx - 1).toFloat(), qy.toFloat(), (qx + 1).toFloat(), (qy + 2).toFloat(), paint) // middle
        canvas.drawRect((qx - 1).toFloat(), (qy + 4).toFloat(), (qx + 1).toFloat(), (qy + 5).toFloat(), paint) // dot
    }

    /**
     * Draws an error/disconnected icon (X mark).
     */
    private fun drawErrorIcon(canvas: Canvas) {
        paint.color = Color.rgb(BRIGHTNESS_MED, BRIGHTNESS_LOW, BRIGHTNESS_LOW) // reddish

        // Draw X shape
        for (i in 0 until MATRIX_SIZE) {
            // Top-left to bottom-right diagonal
            canvas.drawRect(i.toFloat(), i.toFloat(), (i + 2).toFloat(), (i + 2).toFloat(), paint)
            // Top-right to bottom-left diagonal
            canvas.drawRect((MATRIX_SIZE - i - 2).toFloat(), i.toFloat(), (MATRIX_SIZE - i).toFloat(), (i + 2).toFloat(), paint)
        }
    }

    /**
     * Draws an offline icon (device offline but app connected).
     */
    private fun drawOfflineIcon(canvas: Canvas) {
        paint.color = Color.rgb(BRIGHTNESS_DIM, BRIGHTNESS_DIM, BRIGHTNESS_DIM)

        // Draw curtain shape faded
        canvas.drawRect(0f, 0f, MATRIX_SIZE.toFloat(), 2f, paint)
        canvas.drawRect(0f, 2f, 6f, (MATRIX_SIZE - 2).toFloat(), paint)
        canvas.drawRect((MATRIX_SIZE - 6).toFloat(), 2f, MATRIX_SIZE.toFloat(), (MATRIX_SIZE - 2).toFloat(), paint)

        // Draw "zzz" sleep indicator
        paint.color = Color.rgb(BRIGHTNESS_LOW, BRIGHTNESS_LOW, BRIGHTNESS_LOW)
        val cx = MATRIX_SIZE / 2
        canvas.drawRect((cx - 3).toFloat(), 10f, (cx + 3).toFloat(), 12f, paint)
        canvas.drawRect((cx - 2).toFloat(), 13f, (cx + 2).toFloat(), 15f, paint)
        canvas.drawRect((cx - 1).toFloat(), 16f, (cx + 1).toFloat(), 18f, paint)
    }
}
