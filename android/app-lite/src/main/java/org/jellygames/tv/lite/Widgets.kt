package org.jellygames.tv.lite

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View

/** La roue de chargement de tvOS : 12 barres qui s'estompent en tournant, un tour par seconde. */
class Spinner(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val bar = RectF()

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat()
        val head = ((SystemClock.uptimeMillis() * 12 / 1000) % 12).toInt()
        val w = s * 0.09f; val h = s * 0.28f
        bar.set(-w / 2, -s * 0.32f - h / 2, w / 2, -s * 0.32f + h / 2)
        c.save()
        c.translate(width / 2f, height / 2f)
        for (i in 0 until 12) {
            val age = (head - i + 12) % 12
            paint.alpha = (255 * maxOf(0.08f, 1f - age / 13f)).toInt()
            c.drawRoundRect(bar, w / 2, w / 2, paint)
            c.rotate(30f)
        }
        c.restore()
        if (isShown) postInvalidateDelayed(1000L / 12)
    }
}

/** Barre de progression fine : piste blanche 20 %, remplissage blanc, capsule. */
class ProgressCapsule(ctx: Context) : View(ctx) {
    var value = 0f
        set(v) { field = v.coerceIn(0f, 100f); invalidate() }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(51, 255, 255, 255) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        r.set(0f, 0f, width.toFloat(), h); c.drawRoundRect(r, h / 2, h / 2, track)
        r.set(0f, 0f, width * value / 100f, h); c.drawRoundRect(r, h / 2, h / 2, fill)
    }
}
