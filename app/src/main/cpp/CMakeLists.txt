cmake_minimum_required(VERSION 3.22.1)
project(brat_qwen_android LANGUAGES C CXX)

# Keep dynamically loaded GGML CPU variant modules beside libbrat_qwen.so.
set(CMAKE_RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}")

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

# BRAT buffered MP3 export: pinned fixed-point Shine encoder (LGPL-2.1-or-later).
FetchContent_Declare(
    brat_shine_source
    GIT_REPOSITORY https://github.com/toots/shine.git
    GIT_TAG bc6e1899a170a0f6f37a61da19453e86aaa1ff73
    GIT_SHALLOW FALSE
)
FetchContent_GetProperties(brat_shine_source)
if(NOT brat_shine_source_POPULATED)
    FetchContent_Populate(brat_shine_source)
endif()

set(BRAT_SHINE_DIR "${brat_shine_source_SOURCE_DIR}/src/lib")
add_library(brat_shine STATIC
    "${BRAT_SHINE_DIR}/bitstream.c"
    "${BRAT_SHINE_DIR}/huffman.c"
    "${BRAT_SHINE_DIR}/kernels.c"
    "${BRAT_SHINE_DIR}/kernels_arm.c"
    "${BRAT_SHINE_DIR}/kernels_x86.c"
    "${BRAT_SHINE_DIR}/l3bitstream.c"
    "${BRAT_SHINE_DIR}/l3loop.c"
    "${BRAT_SHINE_DIR}/l3mdct.c"
    "${BRAT_SHINE_DIR}/info.c"
    "${BRAT_SHINE_DIR}/l3subband.c"
    "${BRAT_SHINE_DIR}/layer3.c"
    "${BRAT_SHINE_DIR}/resample.c"
    "${BRAT_SHINE_DIR}/reservoir.c"
    "${BRAT_SHINE_DIR}/tables.c"
    "${BRAT_SHINE_DIR}/precomputed_tables.c"
    "${BRAT_SHINE_DIR}/psy.c"
)
target_include_directories(brat_shine PUBLIC "${BRAT_SHINE_DIR}")
target_compile_features(brat_shine PUBLIC c_std_99)
target_link_libraries(brat_shine PUBLIC m)


# Instrument the pinned Qwen/GGML sources for opt-in codec diagnostics.
include("${CMAKE_CURRENT_LIST_DIR}/apply_qwen_diagnostics.cmake")
include("${CMAKE_CURRENT_LIST_DIR}/apply_qwen_gemm_diagnostics.cmake")
include("${CMAKE_CURRENT_LIST_DIR}/apply_qwen_dac_q8.cmake")
include("${CMAKE_CURRENT_LIST_DIR}/apply_qwen_dac_q8_guard.cmake")

# Install the bounded worker header into the pinned FetchContent source before
# the qwen_core target is compiled, then apply the single-owner codec pipeline.
configure_file(
    "${CMAKE_CURRENT_LIST_DIR}/brat_bounded_serial_worker.h"
    "${qwentts_source_SOURCE_DIR}/src/brat_bounded_serial_worker.h"
    COPYONLY
)
include("${CMAKE_CURRENT_LIST_DIR}/apply_qwen_async_codec.cmake")
include("${CMAKE_CURRENT_LIST_DIR}/apply_qwen_pool_roles.cmake")
include("${CMAKE_CURRENT_LIST_DIR}/apply_qwen_codec_backend_split.cmake")
include("${CMAKE_CURRENT_LIST_DIR}/apply_qwen_talker_optimizations.cmake")
# Isolated CPU affinity experiment: alter only GGML cpumask/strict_cpu.
include("${CMAKE_CURRENT_LIST_DIR}/apply_qwen_big_core_affinity.cmake")

