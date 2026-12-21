package com.tmwrath.elysiumhome.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoCatalogTest {
    @Test fun `catalog is a complete fictional showcase with stable identities`() {
        val catalog = DemoCatalog.current()

        assertEquals(6, catalog.version)
        assertEquals("Eden", catalog.cityName)
        assertTrue(catalog.dockEnabled)
        assertTrue(catalog.sidebladeEnabled)
        assertEquals("System wallpaper", catalog.wallpaper.title)
        assertTrue(catalog.wallpaper.homeUri.isEmpty())
        assertTrue(catalog.wallpaper.lockUri.isNullOrEmpty())
        assertTrue(catalog.apps.size >= 16)
        assertTrue(catalog.folders.size >= 4)
        assertTrue(catalog.homeItems.size >= 6)
        assertTrue(catalog.dockSlots.size >= 5)
        assertTrue(catalog.favoriteKeys.size >= 4)
        assertTrue(catalog.homeWidgets.size >= 2)
        assertTrue(catalog.sidebarWidgets.size >= 2)
        assertEquals(catalog.apps.size, catalog.apps.map { it.id }.distinct().size)
        assertTrue(catalog.apps.all { it.componentName.startsWith("demo.elysium/") })
        assertFalse(catalog.apps.any { it.componentName.contains("com.google") || it.componentName.contains("tmwrath") })
        assertTrue(catalog.apps.map { it.label }.containsAll(listOf(
            "T.M. Wrath", "Elysium Home", "EvoKB", "edenAudio", "Raven Writer", "Sound Boost"
        )))
        assertFalse(catalog.apps.any { it.label.contains("Nexus Point", ignoreCase = true) })
    }

    @Test fun `all showcase references resolve without leaking real application identities`() {
        val catalog = DemoCatalog.current()
        val validKeys = catalog.apps.map { "app:${it.componentName}" }.toSet() +
            catalog.folders.map { "folder:${it.id}" }.toSet()

        assertTrue(catalog.folders.flatMap { it.childKeys }.all(validKeys::contains))
        assertTrue(catalog.homeItems.map { it.key }.all(validKeys::contains))
        assertTrue(catalog.dockSlots.filterNotNull().all(validKeys::contains))
        assertTrue(catalog.favoriteKeys.all(validKeys::contains))
    }

    @Test fun `demo actions distinguish exploration from persistent mutation`() {
        assertEquals(DemoActionPolicy.ALLOW, DemoActionPolicy.forAction(DemoAction.OPEN))
        assertEquals(DemoActionPolicy.ALLOW, DemoActionPolicy.forAction(DemoAction.SEARCH))
        assertEquals(DemoActionPolicy.EXPLAIN_LOCK, DemoActionPolicy.forAction(DemoAction.REMOVE_ITEM))
        assertEquals(DemoActionPolicy.EXPLAIN_LOCK, DemoActionPolicy.forAction(DemoAction.REBIND_WIDGET))
        assertEquals(DemoActionPolicy.EXPLAIN_LOCK, DemoActionPolicy.forAction(DemoAction.RENAME_WORKSPACE))
    }
}
