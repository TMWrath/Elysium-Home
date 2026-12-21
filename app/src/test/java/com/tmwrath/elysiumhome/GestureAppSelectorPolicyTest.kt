package com.tmwrath.elysiumhome

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureAppSelectorPolicyTest {
    @Test
    fun gestureActionPageKeepsInstalledAppsHiddenUntilChooseAppIsPressed() {
        assertFalse(GestureAppSelectorPolicy.showAppsInlineOnActionPage)
        assertTrue(GestureAppSelectorPolicy.openPickerFromButton)
    }
}
