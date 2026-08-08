plugins {
    alias(libs.plugins.androidLib)
    alias(libs.plugins.kotlinCompose)
}

android {
    namespace = "com.example.clipstack.feature.editor"
    compileSdk = 37
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures { compose = true }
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



