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
        versionCode = 287
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
        // Three Flutter engines make a universal APK about 575MB. This package
        // keeps arm64-v8a, which is the ABI of the phones used to test LeePark.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        getByName("debug") {
            // Official HolyVideo debug cert; on machines without the /workspace backup fall back
            // to the standard Android debug keystore (~/.android/debug.keystore).
            val official = file("/workspace/keystore-backup-2026-11-29/debug.keystore")
            val localOfficial = File(
                System.getProperty("user.home"),
                ".android/holyvideo-debug.keystore",
            )
            val localDebug = File(
                System.getProperty("user.home"),
                ".android/debug.keystore",
            )
            storeFile = when {
                official.isFile -> official
                localOfficial.isFile -> localOfficial
                else -> localDebug
            }
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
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
        isCoreLibraryDesugaringEnabled = true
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
        // 移植的 Hentai-Park Rust 核心：libpark_ffi.so 与 uniffi 生成的 Kotlin 绑定。
        jniLibs.srcDir(file("build/generated/leepark-native/jniLibs"))
        kotlin.directories.add(file("build/generated/leepark-native/kotlin").absolutePath)
        assets.srcDir(rootProject.file("leepark-native/assets"))
        assets.srcDir(rootProject.file("leepark-native/apk-assets"))
    }

    packaging {
        // Store native libraries compressed. An uncompressed arm64 Flutter
        // engine alone is 165MB and the artifact copy rejects files over 100MB.
        jniLibs {
            useLegacyPackaging = true
        }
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
    implementation("com.google.crypto.tink:tink-android:1.21.0")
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
    // LeePark's Flutter module. debug uses the debug engine; nodebug and release
    // use the AOT release build. CmsPlayerActivity is not on this path.
    debugImplementation("com.Leepark.Lee_park:flutter_debug:1.0")
    add("nodebugImplementation", "com.Leepark.Lee_park:flutter_release:1.0")
    releaseImplementation("com.Leepark.Lee_park:flutter_release:1.0")
    implementation("com.google.android.gms:play-services-basement:18.4.0")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    // MIT SDK. Do not replace this with the AGPL piko application.
    implementation(libs.pikpak)
    implementation(libs.ktor.okhttp)
    // HTTP/2 + brotli for LeePark's source/image requests. Do not add
    // okhttp-zstd: its zstd-kmp JNI looks up ZstdCompressor/ZstdDecompressor by
    // name, which R8 removes without consumer keep rules and then aborts the
    // process on the first zstd response. Brotli/gzip are pure Java.
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.squareup.okhttp3:okhttp-brotli:5.5.1")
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

val buildLeeParkAar = tasks.register<Exec>("buildLeeParkAar") {
    val script = rootProject.layout.projectDirectory.file("leepark/tools/build_aar.sh")
    commandLine("bash", script.asFile.absolutePath)
    workingDir(rootProject.layout.projectDirectory.dir("leepark"))
    environment("ANDROID_HOME", System.getenv("ANDROID_HOME") ?: "/opt/android-sdk")
    environment("ANDROID_SDK_ROOT", System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME") ?: "/opt/android-sdk")
    if (System.getenv("FLUTTER_ROOT") != null) environment("FLUTTER_ROOT", System.getenv("FLUTTER_ROOT"))
    inputs.file(script)
    inputs.file(rootProject.layout.projectDirectory.file("leepark/tools/patch_webview_profile.py"))
    inputs.file(rootProject.layout.projectDirectory.file("leepark/pubspec.yaml"))
    inputs.file(rootProject.layout.projectDirectory.file("leepark/pubspec.lock"))
    inputs.dir(rootProject.layout.projectDirectory.dir("leepark/lib"))
    inputs.dir(rootProject.layout.projectDirectory.dir("leepark/assets"))
    outputs.dir(rootProject.layout.projectDirectory.dir("leepark/build/host/outputs/repo"))
}

// 移植自 Hentai-Park 的 Rust 核心（native/park-*，AGPL-3.0，见 leepark-native/NOTICE.md）。
// 只构建 arm64-v8a；uniffi 生成的 Kotlin 绑定写入 build/generated/leepark-native/kotlin。
val leeParkNativeDir = rootProject.layout.projectDirectory.dir("leepark-native")
val leeParkNativeGenerated = layout.buildDirectory.dir("generated/leepark-native")
val buildLeeParkNative = tasks.register<Exec>("buildLeeParkNative") {
    val script = leeParkNativeDir.file("tools/build_android.py").asFile
    val ndk = androidComponents.sdkComponents.ndkDirectory
    commandLine(
        "python3", script.absolutePath,
        ndk.get().asFile.absolutePath,
        leeParkNativeGenerated.get().asFile.absolutePath,
        "arm64-v8a",
    )
    workingDir(leeParkNativeDir.asFile)
    environment("ANDROID_HOME", System.getenv("ANDROID_HOME") ?: "/workspace/android-sdk")
    environment("ANDROID_SDK_ROOT", System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME") ?: "/workspace/android-sdk")
    inputs.file(script)
    inputs.file(leeParkNativeDir.file("Cargo.toml"))
    inputs.file(leeParkNativeDir.file("Cargo.lock"))
    inputs.dir(leeParkNativeDir.dir("native"))
    inputs.dir(leeParkNativeDir.dir("tools/park-bindgen"))
    inputs.dir(leeParkNativeDir.dir("clients/web"))
    inputs.files(
        leeParkNativeDir.file("assets/public-contract.json"),
        leeParkNativeDir.file("assets/search/TSCharacters.txt"),
        leeParkNativeDir.file("assets/i18n"),
        leeParkNativeDir.file("assets/runtime/park_runtime.js"),
        leeParkNativeDir.file("assets/sources/index.json"),
    )
    outputs.dir(leeParkNativeGenerated)
}

tasks.configureEach {
    if (name == "preBuild" || (name.startsWith("merge") && name.contains("JniLib"))) {
        dependsOn(buildCmsTls)
        dependsOn(buildQuickJs)
        dependsOn(buildLeeParkNative)
    }
}

tasks.named("preBuild").configure { dependsOn(buildLeeParkAar) }

configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "androidx.media3") {
            useVersion(libs.versions.media3.get())
            because("Pin to GSY 14.1.0 transitive Media3; do not upgrade")
        }
    }
}
