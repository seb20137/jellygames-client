package org.jellygames.phone.touch

import android.util.Base64
import kotlinx.serialization.Serializable
import org.jellygames.core.api.JsonConfig

/**
 * Les éléments de la manette tactile. `button` = index W3C standard (0 A … 16 Home) pour un bouton
 * simple ; la croix, les sticks et les boutons C produisent plusieurs boutons ou des axes.
 */
enum class Control(val button: Int, val title: String, val kind: Kind) {
    A(0, "Bouton du bas", Kind.FACE), B(1, "Bouton de droite", Kind.FACE),
    X(2, "Bouton de gauche", Kind.FACE), Y(3, "Bouton du haut", Kind.FACE),
    L1(4, "L / LB", Kind.SHOULDER), R1(5, "R / RB", Kind.SHOULDER),
    L2(6, "L2 / LT", Kind.SHOULDER), R2(7, "R2 / RT", Kind.SHOULDER),
    SELECT(8, "Select", Kind.SMALL), START(9, "Start", Kind.SMALL),
    L3(10, "Clic stick gauche", Kind.FACE), R3(11, "Clic stick droit", Kind.FACE),
    DPAD(-1, "Croix", Kind.DPAD), LSTICK(-1, "Stick gauche", Kind.STICK), RSTICK(-1, "Stick droit", Kind.STICK),
    CPAD(-1, "Boutons C", Kind.DPAD), MENU(-1, "Menu", Kind.SMALL);

    enum class Kind { FACE, SHOULDER, SMALL, DPAD, STICK }
}

/** Un élément placé : centre en fraction de l'écran (paysage), taille en dp. */
@Serializable
data class TouchElement(
    val id: String,
    val x: Float,
    val y: Float,
    val size: Float,
    val visible: Boolean = true,
    /** Texte affiché à la place du nom par défaut (ex. « Z » pour L2 sur N64). */
    val label: String? = null,
) {
    val control: Control? get() = runCatching { Control.valueOf(id) }.getOrNull()
}

@Serializable
data class TouchLayout(
    val console: String,
    val elements: List<TouchElement>,
    /** Opacité générale (0.15…1). */
    val opacity: Float = 0.55f,
    /** Taille générale (0.6…1.6). */
    val scale: Float = 1f,
    /** Stick flottant : il apparaît là où on pose le doigt. */
    val floatingStick: Boolean = false,
    val version: Int = 1,
) {
    fun element(c: Control) = elements.firstOrNull { it.id == c.name }

    fun replace(e: TouchElement) = copy(elements = elements.map { if (it.id == e.id) e else it })

    /** Texte d'export à partager entre amis (une ligne, collable dans un message). */
    fun export(): String = PREFIX + Base64.encodeToString(JsonConfig.encodeToString(serializer(), this).toByteArray(),
        Base64.NO_WRAP or Base64.URL_SAFE)

    companion object {
        const val PREFIX = "jellygames-layout:"

        /** Lit un texte partagé (avec ou sans texte autour). null si ce n'en est pas un. */
        fun import(text: String): TouchLayout? {
            val i = text.indexOf(PREFIX)
            if (i < 0) return null
            val raw = text.substring(i + PREFIX.length).trim().takeWhile { !it.isWhitespace() }
            return runCatching {
                val json = String(Base64.decode(raw, Base64.NO_WRAP or Base64.URL_SAFE))
                JsonConfig.decodeFromString(serializer(), json)
            }.getOrNull()?.takeIf { it.elements.isNotEmpty() }
        }
    }
}

/** Consoles et dispositions par défaut : seulement les boutons utiles. */
object Consoles {
    data class Info(val key: String, val title: String)

    val ALL = listOf(
        Info("gba", "Game Boy / Advance"), Info("nes", "NES"), Info("snes", "Super Nintendo"),
        Info("n64", "Nintendo 64"), Info("ps1", "PlayStation"), Info("ps2", "PlayStation 2"),
        Info("gamecube", "GameCube / Wii"), Info("switch", "Switch / recomps"), Info("full", "PC / Steam / autres"),
    )

    fun title(key: String) = ALL.firstOrNull { it.key == key }?.title ?: key

