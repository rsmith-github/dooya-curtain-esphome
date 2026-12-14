package com.curtainglyph.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.curtainglyph.model.CurtainState
import com.curtainglyph.mqtt.CurtainMqttClient

/**
 * Generates Glyph Matrix frames for roller blind visualization.
 * The Phone (3) has a 25x25 LED matrix.
 *
 * Roller blind orientation:
 * - Open (100%) = blind rolled up, just a thin bar at top
 * - Closed (0%) = blind fully down, shade fills to bottom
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

        // Roller blind dimensions
        const val ROLLER_HEIGHT = 3  // Height of the roller bar at top
        const val SIDE_MARGIN = 2    // Margin on left/right sides
    }

    /**
     * Creates a bitmap showing current roller blind state.
     * Shade hangs from top, bottom edge at current position.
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
                drawRollerBlind(canvas, state.position)
            }
        }

        return bitmap
    }

    /**
     * Creates an animated frame for when blinds are moving.
     * Animates the shade edge rolling up/down based on movement direction.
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
        drawRollerBlind(canvas, animatedPosition.coerceIn(0, 100))

        // Add movement indicator arrows
        drawMovementIndicator(canvas, state.movement, animatedPosition)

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
     * Draws a roller blind with shade hanging from top.
     * 0% (closed) = shade extends to bottom
     * 100% (open) = shade rolled up, just the roller bar visible
     *
     * The shade area represents the blind material blocking light.
     */
    private fun drawRollerBlind(canvas: Canvas, openPercent: Int) {
        // Calculate shade bottom position
        // At 0% open (closed): shade goes all the way down
        // At 100% open: shade is rolled up (just the roller visible)
        val shadeAreaHeight = MATRIX_SIZE - ROLLER_HEIGHT
        val shadeBottom = ROLLER_HEIGHT + (shadeAreaHeight * (100 - openPercent) / 100)

        // Draw roller bar at top (always visible)
        paint.color = Color.rgb(BRIGHTNESS_MED, BRIGHTNESS_MED, BRIGHTNESS_MED)
        canvas.drawRect(
            SIDE_MARGIN.toFloat(),
            0f,
            (MATRIX_SIZE - SIDE_MARGIN).toFloat(),
            ROLLER_HEIGHT.toFloat(),
            paint
        )

        // Draw shade (the blind material hanging down)
        if (shadeBottom > ROLLER_HEIGHT) {
            paint.color = Color.rgb(BRIGHTNESS_HIGH, BRIGHTNESS_HIGH, BRIGHTNESS_HIGH)
            canvas.drawRect(
                SIDE_MARGIN.toFloat(),
                ROLLER_HEIGHT.toFloat(),
                (MATRIX_SIZE - SIDE_MARGIN).toFloat(),
                shadeBottom.toFloat(),
                paint
            )

            // Draw bottom edge/bar of the shade (slightly dimmer)
            if (shadeBottom < MATRIX_SIZE - 1) {
                paint.color = Color.rgb(BRIGHTNESS_MED, BRIGHTNESS_MED, BRIGHTNESS_MED)
                canvas.drawRect(
                    SIDE_MARGIN.toFloat(),
                    (shadeBottom - 1).toFloat(),
                    (MATRIX_SIZE - SIDE_MARGIN).toFloat(),
                    shadeBottom.toFloat(),
                    paint
                )
            }
        }
    }

    /**
     * Draws movement indicator arrows (vertical, pointing up or down).
     */
    private fun drawMovementIndicator(canvas: Canvas, movement: CurtainState.Movement, position: Int) {
        paint.color = Color.rgb(BRIGHTNESS_DIM, BRIGHTNESS_DIM, BRIGHTNESS_DIM)
        
        val centerX = MATRIX_SIZE / 2

        when (movement) {
            CurtainState.Movement.OPENING -> {
                // Up arrow (rolling up) - draw below the shade if there's room
                val arrowY = MATRIX_SIZE - 5
                if (arrowY > ROLLER_HEIGHT + (MATRIX_SIZE - ROLLER_HEIGHT) * (100 - position) / 100 + 2) {
                    // Arrow pointing up ^
                    canvas.drawRect((centerX - 1).toFloat(), (arrowY + 2).toFloat(), (centerX + 2).toFloat(), (arrowY + 4).toFloat(), paint)
                    canvas.drawRect((centerX).toFloat(), arrowY.toFloat(), (centerX + 1).toFloat(), (arrowY + 3).toFloat(), paint)
                    canvas.drawRect((centerX - 2).toFloat(), (arrowY + 1).toFloat(), (centerX - 1).toFloat(), (arrowY + 2).toFloat(), paint)
                    canvas.drawRect((centerX + 2).toFloat(), (arrowY + 1).toFloat(), (centerX + 3).toFloat(), (arrowY + 2).toFloat(), paint)
                }
            }
            CurtainState.Movement.CLOSING -> {
                // Down arrow (rolling down) - draw below the shade edge
                val shadeBottom = ROLLER_HEIGHT + (MATRIX_SIZE - ROLLER_HEIGHT) * (100 - position) / 100
                val arrowY = shadeBottom + 3
                if (arrowY < MATRIX_SIZE - 3) {
                    // Arrow pointing down v
                    canvas.drawRect((centerX - 1).toFloat(), arrowY.toFloat(), (centerX + 2).toFloat(), (arrowY + 2).toFloat(), paint)
                    canvas.drawRect((centerX).toFloat(), (arrowY + 1).toFloat(), (centerX + 1).toFloat(), (arrowY + 4).toFloat(), paint)
                    canvas.drawRect((centerX - 2).toFloat(), (arrowY + 2).toFloat(), (centerX - 1).toFloat(), (arrowY + 3).toFloat(), paint)
                    canvas.drawRect((centerX + 2).toFloat(), (arrowY + 2).toFloat(), (centerX + 3).toFloat(), (arrowY + 3).toFloat(), paint)
                }
            }
            else -> {}
        }
    }

    /**
     * Draws a pulsing standby icon when position is unknown.
     * Shows a half-drawn blind with question mark.
     */
    private fun drawStandbyIcon(canvas: Canvas, currentTime: Long) {
        // Pulsing brightness
        val phase = (currentTime % PULSE_PERIOD_MS) / PULSE_PERIOD_MS.toFloat()
        val pulseValue = ((kotlin.math.sin(phase * 2 * Math.PI) + 1) / 2 * (BRIGHTNESS_MED - BRIGHTNESS_DIM) + BRIGHTNESS_DIM).toInt()

        paint.color = Color.rgb(pulseValue, pulseValue, pulseValue)

        // Draw roller bar at top
        canvas.drawRect(
            SIDE_MARGIN.toFloat(),
            0f,
            (MATRIX_SIZE - SIDE_MARGIN).toFloat(),
            ROLLER_HEIGHT.toFloat(),
            paint
        )

        // Draw partial shade (about half down)
        val halfwayDown = MATRIX_SIZE / 2
        canvas.drawRect(
            SIDE_MARGIN.toFloat(),
            ROLLER_HEIGHT.toFloat(),
            (MATRIX_SIZE - SIDE_MARGIN).toFloat(),
            halfwayDown.toFloat(),
            paint
        )

        // Question mark below the shade
        val qx = MATRIX_SIZE / 2
        val qy = halfwayDown + 6
        canvas.drawRect((qx - 2).toFloat(), (qy - 3).toFloat(), (qx + 2).toFloat(), (qy - 1).toFloat(), paint) // top curve
        canvas.drawRect((qx + 1).toFloat(), (qy - 1).toFloat(), (qx + 2).toFloat(), (qy + 1).toFloat(), paint) // right side
        canvas.drawRect((qx - 1).toFloat(), (qy + 1).toFloat(), (qx + 1).toFloat(), (qy + 3).toFloat(), paint) // middle
        canvas.drawRect((qx - 1).toFloat(), (qy + 5).toFloat(), (qx + 1).toFloat(), (qy + 6).toFloat(), paint) // dot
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
     * Shows a faded roller blind shape with sleep indicator.
     */
    private fun drawOfflineIcon(canvas: Canvas) {
        paint.color = Color.rgb(BRIGHTNESS_DIM, BRIGHTNESS_DIM, BRIGHTNESS_DIM)

        // Draw roller bar at top (faded)
        canvas.drawRect(
            SIDE_MARGIN.toFloat(),
            0f,
            (MATRIX_SIZE - SIDE_MARGIN).toFloat(),
            ROLLER_HEIGHT.toFloat(),
            paint
        )

        // Draw partial shade (faded)
        canvas.drawRect(
            SIDE_MARGIN.toFloat(),
            ROLLER_HEIGHT.toFloat(),
            (MATRIX_SIZE - SIDE_MARGIN).toFloat(),
            (MATRIX_SIZE * 2 / 3).toFloat(),
            paint
        )

        // Draw "zzz" sleep indicator at bottom
        paint.color = Color.rgb(BRIGHTNESS_LOW, BRIGHTNESS_LOW, BRIGHTNESS_LOW)
        val cx = MATRIX_SIZE / 2
        val zy = MATRIX_SIZE - 8
        canvas.drawRect((cx - 3).toFloat(), zy.toFloat(), (cx + 3).toFloat(), (zy + 2).toFloat(), paint)
        canvas.drawRect((cx - 2).toFloat(), (zy + 3).toFloat(), (cx + 2).toFloat(), (zy + 5).toFloat(), paint)
        canvas.drawRect((cx - 1).toFloat(), (zy + 6).toFloat(), (cx + 1).toFloat(), (zy + 8).toFloat(), paint)
    }
}
