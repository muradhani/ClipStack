import java.util.Properties

plugins {
    alias(libs.plugins.androidLib)
}

/**
 * Resolves the Pixabay API key without committing it to source control.
 * Order: local.properties (developer machines) -> PIXABAY_API_KEY env var (CI).
 * An absent key simply disables the online library; the bundled catalog still works.
 * Get a free key by signing up at https://pixabay.com/api/docs/
 */
val pixabayApiKey: String = run {
    val localProperties = rootProject.file("local.properties")
    val fromLocalProperties = if (localProperties.exists()) {
        Properties().apply { localProperties.inputStream().use(::load) }
            .getProperty("PIXABAY_API_KEY")
    } else {
        null
    }
    fromLocalProperties ?: System.getenv("PIXABAY_API_KEY") ?: ""
}

android {
    namespace = "com.example.clipstack.core.media"
    compileSdk = 37
    defaultConfig {
        minSdk = 24
        buildConfigField("String", "PIXABAY_API_KEY", "\"$pixabayApiKey\"")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(project(":domain"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
}

