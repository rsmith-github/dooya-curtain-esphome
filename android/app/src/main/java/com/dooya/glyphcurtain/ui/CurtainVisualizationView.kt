package com.dooya.glyphcurtain.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.dooya.glyphcurtain.R

/**
 * Custom view that visualizes curtain position with two panels.
 * Mimics the Glyph Matrix display but rendered for the phone screen.
 */
class CurtainVisualizationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    
    private var position: Int = 0
    private var positionKnown: Boolean = false
    private var isMoving: Boolean = false
    
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_secondary)
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    
    private val curtainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.primary)
        style = Paint.Style.FILL
    }
    
    private val texturePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.primary_dark)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    
    private val unknownPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_secondary)
        style = Paint.Style.FILL
        alpha = 100
    }
    
    private val frameRect = RectF()
    private var pulseAnimator: ValueAnimator? = null
    private var pulseAlpha = 100
    
    init {
        setupPulseAnimation()
    }
    
    private fun setupPulseAnimation() {
        pulseAnimator = ValueAnimator.ofInt(60, 200, 60).apply {
            duration = 2000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { animator ->
                pulseAlpha = animator.animatedValue as Int
                if (!positionKnown && !isMoving) {
                    invalidate()
                }
            }
        }
    }
    
    fun setPosition(position: Int, known: Boolean) {
        this.position = position.coerceIn(0, 100)
        this.positionKnown = known
        
        if (!known && !isMoving) {
            startPulse()
        } else {
            stopPulse()
        }
        
        invalidate()
    }
    
    fun setMoving(moving: Boolean) {
        this.isMoving = moving
        
        if (!positionKnown && !moving) {
            startPulse()
        } else {
            stopPulse()
        }
        
        invalidate()
    }
    
    private fun startPulse() {
        if (pulseAnimator?.isRunning != true) {
            pulseAnimator?.start()
        }
    }
    
    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAlpha = 100
    }
    
    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        pulseAnimator?.cancel()
    }
    
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        val padding = 16f
        val w = width - padding * 2
        @Suppress("UNUSED_VARIABLE")
        val h = height - padding * 2
        
        // Draw window frame
        frameRect.set(padding, padding, width - padding, height - padding)
        canvas.drawRoundRect(frameRect, 8f, 8f, framePaint)
        
        // Calculate curtain panel positions based on openness
        val openPercent = if (positionKnown) position else 50
        val maxGap = w * 0.8f
        val gap = maxGap * openPercent / 100f
        val halfGap = gap / 2f
        
        val centerX = width / 2f
        val leftPanelRight = centerX - halfGap
        val rightPanelLeft = centerX + halfGap
        
        val curtainTop = padding + 8f
        val curtainBottom = height - padding - 8f
        
        // Choose paint based on known state
        val paint = if (positionKnown) curtainPaint else unknownPaint.apply { alpha = pulseAlpha }
        
        // Left curtain panel
        if (leftPanelRight > padding) {
            canvas.drawRect(
                padding + 4f,
                curtainTop,
                leftPanelRight,
                curtainBottom,
                paint
            )
            
            // Draw texture lines
            if (positionKnown) {
                var x = padding + 10f
                while (x < leftPanelRight - 4f) {
                    canvas.drawLine(x, curtainTop, x, curtainBottom, texturePaint)
                    x += 12f
                }
            }
        }
        
        // Right curtain panel
        if (rightPanelLeft < width - padding) {
            canvas.drawRect(
                rightPanelLeft,
                curtainTop,
                width - padding - 4f,
                curtainBottom,
                paint
            )
            
            // Draw texture lines
            if (positionKnown) {
                var x = rightPanelLeft + 6f
                while (x < width - padding - 8f) {
                    canvas.drawLine(x, curtainTop, x, curtainBottom, texturePaint)
                    x += 12f
                }
            }
        }
    }
}
