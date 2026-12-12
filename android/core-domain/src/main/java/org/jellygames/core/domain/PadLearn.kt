package org.jellygames.core.domain

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import org.jellygames.core.api.Log
import org.jellygames.core.stream.GamepadBridge

/**
 * Configuration manuelle des boutons d'une manette : on appuie, dans l'ordre, sur chaque bouton
 * demandé (par sa POSITION : le bouton du bas, celui de droite…). Retenu pour la personne connectée
 * et pour ce modèle de manette. Les gâchettes analogiques sont reconnues par leur axe.
 */
object PadLearn {
    data class Step(val button: Int, val label: String)

    val STEPS = listOf(
        Step(0, "le bouton du BAS (A sur Xbox, ✕ sur PlayStation, B sur Nintendo)"),
        Step(1, "le bouton de DROITE (B Xbox, ◯ PlayStation, A Nintendo)"),
        Step(2, "le bouton de GAUCHE (X Xbox, □ PlayStation, Y Nintendo)"),
        Step(3, "le bouton du HAUT (Y Xbox, △ PlayStation, X Nintendo)"),
        Step(4, "la gâchette haute GAUCHE (LB / L1 / L)"),
        Step(5, "la gâchette haute DROITE (RB / R1 / R)"),
        Step(6, "la gâchette basse GAUCHE (LT / L2 / ZL)"),
        Step(7, "la gâchette basse DROITE (RT / R2 / ZR)"),
        Step(8, "le bouton SELECT (Back / Share / −)"),
        Step(9, "le bouton START (Menu / Options / +)"),
        Step(10, "le clic du stick GAUCHE (L3)"),
        Step(11, "le clic du stick DROIT (R3)"),
        Step(16, "le bouton HOME (Guide / PS / Home), s'il y en a un"),
    )

    /** Étape en cours (null = pas d'assistant ouvert). */
    val step = MutableStateFlow<Int?>(null)
    /** Nom de la manette apprise. */
    val padName = MutableStateFlow("")
    /** Fin : message à afficher. */
    val done = MutableStateFlow<String?>(null)

    private var model: AppModel? = null
    private var device: InputDevice? = null
    private val learnt = LinkedHashMap<String, Int>()
    private var heldTrigger: Int? = null

    private fun key(pr: String, dev: InputDevice) = "padmap:$pr:${Pads.model(dev)}"

    /** La correspondance d'une manette pour la personne connectée (null = réglage par défaut). */
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Map<String, Int>>()
    private val NONE = emptyMap<String, Int>()

    fun mapFor(m: AppModel, dev: InputDevice): Map<String, Int>? {
        val pr = m.profile.value?.key ?: return null
        val k = key(pr, dev)
        val v = cache.getOrPut(k) {
            m.prefs.getString(k)?.let { raw -> runCatching { Json.decodeFromString<Map<String, Int>>(raw) }.getOrNull() } ?: NONE
        }
        return v.takeIf { it !== NONE && it.isNotEmpty() }
    }

    fun hasMap(m: AppModel, dev: InputDevice) = mapFor(m, dev) != null

    fun reset(m: AppModel, dev: InputDevice) {
        val pr = m.profile.value?.key ?: return
        m.prefs.remove(key(pr, dev)); cache.remove(key(pr, dev))
    }

    fun start(m: AppModel) {
        model = m; device = null; learnt.clear(); heldTrigger = null
        padName.value = Pads.connected().firstOrNull()?.name ?: ""
        done.value = null
        step.value = 0
    }

    fun cancel() { step.value = null; done.value = null }

    fun skip() = next()

    private fun next() {
        val i = (step.value ?: return) + 1
        if (i < STEPS.size) { step.value = i; return }
        val m = model; val dev = device
        if (m != null && dev != null && learnt.isNotEmpty()) {
            val pr = m.profile.value?.key
            if (pr != null) { m.prefs.putString(key(pr, dev), Json.encodeToString(learnt.toMap())); cache.remove(key(pr, dev)) }
            Log.info("Manette ${dev.name} configurée : $learnt")
            done.value = "✔ ${dev.name} est configurée (${learnt.size} boutons)."
        } else done.value = "Aucun bouton n'a été appuyé : rien n'a changé."
        step.value = null
    }

    private fun accept(dev: InputDevice): Boolean {
        if (!GamepadBridge.hasSticks(dev)) return false
        if (device == null) { device = dev; padName.value = dev.name ?: "Manette" }
        return dev.id == device?.id
    }

    /** Touche pendant l'assistant : renvoie true si elle est prise. */
    fun onKey(ev: KeyEvent): Boolean {
        val i = step.value ?: return false
        val dev = ev.device ?: return false
        if (!accept(dev)) return false
        if (ev.action != KeyEvent.ACTION_DOWN || ev.repeatCount > 0) return true
        if (ev.keyCode == KeyEvent.KEYCODE_BACK && ev.flags and KeyEvent.FLAG_FALLBACK != 0) return true
        learnt.entries.removeAll { it.key == "k${ev.keyCode}" }
        learnt["k${ev.keyCode}"] = STEPS[i].button
        next()
        return true
    }

    /** Gâchettes analogiques : l'axe qui dépasse 0,8 sur les étapes LT / RT. */
    fun onMotion(ev: MotionEvent): Boolean {
        val i = step.value ?: return false
        val dev = ev.device ?: return false
        if (ev.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK || !accept(dev)) return false
        val axes = intArrayOf(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS,
            MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ)
        val pulled = axes.firstOrNull { a -> a != heldTrigger && dev.getMotionRange(a, ev.source) != null && ev.getAxisValue(a) > 0.8f }
        heldTrigger?.let { if (ev.getAxisValue(it) < 0.2f) heldTrigger = null }
        val b = STEPS[i].button
        if (pulled != null && (b == 6 || b == 7)) {
            learnt["a$pulled"] = b
            heldTrigger = pulled
            next()
        }
        return true
    }
}
