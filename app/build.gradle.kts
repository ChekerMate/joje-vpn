plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

android {
    namespace = "ir.joje.vpn"
    compileSdk = 34
    defaultConfig {
        applicationId = "ir.joje.vpn"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "0.3.1"
        // Galaxy A21s is arm64; keep APK small for slow internet.
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    buildTypes {
        release { isMinifyEnabled = false }
        debug { }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }; jniLibs { useLegacyPackaging = true } }
}

dependencies {
    // Official WireGuard Android tunnel library (GoBackend + config parser). REAL core.
    implementation("com.wireguard.android:tunnel:1.0.20230706")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    // Phase 1A sing-box libbox + Phase 1B OpenVPN3: AARs built in CI
    // (gomobile / NDK) and dropped into app/libs/. Bridge code uses
    // reflection, so the app also builds/runs honestly without them.
    if (file("libs/libbox.aar").exists()) implementation(files("libs/libbox.aar"))
    if (file("libs/openvpn3.aar").exists()) implementation(files("libs/openvpn3.aar"))
}
