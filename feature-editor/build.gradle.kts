import java.util.Properties

plugins {
    alias(libs.plugins.androidLib)
    alias(libs.plugins.kotlinCompose)
}

/**
 * Resolves a build-time value without committing it to source control.
 * Order: local.properties (developer machines) -> environment variable (CI).
 */
fun resolveSetting(name: String): String {
    val localProperties = rootProject.file("local.properties")
    val fromLocalProperties = if (localProperties.exists()) {
        Properties().apply { localProperties.inputStream().use(::load) }.getProperty(name)
    } else {
        null
    }
    return fromLocalProperties ?: System.getenv(name) ?: ""
}

// Production path: captions go through a backend proxy that holds the key
// (see backend/gemini-proxy). The key itself is only embedded in debug builds.
val geminiProxyUrl: String = resolveSetting("GEMINI_PROXY_URL")
val geminiApiKey: String = resolveSetting("GEMINI_API_KEY")

android {
    namespace = "com.example.clipstack.feature.editor"
    compileSdk = 37
    defaultConfig {
        minSdk = 24
        buildConfigField("String", "GEMINI_PROXY_URL", "\"$geminiProxyUrl\"")
        buildConfigField("String", "GEMINI_API_KEY", "\"\"")
        // Canned transcript instead of a real Gemini call. Forced off for release
        // below so the stub can never reach users.
        buildConfigField("boolean", "USE_TRANSCRIPTION_STUB", "false")
    }
    buildTypes {
        debug {
            buildConfigField("String", "GEMINI_API_KEY", "\"$geminiApiKey\"")
            // Flip to "true" locally to iterate on the transcription UI without
            // burning API quota.
            buildConfigField("boolean", "USE_TRANSCRIPTION_STUB", "false")
        }
        release {
            buildConfigField("boolean", "USE_TRANSCRIPTION_STUB", "false")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.compose.icons.core)
    implementation(libs.compose.icons.extended)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(project(":common-ui"))
    implementation(project(":core-renderer"))
    implementation(project(":domain"))

    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.google.generativeai)

    // Vosk - on-device speech recognition from audio files (no microphone)
    implementation("com.alphacephei:vosk-android:0.3.47")

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}



