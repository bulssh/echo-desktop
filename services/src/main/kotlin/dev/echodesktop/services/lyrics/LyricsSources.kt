package dev.echodesktop.services.lyrics

import dev.brahmkshatriya.echo.common.clients.ExtensionClient
import dev.brahmkshatriya.echo.common.models.ExtensionType
import dev.brahmkshatriya.echo.common.models.ImportType
import dev.brahmkshatriya.echo.common.models.Metadata

/** [id] is the one of the extension that reads the same service, so that its settings and its place carry over. */
internal fun lyricsMetadata(source: Class<out ExtensionClient>, id: String, name: String, description: String, site: String) = Metadata(
    className = source.name, path = "", importType = ImportType.BuiltIn, type = ExtensionType.LYRICS,
    id = id, name = name, version = "1.0.0", description = description, author = "Echo Desktop", repoUrl = site,
)

internal object SongTitle {
    private val NOISE = Regex("""\s*[(\[][^)\]]*\b(official|video|audio|lyrics?|visuali[sz]er|clip|hd|4k|remaster(ed)?)\b[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)

    /** Without what titles of videos add: "(Official Video)", "[Lyrics]"… */
    fun clean(title: String): String = NOISE.replace(title, "").trim()
}
