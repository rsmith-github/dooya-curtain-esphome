package com.curtainglyph.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.curtainglyph.model.CurtainState
import com.curtainglyph.mqtt.CurtainMqttClient
import java.util.Calendar
import kotlin.math.sin

/**
 * Generates Glyph Matrix frames for roller blind visualization.
 * The Phone (3) has a 25x25 LED matrix.
 *
 * Visual states:
 * - Connected + synced: roller blind with position
 * - Connecting: wifi icon with spinner
 * - Disconnected: crossed-out wifi with sad face
 * - Syncing: spinner overlay
 * - Device offline: sleeping face with zzz
 */
class GlyphAnimator(private val context: Context) {

    private val paint = Paint().apply {
        isAntiAlias = false
        style = Paint.Style.FILL
    }

    companion object {
        const val MATRIX_SIZE = 25
        
        const val BRIGHTNESS_HIGH = 255
        const val BRIGHTNESS_MED = 180
        const val BRIGHTNESS_LOW = 100
        const val BRIGHTNESS_DIM = 50
        const val BRIGHTNESS_VDIM = 25

        const val TRAVEL_TIME_MS = 40_000L
        const val PULSE_PERIOD_MS = 2000L
        const val BREATH_PERIOD_MS = 4000L
        const val FLASH_DURATION_MS = 300L
        const val RIPPLE_DURATION_MS = 500L
        const val BOUNCE_DURATION_MS = 400L
        const val SPINNER_PERIOD_MS = 1000L

        const val ROLLER_HEIGHT = 3
        const val SIDE_MARGIN = 2
        const val TEXTURE_SPACING = 3
    }
    
    private var lastRippleTime: Long = 0
    private var lastBounceTime: Long = 0
    private var bounceDirection: Int = 0

