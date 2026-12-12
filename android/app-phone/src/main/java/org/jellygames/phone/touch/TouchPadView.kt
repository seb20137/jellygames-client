package org.jellygames.phone.touch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import org.jellygames.core.stream.GamepadBridge
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * La manette tactile, dessinée par-dessus la vidéo. Une vue Android classique (pas Compose) pour un
 * multi-touch fiable : chaque doigt est suivi par son identifiant, plusieurs boutons peuvent être
 * tenus en même temps, et un doigt peut glisser d'un bouton à l'autre (croix, boutons de face).
 *
 * En mode édition, un doigt déplace l'élément touché, deux doigts (pincer) le redimensionnent.
 */
@SuppressLint("ViewConstructor")
class TouchPadView(context: Context) : View(context) {
    var layout: TouchLayout = Consoles.default("full")
        set(v) { field = v; tracks.clear(); emit(); invalidate() }
    var padType: String? = null
        set(v) { field = v; invalidate() }
    var haptics = true
    var editMode = false
        set(v) { field = v; tracks.clear(); invalidate() }
    /** Élément choisi dans l'éditeur. */
    var selected: String? = null
        set(v) { field = v; invalidate() }

    /** Nouvel état de la manette : 17 boutons, 4 axes (W3C standard). */
    var onState: ((FloatArray, FloatArray) -> Unit)? = null
    var onMenu: (() -> Unit)? = null
    /** Éditeur : un élément a été choisi / déplacé / redimensionné. */
    var onSelect: ((String?) -> Unit)? = null
    var onEdit: ((TouchLayout) -> Unit)? = null

    private val density = resources.displayMetrics.density

