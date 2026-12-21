package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ElysiumFirstRunIntroTest {
    @Test fun `intro ends with an explicit launcher mode choice`() {
        assertEquals(4, ElysiumFirstRunIntro.pages.size)
        assertEquals("Your home should feel like yours.", ElysiumFirstRunIntro.pages[0].title)
        assertEquals("Choose your home", ElysiumFirstRunIntro.pages.last().title)
        assertEquals(ElysiumIntroArtwork.MODE_SELECTION, ElysiumFirstRunIntro.pages.last().artwork)
    }

    @Test fun `entrance pages contain no decorative symbols`() {
        assertTrue(ElysiumFirstRunIntro.pages.all { it.symbol.isEmpty() })
    }

    @Test fun `transparent Elysium logo appears only above welcome`() {
        assertEquals(1, ElysiumFirstRunIntro.pages.count { it.artwork == ElysiumIntroArtwork.ELYSIUM_LOGO })
        assertEquals("Welcome to Elysium", ElysiumFirstRunIntro.pages[2].title)
    }

    @Test fun `feature page explains the launcher plainly`() {
        val featurePage = ElysiumFirstRunIntro.pages[1]
        assertEquals("Everything you need. Only when you need it.", featurePage.title)
        assertEquals(
            "Use gestures, workspaces, widgets, folders, and Sideblade without crowding your home screen.",
            featurePage.body,
        )
    }

    @Test fun `only final page enters launcher`() {
        assertFalse(ElysiumFirstRunIntro.isFinalPage(0))
        assertFalse(ElysiumFirstRunIntro.isFinalPage(1))
        assertFalse(ElysiumFirstRunIntro.isFinalPage(2))
        assertTrue(ElysiumFirstRunIntro.isFinalPage(3))
    }

    @Test fun `intro only shows until completed`() {
        assertTrue(ElysiumFirstRunIntro.shouldShow(completed = false))
        assertFalse(ElysiumFirstRunIntro.shouldShow(completed = true))
    }
}
