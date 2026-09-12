plugins {
    id("com.android.application")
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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // The Kotlin mirror of the wire codec; carries no Android dependency.
    implementation(project(":proto"))

    // JVM unit tests for the pure chunking and session logic. No device, no
    // Robolectric: only classes that avoid the Android framework are tested.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.2.10")
}
