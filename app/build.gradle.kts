import org.gradle.api.tasks.testing.Test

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
        // Keep arm64-v8a only, matching the LeePark native Rust library and test devices.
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
        unitTests.all {
            it.maxHeapSize = "2g"
        }
    }

    sourceSets.named("main") {
        jniLibs.srcDir("build/cms-tls/jniLibs")
        jniLibs.srcDir("build/plugin-qjs/jniLibs")
        jniLibs.srcDir("build/host-business/jniLibs")
        // 移植的 Hentai-Park Rust 核心：libpark_ffi.so 与 uniffi 生成的 Kotlin 绑定。
        jniLibs.srcDir(file("build/generated/leepark-native/jniLibs"))
        kotlin.directories.add(file("build/generated/leepark-native/kotlin").absolutePath)
        assets.srcDir(rootProject.file("leepark-native/assets"))
        assets.srcDir(rootProject.file("leepark-native/apk-assets"))
    }

    packaging {
        // Store native libraries compressed to keep the APK small.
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
    implementation("androidx.window:window:1.5.0")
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

val buildHostBusiness = tasks.register<Exec>("buildHostBusiness") {
    val script = rootProject.layout.projectDirectory.file("rust/host-business/build-android.sh")
    val sdkDir = androidComponents.sdkComponents.sdkDirectory
    val ndkDir = androidComponents.sdkComponents.ndkDirectory
    commandLine("bash", script.asFile.absolutePath, "android")
    workingDir(rootProject.layout.projectDirectory)
    environment("ANDROID_HOME", System.getenv("ANDROID_HOME") ?: sdkDir.get().asFile.absolutePath)
    environment("ANDROID_SDK_ROOT", System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME") ?: sdkDir.get().asFile.absolutePath)
    environment("ANDROID_NDK_HOME", System.getenv("ANDROID_NDK_HOME") ?: ndkDir.get().asFile.absolutePath)
    inputs.file(script)
    inputs.dir(rootProject.layout.projectDirectory.dir("rust/host-business/src"))
    inputs.file(rootProject.layout.projectDirectory.file("rust/host-business/Cargo.toml"))
    inputs.file(rootProject.layout.projectDirectory.file("rust/host-business/Cargo.lock"))
    inputs.file(rootProject.layout.projectDirectory.file("rust/host-business/rust-toolchain.toml"))
    outputs.dir(layout.buildDirectory.dir("host-business/jniLibs"))
}

val hostOsName = System.getProperty("os.name").orEmpty().lowercase()
val hostOsArch = System.getProperty("os.arch").orEmpty().lowercase()
val hostBusinessDirName = when {
    hostOsName.contains("mac") && (hostOsArch.contains("aarch64") || hostOsArch.contains("arm64")) -> "darwin-arm64"
    hostOsName.contains("mac") -> "darwin-x86_64"
    hostOsName.contains("win") -> "windows-x86_64"
    hostOsArch.contains("aarch64") || hostOsArch.contains("arm64") -> "linux-arm64"
    else -> "linux-x86_64"
}
val hostBusinessLibName = when {
    hostOsName.contains("mac") -> "libhost_business.dylib"
    hostOsName.contains("win") -> "host_business.dll"
    else -> "libhost_business.so"
}

val buildHostBusinessHost = tasks.register<Exec>("buildHostBusinessHost") {
    val script = rootProject.layout.projectDirectory.file("rust/host-business/build-android.sh")
    commandLine("bash", script.asFile.absolutePath, "host")
    workingDir(rootProject.layout.projectDirectory)
    inputs.file(script)
    inputs.dir(rootProject.layout.projectDirectory.dir("rust/host-business/src"))
    inputs.file(rootProject.layout.projectDirectory.file("rust/host-business/Cargo.toml"))
    inputs.file(rootProject.layout.projectDirectory.file("rust/host-business/Cargo.lock"))
    inputs.file(rootProject.layout.projectDirectory.file("rust/host-business/rust-toolchain.toml"))
    outputs.dir(layout.buildDirectory.dir("host-business/$hostBusinessDirName"))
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
        dependsOn(buildHostBusiness)
    }
}

tasks.withType<Test>().configureEach {
    dependsOn(buildHostBusinessHost)
    val hostLib = layout.buildDirectory.file("host-business/$hostBusinessDirName/$hostBusinessLibName").get().asFile.absolutePath
    systemProperty("hv.business.path", hostLib)
    val round = providers.gradleProperty("hvTestRound").orElse("0").get()
    inputs.property("hvTestRound", round)
    systemProperty("hv.test.round", round)
}

configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "androidx.media3") {
            useVersion(libs.versions.media3.get())
            because("Pin to GSY 14.1.0 transitive Media3; do not upgrade")
        }
    }
}
