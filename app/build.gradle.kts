import java.util.concurrent.TimeUnit
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
}

val appVersion = providers.gradleProperty("app.version").get()

dependencies {
    implementation(project(":core"))
    implementation(project(":extensions"))
    implementation(project(":playback"))
    implementation(project(":voice"))
    implementation(project(":data"))
    implementation(project(":platform-windows"))
    implementation(libs.jna)

    implementation(compose.desktop.currentOs)
    // The Compose plugin still brings 1.9: the expressive theme, springs and components need this one.
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    // Already brought by Compose: only its name is needed here, for Escape (EscapeKey in Main.kt).
    implementation("androidx.navigationevent:navigationevent-compose:1.1.1")
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.jcefmaven)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    // Logos of radio stations are often drawings.
    implementation(libs.coil.svg)
    implementation(libs.okhttp)
    implementation(libs.jaudiotagger)
    implementation(libs.slf4j.api)
    implementation(libs.logback.classic)
    implementation("org.slf4j:jul-to-slf4j:${libs.versions.slf4j.get()}")

    // Local telemetry, loaded by name (docs/TELEMETRIE.md).
    runtimeOnly(project(":telemetry"))

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(kotlin("test"))
    testImplementation(libs.okhttp.mockwebserver)
    testRuntimeOnly(libs.onnxruntime)
    testRuntimeOnly(libs.junit.launcher)
}

// Windows Installer only upgrades over a strictly higher version: CI passes MAJOR.MINOR.<run number>.
val msiVersion = providers.gradleProperty("msi.version").orElse(appVersion.substringBefore('-')).get()

// Java shipped in the installer: 25 when it is installed next to the Java of the build (CI does it),
// as it starts faster; otherwise the Java of the build. The code itself targets Java 21.
val packagedJava = providers.environmentVariable("JAVA_HOME_25_X64").orNull?.takeIf { it.isNotBlank() }

tasks.jar {
    manifest { attributes("Implementation-Version" to appVersion, "Implementation-Title" to "Echo Desktop") }
}

compose.desktop {
    application {
        mainClass = "dev.echodesktop.app.MainKt"
        packagedJava?.let { javaHome = it }
        // dex2jar output is valid but not always accepted by the strict verifier (ADR-001 §4).
        jvmArgs += listOf(
            "-XX:+UnlockDiagnosticVMOptions",
            "-XX:-BytecodeVerificationRemote",
            "-Xss4m",
            // Point of the logo, shown by the launcher before Java even loads the app (instant feedback);
            // StartupSplash.kt brings it to life, and it closes by itself when the window appears. One
            // picture per zoom of Windows (@125pct...).
            "-splash:\$APPDIR/resources/splash.png",
            // Gives memory back to Windows when Echo idles in the tray.
            "-XX:G1PeriodicGCInterval=60000",
            "-XX:+UseG1GC",
            // Echo lives in less than 200 MB of Java memory. Without a limit it is a quarter of the machine's, and an
            // extension whose list never ends had taken 8 GB before it failed. -XX: and not -Xmx: see StartupArchive.
            "-XX:MaxHeapSize=2g",
            "-Dfile.encoding=UTF-8",
            "-Dsun.stdout.encoding=UTF-8",
            "-Decho.version=$appVersion",
            // Embedded Chromium (JCEF) for web logins.
            "--add-exports=java.base/java.lang=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.java2d=ALL-UNNAMED",
        )
        // Start-up archive of the loaded classes: see startupClasses below and StartupArchive.kt. This mode
        // keeps java.exe and Java's own archive in the shipped Java, which making ours needs.
        // No ProGuard: extensions load app classes by reflection.
        buildTypes.release {
            proguard { isEnabled.set(false) }
            aot { mode = org.jetbrains.compose.desktop.application.dsl.AotMode.AppCdsAuto }
        }
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Echo Desktop"
            packageVersion = msiVersion
            description = "Extension-based music player"
            vendor = "Echo Desktop"
            copyright = "Echo Desktop contributors. UPL / GPLv3."
            licenseFile.set(rootProject.file("LICENSE.md"))
            // jdk.jfr: recordings that show where the time goes on a computer without a JDK. It does nothing until one is asked for.
            modules(
                "java.naming", "java.net.http", "java.sql", "jdk.crypto.ec", "jdk.unsupported", "jdk.zipfs", "java.management", "jdk.management", "jdk.jfr",
                // Names of the languages and countries in the language of Echo; English only without it.
                "jdk.localedata",
            )
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
            fileAssociation(
                mimeType = "application/vnd.echo.extension",
                extension = "eapk",
                description = "Echo extension",
                windowsIconFile = project.file("icons/echo.ico"),
            )
            windows {
                perUserInstall = true
                dirChooser = false
                menu = true
                menuGroup = "Echo Desktop"
                shortcut = true
                upgradeUuid = "6f0f6c43-2b7e-4d6a-9a54-8f3f1f7d8c21"
                iconFile.set(project.file("icons/echo.ico"))
            }
        }
        buildTypes.release.proguard {
            isEnabled.set(false)
        }
    }
}

