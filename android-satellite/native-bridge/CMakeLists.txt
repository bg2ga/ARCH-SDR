cmake_minimum_required(VERSION 3.22)
project(arch_satellite_bridge CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(SATDUMP_SOURCE "D:/CODEX/OpenWebRX+/server/satdump-v1.2.2/source")
set(SATDUMP_PREBUILT "D:/CODEX/OpenWebRX+/server/satdump-v1.2.2/apk-native" CACHE PATH "")
string(LENGTH "${SATDUMP_SOURCE}/" SOURCE_PATH_SIZE)

add_library(satdump_core SHARED IMPORTED)
set_target_properties(satdump_core PROPERTIES
    IMPORTED_LOCATION "${SATDUMP_PREBUILT}/libsatdump_core.so")

add_library(arch_satellite_bridge SHARED bridge.cpp)
target_include_directories(arch_satellite_bridge PRIVATE
    "${SATDUMP_SOURCE}"
    "${SATDUMP_SOURCE}/src-core"
    "${SATDUMP_SOURCE}/src-core/libs"
    "D:/CODEX/OpenWebRX+/ARCH-SDR-Satellite-Android/third_party/volk/build-android2/include"
    "D:/CODEX/OpenWebRX+/ARCH-SDR-Satellite-Android/third_party/volk/include"
    "${ANDROID_NDK}/sources/android/native_app_glue")
target_compile_definitions(arch_satellite_bridge PRIVATE SATDUMP_VERSION="2.13.0" SOURCE_PATH_SIZE=${SOURCE_PATH_SIZE})
target_link_libraries(arch_satellite_bridge PRIVATE satdump_core android log)





