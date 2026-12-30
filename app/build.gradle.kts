plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.findmyphone.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.findmyphone.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.4"
    }
    val ks = rootProject.file("keystore/release.jks")
    signingConfigs {
        if (ks.exists()) create("release") {
            storeFile = ks
            val pw = rootProject.file("keystore/password.txt").readText().trim()
            storePassword = pw; keyAlias = "findmyphone"; keyPassword = pw
        }
    }
    buildTypes {
        debug { ndk { abiFilters += listOf("arm64-v8a", "x86_64") } }
        release {
            isMinifyEnabled = false
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            signingConfig = signingConfigs.findByName("release")
        }
    }
    androidResources {
        noCompress += listOf("ort", "onnx", "mp3")
        generateLocaleConfig = true
    }
    packaging {
        // Only the JNI library and ONNX Runtime are used from the speech AAR.
        jniLibs.excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all { it.systemProperty("robolectric.graphicsMode", "NATIVE"); it.systemProperty("evalDir", System.getenv("EVAL_DIR") ?: ""); it.systemProperty("shotDir", System.getenv("SHOT_DIR") ?: ""); it.maxHeapSize = "3g"; it.testLogging.showStandardStreams = true }
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))
    // Java API and JNI bridge only (see jniLibs); the ONNX Runtime 1.32.0 library itself comes with sherpa-onnx.
    implementation(files("libs/onnxruntime-java-1.32.0.jar"))
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    testImplementation("junit:junit:4.13.2")
    testRuntimeOnly("com.microsoft.onnxruntime:onnxruntime:1.32.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core:1.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
