package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVisibilityPolicyTest {
    @Test fun `hidden component is excluded from drawer entries`() {
        val hidden = setOf("com.example/.HiddenActivity")

        assertFalse(AppVisibilityPolicy.isVisible("com.example/.HiddenActivity", hidden))
        assertTrue(AppVisibilityPolicy.isVisible("com.example/.VisibleActivity", hidden))
    }

    @Test fun `legacy hidden package key hides every launcher activity in that package`() {
        val hidden = setOf("com.example")

        assertFalse(AppVisibilityPolicy.isVisible("com.example/.MainActivity", hidden))
        assertFalse(AppVisibilityPolicy.isVisible("com.example/.AlternateActivity", hidden))
    }

    @Test fun `summary distinguishes empty single and multiple selections`() {
        assertEquals("No apps hidden", AppVisibilityPolicy.summary(0))
        assertEquals("1 app hidden", AppVisibilityPolicy.summary(1))
        assertEquals("3 apps hidden", AppVisibilityPolicy.summary(3))
    }

    private data class PickerApp(val label: String, val componentKey: String)

    private fun partition(apps: List<PickerApp>, hidden: Set<String>) =
        AppVisibilityPolicy.partitionForPicker(apps, hidden, { it.componentKey }, { it.label })

    @Test fun `picker projection lists hidden apps first then visible apps with no duplicates`() {
        val apps = listOf(
            PickerApp("Zebra", "com.zebra/.Main"),
            PickerApp("apple", "com.apple/.Main"),
            PickerApp("Mango", "com.mango/.Main"),
            PickerApp("berry", "com.berry/.Main"),
        )
        val hidden = setOf("com.mango/.Main", "com.zebra")

        val (hiddenApps, visibleApps) = partition(apps, hidden)

        assertEquals(listOf("Mango", "Zebra"), hiddenApps.map { it.label })
        assertEquals(listOf("apple", "berry"), visibleApps.map { it.label })
        assertTrue(hiddenApps.intersect(visibleApps.toSet()).isEmpty())
        assertEquals(apps.size, hiddenApps.size + visibleApps.size)
    }

    @Test fun `picker projection ordering is deterministic for equal labels`() {
        val apps = listOf(
            PickerApp("Dual", "com.b/.Main"),
            PickerApp("dual", "com.a/.Main"),
        )

        val (_, visibleApps) = partition(apps, emptySet())

        assertEquals(listOf("com.a/.Main", "com.b/.Main"), visibleApps.map { it.componentKey })
    }
}
