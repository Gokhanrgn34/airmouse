plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.gokhan.airmouse"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.gokhan.airmouse"
        minSdk = 28
        targetSdk = 34
        // Her derlemede artar: eski sürümün üstüne güncellenebilir.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0.$versionCode"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    // İmza anahtarı repoda DEĞİL: GitHub Secrets'tan gelir.
    val anahtar = System.getenv("KEYSTORE_FILE")
    if (anahtar != null) {
        signingConfigs.create("sabit") {
            storeFile = file(anahtar)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = "airmouse"
            keyPassword = System.getenv("KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("sabit") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = false
        }
    }
    lint { checkReleaseBuilds = false }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(project(":core"))
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    implementation("com.google.mediapipe:tasks-vision:0.10.14")
}
