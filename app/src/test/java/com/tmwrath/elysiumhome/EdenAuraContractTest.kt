package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdenAuraContractTest {
    @Test
    fun `EdenAura retains the canonical outer blur`() {
        assertEquals(16f, EdenAuraContract.BLUR_RADIUS_DP)
    }
    @Test
    fun `fallback palette exactly matches edenAudio`() {
        assertEquals(0xFF02070D.toInt(), EdenAuraContract.BASE)
        assertEquals(0xFF051B32.toInt(), EdenAuraContract.C0)
        assertEquals(0xFF0B2F4A.toInt(), EdenAuraContract.C1)
        assertEquals(0xFF071D33.toInt(), EdenAuraContract.C2)
        assertEquals(0xFF0B619A.toInt(), EdenAuraContract.C3)
        assertEquals(0xFF2A9DF4.toInt(), EdenAuraContract.ACCENT)
    }

    @Test
    fun `render contract keeps canonical timing resolution and shader`() {
        assertEquals(1f / 3f, EdenAuraContract.RESOLUTION_FRACTION)
        assertEquals(33L, EdenAuraContract.FRAME_MS)
        assertEquals(8f, EdenAuraContract.STATIC_TIME_SECONDS)
        assertTrue(EdenAuraContract.AGSL.contains("for (int i = 0; i < 6; i++)"))
        assertTrue(EdenAuraContract.AGSL.contains("float2 q ="))
        assertTrue(EdenAuraContract.AGSL.contains("float2 r ="))
        assertTrue(EdenAuraContract.AGSL.contains("uAccent.rgb * core * 0.40"))
    }
}