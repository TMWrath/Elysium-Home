package com.tmwrath.elysiumhome

import android.graphics.Point
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.PopupWindow
import kotlin.math.hypot

/** A menu opened during a held pointer must not take the gesture away from its source window. */
internal class HeldMenu {
    private var capturing=false
    private var current: PopupWindow?=null
    fun open(show:()->Unit):PopupWindow? { current=null; capturing=true; try { show() } finally { capturing=false }; return current.also { current=null } }
    fun configure(popup:PopupWindow) { if(capturing){ current=popup; popup.isFocusable=false; popup.isOutsideTouchable=true } }
}
internal fun installHeldItem(view:View, onDown:()->Unit={}, menu:()->PopupWindow?,
    begin:()->FloatingItemDrag?, drop:(Point)->Unit, cancelled:()->Unit={}) {
    val slop=ViewConfiguration.get(view.context).scaledTouchSlop
    var x=0f; var y=0f; var held=false; var pressed=false; var tap=false
    var popup:PopupWindow?=null; var drag:FloatingItemDrag?=null
    val hold=Runnable { if(pressed && tap && view.isAttachedToWindow){ held=true; tap=false
        view.parent?.requestDisallowInterceptTouchEvent(true); popup=menu() } }
    view.setOnLongClickListener { menu()?.let { it.isFocusable=true; it.update() }; true }
    view.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener{
        override fun onViewAttachedToWindow(v:View){}; override fun onViewDetachedFromWindow(v:View){v.removeCallbacks(hold);pressed=false;popup?.dismiss();popup=null;drag?.end(false){};drag=null}
    })
    view.setOnTouchListener { v,e ->
        val dx=e.rawX-x; val dy=e.rawY-y
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{onDown();pressed=true;tap=true;held=false;x=e.rawX;y=e.rawY;v.postDelayed(hold,ViewConfiguration.getLongPressTimeout().toLong())}
            MotionEvent.ACTION_MOVE->{if(hypot(dx,dy)>slop){ tap=false;v.removeCallbacks(hold)
                if(held && drag==null && popup?.isShowing==true){ val next=begin(); if(next!=null){popup?.dismiss();popup=null;drag=next} } };drag?.move(dx,dy,e.rawX)}
            MotionEvent.ACTION_UP->{v.removeCallbacks(hold);pressed=false;val active=drag;drag=null
                if(active!=null){active.move(dx,dy,e.rawX);active.end(true,drop)} else if(held){popup?.let { it.isFocusable=true;it.update() }} else if(tap) v.performClick()
                v.parent?.requestDisallowInterceptTouchEvent(false);held=false;tap=false}
            MotionEvent.ACTION_CANCEL->{v.removeCallbacks(hold);pressed=false;tap=false;held=false;popup?.dismiss();popup=null;drag?.end(false){};drag=null;cancelled();v.parent?.requestDisallowInterceptTouchEvent(false)}
        };true
    }
}
