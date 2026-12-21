package com.tmwrath.elysiumhome

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class LegacyApiInsetsCompatibilityTest {
    @Test
    fun `launcher startup does not reference API 30 platform inset types`() {
        val source = File("src/main/java/com/tmwrath/elysiumhome/MainActivity.kt").readText()

        assertFalse(
            "Direct WindowInsets.Type calls crash on Android 7 through 10 before the compatibility layer can run",
            source.contains("android.view.WindowInsets.Type."),
        )
    }
}