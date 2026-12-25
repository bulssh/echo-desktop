package dev.echodesktop.app

object AppInfo {
    const val NAME = "Echo Tube"
    val VERSION: String = AppInfo::class.java.`package`?.implementationVersion ?: System.getProperty("echo.version") ?: "dev"
}
