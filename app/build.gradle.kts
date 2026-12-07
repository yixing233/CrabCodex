import groovy.json.JsonSlurper
import java.security.MessageDigest

// A separate, runtime-free APK for visual checks on an x86 emulator.
val uiPreview = providers.gradleProperty("uiPreview").map(String::toBoolean).getOrElse(false)

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.codex.android"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.codex.android"
        if (uiPreview) applicationIdSuffix = ".preview"
        minSdk = 26
        targetSdk = 37
        versionCode = 32
        versionName = "0.6.26"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        if (!uiPreview) ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].assets.srcDir("../runtime")
    if (uiPreview) {
        sourceSets["main"].assets.setSrcDirs(listOf("../runtime"))
        sourceSets["main"].jniLibs.setSrcDirs(emptyList<String>())
        sourceSets["debug"].kotlin.directories.add("src/uiPreview/java")
        sourceSets["debug"].manifest.srcFile("src/uiPreview/AndroidManifest.xml")
        sourceSets["androidTest"].kotlin.directories.apply {
            clear()
            add("src/uiPreviewTest/java")
        }
    }
    sourceSets["androidTest"].kotlin.directories.add("src/browserTest/java")
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/*.so" }
    }
    // .gz is transparently renamed/decompressed by Android asset processing.
    androidResources { noCompress += "bundle" }
    testOptions { unitTests.isReturnDefaultValues = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

val verifyEmbeddedRuntime = tasks.register("verifyEmbeddedRuntime") {
    group = "verification"
    description = "Verify the complete ARM64 runtime before packaging an APK"
    val assets = layout.projectDirectory.dir("src/main/assets/embedded")
    val libraries = layout.projectDirectory.dir("src/main/jniLibs/arm64-v8a")
    inputs.dir(assets)
    inputs.dir(libraries)
    doLast {
        fun verify(file: File, expected: String) {
            check(file.isFile) { "Missing embedded runtime file: $file. Run scripts/prepare-runtime.py --arch aarch64" }
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { stream ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            check(digest.digest().joinToString("") { "%02x".format(it) } == expected) { "Embedded runtime checksum mismatch: $file" }
        }
        val manifest = JsonSlurper().parse(assets.file("manifest.json").asFile) as Map<*, *>
        val spec = (manifest["architectures"] as Map<*, *>)["arm64-v8a"] as Map<*, *>
        val payload = assets.file(spec["asset"] as String).asFile
        verify(payload, spec["sha256"] as String)
        check(payload.length() == (spec["bytes"] as Number).toLong()) { "Embedded runtime size mismatch" }
        val native = spec["native"] as Map<*, *>
        listOf("libproot.so", "libproot-loader.so", "libtalloc.so", "libandroid-shmem.so").forEach { name ->
            verify(libraries.file(name).asFile, native[name] as String)
        }
    }
}
if (!uiPreview) tasks.named("preBuild") { dependsOn(verifyEmbeddedRuntime) }

dependencies {
    implementation(project(":terminal"))
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.41.0")
    implementation("com.mikepenz:multiplatform-markdown-renderer-code:0.41.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.09.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    // Compose BOM 2026.09.00 still pulls espresso-core 3.5.0 transitively, which throws
    // NoSuchMethodException on API 37 devices (InputManager.getInstance signature changed).
    // Override until a BOM that includes the 3.7.0 fix ships (tracked: android/android-test#2507).
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
}

