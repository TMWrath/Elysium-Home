package com.tmwrath.elysiumhome

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class NormalMediaWidgetSourceTest {
    private val source = File("src/main/java/com/tmwrath/elysiumhome/MainActivity.kt").readText()

    @Test
    fun `normal widget picker places and renders the real media controls`() {
        assertTrue(source.contains("private val SIMPLE_MEDIA_WIDGET_ID = -1006"))
        assertTrue(source.contains("list.addView(simpleMediaPickerRow()"))
        assertTrue(source.contains("SIMPLE_MEDIA_WIDGET_ID, 7.coerceAtMost(widgetCols()), 4.coerceAtMost(widgetRows()), \"Media player\""))
        assertTrue(source.contains("private fun placeSimpleMediaWidget()"))
        assertTrue(source.contains("placed.appWidgetId == SIMPLE_MEDIA_WIDGET_ID -> buildSimpleMediaPage()"))
        assertTrue(source.contains("SIMPLE_MEDIA_WIDGET_ID -> buildSimpleMediaPage(preview = true)"))
        // Media now reflows to the container instead of letterboxing a fixed 420x240 design.
        assertTrue(source.contains("placed.appWidgetId == SIMPLE_MEDIA_WIDGET_ID -> ResponsiveMediaWidgetFrame(this).apply { setContent(rawContent) }"))
    }

    @Test
    fun `media widget is limited to one per surface to protect its shared live controller state`() {
        assertTrue(source.contains("existing.any { it.appWidgetId == SIMPLE_MEDIA_WIDGET_ID }"))
        assertTrue(source.contains("Media player is already"))
    }

    @Test
    fun `normal media widget enables child touch interaction in its move wrapper`() {
        assertTrue(source.contains("allowChildInteraction = initial.appWidgetId == SIMPLE_MEDIA_WIDGET_ID"))
    }
}
