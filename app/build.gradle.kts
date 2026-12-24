plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.practice.pooloverlay"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.practice.pooloverlay"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "6.4"
        ndk {
            abiFilters += setOf("arm64-v8a")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation("org.opencv:opencv:4.9.0")
    testImplementation("junit:junit:4.13.2")
}
