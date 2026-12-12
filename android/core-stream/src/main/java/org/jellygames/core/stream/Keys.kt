package org.jellygames.core.stream

/**
 * Texte tapé sur la TV (clavier Android) → touches X11 envoyées au jeu par Selkies (`kd,`/`ku,`).
 * Un caractère Latin-1 a pour keysym son code ; au-delà, 0x01000000 + le point de code (convention X11).
 */
object Keys {
    const val BACKSPACE = 0xff08
    const val TAB = 0xff09
    const val RETURN = 0xff0d
    const val ESCAPE = 0xff1b
    const val SHIFT = 0xffe1

    fun keysym(c: Char): Int = when {
        c == '\n' -> RETURN
        c == '\t' -> TAB
        c.code in 0x20..0xff -> c.code
        else -> 0x01000000 + c.code
    }

    /** Sur un clavier QWERTY (celui du serveur), ces caractères demandent Maj. */
    private const val SHIFTED = "~!@#$%^&*()_+{}|:\"<>?"
    fun needsShift(c: Char) = c in 'A'..'Z' || c in SHIFTED
}
