import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Every debug build — local, CI, and the APKs attached to releases — is signed with
// this one committed key. Android's default debug key lives in ~/.android/debug.keystore
// and is generated per machine, and a GitHub Actions runner is thrown away after every
// job, so each build used to get a different certificate. Android then refuses to install
// a new APK over the installed app:
//   INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package ... signatures do not match
// The credentials below are the well-known public Android debug ones (androiddebugkey /
// android). This key is for sideloaded debug builds only — never for a release upload.
val sharedDebugKeystore = rootProject.file("keystore/soundtrail-debug.p12")
check(sharedDebugKeystore.isFile) {
    "Missing ${sharedDebugKeystore.path}. All debug builds must share one signing key so " +
        "that a new APK updates an installed one; restore keystore/soundtrail-debug.p12 from git."
}

android {
    namespace = "mob5824.soundtrail.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "mob5824.soundtrail.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 39
        versionName = "2.0.10"
        val changelogFile = rootProject.file("fastlane/metadata/android/en-US/changelogs/$versionCode.txt")
        val changelogB64 = if (changelogFile.isFile) {
            Base64.getEncoder().encodeToString(
                changelogFile.readText(Charsets.UTF_8).toByteArray(Charsets.UTF_8)
            )
        } else {
            ""
        }
        resValue("string", "release_changelog_b64", changelogB64)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("sharedDebug") {
            storeFile = sharedDebugKeystore
            storeType = "PKCS12"
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("sharedDebug")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // No dependency for the recovery-key gate. Re-displaying a stored key is gated on the device's
    // own unlock through KeyguardManager.createConfirmDeviceCredentialIntent, which is platform API
    // since well before minSdk: androidx.biometric would do the same job but would drag in a
    // FragmentActivity base class and an AppCompat theme parent, and this app adds no dependency
    // for it. That keeps the acceptance criterion honest and keeps res/values/themes.xml on the
    // framework theme.
    // Android Auto browses and controls Soundtrail through a MediaBrowserService, and the
    // lockscreen/Bluetooth/Auto controls all need one shared MediaSession. media1 (not media3)
    // is deliberate: Soundtrail already plays through its own resolver and MediaPlayer, so the
    // app needs a browse tree and a session bridge, not a player framework.
    implementation("androidx.media:media:1.7.0")
    // F-Droid builds use only free software: Google Play services (Sign-In, Location/Activity
    // Recognition) is deliberately not a dependency, and motion comes from GPS speed. There is no
    // third-party HTTP client either — every request goes through integrations/Http.kt, which is
    // where the transport policy and the no-redirects rule are enforced.

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    // On-device smoke tests. They need a device or emulator to run, and CI compiles them
    // (:app:assembleDebugAndroidTest) so they cannot rot between releases.
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    // Real org.json for JVM unit tests (the android.jar copy is stubbed locally).
    testImplementation("org.json:json:20240303")
}
