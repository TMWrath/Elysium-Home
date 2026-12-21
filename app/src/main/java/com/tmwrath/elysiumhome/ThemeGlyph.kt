package com.tmwrath.elysiumhome

import kotlin.math.abs
import kotlin.math.pow

/** Android-independent color and alpha math. Pixels are straight ARGB. */
object ThemeGlyph {
    data class Palette(val tile: Int, val ink: Int)
    private fun channel(c: Int, shift: Int) = (c ushr shift) and 255
    private fun mix(a: Int, b: Int, percent: Int): Int {
        fun part(s: Int) = ((channel(a,s)*(100-percent) + channel(b,s)*percent + 50)/100) shl s
        return (255 shl 24) or part(16) or part(8) or part(0)
    }
    private fun luminance(c: Int): Double {
        fun linear(s: Int): Double {
            val x = channel(c,s)/255.0
            return if (x <= .04045) x/12.92 else ((x+.055)/1.055).pow(2.4)
        }
        return .2126*linear(16) + .7152*linear(8) + .0722*linear(0)
    }
    fun contrast(a: Int, b: Int): Double {
        val x = luminance(a)+.05; val y = luminance(b)+.05
        return maxOf(x,y)/minOf(x,y)
    }
    fun palette(accent: Int, surface: Int): Palette {
        val tile = mix(surface, accent, 18)
        val pole = if (luminance(tile) > .179) 0xff000000.toInt() else -1
        for (amount in 0..100 step 5) {
            val ink = mix(accent, pole, amount)
            if (contrast(tile, ink) >= 4.5) return Palette(tile, ink)
        }
        return Palette(tile, pole)
    }

    /** Prefer supplied alpha. Legacy tiles need the symbol separated from their dominant rim color. */
    fun mask(pixels: IntArray, side: Int, authored: Boolean): IntArray? {
        require(side >= 4 && pixels.size == side*side)
        val count = pixels.count { it ushr 24 >= 32 }
        if (count == 0) return null
        val silhouette = authored || count < pixels.size * .68
        if (silhouette && count < pixels.size * .97) return pixels
        if (authored) return null
        val rim = HashMap<Int,Int>()
        for (y in 0 until side) for (x in 0 until side) {
            if (minOf(x,y,side-1-x,side-1-y) >= side/5) continue
            val p = pixels[y*side+x]
            if (p ushr 24 < 180) continue
            val bucket = p and 0x00f8f8f8
            rim[bucket] = (rim[bucket] ?: 0) + 1
        }
        val base = rim.maxByOrNull { it.value }?.key ?: return null
        var peak = 0
        val alpha = IntArray(pixels.size) { i ->
            val p = pixels[i]
            val delta = maxOf(abs(channel(p,16)-channel(base,16)),abs(channel(p,8)-channel(base,8)),abs(channel(p,0)-channel(base,0)))
            val strength = (delta-12).coerceAtLeast(0)*(p ushr 24)/255
            peak = maxOf(peak, strength)
            strength
        }
        if (peak < 12) return null
        val strong = alpha.count { it*3 >= peak }
        if (strong < pixels.size/200 || strong > count*.86) return null
        for (i in alpha.indices) alpha[i] = (alpha[i]*255/peak) shl 24
        return alpha
    }
}
