plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val sdkVersion: String = providers.gradleProperty("sdkVersion").get()

android {
    namespace = "io.esimplified.consumercheck"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.esimplified.consumercheck"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            signingConfig = signingConfigs.getByName("debug")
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
    implementation("io.github.esimplified:android-sdk:$sdkVersion")
    implementation("io.github.esimplified:android-sdk-koin:$sdkVersion")
}
