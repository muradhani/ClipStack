import java.util.Properties

plugins {
    alias(libs.plugins.androidLib)
    alias(libs.plugins.kotlinCompose)
}

/**
 * Resolves the Gemini API key without committing it to source control.
 * Order: local.properties (developer machines) -> GEMINI_API_KEY env var (CI).
 * Absent key yields an empty string, which disables the remote transcription path.
 */
val geminiApiKey: String = run {
    val localProperties = rootProject.file("local.properties")
    val fromLocalProperties = if (localProperties.exists()) {
        Properties().apply { localProperties.inputStream().use(::load) }
            .getProperty("GEMINI_API_KEY")
    } else {
        null
    }
    fromLocalProperties ?: System.getenv("GEMINI_API_KEY") ?: ""
}

android {
    namespace = "com.example.clipstack.feature.editor"
    compileSdk = 37
    defaultConfig {
        minSdk = 24
        buildConfigField("String", "GEMINI_API_KEY", "\"$geminiApiKey\"")
        // Canned transcript instead of a real Gemini call. Forced off for release
        // below so the stub can never reach users.
        buildConfigField("boolean", "USE_TRANSCRIPTION_STUB", "false")
    }
    buildTypes {
        debug {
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



