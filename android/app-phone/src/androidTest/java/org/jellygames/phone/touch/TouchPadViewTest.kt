package org.jellygames.phone.touch

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** La manette tactile : plusieurs doigts à la fois, glisser sur la croix et d'un bouton à l'autre, sticks. */
@RunWith(AndroidJUnit4::class)
class TouchPadViewTest {
    private lateinit var view: TouchPadView
    private var buttons = FloatArray(17)
    private var axes = FloatArray(4)
    private var menus = 0
    private val w = 2000
    private val h = 1000
    private val down = SystemClock.uptimeMillis()
    private val fingers = linkedMapOf<Int, Pair<Float, Float>>()

    private fun main(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private fun setup(console: String, floating: Boolean = false) = main {
        view = TouchPadView(InstrumentationRegistry.getInstrumentation().targetContext)
        view.haptics = false
        view.layout = Consoles.default(console).copy(floatingStick = floating)
        view.onState = { b, a -> buttons = b.copyOf(); axes = a.copyOf() }
        view.onMenu = { menus++ }
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
    }

    @Before fun reset() { buttons = FloatArray(17); axes = FloatArray(4); menus = 0; fingers.clear() }

    private fun at(c: Control): Pair<Float, Float> {
        val e = view.layout.element(c)!!
        return e.x * w to e.y * h
    }

    private fun send(action: Int, index: Int = 0) = main {
        val ids = fingers.keys.toList()
        val props = ids.map { id -> MotionEvent.PointerProperties().apply { this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
        val coords = ids.map { id -> MotionEvent.PointerCoords().apply { x = fingers[id]!!.first; y = fingers[id]!!.second; pressure = 1f; size = 1f } }.toTypedArray()
        val act = if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP)
            action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT) else action
        val ev = MotionEvent.obtain(down, SystemClock.uptimeMillis(), act, ids.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        view.onTouchEvent(ev)
        ev.recycle()
    }

    private fun press(id: Int, p: Pair<Float, Float>) {
        fingers[id] = p
        send(if (fingers.size == 1) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN, fingers.keys.indexOf(id))
    }

    private fun move(id: Int, p: Pair<Float, Float>) { fingers[id] = p; send(MotionEvent.ACTION_MOVE) }

    private fun release(id: Int) {
        val i = fingers.keys.indexOf(id)
        if (fingers.size == 1) send(MotionEvent.ACTION_UP) else send(MotionEvent.ACTION_POINTER_UP, i)
        fingers.remove(id)
    }

    @Test fun twoFingersAndSlides() {
        setup("snes")
        val (dx, dy) = at(Control.DPAD)
        val r = view.layout.element(Control.DPAD)!!.size * view.resources.displayMetrics.density / 2
        press(0, dx - r * 0.7f to dy)                         // croix à gauche
        assertEquals(1f, buttons[14])
        press(1, at(Control.A))                                // + A avec un deuxième doigt
        assertEquals(1f, buttons[14]); assertEquals(1f, buttons[0])
        move(0, dx to dy - r * 0.7f)                           // glisse vers le haut sans lever le doigt
        assertEquals(0f, buttons[14]); assertEquals(1f, buttons[12]); assertEquals(1f, buttons[0])
        move(0, dx + r * 0.6f to dy - r * 0.6f)                // diagonale haut-droite
        assertEquals(1f, buttons[12]); assertEquals(1f, buttons[15])
        move(1, at(Control.B))                                 // glisse de A vers B
        assertEquals(0f, buttons[0]); assertEquals(1f, buttons[1])
        press(2, at(Control.START))                            // troisième doigt
        assertEquals(1f, buttons[9]); assertEquals(1f, buttons[1]); assertEquals(1f, buttons[12])
        release(1)
        assertEquals(0f, buttons[1]); assertEquals(1f, buttons[9]); assertEquals(1f, buttons[12])
        release(2); release(0)
        assertTrue(buttons.all { it == 0f })
    }

    @Test fun stickAndCButtons() {
        setup("n64")
        val (sx, sy) = at(Control.LSTICK)
        val r = view.layout.element(Control.LSTICK)!!.size * view.resources.displayMetrics.density / 2
        press(0, sx to sy)
        move(0, sx + r * 2 to sy)                               // tout à droite (au-delà du bord)
        assertEquals(1f, axes[0], 0.01f); assertEquals(0f, axes[1], 0.01f)
        move(0, sx to sy - r * 0.4f)                            // à moitié vers le haut
        assertTrue(axes[1] < -0.3f && axes[1] > -0.8f)
        val (cx, cy) = at(Control.CPAD)
        val cr = view.layout.element(Control.CPAD)!!.size * view.resources.displayMetrics.density / 2
        press(1, cx to cy + cr * 0.7f)                          // C-bas = stick droit vers le bas
        assertEquals(1f, axes[3], 0.01f)
        release(1); release(0)
        assertTrue(axes.all { it == 0f })
        // Z (L2) sur N64
        press(0, at(Control.L2))
        assertEquals(1f, buttons[6])
        release(0)
    }

    @Test fun floatingStickStartsUnderFinger() {
        setup("full", floating = true)
        val (sx, sy) = at(Control.LSTICK)
        val r = view.layout.element(Control.LSTICK)!!.size * view.resources.displayMetrics.density / 2
        press(0, sx + r * 0.6f to sy + r * 0.3f)               // posé à côté du centre : pas de mouvement
        assertEquals(0f, axes[0], 0.01f); assertEquals(0f, axes[1], 0.01f)
        move(0, sx + r * 0.6f - r to sy + r * 0.3f)             // vers la gauche depuis là
        assertTrue(axes[0] < -0.9f)
        release(0)
    }

    @Test fun menuButtonAndHiddenButtons() {
        setup("gba")
        press(0, at(Control.MENU)); release(0)
        assertEquals(1, menus)
        // X est masqué sur Game Boy : rien ne part
        press(0, at(Control.X)); assertTrue(buttons.all { it == 0f }); release(0)
    }

    @Test fun exportImportRoundTrip() {
        val l = Consoles.default("n64").let { it.replace(it.element(Control.A)!!.copy(x = 0.5f, size = 99f)) }
        val back = TouchLayout.import("Regarde : ${l.export()} !")!!
        assertEquals(l, back)
    }
}
