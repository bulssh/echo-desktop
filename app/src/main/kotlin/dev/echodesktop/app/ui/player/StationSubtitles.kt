package dev.echodesktop.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.echodesktop.app.captions.CaptionChoice
import dev.echodesktop.app.captions.SpokenLanguage
import dev.echodesktop.app.captions.StationCaptions
import dev.echodesktop.app.i18n.I18n
import dev.echodesktop.app.i18n.tr
import dev.echodesktop.app.ui.Corners
import dev.echodesktop.app.ui.TextSize
import dev.echodesktop.app.ui.components.LineIcons
import dev.echodesktop.app.ui.components.MenuText
import dev.echodesktop.app.ui.m3.MorphButton
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.voice.live.Caption
import dev.echodesktop.voice.live.Captions
import kotlinx.coroutines.delay
import java.util.Locale

/** Null where the stations have no subtitles. */
internal val LocalStationCaptions = staticCompositionLocalOf<StationCaptions?> { null }

/** What is said on the station, word after word as it is heard, with its translation if one is wanted. */
@Composable
internal fun StationSubtitles(player: PlayerController, captions: StationCaptions) = Column(Modifier.fillMaxSize()) {
    val choice by captions.choice.collectAsState(null)
    val now = choice ?: return@Column
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Languages(captions, now) }
    Box(Modifier.fillMaxSize()) {
        if (now.missingBytes > 0) MissingLanguage(captions, now) else {
            val engine by player.engineState.collectAsState()
            val said by remember(captions) { captions.follow() }.collectAsState(Captions())
            val unreadable by captions.unreadable.collectAsState()
            if (said.lines.isEmpty()) Note(
                when { engine.isPaused -> tr("Play the station to see its subtitles."); unreadable -> tr("The sound of this station cannot be read for subtitles."); else -> tr("Listening…") },
                tr("Songs and noise give no subtitles, or wrong ones."),
            )
            else Lines(player, said)
        }
    }
}

/** "French", in the language of Echo. */
private fun nameOf(code: String): String = inSentence(code).replaceFirstChar { it.titlecase(I18n.locale) }

private fun inSentence(code: String): String = Locale.forLanguageTag(code).getDisplayLanguage(I18n.locale)

@Composable
private fun Languages(captions: StationCaptions, choice: CaptionChoice) {
    Choice(nameOf(choice.language.code), tr("Language of the station"), SpokenLanguage.entries.map { it.code to nameOf(it.code) }, choice.language.code) { code -> SpokenLanguage.of(code)?.let(captions::setLanguage) }
    val targets = remember(choice.language, I18n.locale) {
        val own = I18n.locale.language
        captions.parts.targets.filter { it != choice.language.code }.map { it to nameOf(it) }.sortedWith(compareBy({ it.first != own }, { it.second }))
    }
    Choice(choice.translateTo?.let { tr("Translated into {}", inSentence(it)) } ?: tr("No translation"), tr("Translation"), listOf("" to tr("No translation")) + targets, choice.translateTo.orEmpty()) { captions.setTranslation(it.ifEmpty { null }) }
}

@Composable
private fun Choice(label: String, title: String, options: List<Pair<String, String>>, chosen: String, onChoice: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Box {
        MorphButton({ open = true }, title, height = 40.dp, container = colors.surfaceContainerHighest, content = colors.onSurface) {
            Text(label, Modifier.padding(start = 16.dp), fontSize = TextSize.Body, fontWeight = FontWeight.Bold, maxLines = 1)
            Icon(LineIcons.Down, null, Modifier.padding(start = 6.dp, end = 12.dp).size(16.dp))
        }
        DropdownMenu(open, onDismissRequest = { open = false }, Modifier.heightIn(max = 420.dp), shape = Corners.Pane, containerColor = colors.surfaceContainerHigh) {
            options.forEach { (code, name) -> DropdownMenuItem({ MenuText(name, if (code == chosen) FontWeight.Bold else FontWeight.Normal) }, onClick = { open = false; onChoice(code) }) }
        }
    }
}

