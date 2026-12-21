package com.tmwrath.elysiumhome

enum class WallpaperCanvasMode { SOFTWARE, HARDWARE }

object WallpaperCanvasPolicy {
    /**
     * A WallpaperService surface must not alternate between lockCanvas() and lockHardwareCanvas():
     * Android keeps the producer API connected for that surface and rejects the other API. Use one
     * backend for every frame in an engine lifetime; API 26+ can render static bitmaps on HWUI too.
     */
    fun modeFor(sourceKind: String?, apiLevel: Int): WallpaperCanvasMode =
        if (apiLevel >= 26) WallpaperCanvasMode.HARDWARE else WallpaperCanvasMode.SOFTWARE
}
