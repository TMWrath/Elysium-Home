package com.tmwrath.elysiumhome

import org.junit.Assert.*
import org.junit.Test

class LiveBindingsTest {
    @Test fun accentSurfaceAndReattachmentAreIndependent() {
        val palette = LiveBindings<Pair<Int,Int>>()
        val paints = mutableListOf<Pair<Int,Int>>()
        val control = palette.binding { paints.add(it) }
        palette.publish(1 to 2)
        control.attach()
        palette.publish(1 to 2)
        palette.publish(3 to 2)
        palette.publish(3 to 4)
        control.detach()
        palette.publish(5 to 6)
        control.attach()
        assertEquals(listOf(1 to 2,3 to 2,3 to 4,5 to 6), paints)
    }

    @Test fun allPlayersRepaintWithoutATrackChange() {
        val colors = LiveBindings<Int>()
        var home = 0
        var sidebar = 0
        val a = colors.binding { home = it }
        val b = colors.binding { sidebar = it }
        a.attach(); b.attach(); colors.publish(7); colors.publish(8)
        assertEquals(8, home); assertEquals(8, sidebar)
        a.detach(); colors.publish(9)
        assertEquals(8, home); assertEquals(9, sidebar)
    }
}