/** The language was never used: its models come from their authors. */
@Composable
private fun MissingLanguage(captions: StationCaptions, choice: CaptionChoice) {
    val download by captions.download.collectAsState()
    Note(
        listOfNotNull(nameOf(choice.language.code), choice.translateTo?.let(::nameOf)).joinToString(" → "),
        if (download.failed) tr("The download failed. Check the connection and try again.") else tr("Subtitles are written on this computer: nothing that you hear leaves it."),
    ) {
        val progress = download.progress
        if (progress == null) MorphButton({ captions.fetch(choice) }, tr("Download"), height = 48.dp, container = MaterialTheme.colorScheme.primary, content = MaterialTheme.colorScheme.onPrimary, tooltip = false) {
            Text(tr("Download ({} MB)", (choice.missingBytes + 999_999) / 1_000_000), Modifier.padding(horizontal = 24.dp), fontWeight = FontWeight.Bold, maxLines = 1)
        } else {
            LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
            MorphButton(captions::stopFetching, tr("Cancel"), height = 40.dp, tooltip = false) { Text(tr("Cancel"), Modifier.padding(horizontal = 20.dp), maxLines = 1) }
        }
    }
}

@Composable
private fun Note(title: String, text: String, more: @Composable () -> Unit = {}) = Column(
    Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    more()
}

@Composable
private fun Lines(player: PlayerController, said: Captions) {
    val clock = remember(player) { StationClock { player.engineState.value.run { Triple(positionMs, isPaused || isBuffering, System.nanoTime()) } } }
    var position by remember { mutableStateOf(clock.now()) }
    // A few times per second is enough for words, and costs nothing between two of them.
    LaunchedEffect(clock) { while (true) { position = clock.now() + EARLY_MS; delay(STEP_MS) } }
    val shown by remember(said) { derivedStateOf { said.lines.takeWhile { it.startMs <= position }.takeLast(SHOWN) } }
    val current by remember(said) { derivedStateOf { shown.lastOrNull()?.let { line -> line.id to line.words.count { it.atMs <= position } } } }
    val list = rememberLazyListState()
    // The last line stays at the bottom, unless the listener went up to read.
    val last = shown.lastOrNull()
    LaunchedEffect(last?.id, last?.text, last?.translation) {
        val lastSeen = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        if (shown.isNotEmpty() && lastSeen >= shown.lastIndex - 2) { list.scrollToItem(shown.lastIndex); list.scrollBy(Float.MAX_VALUE) }
    }
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.Bottom)) {
        items(shown, key = { it.id }) { line -> Line(line, current?.takeIf { it.first == line.id }?.second) }
    }
}

/** [heard] words of the line were heard; null for the lines before the current one. */
@Composable
private fun Line(line: Caption, heard: Int?) {
    val colors = MaterialTheme.colorScheme
    val now = heard != null
    Column(
        Modifier.fillMaxWidth().clip(Corners.Card).then(if (now) Modifier.background(colors.primaryContainer) else Modifier).padding(horizontal = 16.dp, vertical = if (now) 14.dp else 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val ink = if (now) colors.onPrimaryContainer else colors.onSurface.copy(alpha = 0.7f)
        val text = if (heard == null) buildAnnotatedString { append(line.text) } else buildAnnotatedString {
            append(line.words.take(heard).joinToString(" ") { it.text })
            if (heard < line.words.size) withStyle(SpanStyle(ink.copy(alpha = 0.5f))) { append(line.words.drop(heard).joinToString(" ", prefix = if (heard > 0) " " else "") { it.text }) }
        }
        // The one that is read comes first: the translation, when there is one.
        val translation = line.translation
        Text(text, style = if (translation == null) big(now) else small(), color = if (translation == null) ink else ink.copy(alpha = ink.alpha * 0.8f))
        if (translation != null) Text(translation, style = big(now), color = ink)
    }
}

@Composable private fun big(now: Boolean) = MaterialTheme.typography.titleLarge.copy(fontSize = if (now) 24.sp else 20.sp, lineHeight = if (now) 32.sp else 27.sp, fontWeight = FontWeight.Bold, textDirection = TextDirection.Content)
@Composable private fun small() = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content)

private const val SHOWN = 60
private const val STEP_MS = 80L

/** The eye needs a moment to find a word. */
private const val EARLY_MS = 120L

/** Where the sound is, between two reports of the engine, which are a second apart for the stations. */
internal class StationClock(/** Position, whether it stands still, and the time in nanoseconds. */ private val engine: () -> Triple<Long, Boolean, Long>) {
    private var reported = -1L
    private var base = 0L
    private var at = 0L

    fun now(): Long {
        val (position, still, nanos) = engine()
        if (position != reported || still) { reported = position; base = position; at = nanos }
        return base + ((nanos - at) / 1_000_000).coerceIn(0, MOST_MS)
    }

    private companion object { const val MOST_MS = 1_500L }
}
