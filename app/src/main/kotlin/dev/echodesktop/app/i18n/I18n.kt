package dev.echodesktop.app.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** User-interface languages. English strings are the keys; missing entries stay in English. */
object I18n {
    /** The system locale, captured before any language choice replaces the default. */
    private val systemLocale: Locale = Locale.getDefault()

    val languages = listOf("system" to "System", "en" to "English", "fr" to "Français")

    /** Observed by Compose: changing it updates the interface immediately. */
    var language by mutableStateOf(resolve("system"))
        private set

    /**
     * Also makes [choice] the default locale, so that extensions which localise their own texts
     * (such as the Plex extension) follow the interface language.
     */
    fun select(choice: String) {
        language = resolve(choice)
        Locale.setDefault(if (choice == "system") systemLocale else Locale.forLanguageTag(choice))
    }

    private fun resolve(choice: String) = if (choice == "system") systemLocale.language else choice

    fun tr(text: String): String = if (language == "fr") French[text] ?: text else text
}

fun tr(text: String) = I18n.tr(text)

/** Translates [template] then fills its `{}` placeholders in order with [args]. */
fun tr(template: String, vararg args: Any?): String {
    var i = 0
    return Regex("\\{}").replace(I18n.tr(template)) { Regex.escapeReplacement(args.getOrNull(i++)?.toString() ?: "") }
}

const val KEY_LANGUAGE = "language"

/** Picks the singular or plural template for [count] (French counts 0 and 1 as singular), then translates it. */
fun trCount(count: Number, singular: String, plural: String): String {
    val n = count.toLong()
    val one = if (I18n.language == "fr") n <= 1 else n == 1L
    return tr(if (one) singular else plural, count)
}
