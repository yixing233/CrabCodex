plugins { id("com.android.library") }

android {
    namespace = "com.termux.view"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

// AGP 9.4's Kotlin library accessor casts the legacy source set to the new DSL
// type. Access the same source set through its actual AndroidSourceSet API.
@Suppress("UNCHECKED_CAST")
val terminalSources = android.sourceSets as org.gradle.api.NamedDomainObjectContainer<com.android.build.gradle.api.AndroidSourceSet>
terminalSources.getByName("main").apply {
    java.srcDirs("../third_party/termux/terminal-emulator/src/main/java",
        "../third_party/termux/terminal-view/src/main/java")
    res.srcDir("../third_party/termux/terminal-view/src/main/res")
}

dependencies {
    implementation("androidx.annotation:annotation:1.9.1")
    testImplementation("junit:junit:4.13.2")
}
