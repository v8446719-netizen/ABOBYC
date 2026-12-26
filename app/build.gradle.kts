plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.abobyc.assistant"
    compileSdk = 34

    defaultConfig {
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        applicationId = "com.abobyc.assistant"
        minSdk = 26
        targetSdk = 34
        versionCode = 86
        versionName = "5.36"
    }

    signingConfigs {
        create("release") {
            // Постоянный ключ: обновления ставятся поверх прошлой версии
            storeFile = file("release.jks")
            storePassword = "abobyc123"
            keyAlias = "abobyc"
            keyPassword = "abobyc123"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(files("libs/sherpa-onnx.aar"))
    // живой сканер QR без разрешения на камеру
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    // чтение QR-кодов
    implementation("com.google.zxing:core:3.5.3")
    // встроенный ИИ на телефоне
    implementation("com.google.mediapipe:tasks-genai:0.10.27")
}
