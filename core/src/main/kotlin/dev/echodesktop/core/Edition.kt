package dev.echodesktop.core

/**
 * Which Echo this is. The real one has no edition name; a trial one, set by `app.edition` in gradle.properties,
 * is installed beside it with its own name, folder and settings, and leaves the links and the start of Windows to it.
 */
object Edition {
    private val trial: String? = System.getProperty("echo.edition")?.takeIf { it.isNotBlank() }

    val isMain: Boolean = trial == null
    val name: String = "Echo ${trial ?: "Desktop"}"

    /** Name of the folder of its data. */
    val folder: String = "Echo${trial ?: "Desktop"}"
}
