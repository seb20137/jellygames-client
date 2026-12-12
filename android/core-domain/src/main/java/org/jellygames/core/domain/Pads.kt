package org.jellygames.core.domain

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import org.jellygames.core.stream.GamepadBridge

/**
 * Le choix de la manette au lancement (plugin 0.22+). Le serveur donne au jeu les lettres de la
 * manette du joueur : l'app envoie les boutons par position et dit seulement quelle manette il tient.
 */
object Pads {
    data class Option(val type: String, val title: String, val sub: String)

    val XBOX = Option("xbox", "Xbox", "A en bas, B à droite")
    val PLAYSTATION = Option("playstation", "PlayStation", "✕ en bas, ◯ à droite, icônes PlayStation dans Steam")
    val NINTENDO = Option("nintendo", "Nintendo", "A à droite, B en bas (Switch, 8BitDo…)")
    val KEYBOARD = Option("keyboard", "Clavier / souris", "Pas de manette : le jeu reste en mode clavier et souris")

    /** Les vraies manettes branchées (avec des sticks), dans l'ordre d'Android. */
    fun connected(): List<InputDevice> = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
        .filter { !it.isVirtual && GamepadBridge.hasSticks(it) }

    /** Un clavier ET une souris branchés (rare sur une TV) : le choix « Clavier / souris » est proposé. */
    fun hasKeyboardAndMouse(): Boolean {
        val devs = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.filter { !it.isVirtual }
        val kb = devs.any { GamepadBridge.isKeyboard(it) }
        val mouse = devs.any { it.sources and InputDevice.SOURCE_MOUSE == InputDevice.SOURCE_MOUSE && !GamepadBridge.hasSticks(it) }
        return kb && mouse
    }

    fun options(): List<Option> = listOf(XBOX, PLAYSTATION, NINTENDO) + if (hasKeyboardAndMouse()) listOf(KEYBOARD) else emptyList()

    /** Le modèle d'une manette : la clé sous laquelle on retient le choix et la mesure Nintendo. */
    fun model(dev: InputDevice?): String = dev?.let { "${it.vendorId}:${it.productId}:${it.name}" } ?: ""

    /** Marque reconnue d'après le fabricant ou le nom (null si inconnue). */
    fun brandOf(dev: InputDevice): String? {
        val n = (dev.name ?: "").lowercase()
        return when {
            dev.vendorId == 0x057e || "nintendo" in n || "pro controller" in n || "joy-con" in n -> "nintendo"
            dev.vendorId == 0x054c || "dualsense" in n || "dualshock" in n || "wireless controller" in n -> "playstation"
            else -> null
        }
    }

    /** Type d'interface (xbox, playstation, nintendo, keyboard) d'un type envoyé au serveur. */
    fun uiType(t: String?) = if (t == "nintendo_labels") "nintendo" else t

    /**
     * Présélection : ce que cette personne a choisi pour la manette branchée, sinon sa marque,
     * sinon (aucune manette, clavier + souris) le clavier, sinon le dernier choix sur le serveur.
     */
    fun preselect(profilePads: Map<String, String>, serverType: String?, options: List<Option>): String {
        val pad = connected().firstOrNull()
        val type = when {
            pad != null && profilePads[model(pad)] != null -> profilePads.getValue(model(pad))
            pad != null && brandOf(pad) != null -> brandOf(pad)!!
            pad == null && options.any { it.type == "keyboard" } -> "keyboard"
            else -> uiType(serverType) ?: "xbox"
        }
        return if (options.any { it.type == type }) type else "xbox"
    }

    /**
     * Menus de l'app avec une manette Nintendo « par position » : le bouton de droite (marqué A)
     * valide et celui du bas (B) revient, comme sur la console.
     */
    fun translate(ev: KeyEvent, padType: String?): KeyEvent {
        if (padType != "nintendo" || !GamepadBridge.hasSticks(ev.device)) return ev
        val code = when (ev.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_BUTTON_B
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BUTTON_A
            else -> return ev
        }
        return KeyEvent(ev.downTime, ev.eventTime, ev.action, code, ev.repeatCount, ev.metaState, ev.deviceId,
            ev.scanCode, ev.flags, ev.source)
    }

    fun isConfirm(code: Int) = code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER ||
        code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_B

    fun isCancel(ev: KeyEvent) = ev.keyCode == KeyEvent.KEYCODE_BACK || ev.keyCode == KeyEvent.KEYCODE_ESCAPE ||
        ev.keyCode == KeyEvent.KEYCODE_BUTTON_SELECT

    /** Direction gauche/droite d'une croix (touches ou axes HAT), 0 sinon. */
    fun horizontal(ev: KeyEvent) = when (ev.keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; else -> 0
    }

    fun hatX(ev: MotionEvent) = ev.getAxisValue(MotionEvent.AXIS_HAT_X).let { if (it < -0.5f) -1 else if (it > 0.5f) 1 else 0 }
}
