package com.tmwrath.elysiumhome

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstRunSystemUiPolicyTest {
    @Test fun `intro always uses immersive mode regardless of launcher preference`() {
        assertTrue(FirstRunSystemUiPolicy.useImmersiveMode(introVisible = true, launcherImmersiveEnabled = false))
        assertTrue(FirstRunSystemUiPolicy.useImmersiveMode(introVisible = true, launcherImmersiveEnabled = true))
    }

    @Test fun `launcher preference resumes after intro closes`() {
        assertFalse(FirstRunSystemUiPolicy.useImmersiveMode(introVisible = false, launcherImmersiveEnabled = false))
        assertTrue(FirstRunSystemUiPolicy.useImmersiveMode(introVisible = false, launcherImmersiveEnabled = true))
    }
}
