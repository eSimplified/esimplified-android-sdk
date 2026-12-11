plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.maven.publish)
    alias(libs.plugins.dokka)
}

android {
    namespace = "io.esimplified.sdk.koin"
    compileSdk = libs.versions.android.sdk.compile.get().toInt()

    defaultConfig {
        minSdk = libs.versions.android.sdk.min.get().toInt()
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        coreLibrariesVersion = libs.versions.kotlin.consumer.min.get()
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_1)
            apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_1)
        }
    }
}

dependencies {
    api(project(":sdk"))
    api(libs.koin.core)

    testImplementation("junit:junit:4.13.2")
}

mavenPublishing {
    coordinates("io.github.esimplified", "android-sdk-koin", "5.0.0")

    pom {
        name.set("eSIMplified Android SDK Koin add-on")
        description.set("Koin module exposing the eSIMplified Android SDK repositories")
        url.set("https://github.com/eSimplified/esimplified-android-sdk")

        licenses {
            license {
                name.set("The Apache License, Version 2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
            }
        }
        developers {
            developer {
                id.set("esimplified")
                name.set("eSimplified")
                email.set("kieranwoodrow@gmail.com")
            }
        }
        scm {
            connection.set("scm:git:git://github.com/eSimplified/esimplified-android-sdk.git")
            developerConnection.set("scm:git:ssh://github.com/eSimplified/esimplified-android-sdk.git")
            url.set("https://github.com/eSimplified/esimplified-android-sdk")
        }
    }

    publishToMavenCentral(com.vanniktech.maven.publish.SonatypeHost.CENTRAL_PORTAL, automaticRelease = true)
    if (project.providers.gradleProperty("signingInMemoryKey").isPresent) {
        signAllPublications()
    }
}
