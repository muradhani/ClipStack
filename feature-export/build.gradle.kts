plugins {
    alias(libs.plugins.androidLib)
    alias(libs.plugins.kotlinCompose)
}

android {
    namespace = "com.example.clipstack.feature.export"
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
    implementation(libs.compose.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(project(":common-ui"))
    implementation(project(":domain"))
    implementation(project(":core-export"))
    implementation(project(":core-renderer"))
    implementation(project(":data"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.koin.compose)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.common)

    testImplementation(libs.junit)
}


