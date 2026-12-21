package com.tmwrath.tmw

import android.content.Context
import android.graphics.Color
import android.net.Uri

/** Matches Elysium MainActivity's surfaceColor, C_TEXT, C_MUTED and C_STROKE contracts. */
data class WallpaperUiTheme(
    val accent: Int = 0xffeeeeee.toInt(),
    val surface: Int = 0xff121212.toInt(),
    val linked: Boolean = false,
    val colorMatch: Boolean = false
) {
    val text = Color.rgb(248, 248, 248)
    val muted = Color.rgb(150, 150, 150)
    val overlay get() = surfaceColor(205, 0.05f)
    val primaryPanel get() = surfaceColor(255, 0.14f)
    val panel get() = surfaceColor(236, 0.07f)
    val softPanel get() = surfaceColor(210, 0.09f)
    val stroke get() = Color.argb(if (surface == Color.BLACK) 60 else 44, 255, 255, 255)
    private fun surfaceColor(alpha: Int, lightness: Float): Int {
        if (surface == Color.BLACK) return Color.argb(alpha, 0, 0, 0)
        val hsv = FloatArray(3)
        Color.colorToHSV(surface, hsv)
        return Color.HSVToColor(alpha, floatArrayOf(hsv[0], minOf(hsv[1], 0.60f), lightness.coerceIn(0f, 1f)))
    }
    companion object {
        val URI: Uri = Uri.parse("content://com.tmwrath.elysiumhome.theme")
        /** Missing/old/disabled Home remains a fully usable neutral standalone wallpaper app. */
        fun load(context: Context): WallpaperUiTheme = runCatching {
            val bundle = context.contentResolver.call(URI, "theme", null, null)
            if (bundle != null && bundle.containsKey("accent") && bundle.containsKey("surface")) {
                WallpaperUiTheme(bundle.getInt("accent"), bundle.getInt("surface"), true, bundle.getBoolean("color_match"))
            } else WallpaperUiTheme()
        }.getOrDefault(WallpaperUiTheme())
    }
}