    /** Console d'un jeu d'après son groupe (« Nintendo 64 », « Game Boy / Advance », « PC »…). */
    fun keyOf(group: String?): String {
        val g = (group ?: "").lowercase()
        return when {
            "game boy" in g || g == "gba" || g == "gbc" || g == "gb" || "nintendo ds" in g -> "gba"
            "super nintendo" in g || "snes" in g || "super famicom" in g -> "snes"
            g == "nes" || "famicom" in g || g == "nintendo" -> "nes"
            "64" in g -> "n64"
            "gamecube" in g || g == "wii" || "wii u" in g -> "gamecube"
            "switch" in g || "recomp" in g -> "switch"
            "playstation 2" in g || g == "ps2" -> "ps2"
            g == "playstation" || g == "ps1" || g == "psx" || "psp" in g -> "ps1"
            "mega drive" in g || "genesis" in g || "master system" in g -> "snes"
            else -> "full"
        }
    }

    private fun e(c: Control, x: Float, y: Float, size: Float, label: String? = null, visible: Boolean = true) =
        TouchElement(c.name, x, y, size, visible, label)

    private val MENU = e(Control.MENU, 0.035f, 0.075f, 38f)
    private val SELECT = e(Control.SELECT, 0.42f, 0.91f, 42f)
    private val START = e(Control.START, 0.58f, 0.91f, 42f)

    private fun face(cx: Float = 0.86f, cy: Float = 0.62f, size: Float = 62f, dx: Float = 0.072f, dy: Float = 0.135f,
                     abxy: Boolean = true) = buildList {
        add(e(Control.A, cx, cy + dy, size)); add(e(Control.B, cx + dx, cy, size))
        add(e(Control.X, cx - dx, cy, size, visible = abxy)); add(e(Control.Y, cx, cy - dy, size, visible = abxy))
    }

    private fun shoulders(l2: Boolean, r2: Boolean, l2Label: String? = null, r1Label: String? = null, l1: Boolean = true, r1: Boolean = true) = listOf(
        e(Control.L1, 0.12f, 0.29f, 58f, visible = l1), e(Control.R1, 0.88f, 0.29f, 58f, r1Label, visible = r1),
        e(Control.L2, 0.12f, 0.13f, 58f, l2Label, visible = l2), e(Control.R2, 0.88f, 0.13f, 58f, visible = r2),
    )

    private fun sticksClicks(visible: Boolean) = listOf(
        e(Control.L3, 0.30f, 0.56f, 44f, visible = visible), e(Control.R3, 0.70f, 0.56f, 44f, visible = visible),
    )

