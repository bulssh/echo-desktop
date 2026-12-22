package dev.echodesktop.app.ui

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import dev.echodesktop.app.AppContainer
import dev.echodesktop.app.builtin.OfflineExtension
import dev.echodesktop.app.i18n.I18n
import dev.echodesktop.app.telemetry.AppTelemetry
import dev.echodesktop.core.AppPaths
import dev.echodesktop.core.security.KeyFileCipher
import kotlinx.coroutines.runBlocking
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Pictures of the README (docs/screenshots): the real interface in French, playing a library whose
 * artists, titles, lyrics and covers are all invented and generated here.
 * Run with `./gradlew :app:test --tests '*ReadmeShotsTest*' -Pecho.readmeShots=<folder>` (needs libmpv
 * and an audio output); skipped in the normal test run.
 */
@EnabledIfSystemProperty(named = "echo.readmeShots", matches = ".+")
class ReadmeShotsTest {
    private class DemoAlbum(val artist: String, val title: String, val genre: String, val design: Int, val colors: List<Int>, vararg val tracks: String)

    private val albums = listOf(
        DemoAlbum("Les Marées Lentes", "Phare de minuit", "Pop", 0, listOf(0x1B1464, 0xE84A5F, 0xFFC15E),
            "Dernier ferry", "Phare de minuit", "Sel et cendre", "La digue", "Retour au port", "Corne de brume"),
        DemoAlbum("Ada Verrier", "Serre chaude", "Folk", 1, listOf(0x0B3D2E, 0x3FA34D, 0xF4E8C1), "Fougères", "Pluie tiède", "Verrière", "Orangerie"),
        DemoAlbum("Kilomètre Zéro", "Autoroutes imaginaires", "Électro", 2, listOf(0x240046, 0xC77DFF, 0xFF9E00), "Péage", "Aire de repos", "Néons", "Bande d'arrêt"),
        DemoAlbum("Orchestre Papier", "Pliages", "Classique", 3, listOf(0xF1E3D3, 0xD1495B, 0x30638E), "Grue", "Cocotte", "Avion", "Lanterne"),
        DemoAlbum("Nil Ostara", "Cartes du ciel", "Ambient", 4, listOf(0x03045E, 0x0096C7, 0xCAF0F8), "Zénith", "Parallaxe", "Équinoxe", "Nadir"),
        DemoAlbum("Radio Tilleul", "Dimanche long", "Jazz", 5, listOf(0x5F0F40, 0xFB8B24, 0xFFE8D6), "Café noir", "Volets clos", "Sieste", "Vaisselle"),
        DemoAlbum("Les Marées Lentes", "Estran", "Pop", 4, listOf(0x2D3142, 0xEF8354, 0xFFE5D4), "Galets", "Laisse de mer", "Brume", "Balise"),
        DemoAlbum("Milo Garance", "Vélo de nuit", "Pop", 5, listOf(0x0A2342, 0x2CA58D, 0xF7F06D), "Dynamo", "Descente", "Pavés", "Feu vert"),
        DemoAlbum("Kilomètre Zéro", "Rond-point", "Électro", 1, listOf(0x10002B, 0xF72585, 0x4CC9F0), "Première sortie", "Giratoire", "Priorité", "Demi-tour"),
        DemoAlbum("Ada Verrier", "Herbier", "Folk", 3, listOf(0xE9F5DB, 0x718355, 0xBC6C25), "Coquelicot", "Trèfle", "Mousse", "Ortie"),
        DemoAlbum("Studio Boréal", "Banquise", "Ambient", 0, listOf(0x001219, 0x0A9396, 0xE9D8A6), "Floe", "Aurore", "Dérive", "Dégel"),
        DemoAlbum("Radio Tilleul", "Bal de quartier", "Jazz", 2, listOf(0x370617, 0xF48C06, 0xFFF3B0), "Lampions", "Buvette", "Valse", "Dernier tour"),
    )

    private val lyrics = listOf(
        "Le quai s'endort sous les lampadaires", "On a rangé la mer dans un tiroir", "Il reste un peu de sel sur les pierres",
        "Et ton prénom dans le brouillard", "Phare de minuit, tourne encore", "Garde la nuit loin du bord",
        "Un tour pour toi, un tour pour le port", "Phare de minuit, tourne encore", "Les filets sèchent sur la jetée",
        "Le vent recompte les bateaux", "Demain la mer aura oublié", "Mais la lumière reste là-haut",
    )

