package dev.echodesktop.app.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** User-interface languages. English strings are the keys; missing entries stay in English. */
object I18n {
    val languages = listOf("system" to "System", "en" to "English", "fr" to "Français")

    /** Observed by Compose: changing it updates the interface immediately. */
    var language by mutableStateOf(resolve("system"))
        private set

    fun select(choice: String) {
        language = resolve(choice)
    }

    private fun resolve(choice: String) = if (choice == "system") Locale.getDefault().language else choice

    fun tr(text: String): String = if (language == "fr") French[text] ?: text else text
}

fun tr(text: String) = I18n.tr(text)

/** Translates [template] then fills its `{}` placeholders in order with [args]. */
fun tr(template: String, vararg args: Any?): String {
    var i = 0
    return Regex("\\{}").replace(I18n.tr(template)) { Regex.escapeReplacement(args.getOrNull(i++)?.toString() ?: "") }
}

const val KEY_LANGUAGE = "language"
