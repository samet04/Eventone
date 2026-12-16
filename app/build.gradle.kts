plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// "owner/name" on GitHub, from gradle.properties. Empty turns the update check off.
val githubRepository = providers.gradleProperty("githubRepository").getOrElse("").trim()
require(githubRepository.isEmpty() || githubRepository.matches(Regex("[\\w.-]+/[\\w.-]+"))) {
    "githubRepository must look like owner/name, but is '$githubRepository'"
}

android {
    namespace = "com.example.equalizer"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.ossbsa.eventone"
        minSdk = 28 // android.media.audiofx.DynamicsProcessing
        targetSdk = 37
        versionCode = 2
        versionName = "1.0.1"

        buildConfigField("String", "GITHUB_REPOSITORY", "\"$githubRepository\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                // Shrinks and optimizes all code. Limiting this to the libraries with packageScope
                // produced an APK that crashed on start (IllegalAccessError in kotlin.collections).
                enable = true
            }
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
    androidResources {
        // Lists the translations in the per-app language settings of Android 13 and later.
        generateLocaleConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}