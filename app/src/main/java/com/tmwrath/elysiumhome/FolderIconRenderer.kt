package com.tmwrath.elysiumhome

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * The pure policy decisions behind folder-icon rendering, extracted from the Android renderer so
 * MainActivity, SidebladeService, and JVM unit tests all share one implementation. No Android
 * dependencies — everything here is a function of the Folder Studio model only.
 */
object FolderIconStylePolicy {

    /** The style a folder actually renders with: the global default when it follows it, else its own override. */
    fun effectiveFolderStyle(
        followDefaultStyle: Boolean,
        style: FolderStyleConfig,
        defaultStyle: FolderStyleConfig
    ): FolderStyleConfig = if (followDefaultStyle) defaultStyle else style

    /**
     * The folder-icon key that actually drives this style's look — both its inner glyph and its outer
     * silhouette. When the icon source is Default the folder has "no icon opinion", so it borrows the
     * global default's icon key rather than its own (stale) stored key, keeping silhouette and glyph in
     * step with whatever Theme's global default folder icon currently is.
     */
    fun effectiveIconKey(style: FolderStyleConfig, defaultStyle: FolderStyleConfig): String =
        if (style.iconSource == FolderIconSource.DEFAULT) defaultStyle.builtInIconKey else style.builtInIconKey
}

object FolderIconMaterializationPolicy {
    fun needsChildIcons(showAppPreviewGrid: Boolean): Boolean = showAppPreviewGrid

    fun needsCustomBitmap(iconSource: FolderIconSource): Boolean =
        iconSource == FolderIconSource.CUSTOM
}

/**
 * The single shared folder-icon renderer, used by MainActivity (home grid, dock, drawer, Folder
 * Studio live preview) and SidebladeService (drawer folder rows) so the surfaces can never visually
 * drift apart. Host-specific state is injected as lambdas: the current theme accent, the global
 * default folder style, and the global default's custom picked image (if any).
 *
 * Rendering a [FolderStyleConfig] means: draw the outer silhouette (derived purely from the
 * effective folder icon — there is no separate shape control), the surface fill honoring the
 * opacity slider, the optional border, then either up to four contained-app icons in a grid (when
 * [FolderStyleConfig.showAppPreviewGrid] is on and the folder isn't empty) or the folder's chosen
 * icon/image — a custom picked image, a built-in Theme glyph, or the global default glyph.
 */
