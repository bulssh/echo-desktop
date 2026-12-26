package dev.echodesktop.app.ui.player

import kotlin.test.Test
import kotlin.test.assertEquals

class SidePanelTabTest {
    @Test
    fun `a station or a video offers no lyrics and shows its queue instead`() {
        assertEquals(listOf(SidePanelTab.Queue, SidePanelTab.Info), SidePanelTab.offered(noLyrics = true))
        assertEquals(SidePanelTab.Queue, SidePanelTab.Lyrics.shownFor(noLyrics = true))
        assertEquals(SidePanelTab.Info, SidePanelTab.Info.shownFor(noLyrics = true))
    }

    @Test
    fun `a song keeps the tab that was chosen`() {
        assertEquals(SidePanelTab.entries.toList(), SidePanelTab.offered(noLyrics = false))
        for (tab in SidePanelTab.entries) assertEquals(tab, tab.shownFor(noLyrics = false))
    }
}
