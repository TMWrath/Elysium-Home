package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultHomeRequestPolicyTest {
    @Test fun `already default home never prompts`() {
        assertEquals(
            DefaultHomeRequest.NONE,
            DefaultHomeRequestPolicy.choose(sdkInt = 34, elysiumIsDefault = true, roleAvailable = true),
        )
        assertEquals(
            DefaultHomeRequest.NONE,
            DefaultHomeRequestPolicy.choose(sdkInt = 28, elysiumIsDefault = true, roleAvailable = false),
        )
    }

    @Test fun `API 29+ with the HOME role available requests it through RoleManager`() {
        assertEquals(
            DefaultHomeRequest.ROLE_MANAGER,
            DefaultHomeRequestPolicy.choose(sdkInt = 29, elysiumIsDefault = false, roleAvailable = true),
        )
        assertEquals(
            DefaultHomeRequest.ROLE_MANAGER,
            DefaultHomeRequestPolicy.choose(sdkInt = 35, elysiumIsDefault = false, roleAvailable = true),
        )
    }

    @Test fun `API 29+ without an available HOME role falls back to home settings`() {
        assertEquals(
            DefaultHomeRequest.HOME_SETTINGS,
            DefaultHomeRequestPolicy.choose(sdkInt = 34, elysiumIsDefault = false, roleAvailable = false),
        )
    }

    @Test fun `pre-29 devices fall back to home settings`() {
        assertEquals(
            DefaultHomeRequest.HOME_SETTINGS,
            DefaultHomeRequestPolicy.choose(sdkInt = 28, elysiumIsDefault = false, roleAvailable = false),
        )
    }
}