class FolderIconRenderer(
    private val density: Float,
    private val accentColor: () -> Int,
    private val defaultFolderStyle: () -> FolderStyleConfig,
    private val defaultCustomIcon: () -> Bitmap?
) {
    fun dp(value: Int): Int = (value * density).toInt().coerceAtLeast(1)

    /**
     * Draws one of the built-in Theme folder-icon glyphs (square/rounded/circle/dots) — nested
     * squares, rounded squares, concentric circles, or a classic folder silhouette (the "Folder"
     * icon; key "dots" is retained for persistence) — into [rect] in [color] at
     * [alpha]. Shared by [ThemedFolderDrawable] (the global default folder icon) and [FolderIconDrawable]
     * (Folder Studio's Built-in Icon source) so both always draw from the same definitions.
     */
    fun drawFolderGlyph(canvas: Canvas, rect: RectF, key: String, color: Int, alpha: Int) {
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            this.color = color
            this.alpha = alpha
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = Color.argb(170, Color.red(color), Color.green(color), Color.blue(color))
            this.alpha = (alpha * 0.88f).toInt().coerceIn(0, 255)
        }
        val size = rect.width().coerceAtMost(rect.height())
        val cx = rect.centerX()
        val cy = rect.centerY()
        val outer = size * 0.56f
        val inner = outer * 0.52f
        val halfOuter = outer / 2f
        val halfInner = inner / 2f
        when (key) {
            "rounded" -> {
                val rOuter = outer * 0.22f
                val rInner = inner * 0.22f
                canvas.drawRoundRect(cx - halfOuter, cy - halfOuter, cx + halfOuter, cy + halfOuter, rOuter, rOuter, strokePaint)
                canvas.drawRoundRect(cx - halfInner, cy - halfInner, cx + halfInner, cy + halfInner, rInner, rInner, fillPaint)
            }
            "circle" -> {
                canvas.drawCircle(cx, cy, halfOuter, strokePaint)
                canvas.drawCircle(cx, cy, halfInner, fillPaint)
            }
            "dots" -> {
                // Classic "Folder" glyph: a folder body with a raised top-left tab. Drawn as a filled
                // silhouette plus a matching outline so it stays legible at small sizes and reads as a
                // folder — not four app-preview dots. Persistence key is still "dots" for compatibility.
                val w = outer
                val h = outer * 0.80f
                val left = cx - w / 2f
                val right = cx + w / 2f
                val tabTop = cy - h / 2f
                val bottom = cy + h / 2f
                val bodyTop = tabTop + h * 0.22f
                val tabWidth = w * 0.46f
                val slope = w * 0.10f
                val r = w * 0.10f
                val folder = android.graphics.Path().apply {
                    moveTo(left, tabTop + r)
                    quadTo(left, tabTop, left + r, tabTop)              // rounded top-left corner
                    lineTo(left + tabWidth - slope, tabTop)             // across the tab top
                    lineTo(left + tabWidth, bodyTop)                    // diagonal down to the body top
                    lineTo(right - r, bodyTop)                          // across to the top-right
                    quadTo(right, bodyTop, right, bodyTop + r)          // rounded top-right corner
                    lineTo(right, bottom - r)                           // down the right edge
                    quadTo(right, bottom, right - r, bottom)            // rounded bottom-right corner
                    lineTo(left + r, bottom)                            // across the bottom
                    quadTo(left, bottom, left, bottom - r)              // rounded bottom-left corner
                    close()                                            // back up the left edge
                }
                canvas.drawPath(folder, fillPaint)
                canvas.drawPath(folder, strokePaint)
            }
            else -> { // "square"
                canvas.drawRect(cx - halfOuter, cy - halfOuter, cx + halfOuter, cy + halfOuter, strokePaint)
                canvas.drawRect(cx - halfInner, cy - halfInner, cx + halfInner, cy + halfInner, fillPaint)
            }
        }
    }

    /** Folder icon drawn in the current theme accent using [drawFolderGlyph]; [styleKey] selects the glyph. */
    fun themedGlyphDrawable(styleKey: String): Drawable = ThemedFolderDrawable(styleKey)

    /** The full Folder Studio folder icon for [style] with the folder's real child icons and custom image. */
    fun folderDrawable(style: FolderStyleConfig, childIcons: List<Drawable>, customIcon: Bitmap?): Drawable =
        FolderIconDrawable(style, childIcons, customIcon)

    /**
     * Folder icon drawn in the current theme accent using [drawFolderGlyph]. [styleKey] selects the glyph:
     * nested squares, rounded squares, concentric circles, or a classic folder silhouette. Captures the accent at
     * creation; a new instance is made each time the UI rebuilds, so swatch changes are picked up.
     */
    inner class ThemedFolderDrawable(private val styleKey: String) : Drawable() {
        private var drawableAlpha = 255
        private val accent = accentColor()

        override fun draw(canvas: Canvas) {
            drawFolderGlyph(canvas, RectF(bounds), styleKey, accent, drawableAlpha)
        }

        override fun setAlpha(alpha: Int) {
            drawableAlpha = alpha.coerceIn(0, 255)
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            // Unused: nothing in this launcher applies a color filter to a folder icon.
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /**
     * The single shared folder-icon drawable: draws a [FolderStyleConfig] (silhouette, colors,
     * transparency, border), then either up to four contained-app icons in a grid (when
     * [FolderStyleConfig.showAppPreviewGrid] is on and the folder isn't empty) or the folder's
     * chosen icon/image — a custom picked image, a built-in Theme glyph, or the global default glyph.
     */
    inner class FolderIconDrawable(
        private val style: FolderStyleConfig,
        private val childIcons: List<Drawable>,
        private val customIcon: Bitmap?
    ) : Drawable() {
        private var drawableAlpha = 255

        // Outer silhouette is derived purely from the effective folder icon — there is no separate
        // shape control. A folder that inherits the default icon inherits the default silhouette too.
        private fun shapePath(rect: RectF): android.graphics.Path = android.graphics.Path().apply {
            when (FolderStyleConfig.silhouetteForIconKey(FolderIconStylePolicy.effectiveIconKey(style, defaultFolderStyle()))) {
                FolderSilhouette.CIRCLE -> addOval(rect, android.graphics.Path.Direction.CW)
                FolderSilhouette.SOFT_SQUARE -> addRoundRect(rect, dp(6).toFloat(), dp(6).toFloat(), android.graphics.Path.Direction.CW)
                FolderSilhouette.ROUNDED -> addRoundRect(rect, rect.width() * 0.28f, rect.height() * 0.28f, android.graphics.Path.Direction.CW)
            }
        }

        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            if (w <= 0f || h <= 0f) return
            val inset = dp(2).toFloat()
            val rect = RectF(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset)
            val path = shapePath(rect)

            // Transparency is controlled solely by the opacity slider: at 0% this must be a genuine
            // no-fill state (not just an alpha-0 paint), so the surface draw is skipped outright and
            // nothing here can silently reintroduce a fill at any transparencyPercent/drawableAlpha.
            val bgAlpha = ((style.transparencyPercent * 255 / 100).coerceIn(0, 255) * drawableAlpha / 255f).toInt()
            if (bgAlpha > 0) {
                val surfaceColor = style.surfaceColor
                canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(bgAlpha, Color.red(surfaceColor), Color.green(surfaceColor), Color.blue(surfaceColor))
                })
            }

            if (style.borderEnabled) {
                val borderColor = style.borderColor
                val borderWidthPx = dp(style.borderWidthDp).toFloat()
                canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    color = borderColor
                    strokeWidth = borderWidthPx
                })
            }

            if (style.showAppPreviewGrid && childIcons.isNotEmpty()) {
                val pad = minOf(w, h) * 0.14f
                val innerRect = RectF(rect.left + pad, rect.top + pad, rect.right - pad, rect.bottom - pad)
                val gap = dp(1).toFloat()
                val cells = listOf(
                    RectF(innerRect.left, innerRect.top, innerRect.centerX() - gap, innerRect.centerY() - gap),
                    RectF(innerRect.centerX() + gap, innerRect.top, innerRect.right, innerRect.centerY() - gap),
                    RectF(innerRect.left, innerRect.centerY() + gap, innerRect.centerX() - gap, innerRect.bottom),
                    RectF(innerRect.centerX() + gap, innerRect.centerY() + gap, innerRect.right, innerRect.bottom)
                )
                childIcons.take(4).forEachIndexed { i, icon ->
                    val cell = cells[i]
                    icon.setBounds(cell.left.toInt(), cell.top.toInt(), cell.right.toInt(), cell.bottom.toInt())
                    icon.draw(canvas)
                }
                return
            }

            if (style.iconSource == FolderIconSource.CUSTOM && customIcon != null) {
                canvas.save()
                canvas.clipPath(path)
                canvas.drawBitmap(customIcon, null, rect, null)
                canvas.restore()
                return
            }

            // A folder-specific override whose icon source is still "Default" (i.e. this folder has its
            // own shape/colors but no icon opinion) follows whatever Theme's global default folder icon
            // currently is — including a picked default custom image — rather than a stale legacy pref,
            // so it updates immediately alongside the rest of the global default.
            if (style.iconSource == FolderIconSource.DEFAULT) {
                val globalDefault = defaultFolderStyle()
                val globalCustomIcon = if (globalDefault.iconSource == FolderIconSource.CUSTOM) defaultCustomIcon() else null
                if (globalCustomIcon != null) {
                    canvas.save()
                    canvas.clipPath(path)
                    canvas.drawBitmap(globalCustomIcon, null, rect, null)
                    canvas.restore()
                    return
                }
                drawFolderGlyph(canvas, rect, globalDefault.builtInIconKey, style.accentColor ?: accentColor(), drawableAlpha)
                return
            }

            drawFolderGlyph(canvas, rect, style.builtInIconKey, style.accentColor ?: accentColor(), drawableAlpha)
        }

        override fun setAlpha(alpha: Int) {
            drawableAlpha = alpha.coerceIn(0, 255)
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            // Unused: nothing in this launcher applies a color filter to a folder icon.
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
