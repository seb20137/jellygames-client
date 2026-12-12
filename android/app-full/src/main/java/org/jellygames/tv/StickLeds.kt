package org.jellygames.tv

import android.graphics.Bitmap
import android.graphics.Color
import android.os.IBinder
import android.os.Parcel
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellygames.core.api.Log
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Couleur des LED des sticks (Retroid Pocket 5 et appareils Retroid/AYN au même firmware) : le réglage
 * système `joystick_led_light_picker_color` (« #AARRGGBB,#AARRGGBB », stick gauche puis droit),
 * appliqué par le service du constructeur. On l'écrit par le service `PServerBinder` du firmware,
 * comme l'appli PULSE, sans root. Seules des commandes `settings get/put` de ces clés sont envoyées ;
 * sur un appareil sans ce service ou sans cette clé, rien ne se passe. La couleur de l'utilisateur est
 * rendue quand l'appli passe en arrière-plan.
 *
 * Écritures : un seul fil, toujours la dernière couleur demandée (les intermédiaires sont sautées),
 * service redemandé à chaque commande, commande abandonnée si elle ne répond pas en 3 s, et couleur
 * réaffirmée toutes les 8 s (un effet du système peut l'écraser).
 */
object StickLeds {
    private const val KEY = "joystick_led_light_picker_color"

    /** console : couleurs de la console ; game : couleur du jeu en direct ; off : les couleurs de l'utilisateur. */
    @Volatile var mode = "console"
        private set
    /** Dernier état, pour le diagnostic des Réglages. */
    val diag = MutableStateFlow("pas encore utilisées")

    private val wanted = AtomicReference<String?>(null)
    private val lock = Object()
    private val runner = Executors.newCachedThreadPool { r -> Thread(r, "jg-led").apply { isDaemon = true } }
    @Volatile private var available: Boolean? = null
    @Volatile private var original: String? = null
    @Volatile private var written: String? = null
    @Volatile private var writtenAt = 0L
    @Volatile private var worker: Thread? = null

    fun load(p: org.jellygames.core.api.Prefs) { mode = p.getString("ledMode") ?: "console" }

    fun setMode(p: org.jellygames.core.api.Prefs, m: String) {
        mode = m; p.putString("ledMode", m)
        if (m == "off") restore()
    }

    /** Une commande par le service du firmware, avec un délai : null si absent, bloqué ou en erreur. */
    private fun exec(cmd: String): String? {
        val f = runner.submit<String?> {
            val b = runCatching {
                @Suppress("PrivateApi", "DiscouragedPrivateApi")
                val sm = Class.forName("android.os.ServiceManager")
                sm.getDeclaredMethod("getService", String::class.java).invoke(null, "PServerBinder") as IBinder?
            }.getOrNull() ?: return@submit null
            val data = Parcel.obtain(); val reply = Parcel.obtain()
            try {
                data.writeStringArray(arrayOf(cmd, "1"))
                b.transact(0, data, reply, 0)
                reply.createByteArray()?.toString(Charsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
            } finally { data.recycle(); reply.recycle() }
        }
        return try { f.get(3, TimeUnit.SECONDS) } catch (e: java.util.concurrent.TimeoutException) {
            f.cancel(true); Log.error("LED : le service ne répond pas"); diag.value = "le service du firmware ne répond pas"; null
        } catch (e: Exception) { diag.value = "erreur : ${e.cause?.message ?: e.message}"; null }
    }

    private fun check(): Boolean {
        available?.let { return it }
        val v = exec("settings get system $KEY")
        val ok = v != null || exec("settings get system joystick_light_enabled") != null
        if (ok) { available = true; original = v } else diag.value = "service LED introuvable sur cet appareil"
        Log.info("LED des sticks : ${if (ok) "disponibles (couleur d'origine $v)" else "absentes"}")
        return ok
    }

    private fun hex(c: Int) = String.format("#ff%06x", c and 0xffffff)

    private fun ensureWorker() {
        if (worker?.isAlive == true) return
        worker = Thread({
            while (true) {
                val v = synchronized(lock) {
                    var w = wanted.get()
                    // rien de neuf : on réaffirme la couleur toutes les 8 s
                    while ((w == null || w == written) && !(w != null && System.currentTimeMillis() - writtenAt > 8000)) {
                        runCatching { lock.wait(if (w != null) 8000 else 0) }
                        w = wanted.get()
                    }
                    w
                } ?: continue
                if (!check()) { synchronized(lock) { wanted.set(null) }; continue }
                exec("settings put system $KEY '$v'")
                val back = exec("settings get system $KEY")
                if (v != written) Log.info("LED : écrit $v, relu $back")
                written = v; writtenAt = System.currentTimeMillis()
                diag.value = if (back.equals(v, true)) "OK : $v" else "écrit $v mais relu ${back ?: "rien"}"
                Thread.sleep(150)
            }
        }, "jg-led-writer").apply { isDaemon = true; start() }
    }

    private fun request(v: String?) {
        synchronized(lock) { wanted.set(v); lock.notifyAll() }
        ensureWorker()
    }

    /** Couleurs de la console (accueil, page console, lancement d'un jeu). */
    fun set(left: Int, right: Int) {
        if (!BuildConfig.HANDHELD || mode == "off") return
        request("${hex(left)},${hex(right)}")
    }

    /** Couleur du jeu en direct (mode « game ») : appelée avec la couleur dominante de chaque moitié de l'image. */
    fun live(left: Int, right: Int) {
        if (!BuildConfig.HANDHELD || mode != "game") return
        request("${hex(left)},${hex(right)}")
    }

    /** Réglages : rouge, vert, bleu, puis la couleur d'avant. */
    fun test() {
        if (!BuildConfig.HANDHELD) return
        val before = wanted.get()
        Thread {
            for (c in listOf("#ffff0000,#ffff0000", "#ff00ff00,#ff00ff00", "#ff0000ff,#ff0000ff")) { request(c); Thread.sleep(1200) }
            request(before ?: original)
        }.start()
    }

    /** L'appli passe en arrière-plan : la couleur de l'utilisateur revient. */
    fun restore() {
        if (!BuildConfig.HANDHELD || available != true) return
        val o = original
        if (o != null && o.matches(Regex("[#0-9a-fA-F,]+"))) request(o)
        // ensuite on ne réaffirme plus rien
        Thread { Thread.sleep(1500); synchronized(lock) { if (wanted.get() == o) { wanted.set(null); written = null } } }.start()
    }

    // ---------------------------------------------------------------- couleur dominante de l'image

    private val lastL = FloatArray(3) { -1f }
    private val lastR = FloatArray(3) { -1f }

    /**
     * Couleur dominante d'une moitié d'image : on ignore les pixels sombres, très clairs ou gris, on
     * garde la teinte la plus présente (pondérée par la saturation), puis on la rend vive pour la LED.
     * Null si l'image n'a pas de couleur franche (noir, menu gris…).
     */
    private fun dominant(bmp: Bitmap, x0: Int, x1: Int): FloatArray? {
        val bins = 24
        val weight = FloatArray(bins); val sumH = FloatArray(bins); val sumS = FloatArray(bins)
        val hsv = FloatArray(3)
        val h = bmp.height
        val row = IntArray(x1 - x0)
        for (y in 0 until h step 2) {
            bmp.getPixels(row, 0, row.size, x0, y, row.size, 1)
            for (px in row) {
                Color.colorToHSV(px, hsv)
                if (hsv[2] < 0.08f || hsv[1] < 0.15f) continue
                val b = ((hsv[0] / 360f) * bins).toInt().coerceIn(0, bins - 1)
                val w = hsv[1] * kotlin.math.sqrt(hsv[2])
                weight[b] += w; sumH[b] += hsv[0] * w; sumS[b] += hsv[1] * w
            }
        }
        // la teinte gagnante avec ses deux voisines (une forêt n'est pas d'un seul vert)
        var best = -1; var bestW = 0f
        for (i in 0 until bins) {
            val w = weight[i] + 0.5f * (weight[(i + 1) % bins] + weight[(i + bins - 1) % bins])
            if (w > bestW) { bestW = w; best = i }
        }
        val total = (x1 - x0) * (h / 2).coerceAtLeast(1)
        if (best < 0 || weight[best] / total < 0.02f) return null
        return floatArrayOf(sumH[best] / weight[best], (sumS[best] / weight[best]).coerceAtLeast(0.65f), 1f)
    }

    /** Glisse doucement vers la nouvelle teinte (par le plus court chemin sur le cercle). */
    private fun smooth(last: FloatArray, t: FloatArray): Int {
        if (last[0] < 0) t.copyInto(last) else {
            var d = t[0] - last[0]
            if (d > 180) d -= 360; if (d < -180) d += 360
            last[0] = (last[0] + d * 0.5f + 360) % 360
            last[1] += (t[1] - last[1]) * 0.5f
            last[2] = 1f
        }
        return Color.HSVToColor(last)
    }

    /** Image du jeu (très réduite) : moitié gauche → stick gauche, moitié droite → stick droit. */
    fun fromFrame(bmp: Bitmap) {
        if (mode != "game" || bmp.width < 4) return
        val mid = bmp.width / 2
        val l = dominant(bmp, 0, mid)
        val r = dominant(bmp, mid, bmp.width)
        if (l == null && r == null) return  // écran noir, menu gris : on garde la couleur
        val cl = smooth(lastL, l ?: r!!)
        val cr = smooth(lastR, r ?: l!!)
        // arrondi : pas d'écriture pour une nuance invisible
        fun q(c: Int) = c and 0xF0F0F0 or 0x080808
        live(q(cl), q(cr))
    }

    fun resetLive() { lastL[0] = -1f; lastR[0] = -1f }
}
