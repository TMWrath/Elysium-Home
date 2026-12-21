package com.tmwrath.elysiumhome

import kotlin.math.max

/** Pure sizing policy shared by gallery thumbnails and the live-wallpaper decoder. */
object WallpaperBitmapSampling {
    fun sampleSize(sourceWidth: Int, sourceHeight: Int, targetWidth: Int, targetHeight: Int): Int {
        if (sourceWidth <= 0 || sourceHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) return 1
        var sample = 1
        while (
            sourceWidth / (sample * 2) >= targetWidth &&
            sourceHeight / (sample * 2) >= targetHeight
        ) {
            sample *= 2
        }
        return max(1, sample)
    }
}
