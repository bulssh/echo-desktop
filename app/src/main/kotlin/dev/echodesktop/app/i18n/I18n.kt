package dev.echodesktop.app.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.util.Locale

/** User-interface languages. English strings are the keys; missing entries stay in English. */
object I18n {
    /** The system locale, captured before any language choice replaces the default. */
    private val systemLocale: Locale = Locale.getDefault()

    val languages: List<Pair<String, String>> = listOf(
        "system" to "System", "en" to "English", "fr" to "Français",
        "id" to "Bahasa Indonesia", "ms" to "Bahasa Melayu", "ca" to "Català", "cs" to "Čeština", "da" to "Dansk", "de" to "Deutsch", "es" to "Español", "fil" to "Filipino",
        "hi-Latn" to "Hinglish", "it" to "Italiano", "lv" to "Latviešu", "hu" to "Magyar", "nl" to "Nederlands", "nb" to "Norsk bokmål", "pl" to "Polski",
        "pt" to "Português", "pt-BR" to "Português (Brasil)", "ro" to "Română", "sk" to "Slovenčina", "fi" to "Suomi", "sv" to "Svenska",
        "vi" to "Tiếng Việt", "tr" to "Türkçe", "el" to "Ελληνικά", "be" to "Беларуская", "be-Latn" to "Biełaruskaja", "ru" to "Русский", "sr" to "Српски",
        "uk" to "Українська", "he" to "עברית", "ar" to "العربية", "fa" to "فارسی", "sa" to "संस्कृतम्", "hi" to "हिन्दी", "as" to "অসমীয়া", "bn" to "বাংলা",
        "ta" to "தமிழ்", "si" to "සිංහල", "th" to "ไทย", "ko" to "한국어", "ja" to "日本語", "zh-CN" to "简体中文", "zh-TW" to "繁體中文",
    )
    private val codes = languages.map { it.first }.toSet() - "system"

    /** Observed by Compose: changing it updates the interface immediately. */
    var language by mutableStateOf(resolve("system"))
        private set

    /**
     * Also makes [choice] the default locale, so that extensions which localise their own texts
     * (such as the Plex extension) follow the interface language.
     */
    fun select(choice: String) {
        language = resolve(choice)
        Locale.setDefault(if (choice == "system") systemLocale else localeOf(choice))
    }

    /** Locale of the interface, for sizes, percentages and dates. */
    val locale: Locale get() = if (language == "en") Locale.US else localeOf(language)

    /** With 0-9 digits everywhere: numbers also end up in links and file names. */
    private fun localeOf(code: String): Locale =
        Locale.Builder().setLanguageTag(code).setUnicodeLocaleKeyword("nu", "latn").build()

    val isRightToLeft: Boolean get() = language == "ar" || language == "fa" || language == "he"

    private fun resolve(choice: String) = if (choice == "system") closest(systemLocale) else choice.takeIf { it in codes } ?: "en"

    /** The language Echo speaks that is nearest to [locale]; English when there is none. */
    internal fun closest(locale: Locale): String = when (val language = locale.language) {
        "zh" -> if (locale.script == "Hant" || (locale.script.isEmpty() && locale.country in TRADITIONAL)) "zh-TW" else "zh-CN"
        "hi", "be" -> if (locale.script == "Latn") "$language-Latn" else language
        "no", "nn" -> "nb"
        "tl" -> "fil"
        "iw" -> "he"
        "in" -> "id"
        "pt" -> if (locale.country == "BR") "pt-BR" else "pt"
        else -> language.takeIf { it in codes } ?: "en"
    }

    private val TRADITIONAL = setOf("TW", "HK", "MO")
    private val loaded = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()

    /** Texts of [code], read from the application the first time they are needed. */
    internal fun texts(code: String): Map<String, String> = when (code) {
        "en" -> emptyMap()
        "fr" -> French
        else -> loaded.getOrPut(code) {
            runCatching {
                val file = checkNotNull(I18n::class.java.getResource("/i18n/$code.json")) { "No texts for $code" }
                Json.decodeFromString<Map<String, String>>(file.readText())
            }.onFailure { LoggerFactory.getLogger(I18n::class.java).warn("Cannot read the texts of {}", code, it) }.getOrDefault(emptyMap())
        }
    }

    /**
     * Texts worded by the parts of Echo that know no language: they come with their values already
     * filled in ("The extension 'x' is …"), so the matching template is found again here.
     */
    fun message(text: String): String {
        PLAIN[text]?.let { return tr(it) }
        texts(language)[text]?.let { return it }
        for ((template, pattern) in filledIn) {
            val values = pattern.matchEntire(text)?.groupValues?.drop(1) ?: continue
            val pieces = tr(template).split("{}")
            return pieces.first() + values.zip(pieces.drop(1)) { value, piece -> message(value) + piece }.joinToString("")
        }
        return text
    }

    /** The words of libmpv for what a listener can meet. */
    private val PLAIN = mapOf(
        "loading failed" to "This track could not be loaded",
        "audio output initialization failed" to "No sound output is available",
        "no audio or video data played" to "This file has no sound",
        "unrecognized file format" to "Echo cannot read this format",
    )

    private val filledIn = listOf(
        "Extension updates available: {}", "Extension '{}' is not installed", "The extension '{}' is disabled or not installed",
        "Download of \"{}\" failed: {}", "File not found: {}", "Server answered HTTP {}",
        "Not enough free space on the disk ({} MB left). Free some space, then retry the download.",
    ).map { template -> template to Regex(template.split("{}").joinToString("(.*)") { Regex.escape(it) }, RegexOption.DOT_MATCHES_ALL) }

    fun tr(text: String): String = texts(language)[text] ?: text
}

fun tr(text: String) = I18n.tr(text)

/** Both braces are escaped: Android refuses a lone one. */
private val HOLE = Regex("""\{\}""")

/** Translates [template] then fills its `{}` placeholders in order with [args]. */
fun tr(template: String, vararg args: Any?): String {
    var i = 0
    return HOLE.replace(I18n.tr(template)) { args.getOrNull(i++)?.toString() ?: "" }
}

const val KEY_LANGUAGE = "language"

/** Picks the singular or plural template for [count] (French and Brazilian Portuguese count 0 and 1 as singular), then translates it. */
fun trCount(count: Number, singular: String, plural: String): String {
    val n = count.toLong()
    val one = if (I18n.language == "fr" || I18n.language == "pt-BR") n <= 1 else n == 1L
    return tr(if (one) singular else plural, count)
}
