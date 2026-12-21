package com.tmwrath.elysiumhome

import org.junit.Assert.*
import org.junit.Test

class FontResolutionTest {

    private val fonts = listOf(
        ImportedFont("app-font", "App Font", "app-font.ttf"),
        ImportedFont("folder-font", "Folder Font", "folder-font.otf"),
        ImportedFont("global-font", "Global Font", "global-font.ttf")
    )

    private fun library(
        global: FontSelection = FontSelection.INHERIT,
        forceSystemFont: Boolean = false,
        fonts: List<ImportedFont> = this.fonts
    ) = FontLibrary(fonts = fonts, global = global, forceSystemFont = forceSystemFont)

    @Test fun `no assignments and inheriting global resolve to system`() {
        val resolved = FontResolution.resolve(app = null, folder = null, library = library())
        assertEquals(ResolvedFont.SYSTEM, resolved)
    }

    @Test fun `global imported font applies when nothing overrides it`() {
        val resolved = FontResolution.resolve(
            app = null, folder = null,
            library = library(global = FontSelection.imported("global-font"))
        )
        assertEquals(ResolvedFont.imported("global-font"), resolved)
    }

    @Test fun `folder font beats global font`() {
        val resolved = FontResolution.resolve(
            app = null,
            folder = FontSelection.imported("folder-font"),
            library = library(global = FontSelection.imported("global-font"))
        )
        assertEquals(ResolvedFont.imported("folder-font"), resolved)
    }

    @Test fun `app font beats folder and global fonts`() {
        val resolved = FontResolution.resolve(
            app = FontSelection.imported("app-font"),
            folder = FontSelection.imported("folder-font"),
            library = library(global = FontSelection.imported("global-font"))
        )
        assertEquals(ResolvedFont.imported("app-font"), resolved)
    }

    @Test fun `explicit app system selection beats folder and global fonts`() {
        val resolved = FontResolution.resolve(
            app = FontSelection.SYSTEM,
            folder = FontSelection.imported("folder-font"),
            library = library(global = FontSelection.imported("global-font"))
        )
        assertEquals(ResolvedFont.SYSTEM, resolved)
    }

    @Test fun `explicit folder system selection beats global font`() {
        val resolved = FontResolution.resolve(
            app = null,
            folder = FontSelection.SYSTEM,
            library = library(global = FontSelection.imported("global-font"))
        )
        assertEquals(ResolvedFont.SYSTEM, resolved)
    }

    @Test fun `inherit falls through every level to system`() {
        val resolved = FontResolution.resolve(
            app = FontSelection.INHERIT,
            folder = FontSelection.INHERIT,
            library = library(global = FontSelection.INHERIT)
        )
        assertEquals(ResolvedFont.SYSTEM, resolved)
    }

    @Test fun `removed app font falls through to folder font`() {
        val resolved = FontResolution.resolve(
            app = FontSelection.imported("deleted-font"),
            folder = FontSelection.imported("folder-font"),
            library = library(global = FontSelection.imported("global-font"))
        )
        assertEquals(ResolvedFont.imported("folder-font"), resolved)
    }

    @Test fun `removed folder font falls through to global font`() {
        val resolved = FontResolution.resolve(
            app = null,
            folder = FontSelection.imported("deleted-font"),
            library = library(global = FontSelection.imported("global-font"))
        )
        assertEquals(ResolvedFont.imported("global-font"), resolved)
    }

    @Test fun `removed global font resolves to system`() {
        val resolved = FontResolution.resolve(
            app = null, folder = null,
            library = library(global = FontSelection.imported("deleted-font"))
        )
        assertEquals(ResolvedFont.SYSTEM, resolved)
    }

    @Test fun `corrupt font file treated as missing and falls through`() {
        // isUsable models the on-disk/Typeface validation the Android layer performs.
        val resolved = FontResolution.resolve(
            app = FontSelection.imported("app-font"),
            folder = FontSelection.imported("folder-font"),
            library = library(),
            isUsable = { id -> id != "app-font" }
        )
        assertEquals(ResolvedFont.imported("folder-font"), resolved)
    }

    @Test fun `everything corrupt resolves to system without throwing`() {
        val resolved = FontResolution.resolve(
            app = FontSelection.imported("app-font"),
            folder = FontSelection.imported("folder-font"),
            library = library(global = FontSelection.imported("global-font")),
            isUsable = { false }
        )
        assertEquals(ResolvedFont.SYSTEM, resolved)
    }

    @Test fun `use system font escape hatch overrides every assignment`() {
        val resolved = FontResolution.resolve(
            app = FontSelection.imported("app-font"),
            folder = FontSelection.imported("folder-font"),
            library = library(global = FontSelection.imported("global-font"), forceSystemFont = true)
        )
        assertEquals(ResolvedFont.SYSTEM, resolved)
    }

    @Test fun `resolution never consults folder when app decides`() {
        val resolved = FontResolution.resolve(
            app = FontSelection.imported("app-font"),
            folder = FontSelection.SYSTEM,
            library = library()
        )
        assertEquals(ResolvedFont.imported("app-font"), resolved)
    }
}
