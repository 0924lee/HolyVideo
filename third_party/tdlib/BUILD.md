# TDLib for HolyVideo

HolyVideo 1.7.18 keeps the official [TDLib](https://github.com/tdlib/td) Java JNI library built for 1.7.0. It is not a stub.

- Source: https://github.com/tdlib/td
- Commit: `03220f6b3043c6fd7785fbf0901d63f19ad19974`
- Version: 1.8.70
- License: Boost Software License 1.0 (`LICENSE`)
- OpenSSL: tag `OpenSSL_1_1_1w`, static, Apache-style OpenSSL license (`../openssl/LICENSE`)
- NDK: `28.2.13676358`
- ABIs in the app: `arm64-v8a`, `x86_64`
- Minimum Android API used for the native build: 26
- Page size: arm64 and x86_64 are built with 16 KB ELF alignment

`armeabi-v7a` and `x86` are not packaged. The owner device is arm64.

The native build uses `example/android/build-openssl.sh` and `example/android/build-tdlib.sh` from that commit, with two local changes recorded here: OpenSSL and TDLib are limited to `arm64-v8a` and `x86_64`, and the TDLib CMake line adds `-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`. Java interface, not JSON. The generated `org.drinkless.tdlib` sources and stripped `libtdjni.so` files are what the app compiles. The full TDLib and OpenSSL trees are not vendored.

Rebuild from the pinned commit:

```bash
git clone https://github.com/tdlib/td.git
cd td
git checkout 03220f6b3043c6fd7785fbf0901d63f19ad19974
cd example/android
./check-environment.sh
./build-openssl.sh "$ANDROID_HOME" 28.2.13676358
./build-tdlib.sh "$ANDROID_HOME" 28.2.13676358 third-party/openssl c++_static Java 26 "arm64-v8a x86_64"
```

The host needs a C++ compiler that can link `libstdc++`, CMake, gperf, PHP, Perl, JDK, and Android SDK platform 34 plus NDK 28.2.13676358 and CMake 3.22.1. Do not use the NDK 28.0 beta. Pass real paths to the scripts; an empty argument replaces the default. After `libtdjni.so` is produced, run `llvm-strip --strip-debug` from that NDK. Copy `tdlib/java/org/drinkless/tdlib/*.java` into `app/src/main/java/org/drinkless/tdlib/` and the stripped libraries into `app/src/main/jniLibs/<abi>/`.

The libraries packaged with 1.7.18 were built from that commit for 1.7.0 and are unchanged. Both are ELF shared objects with `JNI_OnLoad`, depend only on Android system libraries (`liblog`, `libdl`, `libz`, `libm`, `libc`; OpenSSL is linked statically), and their `LOAD` segments are aligned to 16 KB (`0x4000`). `armeabi-v7a` and `x86` are not included.
