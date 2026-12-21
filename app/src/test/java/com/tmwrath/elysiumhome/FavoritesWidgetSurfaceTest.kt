package com.tmwrath.elysiumhome

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class FavoritesWidgetSurfaceTest {
    private val source = File("src/main/java/com/tmwrath/elysiumhome/MainActivity.kt").readText()

    @Test fun favoritesFillThePlacedBoundsAndReceiveItemGestures() {
        assertTrue(source.contains("placed.appWidgetId == FAVBAR_WIDGET_ID -> ResponsiveMediaWidgetFrame(this, 74, 72)"))
        assertTrue(source.contains("allowChildInteraction = initial.appWidgetId == SIMPLE_MEDIA_WIDGET_ID || initial.appWidgetId == FAVBAR_WIDGET_ID"))
        val item = source.substringAfter("private fun favoritesBarItemView(").substringBefore("private fun finishFavoritesBarItemMove(")
        for (action in listOf("launchApp(app)", "cancelWidgetContainerHold(this)", "showAppLongPressMenu", "finishFavoritesBarItemMove")) assertTrue(item.contains(action))
    }

    @Test fun shortWideAndFoldedBarsNeverLetterbox() {
        for ((w,h) in listOf(350 to 96, 720 to 96, 673 to 48, 192 to 80)) {
            val b = WidgetResponsiveSizingPolicy.fillBounds(w,h,74,72)
            assertEquals(w.toFloat(), b.width * b.scale, 0.51f)
            assertEquals(h.toFloat(), b.height * b.scale, 0.51f)
            if (h >= 72) assertEquals(1f,b.scale,0f)
        }
    }
}
