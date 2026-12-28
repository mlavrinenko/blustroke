plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val vendor = file(providers.environmentVariable("BLUSTROKE_ANDROID_VENDOR").get())

android {
    namespace = "com.blustroke.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.blustroke.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    // Only arm64 has every native library. Debug builds also run on the AVD.
    buildTypes {
        getByName("release").ndk.abiFilters += "arm64-v8a"
        getByName("debug").ndk.abiFilters += setOf("arm64-v8a", "x86_64")
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    // The tracked device fixture lives at `android/fixtures/` so the seed recipe
    // and the JVM test read one file.
    sourceSets {
        getByName("main") {
            kotlin.directories.add(vendor.resolve("sherpa-onnx/kotlin-api").path)
            assets.directories.add("build/native-notices")
        }
        getByName("test") {
            resources.srcDir(rootProject.projectDir.resolve("fixtures"))
            resources.srcDir(rootProject.projectDir.resolve("app/src/main/assets"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

abstract class GenerateLogo : Exec() {
    @get:OutputDirectory
    abstract val resDir: DirectoryProperty
}

val logoSvg = file("../../docs/logo.svg")
androidComponents.onVariants { variant ->
    val logo =
        tasks.register<GenerateLogo>("generate${variant.name.replaceFirstChar { it.uppercase() }}Logo") {
            val script = file("../../scripts/android-logo.py")
            inputs.files(script, logoSvg)
            commandLine("python3", script, logoSvg)
            argumentProviders.add(CommandLineArgumentProvider { listOf(resDir.get().asFile.absolutePath) })
        }
    variant.sources.res?.addGeneratedSourceDirectory(logo, GenerateLogo::resDir)
    variant.hostTests.values.forEach { host ->
        host.configureTestTask { test ->
            test.inputs.file(logoSvg)
            test.systemProperty("blustroke.logo", logoSvg.absolutePath)
            test.classpath += files(logo)
        }
    }
}

// Prepare both runtimes for every APK, without requiring the NDK for JVM tests.
val prepareNative =
    tasks.register<Exec>("prepareNative") {
        workingDir(rootProject.projectDir.parentFile)
        commandLine("just", "android", "native")
        inputs.files("../../.just/android.just", "../../nix/dev/shell.nix", "../../scripts/fetch.sh")
        inputs.files(listOf("sherpa", "separator-native", "tinyasr").map { "../../scripts/android-$it.sh" })
        inputs.dir("src/main/cpp")
        inputs.dir(vendor)
        inputs.file(providers.environmentVariable("BLUSTROKE_SHERPA_ANDROID"))
        inputs.file("../../LICENSE-MIT")
        outputs.dirs("src/main/jniLibs", "build/native-notices")
    }

tasks.configureEach {
    val mergesNative = name.startsWith("merge") && (name.endsWith("JniLibFolders") || name.endsWith("Assets"))
    // Lint reads the asset directories directly, not just the merged output.
    if (mergesNative || name.contains("lint", ignoreCase = true)) dependsOn(prepareNative)
}

// Built-in Kotlin (AGP 9) exposes the KGP compiler options here. A warning is
// a defect: the build fails instead of letting it age. Applies to every Kotlin
// compilation in the module, test sources included.
kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    // The Kotlin mirror of the wire codec; carries no Android dependency.
    implementation(project(":proto"))

    // Compose shell. The BOM pins the Compose artifact versions; the compiler
    // plugin is pinned to the Kotlin version in the root build.
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // JVM unit tests for the pure chunking and session logic. No device, no
    // Robolectric: only classes that avoid the Android framework are tested.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.2.10")
}