    fun default(key: String): TouchLayout = TouchLayout(key, when (key) {
        "gba" -> listOf(e(Control.DPAD, 0.15f, 0.64f, 150f)) + face(abxy = false) +
            shoulders(false, false) + listOf(SELECT, START, MENU,
                e(Control.LSTICK, 0.15f, 0.64f, 140f, visible = false), e(Control.RSTICK, 0.72f, 0.80f, 120f, visible = false),
                e(Control.CPAD, 0.72f, 0.80f, 110f, visible = false)) + sticksClicks(false)
        "nes" -> listOf(e(Control.DPAD, 0.15f, 0.64f, 150f)) + face(abxy = false) +
            shoulders(false, false, l1 = false, r1 = false) + listOf(SELECT, START, MENU,
                e(Control.LSTICK, 0.15f, 0.64f, 140f, visible = false), e(Control.RSTICK, 0.72f, 0.80f, 120f, visible = false),
                e(Control.CPAD, 0.72f, 0.80f, 110f, visible = false)) + sticksClicks(false)
        "snes" -> listOf(e(Control.DPAD, 0.15f, 0.64f, 150f)) + face() + shoulders(false, false) +
            listOf(SELECT, START, MENU, e(Control.LSTICK, 0.15f, 0.64f, 140f, visible = false),
                e(Control.RSTICK, 0.72f, 0.80f, 120f, visible = false), e(Control.CPAD, 0.72f, 0.80f, 110f, visible = false)) + sticksClicks(false)
        // N64 : stick, A et B, boutons C (stick droit), Z (L2), L, R, Start
        "n64" -> listOf(e(Control.LSTICK, 0.15f, 0.62f, 140f), e(Control.DPAD, 0.30f, 0.84f, 100f, visible = false),
            e(Control.CPAD, 0.70f, 0.78f, 115f, "C")) +
            listOf(e(Control.A, 0.86f, 0.70f, 66f), e(Control.B, 0.93f, 0.56f, 62f),
                e(Control.X, 0.79f, 0.56f, 56f, visible = false), e(Control.Y, 0.86f, 0.44f, 56f, visible = false)) +
            shoulders(true, false, l2Label = "Z") + listOf(START, MENU, SELECT.copy(visible = false),
                e(Control.RSTICK, 0.72f, 0.80f, 120f, visible = false)) + sticksClicks(false)
        "ps1" -> listOf(e(Control.DPAD, 0.15f, 0.64f, 140f), e(Control.LSTICK, 0.30f, 0.82f, 110f, visible = false),
            e(Control.RSTICK, 0.70f, 0.82f, 110f, visible = false), e(Control.CPAD, 0.70f, 0.80f, 110f, visible = false)) +
            face() + shoulders(true, true) + listOf(SELECT, START, MENU) + sticksClicks(false)
        // GameCube : stick, stick C, A/B/X/Y, Z (R1), L, R analogiques
        "gamecube" -> listOf(e(Control.LSTICK, 0.15f, 0.60f, 140f), e(Control.DPAD, 0.30f, 0.85f, 100f),
            e(Control.RSTICK, 0.70f, 0.80f, 110f, "C"), e(Control.CPAD, 0.70f, 0.80f, 110f, visible = false)) +
            face() + listOf(e(Control.L1, 0.12f, 0.29f, 58f, visible = false), e(Control.R1, 0.88f, 0.29f, 58f, "Z"),
                e(Control.L2, 0.12f, 0.13f, 58f, "L"), e(Control.R2, 0.88f, 0.13f, 58f, "R")) +
            listOf(START, MENU, SELECT.copy(visible = false)) + sticksClicks(false)
        // ps2, switch, full : manette complète avec deux sticks
        else -> listOf(e(Control.LSTICK, 0.14f, 0.58f, 135f), e(Control.DPAD, 0.29f, 0.84f, 105f),
            e(Control.RSTICK, 0.71f, 0.82f, 110f), e(Control.CPAD, 0.70f, 0.80f, 110f, visible = false)) +
            face(cy = 0.56f) + shoulders(true, true) + listOf(SELECT, START, MENU) + sticksClicks(key == "ps2" || key == "full")
    })

    /** Complète une disposition enregistrée avec les éléments qu'une version plus récente a ajoutés. */
    fun complete(l: TouchLayout): TouchLayout {
        val def = default(l.console)
        val missing = def.elements.filter { d -> l.elements.none { it.id == d.id } }.map { it.copy(visible = false) }
        return if (missing.isEmpty()) l else l.copy(elements = l.elements + missing)
    }
}

/** Libellés des boutons de face selon la manette du profil (positions W3C inchangées). */
object Labels {
    fun face(c: Control, padType: String?): String = when (padType) {
        "playstation" -> when (c) { Control.A -> "✕"; Control.B -> "◯"; Control.X -> "□"; Control.Y -> "△"; else -> default(c) }
        "nintendo" -> when (c) { Control.A -> "B"; Control.B -> "A"; Control.X -> "Y"; Control.Y -> "X"; else -> default(c) }
        else -> default(c)
    }

    fun default(c: Control): String = when (c) {
        Control.A -> "A"; Control.B -> "B"; Control.X -> "X"; Control.Y -> "Y"
        Control.L1 -> "L"; Control.R1 -> "R"; Control.L2 -> "L2"; Control.R2 -> "R2"
        Control.SELECT -> "Select"; Control.START -> "Start"; Control.L3 -> "L3"; Control.R3 -> "R3"
        Control.MENU -> "☰"; Control.CPAD -> "C"; else -> ""
    }

    fun of(e: TouchElement, padType: String?): String {
        e.label?.let { return it }
        val c = e.control ?: return ""
        return if (c.kind == Control.Kind.FACE && c.button in 0..3) face(c, padType) else default(c)
    }
}
