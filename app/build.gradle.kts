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
    implementation(project(":data"))
    implementation(project(":platform-windows"))
    implementation(libs.jna)

    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.jcefmaven)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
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
    testRuntimeOnly(libs.junit.launcher)
}

// Windows Installer only upgrades over a strictly higher version: CI passes MAJOR.MINOR.<run number>.
val msiVersion = providers.gradleProperty("msi.version").orElse(appVersion.substringBefore('-')).get()

// Java shipped in the installer: 25 when it is installed next to the Java of the build (CI does it),
// for its ahead-of-time cache; otherwise the Java of the build. The code itself targets Java 21.
val packagedJava = providers.environmentVariable("JAVA_HOME_25_X64").orNull?.takeIf { it.isNotBlank() }

// Java refuses its start-up cache when the time of a jar has changed, and the installer does not keep
// times as they are: all jars get this one, which the application puts back (InstalledJars.kt).
val jarTime = 1_577_836_800_000L // 2020-01-01T00:00:00Z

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
            // Splash drawn by the launcher before Java even loads the app (instant feedback); it
            // closes by itself when the window appears. @125pct/@150pct/@200pct variants for HiDPI.
            "-splash:\$APPDIR/resources/splash.png",
            // Gives memory back to Windows when Echo idles in the tray.
            "-XX:G1PeriodicGCInterval=60000",
            "-XX:+UseG1GC",
            // Maps the start-up cache at the address it was made for: moving its 85 MB takes time and memory.
            "-XX:ArchiveRelocationMode=0",
            "-Dfile.encoding=UTF-8",
            "-Dsun.stdout.encoding=UTF-8",
            "-Decho.version=$appVersion",
            "-Decho.jarTime=$jarTime",
            // Embedded Chromium (JCEF) for web logins.
            "--add-exports=java.base/java.lang=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.java2d=ALL-UNNAMED",
        )
        // Faster start from the very first launch: packaging runs the app once (training run, see
        // TRAINING_RUN in Main.kt) and ships in the MSI what Java learnt from it. With Java 25 it is a
        // cache of loaded and linked classes with their profiles (app.aot); before, only classes (app.jsa).
        // No ProGuard: extensions load app classes by reflection.
        buildTypes.release {
            proguard { isEnabled.set(false) }
            aot {
                mode = if (packagedJava != null) {
                    org.jetbrains.compose.desktop.application.dsl.AotMode.AotPrebuild
                } else {
                    org.jetbrains.compose.desktop.application.dsl.AotMode.AppCdsPrebuild
                }
            }
        }
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Echo Desktop"
            packageVersion = msiVersion
            description = "Extension-based music player"
            vendor = "Echo Desktop"
            copyright = "Echo Desktop contributors. UPL / GPLv3."
            licenseFile.set(rootProject.file("LICENSE.md"))
            modules("java.naming", "java.net.http", "java.sql", "jdk.crypto.ec", "jdk.unsupported", "jdk.zipfs", "java.management", "jdk.management")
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

tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractCreateAotArchiveTask>().configureEach {
    val images = layout.buildDirectory.dir("compose/binaries")
    val time = jarTime
    doFirst {
        images.get().asFile.walk().filter { it.extension == "jar" }.forEach { jar ->
            jar.setWritable(true)
            check(jar.setLastModified(time)) { "cannot set the time of $jar" }
        }
    }
}

// Layout pictures at many window sizes (LayoutShotsTest): only when -Pecho.layoutShots=<folder> is given.
tasks.test {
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
