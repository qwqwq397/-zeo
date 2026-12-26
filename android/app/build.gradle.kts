plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.example.iloveyou"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.iloveyou.meijian"
        minSdk = 24
        targetSdk = 37
        versionCode = 18
        versionName = "1.4.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val isolated = providers.gradleProperty("isolatedTests").orNull == "true"
    buildTypes {
        debug {
            // Isolated instrumentation must never reuse the developer's session or database.
            if (isolated) applicationIdSuffix = ".isolated"
            val host = if (isolated && providers.gradleProperty("adbReverse").orNull == "true") "127.0.0.1" else "10.0.2.2"
            val port = if (isolated) 18766 else 8765
            buildConfigField("String", "API_BASE", "\"http://$host:$port\"")
        }
        create("pai") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".pai"
            matchingFallbacks += listOf("debug")
            buildConfigField("String", "API_BASE", "\"http://10.0.2.2:18765\"")
        }
        create("beta") {
            applicationIdSuffix = ".beta"
            isDebuggable = false
            matchingFallbacks += listOf("release")
            ndk { abiFilters += "arm64-v8a" }
            buildConfigField("String", "API_BASE", "\"https://47.110.65.253:18443\"")
        }
        release {
            buildConfigField("String", "API_BASE", "\"https://api.example.invalid\"")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.compose.material3)
    implementation("androidx.compose.material:material-icons-extended-android:1.7.8") { isTransitive = false }
    implementation("androidx.compose.material:material-icons-core-android:1.7.8") { isTransitive = false }
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.google.mediapipe:tasks-vision:0.10.26")
    val filament = "1.68.3"
    implementation("com.google.android.filament:filament-android:$filament")
    implementation("com.google.android.filament:gltfio-android:$filament")
    implementation("com.google.android.filament:filament-utils-android:$filament")
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    constraints {
        implementation("com.google.errorprone:error_prone_annotations:2.36.0")
        androidTestImplementation("com.google.errorprone:error_prone_annotations:2.36.0")
    }
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
