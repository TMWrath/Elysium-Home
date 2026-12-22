package com.tmwrath.tmw

import android.content.res.Resources
import android.graphics.*
import android.os.Build

/** Same signed-distance field for the card, editor and live surface. */
internal class BeastLava(private val resources: Resources) {
    companion object {
        const val COLOR = -58322 // #ff1c2e
        const val ID = "beast_lava"
    }
    private val still by lazy { BitmapFactory.decodeResource(resources,R.drawable.beast_lava_preview) }
    private val gpu by lazy { if (Build.VERSION.SDK_INT >= 33) Gpu(resources) else null }
    fun draw(c: Canvas, x:Int,y:Int,w:Int,h:Int, time:Float, color:Int) {
        if(w<1 || h<1) return
        if (Build.VERSION.SDK_INT >= 33 && c.isHardwareAccelerated) {
            val checkpoint = c.save()
            c.translate(x.toFloat(),y.toFloat())
            gpu!!.draw(c,w,h,time,color)
            c.restoreToCount(checkpoint)
        } else c.drawBitmap(still,null,Rect(x,y,x+w,y+h),null)
    }
    @android.annotation.TargetApi(33)
    private class Gpu(resources: Resources) {
        private val motion = WaxMotion(java.util.Random())
        private val names = Array(7) { "wax$it" }
        private val shader = RuntimeShader(resources.openRawResource(R.raw.beast_lava).bufferedReader().use { it.readText() })
        private val paint = Paint().apply { shader = this@Gpu.shader }
        init {
            val map = BitmapFactory.decodeResource(resources,R.drawable.beast_distance)
            val mask = BitmapShader(map,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
            mask.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            shader.setInputShader("emblem",mask)
        }
        fun draw(canvas: Canvas,w:Int,h:Int,t:Float,color:Int) {
            shader.setFloatUniform("sizePx",w.toFloat(),h.toFloat())
            val unit = minOf(w,h).toFloat()
            motion.advance(t%60f,w*.5f/unit,h*.5f/unit)
            for (i in names.indices) shader.setFloatUniform(names[i],motion.blobs[i])
            shader.setFloatUniform("visit",motion.chosen.toFloat(),motion.blend,motion.sweep)
            shader.setFloatUniform("seconds",t%60f)
            shader.setFloatUniform("tint",Color.red(color)/255f,Color.green(color)/255f,Color.blue(color)/255f)
            canvas.drawRect(0f,0f,w.toFloat(),h.toFloat(),paint)
        }
    }
}