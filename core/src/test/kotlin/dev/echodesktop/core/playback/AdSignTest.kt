package dev.echodesktop.core.playback

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AdSignTest {
    @Test
    fun `adverts are recognised in what stations send`() {
        val preroll = "StreamTitle='';StreamUrl='';adw_ad='true';durationMilliseconds='30511';adId='0';insertionType='preroll';"
        assertEquals(AdSign(30_511), AdSign.inBlock(preroll))
        val between = "StreamTitle='35476 - 33020';StreamUrl='';adw_ad='true';durationMilliseconds='30093';adId='0';insertionType='midroll';"
        assertEquals(AdSign(30_093), AdSign.inBlock(between))
        assertEquals(AdSign(29_000), AdSign.inBlock("StreamTitle='Agency/30';StreamUrl='song_spot=\"T\" length=\"00:00:29\" unsID=\"-1\"';"))
        assertEquals(AdSign(), AdSign.inBlock("StreamTitle=' - text=\"\" song_spot=\"T\" MediaBaseId=\"0\"';"))
        for (title in listOf("AD", "Publicité", "Werbung in SWR1", "Spot Block", "*** Werbung", "Advert: - Live365 - Advertisement", "ad|main - Commercial Break - http://x", "AIS30 - 124580418-157977")) {
            assertEquals(AdSign(), AdSign.inTitle(title), title)
        }
    }

    @Test
    fun `songs and names of stations are not adverts`() {
        for (title in listOf(
            "", "Ada - Paper Boats", "Ad - Low Tide", "Pub Song", "The Ads - Live", "ADA - Low Tide", "Harbour 1 - La radio libre",
            "The Lanterns - text=\"Paper Boats\" song_spot=\"M\" MediaBaseId=\"1\"", "nrjaudio_680809 - nrjaudio_680809", "L'addition - Pub", "Commercial Road", "Commercial-free - Listener-supported",
        )) assertNull(AdSign.inTitle(title), title)
        assertNull(AdSign.inBlock("StreamTitle='Don't - Ad';StreamUrl='';adw_ad='false';"))
    }

    @Test
    fun `a sign goes through a title`() {
        assertEquals(AdSign(30_511), AdSign.of(AdSign.mark(AdSign(30_511), 3)))
        assertEquals(AdSign(), AdSign.of(AdSign.mark(AdSign(), 4)))
    }
}
