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
