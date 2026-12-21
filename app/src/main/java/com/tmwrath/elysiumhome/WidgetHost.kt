package com.tmwrath.elysiumhome

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout

class ElysiumWidgetHost(context: Context) : android.appwidget.AppWidgetHost(context, HOST_ID) {
    private companion object {
        const val HOST_ID = 7719
    }
}

data class PlacedWidget(
    val internalId: String,
    val appWidgetId: Int,
    val col: Int,
    val row: Int,
    val spanCols: Int,
    val spanRows: Int
)

/**
 * Wraps a home-screen widget's host view. While idle, touches pass straight through to the widget
 * (scrolling, buttons, etc. all work normally). A hold-without-moving past [LONG_PRESS_MS] steals the
 * gesture, so holding anywhere on the widget (including its center) and dragging — without lifting your
 * finger — moves it in one continuous motion via [onDragMove]/[onDragEnd].
 */
class WidgetCellContainer(context: Context) : FrameLayout(context) {
    var onLongPress: (() -> Unit)? = null
    var onDragMove: ((dxPx: Float, dyPx: Float) -> Unit)? = null
    var onDragEnd: (() -> Unit)? = null
    var onDragCancel: (() -> Unit)? = null
    var isEditModeActive: (() -> Boolean) = { false }
    var allowChildInteraction: Boolean = false

    private val handler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private val longPressRunnable = Runnable {
        dragging = true
        // Inside a scrollable host (the widget sidebar) the scroller must not steal the drag.
        parent?.requestDisallowInterceptTouchEvent(true)
        onLongPress?.invoke()
    }

    private companion object {
        const val LONG_PRESS_MS = 500L
        val EDITING_CONTROL_DESCRIPTIONS = setOf("Remove widget", "Resize widget")
    }

    /** Children with their own hold gesture (favorites-bar items: long-press menu, reorder drag)
     *  call this on their ACTION_DOWN so the container doesn't also steal the hold as a widget move.
     *  The widget itself stays movable by holding any spot outside those children. */
    fun cancelPendingLongPress() {
        handler.removeCallbacks(longPressRunnable)
    }

    private fun isEditingControlHit(x: Float, y: Float): Boolean =
        (0 until childCount).any { index ->
            val child = getChildAt(index)
            child.contentDescription?.toString() in EDITING_CONTROL_DESCRIPTIONS &&
                x >= child.left && x < child.right && y >= child.top && y < child.bottom
        }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && isEditModeActive() && isEditingControlHit(ev.x, ev.y)) {
            handler.removeCallbacks(longPressRunnable)
            return false
        }
        if (WidgetInteractionPolicy.shouldInterceptHomeWidgetGesture(
                actionIsDown = ev.actionMasked == MotionEvent.ACTION_DOWN,
                childInteractionAllowed = allowChildInteraction
            )
        ) {
            handler.removeCallbacks(longPressRunnable)
            downX = ev.rawX
            downY = ev.rawY
            dragging = false
            handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
            // Own the complete gesture. A short tap is intentionally discarded instead of reaching
            // the AppWidgetHostView; only the delayed long press activates editing and movement.
            return true
        }
        if (allowChildInteraction) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    handler.removeCallbacks(longPressRunnable)
                    downX = ev.rawX
                    downY = ev.rawY
                    dragging = false
                    handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) return true
                    val crossedTouchSlop = kotlin.math.abs(ev.rawX - downX) > touchSlop ||
                        kotlin.math.abs(ev.rawY - downY) > touchSlop
                    if (WidgetInteractionPolicy.shouldBeginDrag(isEditModeActive(), crossedTouchSlop)) {
                        handler.removeCallbacks(longPressRunnable)
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                    if (crossedTouchSlop) handler.removeCallbacks(longPressRunnable)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) return true
                    handler.removeCallbacks(longPressRunnable)
                }
            }
        }
        return dragging
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    onDragMove?.invoke(event.rawX - downX, event.rawY - downY)
                } else {
                    val crossedTouchSlop = kotlin.math.abs(event.rawX - downX) > touchSlop ||
                        kotlin.math.abs(event.rawY - downY) > touchSlop
                    if (WidgetInteractionPolicy.shouldBeginDrag(isEditModeActive(), crossedTouchSlop)) {
                        handler.removeCallbacks(longPressRunnable)
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        onDragMove?.invoke(event.rawX - downX, event.rawY - downY)
                    } else if (crossedTouchSlop) {
                        handler.removeCallbacks(longPressRunnable)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                if (dragging) {
                    dragging = false
                    if(event.actionMasked == MotionEvent.ACTION_CANCEL) onDragCancel?.invoke() else onDragEnd?.invoke()
                }
                // Whether this was a tap, cancelled hold, or completed drag, the container consumes it.
            }
        }
        return true
    }
}
