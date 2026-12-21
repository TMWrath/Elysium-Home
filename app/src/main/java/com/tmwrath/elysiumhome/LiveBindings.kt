package com.tmwrath.elysiumhome

/** Main-thread only. Detached views are never retained; reattachment replays the latest value. */
internal class LiveBindings<T : Any> {
    private var current: T? = null
    private val mounted = linkedSetOf<Binding>()

    inner class Binding(private val paint: (T) -> Unit) {
        fun attach() { if (mounted.add(this)) current?.let(paint) }
        fun detach() { mounted.remove(this) }
        fun update(value: T) { if (this in mounted && current == value) paint(value) }
    }

    fun binding(paint: (T) -> Unit) = Binding(paint)

    fun publish(value: T) {
        if (current == value) return
        current = value
        mounted.toList().forEach { it.update(value) }
    }
}
