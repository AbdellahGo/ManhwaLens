plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.siwis.local"
    compileSdk = 36
    defaultConfig {
        applicationId = "org.siwis.local"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    sourceSets["main"].assets.srcDir("../engine-cache/voice/assets")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(files("../engine-cache/voice/libs/sherpa-onnx-static-link-onnxruntime-2.0.4.aar"))
    implementation(files("../engine-cache/voice/libs/piper-phonemize-1.6.1.aar"))
}
apply(from = "../tools/verify-engines.gradle")
