package org.jellygames.tv

import android.graphics.Bitmap

/** Flou de boîte rapide sur une petite image (la vidéo réduite à 10 %), sans RenderEffect. */
object Blur {
    fun box(src: Bitmap, radius: Int, passes: Int): Bitmap {
        val w = src.width; val h = src.height
        val a = IntArray(w * h); val b = IntArray(w * h)
        src.getPixels(a, 0, w, 0, 0, w, h)
        repeat(passes) {
            pass(a, b, w, h, radius, true)
            pass(b, a, w, h, radius, false)
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun pass(input: IntArray, out: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        for (line in 0 until lines) {
            var rs = 0; var gs = 0; var bs = 0
            fun idx(i: Int): Int { val c = i.coerceIn(0, len - 1); return if (horizontal) line * w + c else c * w + line }
            for (i in -r..r) { val p = input[idx(i)]; rs += p shr 16 and 0xff; gs += p shr 8 and 0xff; bs += p and 0xff }
            val n = 2 * r + 1
            for (i in 0 until len) {
                out[idx(i)] = (0xff shl 24) or ((rs / n) shl 16) or ((gs / n) shl 8) or (bs / n)
                val pOut = input[idx(i - r)]; val pIn = input[idx(i + r + 1)]
                rs += (pIn shr 16 and 0xff) - (pOut shr 16 and 0xff)
                gs += (pIn shr 8 and 0xff) - (pOut shr 8 and 0xff)
                bs += (pIn and 0xff) - (pOut and 0xff)
            }
        }
    }
}
