cmake_minimum_required(VERSION 3.22.1)
project(harf_native C)

set(MOBILE_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../..")
set(REPO_ROOT "${MOBILE_ROOT}/..")
set(RUST_LIB "${MOBILE_ROOT}/app/build/rust/${ANDROID_ABI}/libharf_rust.a")

if(NOT EXISTS "${RUST_LIB}")
    message(FATAL_ERROR "Missing Rust static library: ${RUST_LIB} (run Gradle buildRust task first)")
endif()

add_library(harf_rust STATIC IMPORTED)
set_target_properties(harf_rust PROPERTIES IMPORTED_LOCATION "${RUST_LIB}")

add_library(harf_native SHARED harf_jni.c)

target_include_directories(harf_native PRIVATE
    "${REPO_ROOT}/vendor/tinyasr/include"
    "${REPO_ROOT}/vendor/tinylid/include"
)

target_compile_options(harf_native PRIVATE
    -O3
    -Wall
    -Wextra
    -Werror
    -fvisibility=hidden
)

target_link_options(harf_native PRIVATE
    -Wl,--exclude-libs,ALL
    -Wl,--gc-sections
    -Wl,-z,max-page-size=16384
)

find_library(log-lib log)

target_link_libraries(harf_native PRIVATE
    harf_rust
    ${log-lib}
    m
)
