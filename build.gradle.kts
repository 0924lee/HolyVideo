// AGP 9's built-in Kotlin defaults to 2.2.10. These classpaths keep Kotlin 2.5.0
// and KSP 2.3.14 (KSP 2.x is independent of the Kotlin compiler version).
buildscript {
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
        classpath("com.google.devtools.ksp:symbol-processing-gradle-plugin:2.3.14")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
