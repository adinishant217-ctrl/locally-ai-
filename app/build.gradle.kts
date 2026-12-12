plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.bitnetagent"
    compileSdk = 35
    ndkVersion = "26.1.10909125"

    // Model weights are pre-compressed; do not recompress multi-gigabyte APK assets.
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

    packaging {
        resources {
            excludes += "META-INF/versions/**/OSGI-INF/MANIFEST.MF"
            pickFirsts += "META-INF/LICENSE.md"
        }
        jniLibs {
            // Sherpa-ONNX bundles the same ONNX Runtime native library as the
            // explicit ONNX Runtime dependency used by the InDIM classifier.
            pickFirsts += "lib/arm64-v8a/libonnxruntime.so"
        }
    }

}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// adb-kt and other native dependencies can bring two BC generations into the app.
// Keep the modern provider and remove the legacy artifact from every configuration.
configurations.configureEach {
    // Map the legacy JDK15-18 artifacts to the equivalent modern JDK18+ artifacts.
    // Keeping both generations causes duplicate org.bouncycastle.* classes at D8 time.
    resolutionStrategy.dependencySubstitution {
        substitute(module("org.bouncycastle:bcprov-jdk15to18"))
            .using(module("org.bouncycastle:bcprov-jdk18on:1.85"))
        substitute(module("org.bouncycastle:bcpkix-jdk15to18"))
            .using(module("org.bouncycastle:bcpkix-jdk18on:1.85"))
        substitute(module("org.bouncycastle:bcutil-jdk15to18"))
            .using(module("org.bouncycastle:bcutil-jdk18on:1.85"))
    }
}

dependencies {
    implementation("io.github.aatricks:llmedge:0.4.7.2")
    implementation("com.github.rhythmcache:adb-kt:1.0.13")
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
