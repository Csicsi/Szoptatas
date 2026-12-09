plugins {
    id("com.android.application")
    id("com.google.devtools.ksp")
}

android {
    namespace = "hu.csicsi.szoptatas"
    compileSdk = 37 // AppFunctions (Gemini) needs 37

    defaultConfig {
        applicationId = "hu.csicsi.szoptatas"
        minSdk = 26
        targetSdk = 36
        // CI build number, so every release is a newer version (Obtainium / Android updates)
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = 100 + build
        versionName = "2.$build"
    }

    // Fixed key so updates install over each other and phone + watch share a signature.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/szoptatas.jks")
            storePassword = "szoptatas"
            keyAlias = "szoptatas"
            keyPassword = "szoptatas"
        }
        // Google Play upload key: only available in CI (GitHub secrets), never in the repo
        val uploadStore = System.getenv("UPLOAD_KEYSTORE")
        if (uploadStore != null) {
            create("release") {
                storeFile = file(uploadStore)
                storePassword = System.getenv("UPLOAD_KEYSTORE_PASSWORD")
                keyAlias = "upload"
                keyPassword = System.getenv("UPLOAD_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    // Google Play in-app updates ("Új verzió érhető el" popup)
    implementation("com.google.android.play:app-update:2.1.0")
    // Gemini / agents can call Noel's functions (Android 16+, test)
    implementation("androidx.appfunctions:appfunctions:1.0.0")
    ksp("androidx.appfunctions:appfunctions-compiler:1.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
