package com.tmwrath.elysiumhome

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class NormalClockWidgetAutosizeSourceTest {
    @Test
    fun `normal mode clock widget keeps double digit time on one autosized line`() {
        val source = File("src/main/java/com/tmwrath/elysiumhome/MainActivity.kt").readText()
        val start = source.indexOf("private fun simpleClockWidgetView")
        val end = source.indexOf("private fun simpleClockPickerRow", start)
        val widgetSource = source.substring(start, end)

        assertTrue(widgetSource.contains("maxLines = 1"))
        assertTrue(widgetSource.contains("TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration"))
        assertTrue(widgetSource.contains("size.minTimeSp.toInt()"))
        assertTrue(widgetSource.contains("size.timeSp.toInt()"))
    }
}
