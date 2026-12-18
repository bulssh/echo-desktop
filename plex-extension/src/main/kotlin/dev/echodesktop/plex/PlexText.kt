package dev.echodesktop.plex

import java.util.Locale

/**
 * Text shown to the user, in English or in French. Echo sets the default locale to the language
 * chosen in its settings, so the extension follows the interface language.
 */
internal fun t(english: String, french: String): String =
    if (Locale.getDefault().language == "fr") french else english
