package com.tmwrath.elysiumhome

import org.junit.Assert.assertEquals
import org.junit.Test

class ElysiumIntroSessionTest {
    @Test fun `advancing walks every page in order`() {
        val session = ElysiumIntroSession()
        ElysiumFirstRunIntro.pages.indices.drop(1).forEach { expected ->
            assertEquals(ElysiumIntroAction.ShowPage(expected), session.advance())
        }
        assertEquals(ElysiumFirstRunIntro.pages.lastIndex, session.pageIndex)
    }

    @Test fun `selecting a mode refreshes the selection in place without rendering another page`() {
        val session = ElysiumIntroSession()
        repeat(ElysiumFirstRunIntro.pages.lastIndex) { session.advance() }

        val action = session.selectMode(ElysiumFirstRunIntro.MODE_SIMPLE)

        assertEquals(ElysiumIntroAction.RefreshModeSelection, action)
        assertEquals(ElysiumFirstRunIntro.pages.lastIndex, session.pageIndex)
    }

    @Test fun `mode selection is ignored before the final page`() {
        val session = ElysiumIntroSession()
        assertEquals(ElysiumIntroAction.Ignored, session.selectMode(ElysiumFirstRunIntro.MODE_SIMPLE))
    }

    @Test fun `final page advance is blocked until a mode is chosen`() {
        val session = ElysiumIntroSession()
        repeat(ElysiumFirstRunIntro.pages.lastIndex) { session.advance() }
        assertEquals(ElysiumIntroAction.Ignored, session.advance())
    }

    @Test fun `final page advance completes with the chosen mode`() {
        val session = ElysiumIntroSession()
        repeat(ElysiumFirstRunIntro.pages.lastIndex) { session.advance() }
        session.selectMode(ElysiumFirstRunIntro.MODE_SIMPLE)
        assertEquals(ElysiumIntroAction.Complete(ElysiumFirstRunIntro.MODE_SIMPLE), session.advance())
    }

    @Test fun `reselecting a mode replaces the earlier choice`() {
        val session = ElysiumIntroSession()
        repeat(ElysiumFirstRunIntro.pages.lastIndex) { session.advance() }
        session.selectMode(ElysiumFirstRunIntro.MODE_SIMPLE)
        session.selectMode(ElysiumFirstRunIntro.MODE_NORMAL)
        assertEquals(ElysiumIntroAction.Complete(ElysiumFirstRunIntro.MODE_NORMAL), session.advance())
    }
}
