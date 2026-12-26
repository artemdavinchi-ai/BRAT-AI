cmake_minimum_required(VERSION 3.22.1)
project(brat_qwen_android LANGUAGES C CXX)

set(CMAKE_POSITION_INDEPENDENT_CODE ON)

include(FetchContent)
find_package(Threads REQUIRED)

# Keep the inference runtime pinned. Do not follow upstream master implicitly.
FetchContent_Declare(
    qwentts_source
    GIT_REPOSITORY https://github.com/ServeurpersoCom/qwentts.cpp.git
    GIT_TAG f7e9ad57e01b2fb6a3f55785d683e09a19cc0153
    GIT_SUBMODULES ggml
    GIT_SUBMODULES_RECURSE TRUE
    GIT_SHALLOW FALSE
)
FetchContent_GetProperties(qwentts_source)
if(NOT qwentts_source_POPULATED)
    FetchContent_Populate(qwentts_source)
endif()

# EMLL v1.0 is the selected ARM64 GEMM candidate. Pin the upstream tag.
FetchContent_Declare(
    emll_source
    GIT_REPOSITORY https://github.com/netease-youdao/EMLL.git
    GIT_TAG 4ceb69587acfad44cae29ebd1d5a00482f1ffd85
    GIT_SHALLOW FALSE
)
FetchContent_GetProperties(emll_source)
if(NOT emll_source_POPULATED)
    FetchContent_Populate(emll_source)
endif()

# Instrument the pinned Qwen/GGML sources for opt-in codec diagnostics.
include("${CMAKE_CURRENT_LIST_DIR}/apply_qwen_diagnostics.cmake")

# Expose a measured CPU-thread override without changing the pinned upstream ABI.
# 0 keeps the upstream logical/2 heuristic; 1..64 selects an explicit worker count.
set(QWEN_BACKEND_HEADER "${qwentts_source_SOURCE_DIR}/src/backend.h")
file(READ "${QWEN_BACKEND_HEADER}" QWEN_BACKEND_HEADER_CONTENT)
if(NOT QWEN_BACKEND_HEADER_CONTENT MATCHES "BRAT_QWEN_CPU_THREADS")
    set(QWEN_THREAD_HEURISTIC [=[
static int backend_cpu_n_threads(void) {
    int n = (int) std::thread::hardware_concurrency() / 2;
    return n > 0 ? n : 1;
}
]=])
    set(QWEN_THREAD_OVERRIDE [=[
static int backend_cpu_n_threads(void) {
    const char * configured = std::getenv("BRAT_QWEN_CPU_THREADS");
    if (configured != nullptr && configured[0] != '\0') {
        char * end = nullptr;
        const long requested = std::strtol(configured, &end, 10);
        if (end != configured && *end == '\0' && requested >= 1 && requested <= 64) {
            return static_cast<int>(requested);
        }
    }
    int n = (int) std::thread::hardware_concurrency() / 2;
    return n > 0 ? n : 1;
}
]=])
    string(FIND "${QWEN_BACKEND_HEADER_CONTENT}" "${QWEN_THREAD_HEURISTIC}" QWEN_THREAD_HEURISTIC_OFFSET)
    if(QWEN_THREAD_HEURISTIC_OFFSET EQUAL -1)
        message(FATAL_ERROR "Pinned qwentts.cpp backend_cpu_n_threads implementation changed; review the thread override patch.")
    endif()
    string(REPLACE "${QWEN_THREAD_HEURISTIC}" "${QWEN_THREAD_OVERRIDE}" QWEN_BACKEND_HEADER_CONTENT "${QWEN_BACKEND_HEADER_CONTENT}")
    file(WRITE "${QWEN_BACKEND_HEADER}" "${QWEN_BACKEND_HEADER_CONTENT}")
endif()

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

# Build EMLL as a static AArch64 library inside the already-configured Android
# toolchain. Do not let the upstream project re-include the NDK toolchain.
set(EML_TEST OFF CACHE BOOL "" FORCE)
set(EML_ARMV7A OFF CACHE BOOL "" FORCE)
file(READ "${emll_source_SOURCE_DIR}/CMakeLists.txt" EMLL_CMAKE_CONTENT)
set(EMLL_ANDROID_TOOLCHAIN_ANCHOR [=[  include(${ANDROID_NDK}/build/cmake/android.toolchain.cmake)]=])
string(FIND "${EMLL_CMAKE_CONTENT}" "${EMLL_ANDROID_TOOLCHAIN_ANCHOR}" EMLL_TOOLCHAIN_OFFSET)
if(EMLL_TOOLCHAIN_OFFSET EQUAL -1)
    message(FATAL_ERROR "EMLL integration: upstream Android toolchain include anchor changed.")
endif()
string(REPLACE "${EMLL_ANDROID_TOOLCHAIN_ANCHOR}"
    "  # BRAT: Android toolchain is already configured by AGP."
    EMLL_CMAKE_CONTENT "${EMLL_CMAKE_CONTENT}")
