package com.tmwrath.elysiumhome

import android.content.Context
import android.view.View
import android.view.ViewGroup
import kotlin.math.roundToInt

/** Keeps a fixed-design internal widget wholly visible while its workspace bounds change. */
class ResponsiveInternalWidgetFrame(
    context: Context,
    private val designWidthPx: Int,
    private val designHeightPx: Int
) : ViewGroup(context) {

    init {
        clipChildren = false
        clipToPadding = false
    }

    fun setContent(view: View) {
        removeAllViews()
        addView(view, LayoutParams(designWidthPx, designHeightPx))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        if (childCount > 0) {
            getChildAt(0).measure(
                MeasureSpec.makeMeasureSpec(designWidthPx, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(designHeightPx, MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (childCount == 0) return
        val child = getChildAt(0)
        val scale = WidgetResponsiveSizingPolicy.uniformScale(
            availableWidthPx = right - left,
            availableHeightPx = bottom - top,
            designWidthPx = designWidthPx,
            designHeightPx = designHeightPx
        )
        child.scaleX = scale
        child.scaleY = scale
        child.pivotX = designWidthPx / 2f
        child.pivotY = designHeightPx / 2f
        val childLeft = ((right - left - designWidthPx) / 2f).roundToInt()
        val childTop = ((bottom - top - designHeightPx) / 2f).roundToInt()
        child.layout(childLeft, childTop, childLeft + designWidthPx, childTop + designHeightPx)
    }
}