    fun createCurtainFrame(
        state: CurtainState, 
        connectionState: CurtainMqttClient.ConnectionState,
        syncState: CurtainMqttClient.SyncState = CurtainMqttClient.SyncState.SYNCED
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(MATRIX_SIZE, MATRIX_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val now = System.currentTimeMillis()

        when {
            connectionState == CurtainMqttClient.ConnectionState.CONNECTING -> {
                drawConnectingIcon(canvas, now)
            }
            syncState == CurtainMqttClient.SyncState.SYNCING -> {
                drawSyncingSpinner(canvas, now)
            }
            connectionState == CurtainMqttClient.ConnectionState.ERROR ||
            connectionState == CurtainMqttClient.ConnectionState.DISCONNECTED -> {
                drawDisconnectedIcon(canvas, now)
            }
            !state.online -> {
                drawSleepingFace(canvas, now)
            }
            !state.positionKnown || state.position == null -> {
                drawStandbyIcon(canvas, now)
            }
            else -> {
                val pos = state.displayPosition ?: state.position ?: 50
                drawRollerBlind(canvas, pos, state.isEstimated, now)
                drawTimeIcon(canvas, pos, now)
                drawIdleBreathing(canvas, pos, now)
            }
        }
        
        if (now - lastRippleTime < RIPPLE_DURATION_MS) {
            drawRipple(canvas, now - lastRippleTime)
        }

        return bitmap
    }

    fun createMovingFrame(
        state: CurtainState,
        movementStartTime: Long,
        currentTime: Long
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(MATRIX_SIZE, MATRIX_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)

        val elapsed = currentTime - movementStartTime
        var progress = (elapsed.toFloat() / TRAVEL_TIME_MS).coerceIn(0f, 1f)
        progress = 1f - (1f - progress) * (1f - progress) * (1f - progress)

        val startPosition = state.movementStartPosition ?: state.position ?: 50
        val targetPosition = when (state.movement) {
            CurtainState.Movement.OPENING -> 100
            CurtainState.Movement.CLOSING -> 0
            else -> startPosition
        }

        var animatedPosition = startPosition + ((targetPosition - startPosition) * progress).toInt()
        animatedPosition = animatedPosition.coerceIn(0, 100)
        
        val atEndStop = (animatedPosition >= 99 && state.movement == CurtainState.Movement.OPENING) ||
                       (animatedPosition <= 1 && state.movement == CurtainState.Movement.CLOSING)
        
        if (atEndStop && lastBounceTime == 0L) {
            lastBounceTime = currentTime
            bounceDirection = if (state.movement == CurtainState.Movement.OPENING) 1 else -1
        }
        
        if (lastBounceTime > 0 && currentTime - lastBounceTime < BOUNCE_DURATION_MS) {
            val bounceProgress = (currentTime - lastBounceTime).toFloat() / BOUNCE_DURATION_MS
            val bounceOffset = (sin(bounceProgress * Math.PI * 2) * 3 * (1 - bounceProgress)).toInt()
            animatedPosition = (animatedPosition + bounceOffset * bounceDirection).coerceIn(0, 100)
        } else if (currentTime - lastBounceTime >= BOUNCE_DURATION_MS) {
            lastBounceTime = 0
        }

        drawRollerBlind(canvas, animatedPosition, isEstimated = true, currentTime)
        drawMovementIndicator(canvas, state.movement, animatedPosition, currentTime)
        drawTimeIcon(canvas, animatedPosition, currentTime)

        return bitmap
    }
    
    fun createStopFrame(currentTime: Long): Bitmap {
        val bitmap = Bitmap.createBitmap(MATRIX_SIZE, MATRIX_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        
        paint.color = Color.rgb(BRIGHTNESS_HIGH, BRIGHTNESS_HIGH, BRIGHTNESS_HIGH)
        val cx = MATRIX_SIZE / 2
        val barWidth = 3
        val barHeight = 11
        val barGap = 4
        val y = (MATRIX_SIZE - barHeight) / 2
        
        canvas.drawRect(
            (cx - barGap - barWidth).toFloat(), y.toFloat(),
            (cx - barGap).toFloat(), (y + barHeight).toFloat(), paint
        )
        canvas.drawRect(
            (cx + barGap - barWidth + 1).toFloat(), y.toFloat(),
            (cx + barGap + 1).toFloat(), (y + barHeight).toFloat(), paint
        )
        
        return bitmap
    }

    fun createFlashFrame(): Bitmap {
        lastRippleTime = System.currentTimeMillis()
        val bitmap = Bitmap.createBitmap(MATRIX_SIZE, MATRIX_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        
        paint.color = Color.rgb(BRIGHTNESS_MED, BRIGHTNESS_MED, BRIGHTNESS_MED)
        canvas.drawRect(0f, 0f, MATRIX_SIZE.toFloat(), MATRIX_SIZE.toFloat(), paint)
        
        return bitmap
    }
    
    fun notifyPress() {
        lastRippleTime = System.currentTimeMillis()
    }

    private fun drawRollerBlind(canvas: Canvas, openPercent: Int, isEstimated: Boolean, now: Long) {
        val shadeAreaHeight = MATRIX_SIZE - ROLLER_HEIGHT
        val shadeBottom = ROLLER_HEIGHT + (shadeAreaHeight * (100 - openPercent) / 100)

        paint.color = Color.rgb(BRIGHTNESS_MED, BRIGHTNESS_MED, BRIGHTNESS_MED)
        canvas.drawRect(
            SIDE_MARGIN.toFloat(), 0f,
            (MATRIX_SIZE - SIDE_MARGIN).toFloat(), ROLLER_HEIGHT.toFloat(),
            paint
        )

        if (shadeBottom > ROLLER_HEIGHT) {
            val baseColor = if (isEstimated) BRIGHTNESS_MED else BRIGHTNESS_HIGH
            
            for (y in ROLLER_HEIGHT until shadeBottom) {
                for (x in SIDE_MARGIN until (MATRIX_SIZE - SIDE_MARGIN)) {
                    val isSlat = (y - ROLLER_HEIGHT) % TEXTURE_SPACING == 0
                    val brightness = if (isSlat) (baseColor * 0.85).toInt() else baseColor
                    val variation = if ((x + y) % 7 == 0) -10 else 0
                    val finalBrightness = (brightness + variation).coerceIn(0, 255)
                    
                    paint.color = Color.rgb(finalBrightness, finalBrightness, finalBrightness)
                    canvas.drawRect(x.toFloat(), y.toFloat(), (x + 1).toFloat(), (y + 1).toFloat(), paint)
                }
            }

            if (shadeBottom < MATRIX_SIZE - 1) {
                paint.color = Color.rgb(BRIGHTNESS_MED, BRIGHTNESS_MED, BRIGHTNESS_MED)
                canvas.drawRect(
                    SIDE_MARGIN.toFloat(), (shadeBottom - 1).toFloat(),
                    (MATRIX_SIZE - SIDE_MARGIN).toFloat(), shadeBottom.toFloat(),
                    paint
                )
            }
            
            if (isEstimated) {
                paint.color = Color.rgb(BRIGHTNESS_DIM, BRIGHTNESS_DIM, BRIGHTNESS_DIM)
                canvas.drawRect(1f, 1f, 3f, 2f, paint)
                canvas.drawRect(2f, 2f, 4f, 3f, paint)
            }
        }
    }
    
    private fun drawTimeIcon(canvas: Canvas, position: Int, now: Long) {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val isNight = hour < 6 || hour >= 20
        
        val shadeBottom = ROLLER_HEIGHT + ((MATRIX_SIZE - ROLLER_HEIGHT) * (100 - position) / 100)
        val iconY = if (shadeBottom < MATRIX_SIZE - 8) shadeBottom + 4 else MATRIX_SIZE - 6
        val iconX = MATRIX_SIZE - 6
        
        if (position > 60 && !isNight) {
            drawSun(canvas, iconX, iconY, now)
        } else if (position < 30 && isNight) {
            drawMoonStars(canvas, iconX, iconY, now)
        }
    }
    
    private fun drawSun(canvas: Canvas, cx: Int, cy: Int, now: Long) {
        val pulse = ((sin(now / 1000.0 * Math.PI) + 1) / 2 * 20).toInt()
        val brightness = BRIGHTNESS_HIGH - pulse
        
        paint.color = Color.rgb(brightness, (brightness * 0.9).toInt(), (brightness * 0.5).toInt())
        canvas.drawRect((cx-1).toFloat(), (cy-1).toFloat(), (cx+2).toFloat(), (cy+2).toFloat(), paint)
        
        paint.color = Color.rgb((brightness*0.6).toInt(), (brightness*0.5).toInt(), (brightness*0.3).toInt())
        canvas.drawRect((cx).toFloat(), (cy-2).toFloat(), (cx+1).toFloat(), (cy-1).toFloat(), paint)
        canvas.drawRect((cx).toFloat(), (cy+2).toFloat(), (cx+1).toFloat(), (cy+3).toFloat(), paint)
        canvas.drawRect((cx-2).toFloat(), (cy).toFloat(), (cx-1).toFloat(), (cy+1).toFloat(), paint)
        canvas.drawRect((cx+2).toFloat(), (cy).toFloat(), (cx+3).toFloat(), (cy+1).toFloat(), paint)
    }
    
    private fun drawMoonStars(canvas: Canvas, cx: Int, cy: Int, now: Long) {
        paint.color = Color.rgb(BRIGHTNESS_LOW, BRIGHTNESS_LOW, (BRIGHTNESS_LOW * 1.2).toInt().coerceAtMost(255))
        canvas.drawRect((cx-1).toFloat(), (cy-1).toFloat(), (cx+2).toFloat(), (cy+2).toFloat(), paint)
        paint.color = Color.BLACK
        canvas.drawRect((cx).toFloat(), (cy-1).toFloat(), (cx+2).toFloat(), (cy+1).toFloat(), paint)
        
        val twinkle1 = ((sin(now / 500.0 * Math.PI) + 1) / 2 * 50 + 20).toInt()
        val twinkle2 = ((sin(now / 700.0 * Math.PI + 1) + 1) / 2 * 50 + 20).toInt()
        
        paint.color = Color.rgb(twinkle1, twinkle1, twinkle1)
        canvas.drawRect((cx-3).toFloat(), (cy-2).toFloat(), (cx-2).toFloat(), (cy-1).toFloat(), paint)
        
        paint.color = Color.rgb(twinkle2, twinkle2, twinkle2)
        canvas.drawRect((cx+1).toFloat(), (cy+3).toFloat(), (cx+2).toFloat(), (cy+4).toFloat(), paint)
    }
    
    private fun drawIdleBreathing(canvas: Canvas, position: Int, now: Long) {
        val breathPhase = (now % BREATH_PERIOD_MS) / BREATH_PERIOD_MS.toFloat()
        val breathValue = ((sin(breathPhase * 2 * Math.PI) + 1) / 2 * 15).toInt()
        
        if (breathValue > 5) {
            paint.color = Color.rgb(breathValue, breathValue, breathValue)
            canvas.drawRect(
                (SIDE_MARGIN + 1).toFloat(), 1f,
                (MATRIX_SIZE - SIDE_MARGIN - 1).toFloat(), 2f,
                paint
            )
        }
    }

    private fun drawMovementIndicator(canvas: Canvas, movement: CurtainState.Movement, position: Int, now: Long) {
        val pulse = ((sin(now / 300.0 * Math.PI) + 1) / 2 * 50 + BRIGHTNESS_DIM).toInt()
        paint.color = Color.rgb(pulse, pulse, pulse)
        
        val centerX = MATRIX_SIZE / 2
        val shadeBottom = ROLLER_HEIGHT + (MATRIX_SIZE - ROLLER_HEIGHT) * (100 - position) / 100

        when (movement) {
            CurtainState.Movement.OPENING -> {
                val arrowY = maxOf(shadeBottom + 4, MATRIX_SIZE - 7)
                if (arrowY < MATRIX_SIZE - 2) {
                    drawUpArrow(canvas, centerX, arrowY)
                    if (arrowY < MATRIX_SIZE - 5) {
                        paint.color = Color.rgb(pulse/2, pulse/2, pulse/2)
                        drawUpArrow(canvas, centerX, arrowY + 3)
                    }
                }
            }
            CurtainState.Movement.CLOSING -> {
                val arrowY = maxOf(shadeBottom + 2, 8)
                if (arrowY < MATRIX_SIZE - 4) {
                    drawDownArrow(canvas, centerX, arrowY)
                    if (arrowY < MATRIX_SIZE - 7) {
                        paint.color = Color.rgb(pulse/2, pulse/2, pulse/2)
                        drawDownArrow(canvas, centerX, arrowY + 3)
                    }
                }
            }
            else -> {}
        }
    }
    
    private fun drawUpArrow(canvas: Canvas, cx: Int, y: Int) {
        canvas.drawRect((cx).toFloat(), y.toFloat(), (cx+1).toFloat(), (y+1).toFloat(), paint)
        canvas.drawRect((cx-1).toFloat(), (y+1).toFloat(), (cx+2).toFloat(), (y+2).toFloat(), paint)
        canvas.drawRect((cx-2).toFloat(), (y+2).toFloat(), (cx+3).toFloat(), (y+3).toFloat(), paint)
    }
    
    private fun drawDownArrow(canvas: Canvas, cx: Int, y: Int) {
        canvas.drawRect((cx-2).toFloat(), y.toFloat(), (cx+3).toFloat(), (y+1).toFloat(), paint)
        canvas.drawRect((cx-1).toFloat(), (y+1).toFloat(), (cx+2).toFloat(), (y+2).toFloat(), paint)
        canvas.drawRect((cx).toFloat(), (y+2).toFloat(), (cx+1).toFloat(), (y+3).toFloat(), paint)
    }
    
    private fun drawRipple(canvas: Canvas, elapsed: Long) {
        val progress = elapsed.toFloat() / RIPPLE_DURATION_MS
        val radius = (progress * MATRIX_SIZE / 2).toInt()
        val alpha = ((1 - progress) * BRIGHTNESS_DIM).toInt()
        
        if (alpha > 0) {
            paint.color = Color.rgb(alpha, alpha, alpha)
            val cx = MATRIX_SIZE / 2
            val cy = MATRIX_SIZE / 2
            
            for (angle in 0 until 360 step 15) {
                val rad = Math.toRadians(angle.toDouble())
                val x = (cx + radius * kotlin.math.cos(rad)).toInt()
                val y = (cy + radius * kotlin.math.sin(rad)).toInt()
                if (x in 0 until MATRIX_SIZE && y in 0 until MATRIX_SIZE) {
                    canvas.drawRect(x.toFloat(), y.toFloat(), (x+1).toFloat(), (y+1).toFloat(), paint)
                }
            }
        }
    }
    
    /**
     * Connecting animation: wifi icon with rotating spinner
     */
    private fun drawConnectingIcon(canvas: Canvas, now: Long) {
        val cx = MATRIX_SIZE / 2
        
        // WiFi icon (arcs) - dim
        paint.color = Color.rgb(BRIGHTNESS_DIM, BRIGHTNESS_DIM, BRIGHTNESS_DIM)
        
        // Outer arc
        for (i in -4..4) {
            val y = 8 - kotlin.math.abs(i) / 2
            canvas.drawRect((cx + i).toFloat(), y.toFloat(), (cx + i + 1).toFloat(), (y + 1).toFloat(), paint)
        }
        
        // Middle arc
        for (i in -2..2) {
            val y = 11 - kotlin.math.abs(i) / 2
            canvas.drawRect((cx + i).toFloat(), y.toFloat(), (cx + i + 1).toFloat(), (y + 1).toFloat(), paint)
        }
        
        // Center dot
        paint.color = Color.rgb(BRIGHTNESS_LOW, BRIGHTNESS_LOW, BRIGHTNESS_LOW)
        canvas.drawRect((cx - 1).toFloat(), 13f, (cx + 2).toFloat(), 15f, paint)
        
        // Rotating spinner below
        val rotation = ((now % SPINNER_PERIOD_MS) / SPINNER_PERIOD_MS.toFloat() * 360).toInt()
        val spinnerY = 20
        val spinnerRadius = 3
        
        for (i in 0 until 8) {
            val angle = rotation + i * 45
            val alpha = BRIGHTNESS_MED - i * 20
            if (alpha > 0) {
                paint.color = Color.rgb(alpha, alpha, alpha)
                val rad = Math.toRadians(angle.toDouble())
                val x = (cx + spinnerRadius * kotlin.math.cos(rad)).toInt()
                val y = (spinnerY + spinnerRadius * kotlin.math.sin(rad)).toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x+1).toFloat(), (y+1).toFloat(), paint)
            }
        }
    }
    
    /**
     * Syncing spinner animation.
     */
    private fun drawSyncingSpinner(canvas: Canvas, now: Long) {
        val cx = MATRIX_SIZE / 2
        val cy = MATRIX_SIZE / 2
        val radius = 6
        
        val rotation = ((now % SPINNER_PERIOD_MS) / SPINNER_PERIOD_MS.toFloat() * 360).toInt()
        
        for (i in 0 until 8) {
            val angle = rotation + i * 45
            val alpha = BRIGHTNESS_HIGH - i * 25
            if (alpha > 0) {
                paint.color = Color.rgb(alpha, alpha, alpha)
                val rad = Math.toRadians(angle.toDouble())
                val x = (cx + radius * kotlin.math.cos(rad)).toInt()
                val y = (cy + radius * kotlin.math.sin(rad)).toInt()
                canvas.drawRect(x.toFloat(), y.toFloat(), (x+2).toFloat(), (y+2).toFloat(), paint)
            }
        }
        
        paint.color = Color.rgb(BRIGHTNESS_DIM, BRIGHTNESS_DIM, BRIGHTNESS_DIM)
        canvas.drawRect((cx-1).toFloat(), (cy-1).toFloat(), (cx+2).toFloat(), (cy+2).toFloat(), paint)
    }
    
    /**
     * Disconnected: crossed-out wifi with sad face
     */
    private fun drawDisconnectedIcon(canvas: Canvas, now: Long) {
        val cx = MATRIX_SIZE / 2
        
        // WiFi icon (crossed out) - dim
        paint.color = Color.rgb(BRIGHTNESS_DIM, BRIGHTNESS_DIM, BRIGHTNESS_DIM)
        
        // Outer arc
        for (i in -4..4) {
            val y = 6 - kotlin.math.abs(i) / 2
            canvas.drawRect((cx + i).toFloat(), y.toFloat(), (cx + i + 1).toFloat(), (y + 1).toFloat(), paint)
        }
        
        // Middle arc
        for (i in -2..2) {
            val y = 9 - kotlin.math.abs(i) / 2
            canvas.drawRect((cx + i).toFloat(), y.toFloat(), (cx + i + 1).toFloat(), (y + 1).toFloat(), paint)
        }
        
        // Center dot
        canvas.drawRect((cx).toFloat(), 11f, (cx + 1).toFloat(), 12f, paint)
        
        // Cross-out line (diagonal)
        paint.color = Color.rgb(BRIGHTNESS_LOW, BRIGHTNESS_LOW, BRIGHTNESS_LOW)
        for (i in 0..10) {
            val x = cx - 5 + i
            val y = 3 + i
            if (y < 14) {
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + 1).toFloat(), (y + 1).toFloat(), paint)
            }
        }
        
