import java.util.Properties

plugins {
    alias(libs.plugins.androidApp)
    alias(libs.plugins.kotlinCompose)
}

/**
 * Release signing credentials, kept out of source control.
 * Provide them in `keystore.properties` (gitignored) or as environment
 * variables on CI. When absent, the release build falls back to unsigned output
 * so local `assembleRelease` still works.
 */
val keystoreProperties: Properties? = rootProject.file("keystore.properties")
    .takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

fun signingValue(key: String, envName: String): String? =
    keystoreProperties?.getProperty(key) ?: System.getenv(envName)

android {
    namespace = "com.example.clipstack"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.clipstack.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val storePath = signingValue("storeFile", "CLIPSTACK_STORE_FILE")
            val storePass = signingValue("storePassword", "CLIPSTACK_STORE_PASSWORD")
            val key = signingValue("keyAlias", "CLIPSTACK_KEY_ALIAS")
            val keyPass = signingValue("keyPassword", "CLIPSTACK_KEY_PASSWORD")

            if (storePath != null && storePass != null && key != null && keyPass != null) {
                storeFile = rootProject.file(storePath)
                storePassword = storePass
                keyAlias = key
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Only attach the signing config once real credentials are present,
            // otherwise Gradle fails the build on a half-configured config.
            signingConfig = signingConfigs.getByName("release")
                .takeIf { it.storeFile != null }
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
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation(project(":feature-home"))
    implementation(project(":feature-editor"))
    implementation(project(":feature-export"))
    implementation(project(":feature-settings"))
    implementation(project(":feature-project"))
    implementation(project(":core-renderer"))
    implementation(project(":core-export"))
    implementation(project(":core-media"))
    implementation(project(":common-ui"))
    implementation(project(":domain"))
    implementation(project(":data"))

    implementation(libs.koin.android)
    implementation(libs.koin.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.compose.icons.extended)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(project(":core-media"))
    androidTestImplementation(libs.kotlinx.coroutines.core)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

