plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

import java.util.Properties

val localProperties = Properties().apply {
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        localPropertiesFile.inputStream().use(::load)
    }
}

fun quotedBuildConfig(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val googleMapsApiKey = (
    providers.environmentVariable("GOOGLE_MAPS_API_KEY").orNull
        ?: localProperties.getProperty("GOOGLE_MAPS_API_KEY")
        ?: ""
).trim()

// Production signing is configured ONLY from environment variables, which
// GitHub Actions populates from repository secrets (see RELEASE_GUIDE.md):
//   ANDROID_KEYSTORE_PATH     decoded keystore file on the CI runner
//   ANDROID_KEY_ALIAS         key alias inside the keystore
//   ANDROID_KEYSTORE_PASSWORD keystore password
//   ANDROID_KEY_PASSWORD      key password
// No keystore, password or path is ever committed. Without these variables
// (local builds) the release build stays unsigned, exactly as before.
val releaseStorePath: String? = System.getenv("ANDROID_KEYSTORE_PATH")
val releaseKeyAlias: String? = System.getenv("ANDROID_KEY_ALIAS")
val releaseStorePassword: String? = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyPassword: String? = System.getenv("ANDROID_KEY_PASSWORD")
val hasReleaseSigning = !releaseStorePath.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

        // Plusweb Location v3.3.0 — keyless Esri raster maps, indoor precision,
        // ISP identity fields, private photos, and offline KML export.

android {
    namespace = "com.oneclick.locationfinder"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.oneclick.locationfinder"
        // Version 3.3.12 (Plusweb Location): v3.3.11 audit fix release —
        // strict MiniJson nesting-depth guard (no StackOverflowError on
        // hostile backups), bounded backup-import size cap (50 MB, declared
        // SIZE + streamed byte counting before any UTF-16 allocation),
        // 8-character minimum password for NEW backup encryption (decrypt
        // stays backward-compatible with older backups), rememberSaveable
        // customer-form inputs, startup sweep of stale cacheDir/updates APKs
        // off the main thread, RFC 5870-safe geo: label encoding
        // (percent-encoded parentheses) and a bounded SQL slice for the
        // 4-row export preview. No schema change (Room v3 untouched), no new
        // dependency, finalized coordinates immutable, PPPoE-first workflow,
        // English default + Bangla toggle, emerald palette,
        // isMinifyEnabled = false and targetSdk = 34 all preserved.
        // Package id and Room database name are unchanged so the permanent
        // production signer upgrades this build in place without data loss.
        // versionCode stays monotonic: 1 = v2 web app, 2 = v3.0.0,
        // 3 = v3.1.0, 4 = v3.2.0, 5 = v3.2.1, 6 = v3.2.2, 7 = v3.2.3,
        // 8 = v3.2.4, 9 = v3.2.5, 10 = v3.2.6, 11 = v3.2.7, 12 = v3.2.8,
        // 13 = v3.2.9, 14 = v3.2.10, 15 = v3.3.0, 16 = v3.3.1,
        // 17 = v3.3.2, 18 = v3.3.3, 19 = v3.3.4, 20 = v3.3.5,
        // 21 = v3.3.6, 22 = v3.3.7, 23 = v3.3.8, 24 = v3.3.9,
        // 25 = v3.3.10, 26 = v3.3.11, 27 = v3.3.12.
        // NOTE: v3.1.0+ test APKs are debug-signed; the first production
        // release uses the stable release key, so phones on a debug-signed
        // test build need the one-time backup/uninstall/reinstall/import
        // migration documented in RELEASE_GUIDE.md.
        minSdk = 24
        targetSdk = 34
        versionCode = 27
        versionName = "3.3.12"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GOOGLE_MAPS_API_KEY", quotedBuildConfig(googleMapsApiKey))
        manifestPlaceholders["GOOGLE_MAPS_API_KEY"] = googleMapsApiKey
        vectorDrawables {
            useSupportLibrary = true
        }
        // osmdroid is a pure Java 2D map engine with no native library, so no
        // ABI restriction is needed (keeps x86 emulators working and APK lean).
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                // APK Signature Scheme v2 + v3 (v3.2.4 Play Protect hardening):
                // strong whole-file integrity + key-rotation-ready signing.
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            // Signed only when the CI/release environment provides all four
            // signing variables; unsigned locally otherwise (never silently
            // fall back to the debug key for a release build).
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            // Kept simple for this local-first app: no shrinking yet.
            isMinifyEnabled = false
            // Release builds are never debuggable (explicit, v3.2.4 hardening).
            isDebuggable = false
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
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        // Compose compiler paired with Kotlin 1.9.24.
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        disable += "GradleDependency"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.activity:activity-compose:1.9.0")
    // Explicit fragment version so registerForActivityResult passes lint
    // (requires Fragment >= 1.3.0; pinned to 1.8.2).
    implementation("androidx.fragment:fragment:1.8.2")

    // Jetpack Compose + Material 3 (native UI — no WebView anywhere).
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // Core icon set only (small). Extended icons are intentionally avoided
    // to keep the APK lightweight for low-end phones.
    implementation("androidx.compose.material:material-icons-core")

    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")

    implementation("androidx.navigation:navigation-compose:2.7.7")

    // Room — the single source of truth for every customer record/marker.
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // Location: optional free Google Play Services fused provider with a
    // platform LocationManager GPS fallback. No API key or billing required.
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // osmdroid: pure native Android 2D Canvas map engine — 0% idle GPU heat,
    // built-in persistent SQLite tile cache, deterministic Marker click
    // listeners. Replaces MapLibre OpenGL (v3.3.3 thermal fix).
    implementation("org.osmdroid:osmdroid-android:6.1.20")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.work:work-runtime-ktx:2.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.xerial:sqlite-jdbc:3.45.3.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
