import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("com.android.application")
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
}

val desktop = rootProject.file("..")
val appVersion = Properties().apply { desktop.resolve("gradle.properties").reader().use(::load) }.getProperty("app.version")!!
val build = providers.gradleProperty("android.build").orElse("1").get().toInt()

android {
    namespace = "dev.echodesktop.app"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        // With a name of its own, a trial is installed beside the application: -Pandroid.beside=Essai
        val beside = providers.gradleProperty("android.beside").orNull
        applicationId = "dev.echodesktop.android" + beside?.let { ".${it.lowercase()}" }.orEmpty()
        manifestPlaceholders["label"] = if (beside == null) "@string/app_name" else "Echo $beside"
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = build
        versionName = "$appVersion-android.$build"
    }
    // The key is never in the repository: the one of the builder signs when none is given.
    val key = providers.environmentVariable("ECHO_ANDROID_KEYSTORE").orNull?.let(::file)?.takeIf { it.isFile }
    if (key != null) signingConfigs.create("release") {
        storeFile = key
        storePassword = providers.environmentVariable("ECHO_ANDROID_KEYSTORE_PASSWORD").get()
        keyAlias = providers.environmentVariable("ECHO_ANDROID_KEY_ALIAS").get()
        keyPassword = storePassword
    }
    buildTypes {
        release {
            // Extensions find the classes of the application by name: nothing may be renamed nor removed.
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures.buildConfig = false
    packaging.resources {
        excludes += listOf("META-INF/*.kotlin_module", "META-INF/versions/**", "META-INF/{AL2.0,LGPL2.1,LICENSE*,NOTICE*,DEPENDENCIES,INDEX.LIST}")
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    sourceSets["main"].kotlin.directories += layout.buildDirectory.dir("shared/kotlin").get().asFile.path
    sourceSets["main"].jniLibs.directories += layout.buildDirectory.dir("voice/jni").get().asFile.path
    sourceSets["main"].resources.directories += layout.buildDirectory.dir("shared/resources").get().asFile.path
}

/** What the desktop has and a phone has not, or has in its own way (src/main/kotlin, same names). */
val desktopOnly = listOf(
    "platform/**", "web/JcefWebView.kt", "telemetry/**", "monitor/**", "builtin/LibraryWatcher.kt",
    "AppInfo.kt", "Main.kt", "Startup*.kt", "Splash*.kt", "SingleInstance.kt", "CpuWatch.kt", "LaunchHandler.kt",
    "ui/App.kt", "ui/FileDrop.kt", "ui/ScreenFit.kt", "ui/TaskbarControls.kt", "ui/WholeScreen.kt", "ui/WindowsScreen.kt", "ui/WindowsTitleBar.kt",
    "ui/components/ContextMenu.kt", "ui/components/ResourceMonitor.kt", "ui/components/VinylPictures.kt",
    "ui/m3/FlowerPictures.kt", "ui/m3/TaskbarFlower.kt", "ui/player/MiniPlayer.kt", "ui/player/MiniPlayerWindows.kt",
    "ui/player/ExpressiveMiniStrip.kt", "ui/player/QueueList.kt", "ui/player/MiniVolume.kt", "ui/screens/Diagnostics*.kt",
)

val sharedSources = tasks.register<Sync>("sharedSources") {
    from(desktop.resolve("app/src/main/kotlin")) { exclude(desktopOnly.map { "dev/echodesktop/app/$it" }) }
    // Only how an extension is read: Android runs its code by itself.
    from(desktop.resolve("extensions/src/main/kotlin")) {
        include("dev/echodesktop/extensions/*.kt", "dev/echodesktop/extensions/eapk/**", "dev/echodesktop/extensions/axml/**", "dev/echodesktop/extensions/update/**")
    }
    into(layout.buildDirectory.dir("shared/kotlin"))
}
val sharedResources = tasks.register<Sync>("sharedResources") {
    from(desktop.resolve("app/src/main/resources")) { exclude("logback.xml", "echo.png") }
    // Recognizes the sounds of a voice, for the phones that listen to songs (voice/SongListening.kt).
    from(desktop.resolve("app/resources/common/voice/sounds.int8.onnx")) { into("voice") }
    into(layout.buildDirectory.dir("shared/resources"))
}
// ONNX Runtime itself (up to 45 MB) is only downloaded by those who turn the listening on: the application has the small library that calls it.
val onnx = configurations.create("onnx") { isCanBeConsumed = false; isTransitive = false }
val onnxCalls = tasks.register<Sync>("onnxCalls") {
    from({ zipTree(onnx.singleFile) }) { include("jni/*/libonnxruntime4j_jni.so") }
    into(layout.buildDirectory.dir("voice"))
}
tasks.matching { it.name.endsWith("JniLibFolders") }.configureEach { dependsOn(onnxCalls) }

kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget = JvmTarget.JVM_17 }
}
tasks.withType<KotlinCompile>().configureEach { dependsOn(sharedSources) }
tasks.matching { it.name.startsWith("process") && it.name.endsWith("JavaRes") }.configureEach { dependsOn(sharedResources) }

configurations.configureEach {
    // Libraries of the desktop that the shared modules ask for.
    exclude(group = "net.java.dev.jna")
    exclude(group = "org.xerial")
}

dependencies {
    onnx("com.microsoft.onnxruntime:onnxruntime-android:${libs.versions.onnxruntime.get()}@aar")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    implementation(project(":core"))
    implementation(project(":data"))
    implementation(project(":playback"))
    implementation(project(":voice"))

    val compose = libs.versions.compose.get()
    implementation("org.jetbrains.compose.foundation:foundation:$compose")
    implementation("org.jetbrains.compose.ui:ui:$compose")
    implementation("org.jetbrains.compose.animation:animation:$compose")
    implementation("org.jetbrains.compose.material3:material3:$compose")
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:${libs.versions.coroutines.get()}")

    val media3 = "1.8.0"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-session:$media3")

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    // Logos of radio stations are often drawings.
    implementation(libs.coil.svg)
    implementation(libs.okhttp)
    implementation(libs.jaudiotagger)
    implementation(libs.slf4j.api)
    // Also reads the body of the requests of a page, which Android's own browser does not give.
    implementation("com.github.acsbendi:Android-Request-Inspector-WebView:1.0.12")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
}
