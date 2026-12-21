package com.tmwrath.elysiumhome

import android.content.res.Resources
import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.RequiresApi

/** Prefer the app-authored themed glyph. Never invent initials or flatten opaque art to a square. */
object AppIconMarkRenderer {
    fun draw(canvas: Canvas, source: Drawable?, resources: Resources, tile: RectF): Boolean {
        val clone = source?.constantState?.newDrawable(resources)?.mutate() ?: return false
        val monochrome = if (Build.VERSION.SDK_INT >= 33) monochrome33(clone) else null
        val mark = monochrome ?: if (Build.VERSION.SDK_INT >= 26) foreground26(clone) ?: clone else clone
        val sample = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        try {
            mark.setBounds(0, 0, sample.width, sample.height)
            mark.draw(Canvas(sample))
            val pixels = IntArray(sample.width * sample.height)
            sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
            val ink = IconMarkGeometry.inkBounds(pixels, sample.width, sample.height) ?: return false
            val scale = minOf(tile.width() * 0.60f / (ink.right - ink.left),
                tile.height() * 0.60f / (ink.bottom - ink.top))
            val w = (ink.right - ink.left) * scale
            val h = (ink.bottom - ink.top) * scale
            val dest = RectF(tile.centerX() - w / 2f, tile.centerY() - h / 2f,
                tile.centerX() + w / 2f, tile.centerY() + h / 2f)
            val checkpoint = canvas.save()
            try {
                val mask = Path().apply { addRoundRect(dest, w * 0.18f, h * 0.18f, Path.Direction.CW) }
                canvas.clipPath(mask)
                canvas.drawBitmap(sample, Rect(ink.left, ink.top, ink.right, ink.bottom), dest,
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        if (monochrome != null) colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
                    })
            } finally { canvas.restoreToCount(checkpoint) }
            return true
        } finally { sample.recycle() }
    }

    @RequiresApi(26)
    private fun foreground26(source: Drawable): Drawable? = (source as? AdaptiveIconDrawable)?.foreground

    @RequiresApi(33)
    private fun monochrome33(source: Drawable): Drawable? = (source as? AdaptiveIconDrawable)?.monochrome
}
