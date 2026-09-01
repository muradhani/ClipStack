plugins {
    alias(libs.plugins.androidLib)
}

android {
    namespace = "com.example.clipstack.core.export"
    compileSdk = 37
    defaultConfig { minSdk = 24 }
}

dependencies {
    implementation(project(":core-renderer"))
    implementation(project(":domain"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.common)

    testImplementation(libs.junit)
}