// The library of JNA, next to libmpv in the resources of the installer, where Main.kt tells JNA to look.
val jnaForWindows = tasks.register<Copy>("jnaForWindows") {
    val jna = configurations.runtimeClasspath.map { files -> files.single { it.name.matches(Regex("jna-\\d.*\\.jar")) } }
    from(jna.map { zipTree(it) }) { include("com/sun/jna/win32-x86-64/jnidispatch.dll") }
    eachFile { path = name }
    includeEmptyDirs = false
    into(layout.projectDirectory.dir("resources/windows-x64"))
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(jnaForWindows) }

// The classes the application loads, listed by running it once (TRAINING_RUN in Main.kt), for the start-up
// archive that each installed Echo makes for itself (StartupArchive.kt). An archive made here would hold
// this build folder: Java 21 refuses it, Java 25 looks the folder up for every class (13 s in all when its
// drive is an empty card reader).
val CLASS_NUMBER = Regex(" id: \\d+$")
val startupClasses = tasks.register("startupClasses") {
    dependsOn("createReleaseDistributable")
    val image = layout.buildDirectory.dir("compose/binaries/main-release/app/Echo Desktop")
    val listed = layout.buildDirectory.file("startup.classes")
    onlyIf { System.getProperty("os.name").startsWith("Windows") }
    doLast {
        val root = image.get().asFile
        // Without the options of AppCdsAuto: Java would record while it runs, and start in 10 s until Echo quits.
        val config = root.resolve("app/Echo Desktop.cfg")
        config.writeText(config.readLines(Charsets.ISO_8859_1).filterNot { "SharedArchive" in it }.joinToString("\r\n", postfix = "\r\n"), Charsets.ISO_8859_1)
        val list = listed.get().asFile
        // Not in the output of Gradle: nothing reads that pipe in its background process, and once it is
        // full the application waits for ever on its next line.
        val output = list.resolveSibling("startup-training.log")
        // Each look has its own components: without a run of its own, their classes would be read from the jars.
        val lines = listOf("light", "material3").flatMap { style ->
            list.delete()
            val run = ProcessBuilder(root.resolve("Echo Desktop.exe").path).apply {
                environment()["JAVA_TOOL_OPTIONS"] = "\"-XX:DumpLoadedClassList=${list.path}\" -Decho.training=true -Decho.style=$style"
            }.redirectErrorStream(true).redirectOutput(output).start()
            if (!run.waitFor(3, TimeUnit.MINUTES)) {
                run.destroyForcibly()
                error("the training run did not quit ($style)\n" + output.readLines().takeLast(40).joinToString("\n"))
            }
            // Those with a source come from extensions, loaded from files of this machine. The numbers belong to one
            // run, and only serve the classes with a source.
            list.readLines().filterNot { " source: " in it }.map { it.replace(CLASS_NUMBER, "") }
        }.distinct()
        check(lines.size > 5_000) { "only ${lines.size} classes listed" }
        root.resolve("app/startup.classes").writeText(lines.joinToString("\n", postfix = "\n"))
        logger.lifecycle("{} lines in the list of start-up classes", lines.size)
    }
}
tasks.matching { it.name == "packageReleaseMsi" }.configureEach { dependsOn(startupClasses) }

// Fast loop (docs/ESSAIS-RAPIDES.md): Echo running from the sources, in a data folder of its own so that
// the installed one is never touched, with the native libraries of an installed Echo when a folder is given.
tasks.withType<org.jetbrains.compose.reload.gradle.ComposeHotRun>().configureEach {
    providers.gradleProperty("echo.devHome").orNull?.let { home ->
        environment("LOCALAPPDATA", home)
        environment("XDG_DATA_HOME", home)
    }
    providers.gradleProperty("echo.devResources").orNull?.let { systemProperty("compose.application.resources.dir", it) }
}

// Layout pictures at many window sizes (LayoutShotsTest): only when -Pecho.layoutShots=<folder> is given.
tasks.test {
    providers.gradleProperty("echo.style").orNull?.let { systemProperty("echo.style", it) }
    providers.gradleProperty("echo.layoutShots").orNull?.let { dir ->
        systemProperty("echo.layoutShots", rootProject.file(dir).absolutePath)
        outputs.upToDateWhen { false }
        maxHeapSize = "2g"
    }
    // Pictures of the README (ReadmeShotsTest): only when -Pecho.readmeShots=<folder> is given.
    providers.gradleProperty("echo.readmeShots").orNull?.let { dir ->
        systemProperty("echo.readmeShots", rootProject.file(dir).absolutePath)
        outputs.upToDateWhen { false }
        maxHeapSize = "3g"
    }
}
