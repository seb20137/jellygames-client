package org.jellygames.core.stream

import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import org.jellygames.core.api.Log
import org.jellygames.core.api.wire
import kotlin.math.abs

/**
 * Manettes Android (KeyEvent / MotionEvent) → messages Selkies `js,…`, dans l'ordre « standard »
 * de l'API Gamepad du W3C (17 boutons, 4 axes).
 *
 * - une manette n'est branchée au serveur qu'à son premier appui (pas de manette fantôme) ;
 * - on n'envoie que les changements ;
 * - Home, ou Select + Start maintenus 1 s : menu de l'app (jamais envoyé au jeu) ;
 * - menu ouvert (`paused`) : rien ne part au jeu, les boutons tenus sont relâchés ;
 * - aucune inversion de boutons : le serveur s'en charge selon la manette choisie au lancement ;
 * - un clavier physique sert de manette (Entrée = A, Retour arrière = B, flèches, ZQSD, Échap = menu).
 */
class GamepadBridge(
    private val guestSlot: Int?,
    private val spectator: Boolean,
) {
    var sender: ((String) -> Unit)? = null
    /**
     * Boutons configurés à la main pour une manette : « k<keycode> » ou « a<axe> » → bouton W3C
     * (0 = bas, 1 = droite, 2 = gauche, 3 = haut, 4/5 = LB/RB, 6/7 = LT/RT…). null = réglage par défaut.
     */
    var remap: ((InputDevice) -> Map<String, Int>?)? = null
    /** Le joueur demande le menu de l'app. */
    var onMenu: (() -> Unit)? = null

    /** Menu ouvert : plus rien ne part au jeu. */
    var paused = false
        set(v) {
            if (v && !field) releaseAll()
            field = v
        }

    private val main = Handler(Looper.getMainLooper())
    private var guestActivated = false
    private var debugEvents = 0

    private class Pad(val deviceId: Int, val name: String, val keyboard: Boolean) {
        var index = -1                       // -1 tant qu'elle n'a envoyé aucun appui
        val keys = FloatArray(BUTTONS)      // boutons venant de KeyEvent
        var hatX = 0f; var hatY = 0f
        var lt = 0f; var rt = 0f
        val axes = FloatArray(AXES)          // dernier état reçu
        val sentButtons = FloatArray(BUTTONS)
        val sentAxes = FloatArray(AXES)
        val kbAxisKeys = HashSet<Int>()
        var comboPending = false
    }

    private val pads = LinkedHashMap<Int, Pad>()

    /** Manettes branchées au jeu : (nom, n° de joueur). */
    val players: List<Pair<String, Int>>
        get() = pads.values.filter { it.index >= 0 }.sortedBy { it.index }.map { it.name to it.index + 1 }

    // ---------------------------------------------------------------- événements

    /**
     * Touche d'une manette ou d'un clavier. Renvoie true si l'événement est pris (il ne doit pas
     * aller à l'interface). Menu ouvert : seules les touches « menu » sont prises.
     */
    fun handleKey(ev: KeyEvent): Boolean {
        val dev = ev.device ?: return false
        if (isKeyboard(dev)) return keyboard(dev, ev)
        val code = ev.keyCode
        val btn = padButton(dev, ev) ?: return false
        val pad = padFor(dev)
        val down = ev.action == KeyEvent.ACTION_DOWN
        if (ev.action == KeyEvent.ACTION_MULTIPLE) return true
        if (down && ev.repeatCount > 0) return !paused || btn == 16
        if (paused) {
            // menu ouvert : Home et Select+Start le referment ; le reste navigue dans le menu
            pad.keys[btn] = if (down) 1f else 0f
            if (btn == 16) { if (down) menu(); return true }
            checkCombo(pad)
            return false
        }
        pad.keys[btn] = if (down) 1f else 0f
        if (code == KeyEvent.KEYCODE_BUTTON_MODE && down) menu()
        update(pad)
        return true
    }

    /** Sticks, gâchettes analogiques et croix (axes HAT) d'une manette. */
    fun handleMotion(ev: MotionEvent): Boolean {
        if (ev.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK ||
            ev.action != MotionEvent.ACTION_MOVE) return false
        val dev = ev.device ?: return false
        val pad = padFor(dev)
        fun axis(a: Int): Float {
            val r = dev.getMotionRange(a, ev.source) ?: return 0f
            val v = ev.getAxisValue(a)
            return if (abs(v) <= r.flat) 0f else v
        }
        fun has(a: Int) = dev.getMotionRange(a, ev.source) != null
        pad.axes[0] = axis(MotionEvent.AXIS_X)
        pad.axes[1] = axis(MotionEvent.AXIS_Y)          // Android : déjà −1 en haut
        if (has(MotionEvent.AXIS_Z) && has(MotionEvent.AXIS_RZ)) {
            pad.axes[2] = axis(MotionEvent.AXIS_Z)
            pad.axes[3] = axis(MotionEvent.AXIS_RZ)
        } else {
            pad.axes[2] = axis(MotionEvent.AXIS_RX)
            pad.axes[3] = axis(MotionEvent.AXIS_RY)
        }
        val map = remap?.invoke(dev)
        val lAxis = map?.entries?.firstOrNull { it.value == 6 && it.key.startsWith("a") }?.key?.drop(1)?.toIntOrNull()
        val rAxis = map?.entries?.firstOrNull { it.value == 7 && it.key.startsWith("a") }?.key?.drop(1)?.toIntOrNull()
        pad.lt = (if (lAxis != null) axis(lAxis) else maxOf(axis(MotionEvent.AXIS_LTRIGGER), axis(MotionEvent.AXIS_BRAKE))).coerceIn(0f, 1f)
        pad.rt = (if (rAxis != null) axis(rAxis) else maxOf(axis(MotionEvent.AXIS_RTRIGGER), axis(MotionEvent.AXIS_GAS))).coerceIn(0f, 1f)
        pad.hatX = axis(MotionEvent.AXIS_HAT_X)
        pad.hatY = axis(MotionEvent.AXIS_HAT_Y)
        if (paused) return false        // laisse Android produire les flèches pour naviguer dans le menu
        update(pad)
        return true
    }

    /**
     * Manette virtuelle (contrôles tactiles du téléphone) : l'état complet, au format W3C standard
     * (17 boutons, 4 axes), comme une manette physique. Branchée au jeu à son premier appui.
     * Menu ouvert : rien ne part (les boutons tenus ont déjà été relâchés).
     */
    fun handleVirtual(buttons: FloatArray, axes: FloatArray) {
        val pad = pads.getOrPut(VIRTUAL_ID) {
            Log.info("Manette tactile détectée (branchée au premier appui)")
            Pad(VIRTUAL_ID, VIRTUAL_NAME, false)
        }
        for (i in 0 until BUTTONS) pad.keys[i] = buttons.getOrElse(i) { 0f }
        for (i in 0 until AXES) pad.axes[i] = axes.getOrElse(i) { 0f }.coerceIn(-1f, 1f)
        if (paused) return
        update(pad)
    }

    /** Contrôles tactiles masqués : tout ce qui était tenu est relâché. */
    fun releaseVirtual() {
        val pad = pads[VIRTUAL_ID] ?: return
        pad.keys.fill(0f); pad.axes.fill(0f)
        if (!paused && pad.index >= 0) update(pad)
    }

    fun onDeviceRemoved(deviceId: Int) {
        val p = pads.remove(deviceId) ?: return
        Log.info("Manette débranchée : ${p.name}")
        if (p.index >= 0 && !spectator) sender?.invoke("js,d,${p.index}")
    }

    // ---------------------------------------------------------------- calcul de l'état

    private fun update(pad: Pad) {
        val b = FloatArray(BUTTONS)
        for (i in 0 until BUTTONS) b[i] = pad.keys[i]
        b[6] = maxOf(b[6], pad.lt)
        b[7] = maxOf(b[7], pad.rt)
        if (pad.hatY < -0.5f) b[12] = 1f
        if (pad.hatY > 0.5f) b[13] = 1f
        if (pad.hatX < -0.5f) b[14] = 1f
        if (pad.hatX > 0.5f) b[15] = 1f
        // jamais d'inversion ici : boutons par position (W3C), le serveur donne au jeu les lettres
        // de la manette choisie au lancement (xbox, playstation, nintendo, nintendo_labels)
        // les boutons numériques partent en 0/1, les gâchettes restent analogiques
        for (i in 0 until BUTTONS) if (i != 6 && i != 7) b[i] = if (b[i] > 0.5f) 1f else 0f
        val a = pad.axes

        if (pad.index < 0) {
            if (b.none { it > 0f } && a.none { abs(it) > 0.5f }) return
            plug(pad)
        }
        checkCombo(pad, b)
        if (spectator) return
        for (i in 0 until BUTTONS) {
            if (b[i] == pad.sentButtons[i]) continue
            if (i == 16) {
                // Home ne part au jeu qu'une fois, pour activer la manette d'un invité de salon
                if (guestSlot == null || guestActivated) { pad.sentButtons[i] = b[i]; continue }
            }
            send("js,b,${pad.index},$i,${b[i].wire()}")
            if (guestSlot != null && b[i] > 0f) guestActivated = true
            pad.sentButtons[i] = b[i]
        }
        for (i in 0 until AXES) {
            if (abs(a[i] - pad.sentAxes[i]) > 0.004f || (a[i] == 0f && pad.sentAxes[i] != 0f)) {
                pad.sentAxes[i] = a[i]
                send("js,a,${pad.index},$i,${a[i].wire()}")
            }
        }
    }

    /** Select + Start maintenus 1 s : menu. */
    private fun checkCombo(pad: Pad, b: FloatArray = pad.keys) {
        val both = b[8] > 0.5f && b[9] > 0.5f
        if (both && !pad.comboPending) {
            pad.comboPending = true
            main.postDelayed({
                if (pad.comboPending && pad.keys[8] > 0.5f && pad.keys[9] > 0.5f) menu()
            }, 1000)
        } else if (!both) pad.comboPending = false
    }

    private fun menu() = main.post { onMenu?.invoke() }

    private fun send(msg: String) {
        if (debugEvents < 30) { debugEvents++; Log.info("→ $msg") }
        sender?.invoke(msg)
    }

    private fun plug(pad: Pad) {
        val used = pads.values.map { it.index }.toSet()
        pad.index = (0 until 4).firstOrNull { it !in used } ?: 0
        Log.info("${pad.name} → joueur ${pad.index + 1}")
        if (!spectator) sender?.invoke(connectMsg(pad))
    }

    private fun connectMsg(p: Pad) =
        "js,c,${p.index},${Base64.encodeToString(p.name.toByteArray(), Base64.NO_WRAP)},$AXES,$BUTTONS"

    /** Relâche tout ce qui est tenu (ouverture du menu). */
    private fun releaseAll() {
        for (p in pads.values) {
            if (p.index >= 0 && !spectator) {
                for (i in 0 until BUTTONS) if (p.sentButtons[i] != 0f) sender?.invoke("js,b,${p.index},$i,0")
                for (i in 0 until AXES) if (p.sentAxes[i] != 0f) sender?.invoke("js,a,${p.index},$i,0")
            }
            p.sentButtons.fill(0f); p.sentAxes.fill(0f)
            p.keys.fill(0f); p.axes.fill(0f); p.hatX = 0f; p.hatY = 0f; p.lt = 0f; p.rt = 0f
            p.kbAxisKeys.clear()
        }
    }

    /** « Reconnecter la manette au jeu », et après une reconnexion du stream : js,d puis js,c. */
    fun reconnect() {
        if (spectator) return
        for (p in pads.values) if (p.index >= 0) {
            sender?.invoke("js,d,${p.index}")
            sender?.invoke(connectMsg(p))
            p.sentButtons.fill(0f); p.sentAxes.fill(0f)
        }
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        pads.clear()
    }

    // ---------------------------------------------------------------- appareils

    private fun padFor(dev: InputDevice): Pad = pads.getOrPut(dev.id) {
        val kb = isKeyboard(dev)
        Log.info("${if (kb) "Clavier" else "Manette"} détecté : ${dev.name} (branché au premier appui)")
        Pad(dev.id, if (kb) "Clavier" else (dev.name ?: "Manette"), kb)
    }

    /** Bouton W3C d'une touche de manette, ou null si ce n'est pas une touche de manette. */
    private fun padButton(dev: InputDevice, ev: KeyEvent): Int? {
        remap?.invoke(dev)?.get("k${ev.keyCode}")?.let { return it }
        BUTTON_KEYS[ev.keyCode]?.let { return it }
        // Croix, Retour et Menu ne comptent que venant d'une vraie manette (avec des sticks) :
        // la télécommande et les appareils virtuels n'en sont pas.
        if (!hasSticks(dev)) return null
        return when (ev.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> 12
            KeyEvent.KEYCODE_DPAD_DOWN -> 13
            KeyEvent.KEYCODE_DPAD_LEFT -> 14
            KeyEvent.KEYCODE_DPAD_RIGHT -> 15
            // Retour « de secours » produit par Android pour B : ignoré ; un vrai Retour = Select
            KeyEvent.KEYCODE_BACK -> if (ev.flags and KeyEvent.FLAG_FALLBACK != 0) null else 8
            KeyEvent.KEYCODE_MENU -> 9
            else -> null
        }
    }

    // ---------------------------------------------------------------- clavier comme manette

    private fun keyboard(dev: InputDevice, ev: KeyEvent): Boolean {
        val down = ev.action == KeyEvent.ACTION_DOWN
        if (ev.keyCode == KeyEvent.KEYCODE_ESCAPE || ev.keyCode == KeyEvent.KEYCODE_M) {
            if (paused) return false               // menu ouvert : Échap = retour, géré par l'interface
            if (down && ev.repeatCount == 0) menu()
            return true
        }
        if (paused) return false
        if (spectator) return true
        val pad = padFor(dev)
        if (down && ev.repeatCount > 0) return true
        // positions physiques (codes de touche Linux) : marche en AZERTY comme en QWERTY
        val sc = ev.scanCode
        val stick = when (sc) { 17 -> 17; 30 -> 30; 31 -> 31; 32 -> 32; else -> 0 }   // Z Q S D (AZERTY) = W A S D
        if (stick != 0) {
            if (down) pad.kbAxisKeys += sc else pad.kbAxisKeys -= sc
            pad.axes[0] = (if (32 in pad.kbAxisKeys) 1f else 0f) - (if (30 in pad.kbAxisKeys) 1f else 0f)
            pad.axes[1] = (if (31 in pad.kbAxisKeys) 1f else 0f) - (if (17 in pad.kbAxisKeys) 1f else 0f)
            update(pad)
            return true
        }
        val b = KEYBOARD_SCANCODES[sc] ?: KEYBOARD_KEYS[ev.keyCode] ?: return true
        pad.keys[b] = if (down) 1f else 0f
        update(pad)
        return true
    }

    companion object {
        const val BUTTONS = 17
        const val AXES = 4
        /** Identifiant de la manette tactile (jamais celui d'un InputDevice Android). */
        const val VIRTUAL_ID = Int.MIN_VALUE + 17
        const val VIRTUAL_NAME = "Manette tactile"

        private val BUTTON_KEYS = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to 0, KeyEvent.KEYCODE_BUTTON_B to 1,
            KeyEvent.KEYCODE_BUTTON_X to 2, KeyEvent.KEYCODE_BUTTON_Y to 3,
            KeyEvent.KEYCODE_BUTTON_L1 to 4, KeyEvent.KEYCODE_BUTTON_R1 to 5,
            KeyEvent.KEYCODE_BUTTON_L2 to 6, KeyEvent.KEYCODE_BUTTON_R2 to 7,
            KeyEvent.KEYCODE_BUTTON_SELECT to 8, KeyEvent.KEYCODE_BUTTON_START to 9,
            KeyEvent.KEYCODE_BUTTON_THUMBL to 10, KeyEvent.KEYCODE_BUTTON_THUMBR to 11,
            KeyEvent.KEYCODE_BUTTON_MODE to 16,
        )

        // Entrée/Espace/J = A, Retour arrière/K = B, U = X, I = Y, A(azerty) = LB, E = RB, Tab = Start, Maj = Select
        private val KEYBOARD_SCANCODES = mapOf(
            28 to 0, 57 to 0, 36 to 0, 14 to 1, 37 to 1, 22 to 2, 23 to 3, 16 to 4, 18 to 5, 15 to 9, 42 to 8,
        )
        private val KEYBOARD_KEYS = mapOf(
            KeyEvent.KEYCODE_ENTER to 0, KeyEvent.KEYCODE_SPACE to 0, KeyEvent.KEYCODE_DEL to 1,
            KeyEvent.KEYCODE_DPAD_UP to 12, KeyEvent.KEYCODE_DPAD_DOWN to 13,
            KeyEvent.KEYCODE_DPAD_LEFT to 14, KeyEvent.KEYCODE_DPAD_RIGHT to 15,
        )

        fun hasSticks(dev: InputDevice?) =
            dev != null && dev.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK &&
                dev.getMotionRange(MotionEvent.AXIS_X) != null

        /** Vrai clavier (lettres), pas une télécommande. */
        fun isKeyboard(dev: InputDevice?) =
            dev != null && !dev.isVirtual && dev.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC &&
                !hasSticks(dev) && dev.sources and InputDevice.SOURCE_GAMEPAD != InputDevice.SOURCE_GAMEPAD

        /** Description lisible des manettes branchées (Réglages). */
        fun detected(): List<String> = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
            .filter { !it.isVirtual && (hasSticks(it) || isKeyboard(it)) }
            .map { "${it.name} — ${if (hasSticks(it)) "manette" else "clavier"}" }
    }
}
