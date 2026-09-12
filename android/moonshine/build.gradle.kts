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

dependencies {
    implementation("ai.moonshine:moonshine-voice:0.1.5")
}
