package com.saurabh.musicplayer.v2

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Uses the repository's supplied black-hole artwork as the main visual.
 * The artwork is resolution-independent at draw time, center-cropped without distortion,
 * and receives a subtle rotation plus bass-reactive glow while music is playing.
 */
class CosmicBlackHoleView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val artwork: Bitmap? = BitmapFactory.decodeResource(
        resources, R.drawable.blackhole_preview
    )
    private val artworkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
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
        val cx = w * .5f
        val cy = h * .5f
        val pulse = if (playing) bass else 0f

        canvas.drawColor(Color.rgb(3, 4, 10))
        artwork?.let { bitmap ->
            val source = centerCropSource(bitmap.width, bitmap.height, w / h)
            val destination = RectF(0f, 0f, w, h)
            canvas.save()
            // Slow rotation is intentionally restrained so the artwork remains recognizable.
            canvas.rotate(phase, cx, cy)
            artworkPaint.alpha = 255
            canvas.drawBitmap(bitmap, source, destination, artworkPaint)
            canvas.restore()
        }

        // Darken the outer edge slightly so the supplied artwork blends into the black UI.
        glowPaint.shader = RadialGradient(
            cx, cy, max(w, h) * .72f,
            intArrayOf(Color.TRANSPARENT, 0x44000000, 0xAA000000.toInt()),
            floatArrayOf(.42f, .78f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, glowPaint)
        glowPaint.shader = null

        // Soft pulse follows the low-frequency energy captured from the playing session.
        ringPaint.color = Color.argb((28 + pulse * 105).toInt(), 205, 220, 255)
        ringPaint.strokeWidth = 1.5f + pulse * 5f
        canvas.drawCircle(cx, cy, min(w, h) * (.34f + pulse * .035f), ringPaint)

        phase = (phase + if (playing) .10f + pulse * .22f else .025f) % 360f
        postInvalidateDelayed(32L)
    }

    private fun centerCropSource(bitmapWidth: Int, bitmapHeight: Int, targetRatio: Float): Rect {
        val bitmapRatio = bitmapWidth.toFloat() / bitmapHeight.toFloat()
        return if (bitmapRatio > targetRatio) {
            val cropWidth = (bitmapHeight * targetRatio).toInt().coerceIn(1, bitmapWidth)
            val left = (bitmapWidth - cropWidth) / 2
            Rect(left, 0, left + cropWidth, bitmapHeight)
        } else {
            val cropHeight = (bitmapWidth / targetRatio).toInt().coerceIn(1, bitmapHeight)
            val top = (bitmapHeight - cropHeight) / 2
            Rect(0, top, bitmapWidth, top + cropHeight)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        // Bitmap is shared by this view instance and released by the normal GC lifecycle.
    }
}
