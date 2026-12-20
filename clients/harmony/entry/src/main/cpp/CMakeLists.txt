# HolyVideo hv_core N-API bridge for HarmonyOS NEXT (GPL-3.0-only).
# Links the prebuilt aarch64-unknown-linux-ohos libhv_core.so produced by core/hv-ffi.
cmake_minimum_required(VERSION 3.5.0)
project(hvcore_napi)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(NOT OHOS_ARCH)
    set(OHOS_ARCH arm64-v8a)
endif()

set(HV_CORE_LIB "${CMAKE_CURRENT_SOURCE_DIR}/../../../libs/${OHOS_ARCH}/libhv_core.so")
if(NOT EXISTS "${HV_CORE_LIB}")
    message(FATAL_ERROR "未找到预编译 libhv_core.so：${HV_CORE_LIB}。请先构建 hv-ffi 的 aarch64-unknown-linux-ohos 目标并复制到 entry/libs/${OHOS_ARCH}/。")
endif()

add_library(hv_core SHARED IMPORTED)
set_target_properties(hv_core PROPERTIES
    IMPORTED_LOCATION "${HV_CORE_LIB}"
    IMPORTED_NO_SONAME TRUE
)

find_library(NAPI_LIB ace_napi.z)

add_library(hvcore_napi SHARED
    napi_init.cpp
)

target_include_directories(hvcore_napi PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/include
)

target_link_libraries(hvcore_napi PUBLIC
    ${NAPI_LIB}
    hv_core
)

# 同时复制到 CMake 产物目录，确保 hvigor 打包 HAP 时 libs/arm64-v8a 同时包含两份 .so。
add_custom_command(TARGET hvcore_napi POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E copy_if_different
        "${HV_CORE_LIB}"
        "$<TARGET_FILE_DIR:hvcore_napi>/libhv_core.so"
)