    private class Track(val id: String, var cx: Float, var cy: Float, var x: Float, var y: Float)
    private val tracks = LinkedHashMap<Int, Track>()
    private val lastButtons = FloatArray(GamepadBridge.BUTTONS)
    private val lastAxes = FloatArray(GamepadBridge.AXES)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); color = 0xFFFFFFFF.toInt()
    }
    private val dashed = DashPathEffect(floatArrayOf(10f, 8f), 0f)

    // ------------------------------------------------------------------ géométrie

    private fun visible(e: TouchElement) = e.visible || editMode
    private fun sizePx(e: TouchElement) = e.size * layout.scale * density
    private fun cx(e: TouchElement) = e.x * width
    private fun cy(e: TouchElement) = e.y * height

    /** Rectangle de l'élément (les gâchettes et Start/Select sont des pilules). */
    private fun rect(e: TouchElement): RectF {
        val s = sizePx(e)
        val c = e.control
        val (w, h) = when (c?.kind) {
            Control.Kind.SHOULDER -> s * 1.6f to s * 0.75f
            Control.Kind.SMALL -> if (c == Control.MENU) s to s else s * 1.7f to s * 0.62f
            else -> s to s
        }
        return RectF(cx(e) - w / 2, cy(e) - h / 2, cx(e) + w / 2, cy(e) + h / 2)
    }

    /** Élément sous le doigt (le plus proche si plusieurs se chevauchent), avec une marge tolérante. */
    private fun hit(x: Float, y: Float, only: ((TouchElement) -> Boolean)? = null): TouchElement? {
        var best: TouchElement? = null
        var bestD = Float.MAX_VALUE
        for (e in layout.elements) {
            if (!visible(e) || (only != null && !only(e))) continue
            val r = rect(e)
            val c = e.control
            val margin = when {
                editMode -> 6f * density
                c?.kind == Control.Kind.STICK && layout.floatingStick -> max(r.width(), r.height()) * 0.6f
                c?.kind == Control.Kind.STICK || c?.kind == Control.Kind.DPAD -> r.width() * 0.18f
                else -> 10f * density
            }
            if (x < r.left - margin || x > r.right + margin || y < r.top - margin || y > r.bottom + margin) continue
            val d = hypot(x - r.centerX(), y - r.centerY()) / max(r.width(), r.height())
            if (d < bestD) { bestD = d; best = e }
        }
        return best
    }

    // ------------------------------------------------------------------ toucher

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val id = selected ?: return false
            val e = layout.elements.firstOrNull { it.id == id } ?: return false
            val n = (e.size * d.scaleFactor).coerceIn(28f, 260f)
            layout = layout.replace(e.copy(size = n))
            onEdit?.invoke(layout)
            return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (editMode) return editTouch(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = ev.actionIndex
                val x = ev.getX(i); val y = ev.getY(i)
                val e = hit(x, y) ?: return tracks.isNotEmpty()
                if (e.control == Control.MENU) { buzz(); onMenu?.invoke(); return true }
                val fixed = !(e.control?.kind == Control.Kind.STICK && layout.floatingStick)
                tracks[ev.getPointerId(i)] = Track(e.id, if (fixed) cx(e) else x, if (fixed) cy(e) else y, x, y)
                buzz()
                emit()
            }
            MotionEvent.ACTION_MOVE -> {
                var pressedNew = false
                for (i in 0 until ev.pointerCount) {
                    val t = tracks[ev.getPointerId(i)] ?: continue
                    t.x = ev.getX(i); t.y = ev.getY(i)
                    val c = runCatching { Control.valueOf(t.id) }.getOrNull()
                    // glisser d'un bouton à l'autre (boutons de face, gâchettes, Start/Select)
                    if (c != null && c.kind != Control.Kind.STICK && c.kind != Control.Kind.DPAD) {
                        val over = hit(t.x, t.y) { it.control?.let { k -> k.kind != Control.Kind.STICK && k.kind != Control.Kind.DPAD && k != Control.MENU } == true }
                        if (over != null && over.id != t.id && tracks.values.none { it !== t && it.id == over.id }) {
                            tracks[ev.getPointerId(i)] = Track(over.id, cx(over), cy(over), t.x, t.y)
                            pressedNew = true
                        }
                    }
                }
                if (pressedNew) buzz()
                emit()
            }
            MotionEvent.ACTION_POINTER_UP -> { tracks.remove(ev.getPointerId(ev.actionIndex)); emit() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { tracks.clear(); emit() }
        }
        invalidate()
        return true
    }

    private var dragId: Int? = null
    private var dragDX = 0f
    private var dragDY = 0f

    private fun editTouch(ev: MotionEvent): Boolean {
        scaler.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val e = hit(ev.x, ev.y)
                selected = e?.id
                onSelect?.invoke(e?.id)
                if (e != null) { dragId = ev.getPointerId(0); dragDX = cx(e) - ev.x; dragDY = cy(e) - ev.y } else dragId = null
            }
            MotionEvent.ACTION_POINTER_DOWN -> dragId = null           // deux doigts : on redimensionne
            MotionEvent.ACTION_MOVE -> {
                val pid = dragId ?: return true
                if (ev.pointerCount != 1 || scaler.isInProgress) return true
                val i = ev.findPointerIndex(pid).takeIf { it >= 0 } ?: return true
                val id = selected ?: return true
                val e = layout.elements.firstOrNull { it.id == id } ?: return true
                val nx = ((ev.getX(i) + dragDX) / width).coerceIn(0.02f, 0.98f)
                val ny = ((ev.getY(i) + dragDY) / height).coerceIn(0.03f, 0.97f)
                layout = layout.replace(e.copy(x = nx, y = ny))
                onEdit?.invoke(layout)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragId = null
        }
        invalidate()
        return true
    }

    private fun buzz() { if (haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }

    /** Plus aucun doigt : tout est relâché (contrôles masqués, menu ouvert…). */
    fun releaseAll() { tracks.clear(); emit(); invalidate() }

    // ------------------------------------------------------------------ état de la manette

    /** Direction d'une croix : (dx, dy) ∈ {-1, 0, 1}, 8 directions, zone morte au centre. */
    private fun dir(t: Track, e: TouchElement): Pair<Int, Int> {
        val dx = t.x - t.cx; val dy = t.y - t.cy
        val r = sizePx(e) / 2
        if (hypot(dx, dy) < r * 0.22f) return 0 to 0
        val a = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())).let { if (it < 0) it + 360 else it }
        val sector = ((a + 22.5) / 45).toInt() % 8        // 0 = droite, 2 = haut, 4 = gauche, 6 = bas
        return when (sector) {
            0 -> 1 to 0; 1 -> 1 to -1; 2 -> 0 to -1; 3 -> -1 to -1
            4 -> -1 to 0; 5 -> -1 to 1; 6 -> 0 to 1; else -> 1 to 1
        }
    }

    private fun stick(t: Track, e: TouchElement): Pair<Float, Float> {
        val r = sizePx(e) / 2 * 0.8f
        var dx = (t.x - t.cx) / r; var dy = (t.y - t.cy) / r
        val m = hypot(dx, dy)
        if (m > 1f) { dx /= m; dy /= m }
        if (m < 0.08f) return 0f to 0f
        return dx to dy
    }

    private fun emit() {
        val b = FloatArray(GamepadBridge.BUTTONS)
        val a = FloatArray(GamepadBridge.AXES)
        for (t in tracks.values) {
            val e = layout.elements.firstOrNull { it.id == t.id } ?: continue
            val c = e.control ?: continue
            when (c) {
                Control.DPAD -> dir(t, e).let { (x, y) ->
                    if (y < 0) b[12] = 1f; if (y > 0) b[13] = 1f; if (x < 0) b[14] = 1f; if (x > 0) b[15] = 1f
                }
                Control.CPAD -> dir(t, e).let { (x, y) -> if (x != 0) a[2] = x.toFloat(); if (y != 0) a[3] = y.toFloat() }
                Control.LSTICK -> stick(t, e).let { (x, y) -> a[0] = x; a[1] = y }
                Control.RSTICK -> stick(t, e).let { (x, y) -> a[2] = x; a[3] = y }
                Control.MENU -> {}
                else -> if (c.button >= 0) b[c.button] = 1f
            }
        }
        if (b.contentEquals(lastButtons) && a.contentEquals(lastAxes)) return
        b.copyInto(lastButtons); a.copyInto(lastAxes)
        onState?.invoke(b, a)
    }

    // ------------------------------------------------------------------ dessin

    override fun onDraw(canvas: Canvas) {
        val op = layout.opacity.coerceIn(0.1f, 1f)
        val held = tracks.values.associateBy { it.id }
        for (e in layout.elements) {
            if (!visible(e)) continue
            val c = e.control ?: continue
            val hidden = !e.visible
            val alpha = if (hidden) 0.25f else op
            val pressed = held[e.id]
            val r = rect(e)
            stroke.pathEffect = if (hidden) dashed else null
            stroke.strokeWidth = 2f * density
            stroke.color = argb(alpha * 0.9f, 255, 255, 255)
            fill.color = if (pressed != null) argb(alpha * 0.75f, 255, 255, 255) else argb(alpha * 0.32f, 20, 20, 24)
            text.color = if (pressed != null) argb(1f, 0, 0, 0) else argb(min(1f, alpha * 1.4f), 255, 255, 255)
            when (c.kind) {
                Control.Kind.STICK -> drawStick(canvas, e, r, pressed, alpha)
                Control.Kind.DPAD -> drawDpad(canvas, e, r, pressed, alpha)
                Control.Kind.SHOULDER, Control.Kind.SMALL -> {
                    glass(canvas, r, min(r.width(), r.height()) / 2, alpha, pressed != null, hidden)
                    label(canvas, Labels.of(e, padType), r.centerX(), r.centerY(), r.height() * if (c == Control.MENU) 0.5f else 0.42f)
                }
                Control.Kind.FACE -> {
                    glass(canvas, r, r.width() / 2, alpha, pressed != null, hidden)
                    label(canvas, Labels.of(e, padType), r.centerX(), r.centerY(), r.width() * 0.4f)
                }
            }
            if (editMode && e.id == selected) {
                stroke.pathEffect = null; stroke.color = 0xFFFFD60A.toInt(); stroke.strokeWidth = 3f * density
                val p = 6f * density
                canvas.drawRoundRect(RectF(r.left - p, r.top - p, r.right + p, r.bottom + p), 12f * density, 12f * density, stroke)
            }
        }
    }

    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /**
     * Bouton en verre, comme les applis TV : teinte sombre translucide, reflet clair en haut, liseré
     * lumineux en dégradé (plus fort en haut à gauche). Appuyé : blanc.
     */
    private fun glass(canvas: Canvas, r: RectF, radius: Float, alpha: Float, pressed: Boolean, hidden: Boolean) {
        canvas.drawRoundRect(r, radius, radius, fill)
        if (hidden) { canvas.drawRoundRect(r, radius, radius, stroke); return }
        sheen.shader = LinearGradient(0f, r.top, 0f, r.bottom,
            intArrayOf(argb(alpha * 0.34f, 255, 255, 255), argb(alpha * 0.06f, 255, 255, 255), 0),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        if (!pressed) canvas.drawRoundRect(r, radius, radius, sheen)
        rim.strokeWidth = 1.4f * density
        rim.shader = LinearGradient(r.left, r.top, r.right, r.bottom,
            intArrayOf(argb(alpha * 1.0f, 255, 255, 255), argb(alpha * 0.25f, 255, 255, 255), argb(alpha * 0.12f, 255, 255, 255), argb(alpha * 0.55f, 255, 255, 255)),
            floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(r, radius, radius, rim)
    }

    private fun label(canvas: Canvas, s: String, x: Float, y: Float, size: Float) {
        if (s.isEmpty()) return
        text.textSize = if (s.length > 2) size * 0.62f else size
        canvas.drawText(s, x, y - (text.descent() + text.ascent()) / 2, text)
    }

    private fun drawStick(canvas: Canvas, e: TouchElement, r: RectF, t: Track?, alpha: Float) {
        val rad = r.width() / 2
        val cx = t?.cx ?: r.centerX(); val cy = t?.cy ?: r.centerY()
        fill.color = argb(alpha * 0.22f, 20, 20, 24)
        canvas.drawCircle(cx, cy, rad, fill); canvas.drawCircle(cx, cy, rad, stroke)
        var kx = cx; var ky = cy
        if (t != null) {
            val (dx, dy) = stick(t, e)
            kx += dx * rad * 0.8f; ky += dy * rad * 0.8f
        }
        fill.color = if (t != null) argb(alpha * 0.85f, 255, 255, 255) else argb(alpha * 0.5f, 255, 255, 255)
        canvas.drawCircle(kx, ky, rad * 0.42f, fill)
        e.label?.let { label(canvas, it, kx, ky, rad * 0.35f) }
        if (layout.floatingStick && t == null && editMode.not()) {
            // stick flottant : un repère discret là où il apparaîtra par défaut
        }
    }

    private fun drawDpad(canvas: Canvas, e: TouchElement, r: RectF, t: Track?, alpha: Float) {
        val s = r.width(); val cx = r.centerX(); val cy = r.centerY()
        val arm = s * 0.33f; val half = s / 2
        val (dx, dy) = if (t != null) dir(t, e) else 0 to 0
        val cross = Path().apply {
            addRoundRect(RectF(cx - arm / 2, cy - half, cx + arm / 2, cy + half), arm * 0.25f, arm * 0.25f, Path.Direction.CW)
            addRoundRect(RectF(cx - half, cy - arm / 2, cx + half, cy + arm / 2), arm * 0.25f, arm * 0.25f, Path.Direction.CW)
        }
        fill.color = argb(alpha * 0.32f, 20, 20, 24)
        canvas.drawPath(cross, fill)
        canvas.drawPath(cross, stroke)
        // la ou les directions appuyées
        fill.color = argb(alpha * 0.8f, 255, 255, 255)
        if (dy < 0) canvas.drawRect(cx - arm / 2, cy - half, cx + arm / 2, cy - arm / 2, fill)
        if (dy > 0) canvas.drawRect(cx - arm / 2, cy + arm / 2, cx + arm / 2, cy + half, fill)
        if (dx < 0) canvas.drawRect(cx - half, cy - arm / 2, cx - arm / 2, cy + arm / 2, fill)
        if (dx > 0) canvas.drawRect(cx + arm / 2, cy - arm / 2, cx + half, cy + arm / 2, fill)
        Labels.of(e, padType).takeIf { it.isNotEmpty() }?.let {
            text.color = argb(min(1f, alpha * 1.4f), 255, 255, 255); label(canvas, it, cx, cy, arm * 0.6f)
        }
    }

    private fun argb(a: Float, r: Int, g: Int, b: Int) = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or (r shl 16) or (g shl 8) or b

    @Suppress("unused") private fun near(a: Float, b: Float) = abs(a - b) < 0.001f
}
