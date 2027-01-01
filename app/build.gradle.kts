import com.android.build.api.variant.ResValue
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.raahi"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.openraahi"     // change this to a name of your own before you publish
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }     // phones, and emulators on a PC
        versionName = "1.0"
    }
    buildTypes {
        release { isMinifyEnabled = true; isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") }     // unsigned: add a signingConfig of your own
        debug { applicationIdSuffix = ".debug"; versionNameSuffix = "-debug" }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    testOptions { unitTests.isReturnDefaultValues = true }
}
// home-screen shortcuts name the app's id, which differs between debug and release
androidComponents.onVariants { v -> v.resValues.put(v.makeResValueKey("string", "app_id"), ResValue(v.applicationId.get())) }
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    val bom = platform("androidx.compose:compose-bom:2025.04.01")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.car.app:app:1.4.0")
    implementation("org.maplibre.gl:android-sdk:13.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.zxing:core:3.5.3")
    // reads papers on the phone; the model comes from Play services, so it adds little to the app
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
}
