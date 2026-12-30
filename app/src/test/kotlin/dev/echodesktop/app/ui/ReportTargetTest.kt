package dev.echodesktop.app.ui

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.Track
import dev.echodesktop.core.AppEvents.Subject
import dev.echodesktop.core.downloads.DownloadFailedException
import dev.echodesktop.core.downloads.NoDownloaderException
import org.junit.jupiter.api.Test
import java.net.UnknownHostException
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReportTargetTest {
    @Test
    fun `a report leads to the page that it is about`() {
        val album = Album("al", "First Album")
        assertEquals(Screen.Media("music", album), ReportTarget.of(Exception("416"), Subject.Item("music", Track("t", "Song", album = album))))
        assertEquals(Screen.Downloads, ReportTarget.of(DownloadFailedException("Song", UnknownHostException("host")), null))
        assertEquals(Screen.Extensions, ReportTarget.of(NoDownloaderException(), null))
        assertEquals(Screen.Extensions, ReportTarget.of(Subject.Extensions))
        assertEquals(Screen.ExtensionDetails(ExtensionType.MUSIC, "x"), ReportTarget.of(Subject.OneExtension(ExtensionType.MUSIC, "x")))
    }

    @Test
    fun `nothing is guessed when no page is concerned`() {
        assertNull(ReportTarget.of(IllegalStateException("?"), null))
        assertNull(ReportTarget.of(UnknownHostException("host"), null))
        assertNull(ReportTarget.of(Exception("416"), Subject.Item("music", Track("t", "Song"))))
    }
}
