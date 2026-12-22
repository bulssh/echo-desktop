package dev.echodesktop.core

import java.io.File

/**
 * Every location the application writes to. Nothing is written elsewhere, which keeps
 * uninstallation predictable (see docs: user data stays in [root] until removed).
 */
data class AppPaths(val root: File, val musicFolder: File) {
    val logs = File(root, "logs")
    val settings = File(root, "settings")
    val extensions = File(root, "extensions")
    val extensionCode = File(root, "extension-code")
    val extensionData = File(root, "extension-data")
    val cache = File(root, "cache")
    val database = File(root, "data")
    val downloads = File(musicFolder, "Echo")

    fun create(): AppPaths = apply {
        listOf(logs, settings, extensions, extensionCode, extensionData, cache, database).forEach { it.mkdirs() }
    }

    companion object {
        const val APP_FOLDER = "EchoDesktop"

        /** `%LOCALAPPDATA%\EchoDesktop` on Windows, XDG data home elsewhere. */
        fun default(): AppPaths {
            val home = File(System.getProperty("user.home"))
            val isWindows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
            val root = if (isWindows) {
                File(System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() } ?: File(home, "AppData/Local").path, APP_FOLDER)
            } else {
                File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: File(home, ".local/share").path, APP_FOLDER)
            }
            return AppPaths(root, File(home, "Music"))
        }
    }
}
