package com.tmwrath.elysiumhome

import java.io.File
import org.junit.Test
import org.junit.Assert.*

class GitHubLiveTest {
    @Test fun realApk() {
        val dir = System.getenv("TMW_VERIFY_LIVE_APK") ?: return
        val p = Project("EvoKB", "EvoKB", "com.tmwrath.evokb")
        val r = checkNotNull(latest(p))
        val file = download(File(dir),r) {}
        assertEquals(r.size,file.length())
        assertTrue(file.name.contains(r.digest))
    }
}
