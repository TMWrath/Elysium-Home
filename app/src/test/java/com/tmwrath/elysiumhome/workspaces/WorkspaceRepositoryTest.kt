package com.tmwrath.elysiumhome.workspaces

import com.tmwrath.elysiumhome.FakeSharedPreferences
import com.tmwrath.elysiumhome.WallpaperPreviewPreferences
import org.junit.Assert.*
import org.junit.Test

class WorkspaceRepositoryTest {
    @Test fun `companion theme read does not initialize unopened Home`() {
        val raw = FakeSharedPreferences()
        SharedPreferencesWorkspaceRepository(raw, initialize = false)
        assertTrue(raw.all.isEmpty())
    }

    @Test fun `companion theme read follows active workspace without writes`() {
        val raw = FakeSharedPreferences()
        var next = 0
        val owner = SharedPreferencesWorkspaceRepository(raw) { "theme-${++next}" }
        owner.preferences().edit().putBoolean("wallpaper_color_match", true).putInt("theme_accent", 123).commit()
        val second = owner.create("Other")
        owner.setEditing(second.id)
        owner.preferences(editing = true).edit().putBoolean("wallpaper_color_match", false).commit()
        val before = raw.all.toMap()
        val reader = SharedPreferencesWorkspaceRepository(raw, initialize = false).preferences()
        assertTrue(reader.getBoolean("wallpaper_color_match", false))
        assertEquals(123, reader.getInt("theme_accent", 0))
        assertEquals(before, raw.all)
    }

    @Test fun `first access migrates legacy state into Main losslessly`() {
        val prefs = FakeSharedPreferences().apply {
            edit().putString("home_items", "home-json").putString("dock_items_ordered", "app:a\napp:b")
                .putBoolean("wallpaper_fill", false).putInt("wallpaper_zoom_percent", 137)
                .putString("gesture_home_tap_action", "Open notifications").commit()
        }
        val repository = SharedPreferencesWorkspaceRepository(prefs, idFactory = { "main-id" })

        assertEquals("Main", repository.active().name)
        assertEquals("home-json", repository.preferences().getString("home_items", null))
        assertEquals("app:a\napp:b", repository.preferences().getString("dock_items_ordered", null))
        assertFalse(repository.preferences().getBoolean("wallpaper_fill", true))
        assertEquals(137, repository.preferences().getInt("wallpaper_zoom_percent", 100))
        assertEquals("Open notifications", repository.preferences().getString("gesture_home_tap_action", null))
        assertEquals("home-json", prefs.getString("home_items", null)) // legacy rollback evidence retained
    }

    @Test fun `migration is idempotent`() {
        var next = 0
        val prefs = FakeSharedPreferences().apply { edit().putString("home_items", "original").commit() }
        val first = SharedPreferencesWorkspaceRepository(prefs) { "id-${++next}" }
        first.preferences().edit().putString("home_items", "updated").commit()

        val reopened = SharedPreferencesWorkspaceRepository(prefs) { "id-${++next}" }
        assertEquals(2, reopened.list().size) // Main + protected Demo
        assertEquals("id-1", reopened.active().id)
        assertEquals("updated", reopened.preferences().getString("home_items", null))
    }

    @Test fun `active and editing workspace are independent`() {
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "id-${System.nanoTime()}" }
        val second = repository.create("Work")
        repository.setEditing(second.id)

