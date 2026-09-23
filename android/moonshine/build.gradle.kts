plugins {
    id("com.android.application")
}

android {
    namespace = "com.blustroke.moonshine"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.blustroke.moonshine"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// A warning is a defect: fail the build instead of letting it age.
kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation("ai.moonshine:moonshine-voice:0.1.5")

    // The shared WAV sampler (`WavAudio`) the probe's measurement path calls;
    // the plain-JVM module both apps share.
    implementation(project(":proto"))
}
