package com.tmwrath.tmw

import org.junit.Assert.*
import org.junit.Test

class ReleaseTest {
    @Test fun networkJobPermissions() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        listOf("INTERNET", "ACCESS_NETWORK_STATE", "RECEIVE_BOOT_COMPLETED", "POST_NOTIFICATIONS").forEach {
            assertTrue(it, manifest.contains("android.permission.$it\""))
        }
    }

    @Test fun selfUpdate() {
        val self = catalog.filter { it.id == "com.tmwrath.tmw" }
        assertEquals(listOf(Project("T.M. Wrath", "tmw-android", "com.tmwrath.tmw")), self)
        assertTrue(allowed(self.single().repo,"https://github.com/TMWrath/tmw-android/releases/download/v0.1.4/TM-Wrath-0.1.4.apk"))
        assertFalse(allowed(self.single().repo,"https://github.com/TMWrath/EvoKB/releases/download/v0.1.4/TM-Wrath-0.1.4.apk"))
        assertFalse(eligible(self.single().id,self.single().id,6,5,false))
    }
    @Test fun lavaUpgrade() {
        assertTrue(newer("v0.1.3-beta.1", "0.1.2-lava"))
        assertFalse(newer("v0.1.0-beta.1", "0.1.2-lava"))
        assertFalse(newer("v0.1.2-lava", "0.1.2-lava"))
    }
    @Test fun versions() {
        assertTrue(newer("v1.0.103-beta.10", "1.0.103-beta.2"))
        assertTrue(newer("v1.0.103", "1.0.103-beta.2"))
        assertFalse(newer("v1.0.102-beta.1", "1.0.103-beta.1"))
        assertFalse(newer("1.0.21", "1.00.21"))
        assertFalse(newer("1.1.0", "1.1.0"))
        assertFalse(newer("1.1.0", "dev"))
    }
    @Test fun downloadsAreScoped() {
        val url = "https://github.com/TMWrath/EvoKB/releases/download/v1/EvoKB.apk"
        assertTrue(allowed("EvoKB", url))
        assertFalse(allowed("Spire", url))
        assertFalse(allowed("EvoKB", url.replace("github.com", "github.com.example.org")))
        assertFalse(allowed("EvoKB", url.replace("EvoKB.apk", "debug.apk")))
    }
    @Test fun verifyBeforeInstall() {
        assertTrue(eligible("com.tmwrath.evokb", "com.tmwrath.evokb", 3, null, true))
        assertFalse(eligible("a", "b", 3, null, true))
        assertFalse(eligible("a", "a", 3, 3, true))
        assertFalse(eligible("a", "a", 3, 4, true))
        assertFalse(eligible("a", "a", 5, 4, false))
    }
}