        assertNotEquals(repository.active().id, repository.editing().id)
        repository.activate(second.id)
        assertEquals(second.id, repository.active().id)
    }

    @Test fun `workspace data and gestures are isolated`() {
        var id = 0
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "id-${++id}" }
        repository.preferences().edit().putString("home_items", "personal").putString("gesture_home_tap_action", "Camera").commit()
        val work = repository.create("Work")
        repository.activate(work.id)

        assertNull(repository.preferences().getString("home_items", null))
        assertNull(repository.preferences().getString("gesture_home_tap_action", null))
        repository.preferences().edit().putString("home_items", "work").putString("gesture_home_tap_action", "Calendar").commit()
        repository.activate(repository.list().first().id)
        assertEquals("personal", repository.preferences().getString("home_items", null))
        assertEquals("Camera", repository.preferences().getString("gesture_home_tap_action", null))
    }

    @Test fun `folder records and studio state are isolated by workspace`() {
        var id = 0
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "id-${++id}" }
        repository.preferences().edit()
            .putStringSet("folder_ids", setOf("personal"))
            .putString("folder_personal_name", "Personal")
            .putStringSet("folder_personal_children", setOf("app:camera"))
            .putString("folder_personal_studio", "personal-style")
            .commit()

        val work = repository.create("Work")
        repository.activate(work.id)
        assertTrue(repository.preferences().getStringSet("folder_ids", emptySet())!!.isEmpty())
        assertNull(repository.preferences().getString("folder_personal_name", null))
        assertNull(repository.preferences().getString("folder_personal_studio", null))

        repository.preferences().edit()
            .putStringSet("folder_ids", setOf("work"))
            .putString("folder_work_name", "Work")
            .commit()
        repository.activate(repository.list().first().id)
        assertEquals(setOf("personal"), repository.preferences().getStringSet("folder_ids", emptySet()))
        assertEquals("Personal", repository.preferences().getString("folder_personal_name", null))
    }

    @Test fun `version one upgrade preserves shared folders in active workspace only`() {
        val prefs = FakeSharedPreferences().apply {
            edit()
                .putInt(WORKSPACE_SCHEMA_VERSION_KEY, 1)
                .putString("workspace_index_json", "[{\"id\":\"main\",\"name\":\"Main\"},{\"id\":\"work\",\"name\":\"Work\"}]")
                .putString(ACTIVE_WORKSPACE_ID_KEY, "work")
                .putString(EDITING_WORKSPACE_ID_KEY, "work")
                .putString("workspace_state_main", "{}")
                .putString("workspace_state_work", "{}")
                .putStringSet("folder_ids", setOf("legacy"))
                .putString("folder_legacy_name", "Legacy")
                .commit()
        }
        val repository = SharedPreferencesWorkspaceRepository(prefs) { "unused" }

        assertEquals(setOf("legacy"), repository.preferences().getStringSet("folder_ids", emptySet()))
        assertEquals("Legacy", repository.preferences().getString("folder_legacy_name", null))
        repository.activate("main")
        assertTrue(repository.preferences().getStringSet("folder_ids", emptySet())!!.isEmpty())
        assertEquals(2, prefs.getInt(WORKSPACE_SCHEMA_VERSION_KEY, 0))
    }

    @Test(expected = WorkspaceLimitException::class)
    fun `no more than five workspaces can be created`() {
        var id = 0
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "id-${++id}" }
        repeat(4) { repository.create("W${it + 2}") }
        repository.create("Too many")
    }

    @Test fun `deleting active workspace selects a stable remaining id`() {
        var id = 0
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "id-${++id}" }
        val firstId = repository.active().id
        val second = repository.create("Work")
        repository.activate(second.id)
        repository.delete(second.id)

        assertEquals(firstId, repository.active().id)
        assertEquals(2, repository.list().size) // Main + protected Demo
    }

    @Test fun `protected demo workspace is always available and does not consume a user slot`() {
        var id = 0
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "id-${++id}" }

        assertTrue(repository.list().any { it.id == DEMO_WORKSPACE_ID && it.name == "Demo Showcase" })
        repeat(4) { repository.create("W${it + 2}") }
        assertEquals(6, repository.list().size) // five user workspaces plus Demo
        repository.activate(DEMO_WORKSPACE_ID)
        assertTrue(repository.isDemoActive())
    }

    @Test fun `demo permits only its safe color match visual state`() {
        val raw = FakeSharedPreferences()
        val repository = SharedPreferencesWorkspaceRepository(raw) { "main" }
        repository.activate(DEMO_WORKSPACE_ID)
        val demoPrefs = repository.preferences()
        assertTrue(repository.update(
            DEMO_WORKSPACE_ID,
            mapOf("wallpaper_preview_value_wallpaper_color_match" to true),
            emptySet(),
            clear = false
        ))
        demoPrefs.edit().putBoolean("dock_enabled", true).commit()

        assertEquals(true, repository.readValue(DEMO_WORKSPACE_ID, "wallpaper_preview_value_wallpaper_color_match"))
        assertFalse(demoPrefs.getBoolean("dock_enabled", false))
        assertNull(raw.getString("workspace_state_main", null)?.takeIf { it.contains("wallpaper_color_match") })
    }

    @Test fun `demo preview color match keeps toggle and matched palette together`() {
        val raw = FakeSharedPreferences()
        val repository = SharedPreferencesWorkspaceRepository(raw) { "main" }
        repository.activate(DEMO_WORKSPACE_ID)
        val previewPrefs = WallpaperPreviewPreferences(repository.preferences())

        previewPrefs.edit()
            .putBoolean("wallpaper_color_match", true)
            .putInt("theme_accent", 0xFF9BE15D.toInt())
            .putInt("theme_surface", 0xFF07140F.toInt())
            .commit()

        assertTrue(previewPrefs.getBoolean("wallpaper_color_match", false))
        assertEquals(0xFF9BE15D.toInt(), previewPrefs.getInt("theme_accent", 0))
        assertEquals(0xFF07140F.toInt(), previewPrefs.getInt("theme_surface", 0))
        assertFalse(raw.contains("theme_accent"))
        assertFalse(raw.contains("theme_surface"))
    }

    @Test fun `protected demo workspace cannot be renamed or deleted`() {
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "main" }

        try { repository.rename(DEMO_WORKSPACE_ID, "Mine"); fail("Demo rename should be blocked") }
        catch (_: ProtectedWorkspaceException) { }
        try { repository.delete(DEMO_WORKSPACE_ID); fail("Demo deletion should be blocked") }
        catch (_: ProtectedWorkspaceException) { }
    }

    @Test fun `factory reset from demo recreates a real Main workspace`() {
        var id = 0
        val raw = FakeSharedPreferences()
        val repository = SharedPreferencesWorkspaceRepository(raw) { "id-${++id}" }
        repository.activate(DEMO_WORKSPACE_ID)
        raw.edit().putString("global_setting", "dirty").commit()

        repository.factoryReset()

        assertEquals("Main", repository.active().name)
        assertFalse(repository.isDemoActive())
        assertEquals(2, repository.list().size) // fresh Main + protected Demo
        assertNull(raw.getString("global_setting", null))
        assertEquals(2, raw.getInt(WORKSPACE_SCHEMA_VERSION_KEY, 0))
    }

    @Test fun `fresh workspace defaults dock to hidden`() {
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "main" }

        assertFalse(repository.preferences().getBoolean("dock_enabled", DEFAULT_DOCK_ENABLED))
        assertFalse(DEFAULT_DOCK_ENABLED)
    }

    @Test fun `global values are shared between workspaces`() {
        var id = 0
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "id-${++id}" }
        repository.preferences().edit().putInt("theme_accent", 42).commit()
        repository.activate(repository.create("Work").id)
        assertEquals(42, repository.preferences().getInt("theme_accent", 0))
    }

    @Test fun `all exposes active workspace wallpaper transaction values`() {
        var id = 0
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "id-${++id}" }
        val prefs = repository.preferences()
        prefs.edit()
            .putString("wallpaper_preview_value_wallpaper_uri", "content://wallpaper/work")
            .putBoolean("wallpaper_preview_value_wallpaper_color_match", true)
            .commit()

        assertEquals("content://wallpaper/work", prefs.all["wallpaper_preview_value_wallpaper_uri"])
        assertEquals(true, prefs.all["wallpaper_preview_value_wallpaper_color_match"])
    }

    @Test fun `wallpaper source metadata is isolated by workspace`() {
        var id = 0
        val repository = SharedPreferencesWorkspaceRepository(FakeSharedPreferences()) { "id-${++id}" }
        repository.preferences().edit()
            .putString("wallpaper_source_kind", "built_in_preset")
            .putBoolean("wallpaper_special_apply_pending", true)
            .commit()
        repository.activate(repository.create("Work").id)

        assertNull(repository.preferences().getString("wallpaper_source_kind", null))
        assertFalse(repository.preferences().getBoolean("wallpaper_special_apply_pending", false))
    }
}
