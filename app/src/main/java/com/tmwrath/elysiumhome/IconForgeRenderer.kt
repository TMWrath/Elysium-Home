package com.tmwrath.elysiumhome

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer
import java.util.zip.CRC32

/**
 * Deterministic Icon Forge rendering — docs/ICON_FORGE_MASTER_PLAN.md Phase 3, Faithful mode.
 *
 * Determinism contract: same source-icon pixels + same [IconForgeRecipe] + same size ⇒
 * pixel-identical output on the same device (software ARGB_8888 canvas, no hardware bitmaps, no
 * entropy). Not byte-identical PNG files across OS/Skia versions — cache lookups never depend on
 * encoded bytes, only on [IconForgeKeys] strings, so pixel-level is the meaningful guarantee.
 *
 * Drawable safety: every entry point clones the source via `constantState.newDrawable().mutate()`
 * (the [MainActivity.resolveMemberIcon] convention) and only ever sets bounds on the clone —
 * callers may hand in the live, shared [MainActivity.AppEntry] icon from any thread. A source
 * without a constantState, or any draw failure (e.g. an unexpected hardware bitmap), returns null
 * and the caller falls back to the stock icon; forging never crashes an icon into blankness.
 */
object IconForgeRenderer {
    private const val FINGERPRINT_SIZE = 64

    /**
     * Cheap content hash of the source artwork (plan §5's `resolvedSourceHash`): the CRC32 of a
     * fixed 64×64 software render. An app update that ships new icon art changes this, which
     * changes the cache key and invalidates only that app's forged derivative.
     */
    fun sourceFingerprint(source: Drawable, resources: Resources): String? {
        val clone = clone(source, resources) ?: return null
        return runCatching {
            val bmp = Bitmap.createBitmap(FINGERPRINT_SIZE, FINGERPRINT_SIZE, Bitmap.Config.ARGB_8888)
            clone.setBounds(0, 0, FINGERPRINT_SIZE, FINGERPRINT_SIZE)
            clone.draw(Canvas(bmp))
            val pixels = IntArray(FINGERPRINT_SIZE * FINGERPRINT_SIZE)
            bmp.getPixels(pixels, 0, FINGERPRINT_SIZE, 0, 0, FINGERPRINT_SIZE, FINGERPRINT_SIZE)
            val bytes = ByteBuffer.allocate(pixels.size * 4)
            bytes.asIntBuffer().put(pixels)
            val crc = CRC32()
            crc.update(bytes.array())
            "%08x".format(crc.value)
        }.getOrNull()
    }

    /**
     * Faithful treatment (plan §4.1): the original artwork survives untouched — no recoloring, no
     * silhouette extraction — sitting on a themed plate clipped to the Elysium rounded shape with a
     * subtle accent frame. Adaptive sources are overscaled past the plate and re-masked by the
     * Elysium shape (edge-to-edge, no device-mask outline inside the frame); legacy sources float
     * inset on the plate.
     */
    fun renderFaithful(source: Drawable, recipe: IconForgeRecipe, sizePx: Int, resources: Resources): Bitmap? {
        val clone = clone(source, resources) ?: return null
        if (sizePx <= 0) return null
        return runCatching {
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val frameWidth = sizePx * recipe.frameWidthFraction
            val half = frameWidth / 2f
            val rect = RectF(half, half, sizePx - half, sizePx - half)
            val radius = sizePx * recipe.cornerRadiusFraction
            val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }

            canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = recipe.backgroundColor
            })

            canvas.save()
            canvas.clipPath(path)
            if (isAdaptiveIcon(clone)) {
                val overhang = sizePx * (recipe.adaptiveOverscale - 1f) / 2f
                clone.setBounds(
                    (-overhang).toInt(), (-overhang).toInt(),
                    (sizePx + overhang).toInt(), (sizePx + overhang).toInt()
                )
            } else {
                val inset = (sizePx * recipe.legacyInsetFraction).toInt()
                clone.setBounds(inset, inset, sizePx - inset, sizePx - inset)
            }
            clone.draw(canvas)
            canvas.restore()

            canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = frameWidth
                color = recipe.frameColor
            })
            bmp
        }.getOrNull()
    }

    private fun clone(source: Drawable, resources: Resources): Drawable? =
        source.constantState?.newDrawable(resources)?.mutate()

    // AdaptiveIconDrawable doesn't exist in the API 24/25 runtime; keep every reference inside a
    // 26-guarded method so class verification on those devices never resolves it.
    private fun isAdaptiveIcon(drawable: Drawable): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isAdaptive26(drawable)

    @RequiresApi(Build.VERSION_CODES.O)
    private fun isAdaptive26(drawable: Drawable): Boolean = drawable is AdaptiveIconDrawable
}
