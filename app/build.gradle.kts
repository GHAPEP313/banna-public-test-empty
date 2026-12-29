plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Fixed TRISM+ signing, supplied only through environment variables /
// GitHub Actions secrets. No keystore or password is stored in the project.
// If the variables are absent (local build), the default debug signing is
// used instead, so the project still builds.
// Secret names are exactly: ANDROID_KEYSTORE_BASE64 (decoded by the
// workflow to a .jks file), ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS,
// ANDROID_KEY_PASSWORD. The workflow exposes the decoded file path as
// ANDROID_KEYSTORE_PATH.
val trismKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
    ?: System.getenv("TRISM_KEYSTORE_PATH")
val trismKeystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val trismKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
val trismKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")
// vc84: the Lite comparison build. Same source, same signing key, a
// different application id and name, so both installs live side by side.
// Only the lite workflow passes these; the normal build is untouched.
val appIdSuffix = (project.findProperty("appIdSuffix") as String?)
    ?.trim().orEmpty()
val appNameOverride = (project.findProperty("appName") as String?)
    ?.trim().orEmpty()
// Themes test line (2026-12-29): the separate test build passes its own
// versionCode base and versionName so it never touches the 1.0.x series.
// Absent = the normal values below, so the release build is unchanged.
val vcBaseOverride = (project.findProperty("vcBase") as String?)?.trim()?.toIntOrNull()
val versionNameOverride = (project.findProperty("versionName") as String?)?.trim().orEmpty()
val hasTrismSigning = listOf(
    trismKeystorePath,
    trismKeystorePassword,
    trismKeyAlias,
    trismKeyPassword
).all { !it.isNullOrBlank() }

android {
    namespace = "com.jaafar.prismdownload"
    compileSdk = 35

    signingConfigs {
        if (hasTrismSigning) {
            create("trism") {
                storeFile = file(trismKeystorePath!!)
                storePassword = trismKeystorePassword
                keyAlias = trismKeyAlias
                keyPassword = trismKeyPassword
                storeType = if (trismKeystorePath!!.lowercase().let {
                        it.endsWith(".p12") || it.endsWith(".pfx")
                    }) "PKCS12" else "JKS"
            }
        }
    }

    defaultConfig {
        applicationId = "com.jaafar.prismdownload" + appIdSuffix
        // One source for the label: strings.xml no longer carries it.
        resValue("string", "app_name", appNameOverride.ifBlank { "TRISM+" })
        minSdk = 26
        targetSdk = 35
        versionCode = vcBaseOverride ?: 131
        versionName = versionNameOverride.ifBlank { "1.0.95" }
        // Modern 64-bit ARM devices only (Jaafar's decision): keeps the
        // native FFmpeg + libtorrent libraries to arm64-v8a so the APK
        // stays as light as possible. No armeabi-v7a/x86/x86_64 builds.
        ndk { abiFilters += "arm64-v8a" }
        vectorDrawables { useSupportLibrary = true }
    }

    buildTypes {
        release {
            // R8: shrink + obfuscate code, shrink unused resources.
            // Rules live in proguard-rules.pro (audited: WebView JS
            // extraction, MediaGrabber, FFmpegKit JNI, Compose,
            // WorkManager, enums persisted by name).
            // AGP writes the de-obfuscation mapping to
            // app/build/outputs/mapping/release/mapping.txt — keep that
            // file private and archive it with every release build.
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            isJniDebuggable = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasTrismSigning) {
                signingConfig = signingConfigs.getByName("trism")
            }
        }
        debug {
            isMinifyEnabled = false
            if (hasTrismSigning) {
                signingConfig = signingConfigs.getByName("trism")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        // vc104: the YouTube extraction service key is compiled in from
        // the environment (GitHub secret). It is never written to a file
        // in the repository and never logged.
        buildConfig = true
    }

    defaultConfig {
        val ytKey = System.getenv("TRISM_YT_KEY").orEmpty()
        buildConfigField("String", "YT_SVC_KEY", "\"" + ytKey + "\"")
        // Boolean only: proves the secret reached the build without ever
        // writing the key itself to the log.
        println("TRISM_YT_KEY configured=" + ytKey.isNotBlank())
        // A non-secret marker inside the APK so the key's arrival can be
        // verified without ever reading the key itself.
        resValue(
            "string",
            "yt_key_present",
            if (ytKey.isNotBlank()) "true" else "false"
        )
    }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Real audio conversion (MP3/M4A/OGG/OPUS/FLAC/WAV) via FFmpeg's
    // audio package. Maintained continuation of the retired FFmpegKit;
    // same com.arthenica.ffmpegkit API, LGPL.
    implementation("dev.ffmpegkit-maintained:ffmpeg-kit-audio:8.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // Real BitTorrent: FrostWire jlibtorrent Android AAR (MIT wrapper
    // around libtorrent). abiFilters above keeps only its arm64-v8a
    // native library in the APK.
    implementation("com.frostwire:jlibtorrent-android:2.1.3.4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// Fail loudly instead of silently producing an unsigned (uninstallable)
// release APK/AAB when the signing secrets are not in the environment.
// Debug builds are unaffected.
gradle.taskGraph.whenReady {
    val releaseTask = allTasks.any { task ->
        task.name in setOf("assembleRelease", "bundleRelease", "packageRelease")
    }
    if (releaseTask && !hasTrismSigning) {
        throw GradleException(
            "TRISM+ release signing is missing: set ANDROID_KEYSTORE_PATH " +
                "(decoded .jks), ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS " +
                "and ANDROID_KEY_PASSWORD in the environment / GitHub secrets " +
                "before running assembleRelease. See RELEASE_AR.md."
        )
    }
}
