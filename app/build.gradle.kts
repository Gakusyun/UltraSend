import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

// Bump only when producing an installable build, so IDE sync and plain Gradle
// tasks do not inflate the version code. Keep this file in git.
val versionFile = rootProject.file("version.properties")
val versionProperties = Properties().apply {
    if (versionFile.exists()) versionFile.inputStream().use { load(it) }
}
val isInstallableBuild = gradle.startParameter.taskNames.any { task ->
    task.contains("assemble", ignoreCase = true) || task.contains("install", ignoreCase = true)
}
val versionCodeValue = (versionProperties.getProperty("VERSION_CODE") ?: "0").toInt() +
    if (isInstallableBuild) 1 else 0
val versionNameValue = "${versionProperties.getProperty("VERSION_NAME") ?: "0.1.0"} ($versionCodeValue)"
if (isInstallableBuild) {
    versionProperties.setProperty("VERSION_CODE", versionCodeValue.toString())
    versionFile.outputStream().use { versionProperties.store(it, "Auto-bumped on build") }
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
        targetSdk = 35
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
    }

    packaging {
        resources.excludes += setOf(
            "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*",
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
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.windowsize)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.bouncycastle.bcpkix)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
}
