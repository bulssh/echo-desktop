package dev.echodesktop.app

object AppInfo {
    const val NAME = "Echo"
    val VERSION: String by lazy {
        val app = EchoApplication.instance
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "dev"
    }
}
