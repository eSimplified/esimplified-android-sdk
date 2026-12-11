plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.binary.compatibility.validator)
    alias(libs.plugins.dokka)
}

dependencies {
    dokka(project(":sdk"))
    dokka(project(":sdk-koin"))
}

dokka {
    moduleName.set("eSimplified Android SDK")
}
