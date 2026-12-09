plugins {
    // AGP >= 8.9.1 is required by AAR metadata of activity-compose 1.13.0 / core 1.18.0 / navigationevent 1.0.x
    // (checkReleaseAarMetadata fails below it). Kotlin 2.1.20 matches kotlin-stdlib 2.1.20 pulled by
    // activity 1.13.0 and reads the metadata of every dependency in this graph (proven combo: AGP 8.9.3 +
    // Kotlin 2.1.20 + activity-compose 1.13.0 + compileSdk 36 builds clean incl. R8 release).
    id("com.android.application") version "8.9.3" apply false
    id("org.jetbrains.kotlin.android") version "2.1.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20" apply false
    // Roborazzi 1.60.0 uses Kotlin 2.0 metadata, readable by this project's Kotlin 2.1.20 compiler.
    id("io.github.takahirom.roborazzi") version "1.60.0" apply false
}