# EMLL's OpenMP probe succeeds with Android NDK Clang and adds
# -fopenmp to RUNTIME_LIB, creating a DT_NEEDED libomp.so dependency.
# BRAT deliberately uses GGML's worker pool; keep EMLL serial to avoid a
# missing Android OpenMP runtime and nested thread pools.
set(EMLL_OPENMP_IF_ANCHOR [=[if (EMLL_COMPILER_OPENMP_SUPPORTED)]=])
set(EMLL_OPENMP_IF_PATCH [=[# BRAT: GGML owns parallelism; EMLL must remain serial-only.
set(EMLL_COMPILER_OPENMP_SUPPORTED FALSE)
if (EMLL_COMPILER_OPENMP_SUPPORTED)]=])
string(FIND "${EMLL_CMAKE_CONTENT}" "${EMLL_OPENMP_IF_ANCHOR}" EMLL_OPENMP_IF_OFFSET)
if(EMLL_OPENMP_IF_OFFSET EQUAL -1)
    message(FATAL_ERROR "EMLL integration: upstream OpenMP decision anchor changed.")
endif()
string(REPLACE "${EMLL_OPENMP_IF_ANCHOR}" "${EMLL_OPENMP_IF_PATCH}"
    EMLL_CMAKE_CONTENT "${EMLL_CMAKE_CONTENT}")

if(NOT EMLL_CMAKE_CONTENT MATCHES "BRAT_EMLL_OPENMP_ENABLED")
    set(EMLL_INCLUDE_ANCHOR [=[include_directories("${PROJECT_SOURCE_DIR}/include")]=])
    set(EMLL_INCLUDE_PATCH [=[set(BRAT_EMLL_OPENMP_ENABLED ${EMLL_COMPILER_OPENMP_SUPPORTED} CACHE INTERNAL "" FORCE)
set(BRAT_EMLL_RUNTIME_LIB "${RUNTIME_LIB}" CACHE INTERNAL "" FORCE)
include_directories("${PROJECT_SOURCE_DIR}/include")]=])
    string(REPLACE "${EMLL_INCLUDE_ANCHOR}" "${EMLL_INCLUDE_PATCH}"
        EMLL_CMAKE_CONTENT "${EMLL_CMAKE_CONTENT}")
endif()
if(NOT EMLL_CMAKE_CONTENT MATCHES "BRAT_EMLL_OPENMP_ENABLED")
    message(FATAL_ERROR "EMLL integration: failed to expose upstream OpenMP/runtime link mode.")
endif()
file(WRITE "${emll_source_SOURCE_DIR}/CMakeLists.txt" "${EMLL_CMAKE_CONTENT}")
add_subdirectory("${emll_source_SOURCE_DIR}" "${emll_source_BINARY_DIR}")

set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
set(GGML_CPU ON CACHE BOOL "" FORCE)
# Runtime-dispatched ARM kernels for quantized matmuls (safe across arm64 CPUs).
set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
set(GGML_SOURCE_DIR "${qwentts_source_SOURCE_DIR}/ggml" CACHE PATH "" FORCE)

add_compile_definitions(GGML_MAX_NAME=128)
add_subdirectory("${GGML_SOURCE_DIR}" "${qwentts_source_BINARY_DIR}/ggml")

# Apply the EMLL fast path to the pinned GGML CPU MUL_MAT implementation.
include("${CMAKE_CURRENT_LIST_DIR}/apply_gemm_emll.cmake")
if(NOT TARGET eml-armneon OR NOT TARGET ggml-cpu)
    message(FATAL_ERROR "EMLL/GGML integration targets are missing.")
endif()
target_include_directories(ggml-cpu PRIVATE "${emll_source_SOURCE_DIR}/include")
target_link_libraries(ggml-cpu PRIVATE eml-armneon ${BRAT_EMLL_RUNTIME_LIB})
if(BRAT_EMLL_OPENMP_ENABLED)
    target_compile_definitions(ggml-cpu PRIVATE BRAT_EMLL_OPENMP_ENABLED=1)
else()
    target_compile_definitions(ggml-cpu PRIVATE BRAT_EMLL_OPENMP_ENABLED=0)
endif()

set(QWEN_GENERATED_DIR "${CMAKE_CURRENT_BINARY_DIR}/generated")
file(MAKE_DIRECTORY "${QWEN_GENERATED_DIR}")
file(WRITE "${QWEN_GENERATED_DIR}/version.h"
    "#pragma once\n#define QWEN_VERSION \"f7e9ad5 (pinned)\"\n"
)

add_library(qwen_core STATIC
    "${qwentts_source_SOURCE_DIR}/src/qwen.cpp"
    "${qwentts_source_SOURCE_DIR}/src/pipeline-tts.cpp"
    "${qwentts_source_SOURCE_DIR}/src/pipeline-codec.cpp"
)
target_compile_features(qwen_core PUBLIC cxx_std_17)
target_compile_definitions(qwen_core PUBLIC QWEN_STATIC GGML_MAX_NAME=128)
target_include_directories(qwen_core PUBLIC
    "${qwentts_source_SOURCE_DIR}/src"
    "${qwentts_source_SOURCE_DIR}"
    "${QWEN_GENERATED_DIR}"
    "${GGML_SOURCE_DIR}/include"
)
target_link_libraries(qwen_core PUBLIC ggml Threads::Threads)

foreach(backend ggml-base ggml-cpu)
    if(TARGET ${backend})
        target_link_libraries(qwen_core PUBLIC ${backend})
    endif()
endforeach()

add_library(brat_qwen SHARED qwen_jni.cpp)
target_compile_features(brat_qwen PRIVATE cxx_std_17)
target_include_directories(brat_qwen PRIVATE "${qwentts_source_SOURCE_DIR}/src")
target_link_libraries(brat_qwen PRIVATE qwen_core log)
