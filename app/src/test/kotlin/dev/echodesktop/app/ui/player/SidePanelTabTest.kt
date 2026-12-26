package dev.echodesktop.app.ui.player

import kotlin.test.Test
import kotlin.test.assertEquals

class SidePanelTabTest {
    @Test
    fun `a station offers no lyrics and shows its queue instead`() {
        assertEquals(listOf(SidePanelTab.Queue, SidePanelTab.Info), SidePanelTab.offered(station = true))
        assertEquals(SidePanelTab.Queue, SidePanelTab.Lyrics.shownFor(station = true))
        assertEquals(SidePanelTab.Info, SidePanelTab.Info.shownFor(station = true))
    }

    @Test
    fun `a song keeps the tab that was chosen`() {
        assertEquals(SidePanelTab.entries.toList(), SidePanelTab.offered(station = false))
        for (tab in SidePanelTab.entries) assertEquals(tab, tab.shownFor(station = false))
    }
}
