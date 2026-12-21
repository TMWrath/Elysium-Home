package com.tmwrath.tmw

import android.content.Context
import android.graphics.*
import android.view.View

/** Isolated draft renderer: never writes wallpaper preferences. */
class WallpaperDraftPreview(context: Context, private val item: BuiltInWallpaper,
    private val values: () -> Map<String, Any>) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val aura = EdenAuraRenderer()
    private val lamp = if (item.animatedRenderer == BeastLava.ID) BeastLava(resources) else null
    private val started = System.nanoTime()
    private val bitmap = resources.getIdentifier(item.drawableName, "drawable", context.packageName).let {
        if (it == 0) null else BitmapFactory.decodeResource(resources, it, BitmapFactory.Options().apply { inSampleSize = 2 })
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        if (w <= 0 || h <= 0) return
        val save = canvas.save()
        canvas.scale(width.toFloat() / w, height.toFloat() / h)
        val draft = values()
        fun number(key: String, fallback: Int) = draft[key] as? Int ?: fallback
        if (lamp != null) {
            lamp.draw(canvas,0,0,w,h,(System.nanoTime()-started)/1_000_000_000f,number("theme_accent",BeastLava.COLOR))
            if (isShown) postInvalidateOnAnimation()
        } else if (item.animatedRenderer != null) {
            aura.render(canvas, 0, 0, w, h, (System.nanoTime() - started) / 1_000_000_000f,
                metrics.density, number("theme_accent", ThemeAccentPalette.colors.first()))
            if (isShown) postInvalidateOnAnimation()
        } else bitmap?.let { image ->
            val special = item.lockedDrawableName != null
            if (!special && draft["wallpaper_tile"] == true) {
                val landscape = w > h
                val prefix = if (landscape) "wallpaper_tile_landscape" else "wallpaper_tile_portrait"
                val cols = number("${prefix}_columns", if (landscape) 3 else 2).coerceIn(1, 8)
                val rows = number("${prefix}_rows", if (landscape) 2 else 3).coerceIn(1, 8)
                for (r in 0 until rows) for (c in 0 until cols) {
                    canvas.drawBitmap(image, null, Rect(w*c/cols, h*r/rows, w*(c+1)/cols, h*(r+1)/rows), paint)
                }
            } else {
                val fit = WallpaperViewportLayout.layout(sourceWidth = image.width, sourceHeight = image.height,
                    viewportWidth = w, viewportHeight = h, systemScale = 1f,
                    userScale = if (special) 1f else number("wallpaper_zoom_percent",100).coerceIn(100,200)/100f,
                    fill = true, horizontalPosition = if (special) 0.5f else number("wallpaper_horizontal_position",50).coerceIn(0,100)/100f)
                canvas.drawBitmap(image, null, Rect(fit.left,fit.top,fit.right,fit.bottom),paint)
            }
        }
        canvas.restoreToCount(save)
    }
}
