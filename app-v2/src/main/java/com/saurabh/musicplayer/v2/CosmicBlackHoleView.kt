package com.saurabh.musicplayer.v2

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Resolution-independent cosmic artwork with a rotating accretion disk and bass-reactive glow. */
class CosmicBlackHoleView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val diskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val holePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var bass = 0f
    private var phase = 0f
    private var playing = false

    fun setBassLevel(value: Float, isPlaying: Boolean) {
        bass = max(0f, min(1f, value))
        playing = isPlaying
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.drawColor(Color.TRANSPARENT)
        val cx = w * .5f
        val cy = h * .48f
        val radius = min(w * .25f, h * .25f)
        val pulse = if (playing) bass else 0f

        // Deep-space haze and scattered stars; deterministic positions avoid per-frame flicker.
        glowPaint.shader = RadialGradient(cx, cy, radius * 3.2f,
            intArrayOf(0x663d4e86, 0x223b4d80, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius * 3.2f, glowPaint)
        glowPaint.shader = null
        for (i in 0 until 72) {
            val x = ((i * 97 + 31) % 997) / 997f * w
            val y = ((i * 193 + 17) % 991) / 991f * h
            val alpha = 75 + ((i * 37) % 150)
            starPaint.color = Color.argb(alpha, 225, 232, 255)
            canvas.drawCircle(x, y, if (i % 9 == 0) 1.7f else .75f, starPaint)
        }

        canvas.save()
        canvas.rotate(phase, cx, cy)
        val oval = RectF(cx - radius * 2.15f, cy - radius * .68f,
            cx + radius * 2.15f, cy + radius * .68f)
        diskPaint.color = 0x553f5eaa
        diskPaint.strokeWidth = radius * (.22f + pulse * .10f)
        canvas.drawOval(oval, diskPaint)
        diskPaint.color = 0xAA9BB8FF.toInt()
        diskPaint.strokeWidth = radius * (.055f + pulse * .025f)
        canvas.drawOval(oval, diskPaint)
        diskPaint.color = 0xFFF1F4FF.toInt()
        diskPaint.strokeWidth = radius * (.018f + pulse * .018f)
        canvas.drawArc(RectF(oval.left, oval.top, oval.right, oval.bottom),
            188f, 164f, false, diskPaint)
        canvas.restore()

        glowPaint.shader = RadialGradient(cx, cy, radius * (1.4f + pulse * .18f),
            intArrayOf(0xFF000000.toInt(), 0xFF02030A.toInt(), Color.TRANSPARENT),
            floatArrayOf(.52f, .72f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius * (1.4f + pulse * .18f), glowPaint)
        glowPaint.shader = null
        holePaint.color = Color.BLACK
        canvas.drawCircle(cx, cy, radius * (0.83f + pulse * .025f), holePaint)

        // Bass pulse ring.
        diskPaint.color = Color.argb((90 + pulse * 165).toInt(), 205, 220, 255)
        diskPaint.strokeWidth = 2f + pulse * 7f
        canvas.drawCircle(cx, cy, radius * (1.08f + pulse * .16f), diskPaint)

        phase = (phase + if (playing) 0.48f + pulse * 1.6f else .12f) % 360f
        postInvalidateDelayed(16L)
    }
}
