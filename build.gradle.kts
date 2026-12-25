buildscript {
    dependencies {
        // The Android Gradle plugin compiles Kotlin code itself. This line sets the version of the compiler.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlin.get()}")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
