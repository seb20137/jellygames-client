package org.jellygames.core.api

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** Journal de l'app : logcat + les 500 dernières lignes, lisibles dans Réglages › Journal de l'app. */
object Log {
    private const val TAG = "JellyGames"
    private const val MAX = 500
    private val lines = ArrayDeque<String>(MAX)
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    fun info(msg: String) = add("I", msg)
    fun error(msg: String) = add("E", msg)

    private fun add(level: String, msg: String) {
        if (level == "E") android.util.Log.e(TAG, msg) else android.util.Log.i(TAG, msg)
        synchronized(lines) {
            if (lines.size >= MAX) lines.removeFirst()
            lines.addLast("${fmt.format(Date())} $level $msg")
        }
    }

    fun recent(): String = synchronized(lines) { lines.joinToString("\n") }
}

/** Nombre au format attendu par le serveur (point décimal, quelle que soit la langue de la TV). */
fun Float.wire(): String = when (this) {
    0f -> "0"
    1f -> "1"
    else -> String.format(Locale.ROOT, "%.4f", this)
}
