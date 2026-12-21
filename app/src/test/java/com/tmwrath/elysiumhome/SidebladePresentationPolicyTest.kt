package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SidebladePresentationPolicyTest {
    @Test
    fun `simple launcher mode selects simple sideblade presentation`() {
        val presentation = SidebladePresentationPolicy.forLauncherMode("simple")

        assertTrue(presentation.simple)
        assertFalse(presentation.showAppIcons)
        assertFalse(presentation.showAppSubtitles)
        assertTrue(presentation.showFavoriteLabels)
    }

    @Test
    fun `normal and unknown launcher modes select normal sideblade presentation`() {
        listOf("normal", "", null, "future-mode").forEach { mode ->
            val presentation = SidebladePresentationPolicy.forLauncherMode(mode)

            assertFalse(presentation.simple)
            assertTrue(presentation.showAppIcons)
            assertTrue(presentation.showAppSubtitles)
            assertFalse(presentation.showFavoriteLabels)
        }
    }

    @Test
    fun `simple app menu includes app info before uninstall action`() {
        assertEquals(
            listOf(SimpleAppAction.ADD_TO_FOLDER, SimpleAppAction.TOGGLE_FAVORITE, SimpleAppAction.APP_INFO, SimpleAppAction.UNINSTALL),
            SimpleAppActionPolicy.actions(systemApp = false),
        )
        assertEquals(
            listOf(SimpleAppAction.ADD_TO_FOLDER, SimpleAppAction.TOGGLE_FAVORITE, SimpleAppAction.APP_INFO, SimpleAppAction.DISABLE),
            SimpleAppActionPolicy.actions(systemApp = true),
        )
    }
}
