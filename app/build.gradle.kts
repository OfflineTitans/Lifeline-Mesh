plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.offlinetitans.lifeline"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.offlinetitans.lifeline"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Configurable branding: change `appName` in gradle.properties
        resValue("string", "app_name", (project.findProperty("appName") as String?) ?: "Lifeline Mesh")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    testOptions { unitTests.isReturnDefaultValues = true }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.3")
    implementation("androidx.activity:activity-compose:1.9.0")

    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.work:work-runtime-ktx:2.9.0")

    // Google Maven (google() repository). Both versions are listed in Google's official "Set up Google Play services" table.
    // See docs/DEPENDENCY_VERIFICATION.md for evidence and for the newer versions that also exist (nearby 19.5.1, location 21.4.0).
    implementation("com.google.android.gms:play-services-nearby:19.3.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

    // Ed25519 / X25519 / HKDF / ChaCha20-Poly1305 (same primitives as libsodium)
    // Maven Central. 1.13.0 published April 2024; 1.20.0 is the newest per Tink docs. Only subtle.* classes are used.
    implementation("com.google.crypto.tink:tink-android:1.13.0")

    // Maven Central. 6.1.18 (Jan 2024) is the release named in the osmdroid README. The project was archived in Nov 2024.
    implementation("org.osmdroid:osmdroid-android:6.1.18")

    // JVM unit tests (./gradlew testDebugUnitTest): real MeshEngine + Crypto on the JVM
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")        // real org.json instead of the android.jar stubs
    // Instrumented tests (need a device/emulator): Room DAO queries
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test:runner:1.5.2")
}
