package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

private class FakeIconPackQuerySource(private val byAction: Map<String, List<IconPackInfo>>) : IconPackQuerySource {
    override fun queryForAction(action: String): List<IconPackInfo> = byAction[action].orEmpty()
}

class IconPackDiscoveryTest {

    @Test
    fun `discover returns empty list when no action matches anything`() {
        val source = FakeIconPackQuerySource(emptyMap())
        assertEquals(emptyList<IconPackInfo>(), IconPackDiscovery.discover(source))
    }

    @Test
    fun `discover unions candidates across multiple actions`() {
        val nova = IconPackInfo("com.pack.nova", "Nova Pack")
        val adw = IconPackInfo("com.pack.adw", "ADW Pack")
        val source = FakeIconPackQuerySource(
            mapOf(
                "com.novalauncher.THEME" to listOf(nova),
                "org.adw.launcher.THEMES" to listOf(adw)
            )
        )
        val result = IconPackDiscovery.discover(source)
        assertEquals(listOf(adw, nova), result) // sorted by label: "ADW Pack" < "Nova Pack"
    }

    @Test
    fun `discover de-duplicates a pack that answers multiple intent actions, keeping the first seen`() {
        val fromNovaAction = IconPackInfo("com.pack.both", "Both Pack (Nova)")
        val fromAdwAction = IconPackInfo("com.pack.both", "Both Pack (ADW)")
        val source = FakeIconPackQuerySource(
            mapOf(
                "com.novalauncher.THEME" to listOf(fromNovaAction),
                "org.adw.launcher.THEMES" to listOf(fromAdwAction)
            )
        )
        val result = IconPackDiscovery.discover(source)
        assertEquals(1, result.size)
        assertEquals("Both Pack (Nova)", result.single().label)
    }

    @Test
    fun `discover sorts results case-insensitively by label`() {
        val zPack = IconPackInfo("com.pack.z", "zeta pack")
        val aPack = IconPackInfo("com.pack.a", "Alpha Pack")
        val mPack = IconPackInfo("com.pack.m", "middle Pack")
        val source = FakeIconPackQuerySource(mapOf("com.novalauncher.THEME" to listOf(zPack, aPack, mPack)))

        val result = IconPackDiscovery.discover(source)

        assertEquals(listOf(aPack, mPack, zPack), result)
    }

    @Test
    fun `ICON_PACK_INTENT_ACTIONS covers the standard icon-pack conventions`() {
        assertEquals(
            setOf(
                "com.novalauncher.THEME",
                "com.anddoes.launcher.THEME",
                "com.gau.go.launcherex.theme",
                "org.adw.launcher.THEMES",
                "org.adw.launcher.icons.ACTION_PICK_ICON",
                "com.fede.launcher.THEME_ICONPACK",
                "com.dlto.atom.launcher.THEME"
            ),
            IconPackDiscovery.ICON_PACK_INTENT_ACTIONS.toSet()
        )
    }
}