# Expose a measured CPU-thread override without changing the pinned upstream ABI.
# 0 selects affinity-aware auto scheduling; 1..64 selects an explicit worker count.
set(QWEN_BACKEND_HEADER "${qwentts_source_SOURCE_DIR}/src/backend.h")
file(READ "${QWEN_BACKEND_HEADER}" QWEN_BACKEND_HEADER_CONTENT)
if(NOT QWEN_BACKEND_HEADER_CONTENT MATCHES "BRAT_CPU_SCHEDULER_V1")
    set(QWEN_THREAD_HEURISTIC [=[
static int backend_cpu_n_threads(void) {
    int n = (int) std::thread::hardware_concurrency() / 2;
    return n > 0 ? n : 1;
}
]=])
    set(QWEN_THREAD_OLD [=[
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
    set(QWEN_THREAD_OVERRIDE [=[
static int backend_cpu_n_threads(void) {
    // BRAT_CPU_SCHEDULER_V1: respect the process cpuset and leave one CPU for audio/UI.
    cpu_set_t allowed;
    CPU_ZERO(&allowed);
    int allowed_count = 0;
    if (sched_getaffinity(0, sizeof(allowed), &allowed) == 0) {
        for (int cpu = 0; cpu < CPU_SETSIZE; ++cpu) {
            if (CPU_ISSET(cpu, &allowed)) ++allowed_count;
        }
    }
    if (allowed_count <= 0) {
        allowed_count = (int) std::thread::hardware_concurrency();
    }
    if (allowed_count <= 0) allowed_count = 1;

    const char * configured = std::getenv("BRAT_QWEN_CPU_THREADS");
    if (configured != nullptr && configured[0] != '\0') {
        char * end = nullptr;
        const long requested = std::strtol(configured, &end, 10);
        if (end != configured && *end == '\0' && requested >= 1 && requested <= 64) {
            int workers = (int) requested;
            if (workers > allowed_count) workers = allowed_count;
            qt_log(QT_LOG_INFO, "[BRAT_CPU_SCHEDULER] policy=explicit allowed=%d workers=%d", allowed_count, workers);
            return workers;
        }
    }

    // Reserve one allowed CPU for Android audio/UI/system work; GGML owns the rest.
    int workers = allowed_count >= 4 ? 4 : allowed_count;
    if (workers < 1) workers = 1;
    qt_log(QT_LOG_INFO, "[BRAT_CPU_SCHEDULER] policy=affinity_reserve_one allowed=%d workers=%d", allowed_count, workers);
    return workers;
}
]=])
    string(FIND "${QWEN_BACKEND_HEADER_CONTENT}" "${QWEN_THREAD_HEURISTIC}" QWEN_THREAD_HEURISTIC_OFFSET)
    if(NOT QWEN_THREAD_HEURISTIC_OFFSET EQUAL -1)
        string(REPLACE "${QWEN_THREAD_HEURISTIC}" "${QWEN_THREAD_OVERRIDE}" QWEN_BACKEND_HEADER_CONTENT "${QWEN_BACKEND_HEADER_CONTENT}")
    else()
        string(FIND "${QWEN_BACKEND_HEADER_CONTENT}" "${QWEN_THREAD_OLD}" QWEN_THREAD_OLD_OFFSET)
        if(QWEN_THREAD_OLD_OFFSET EQUAL -1)
            message(FATAL_ERROR "Pinned qwentts.cpp backend_cpu_n_threads implementation changed; review the CPU scheduler migration.")
        endif()
        string(REPLACE "${QWEN_THREAD_OLD}" "${QWEN_THREAD_OVERRIDE}" QWEN_BACKEND_HEADER_CONTENT "${QWEN_BACKEND_HEADER_CONTENT}")
    endif()
    file(WRITE "${QWEN_BACKEND_HEADER}" "${QWEN_BACKEND_HEADER_CONTENT}")
endif()

# sched_getaffinity is used by the CPU worker policy even when older BRAT
# telemetry patches are already present in a reused FetchContent directory.
file(READ "${QWEN_BACKEND_HEADER}" QWEN_BACKEND_HEADER_CONTENT)
if(NOT QWEN_BACKEND_HEADER_CONTENT MATCHES "#include <sched.h>")
    string(REPLACE "#include <thread>" "#include <thread>\n#include <sched.h>" QWEN_BACKEND_HEADER_CONTENT "${QWEN_BACKEND_HEADER_CONTENT}")
    file(WRITE "${QWEN_BACKEND_HEADER}" "${QWEN_BACKEND_HEADER_CONTENT}")
endif()

# BRAT_BACKEND_TELEMETRY_V1: instrument the pinned Qwen backend registry and
# the GGML scheduler's actual per-node execution device.
set(BRAT_BACKEND_HEADER "${qwentts_source_SOURCE_DIR}/src/backend.h")
file(READ "${BRAT_BACKEND_HEADER}" BRAT_BACKEND_HEADER_CONTENT)
if(NOT BRAT_BACKEND_HEADER_CONTENT MATCHES "BRAT_BACKEND_EXEC_V1")
    set(BRAT_BACKEND_INCLUDE_OLD [=[
#include "ggml-backend.h"
#include "qt-error.h"
]=])
    set(BRAT_BACKEND_INCLUDE_NEW [=[
#include "ggml-backend.h"
#include "qt-error.h"

// BRAT_BACKEND_EXEC_V1: called by GGML after each scheduled graph node executes.
static bool brat_backend_eval_callback(struct ggml_tensor * tensor, bool ask, void *) {
    if (ask || tensor == NULL) return true;
    const char * device_name = "NO_BUFFER";
    if (tensor->buffer != NULL) {
        ggml_backend_buffer_type_t buft = ggml_backend_buffer_get_type(tensor->buffer);
        ggml_backend_dev_t device = buft ? ggml_backend_buft_get_device(buft) : NULL;
        if (device != NULL) device_name = ggml_backend_dev_name(device);
    }
    qt_log(QT_LOG_INFO,
        "[BRAT_BACKEND_EXEC] node=%s op=%s device=%s tensor_type=%s bytes=%zu",
        tensor->name[0] ? tensor->name : "(unnamed)",
        ggml_op_name(tensor->op), device_name,
        ggml_type_name(tensor->type), ggml_nbytes(tensor));
    return true;
}
]=])
    string(FIND "${BRAT_BACKEND_HEADER_CONTENT}" "${BRAT_BACKEND_INCLUDE_OLD}" BRAT_BACKEND_INCLUDE_OFFSET)
    if(BRAT_BACKEND_INCLUDE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT backend telemetry: pinned backend.h include block changed.")
    endif()
    string(REPLACE "${BRAT_BACKEND_INCLUDE_OLD}" "${BRAT_BACKEND_INCLUDE_NEW}" BRAT_BACKEND_HEADER_CONTENT "${BRAT_BACKEND_HEADER_CONTENT}")

    set(BRAT_BACKEND_INIT_OLD [=[
    BackendPair bp = {};
]=])
    set(BRAT_BACKEND_INIT_NEW [=[
    // Snapshot every registered device before selection. Detection is not proof
    // of execution; BRAT_BACKEND_EXEC records the actual device per graph node.
    for (size_t i = 0; i < ggml_backend_dev_count(); ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        struct ggml_backend_dev_props props = {};
        ggml_backend_dev_get_props(dev, &props);
        qt_log(QT_LOG_INFO,
            "[BRAT_BACKEND_DEVICE] index=%zu name=%s type=%d description=%s memory_free=%zu memory_total=%zu",
            i, ggml_backend_dev_name(dev), (int) props.type,
            props.description ? props.description : "",
            props.memory_free, props.memory_total);
    }

    BackendPair bp = {};
]=])
    string(FIND "${BRAT_BACKEND_HEADER_CONTENT}" "${BRAT_BACKEND_INIT_OLD}" BRAT_BACKEND_INIT_OFFSET)
    if(BRAT_BACKEND_INIT_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT backend telemetry: pinned backend_init insertion point changed.")
    endif()
    string(REPLACE "${BRAT_BACKEND_INIT_OLD}" "${BRAT_BACKEND_INIT_NEW}" BRAT_BACKEND_HEADER_CONTENT "${BRAT_BACKEND_HEADER_CONTENT}")

    set(BRAT_BACKEND_SELECTED_OLD [=[
    bp.has_gpu = !best_is_cpu;
    qt_log(QT_LOG_INFO, "[Load] %s backend: %s (CPU threads: %d)", label, ggml_backend_name(bp.backend), n_threads);
]=])
    set(BRAT_BACKEND_SELECTED_NEW [=[
    bp.has_gpu = !best_is_cpu;
    ggml_backend_dev_t selected_dev = ggml_backend_get_device(bp.backend);
    ggml_backend_dev_t cpu_dev = ggml_backend_get_device(bp.cpu_backend);
    qt_log(QT_LOG_INFO,
        "[BRAT_BACKEND_SELECTED] label=%s backend=%s device=%s cpu_backend=%s cpu_device=%s gpu_candidate=%s",
        label, ggml_backend_name(bp.backend),
        selected_dev ? ggml_backend_dev_name(selected_dev) : "NO_DEVICE",
        ggml_backend_name(bp.cpu_backend),
        cpu_dev ? ggml_backend_dev_name(cpu_dev) : "NO_DEVICE",
        bp.has_gpu ? "true" : "false");
    qt_log(QT_LOG_INFO, "[Load] %s backend: %s (CPU threads: %d)", label, ggml_backend_name(bp.backend), n_threads);
]=])
    string(FIND "${BRAT_BACKEND_HEADER_CONTENT}" "${BRAT_BACKEND_SELECTED_OLD}" BRAT_BACKEND_SELECTED_OFFSET)
    if(BRAT_BACKEND_SELECTED_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT backend telemetry: pinned backend selection block changed.")
    endif()
    string(REPLACE "${BRAT_BACKEND_SELECTED_OLD}" "${BRAT_BACKEND_SELECTED_NEW}" BRAT_BACKEND_HEADER_CONTENT "${BRAT_BACKEND_HEADER_CONTENT}")

    set(BRAT_BACKEND_SCHED_OLD [=[
    if (!sched) {
        qt_log(QT_LOG_ERROR, "[Load] failed to create scheduler");
        return nullptr;
    }
    return sched;
]=])
    set(BRAT_BACKEND_SCHED_NEW [=[
    if (!sched) {
        qt_log(QT_LOG_ERROR, "[Load] failed to create scheduler");
        return nullptr;
    }
    ggml_backend_sched_set_eval_callback(sched, brat_backend_eval_callback, nullptr);
    for (int i = 0; i < ggml_backend_sched_get_n_backends(sched); ++i) {
        ggml_backend_t backend = ggml_backend_sched_get_backend(sched, i);
        ggml_backend_dev_t dev = backend ? ggml_backend_get_device(backend) : nullptr;
        qt_log(QT_LOG_INFO,
            "[BRAT_BACKEND_SCHED] index=%d backend=%s device=%s priority=%d",
            i, backend ? ggml_backend_name(backend) : "NULL",
            dev ? ggml_backend_dev_name(dev) : "NO_DEVICE", i);
    }
    return sched;
]=])
    string(FIND "${BRAT_BACKEND_HEADER_CONTENT}" "${BRAT_BACKEND_SCHED_OLD}" BRAT_BACKEND_SCHED_OFFSET)
    if(BRAT_BACKEND_SCHED_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT backend telemetry: pinned scheduler creation block changed.")
    endif()
    string(REPLACE "${BRAT_BACKEND_SCHED_OLD}" "${BRAT_BACKEND_SCHED_NEW}" BRAT_BACKEND_HEADER_CONTENT "${BRAT_BACKEND_HEADER_CONTENT}")
    file(WRITE "${BRAT_BACKEND_HEADER}" "${BRAT_BACKEND_HEADER_CONTENT}")
endif()

# Instrument the direct streaming-codec graph path too. It bypasses the scheduler,
# so scheduler eval callbacks alone would leave this execution path invisible.
set(BRAT_CODEC_PIPELINE_CPP "${qwentts_source_SOURCE_DIR}/src/pipeline-codec.cpp")
file(READ "${BRAT_CODEC_PIPELINE_CPP}" BRAT_CODEC_PIPELINE_SOURCE)
if(NOT BRAT_CODEC_PIPELINE_SOURCE MATCHES "BRAT_BACKEND_DIRECT_V1")
    set(BRAT_CODEC_DIRECT_OLD [=[
    enum ggml_status st = ggml_backend_graph_compute(pc->backend, sg->gf);
]=])
    set(BRAT_CODEC_DIRECT_NEW [=[
    // BRAT_BACKEND_DIRECT_V1: this streaming graph bypasses ggml_backend_sched.
    ggml_backend_dev_t brat_direct_dev = ggml_backend_get_device(pc->backend);
    qt_log(QT_LOG_INFO,
        "[BRAT_BACKEND_DIRECT] stage=codec_stream backend=%s device=%s",
        ggml_backend_name(pc->backend),
        brat_direct_dev ? ggml_backend_dev_name(brat_direct_dev) : "NO_DEVICE");
    enum ggml_status st = ggml_backend_graph_compute(pc->backend, sg->gf);
    qt_log(QT_LOG_INFO,
        "[BRAT_BACKEND_DIRECT_RESULT] stage=codec_stream status=%d",
        (int) st);
]=])
    string(FIND "${BRAT_CODEC_PIPELINE_SOURCE}" "${BRAT_CODEC_DIRECT_OLD}" BRAT_CODEC_DIRECT_OFFSET)
    if(BRAT_CODEC_DIRECT_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT direct backend telemetry: pinned codec stream compute call changed.")
    endif()
    string(REPLACE "${BRAT_CODEC_DIRECT_OLD}" "${BRAT_CODEC_DIRECT_NEW}" BRAT_CODEC_PIPELINE_SOURCE "${BRAT_CODEC_PIPELINE_SOURCE}")
    file(WRITE "${BRAT_CODEC_PIPELINE_CPP}" "${BRAT_CODEC_PIPELINE_SOURCE}")
endif()


# BRAT_BACKEND_DL_SEARCH_V1: GGML's Android CPU variants are packaged beside
# libbrat_qwen.so. Resolve that directory from this loaded module rather than
# relying on /system/bin/app_process or the process working directory.
set(BRAT_BACKEND_HEADER "${qwentts_source_SOURCE_DIR}/src/backend.h")
file(READ "${BRAT_BACKEND_HEADER}" BRAT_BACKEND_HEADER_CONTENT)
if(NOT BRAT_BACKEND_HEADER_CONTENT MATCHES "BRAT_BACKEND_DL_SEARCH_V1")
    set(BRAT_BACKEND_DL_INCLUDE_OLD [=[
#include <thread>
]=])
    set(BRAT_BACKEND_DL_INCLUDE_NEW [=[
#include <thread>
#include <dlfcn.h>
#include <cstdint>
]=])
    string(FIND "${BRAT_BACKEND_HEADER_CONTENT}" "${BRAT_BACKEND_DL_INCLUDE_OLD}" BRAT_BACKEND_DL_INCLUDE_OFFSET)
    if(BRAT_BACKEND_DL_INCLUDE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT backend loader: pinned include anchor changed.")
    endif()
    string(REPLACE "${BRAT_BACKEND_DL_INCLUDE_OLD}" "${BRAT_BACKEND_DL_INCLUDE_NEW}" BRAT_BACKEND_HEADER_CONTENT "${BRAT_BACKEND_HEADER_CONTENT}")

    set(BRAT_BACKEND_DL_LOAD_OLD [=[
static void backend_load(void) {
    static const bool loaded = [] {
        ggml_log_set(qt_ggml_log, nullptr);
        ggml_backend_load_all();
        return true;
    }();
    (void) loaded;
}
]=])
    set(BRAT_BACKEND_DL_LOAD_NEW [=[
/* BRAT_BACKEND_DL_SEARCH_V1 */
static void backend_load(void) {
    static const bool loaded = [] {
        ggml_log_set(qt_ggml_log, nullptr);
        Dl_info module_info = {};
        void * module_address = reinterpret_cast<void *>(reinterpret_cast<uintptr_t>(&backend_load));
        if (dladdr(module_address, &module_info) != 0 && module_info.dli_fname != nullptr) {
            std::string module_dir(module_info.dli_fname);
            const size_t slash = module_dir.find_last_of('/');
            if (slash != std::string::npos) {
                module_dir.resize(slash);
                qt_log(QT_LOG_INFO, "[BRAT_BACKEND_SEARCH] path=%s", module_dir.c_str());
                ggml_backend_load_all_from_path(module_dir.c_str());
                return true;
            }
        }
        qt_log(QT_LOG_WARN, "[BRAT_BACKEND_SEARCH] module directory unavailable; using GGML default paths");
        ggml_backend_load_all();
        return true;
    }();
    (void) loaded;
}
]=])
    string(FIND "${BRAT_BACKEND_HEADER_CONTENT}" "${BRAT_BACKEND_DL_LOAD_OLD}" BRAT_BACKEND_DL_LOAD_OFFSET)
    if(BRAT_BACKEND_DL_LOAD_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT backend loader: pinned backend_load implementation changed.")
    endif()
    string(REPLACE "${BRAT_BACKEND_DL_LOAD_OLD}" "${BRAT_BACKEND_DL_LOAD_NEW}" BRAT_BACKEND_HEADER_CONTENT "${BRAT_BACKEND_HEADER_CONTENT}")
    file(WRITE "${BRAT_BACKEND_HEADER}" "${BRAT_BACKEND_HEADER_CONTENT}")
endif()

set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
set(GGML_CPU ON CACHE BOOL "" FORCE)
# GGML ships Android CPU variants with runtime feature scoring (DotProd/FP16/I8MM).
# GGML_BACKEND_DL loads the best safe variant; no custom hot-loop dispatch.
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

if(NOT TARGET ggml-cpu-android_armv8.0_1)
    message(FATAL_ERROR "BRAT CPU runtime requires the GGML Android baseline CPU variant.")
endif()
message(STATUS "BRAT GGML CPU: Android runtime-scored CPU variants enabled; DAC precision baseline F32; explicit PoolRole affinity enabled.")

add_library(brat_qwen SHARED qwen_jni.cpp)
target_compile_features(brat_qwen PRIVATE cxx_std_17)
target_include_directories(brat_qwen PRIVATE "${qwentts_source_SOURCE_DIR}/src")
target_link_libraries(brat_qwen PRIVATE qwen_core brat_shine log dl)
