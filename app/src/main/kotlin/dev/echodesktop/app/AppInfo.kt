package dev.echodesktop.app

import dev.echodesktop.core.Edition

object AppInfo {
    val NAME = Edition.name
    val VERSION: String = AppInfo::class.java.`package`?.implementationVersion ?: System.getProperty("echo.version") ?: "dev"
}
