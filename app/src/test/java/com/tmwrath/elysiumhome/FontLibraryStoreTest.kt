package com.tmwrath.elysiumhome

import com.tmwrath.elysiumhome.workspaces.SharedPreferencesWorkspaceRepository
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FontLibraryStoreTest {

    private fun store(prefs: FakeSharedPreferences, vararg ids: String): FontLibraryStore {
        var next = 0
        return FontLibraryStore(prefs) { ids[next++ % ids.size] }
    }

    @Test fun `load returns defaults when nothing stored`() {
        val library = FontLibraryStore(FakeSharedPreferences()).load()
        assertEquals(FontLibrary.DEFAULT, library)
    }

    @Test fun `registerFont persists metadata with generated id and derived file name`() {
        val prefs = FakeSharedPreferences()
        val store = store(prefs, "id-1")

        val font = store.registerFont("Fira Code", "FiraCode-Regular.ttf")

        assertNotNull(font)
        assertEquals("id-1", font!!.id)
        assertEquals("Fira Code", font.name)
        assertEquals("id-1.ttf", font.fileName)
        assertEquals(listOf(font), FontLibraryStore(prefs).load().fonts)
    }

    @Test fun `registerFont rejects unsupported extensions without storing anything`() {
        val prefs = FakeSharedPreferences()
        val store = store(prefs, "id-1")

        assertNull(store.registerFont("Nope", "nope.woff2"))
        assertNull(store.registerFont("Nope", null))
        assertTrue(FontLibraryStore(prefs).load().fonts.isEmpty())
        assertFalse(prefs.contains(FontLibraryStore.KEY))
    }

    @Test fun `registerFont sanitizes and dedupes names deterministically`() {
        val prefs = FakeSharedPreferences()
        val store = store(prefs, "id-1", "id-2", "id-3")

        val first = store.registerFont(null, "MyFont.ttf")
        val second = store.registerFont("myfont", "other.otf")
        val third = store.registerFont("  ", "blank-name.ttf")

        assertEquals("MyFont", first!!.name)
        assertEquals("MyFont (2)", second!!.name)
        assertEquals("Imported Font", third!!.name)
        assertEquals("id-2.otf", second.fileName)
    }

    @Test fun `registerFont survives id factory collisions deterministically`() {
        val prefs = FakeSharedPreferences()
        val store = store(prefs, "dup")

        val first = store.registerFont("One", "one.ttf")
        val second = store.registerFont("Two", "two.otf")

        assertEquals("dup", first!!.id)
        assertEquals("dup-2", second!!.id)
        assertEquals("dup.ttf", first.fileName)
        assertEquals("dup-2.otf", second.fileName)
    }

    @Test fun `renameFont sanitizes, dedupes, and persists`() {
        val prefs = FakeSharedPreferences()
        val store = store(prefs, "id-1", "id-2")
        store.registerFont("Alpha", "a.ttf")
        store.registerFont("Beta", "b.ttf")

        val renamed = store.renameFont("id-2", "  alpha ")

        assertEquals("Alpha (2)", renamed!!.name)
        val fonts = FontLibraryStore(prefs).load().fonts
        assertEquals("Alpha", fonts.first { it.id == "id-1" }.name)
        assertEquals("Alpha (2)", fonts.first { it.id == "id-2" }.name)
    }

    @Test fun `renameFont returns null for unknown id and changes nothing`() {
        val prefs = FakeSharedPreferences()
        val store = store(prefs, "id-1")
        store.registerFont("Alpha", "a.ttf")

        assertNull(store.renameFont("ghost", "New"))
        assertEquals(1, FontLibraryStore(prefs).load().fonts.size)
    }

    @Test fun `removeFont drops the entry and keeps dangling assignments fail-safe`() {
        val prefs = FakeSharedPreferences()
        val store = store(prefs, "id-1")
        store.registerFont("Alpha", "a.ttf")
        store.setGlobal(FontSelection.imported("id-1"))
        store.setAppFont("com.a/.Main", FontSelection.imported("id-1"))

        assertTrue(store.removeFont("id-1"))
        assertFalse(store.removeFont("id-1"))

        val reloaded = FontLibraryStore(prefs).load()
        assertTrue(reloaded.fonts.isEmpty())
        // Assignments intentionally left in place; resolution must degrade instead of crashing.
        assertEquals(ResolvedFont.SYSTEM, FontResolution.resolve(null, null, reloaded))
        assertEquals(
            ResolvedFont.SYSTEM,
            FontResolution.resolve(reloaded.appFonts["com.a/.Main"], null, reloaded)
        )
    }

    @Test fun `global selection and escape hatch persist`() {
        val prefs = FakeSharedPreferences()
        val store = store(prefs, "id-1")
        store.registerFont("Alpha", "a.ttf")
        store.setGlobal(FontSelection.imported("id-1"))
        store.setForceSystemFont(true)

        val reloaded = FontLibraryStore(prefs).load()
        assertEquals(FontSelection.imported("id-1"), reloaded.global)
        assertTrue(reloaded.forceSystemFont)

        store.setForceSystemFont(false)
        store.setGlobal(FontSelection.SYSTEM)
        val again = FontLibraryStore(prefs).load()
        assertEquals(FontSelection.SYSTEM, again.global)
        assertFalse(again.forceSystemFont)
    }

    @Test fun `per app assignments persist and clear`() {
        val prefs = FakeSharedPreferences()
        val store = store(prefs, "id-1")
        store.registerFont("Alpha", "a.ttf")
        store.setAppFont("com.a/.Main", FontSelection.imported("id-1"))
        store.setAppFont("com.b/.Main", FontSelection.SYSTEM)

        val reloaded = FontLibraryStore(prefs).load()
        assertEquals(FontSelection.imported("id-1"), reloaded.appFonts["com.a/.Main"])
        assertEquals(FontSelection.SYSTEM, reloaded.appFonts["com.b/.Main"])

        store.clearAppFont("com.a/.Main")
        assertFalse(FontLibraryStore(prefs).load().appFonts.containsKey("com.a/.Main"))
        assertEquals(FontSelection.SYSTEM, FontLibraryStore(prefs).load().appFonts["com.b/.Main"])
    }

    @Test fun `stored metadata is a single json blob with no binary or path data`() {
        val prefs = FakeSharedPreferences()
        val store = store(prefs, "id-1")
        store.registerFont("Alpha", "../../evil/path/Alpha.ttf")

        val raw = prefs.getString(FontLibraryStore.KEY, null)
        assertNotNull(raw)
        val json = JSONObject(raw)
        val font = json.getJSONArray("fonts").getJSONObject(0)
        // File name is derived from the generated id — never from the source path.
        assertEquals("id-1.ttf", font.getString("fileName"))
        assertFalse(raw!!.contains("../"))
        assertFalse(raw.contains("/storage"))
    }

    @Test fun `corrupt stored blob loads as defaults`() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString(FontLibraryStore.KEY, "{not json").commit()
        assertEquals(FontLibrary.DEFAULT, FontLibraryStore(prefs).load())
    }

    @Test fun `library is app-wide across workspaces while folder studio state stays per workspace`() {
        var nextId = 0
        val raw = FakeSharedPreferences()
        val repository = SharedPreferencesWorkspaceRepository(raw) { "ws-${++nextId}" }
        val store = FontLibraryStore(repository.preferences()) { "font-1" }
        store.registerFont("Alpha", "a.ttf")
        store.setGlobal(FontSelection.imported("font-1"))

        val work = repository.create("Work")
        repository.activate(work.id)

        val reloaded = FontLibraryStore(repository.preferences()).load()
        assertEquals(1, reloaded.fonts.size)
        assertEquals(FontSelection.imported("font-1"), reloaded.global)
    }
}
