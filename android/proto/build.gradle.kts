plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        // A warning is a defect here: fail the build instead of letting it age.
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    testImplementation(kotlin("test"))
}

// The golden vectors live with the Rust `proto` crate so the two codecs read
// one file and cannot drift. Wire that directory in as the test resource root;
// Gradle read it in place, no copy step. The resource is `/vectors.txt`.
//
// The generated layout asset is the app's, but `UsEnglish` is the codec's
// mirror of the Rust table and reads the same bytes the app ships instead of a
// hand table, so the module bundles it as the `/layouts.txt` resource. Read in
// place too; a `just layouts` run rewrites the source the app and the codec
// both consume.
sourceSets {
    main {
        resources {
            srcDir(rootProject.projectDir.resolve("app/src/main/assets"))
            include("layouts.txt")
        }
    }
    test {
        resources.srcDir(rootProject.projectDir.resolve("../proto/testdata"))
    }
}
