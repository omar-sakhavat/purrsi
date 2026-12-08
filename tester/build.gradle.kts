import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// v14.3.6 — «Purrsi Tester»: a tiny separate app that tests the installed Purrsi test build.
// It holds the GitHub token and the networking; Purrsi only answers it through a signature-protected channel,
// so the Tester works only when it is signed with the SAME key as Purrsi.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}
val permanentKeystoreFile = keystoreProps.getProperty("storeFile")?.let { rootProject.file(it) }?.takeIf { it.exists() }

android {
    namespace = "com.purrsi.tester"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.purrsi.tester"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.1.0"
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
            if (permanentKeystoreFile != null) signingConfig = signingConfigs.getByName("permanent")
        }
        release {
            isMinifyEnabled = false
            signingConfig = if (permanentKeystoreFile != null) signingConfigs.getByName("permanent") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        checkReleaseBuilds = true
        abortOnError = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // real org.json for JVM tests (android.jar has stubs)
}
