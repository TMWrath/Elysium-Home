package com.tmwrath.elysiumhome

import android.content.SharedPreferences
import android.content.res.Resources
import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.annotation.RequiresApi

/** Shared by the launcher, Icons preview and Sideblade. Keep the source drawable untouched. */
object ThemedAppIcons {
    const val KEY = "elysium_themed_icons"
    fun enabled(prefs: SharedPreferences) = prefs.getBoolean(KEY, false)
    fun colors(prefs: SharedPreferences) = if (enabled(prefs)) ThemeGlyph.palette(
        prefs.getInt("theme_accent", ThemeAccentPalette.colors.first()),
        prefs.getInt("theme_surface", 0xff121212.toInt())
    ) else null

    private data class Key(val id: String, val stamp: Long, val size: Int, val night: Int)
    private val cache = object : LruCache<Key, Bitmap>(16*1024*1024) {
        override fun sizeOf(key: Key, value: Bitmap) = value.allocationByteCount
    }
    // Cache only geometry. Each app keeps its own two tintable layers, not a baked palette.
    private class ThemedIcon(resources: Resources, mask: Bitmap) : android.graphics.drawable.LayerDrawable(
        arrayOf<Drawable>(android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setSize(mask.width, mask.height)
        }, BitmapDrawable(resources, mask).mutate())
    ) {
        fun recolor(colors: ThemeGlyph.Palette) {
            (getDrawable(0) as android.graphics.drawable.GradientDrawable).setColor(colors.tile)
            getDrawable(1).setTint(colors.ink)
            invalidateSelf()
        }
    }

    fun retint(icon: Drawable, colors: ThemeGlyph.Palette) { (icon as? ThemedIcon)?.recolor(colors) }

    fun resolve(resources: Resources, source: Drawable, id: String, stamp: Long, size: Int, colors: ThemeGlyph.Palette): Drawable {
        val key = Key(id,stamp,size,resources.configuration.uiMode)
        val bitmap = cache.get(key) ?: runCatching { render(resources,source,size) }.getOrNull()
            ?.also { if (stamp != 0L) cache.put(key,it) }
        return if (bitmap != null) ThemedIcon(resources,bitmap).apply { recolor(colors) }
            else source.constantState?.newDrawable(resources)?.mutate() ?: source
    }

    @RequiresApi(33) private fun mono(d: Drawable) = (d as? AdaptiveIconDrawable)?.monochrome
    @RequiresApi(26) private fun foreground(d: Drawable) = (d as? AdaptiveIconDrawable)?.foreground

    private fun render(resources: Resources, source: Drawable, size: Int): Bitmap? {
        val icon = source.constantState?.newDrawable(resources)?.mutate() ?: return null
        val mark = if (Build.VERSION.SDK_INT >= 33) mono(icon) else null
        val front = if (Build.VERSION.SDK_INT >= 26) foreground(icon) else null
        val side = size.coerceIn(96,256)
        val sample = Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888)
        try {
            val pixels = IntArray(side*side)
            for (layer in listOfNotNull(mark,front,icon).distinct()) {
                sample.eraseColor(Color.TRANSPARENT)
                layer.setBounds(0,0,side,side)
                layer.draw(Canvas(sample))
                sample.getPixels(pixels,0,side,0,0,side,side)
                val mask = ThemeGlyph.mask(pixels,side,layer === mark) ?: continue
                val box = IconMarkGeometry.inkBounds(mask,side,side) ?: continue
                for (i in mask.indices) mask[i] = (mask[i] and -0x1000000) or 0xffffff
                sample.setPixels(mask,0,side,0,0,side,side)
                val rect = Rect(box.left,box.top,box.right,box.bottom)
                val scale = size*.60f/maxOf(rect.width(),rect.height())
                val radius = size*.5f
                val dx = rect.width()*scale*.5f; val dy = rect.height()*scale*.5f
                val output = Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
                val canvas = Canvas(output)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(sample,rect,RectF(radius-dx,radius-dy,radius+dx,radius+dy),paint)
                return output
            }
            return null
        } finally { sample.recycle() }
    }
}
