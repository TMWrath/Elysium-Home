package com.tmwrath.elysiumhome

/**
 * Owns one delayed main-thread task. Replacing the owned task always removes the previous one
 * first, so a runnable that is still queued can never be orphaned by a field overwrite — the
 * exact failure mode when Simple home is rebuilt while a delayed task is still pending.
 */
class RunnableSlot(private val remove: (Runnable) -> Unit) {
    /** The task currently owned by this slot, or null. */
    var current: Runnable? = null
        private set

    /** Removes the previously owned task (if any) and takes ownership of [next]. */
    fun replace(next: Runnable): Runnable {
        current?.let(remove)
        current = next
        return next
    }

    /** Removes the owned task, if any. Safe to call repeatedly. */
    fun clear() {
        current?.let(remove)
        current = null
    }
}
