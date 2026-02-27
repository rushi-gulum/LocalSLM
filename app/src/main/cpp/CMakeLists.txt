# CMakeLists.txt for LocalSLM Native Layer
# Uses the real llama.cpp library for on-device LLM inference
cmake_minimum_required(VERSION 3.22.1)
project("localslm" LANGUAGES CXX C)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

# ARM optimizations: ARMv8.2-A with dot product extension
# dotprod gives major speedup for quantized matrix multiply (Q4_K_M).
# NOTE: +fp16 removed — causes NaN/Inf assertion in ggml_vec_dot_f16
# on MediaTek Dimensity (Cortex-A55/A76) due to hardware FP16 edge cases.
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -march=armv8.2-a+dotprod")
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -march=armv8.2-a+dotprod")

# Per-build-type flags (Gradle sets CMAKE_BUILD_TYPE per variant)
set(CMAKE_CXX_FLAGS_RELEASE "${CMAKE_CXX_FLAGS_RELEASE} -O3 -DNDEBUG")
set(CMAKE_C_FLAGS_RELEASE "${CMAKE_C_FLAGS_RELEASE} -O3 -DNDEBUG")
# Use -O3 even in debug builds — llama.cpp is unusable at -O0 (0.2 tok/s vs 5-15 tok/s).
set(CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} -O3 -g -DLOCAL_SLM_DEBUG")
set(CMAKE_C_FLAGS_DEBUG "${CMAKE_C_FLAGS_DEBUG} -O3 -g -DLOCAL_SLM_DEBUG")

set(LLAMA_CPP_DIR ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp)

# ── Configure llama.cpp build options ──
# Disable all GPU backends (CPU-only for Android ARM64)
set(GGML_CUDA    OFF CACHE BOOL "" FORCE)
set(GGML_METAL   OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN  OFF CACHE BOOL "" FORCE)
set(GGML_SYCL    OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL  OFF CACHE BOOL "" FORCE)
set(GGML_HIP     OFF CACHE BOOL "" FORCE)
set(GGML_CANN    OFF CACHE BOOL "" FORCE)
set(GGML_RPC     OFF CACHE BOOL "" FORCE)
set(GGML_BLAS    OFF CACHE BOOL "" FORCE)

# Enable CPU backend with ARM NEON
set(GGML_CPU     ON  CACHE BOOL "" FORCE)
set(GGML_CPU_AARCH64 ON CACHE BOOL "" FORCE)

# Flash attention disabled — causes slowdown on ARM Cortex-A55/A76 CPUs
set(GGML_FLASH_ATTN OFF CACHE BOOL "" FORCE)

# Don't build examples, tests, tools, server
set(LLAMA_BUILD_TESTS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON   OFF CACHE BOOL "" FORCE)

# Build as static libraries
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

# Disable warnings for third-party code
set(LLAMA_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(LLAMA_ALL_WARNINGS_3RD_PARTY OFF CACHE BOOL "" FORCE)

if(EXISTS ${LLAMA_CPP_DIR}/CMakeLists.txt)
    # Use llama.cpp's own CMake build system
    add_subdirectory(${LLAMA_CPP_DIR} llama.cpp)
    set(LLAMA_AVAILABLE TRUE)
else()
    message(FATAL_ERROR "llama.cpp not found at: ${LLAMA_CPP_DIR}")
endif()

# ── Build our JNI bridge ──
add_library(native-lib SHARED native-lib.cpp)
target_include_directories(native-lib PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${LLAMA_CPP_DIR}/include
    ${LLAMA_CPP_DIR}/ggml/include
)

find_library(log-lib log)
find_library(android-lib android)

target_link_libraries(native-lib
    ${log-lib}
    ${android-lib}
    llama
    ggml
)
