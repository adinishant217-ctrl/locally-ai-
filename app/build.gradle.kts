plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.bitnetagent"
    compileSdk = 35
    ndkVersion = "26.1.10909125"

    // GGUF model weights are already compressed; avoid spending CI time recompressing them.
    androidResources {
        noCompress += listOf("gguf", "onnx", "bin")
    }

    defaultConfig {
        applicationId = "com.example.bitnetagent"
        minSdk = 30
        targetSdk = 35
        versionCode = 7
        versionName = "1.6"

        ndk {
            abiFilters += listOf("arm64-v8a")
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
}

dependencies {
    implementation("io.github.aatricks:llmedge:0.4.7.2")
    implementation("com.github.rhythmcache:adb-kt:1.0.13") {
        // adb-kt's legacy BC provider duplicates the newer provider brought by the app graph.
        exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
    }
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    testImplementation("junit:junit:4.13.2")
}
