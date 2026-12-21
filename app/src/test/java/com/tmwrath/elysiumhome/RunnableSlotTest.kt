package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class RunnableSlotTest {
    @Test
    fun replaceRemovesPreviouslyOwnedTaskBeforeTakingNewOne() {
        val removed = mutableListOf<Runnable>()
        val slot = RunnableSlot { removed += it }
        val first = Runnable {}
        val second = Runnable {}

        slot.replace(first)
        slot.replace(second)

        assertEquals(listOf(first), removed)
        assertSame(second, slot.current)
    }

    @Test
    fun repeatedRebuildsNeverOrphanAnOlderTask() {
        // Models the Simple-home rebuild bug: the owning field is overwritten on every rebuild,
        // and each previously queued task must still be removed exactly once.
        val removed = mutableListOf<Runnable>()
        val slot = RunnableSlot { removed += it }
        val generations = (1..5).map { Runnable {} }

        generations.forEach { slot.replace(it) }
        slot.clear()

        assertEquals(generations, removed)
        assertNull(slot.current)
    }

    @Test
    fun clearWithoutOwnedTaskIsANoOp() {
        val removed = mutableListOf<Runnable>()
        val slot = RunnableSlot { removed += it }

        slot.clear()
        slot.clear()

        assertEquals(emptyList<Runnable>(), removed)
    }

    @Test
    fun clearRemovesOwnedTaskExactlyOnce() {
        val removed = mutableListOf<Runnable>()
        val slot = RunnableSlot { removed += it }
        val task = Runnable {}

        slot.replace(task)
        slot.clear()
        slot.clear()

        assertEquals(listOf(task), removed)
        assertNull(slot.current)
    }
}
