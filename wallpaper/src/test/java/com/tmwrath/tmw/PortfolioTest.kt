package com.tmwrath.tmw

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PortfolioTest {
    @Test fun showcaseIsLimitedToSelectedGitHubProjects() {
        assertEquals(listOf("Elysium Home", "EvoKB", "Spire"), githubProjects.map { it.first })
    }

    @Test fun launcherAndSystemSettingsAreSeparate() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val launcher = manifest.substringBefore("android.intent.category.LAUNCHER").substringAfterLast("<activity ")
        assertTrue(launcher.contains(".HomeActivity"))
        assertTrue(File("src/main/res/xml/elysium_wallpaper.xml").readText().contains("com.tmwrath.tmw.WallpaperSettingsActivity"))
    }
    @Test fun menuDestinationsMatchRegisteredScreens() {
        assertEquals(listOf("Home", "Projects", "Wallpapers", "App updates"), Section.values().map { it.label })
        val manifest = File("src/main/AndroidManifest.xml").readText()
        Section.values().forEach { assertTrue(manifest.contains("." + it.screen.simpleName + "\"")) }
        assertEquals(4, Section.values().map { it.screen }.distinct().size)
    }
}
