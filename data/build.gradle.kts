plugins {
    alias(libs.plugins.androidLib)
}

android {
    namespace = "com.example.clipstack.data"
    compileSdk = 37
    defaultConfig {
        minSdk = 24
        buildConfigField("boolean", "ALLOW_PRO_OVERRIDE", "false")
    }
    buildTypes {
        debug {
            // Flip to "true" to unlock Pro features locally without a purchase.
            // Leave it "false" to exercise the real paywall.
            buildConfigField("boolean", "ALLOW_PRO_OVERRIDE", "false")
        }
        release {
            buildConfigField("boolean", "ALLOW_PRO_OVERRIDE", "false")
        }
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
    api(project(":domain"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.billing.ktx)
}

