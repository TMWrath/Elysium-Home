package com.tmwrath.elysiumhome

import android.content.Context
import android.view.View
import android.view.ViewGroup

/** Full-container media panel; child measurement reflows at every resize, without letterboxing. */
class ResponsiveMediaWidgetFrame(context: Context) : ViewGroup(context) {
    private var contentScale = 1f
    fun setContent(view: View) { addView(view, LayoutParams(-1, -1)) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        val density = resources.displayMetrics.density
        val bounds = WidgetResponsiveSizingPolicy.fillBounds(width, height,
            (280 * density).toInt(), (160 * density).toInt())
        contentScale = bounds.scale
        getChildAt(0)?.measure(MeasureSpec.makeMeasureSpec(bounds.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(bounds.height, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val child = getChildAt(0) ?: return
        child.pivotX = 0f
        child.pivotY = 0f
        child.scaleX = contentScale
        child.scaleY = contentScale
        child.layout(0, 0, child.measuredWidth, child.measuredHeight)
    }
}
