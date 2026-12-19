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

# Apply a pinned-source diagnostic patch only to the fetched Qwen/GGML working tree.
# The patch is idempotent across incremental CMake reconfiguration.
find_package(Git REQUIRED)
set(BRAT_QWEN_CODEC_PATCH "${CMAKE_CURRENT_LIST_DIR}/patches/brat-qwen-codec-profiler.patch")
file(READ "${qwentts_source_SOURCE_DIR}/src/pipeline-codec.cpp" QWEN_CODEC_SOURCE)
file(READ "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu.c" GGML_CPU_SOURCE)
if(NOT QWEN_CODEC_SOURCE MATCHES "brat_codec_stage_quantizer" OR
   NOT GGML_CPU_SOURCE MATCHES "brat_codec_profile")
    execute_process(
        COMMAND "${GIT_EXECUTABLE}" apply --check "${BRAT_QWEN_CODEC_PATCH}"
        WORKING_DIRECTORY "${qwentts_source_SOURCE_DIR}"
        RESULT_VARIABLE BRAT_QWEN_PATCH_CHECK
        OUTPUT_VARIABLE BRAT_QWEN_PATCH_CHECK_OUT
        ERROR_VARIABLE BRAT_QWEN_PATCH_CHECK_ERR
    )
    if(NOT BRAT_QWEN_PATCH_CHECK EQUAL 0)
        message(FATAL_ERROR "BRAT Qwen codec profiler patch does not apply to the pinned source: ${BRAT_QWEN_PATCH_CHECK_ERR}")
    endif()
    execute_process(
        COMMAND "${GIT_EXECUTABLE}" apply "${BRAT_QWEN_CODEC_PATCH}"
        WORKING_DIRECTORY "${qwentts_source_SOURCE_DIR}"
        RESULT_VARIABLE BRAT_QWEN_PATCH_RESULT
        ERROR_VARIABLE BRAT_QWEN_PATCH_ERROR
    )
    if(NOT BRAT_QWEN_PATCH_RESULT EQUAL 0)
        message(FATAL_ERROR "Failed to apply BRAT Qwen codec profiler patch: ${BRAT_QWEN_PATCH_ERROR}")
    endif()
endif()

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
