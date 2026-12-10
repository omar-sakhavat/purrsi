import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.github.takahirom.roborazzi")
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}
val permanentKeystoreFile = keystoreProps.getProperty("storeFile")
    ?.let { rootProject.file(it) }
    ?.takeIf { it.exists() }

val qaX86 = (project.findProperty("dexQaX86") as String?) == "true"
// v14.3.6 security: test builds (-PdexQa=true, and the emulator QA build) carry the Purrsi Tester channel;
// official builds (no property) have no remote test channel at all
val dexQa = qaX86 || (project.findProperty("dexQa") as String?) == "true"

android {
    namespace = "com.purrsi"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.purrsi"
        minSdk = 26
        // v13.2: targetSdk 36 (Android 16). App already uses enableEdgeToEdge + OnBackInvokedCallback,
        // so the enforced edge-to-edge / predictive-back behaviour changes are handled.
        targetSdk = 36
        versionCode = 13
        versionName = "1.3.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // v13.13: the owner's personal Cloudflare relay (Gemini REST + Live without VPN). Injected from the
        // DEX_RELAY_URL CI secret so it never sits in the public repo; empty → requests use Google's official API directly.
        val relayUrl = (System.getenv("DEX_RELAY_URL") ?: "").trim().replace("\"", "")
        buildConfigField("String", "DEX_RELAY_URL", "\"$relayUrl\"")
        // v14.3.6 security: only the emulator QA build (-PdexQaX86=true) lets adb's «prefill_prompt» auto-send
        buildConfigField("boolean", "DEX_QA_TRUST_EXTERNAL", if (qaX86) "true" else "false")
        buildConfigField("boolean", "DEX_QA_ENABLED", if (dexQa) "true" else "false")
        // Purrsi 1.1: the update server (tools/update-server). Injected from the PURRSI_UPDATE_URL CI secret;
        // empty -> the in-app updater shows "updates unavailable in this build".
        val updateUrl = (System.getenv("PURRSI_UPDATE_URL") ?: "").trim().trimEnd('/').replace("\"", "")
        buildConfigField("String", "PURRSI_UPDATE_URL", "\"$updateUrl\"")

        // Offline speech (Vosk) and translation native libraries target ARM phones only.
        // The public release is split into one APK per supported phone ABI; x86_64 is QA-only.
    }

    // ABI splits are the single source of truth for packaged native libraries. Do not also set
    // ndk.abiFilters here: Android Gradle Plugin rejects combining that with split filters.
    splits {
        abi {
            isEnable = true
            reset()
            if (qaX86) include("arm64-v8a", "armeabi-v7a", "x86_64")
            else include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    // Purrsi 1.1: test tools are a separate source set. Official builds compile src/pub (empty stand-ins) and never
    // contain the QA agent, the Tester provider or its permission; test builds (-PdexQa=true) compile src/qa and merge
    // src/qa/AndroidManifest.xml. Their unit tests live in src/testQa.
    sourceSets {
        getByName("main").java.srcDir(if (dexQa) "src/qa/java" else "src/pub/java")
        if (dexQa) {
            getByName("test").java.srcDir("src/testQa/java")
            getByName("release").manifest.srcFile("src/qa/AndroidManifest.xml")
            getByName("debug").manifest.srcFile("src/qa/AndroidManifest.xml")
        }
    }

    packaging {
        jniLibs {
            // compress the native libraries inside the APK (smaller download; extracted once on install)
            useLegacyPackaging = true
        }
    }

    signingConfigs {
        if (permanentKeystoreFile != null) {
            create("permanent") {
                storeFile = permanentKeystoreFile
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            if (permanentKeystoreFile != null) {
                signingConfig = signingConfigs.getByName("permanent")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (permanentKeystoreFile != null) {
                signingConfigs.getByName("permanent")
            } else {
                // Audit M1: never fall back silently. Local dev builds still work (debug key), but loudly;
                // CI refuses to publish without the permanent key (see android-ci.yml).
                logger.warn("[Purrsi] keystore.properties missing → RELEASE APK SIGNED WITH DEBUG KEY (not installable over official builds)")
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }


    buildFeatures {
        compose = true
        buildConfig = true // v13.13: DEX_RELAY_URL
    }

    lint {
        // Audit M3: run lintVital (fatal-severity checks only) as part of assembleRelease and fail on them.
        checkReleaseBuilds = true
        abortOnError = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                // v14.1: the Robolectric suite outgrew 640 MB (OOM) → more heap + a fresh JVM every 12 test classes
                it.maxHeapSize = "1024m"
                it.setForkEvery(12L)
                it.jvmArgs("-XX:MaxMetaspaceSize=320m", "-XX:+UseG1GC")
                // Robolectric downloads its android-all jars itself (not through Gradle). From CI runners the
                // repo1.maven.org fetch often fails → use Google's Maven Central mirror (same artifacts + checksums).
                it.systemProperty(
                    "robolectric.dependency.repo.url",
                    System.getenv("ROBOLECTRIC_REPO_URL") ?: "https://maven-central.storage-download.googleapis.com/maven2"
                )
            }
        }
    }
}

roborazzi {
    outputDir.set(file("src/test/snapshots/images"))
}

// Audit L6: kotlinOptions{} is deprecated in Kotlin 2.x → compilerOptions DSL
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // BOM 2025.09.01 pins Compose 1.9.2 — the exact version activity-compose 1.13.0 / lifecycle-*-compose
    // 2.9.4 pull onto the runtime classpath. The old 2024.10.01 BOM compiled our FlowRow call sites
    // against foundation 1.7 signatures while runtime resolved 1.9.2 (compile/runtime mismatch →
    // NoSuchMethodError). Aligning the BOM keeps compile == runtime == 1.9.2 (material3 moves to 1.4.0).
    val composeBom = platform("androidx.compose:compose-bom:2025.09.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.18.0")
    // Audit L5: aligned with the lifecycle 2.9.4 that activity-compose 1.13.0 already resolves at runtime
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.activity:activity-compose:1.13.0")

    // NavigationEvent predictive-back (android/skills navigation-event) — requires compileSdk 36
    implementation("androidx.navigationevent:navigationevent:1.0.0")
    implementation("androidx.navigationevent:navigationevent-compose:1.0.0")

    // Baseline Profile installation (android/skills jetpack-compose-performance prerequisite)
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.runtime:runtime-saveable")

    // Lifecycle for Service Compose ViewTree lifecycle owners
    implementation("androidx.lifecycle:lifecycle-service:2.9.4")
    implementation("androidx.savedstate:savedstate:1.2.1")

    // OkHttp for WebSocket connection to Gemini Live & Chat REST API
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // v13.14: free OFFLINE speech recognition (Vosk, Apache-2.0; the ~50 MB language packs are downloaded on demand)
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
    // v13.14: free OFFLINE translation (Google ML Kit on-device; ~30 MB per language, downloaded on demand)
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.guava:listenablefuture:1.0")

    // v14.0 Wave 6: on-device OCR. Persian/Arabic → Tesseract 5.5.1 (Tesseract4Android 4.9.0, Apache-2.0; not on
    // Maven Central → vendored AAR, x86 stripped, pinned by sha256 in V140Wave6Test). Latin → ML Kit unbundled
    // (model lives in Play services, ~0 MB in the APK).
    implementation(files("libs/tesseract4android-4.9.0.aar"))
    implementation("androidx.annotation:annotation:1.9.1")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")

    // Local Headless Android Runtime Verification (Robolectric + AndroidX Test + JUnit4)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    // Roborazzi 1.60.0 is the newest line compatible with the project's Kotlin 2.1 compiler metadata.
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.60.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.60.0")
    // v14.3.4: a fake Gemini server for the streaming / hedged-request tests (real OkHttp stack, no network)
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.startup:startup-runtime:1.2.0")
    // v13.7.1: deterministic Compose clock for the skin screenshot harness
    testImplementation(platform("androidx.compose:compose-bom:2025.09.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
