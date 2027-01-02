package dev.echodesktop.app.captions

import dev.echodesktop.app.i18n.I18n
import dev.echodesktop.core.playback.LiveSound
import dev.echodesktop.core.playback.PlayerController
import dev.echodesktop.core.settings.KeyValueStore
import dev.echodesktop.voice.live.Captions
import dev.echodesktop.voice.live.LiveCaptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.io.IOException
import java.util.Locale

/** What the subtitles of a station are made with. [translateTo] is null for none; [missingBytes] have to be downloaded first. */
data class CaptionChoice(val language: SpokenLanguage, val translateTo: String?, val missingBytes: Long)

/** [progress] is that of the download that runs, between 0 and 1. */
data class CaptionDownload(val progress: Float? = null, val failed: Boolean = false)

/** Subtitles of the station that plays: written only while somebody looks at them. */
class StationCaptions(
    private val player: PlayerController, private val sound: LiveSound, val parts: CaptionParts,
    private val settings: KeyValueStore, private val scope: CoroutineScope,
) {
    private val log = LoggerFactory.getLogger(StationCaptions::class.java)
    private val captions = LiveCaptions()
    private val filesChanged = MutableStateFlow(0)
    private val _download = MutableStateFlow(CaptionDownload())
    val download: StateFlow<CaptionDownload> = _download.asStateFlow()
    private var fetching: Job? = null

    private class Station(val id: String, val country: String?)
    private fun station() = player.state.value.current?.track?.let { Station(it.id, it.subtitle?.substringBefore(" · ")) }

    /** The language chosen for a station, else the one of its country, else the one of Echo. */
    private fun languageOf(station: Station?): SpokenLanguage {
        station?.let { SpokenLanguage.of(settings.getString(KEY_LANGUAGE + it.id)) }?.let { return it }
        val own = SpokenLanguage.of(I18n.locale.language)
        val spoken = station?.country?.let { country -> SpokenLanguage.entries.filter { l -> l.countries.any { region(it, I18n.locale) == country || region(it, Locale.ENGLISH) == country } } }.orEmpty()
        return own?.takeIf { it in spoken } ?: spoken.firstOrNull() ?: own ?: SpokenLanguage.English
    }

    private fun region(code: String, locale: Locale) = Locale.Builder().setRegion(code).build().getDisplayCountry(locale)

    private fun choose(): CaptionChoice {
        val language = languageOf(station())
        val to = settings.getString(KEY_TRANSLATE)?.takeIf { it.isNotEmpty() && it != language.code && parts.translations(language.code, it) != null }
        return CaptionChoice(language, to, parts.missing(language, models(language, to)))
    }

    private fun models(language: SpokenLanguage, to: String?) = to?.let { parts.translations(language.code, it) }.orEmpty()

    val choice: Flow<CaptionChoice> = combine(player.state.map { it.current?.track?.id }.distinctUntilChanged(), settings.changes, filesChanged) { _, _, _ -> choose() }.distinctUntilChanged()

    fun setLanguage(language: SpokenLanguage) { station()?.let { settings.putString(KEY_LANGUAGE + it.id, language.code) } }

    /** [to] null for no translation. */
    fun setTranslation(to: String?) = settings.putString(KEY_TRANSLATE, to.orEmpty())

    /** Downloads what [choice] lacks. */
    fun fetch(choice: CaptionChoice) {
        if (fetching?.isActive == true) return
        _download.value = CaptionDownload(0f)
        fetching = scope.launch(Dispatchers.IO) {
            val failed = try {
                parts.fetch(choice.language, models(choice.language, choice.translateTo), { !isActive }) { p -> _download.value = CaptionDownload(p) }
                false
            } catch (e: IOException) {
                if (isActive) log.warn("The subtitles cannot be downloaded: {}", e.toString())
                isActive
            }
            _download.value = CaptionDownload(failed = failed)
            filesChanged.value++
        }
    }

    fun stopFetching() { fetching?.cancel() }

    fun removeAll() { stopFetching(); parts.remove(); filesChanged.value++ }

    private val _unreadable = MutableStateFlow(false)
    /** The sound of the station gives nothing to write. */
    val unreadable: StateFlow<Boolean> = _unreadable.asStateFlow()

    /** What is said, written once for all who look. A short absence loses nothing; a longer one gives the memory back. */
    val said: SharedFlow<Captions> = follow().shareIn(scope, SharingStarted.WhileSubscribed(ABSENCE_MS, 0), 1)

    /** As long as this is collected and the models are there. A connection that ends is taken up again. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun follow(): Flow<Captions> = combine(player.liveSource, choice) { source, choice -> source to choice }.flatMapLatest { (source, choice) ->
        if (source == null || choice.missingBytes > 0) flow { emit(Captions()) }
        else flow {
            emit(Captions())
            while (true) {
                val pieces = sound.listen(source).onEach { _unreadable.value = false }
                emitAll(captions.follow(pieces, parts.speech(choice.language), models(choice.language, choice.translateTo).map(parts::translation)).catch { log.warn("The subtitles stopped", it) })
                _unreadable.value = true
                delay(AGAIN_MS)
            }
        }.onStart { _unreadable.value = false }
    }

    private companion object {
        const val AGAIN_MS = 5_000L
        const val ABSENCE_MS = 5_000L
        const val KEY_LANGUAGE = "captions_language:"
        const val KEY_TRANSLATE = "captions_translate"
    }
}
