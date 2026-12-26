import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use(::load)
}

fun signingProp(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty(propKey)?.takeIf { it.isNotBlank() }

val releaseStorePath = signingProp("VAULTX_KEYSTORE_PATH", "vaultx.keystore.path")
val releaseStorePass = signingProp("VAULTX_KEYSTORE_PASSWORD", "vaultx.keystore.password")
val releaseKeyAlias = signingProp("VAULTX_KEY_ALIAS", "vaultx.key.alias")
val releaseKeyPass = signingProp("VAULTX_KEY_PASSWORD", "vaultx.key.password")
val hasReleaseSigning = !releaseStorePath.isNullOrBlank() &&
    !releaseStorePass.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPass.isNullOrBlank() &&
    file(releaseStorePath).isFile

android {
    namespace = "com.vaultx.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vaultx.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // No GCP project ID or OAuth client ID is embedded in source (kept out of the public repo).
        // Android OAuth clients are matched automatically by Google Play Services using package name + signing SHA-1.
        buildConfigField("String", "DRIVE_OAUTH_PROJECT_ID", "\"\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStorePath!!)
                storePassword = releaseStorePass
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPass
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }
    buildTypes {
        debug {
            // No client ID embedded; AuthorizationClient matches package name + signing SHA-1 automatically.
            buildConfigField("String", "DRIVE_OAUTH_CLIENT_ID", "\"\"")
        }
        release {
            // Do not embed the debug Android OAuth client ID in release builds.
            buildConfigField("String", "DRIVE_OAUTH_CLIENT_ID", "\"\"")
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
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
    kotlinOptions { jvmTarget = "17" }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // Optional Privacy Mode file encryption (used only when user enables encryption)
    implementation("com.google.crypto.tink:tink-android:1.21.0")
    // Bundled on-device offline OCR (Latin v2 model included in APK; no cloud calls)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.credentials:credentials:1.5.0")
    // Explicitly declare ExifInterface (used directly by VaultRepository.kt; previously transitive 1.0.0 via ML Kit vision-common:17.3.0).
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Google Identity Services AuthorizationClient for per-user Google Drive (`drive.file` scope only)
    implementation("com.google.android.gms:play-services-auth:21.3.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