    @Test
    fun renderReadmePictures() {
        val out = File(System.getProperty("echo.readmeShots")).apply { mkdirs() }
        val root = Files.createTempDirectory("echo-readme").toFile()
        val music = File(root, "Musique").apply { mkdirs() }
        val paths = AppPaths(File(root, "data"), music).create()
        val files = albums.flatMapIndexed { i, album -> writeAlbum(music, album, i) }
        AppTelemetry.install(paths, emptyList(), System.currentTimeMillis())
        val container = AppContainer(paths, KeyFileCipher(File(paths.settings, "data.key")))
        AppTelemetry.connect(container)
        container.settings.app.putString(dev.echodesktop.app.i18n.KEY_LANGUAGE, "fr")
        I18n.select("fr")
        container.start()
        container.audio.setEffects(container.audio.effects.value.copy(visualizer = true))
        Thread.sleep(4_000)
        container.extensions.select(container.extensions.music.value.first { it.id == OfflineExtension.ID })
        val offline = container.builtins.offline.value as OfflineExtension
        val tracks = runBlocking { offline.ensureScanned(force = true); files.take(9).mapNotNull { offline.trackForFile(it) } }
        val player = checkNotNull(container.player) { "libmpv is missing" }
        player.play(OfflineExtension.ID, tracks, 1)
        Thread.sleep(3_000)

        val navigator = Navigator()
        val actions = AppActions(container, navigator)
        val theme = ThemeStore(container.settings.app)
        val history = SearchHistory(container.settings.app)
        fun shot(name: String, click: Offset? = null, scroll: Float = 0f) {
            player.seekTo(LYRICS_START_MS + 3 * LYRICS_GAP_MS)
            val scene = ImageComposeScene(WIDTH * SCALE, HEIGHT * SCALE, Density(SCALE.toFloat())) {
                EchoTheme(theme.settings.value, true) { App(container, navigator, actions, theme, history) }
            }
            try {
                val start = System.nanoTime()
                fun frames(count: Int): Image {
                    var image = scene.render(System.nanoTime() - start)
                    repeat(count) { Thread.sleep(FRAME_GAP_MS); image = scene.render(System.nanoTime() - start) }
                    return image
                }
                frames(FRAMES)
                click?.let {
                    val at = it * SCALE.toFloat()
                    listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release).forEach { type -> scene.sendPointerEvent(type, at); frames(1) }
                    scene.sendPointerEvent(PointerEventType.Move, Offset(2f, 2f))
                }
                if (scroll != 0f) scene.sendPointerEvent(PointerEventType.Scroll, Offset(WIDTH * SCALE / 2f, HEIGHT * SCALE / 2f), Offset(0f, scroll))
                val image = frames(FRAMES)
                File(out, "$name.jpg").writeBytes(requireNotNull(image.encodeToData(EncodedImageFormat.JPEG, 88)).bytes)
            } finally {
                scene.close()
            }
        }
        fun open(screen: Screen) = Snapshot.withMutableSnapshot { navigator.root(screen) }

