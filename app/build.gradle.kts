plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing is only configured when the keystore exists (CI restores it from the
// SIGNING_KEY_BASE64 secret) and SIGNING_PASSWORD is set. Otherwise release builds stay
// unsigned and debug builds use the standard debug key, so the project always builds.
val releaseKeystore = rootProject.file("signing/release.jks")
val signingPassword: String? = System.getenv("SIGNING_PASSWORD")?.takeIf { it.isNotEmpty() }

android {
    namespace = "io.github.kimlca.assistanttobring"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.kimlca.assistanttobring"
        // Android 10: the Gemini app itself requires Android 10+, so nothing
        // below that can use the voice workflow this app exists for.
        minSdk = 29
        targetSdk = 37
        versionCode = (property("bring.versionCode") as String).toInt()
        versionName = property("bring.versionName") as String

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseKeystore.exists() && signingPassword != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = signingPassword
                keyAlias = "release"
                keyPassword = signingPassword
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // Lets Android 13+ offer the app language (English/German) in the system settings.
    // localeFilters drops the libraries' other translations, so the app stays in one
    // language and the system only offers these two.
    androidResources {
        generateLocaleConfig = true
        localeFilters += listOf("en", "de")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.work.runtime.ktx)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
