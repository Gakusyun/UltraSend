import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

// The version code bumps only on installable builds and is committed with the
// repo. The version name is the current commit hash, so every build is traceable
// to the exact source it came from.
val versionFile = rootProject.file("version.properties")
val versionCodeValue = with(Properties()) {
    if (versionFile.exists()) versionFile.inputStream().use { load(it) }
    (getProperty("VERSION_CODE") ?: "0").toInt()
} + if (gradle.startParameter.taskNames.any { task ->
        task.contains("assemble", ignoreCase = true) || task.contains("install", ignoreCase = true)
    }) 1 else 0

// Use Gradle's tracked exec provider instead of ProcessBuilder: starting an
// external process directly at configuration time is deprecated and becomes
// an error in Gradle 11. The provider keeps git as a declared build input.
val gitVersionName = providers.exec {
    commandLine("git", "rev-parse", "--short", "HEAD")
    workingDir(rootProject.rootDir)
    setIgnoreExitValue(true)
}.standardOutput.asText.map { it.trim() }

val versionNameValue = try {
    gitVersionName.get().takeIf { it.isNotBlank() } ?: "unknown"
} catch (e: Exception) {
    // git may be unavailable (e.g. a source archive without .git).
    "unknown"
}

if (gradle.startParameter.taskNames.any { task ->
        task.contains("assemble", ignoreCase = true) || task.contains("install", ignoreCase = true)
    }) {
    // Plain write: Properties.store() would add a timestamp comment, which
    // would make the file change on every build even when the code did not.
    versionFile.writeText("VERSION_CODE=$versionCodeValue\n")
}

android {
    namespace = "com.chikika.ultrasend"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.chikika.ultrasend"
        minSdk = 26
        targetSdk = 37
        versionCode = versionCodeValue
        versionName = versionNameValue

        vectorDrawables.useSupportLibrary = true
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Debug and release share the release identity so a debug build can
            // update an installed release build (and vice versa) in place.
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        // Lifecycle's lint detector crashes on this Kotlin/AGP combination.
        disable += "NullSafeMutableLiveData"
        // Compose's FrequentlyChangingValue/RememberInComposition detectors
        // crash in the Kotlin analysis API shim for the same reason; re-enable
        // after the AGP/Kotlin upgrade that removes the workaround above.
        disable += "FrequentlyChangingValue"
        disable += "RememberInComposition"
        disable += "AutoboxingStateCreation"
        // POST_NOTIFICATIONS is requested from MainActivity; these notifier
        // calls run only after the user has granted it.
        disable += "MissingPermission"
        // These Compose reads feed helpers that apply their own
        // configuration context (AppLocale / withBrowserLocale).
        disable += "LocalContextGetResourceValueCall"
    }

    packaging {
        resources.excludes += setOf(
            "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*",
            // UltraSend only uses BouncyCastle to build/parse one self-signed
            // X.509 certificate. These bundled tables belong to the post-quantum
            // Picnic signer and the PKIX certificate-path reviewer, neither of
            // which is ever loaded. They are ~1.2 MB of the release APK.
            "org/bouncycastle/pqc/**",
            "org/bouncycastle/pkix/CertPathReviewerMessages*",
            "org/bouncycastle/x509/CertPathReviewerMessages*",
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.windowsize)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.tooling.preview)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.bouncycastle.bcpkix)
    implementation(libs.zxing.core)
    implementation(libs.androidx.appfunctions)
    ksp(libs.androidx.appfunctions.compiler)

    testImplementation(libs.junit)
}
