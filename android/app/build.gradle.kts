plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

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

    buildFeatures {
        compose = true
    }

    // The tracked device fixture lives at `android/fixtures/` so the seed
    // recipe and the JVM test read one file. Wire the directory in as a test
    // resource root, the way `:proto` wires in the golden vectors: Gradle
    // reads it in place, no copy step, and the file never reaches the APK.
    // The assets root rides along for the same reason: a test parses the
    // catalog and the language registry the app actually ships.
    sourceSets {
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
