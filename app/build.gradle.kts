plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

android {
    namespace = "com.holyvideo.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.holyvideo.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 169
        versionName = "1.7.144"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = false
            enableV4Signing = false
        }
    }

    buildTypes {
        // AGP 9.3+ optimization DSL turns on R8, optimized resource shrinking,
        // and the default Android keep rules (proguard-android-optimize.txt).
        // Custom rules live in src/main/keepRules/*.keep and apply to every
        // optimized variant. debug stays unminified. R8 writes mapping.txt
        // under app/build/outputs/mapping; that directory is gitignored.
        release {
            optimization {
                enable = true
            }
        }
        create("nodebug") {
            initWith(getByName("debug"))
            isDebuggable = false
            optimization {
                enable = true
            }
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        compose = true
        buildConfig = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets.named("main") {
        jniLibs.srcDir("build/cms-tls/jniLibs")
        jniLibs.srcDir("build/plugin-qjs/jniLibs")
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/license.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/notice.txt",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/INDEX.LIST",
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.splashscreen)
    releaseImplementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.miuix.ui)
    implementation(libs.miuix.icons)
    implementation(libs.miuix.preference)
    implementation(libs.miuix.blur)
    implementation(libs.miuix.material)
    implementation(libs.miuix.glass)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.viewpager2)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.material)
    implementation(libs.androidx.security)
    implementation(libs.coroutines)
    implementation(libs.serialization.json)
    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)
    implementation(libs.gsy.java)
    implementation(libs.gsy.exo2)
    // Same 1.10.1 GSY 14.1.0 already brings in. Declared so CMS can construct
    // HlsMediaSource directly. The resolution rule below refuses a newer Media3.
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.extractor)
    implementation(libs.media3.muxer)
    implementation(libs.androidx.webkit)
    // MIT SDK. Do not replace this with the AGPL piko application.
    implementation(libs.pikpak)
    implementation(libs.ktor.okhttp)
    implementation(libs.jsoup)
    testImplementation(libs.junit)
    testImplementation("org.robolectric:robolectric:4.14.1")
}

val buildCmsTls = tasks.register<Exec>("buildCmsTls") {
    val script = rootProject.layout.projectDirectory.file("rust/cms-tls/build-android.sh")
    commandLine("bash", script.asFile.absolutePath)
    workingDir(rootProject.layout.projectDirectory)
    inputs.file(script)
    inputs.dir(rootProject.layout.projectDirectory.dir("rust/cms-tls/src"))
    inputs.file(rootProject.layout.projectDirectory.file("rust/cms-tls/Cargo.toml"))
    inputs.file(rootProject.layout.projectDirectory.file("rust/cms-tls/Cargo.lock"))
    outputs.dir(layout.buildDirectory.dir("cms-tls/jniLibs"))
}

val buildQuickJs = tasks.register<Exec>("buildQuickJs") {
    val script = rootProject.layout.projectDirectory.file("native/build-quickjs.sh")
    commandLine("bash", script.asFile.absolutePath, "android")
    workingDir(rootProject.layout.projectDirectory)
    inputs.file(script)
    inputs.dir(rootProject.layout.projectDirectory.dir("native"))
    inputs.dir(rootProject.layout.projectDirectory.dir("third_party/quickjs"))
    outputs.dir(layout.buildDirectory.dir("plugin-qjs/jniLibs"))
}

tasks.configureEach {
    if (name.startsWith("merge") && name.contains("JniLib")) {
        dependsOn(buildCmsTls)
        dependsOn(buildQuickJs)
    }
}

configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "androidx.media3") {
            useVersion(libs.versions.media3.get())
            because("Pin to GSY 14.1.0 transitive Media3; do not upgrade")
        }
    }
}
