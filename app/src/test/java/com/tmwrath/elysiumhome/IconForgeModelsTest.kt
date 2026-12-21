package com.tmwrath.elysiumhome

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconForgeModelsTest {

    @Test
    fun `IconRenderMode fromKey resolves known keys and falls back to SYSTEM`() {
        assertEquals(IconRenderMode.ICON_PACK, IconRenderMode.fromKey("icon_pack"))
        assertEquals(IconRenderMode.ICON_FORGE, IconRenderMode.fromKey("icon_forge"))
        assertEquals(IconRenderMode.SYSTEM, IconRenderMode.fromKey("garbage"))
        assertEquals(IconRenderMode.SYSTEM, IconRenderMode.fromKey(null))
    }

    @Test
    fun `IconForgeStyle fromKey resolves known keys and falls back to BALANCED`() {
        assertEquals(IconForgeStyle.FAITHFUL, IconForgeStyle.fromKey("faithful"))
        assertEquals(IconForgeStyle.REIMAGINED, IconForgeStyle.fromKey("reimagined"))
        assertEquals(IconForgeStyle.BALANCED, IconForgeStyle.fromKey("garbage"))
        assertEquals(IconForgeStyle.BALANCED, IconForgeStyle.fromKey(null))
    }

    @Test
    fun `AppIconOverride round trips through JSON`() {
        val override = AppIconOverride(componentKey = "com.example/.Main", locked = true, hasCustomImage = true)
        val restored = AppIconOverride.fromJson(override.toJson())
        assertEquals(override, restored)
    }

    @Test
    fun `IconForgeSettings default round trips through JSON`() {
        val restored = IconForgeSettings.fromJson(IconForgeSettings.DEFAULT.toJson())
        assertEquals(IconForgeSettings.DEFAULT, restored)
    }

    @Test
    fun `IconForgeSettings fromJson with null json returns DEFAULT`() {
        assertEquals(IconForgeSettings.DEFAULT, IconForgeSettings.fromJson(null))
    }

    @Test
    fun `IconForgeSettings round trips a non-default settings blob with overrides`() {
        val settings = IconForgeSettings(
            renderMode = IconRenderMode.ICON_FORGE,
            forgeStyle = IconForgeStyle.REIMAGINED,
            selectedIconPackPackage = "com.example.pack",
            overrides = mapOf(
                "com.a/.Main" to AppIconOverride("com.a/.Main", locked = true),
                "com.b/.Main" to AppIconOverride("com.b/.Main", hasCustomImage = true)
            )
        )
        val restored = IconForgeSettings.fromJson(settings.toJson())
        assertEquals(settings, restored)
    }

    @Test
    fun `IconForgeSettings selectedIconPackPackage null survives JSON round trip`() {
        val settings = IconForgeSettings.DEFAULT.copy(selectedIconPackPackage = null)
        val json = settings.toJson()
        assertTrue(json.isNull("selectedIconPackPackage"))
        assertNull(IconForgeSettings.fromJson(json).selectedIconPackPackage)
    }

    @Test
    fun `IconForgeSettingsStore load returns DEFAULT when nothing persisted`() {
        val store = IconForgeSettingsStore(FakeSharedPreferences())
        assertEquals(IconForgeSettings.DEFAULT, store.load())
    }

    @Test
    fun `IconForgeSettingsStore save then load round trips`() {
        val store = IconForgeSettingsStore(FakeSharedPreferences())
        val settings = IconForgeSettings(renderMode = IconRenderMode.ICON_PACK, selectedIconPackPackage = "com.example.pack")
        store.save(settings)
        assertEquals(settings, store.load())
    }

    @Test
    fun `IconForgeSettingsStore setOverride adds without disturbing other settings`() {
        val store = IconForgeSettingsStore(FakeSharedPreferences())
        store.save(IconForgeSettings.DEFAULT.copy(renderMode = IconRenderMode.ICON_FORGE))

        store.setOverride(AppIconOverride("com.a/.Main", locked = true))

        val loaded = store.load()
        assertEquals(IconRenderMode.ICON_FORGE, loaded.renderMode)
        assertTrue(loaded.overrides["com.a/.Main"]?.locked == true)
    }

    @Test
    fun `IconForgeSettingsStore clearOverride removes only the named override`() {
        val store = IconForgeSettingsStore(FakeSharedPreferences())
        store.setOverride(AppIconOverride("com.a/.Main", locked = true))
        store.setOverride(AppIconOverride("com.b/.Main", hasCustomImage = true))

        store.clearOverride("com.a/.Main")

        val loaded = store.load()
        assertFalse(loaded.overrides.containsKey("com.a/.Main"))
        assertTrue(loaded.overrides.containsKey("com.b/.Main"))
    }

    // ---- Icon Forge kill-switch (IconForgeAvailability) ----

    @Test
    fun `forge kill-switch is currently off`() {
        // Pins the product state: Icon Forge is disabled in the Themes UI. When the switch is
        // deliberately flipped back on, update this test alongside it.
        assertFalse(IconForgeAvailability.FORGE_ENABLED)
    }

    @Test
    fun `selectable without forge omits ICON_FORGE but keeps the other modes in order`() {
        assertEquals(
            listOf(IconRenderMode.SYSTEM, IconRenderMode.ICON_PACK),
            IconRenderMode.selectable(forgeEnabled = false)
        )
    }

    @Test
    fun `selectable with forge offers every mode`() {
        assertEquals(IconRenderMode.entries.toList(), IconRenderMode.selectable(forgeEnabled = true))
    }

    @Test
    fun `effective with forge disabled coerces ICON_FORGE to SYSTEM and preserves everything else`() {
        val stored = IconForgeSettings(
            renderMode = IconRenderMode.ICON_FORGE,
            forgeStyle = IconForgeStyle.REIMAGINED,
            selectedIconPackPackage = "com.example.pack",
            overrides = mapOf("com.a/.Main" to AppIconOverride("com.a/.Main", locked = true))
        )
        val effective = stored.effective(forgeEnabled = false)
        assertEquals(IconRenderMode.SYSTEM, effective.renderMode)
        assertEquals(stored.copy(renderMode = IconRenderMode.SYSTEM), effective)
    }

    @Test
    fun `effective with forge disabled leaves SYSTEM and ICON_PACK selections untouched`() {
        val system = IconForgeSettings(renderMode = IconRenderMode.SYSTEM)
        val pack = IconForgeSettings(renderMode = IconRenderMode.ICON_PACK, selectedIconPackPackage = "com.example.pack")
        assertEquals(system, system.effective(forgeEnabled = false))
        assertEquals(pack, pack.effective(forgeEnabled = false))
    }

    @Test
    fun `effective with forge enabled keeps an ICON_FORGE selection`() {
        val stored = IconForgeSettings(renderMode = IconRenderMode.ICON_FORGE)
        assertEquals(stored, stored.effective(forgeEnabled = true))
    }

    @Test
    fun `effective never rewrites the persisted blob so re-enabling restores the selection`() {
        val store = IconForgeSettingsStore(FakeSharedPreferences())
        store.save(IconForgeSettings(renderMode = IconRenderMode.ICON_FORGE, forgeStyle = IconForgeStyle.FAITHFUL))

        val effective = store.load().effective(forgeEnabled = false)

        assertEquals(IconRenderMode.SYSTEM, effective.renderMode)
        assertEquals(IconRenderMode.ICON_FORGE, store.load().renderMode)
        assertEquals(IconForgeStyle.FAITHFUL, store.load().forgeStyle)
    }

    @Test
    fun `IconForgeSettings fromJson ignores corrupt overrides entry rather than throwing`() {
        val json = JSONObject().apply {
            put("renderMode", "icon_forge")
            put("overrides", JSONObject().apply { put("bad", "not-an-object") })
        }
        val restored = IconForgeSettings.fromJson(json)
        assertEquals(IconRenderMode.ICON_FORGE, restored.renderMode)
        assertTrue(restored.overrides.isEmpty())
    }
}