        shot("Accueil")
        open(Screen.Media(OfflineExtension.ID, checkNotNull(tracks.first().album)))
        shot("Album")
        open(Screen.Settings)
        shot("Effets-audio", scroll = 82f)
        open(Screen.Home)
        theme.setMode(ThemeMode.Light)
        shot("Theme-clair")
        theme.setMode(ThemeMode.Glass)
        actions.nowPlayingOpen.value = true
        shot("Paroles", click = LYRICS_TAB)
        container.close()
    }

    private fun writeAlbum(music: File, album: DemoAlbum, index: Int): List<File> {
        val folder = File(music, "%02d".format(index)).apply { mkdirs() }
        ImageIO.write(cover(album), "png", File(folder, "cover.png"))
        return album.tracks.mapIndexed { n, title ->
            val file = File(folder, "%02d %s.wav".format(n + 1, title))
            file.writeBytes(tone(seconds = 170 + (index * 37 + n * 23) % 90, pitch = 110.0 + 20 * index))
            val audio = AudioFileIO.read(file)
            val tag = audio.tagOrCreateAndSetDefault
            tag.setField(FieldKey.TITLE, title)
            tag.setField(FieldKey.ARTIST, album.artist)
            tag.setField(FieldKey.ALBUM_ARTIST, album.artist)
            tag.setField(FieldKey.ALBUM, album.title)
            tag.setField(FieldKey.GENRE, album.genre)
            tag.setField(FieldKey.TRACK, "${n + 1}")
            audio.commit()
            if (title == album.title) File(folder, file.nameWithoutExtension + ".lrc").writeText(lrc())
            file.setLastModified(FIRST_DATE_MS - (n * 100L + index) * 60_000)
            file
        }
    }

    private fun lrc() = lyrics.mapIndexed { i, line ->
        val s = (LYRICS_START_MS + i * LYRICS_GAP_MS) / 1000
        "[%02d:%02d.00]%s".format(s / 60, s % 60, line)
    }.joinToString("\n")

    /** Pulsing chord, so that the visualiser has something to draw. */
    private fun tone(seconds: Int, pitch: Double, rate: Int = 8_000): ByteArray {
        val size = rate * seconds
        val b = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + size).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate).putShort(1).putShort(8)
        b.put("data".toByteArray()).putInt(size)
        for (i in 0 until size) {
            val t = i.toDouble() / rate
            val beat = 0.35 + 0.65 * abs(sin(PI * t * 1.7) * sin(PI * t * 0.6))
            val chord = listOf(1.0, 1.25, 1.5, 4.0, 9.0).sumOf { sin(2 * PI * pitch * it * t) } / 5
            b.put((128 + 100 * beat * chord).toInt().toByte())
        }
        return b.array()
    }

    private fun cover(album: DemoAlbum): BufferedImage {
        val image = BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val (back, main, light) = album.colors.map(::Color)
        val s = SIZE.toDouble()
        g.paint = GradientPaint(0f, 0f, back, 0f, SIZE.toFloat(), mix(back, main, 0.35))
        g.fillRect(0, 0, SIZE, SIZE)
        when (album.design) {
            0 -> { // sun behind layered hills
                g.paint = GradientPaint(0f, SIZE * 0.2f, light, 0f, SIZE * 0.75f, main)
                g.fill(Ellipse2D.Double(s * 0.24, s * 0.2, s * 0.52, s * 0.52))
                for (i in 0..3) wave(g, mix(main, back, 0.35 + 0.2 * i), s * (0.58 + 0.1 * i), s * 0.05, 1.1 + 0.4 * i, i * 1.7)
            }
            1 -> for (i in 9 downTo 1) { // rings
                g.color = if (i % 2 == 0) mix(back, main, i / 10.0) else mix(light, main, i / 10.0)
                val r = s * 0.075 * i
                g.fill(Ellipse2D.Double(s * 0.62 - r, s * 0.42 - r, 2 * r, 2 * r))
            }
            2 -> { // road to the horizon
                g.paint = GradientPaint(0f, SIZE * 0.12f, light, 0f, SIZE * 0.5f, main)
                g.fill(Arc2D.Double(s * 0.22, s * 0.2, s * 0.56, s * 0.56, 0.0, 180.0, Arc2D.PIE))
                g.color = main
                g.stroke = BasicStroke(5f)
                for (i in -8..8) g.drawLine((s / 2 + i * s * 0.03).toInt(), (s * 0.48).toInt(), (s / 2 + i * s * 0.22).toInt(), SIZE)
                for (i in 0..7) { val y = (s * (0.48 + 0.52 * i * i / 49.0)).toInt(); g.drawLine(0, y, SIZE, y) }
            }
            3 -> for (y in 0..3) for (x in 0..3) { // folded paper
                val c = s / 4
                g.color = listOf(main, light, mix(main, back, 0.5), mix(light, back, 0.4))[(x * 3 + y * 5 + x * y) % 4]
                val flip = (x + y) % 2 == 0
                g.fill(Path2D.Double().apply {
                    moveTo(x * c, y * c); lineTo((x + 1) * c, (if (flip) y else y + 1) * c); lineTo((if (flip) x + 1 else x) * c, (y + 1) * c); closePath()
                })
            }
            4 -> { // moon over the sea
                g.color = light
                g.fill(Ellipse2D.Double(s * 0.55, s * 0.14, s * 0.26, s * 0.26))
                for (i in 0..6) wave(g, mix(main, back, i / 7.0), s * (0.5 + 0.075 * i), s * 0.022, 2.0 + 0.3 * i, i * 2.1)
            }
            else -> { // quarter circles
                val c = s / 3
                for (y in 0..2) for (x in 0..2) {
                    g.color = listOf(main, light, mix(main, light, 0.5))[(x + 2 * y) % 3]
                    val turn = (x * 2 + y) % 4
                    g.fill(Arc2D.Double(x * c - (if (turn == 0 || turn == 3) c else 0.0), y * c - (if (turn < 2) c else 0.0), 2 * c, 2 * c,
                        listOf(270.0, 180.0, 90.0, 0.0)[turn], 90.0, Arc2D.PIE))
                }
            }
        }
        g.dispose()
        return image
    }

    private fun wave(g: Graphics2D, color: Color, y: Double, height: Double, count: Double, phase: Double) {
        g.color = color
        g.fill(Path2D.Double().apply {
            moveTo(0.0, SIZE.toDouble())
            for (x in 0..SIZE step 4) lineTo(x.toDouble(), y + height * sin(phase + x * 2 * PI * count / SIZE))
            lineTo(SIZE.toDouble(), SIZE.toDouble()); closePath()
        })
    }

    private fun mix(a: Color, b: Color, t: Double) = Color(
        (a.red + (b.red - a.red) * t).toInt(), (a.green + (b.green - a.green) * t).toInt(), (a.blue + (b.blue - a.blue) * t).toInt(),
    )

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 800
        const val SCALE = 2
        const val SIZE = 720
        const val FRAMES = 14
        const val FRAME_GAP_MS = 120L
        const val FIRST_DATE_MS = 1_750_000_000_000L
        const val LYRICS_START_MS = 40_000L
        const val LYRICS_GAP_MS = 5_000L

        /** "Paroles" tab of the panel beside the full-window player, in a 1280 dp wide window. */
        val LYRICS_TAB = Offset(1008f, 32f)
    }
}
