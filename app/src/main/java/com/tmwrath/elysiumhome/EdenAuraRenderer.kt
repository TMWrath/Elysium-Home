package com.tmwrath.elysiumhome

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RenderNode
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RenderEffect

import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/** WallpaperService adapter around edenAudio's exact EdenAura shader, palette and fallback geometry. */
class EdenAuraRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var shader: RuntimeShader? = null
    private var renderNode: RenderNode? = null

    fun recycle() = Unit

    fun render(canvas: Canvas, left: Int, top: Int, width: Int, height: Int, timeSeconds: Float, density: Float, accent: Int) {
        if (width <= 0 || height <= 0) return
        val palette = EdenAuraThemePalette.fromAccent(accent)
        if (Build.VERSION.SDK_INT >= 33 && renderShader(canvas, left, top, width, height, timeSeconds, density, palette)) return
        renderWisps(canvas, left, top, width, height, timeSeconds, palette)
    }

    @RequiresApi(33)
    private fun renderShader(canvas: Canvas, left: Int, top: Int, width: Int, height: Int, time: Float, density: Float, palette: EdenAuraPalette): Boolean {
        if (Build.VERSION.SDK_INT < 33 || !canvas.isHardwareAccelerated) return false
        val raster = EdenAuraRasterPolicy.sizeFor(width, height)
        val active = shader ?: runCatching { RuntimeShader(EdenAuraContract.AGSL) }.getOrNull()?.also { shader = it } ?: return false
        active.setFloatUniform("uSize", raster.width.toFloat(), raster.height.toFloat()); active.setFloatUniform("uTime", time)
        setColor(active, "uBase", palette.base); setColor(active, "uC0", palette.c0)
        setColor(active, "uC1", palette.c1); setColor(active, "uC2", palette.c2)
        setColor(active, "uC3", palette.c3); setColor(active, "uAccent", palette.accent)
        val node = renderNode ?: RenderNode("EdenAura").also { renderNode = it }
        node.setPosition(0, 0, raster.width, raster.height)
        // edenAudio applies Modifier.blur(16.dp) after its 1/3-resolution layer is scaled.
        // RenderNode's effect is evaluated in low-resolution coordinates, so scale the radius too.
        val lowResBlur = EdenAuraContract.BLUR_RADIUS_DP * density * EdenAuraContract.RESOLUTION_FRACTION
        node.setRenderEffect(RenderEffect.createBlurEffect(lowResBlur, lowResBlur, Shader.TileMode.CLAMP))
        val recording = node.beginRecording(raster.width, raster.height)
        paint.shader = active
        recording.drawRect(0f, 0f, raster.width.toFloat(), raster.height.toFloat(), paint)
        paint.shader = null
        node.endRecording()
        canvas.save()
        canvas.translate(left.toFloat(), top.toFloat())
        canvas.scale(width.toFloat() / raster.width, height.toFloat() / raster.height)
        canvas.drawRenderNode(node)
        canvas.restore()
        return true
    }

    @RequiresApi(33)
    private fun setColor(shader: RuntimeShader, name: String, color: Int) = shader.setFloatUniform(
        name, Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f, Color.alpha(color) / 255f
    )

    private fun renderWisps(canvas: Canvas, left: Int, top: Int, width: Int, height: Int, seconds: Float, palette: EdenAuraPalette) {
        paint.shader = null; paint.color = palette.base
        canvas.drawRect(left.toFloat(), top.toFloat(), (left + width).toFloat(), (top + height).toFloat(), paint)
        val span = min(width, height).toFloat(); val colors = intArrayOf(palette.c0, palette.c1, palette.c2, palette.c3)
        cloud(canvas, left + width * .42f, top + height * .22f, span * .95f, colors[0], .32f)
        cloud(canvas, left + width * .58f, top + height * .80f, span, colors[1], .32f)
        cloud(canvas, left + width * .28f, top + height * .56f, span * .62f, colors[2], .22f)
        cloud(canvas, left + width * .76f, top + height * .44f, span * .58f, colors[3], .20f)
        val t = (seconds / 38f) % 1f; val s = (seconds / 14f) % 1f; val twoPi = 6.2831855f
        repeat(26) { i ->
            val speed = .18f + hash(i * 3 + 2) * .40f; val phase = hash(i * 5 + 3) * twoPi
            val cx = left + width * (hash(i * 2 + 1) + .09f * cos(t * twoPi * speed + phase))
            val cy = top + height * (hash(i * 2 + 7) + .09f * sin(t * twoPi * speed * .8f + phase))
            val selected = colors[(hash(i * 29 + 11) * 4f).toInt().coerceIn(0, 3)]
            val color = if (hash(i * 7 + 4) > .84f) palette.accent else selected
            val alpha = .08f + .20f * hash(i * 11 + 5); val radius = span * (.14f + .26f * hash(i * 13 + 6))
            val matrix = Matrix().apply {
                postScale(1.4f + hash(i * 19 + 9) * 1.4f, .42f + hash(i * 23 + 10) * .30f, cx, cy)
                postRotate(hash(i * 17 + 8) * 360f + 26f * sin(s * twoPi + i), cx, cy)
            }
            paint.shader = RadialGradient(cx, cy, radius, alpha(color, alpha), Color.TRANSPARENT, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
            canvas.drawCircle(cx, cy, radius, paint)
        }
        paint.shader = null
    }

    private fun cloud(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int, opacity: Float) {
        paint.shader = RadialGradient(x, y, radius, alpha(color, opacity), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, radius, paint)
    }
    private fun alpha(color: Int, opacity: Float) = Color.argb((opacity * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))
    private fun hash(n: Int): Float { val x = sin(n * 12.9898f) * 43758.547f; return x - floor(x) }
}