        // Sad face below
        paint.color = Color.rgb(BRIGHTNESS_DIM, BRIGHTNESS_DIM, BRIGHTNESS_DIM)
        
        // Sad eyes (looking down)
        canvas.drawRect((cx - 4).toFloat(), 17f, (cx - 2).toFloat(), 18f, paint)
        canvas.drawRect((cx + 2).toFloat(), 17f, (cx + 4).toFloat(), 18f, paint)
        
        // Frown
        canvas.drawRect((cx - 3).toFloat(), 21f, (cx + 4).toFloat(), 22f, paint)
        canvas.drawRect((cx - 4).toFloat(), 20f, (cx - 3).toFloat(), 21f, paint)
        canvas.drawRect((cx + 3).toFloat(), 20f, (cx + 4).toFloat(), 21f, paint)
    }

    /**
     * Pulsing standby icon when position is unknown.
     */
    private fun drawStandbyIcon(canvas: Canvas, currentTime: Long) {
        val phase = (currentTime % PULSE_PERIOD_MS) / PULSE_PERIOD_MS.toFloat()
        val pulseValue = ((sin(phase * 2 * Math.PI) + 1) / 2 * (BRIGHTNESS_MED - BRIGHTNESS_DIM) + BRIGHTNESS_DIM).toInt()

        paint.color = Color.rgb(pulseValue, pulseValue, pulseValue)

        canvas.drawRect(
            SIDE_MARGIN.toFloat(), 0f,
            (MATRIX_SIZE - SIDE_MARGIN).toFloat(), ROLLER_HEIGHT.toFloat(),
            paint
        )

        val halfwayDown = MATRIX_SIZE / 2
        canvas.drawRect(
            SIDE_MARGIN.toFloat(), ROLLER_HEIGHT.toFloat(),
            (MATRIX_SIZE - SIDE_MARGIN).toFloat(), halfwayDown.toFloat(),
            paint
        )

        val qx = MATRIX_SIZE / 2
        val qy = halfwayDown + 6
        canvas.drawRect((qx - 2).toFloat(), (qy - 3).toFloat(), (qx + 2).toFloat(), (qy - 1).toFloat(), paint)
        canvas.drawRect((qx + 1).toFloat(), (qy - 1).toFloat(), (qx + 2).toFloat(), (qy + 1).toFloat(), paint)
        canvas.drawRect((qx - 1).toFloat(), (qy + 1).toFloat(), (qx + 1).toFloat(), (qy + 3).toFloat(), paint)
        canvas.drawRect((qx - 1).toFloat(), (qy + 5).toFloat(), (qx + 1).toFloat(), (qy + 6).toFloat(), paint)
    }

    /**
     * Sleeping face (device offline but broker connected).
     */
    private fun drawSleepingFace(canvas: Canvas, now: Long) {
        val cx = MATRIX_SIZE / 2
        
        paint.color = Color.rgb(BRIGHTNESS_DIM, BRIGHTNESS_DIM, BRIGHTNESS_DIM)
        
        // Closed eyes
        canvas.drawRect((cx - 5).toFloat(), 10f, (cx - 1).toFloat(), 11f, paint)
        canvas.drawRect((cx + 1).toFloat(), 10f, (cx + 5).toFloat(), 11f, paint)
        
        // Peaceful mouth
        canvas.drawRect((cx - 2).toFloat(), 15f, (cx + 3).toFloat(), 16f, paint)
        
        // Animated zzz
        val zOffset = ((now / 500) % 3).toInt()
        val zBrightness = BRIGHTNESS_LOW - zOffset * 15
        
        if (zBrightness > 0) {
            paint.color = Color.rgb(zBrightness, zBrightness, zBrightness)
            // Large Z
            canvas.drawRect(17f, (7 - zOffset).toFloat(), 22f, (8 - zOffset).toFloat(), paint)
            canvas.drawRect(17f, (10 - zOffset).toFloat(), 22f, (11 - zOffset).toFloat(), paint)
            for (i in 0..4) {
                canvas.drawRect((21 - i).toFloat(), (8 - zOffset + i * 0.5f), (22 - i).toFloat(), (9 - zOffset + i * 0.5f), paint)
            }
            
            // Smaller z
            if (zOffset < 2) {
                paint.color = Color.rgb(zBrightness - 20, zBrightness - 20, zBrightness - 20)
                canvas.drawRect(20f, (3 - zOffset).toFloat(), 23f, (4 - zOffset).toFloat(), paint)
                canvas.drawRect(20f, (5 - zOffset).toFloat(), 23f, (6 - zOffset).toFloat(), paint)
            }
        }
    }
}
