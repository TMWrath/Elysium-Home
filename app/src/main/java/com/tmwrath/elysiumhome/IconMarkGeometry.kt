package com.tmwrath.elysiumhome

object IconMarkGeometry {
    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int)
    fun inkBounds(pixels: IntArray, width: Int, height: Int): Bounds? {
        if (width <= 0 || height <= 0 || width.toLong() * height > pixels.size) return null
        var left = width; var top = height; var right = -1; var bottom = -1
        for (y in 0 until height) for (x in 0 until width) {
            if ((pixels[y * width + x] ushr 24) < 24) continue
            left = minOf(left, x); top = minOf(top, y)
            right = maxOf(right, x); bottom = maxOf(bottom, y)
        }
        return if (right < left) null else Bounds(left, top, right + 1, bottom + 1)
    }
}
