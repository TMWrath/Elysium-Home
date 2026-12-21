package com.tmwrath.elysiumhome

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NormalModeHomeItemRebuildSourceTest {
    @Test
    fun normalHomeDefersItsOnlyInitialItemRebuildUntilTheLayerHasRealDimensions() {
        val source = File("src/main/java/com/tmwrath/elysiumhome/MainActivity.kt").readText()
        val buildHomeUi = source.substringAfter("private fun buildHomeUi() {")
            .substringBefore("// ── Simple launcher mode")

        val rebuildCalls = Regex("rebuildHomeItemLayer\\(\\)").findAll(buildHomeUi).count()

        assertTrue(
            "Normal Home must retain the post-layout item rebuild",
            buildHomeUi.contains("homeItemLayer.post { rebuildHomeItemLayer() }")
        )
        assertEquals(
            "Normal Home must not synchronously rebuild the icon layer before layout and then rebuild it again",
            1,
            rebuildCalls
        )
    }
}
