// AGP 9's built-in Kotlin defaults to 2.2.10. These classpaths keep Kotlin 2.4.21
// and KSP 2.3.14, which Miuix 0.9.4's stdlib and the Compose compiler need.
buildscript {
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
        classpath("com.google.devtools.ksp:symbol-processing-gradle-plugin:2.3.14")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
