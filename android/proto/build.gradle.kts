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
// `src/main/resources/layouts.txt` is the generated layout asset, owned by
// this module: `UsEnglish` is the codec's mirror of the Rust table, so it reads
// the same bytes the app ships through `LayoutCatalog` instead of a hand table.
// A `just layouts` run rewrites that source.
sourceSets {
    test {
        resources.srcDir(rootProject.projectDir.resolve("../proto/testdata"))
    }
}
