plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

// ONNX Runtime comes with its libraries for every system (55 MB): only its classes go in the application. The
// installer build puts those for Windows with the resources (onnxForWindows).
val onnx = configurations.create("onnx") { isCanBeConsumed = false }
val onnxClasses = tasks.register<Jar>("onnxClasses") {
    archiveBaseName = "onnxruntime-classes"
    from({ zipTree(onnx.singleFile) }) { exclude("ai/onnxruntime/native/**", "META-INF/MANIFEST.MF") }
}

// Next to libmpv in the resources of the installer, where Main.kt tells ONNX Runtime to look.
tasks.register<Copy>("onnxForWindows") {
    from({ zipTree(onnx.singleFile) }) { include("ai/onnxruntime/native/win-x64/onnxruntime.dll", "ai/onnxruntime/native/win-x64/onnxruntime4j_jni.dll") }
    eachFile { path = name }
    includeEmptyDirs = false
    into(rootProject.layout.projectDirectory.dir("app/resources/windows-x64"))
}

// The installer build tests the very files that it ships.
tasks.test {
    providers.environmentVariable("ECHO_ONNX_DIR").orNull?.let { systemProperty("onnxruntime.native.path", it) }
    testLogging { events("passed", "skipped", "failed") }
}

dependencies {
    api(project(":core"))
    onnx(libs.onnxruntime)
    implementation(files(onnxClasses))
    implementation(libs.slf4j.api)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(kotlin("test"))
    testRuntimeOnly(libs.onnxruntime)
    testRuntimeOnly(libs.junit.launcher)
    testRuntimeOnly(libs.logback.classic)
}
