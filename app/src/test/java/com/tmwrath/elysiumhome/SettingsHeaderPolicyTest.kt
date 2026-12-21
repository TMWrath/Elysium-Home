package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsHeaderPolicyTest {
    @Test
    fun `section pages use a labeled back button`() {
        assertEquals(SettingsHeaderAction.BACK_BUTTON, SettingsHeaderPolicy.actionFor("Back"))
    }

    @Test
    fun `settings root keeps done action after title`() {
        assertEquals(SettingsHeaderAction.DONE, SettingsHeaderPolicy.actionFor("Done"))
    }
}
