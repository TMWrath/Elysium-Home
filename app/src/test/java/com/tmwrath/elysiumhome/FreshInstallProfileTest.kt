package com.tmwrath.elysiumhome

import org.junit.Assert.*
import org.junit.Test

class FreshInstallProfileTest {
    private val capturedJson = java.io.File("src/main/res/raw/fresh_install_profile.json").readText()

    @Test fun `captured starter profile preserves complete launcher layout`() {
        val profile = FreshInstallProfile.decode(capturedJson)
        val state = profile.workspaceState

        assertTrue(profile.globals.isNotEmpty())
        assertEquals("lock_portrait", profile.globals["launcher_rotation_mode"])
        assertEquals(false, profile.globals["immersive_mode"])
        assertEquals(true, state["dock_enabled"])
        assertEquals(8, state["dock_items_per_page"])
        assertTrue((state["folder_ids"] as Set<*>).size >= 15)
        assertTrue((state["widgets_placed"] as String).contains("\"appWidgetId\":-1001"))
        assertNotNull(state["widgets_sidebar_placed"])
    }

    @Test fun `starter profile excludes device history and completed onboarding`() {
        val profile = FreshInstallProfile.decode(capturedJson)

        assertFalse(profile.globals.containsKey("favorites_usage_v1"))
        assertFalse(profile.globals.containsKey("elysium_first_run_intro_complete_v1"))
        assertFalse(profile.globals.keys.any { it.startsWith("wallpaper_apply_base_") })
    }

    @Test fun `starter profile ships Gaming nested inside Entertainment`() {
        val state = FreshInstallProfile.decode(capturedJson).workspaceState
        val folderIds = state["folder_ids"] as Set<*>
        val gamingId = folderIds.single { state["folder_${it}_name"] == "Gaming" }
        val entertainmentId = folderIds.single { state["folder_${it}_name"] == "Entertainment" }

        assertTrue((state["folder_${entertainmentId}_children"] as Set<*>).contains("folder:$gamingId"))
    }
}
