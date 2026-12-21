package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class IconResolutionTest {

    private fun settings(
        renderMode: IconRenderMode = IconRenderMode.SYSTEM,
        overrides: Map<String, AppIconOverride> = emptyMap()
    ) = IconForgeSettings(renderMode = renderMode, overrides = overrides)

    private fun lockedOverride(componentKey: String) =
        AppIconOverride(componentKey = componentKey, locked = true)

    private fun unlockedOverride(componentKey: String) =
        AppIconOverride(componentKey = componentKey, locked = false)

    // ---- renderMode=SYSTEM ----

    @Test
    fun `SYSTEM renderMode returns SYSTEM when pack has an entry`() {
        val result = IconResolution.decide(settings(IconRenderMode.SYSTEM), "com.foo/com.foo.A", packHasEntry = true)
        assertEquals(IconResolutionDecision.SYSTEM, result)
    }

    @Test
    fun `SYSTEM renderMode returns SYSTEM when pack has no entry`() {
        val result = IconResolution.decide(settings(IconRenderMode.SYSTEM), "com.foo/com.foo.A", packHasEntry = false)
        assertEquals(IconResolutionDecision.SYSTEM, result)
    }

    @Test
    fun `SYSTEM renderMode never yields the Elysium fallback even for the bundled pack`() {
        val result = IconResolution.decide(
            settings(IconRenderMode.SYSTEM),
            "com.foo/com.foo.A",
            packHasEntry = false,
            packIsElysiumBundled = true
        )
        assertEquals(IconResolutionDecision.SYSTEM, result)
    }

    // ---- renderMode=ICON_PACK ----

    @Test
    fun `ICON_PACK renderMode with pack entry returns ICON_PACK`() {
        val result = IconResolution.decide(settings(IconRenderMode.ICON_PACK), "com.foo/com.foo.A", packHasEntry = true)
        assertEquals(IconResolutionDecision.ICON_PACK, result)
    }

    @Test
    fun `ICON_PACK renderMode without pack entry falls back to SYSTEM for a third-party pack`() {
        val result = IconResolution.decide(settings(IconRenderMode.ICON_PACK), "com.foo/com.foo.A", packHasEntry = false)
        assertEquals(IconResolutionDecision.SYSTEM, result)
    }

    // ---- the dynamic Elysium fallback ----

    @Test
    fun `bundled Elysium pack covers a miss with the dynamic fallback`() {
        val result = IconResolution.decide(
            settings(IconRenderMode.ICON_PACK),
            "com.foo/com.foo.A",
            packHasEntry = false,
            packIsElysiumBundled = true
        )
        assertEquals(IconResolutionDecision.ELYSIUM_FALLBACK, result)
    }

    @Test
    fun `a supplied Elysium icon wins over the dynamic fallback`() {
        val result = IconResolution.decide(
            settings(IconRenderMode.ICON_PACK),
            "com.foo/com.foo.A",
            packHasEntry = true,
            packIsElysiumBundled = true
        )
        assertEquals(IconResolutionDecision.ICON_PACK, result)
    }

    @Test
    fun `a third-party pack miss is never filled with the Elysium fallback`() {
        val result = IconResolution.decide(
            settings(IconRenderMode.ICON_PACK),
            "com.foo/com.foo.A",
            packHasEntry = false,
            packIsElysiumBundled = false
        )
        assertEquals(IconResolutionDecision.SYSTEM, result)
    }

    @Test
    fun `a locked override keeps the stock icon instead of the dynamic fallback`() {
        val key = "com.foo/com.foo.A"
        val s = settings(IconRenderMode.ICON_PACK, mapOf(key to lockedOverride(key)))
        assertEquals(
            IconResolutionDecision.SYSTEM,
            IconResolution.decide(s, key, packHasEntry = false, packIsElysiumBundled = true)
        )
    }

    // ---- renderMode=ICON_FORGE ----

    @Test
    fun `ICON_FORGE renderMode returns ICON_FORGE when pack has an entry`() {
        val result = IconResolution.decide(settings(IconRenderMode.ICON_FORGE), "com.foo/com.foo.A", packHasEntry = true)
        assertEquals(IconResolutionDecision.ICON_FORGE, result)
    }

    @Test
    fun `ICON_FORGE renderMode returns ICON_FORGE when pack has no entry`() {
        val result = IconResolution.decide(settings(IconRenderMode.ICON_FORGE), "com.foo/com.foo.A", packHasEntry = false)
        assertEquals(IconResolutionDecision.ICON_FORGE, result)
    }

    @Test
    fun `ICON_FORGE renderMode is unaffected by the bundled Elysium pack`() {
        val result = IconResolution.decide(
            settings(IconRenderMode.ICON_FORGE),
            "com.foo/com.foo.A",
            packHasEntry = false,
            packIsElysiumBundled = true
        )
        assertEquals(IconResolutionDecision.ICON_FORGE, result)
    }

    // ---- locked override ----

    @Test
    fun `locked override for the queried key returns SYSTEM even with ICON_PACK and pack entry`() {
        val key = "com.foo/com.foo.A"
        val s = settings(IconRenderMode.ICON_PACK, mapOf(key to lockedOverride(key)))
        assertEquals(IconResolutionDecision.SYSTEM, IconResolution.decide(s, key, packHasEntry = true))
    }

    @Test
    fun `locked override for the queried key returns SYSTEM even with ICON_FORGE`() {
        val key = "com.foo/com.foo.A"
        val s = settings(IconRenderMode.ICON_FORGE, mapOf(key to lockedOverride(key)))
        assertEquals(IconResolutionDecision.SYSTEM, IconResolution.decide(s, key, packHasEntry = true))
    }

    @Test
    fun `locked override for a different key does not affect the queried app`() {
        val queriedKey = "com.foo/com.foo.A"
        val otherKey = "com.bar/com.bar.B"
        val s = settings(IconRenderMode.ICON_PACK, mapOf(otherKey to lockedOverride(otherKey)))
        assertEquals(IconResolutionDecision.ICON_PACK, IconResolution.decide(s, queriedKey, packHasEntry = true))
    }

    // ---- unlocked override follows normal precedence ----

    @Test
    fun `override present but locked=false follows normal precedence ICON_PACK with entry`() {
        val key = "com.foo/com.foo.A"
        val s = settings(IconRenderMode.ICON_PACK, mapOf(key to unlockedOverride(key)))
        assertEquals(IconResolutionDecision.ICON_PACK, IconResolution.decide(s, key, packHasEntry = true))
    }

    @Test
    fun `override present but locked=false follows normal precedence ICON_PACK without entry`() {
        val key = "com.foo/com.foo.A"
        val s = settings(IconRenderMode.ICON_PACK, mapOf(key to unlockedOverride(key)))
        assertEquals(IconResolutionDecision.SYSTEM, IconResolution.decide(s, key, packHasEntry = false))
    }

    @Test
    fun `override present but locked=false still gets the dynamic fallback on a bundled miss`() {
        val key = "com.foo/com.foo.A"
        val s = settings(IconRenderMode.ICON_PACK, mapOf(key to unlockedOverride(key)))
        assertEquals(
            IconResolutionDecision.ELYSIUM_FALLBACK,
            IconResolution.decide(s, key, packHasEntry = false, packIsElysiumBundled = true)
        )
    }
}
