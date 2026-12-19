plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.luminacam.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.luminacam.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "3.0.0"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    androidResources {
        noCompress += listOf("tflite", "onnx")
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.05.00"))

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.0")
    implementation("androidx.activity:activity-compose:1.9.0")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // CameraX (literal version strings for CodeAssist dependency resolver)
    implementation("androidx.camera:camera-core:1.3.3")
    implementation("androidx.camera:camera-camera2:1.3.3")
    implementation("androidx.camera:camera-lifecycle:1.3.3")
    implementation("androidx.camera:camera-video:1.3.3")
    implementation("androidx.camera:camera-view:1.3.3")
    implementation("androidx.camera:camera-extensions:1.3.3")

    // Assistente de Composição opcional (não é um dos 4 modelos principais de foto)
    implementation("com.google.mlkit:object-detection:17.0.1")

    // Runtimes dos 4 modelos neurais principais (100% offline, CPU-first):
    // 1. MobileNetV4 (LiteRT) • 2. MediaPipe Selfie Multiclass Segmenter (LiteRT)
    implementation("com.google.ai.edge.litert:litert:1.4.2")
    // 3. Real-ESRGAN-x4plus (ONNX) • 4. FBCNN Color (ONNX)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")

    // OpenCV Android SDK (prebuilt AAR on Maven Central - no NDK build required)
    implementation("org.opencv:opencv:4.9.0")

    // Exif & Coroutines
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
