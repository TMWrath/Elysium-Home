package com.tmwrath.elysiumhome

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import kotlin.math.abs

/** The source stays in layout. Both the floating copy and destination live above clipping parents. */
internal class FloatingItemDrag(private val source: View, private val color: Int,
    private val snap: (Float, Float) -> Point) : View.OnAttachStateChangeListener {
    private val root = source.rootView as ViewGroup
    private val d = source.resources.displayMetrics.density
    private val ghost = ImageView(source.context)
    private val marker = View(source.context)
    private val pos = IntArray(2); private val origin = IntArray(2); private val rootPos = IntArray(2)
    private val oldAlpha = source.alpha
    private var active = true
    private var dx = 0f; private var dy = 0f
    private var fingerX = 0f
    private val scroller = generateSequence(source.parent) { it.parent }.filterIsInstance<HorizontalScrollView>().firstOrNull()
    private val scrollFrame = object : Runnable { override fun run() {
        val sv = scroller ?: return
        if (!active) return
        sv.getLocationOnScreen(pos)
        val local = fingerX - pos[0]; val edge = 32*d
        val step = when { local < edge -> -((edge-local)/edge).coerceIn(0f,1f); local > sv.width-edge -> ((local-sv.width+edge)/edge).coerceIn(0f,1f); else -> 0f }
        if (step != 0f) { sv.scrollBy((step * 12*d).toInt(),0); place() }
        sv.postOnAnimation(this)
    } }
    init {
        source.getLocationOnScreen(origin); root.getLocationOnScreen(rootPos)
        fingerX = origin[0]+source.width/2f
        val bitmap = Bitmap.createBitmap(source.width.coerceAtLeast(1),source.height.coerceAtLeast(1),Bitmap.Config.ARGB_8888)
        source.draw(Canvas(bitmap)); ghost.setImageBitmap(bitmap); ghost.scaleType=ImageView.ScaleType.FIT_XY
        marker.background=GradientDrawable().apply { cornerRadius=12*d; setColor((this@FloatingItemDrag.color and 0xffffff) or 0x24000000); setStroke((2*d).toInt(),this@FloatingItemDrag.color) }
        for (v in listOf(marker,ghost)) { root.overlay.add(v); v.layout(0,0,source.width,source.height) }
        source.alpha=.18f; source.parent?.requestDisallowInterceptTouchEvent(true); source.addOnAttachStateChangeListener(this)
        place(); ghost.animate().scaleX(1.09f).scaleY(1.09f).setDuration(90).start(); scroller?.postOnAnimation(scrollFrame)
    }
    fun move(x: Float,y: Float,rawX: Float) { if(active){ dx=x;dy=y;fingerX=rawX;place() } }
    private fun place():Point {
        source.getLocationOnScreen(pos); root.getLocationOnScreen(rootPos)
        ghost.x=origin[0]-rootPos[0]+dx; ghost.y=origin[1]-rootPos[1]+dy
        val target=snap(origin[0]-pos[0]+dx,origin[1]-pos[1]+dy)
        marker.x=(pos[0]-rootPos[0]+target.x).toFloat(); marker.y=(pos[1]-rootPos[1]+target.y).toFloat(); return target
    }
    fun end(commit:Boolean, done:(Point)->Unit) {
        if(!active)return
        val target=place(); active=false; scroller?.removeCallbacks(scrollFrame)
        source.parent?.requestDisallowInterceptTouchEvent(false)
        if(!commit){ clean(); done(Point()); return }
        // Drop is an input event, not an animation completion. Detaching the old row must not discard it.
        source.removeOnAttachStateChangeListener(this); source.alpha=oldAlpha
        ghost.animate().x(marker.x).y(marker.y).scaleX(1f).scaleY(1f).setDuration(105).withEndAction { root.overlay.remove(ghost);root.overlay.remove(marker) }.start()
        android.os.Handler(android.os.Looper.getMainLooper()).post { done(target) }
    }
    private fun clean(){ active=false; scroller?.removeCallbacks(scrollFrame); source.removeOnAttachStateChangeListener(this); ghost.animate().cancel(); root.overlay.remove(ghost);root.overlay.remove(marker);source.alpha=oldAlpha }
    override fun onViewDetachedFromWindow(v:View){clean()}; override fun onViewAttachedToWindow(v:View){}
    companion object {
        fun row(view:View,color:Int,include:(View)->Boolean):FloatingItemDrag {
            val row=view.parent as ViewGroup
            return FloatingItemDrag(view,color){ dx,_ -> val x=view.left+view.width/2f+dx
                val dest=(0 until row.childCount).map(row::getChildAt).filter(include).minByOrNull { abs(it.left+it.width/2f-x) } ?: view
                Point(dest.left-view.left,dest.top-view.top) }
        }
    }
}
