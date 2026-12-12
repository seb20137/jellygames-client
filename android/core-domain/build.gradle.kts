plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "org.jellygames.core.domain"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(project(":core-stream"))
    implementation("com.google.zxing:core:3.5.4")
    implementation("androidx.tvprovider:tvprovider:1.1.0")
}
