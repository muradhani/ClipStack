plugins {
    alias(libs.plugins.androidLib)
}

android {
    namespace = "com.example.clipstack.domain"
    compileSdk = 37
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    
}

dependencies {
    
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
}

