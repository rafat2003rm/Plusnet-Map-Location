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

        // Plusweb Location v3.2.10 — optional Google Play Services location
        // and optional Google Maps Compose engine. The default keyless build
        // uses platform GPS fallback plus MapLibre/OpenStreetMap tiles and
        // the optional Raster Street CARTO raster layer.

android {
    namespace = "com.oneclick.locationfinder"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.oneclick.locationfinder"
        // Version 3.2.10 (Plusweb Location): same feature set as v3.2.9
        // (hybrid Fused + hardware GNSS precision with C/N0 weighting,
        // streamlined capture UX, high-contrast keyless maps with optional
        // native Google Maps Compose, English-first fresh installs,
        // TextureView transition hardening, optional Raster Street raster
        // basemap, core-only Layers icon, converged GPS averaging,
        // intent/installer hardening, optional dual update policy) plus the
        // release-workflow YAML fix. Room stays v2.
        // Package id and Room database name are unchanged so the permanent
        // production signer upgrades this build in place without data loss.
        // versionCode stays monotonic: 1 = v2 web app, 2 = v3.0.0,
        // 3 = v3.1.0, 4 = v3.2.0, 5 = v3.2.1, 6 = v3.2.2, 7 = v3.2.3,
        // 8 = v3.2.4, 9 = v3.2.5 (tagged; CI stopped at gradlew exec-bit,
        // never published), 10 = v3.2.6 (same features; CI then exposed a
        // .gitignore-swallowed core/data/ package), 11 = v3.2.7 (both CI
        // root causes fixed; first public production release),
        // 12 = v3.2.8 (precision/maps/language), 13 = v3.2.9 (optional
        // raster street, layers icon, converged averager, intent hardening;
        // tag pushed but CI failed on invalid workflow YAML), 14 = v3.2.10
        // (clean retry: workflow YAML fixed; same feature set).
        // NOTE: v3.1.0+ test APKs are debug-signed; the first production
        // release uses the stable release key, so phones on a debug-signed
        // test build need the one-time backup/uninstall/reinstall/import
        // migration documented in RELEASE_GUIDE.md.
        minSdk = 24
        targetSdk = 34
        versionCode = 14
        versionName = "3.2.10"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GOOGLE_MAPS_API_KEY", quotedBuildConfig(googleMapsApiKey))
        manifestPlaceholders["GOOGLE_MAPS_API_KEY"] = googleMapsApiKey
        vectorDrawables {
            useSupportLibrary = true
        }
        // MapLibre ships a large native library per ABI. Field phones in
        // the target market are ARM; restricting to the two ARM ABIs
        // keeps the test APK lean (x86 emulators can use an x86 build).
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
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
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")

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

    // Open-source embedded map: MapLibre Native (OpenGL ES build of the
    // android-sdk 11.x line for maximum low-end device compatibility)
    // rendering OpenStreetMap vector tiles from OpenFreeMap. No API key.
    implementation("org.maplibre.gl:android-sdk:11.13.5")

    // Optional native Google Maps Compose engine. It is selected only when
    // BuildConfig.GOOGLE_MAPS_API_KEY is non-empty; keyless builds use
    // MapLibre/OpenStreetMap and never require Google Play Services.
    implementation("com.google.maps.android:maps-compose:6.1.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
