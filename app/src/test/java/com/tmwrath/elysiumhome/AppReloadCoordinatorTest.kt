package com.tmwrath.elysiumhome

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppReloadCoordinatorTest {
    @Test
    fun burstRequestsStartOnlyOneScan() {
        val coordinator = AppReloadCoordinator()

        assertTrue(coordinator.requestReload())
        assertFalse(coordinator.requestReload())
        assertFalse(coordinator.requestReload())
    }

    @Test
    fun completionStartsOneFollowUpWhenRequestsArrivedDuringScan() {
        val coordinator = AppReloadCoordinator()
        coordinator.requestReload()
        coordinator.requestReload()
        coordinator.requestReload()

        assertTrue(coordinator.completeReload())
        assertFalse(coordinator.completeReload())
    }

    @Test
    fun completionDoesNotRescanWhenNoRequestArrivedDuringScan() {
        val coordinator = AppReloadCoordinator()
        coordinator.requestReload()

        assertFalse(coordinator.completeReload())
        assertTrue(coordinator.requestReload())
    }
}
