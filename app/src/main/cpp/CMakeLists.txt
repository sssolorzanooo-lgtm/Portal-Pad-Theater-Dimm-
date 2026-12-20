cmake_minimum_required(VERSION 3.18.1)
project(portalpad_mouse)

add_library(portalpad_mouse SHARED portalpad_mouse.cpp)

find_library(log-lib log)
target_link_libraries(portalpad_mouse ${log-lib})

# Force 16 KB max page size so the .so loads on Android 15+ 16 KB-page devices.
# AGP/NDK default to this on recent toolchains, but pin it explicitly so the
# alignment can't silently regress and crash on newer hardware.
target_link_options(portalpad_mouse PRIVATE "-Wl,-z,max-page-size=16384")

# Optional VITURE Glasses SDK JNI bridge (prebuilt libglasses.so is bundled for arm64-v8a).
set(VITURE_LIB_PATH "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libglasses.so")
if(EXISTS "${VITURE_LIB_PATH}")
    add_library(viture_glasses SHARED IMPORTED)
    set_target_properties(viture_glasses PROPERTIES
        IMPORTED_LOCATION "${VITURE_LIB_PATH}")

    add_library(portalpad_viture SHARED viture_bridge.cpp)
    target_compile_features(portalpad_viture PRIVATE cxx_std_17)
    target_include_directories(portalpad_viture PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/viture_include")
    target_link_options(portalpad_viture PRIVATE "-Wl,-z,max-page-size=16384")
    target_link_libraries(portalpad_viture viture_glasses android ${log-lib})
endif()

