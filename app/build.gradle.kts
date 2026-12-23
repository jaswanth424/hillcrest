plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The google-services plugin needs app/google-services.json (downloaded from the Firebase console).
// Without it the app still compiles and shows a "Firebase not configured" screen.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.lottogroup.app649"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lottogroup.app649"
        minSdk = 26
        targetSdk = 35
        versionCode = 9
        versionName = "1.8"
        val adminEmail = (project.findProperty("ADMIN_EMAIL") as String?) ?: "admin@example.com"
        buildConfigField("String", "ADMIN_EMAIL", "\"$adminEmail\"")
        buildConfigField("boolean", "USE_EMULATOR", "false")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Separate "Lotto Demo" app that only talks to the local Firebase emulators (tools/demo/run.mjs).
        create("demo") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".demo"
            matchingFallbacks += "debug"
            buildConfigField("boolean", "USE_EMULATOR", "true")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The past draws file (lotto649-history.csv) is shared with the web app.
    sourceSets { getByName("main").assets.srcDirs("src/main/assets", "../web/public/data") }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-messaging")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    // On-device text recognition for scanning winning numbers from photos (model bundled in the app; images never leave the phone).
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // QR codes for SplitBill: draws them and reads them from a photo, on the phone.
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
}
