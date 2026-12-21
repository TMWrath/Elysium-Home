package com.tmwrath.elysiumhome

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import kotlin.math.min

/**
 * Composes the dynamic Elysium fallback icon at runtime for any app with no supplied Elysium icon.
 *
 * Locked layer order (tools/icon_forge/LAYER_METHOD_LOCK.md):
 *   1. `elysium_fallback_matte_tile` — the fixed base tile, byte-identical to the locked
 *      `layers/new_6pack/base/matte_tile_rgba.png`, drawn unchanged;
 *   2. `elysium_fallback_paint` — the fixed locked paint shape, recolored to the app's accent
 *      ([ElysiumFallbackPalette]) and clipped to the tile's own alpha so it can never spill past
 *      the rounded corners;
 *   3. the real app mark: white Android 13+ monochrome glyph when supplied, otherwise
 *      its adaptive foreground or legacy icon, alpha-cropped and normalized into the tile.
 *
 * Nothing here is ever written out as a per-app asset: every icon is composed on a cache miss and
 * stored by [IconForgeCache] under an [ElysiumFallbackIconSpec] key. The two layer bitmaps are the
 * only long-lived state, held once per process by [Layers].
 *
 * Drawable safety follows [IconForgeRenderer]'s convention: the source icon is cloned before any
 * bounds are set, so callers may hand in the live shared [MainActivity.AppEntry] icon from
 * `loadApps()`'s worker thread or the main-thread Theme preview. Any failure returns null and the
 * caller falls back to the stock icon.
 */
object ElysiumFallbackIconRenderer {
    /**
     * Where the tile sits inside the icon's square box, as fractions of the box. Measured from the
     * shipped `bipack_*` composites (a 915×922 tile at (54,51) in a 1024² canvas) so a dynamically
     * composed icon and a supplied Elysium icon are the same size on the same row.
     */
    private const val TILE_INSET_LEFT = 54f / 1024f
    private const val TILE_INSET_RIGHT = 55f / 1024f
    private const val TILE_INSET_TOP = 51f / 1024f
    private const val TILE_INSET_BOTTOM = 51f / 1024f

    // The letter is sized by its real inked bounds, not by font metrics, so "I" and "W" read as the
    // same weight on the tile instead of one filling it and the other floating in it.
    private const val LETTER_HEIGHT_FRACTION = 0.42f
    private const val LETTER_MAX_WIDTH_FRACTION = 0.56f
    private const val LETTER_PROBE_FRACTION = 0.5f

    /** Square sample of the source icon the accent is read from — color, not detail, so 32² is plenty. */
    private const val COLOR_SAMPLE_SIZE = 32

    /**
     * Composes one fallback icon at [sizePx], or null if the layer assets can't be decoded or the
     * canvas work fails. [source] is optional: with no readable source icon the accent falls back
     * to the deterministic package-derived color rather than the icon failing to render.
     */
    fun render(
        resources: Resources,
        source: Drawable?,
        displayName: String,
        packageName: String,
        sizePx: Int
    ): Bitmap? {
        if (sizePx <= 0) return null
        val layers = Layers.get(resources) ?: return null
        return runCatching {
            val accent = ElysiumFallbackPalette.accentFor(sampleSourcePixels(source, resources), packageName)
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val tile = RectF(
                sizePx * TILE_INSET_LEFT,
                sizePx * TILE_INSET_TOP,
                sizePx * (1f - TILE_INSET_RIGHT),
                sizePx * (1f - TILE_INSET_BOTTOM)
            )

            canvas.drawBitmap(layers.tile, null, tile, Paint(Paint.FILTER_BITMAP_FLAG))

            // The paint layer is authored at the tile's exact aspect ratio, so it maps onto the
            // same rect with its designed placement intact. SRC_IN recolors it to the accent
            // (keeping its soft alpha), SRC_ATOP then keeps only what lands on the tile itself —
            // clipping to the tile's real alpha, corners and all, without a second offscreen layer.
            canvas.drawBitmap(layers.paint, null, tile, Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            })

            if (!AppIconMarkRenderer.draw(canvas, source, resources, tile)) {
                bitmap.recycle()
                return@runCatching null // Let the caller retain the real stock icon.
            }
            bitmap
        }.getOrNull()
    }

    /**
     * An ARGB sample of the app's own icon, used purely to read a color from. Returns null when the
     * source can't be cloned or drawn (no constantState, hardware bitmap, etc.) — the caller then
     * uses the deterministic package accent.
     */
    private fun sampleSourcePixels(source: Drawable?, resources: Resources): IntArray? {
        val clone = source?.constantState?.newDrawable(resources)?.mutate() ?: return null
        return runCatching {
            val bitmap = Bitmap.createBitmap(COLOR_SAMPLE_SIZE, COLOR_SAMPLE_SIZE, Bitmap.Config.ARGB_8888)
            clone.setBounds(0, 0, COLOR_SAMPLE_SIZE, COLOR_SAMPLE_SIZE)
            clone.draw(Canvas(bitmap))
            val pixels = IntArray(COLOR_SAMPLE_SIZE * COLOR_SAMPLE_SIZE)
            bitmap.getPixels(pixels, 0, COLOR_SAMPLE_SIZE, 0, 0, COLOR_SAMPLE_SIZE, COLOR_SAMPLE_SIZE)
            bitmap.recycle()
            pixels
        }.getOrNull()
    }

    /**
     * The two locked layer bitmaps, decoded once per process and shared by every composed icon —
     * re-decoding a 1651² PNG per app would be the whole cost of the feature on Pi-class hardware.
     *
     * Downsampled to [WORKING_MIN_PX] because icons render at 64–192px: at full size the pair would
     * hold ~15MB of heap for detail no icon can show. Holds only Bitmaps — no Context, Resources,
     * or Activity reference — so this outliving the Activity (which is recreated on every rotation)
     * leaks nothing.
     */
    private object Layers {
        private const val WORKING_MIN_PX = 384

        class Decoded(val tile: Bitmap, val paint: Bitmap)

        private var decoded: Decoded? = null
        private var failed = false

        @Synchronized
        fun get(resources: Resources): Decoded? {
            decoded?.let { return it }
            if (failed) return null
            val tile = decode(resources, R.drawable.elysium_fallback_matte_tile)
            val paint = decode(resources, R.drawable.elysium_fallback_paint)
            if (tile == null || paint == null) {
                // One missing layer means the composition can't be honored; stop retrying per icon.
                tile?.recycle()
                paint?.recycle()
                failed = true
                return null
            }
            return Decoded(tile, paint).also { decoded = it }
        }

        private fun decode(resources: Resources, resId: Int): Bitmap? = runCatching {
            val probe = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(resources, resId, probe)
            val smallestSide = min(probe.outWidth, probe.outHeight)
            if (smallestSide <= 0) return@runCatching null
            BitmapFactory.decodeResource(resources, resId, BitmapFactory.Options().apply {
                inSampleSize = sampleSizeFor(smallestSide, WORKING_MIN_PX)
                inPreferredConfig = Bitmap.Config.ARGB_8888
                // nodpi assets carry no density intent; keep the decode independent of the device.
                inScaled = false
            })
        }.getOrNull()

        /** Largest power-of-two subsample that still leaves at least [target] pixels on the short side. */
        private fun sampleSizeFor(smallestSide: Int, target: Int): Int {
            var sample = 1
            while (smallestSide / (sample * 2) >= target) sample *= 2
            return sample
        }
    }
}
