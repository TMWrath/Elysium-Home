package com.tmwrath.elysiumhome

import org.junit.Assert.*
import org.junit.Test

class FolderStudioFontTest {

    @Test fun `folder studio state defaults to inheriting font`() {
        val state = FolderStudioState(folderId = "f1")
        assertEquals(FontSelection.INHERIT, state.font)
    }

    @Test fun `folder font survives json round-trip through the studio store`() {
        val prefs = FakeSharedPreferences()
        val store = FolderStudioStore(prefs)
        val state = FolderStudioState(folderId = "f1", font = FontSelection.imported("font-1"))

        store.saveState(state)

        assertEquals(state, FolderStudioStore(prefs).loadState("f1"))
    }

    @Test fun `legacy studio blobs without a font field load as inherit`() {
        val prefs = FakeSharedPreferences()
        // Simulates a blob written before fonts existed.
        FolderStudioStore(prefs).saveState(FolderStudioState(folderId = "f1"))

        val loaded = FolderStudioStore(prefs).loadState("f1")
        assertEquals(FontSelection.INHERIT, loaded.font)
    }

    @Test fun `corrupt studio blob still loads with inherited font`() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("folder_f1_studio", "{broken").commit()
        assertEquals(FontSelection.INHERIT, FolderStudioStore(prefs).loadState("f1").font)
    }

    @Test fun `folder reset wipes the font assignment with the rest of studio state`() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putStringSet("folder_ids", setOf("f1")).commit()
        FolderStudioStore(prefs).saveState(
            FolderStudioState(folderId = "f1", font = FontSelection.imported("font-1"))
        )

        FolderReset.clear(prefs)

        assertEquals(FontSelection.INHERIT, FolderStudioStore(prefs).loadState("f1").font)
    }

    @Test fun `folder font participates in resolution ahead of global`() {
        val library = FontLibrary(
            fonts = listOf(
                ImportedFont("font-1", "Folder Font", "font-1.ttf"),
                ImportedFont("font-2", "Global Font", "font-2.otf")
            ),
            global = FontSelection.imported("font-2")
        )
        val folderFont = FolderStudioState(folderId = "f1", font = FontSelection.imported("font-1")).font

        val resolved = FontResolution.resolve(app = null, folder = folderFont, library = library)
        assertEquals(ResolvedFont.imported("font-1"), resolved)
    }
}
