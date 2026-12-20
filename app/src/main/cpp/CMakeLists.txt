cmake_minimum_required(VERSION 3.22.1)
project(brat_pure_qwen LANGUAGES C CXX ASM)

include(FetchContent)
include(CheckCCompilerFlag)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_C_EXTENSIONS ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Pure is pinned to a reviewed commit; never follow upstream main implicitly.
FetchContent_Declare(
    qwen_pure_source
    GIT_REPOSITORY https://github.com/gabriele-mastrapasqua/qwen3-tts.git
    GIT_TAG ef339be58a778b062e1c14382347964552eae007
    GIT_SHALLOW FALSE
)
FetchContent_GetProperties(qwen_pure_source)
if(NOT qwen_pure_source_POPULATED)
    FetchContent_Populate(qwen_pure_source)
endif()
set(PURE_ROOT ${qwen_pure_source_SOURCE_DIR})

# Upstream Makefile generates this build identity header before compiling kernels.c.
# CMake must provide the same contract without depending on the Makefile.
file(WRITE ${CMAKE_CURRENT_BINARY_DIR}/qwen_build_id.h
    "#define QWEN_BUILD_GIT_REV \"ef339be58a778b062e1c14382347964552eae007\"\n#define QWEN_BUILD_SOURCE_FP \"brat-android-pure-ef339be\"\n#define QWEN_BUILD_SIMD \"armv8.6-a-dotprod-i8mm-bf16\"\n#define QWEN_SIMD_PROFILE \"armv8.6-a-dotprod-i8mm-bf16\"\n"
)
find_package(Threads REQUIRED)

# Pure's supported CPU decoder path requires CBLAS. Build a pinned, static,
# Android-compatible OpenBLAS; never silently fall back to scalar decoder GEMMs.
FetchContent_Declare(
    openblas_source
    GIT_REPOSITORY https://github.com/OpenMathLib/OpenBLAS.git
    GIT_TAG e0166008be8e466242aa76b2ff75ce3f0fbf574a
    GIT_SHALLOW FALSE
)
FetchContent_GetProperties(openblas_source)
if(NOT openblas_source_POPULATED)
    FetchContent_Populate(openblas_source)
endif()
set(BRAT_OPENBLAS_BINARY_DIR "${CMAKE_CURRENT_BINARY_DIR}/openblas-build")
function(brat_add_openblas)
    set(BUILD_STATIC_LIBS ON)
    set(BUILD_SHARED_LIBS OFF)
    set(BUILD_WITHOUT_LAPACK ON)
    set(BUILD_WITHOUT_LAPACKE ON)
    set(ONLY_CBLAS ON)
    set(NOFORTRAN ON)
    set(USE_THREAD ON)
    set(USE_OPENMP OFF)
    set(NUM_THREADS 8)
    set(TARGET CORTEXA76)
    set(NO_AFFINITY ON)
    set(NO_WARMUP ON)
    set(BUILD_TESTING OFF)
    set(BUILD_BENCHMARKS OFF)
    add_subdirectory("${openblas_source_SOURCE_DIR}" "${BRAT_OPENBLAS_BINARY_DIR}" EXCLUDE_FROM_ALL)
endfunction()
brat_add_openblas()

# Build only the Safetensors reader and quantization support needed for inference.
set(INGOT_ROOT ${PURE_ROOT}/third_party/ingot)
add_library(brat_ingot STATIC
    ${INGOT_ROOT}/src/dtype.c
    ${INGOT_ROOT}/src/safetensors.c
    ${INGOT_ROOT}/src/wfile.c
    ${INGOT_ROOT}/src/cpu.c
    ${INGOT_ROOT}/src/dequant.c
    ${INGOT_ROOT}/src/dequant_iq.c
    ${INGOT_ROOT}/src/kernels.c
    ${INGOT_ROOT}/src/generic.c
    ${INGOT_ROOT}/src/quantize.c
)
target_include_directories(brat_ingot PUBLIC ${INGOT_ROOT}/include)
target_compile_options(brat_ingot PRIVATE -O3 -Wno-unused-parameter)

set(PURE_SOURCES
    ${PURE_ROOT}/qwen_tts.c
    ${PURE_ROOT}/qwen_tts_talker.c
    ${PURE_ROOT}/qwen_tts_code_predictor.c
    ${PURE_ROOT}/qwen_tts_speech_decoder.c
    ${PURE_ROOT}/qwen_tts_kernels.c
    ${PURE_ROOT}/qwen_tts_q8repack.c
    ${PURE_ROOT}/qwen_tts_kernels_generic.c
    ${PURE_ROOT}/qwen_tts_kernels_neon.c
    ${PURE_ROOT}/qwen_tts_costmap.c
    ${PURE_ROOT}/qwen_tts_sd_gemm.c
    ${PURE_ROOT}/qwen_tts_thread.c
    ${PURE_ROOT}/qwen_tts_kleidi.c
    ${PURE_ROOT}/qwen_tts_audio.c
    ${PURE_ROOT}/qwen_tts_emotion.c
    ${PURE_ROOT}/qwen_tts_compose.c
    ${PURE_ROOT}/qwen_tts_sampling.c
    ${PURE_ROOT}/qwen_tts_tokenizer.c
    ${PURE_ROOT}/qwen_json.c
    ${PURE_ROOT}/qwen_tts_voice_clone.c
    ${PURE_ROOT}/qwen_tts_speech_encoder.c
    ${PURE_ROOT}/vendor/lz4.c
)

# KleidiAI's NEON DotProd/I8MM/BF16 kernels are compiled only when this
# toolchain accepts the exact ARMv8.6-A feature set. No SME/SME2 is enabled.
check_c_compiler_flag("-march=armv8.6-a+dotprod+i8mm+bf16" BRAT_HAS_A725_DOT_I8MM_BF16)
if(BRAT_HAS_A725_DOT_I8MM_BF16 AND ANDROID_ABI STREQUAL "arm64-v8a")
    set(KAI ${PURE_ROOT}/third_party/kleidiai)
    list(APPEND PURE_SOURCES
        ${KAI}/kai/ukernels/matmul/pack/kai_rhs_pack_nxk_qsi4c32pscalef16_qsu4c32s16s0.c
        ${KAI}/kai/ukernels/matmul/pack/kai_lhs_quant_pack_qsi8d32p_f32.c
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_qsi8d32p_qsi4c32p/kai_matmul_clamp_f32_qsi8d32p1x8_qsi4c32p4x8_1x4x32_neon_dotprod.c
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_qsi8d32p_qsi4c32p/kai_matmul_clamp_f32_qsi8d32p4x8_qsi4c32p4x8_16x4_neon_i8mm.c
        ${KAI}/kai/ukernels/matmul/pack/kai_lhs_quant_pack_qai8dxp_f32.c
        ${KAI}/kai/ukernels/matmul/pack/kai_rhs_pack_nxk_qsi8cxp_qsi8cx_neon.c
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_qai8dxp_qsi8cxp/kai_matmul_clamp_f32_qai8dxp1x4_qsi8cxp4x4_1x4_neon_dotprod.c
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_qai8dxp_qsi8cxp/kai_matmul_clamp_f32_qai8dxp1x8_qsi8cxp4x8_1x4_neon_dotprod.c
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_qai8dxp_qsi8cxp/kai_matmul_clamp_f32_qai8dxp4x4_qsi8cxp4x4_16x4_neon_dotprod.c
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_qai8dxp_qsi8cxp/kai_matmul_clamp_f32_qai8dxp4x8_qsi8cxp4x8_16x4_neon_i8mm.c
        ${KAI}/kai/ukernels/matmul/pack/kai_lhs_quant_pack_bf16p1x4_f32_neon.c
        ${KAI}/kai/ukernels/matmul/pack/kai_lhs_quant_pack_bf16p8x4_f32_neon.c
        ${KAI}/kai/ukernels/matmul/pack/kai_rhs_quant_pack_kxn_bf16p12x4biasf32_f32_neon.c
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_bf16p_bf16p/kai_matmul_clamp_f32_bf16p1x4_bf16p12x4b_1x36_neon_dot.c
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_bf16p_bf16p/kai_matmul_clamp_f32_bf16p8x4_bf16p12x4b_8x12_neon_mmla.c
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_qsi8d32p_qsi4c32p/kai_matmul_clamp_f32_qsi8d32p1x8_qsi4c32p4x8_1x4x32_neon_dotprod_asm.S
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_qsi8d32p_qsi4c32p/kai_matmul_clamp_f32_qsi8d32p4x8_qsi4c32p4x8_16x4_neon_i8mm_asm.S
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_qai8dxp_qsi8cxp/kai_matmul_clamp_f32_qai8dxp1x4_qsi8cxp4x4_1x4_neon_dotprod_asm.S
        ${KAI}/kai/ukernels/matmul/matmul_clamp_f32_qai8dxp_qsi8cxp/kai_matmul_clamp_f32_qai8dxp4x8_qsi8cxp4x8_16x4_neon_i8mm_asm.S
    )
endif()

add_library(brat_pure SHARED ${PURE_SOURCES} pure_jni.cpp)
target_include_directories(brat_pure PRIVATE
    ${PURE_ROOT}
    ${PURE_ROOT}/vendor
    ${INGOT_ROOT}/include
    ${PURE_ROOT}/third_party/kleidiai
    ${openblas_source_SOURCE_DIR}
    ${BRAT_OPENBLAS_BINARY_DIR}
    ${BRAT_OPENBLAS_BINARY_DIR}/include
    ${BRAT_OPENBLAS_BINARY_DIR}/generated
    ${CMAKE_CURRENT_BINARY_DIR}
)
target_link_libraries(brat_pure PRIVATE brat_ingot Threads::Threads m log openblas)
target_compile_definitions(brat_pure PRIVATE
    USE_BLAS=1
    USE_OPENBLAS=1
    BRAT_PURE_OPENBLAS_LINKED=1
)

if(BRAT_HAS_A725_DOT_I8MM_BF16 AND ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_options(brat_pure PRIVATE -march=armv8.6-a+dotprod+i8mm+bf16)
    target_compile_definitions(brat_pure PRIVATE BRAT_PURE_A725_KERNELS=1)
else()
    target_compile_definitions(brat_pure PRIVATE BRAT_PURE_A725_KERNELS=0)
endif()

target_compile_options(brat_pure PRIVATE
    -O3 -ffast-math -fno-math-errno -Wno-unused-parameter
    $<$<COMPILE_LANGUAGE:C>:-include>
    $<$<COMPILE_LANGUAGE:C>:${CMAKE_CURRENT_SOURCE_DIR}/pure_android_compat.h>
    $<$<COMPILE_LANGUAGE:CXX>:-include>
    $<$<COMPILE_LANGUAGE:CXX>:${CMAKE_CURRENT_SOURCE_DIR}/pure_android_compat.h>
)
# Keep JNI's finite/range validation semantically correct under the kernel fast-math flags.
set_source_files_properties(pure_jni.cpp PROPERTIES COMPILE_OPTIONS "-fno-fast-math")

# The decoder scratch arena is backend-independent, but this pinned upstream
# revision accidentally places its definitions inside USE_BLAS while the
# portable decoder calls them too. Move only that block outside the guard.
set(PURE_SD_SOURCE ${PURE_ROOT}/qwen_tts_speech_decoder.c)
file(READ ${PURE_SD_SOURCE} PURE_SD_TEXT)
string(FIND "${PURE_SD_TEXT}" "USE_BLAS: arena helpers are backend-independent" PURE_SD_PATCHED)
if(PURE_SD_PATCHED EQUAL -1)
    string(REPLACE
        "#define CONV_TILE_MAX_BYTES (256 * 1024 * 1024)\n"
        "#define CONV_TILE_MAX_BYTES (256 * 1024 * 1024)\n#endif /* USE_BLAS: arena helpers are backend-independent */\n"
        PURE_SD_TEXT "${PURE_SD_TEXT}")
    string(REPLACE
        "int qwen_sd_stream_scratch_grows(const qwen_sd_stream_state_t *st) { return st && st->scratch ? ((sd_arena_t *)st->scratch)->grows : 0; }\n\nstatic int sd_bf16_preup_requested(void);"
        "int qwen_sd_stream_scratch_grows(const qwen_sd_stream_state_t *st) { return st && st->scratch ? ((sd_arena_t *)st->scratch)->grows : 0; }\n\n#ifdef USE_BLAS\nstatic int sd_bf16_preup_requested(void);"
        PURE_SD_TEXT "${PURE_SD_TEXT}")
    string(FIND "${PURE_SD_TEXT}" "USE_BLAS: arena helpers are backend-independent" PURE_SD_PATCHED)
    if(PURE_SD_PATCHED EQUAL -1)
        message(FATAL_ERROR "Failed to apply the pinned Pure speech-decoder Android patch")
    endif()
    file(WRITE ${PURE_SD_SOURCE} "${PURE_SD_TEXT}")
endif()

# Android NDK Clang 19 rejects stdatomic fetch_add/load for this pinned
# decoder's 64-bit counters. Keep the 64-bit counters volatile and use the
# compiler's atomic builtins only for those fields; 32-bit job atomics remain C11.
set(PURE_SD_ATOMIC_SOURCE ${PURE_ROOT}/qwen_tts_speech_decoder.c)
file(READ ${PURE_SD_ATOMIC_SOURCE} PURE_SD_ATOMIC_TEXT)
set(PURE_SD_ATOMIC_MARKER "BRAT Android ragged decoder counters use volatile storage plus __atomic operations.")
string(FIND "${PURE_SD_ATOMIC_TEXT}" "${PURE_SD_ATOMIC_MARKER}" PURE_SD_ATOMIC_PATCHED)
if(PURE_SD_ATOMIC_PATCHED EQUAL -1)
    string(REPLACE
        "typedef struct {\n    _Atomic long long panels, cols, amx_panels, fallback_panels;\n    _Atomic long long build_ns, prepare_ns, amx_ns, fallback_ns;\n    _Atomic long long build_bytes, prepared_bytes;\n    _Atomic long long scratch_allocs, scratch_bytes;\n    _Atomic long long nc_le32, nc_le64, nc_le96, nc_le128, nc_gt128;\n} sd_rag_atomic_stats_t;"
        "/* ${PURE_SD_ATOMIC_MARKER} */\ntypedef struct {\n    volatile long long panels, cols, amx_panels, fallback_panels;\n    volatile long long build_ns, prepare_ns, amx_ns, fallback_ns;\n    volatile long long build_bytes, prepared_bytes;\n    volatile long long scratch_allocs, scratch_bytes;\n    volatile long long nc_le32, nc_le64, nc_le96, nc_le128, nc_gt128;\n} sd_rag_atomic_stats_t;"
        PURE_SD_ATOMIC_TEXT "${PURE_SD_ATOMIC_TEXT}")
    string(REPLACE
        "static void sd_rag_stats_merge(sd_rag_atomic_stats_t *a, const sd_rag_call_stats_t *s) {\n    atomic_fetch_add(&a->panels, s->panels);\n    atomic_fetch_add(&a->cols, s->cols);\n    atomic_fetch_add(&a->amx_panels, s->amx_panels);\n    atomic_fetch_add(&a->fallback_panels, s->fallback_panels);\n    atomic_fetch_add(&a->build_ns, (long long)(s->build_ms * 1e6));\n    atomic_fetch_add(&a->prepare_ns, (long long)(s->prepare_ms * 1e6));\n    atomic_fetch_add(&a->amx_ns, (long long)(s->amx_ms * 1e6));\n    atomic_fetch_add(&a->fallback_ns, (long long)(s->fallback_ms * 1e6));\n    atomic_fetch_add(&a->build_bytes, s->build_bytes);\n    atomic_fetch_add(&a->prepared_bytes, s->prepared_bytes);\n    atomic_fetch_add(&a->scratch_allocs, s->scratch_allocs);\n    atomic_fetch_add(&a->scratch_bytes, s->scratch_bytes);\n    atomic_fetch_add(&a->nc_le32, s->nc_le32);\n    atomic_fetch_add(&a->nc_le64, s->nc_le64);\n    atomic_fetch_add(&a->nc_le96, s->nc_le96);\n    atomic_fetch_add(&a->nc_le128, s->nc_le128);\n    atomic_fetch_add(&a->nc_gt128, s->nc_gt128);\n}"
        "/* BRAT Android stats increments use __atomic_fetch_add. */\nstatic void sd_rag_stats_merge(sd_rag_atomic_stats_t *a, const sd_rag_call_stats_t *s) {\n    __atomic_fetch_add(&a->panels, s->panels, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->cols, s->cols, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->amx_panels, s->amx_panels, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->fallback_panels, s->fallback_panels, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->build_ns, (long long)(s->build_ms * 1e6), __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->prepare_ns, (long long)(s->prepare_ms * 1e6), __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->amx_ns, (long long)(s->amx_ms * 1e6), __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->fallback_ns, (long long)(s->fallback_ms * 1e6), __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->build_bytes, s->build_bytes, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->prepared_bytes, s->prepared_bytes, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->scratch_allocs, s->scratch_allocs, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->scratch_bytes, s->scratch_bytes, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->nc_le32, s->nc_le32, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->nc_le64, s->nc_le64, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->nc_le96, s->nc_le96, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->nc_le128, s->nc_le128, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->nc_gt128, s->nc_gt128, __ATOMIC_SEQ_CST);\n}"
        PURE_SD_ATOMIC_TEXT "${PURE_SD_ATOMIC_TEXT}")
    string(REPLACE
        "        rs.panels = atomic_load(&job.stats.panels);\n        rs.cols = atomic_load(&job.stats.cols);\n        rs.amx_panels = atomic_load(&job.stats.amx_panels);\n        rs.fallback_panels = atomic_load(&job.stats.fallback_panels);\n        rs.build_ms = (double)atomic_load(&job.stats.build_ns) / 1e6;\n        rs.prepare_ms = (double)atomic_load(&job.stats.prepare_ns) / 1e6;\n        rs.amx_ms = (double)atomic_load(&job.stats.amx_ns) / 1e6;\n        rs.fallback_ms = (double)atomic_load(&job.stats.fallback_ns) / 1e6;\n        rs.build_bytes = atomic_load(&job.stats.build_bytes);\n        rs.prepared_bytes = atomic_load(&job.stats.prepared_bytes);\n        rs.scratch_allocs = atomic_load(&job.stats.scratch_allocs);\n        rs.scratch_bytes = atomic_load(&job.stats.scratch_bytes);"
        "        /* BRAT Android stats snapshots use __atomic_load_n. */\n        rs.panels = __atomic_load_n(&job.stats.panels, __ATOMIC_SEQ_CST);\n        rs.cols = __atomic_load_n(&job.stats.cols, __ATOMIC_SEQ_CST);\n        rs.amx_panels = __atomic_load_n(&job.stats.amx_panels, __ATOMIC_SEQ_CST);\n        rs.fallback_panels = __atomic_load_n(&job.stats.fallback_panels, __ATOMIC_SEQ_CST);\n        rs.build_ms = (double)__atomic_load_n(&job.stats.build_ns, __ATOMIC_SEQ_CST) / 1e6;\n        rs.prepare_ms = (double)__atomic_load_n(&job.stats.prepare_ns, __ATOMIC_SEQ_CST) / 1e6;\n        rs.amx_ms = (double)__atomic_load_n(&job.stats.amx_ns, __ATOMIC_SEQ_CST) / 1e6;\n        rs.fallback_ms = (double)__atomic_load_n(&job.stats.fallback_ns, __ATOMIC_SEQ_CST) / 1e6;\n        rs.build_bytes = __atomic_load_n(&job.stats.build_bytes, __ATOMIC_SEQ_CST);\n        rs.prepared_bytes = __atomic_load_n(&job.stats.prepared_bytes, __ATOMIC_SEQ_CST);\n        rs.scratch_allocs = __atomic_load_n(&job.stats.scratch_allocs, __ATOMIC_SEQ_CST);\n        rs.scratch_bytes = __atomic_load_n(&job.stats.scratch_bytes, __ATOMIC_SEQ_CST);"
        PURE_SD_ATOMIC_TEXT "${PURE_SD_ATOMIC_TEXT}")
    string(REPLACE
        "        rs.nc_le32 = atomic_load(&job.stats.nc_le32);\n        rs.nc_le64 = atomic_load(&job.stats.nc_le64);\n        rs.nc_le96 = atomic_load(&job.stats.nc_le96);\n        rs.nc_le128 = atomic_load(&job.stats.nc_le128);\n        rs.nc_gt128 = atomic_load(&job.stats.nc_gt128);"
        "        rs.nc_le32 = __atomic_load_n(&job.stats.nc_le32, __ATOMIC_SEQ_CST);\n        rs.nc_le64 = __atomic_load_n(&job.stats.nc_le64, __ATOMIC_SEQ_CST);\n        rs.nc_le96 = __atomic_load_n(&job.stats.nc_le96, __ATOMIC_SEQ_CST);\n        rs.nc_le128 = __atomic_load_n(&job.stats.nc_le128, __ATOMIC_SEQ_CST);\n        rs.nc_gt128 = __atomic_load_n(&job.stats.nc_gt128, __ATOMIC_SEQ_CST);"
        PURE_SD_ATOMIC_TEXT "${PURE_SD_ATOMIC_TEXT}")
    string(FIND "${PURE_SD_ATOMIC_TEXT}" "${PURE_SD_ATOMIC_MARKER}" PURE_SD_ATOMIC_PATCHED)
    string(FIND "${PURE_SD_ATOMIC_TEXT}" "BRAT Android stats increments use __atomic_fetch_add." PURE_SD_ATOMIC_INCREMENT_PATCHED)
    string(FIND "${PURE_SD_ATOMIC_TEXT}" "BRAT Android stats snapshots use __atomic_load_n." PURE_SD_ATOMIC_LOAD_PATCHED)
    if(PURE_SD_ATOMIC_PATCHED EQUAL -1 OR PURE_SD_ATOMIC_INCREMENT_PATCHED EQUAL -1 OR PURE_SD_ATOMIC_LOAD_PATCHED EQUAL -1)
        message(FATAL_ERROR "Failed to apply Android 64-bit decoder atomic compatibility patch")
    endif()
    file(WRITE ${PURE_SD_ATOMIC_SOURCE} "${PURE_SD_ATOMIC_TEXT}")
endif()
# Android NDK Clang 19 also rejects stdatomic operations on the decoder's
# ragged-panel scheduler flags. Preserve sequentially-consistent semantics
# with compiler builtins for these volatile job fields.
set(PURE_SD_JOB_SOURCE ${PURE_ROOT}/qwen_tts_speech_decoder.c)
file(READ ${PURE_SD_JOB_SOURCE} PURE_SD_JOB_TEXT)
set(PURE_SD_JOB_MARKER "BRAT Android ragged panel job flags use volatile storage and __atomic operations.")
string(FIND "${PURE_SD_JOB_TEXT}" "${PURE_SD_JOB_MARKER}" PURE_SD_JOB_PATCHED)
if(PURE_SD_JOB_PATCHED EQUAL -1)
    string(REPLACE
        "    _Atomic int next_panel;\n    _Atomic int failed;"
        "    /* ${PURE_SD_JOB_MARKER} */\n    volatile int next_panel;\n    volatile int failed;"
        PURE_SD_JOB_TEXT "${PURE_SD_JOB_TEXT}")
    string(REPLACE "atomic_load(&j->failed)" "__atomic_load_n(&j->failed, __ATOMIC_SEQ_CST)" PURE_SD_JOB_TEXT "${PURE_SD_JOB_TEXT}")
    string(REPLACE "atomic_fetch_add(&j->next_panel, 1)" "__atomic_fetch_add(&j->next_panel, 1, __ATOMIC_SEQ_CST)" PURE_SD_JOB_TEXT "${PURE_SD_JOB_TEXT}")
    string(REPLACE "atomic_store(&j->failed, 1)" "__atomic_store_n(&j->failed, 1, __ATOMIC_SEQ_CST)" PURE_SD_JOB_TEXT "${PURE_SD_JOB_TEXT}")
    string(REPLACE "atomic_store(&job.next_panel, 0)" "__atomic_store_n(&job.next_panel, 0, __ATOMIC_SEQ_CST)" PURE_SD_JOB_TEXT "${PURE_SD_JOB_TEXT}")
    string(REPLACE "atomic_store(&job.failed, 0)" "__atomic_store_n(&job.failed, 0, __ATOMIC_SEQ_CST)" PURE_SD_JOB_TEXT "${PURE_SD_JOB_TEXT}")
    string(REPLACE "atomic_load(&job.failed)" "__atomic_load_n(&job.failed, __ATOMIC_SEQ_CST)" PURE_SD_JOB_TEXT "${PURE_SD_JOB_TEXT}")
    string(FIND "${PURE_SD_JOB_TEXT}" "${PURE_SD_JOB_MARKER}" PURE_SD_JOB_PATCHED)
    string(FIND "${PURE_SD_JOB_TEXT}" "_Atomic int" PURE_SD_JOB_FIELDS_REMAIN)
    string(FIND "${PURE_SD_JOB_TEXT}" "atomic_load(&j->failed)" PURE_SD_JOB_LOAD_REMAINS)
    string(FIND "${PURE_SD_JOB_TEXT}" "atomic_store(&job.failed, 0)" PURE_SD_JOB_STORE_REMAINS)
    if(PURE_SD_JOB_PATCHED EQUAL -1 OR NOT PURE_SD_JOB_FIELDS_REMAIN EQUAL -1 OR NOT PURE_SD_JOB_LOAD_REMAINS EQUAL -1 OR NOT PURE_SD_JOB_STORE_REMAINS EQUAL -1)
        message(FATAL_ERROR "Failed to apply Android ragged decoder job atomic patch")
    endif()
    file(WRITE ${PURE_SD_JOB_SOURCE} "${PURE_SD_JOB_TEXT}")
endif()

# Cap decoder work to the configured stream quantum. The upstream worker
# used stream_chunk_frames only as a wake-up threshold, then consumed every
# queued frame in one call; that can collapse the remaining 47 frames into
# one huge decoder batch after the 2-frame first chunk.
set(PURE_TTS_SOURCE ${PURE_ROOT}/qwen_tts.c)
file(READ ${PURE_TTS_SOURCE} PURE_TTS_TEXT)
set(PURE_TTS_CHUNK_MARKER "BRAT Android Pure decoder chunks are hard-capped to the configured frame quantum.")
string(FIND "${PURE_TTS_TEXT}" "${PURE_TTS_CHUNK_MARKER}" PURE_TTS_CHUNK_PATCHED)
if(PURE_TTS_CHUNK_PATCHED EQUAL -1)
    string(REPLACE
        "        avail = dt->write_pos - dt->read_pos;\n        is_done = dt->done;"
        "        avail = dt->write_pos - dt->read_pos;\n        /* ${PURE_TTS_CHUNK_MARKER} */\n        if (avail > target) avail = target;\n        is_done = dt->done;"
        PURE_TTS_TEXT "${PURE_TTS_TEXT}")
    string(FIND "${PURE_TTS_TEXT}" "${PURE_TTS_CHUNK_MARKER}" PURE_TTS_CHUNK_PATCHED)
    if(PURE_TTS_CHUNK_PATCHED EQUAL -1)
        message(FATAL_ERROR "Failed to cap Pure streaming decoder frame batches")
    endif()
    file(WRITE ${PURE_TTS_SOURCE} "${PURE_TTS_TEXT}")
endif()

# Static archives do not necessarily extract objects referenced only by weak
# symbols. Make OpenBLAS thread-control references strong in this Android build.
set(PURE_KERNEL_SOURCE ${PURE_ROOT}/qwen_tts_kernels.c)
file(READ ${PURE_KERNEL_SOURCE} PURE_KERNEL_TEXT)
set(PURE_OPENBLAS_MARKER "BRAT Android OpenBLAS strong thread-control references.")
string(FIND "${PURE_KERNEL_TEXT}" "${PURE_OPENBLAS_MARKER}" PURE_OPENBLAS_PATCHED)
if(PURE_OPENBLAS_PATCHED EQUAL -1)
    string(REPLACE
        "#if defined(__GNUC__) && !defined(__APPLE__)\nextern void openblas_set_num_threads(int) __attribute__((weak));\nextern int  openblas_get_num_threads(void) __attribute__((weak));\n#endif"
        "/* ${PURE_OPENBLAS_MARKER} */\n#if defined(BRAT_PURE_OPENBLAS_LINKED)\nextern void openblas_set_num_threads(int);\nextern int  openblas_get_num_threads(void);\n#elif defined(__GNUC__) && !defined(__APPLE__)\nextern void openblas_set_num_threads(int) __attribute__((weak));\nextern int  openblas_get_num_threads(void) __attribute__((weak));\n#endif"
        PURE_KERNEL_TEXT "${PURE_KERNEL_TEXT}")
    string(FIND "${PURE_KERNEL_TEXT}" "${PURE_OPENBLAS_MARKER}" PURE_OPENBLAS_PATCHED)
    if(PURE_OPENBLAS_PATCHED EQUAL -1)
        message(FATAL_ERROR "Failed to force static OpenBLAS thread-control symbol extraction")
    endif()
    file(WRITE ${PURE_KERNEL_SOURCE} "${PURE_KERNEL_TEXT}")
endif()

# Android NDK Clang 19 exposes several upstream job fields as volatile through
# its stdatomic compatibility layer. Use compiler atomic builtins for those
# fields, and a CAS helper for the two floating-point timing markers.
set(PURE_KERNEL_ATOMIC_SOURCE ${PURE_ROOT}/qwen_tts_kernels.c)
file(READ ${PURE_KERNEL_ATOMIC_SOURCE} PURE_KERNEL_ATOMIC_TEXT)
set(PURE_KERNEL_ATOMIC_MARKER "BRAT Android kernel atomics use compiler builtins for job counters and timing stats.")
string(FIND "${PURE_KERNEL_ATOMIC_TEXT}" "${PURE_KERNEL_ATOMIC_MARKER}" PURE_KERNEL_ATOMIC_PATCHED)
if(PURE_KERNEL_ATOMIC_PATCHED EQUAL -1)
    string(REPLACE "_Atomic int" "volatile int" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE
        "static _Atomic double g_mm_wb_t0, g_mm_wb_t1;"
        "/* ${PURE_KERNEL_ATOMIC_MARKER} */\nstatic volatile double g_mm_wb_t0, g_mm_wb_t1;\nstatic inline double qwen_atomic_load_double(const volatile double *p) { double v; __atomic_load(p, &v, __ATOMIC_RELAXED); return v; }\nstatic inline void qwen_atomic_store_double(volatile double *p, double v) { __atomic_store(p, &v, __ATOMIC_RELAXED); }\nstatic inline int qwen_atomic_compare_exchange_double(volatile double *p, double *expected, double desired) { return __atomic_compare_exchange(p, expected, &desired, 0, __ATOMIC_RELAXED, __ATOMIC_RELAXED); }"
        PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_load_explicit(&g_mm_wb_t0, memory_order_relaxed)" "qwen_atomic_load_double(&g_mm_wb_t0)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_load_explicit(&g_mm_wb_t1, memory_order_relaxed)" "qwen_atomic_load_double(&g_mm_wb_t1)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_compare_exchange_strong_explicit(&g_mm_wb_t0, &expect, now,\n                                                memory_order_relaxed, memory_order_relaxed)" "qwen_atomic_compare_exchange_double(&g_mm_wb_t0, &expect, now)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_store_explicit(&g_mm_wb_t1, qwen_mm_now_s(), memory_order_relaxed)" "qwen_atomic_store_double(&g_mm_wb_t1, qwen_mm_now_s())" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_store_explicit(&g_mm_wb_t0, 0.0, memory_order_relaxed)" "qwen_atomic_store_double(&g_mm_wb_t0, 0.0)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_store_explicit(&g_mm_wb_t1, 0.0, memory_order_relaxed)" "qwen_atomic_store_double(&g_mm_wb_t1, 0.0)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_fetch_add(&counter, 1)" "__atomic_fetch_add(&counter, 1, __ATOMIC_SEQ_CST)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_fetch_add(&j->entered, 1)" "__atomic_fetch_add(&j->entered, 1, __ATOMIC_SEQ_CST)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_fetch_add(&j->next_panel, 1)" "__atomic_fetch_add(&j->next_panel, 1, __ATOMIC_SEQ_CST)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_fetch_add(&j->next, 1)" "__atomic_fetch_add(&j->next, 1, __ATOMIC_SEQ_CST)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_fetch_add(&j->next_block, 1)" "__atomic_fetch_add(&j->next_block, 1, __ATOMIC_SEQ_CST)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_store(&job.next_panel, 0)" "__atomic_store_n(&job.next_panel, 0, __ATOMIC_SEQ_CST)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_store(&job.entered, 0)" "__atomic_store_n(&job.entered, 0, __ATOMIC_SEQ_CST)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_store(&job.next, 0)" "__atomic_store_n(&job.next, 0, __ATOMIC_SEQ_CST)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_store(&job.next_block, 0)" "__atomic_store_n(&job.next_block, 0, __ATOMIC_SEQ_CST)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(REPLACE "atomic_load(&job.entered)" "__atomic_load_n(&job.entered, __ATOMIC_SEQ_CST)" PURE_KERNEL_ATOMIC_TEXT "${PURE_KERNEL_ATOMIC_TEXT}")
    string(FIND "${PURE_KERNEL_ATOMIC_TEXT}" "${PURE_KERNEL_ATOMIC_MARKER}" PURE_KERNEL_ATOMIC_PATCHED)
    string(FIND "${PURE_KERNEL_ATOMIC_TEXT}" "_Atomic int" PURE_KERNEL_ATOMIC_FIELDS_REMAIN)
    string(FIND "${PURE_KERNEL_ATOMIC_TEXT}" "atomic_fetch_add(&j->entered, 1)" PURE_KERNEL_ATOMIC_FETCH_REMAINS)
    string(FIND "${PURE_KERNEL_ATOMIC_TEXT}" "atomic_store(&job.entered, 0)" PURE_KERNEL_ATOMIC_STORE_REMAINS)
    if(PURE_KERNEL_ATOMIC_PATCHED EQUAL -1 OR NOT PURE_KERNEL_ATOMIC_FIELDS_REMAIN EQUAL -1 OR NOT PURE_KERNEL_ATOMIC_FETCH_REMAINS EQUAL -1 OR NOT PURE_KERNEL_ATOMIC_STORE_REMAINS EQUAL -1)
        message(FATAL_ERROR "Failed to apply Android kernel atomic compatibility patch")
    endif()
    file(WRITE ${PURE_KERNEL_ATOMIC_SOURCE} "${PURE_KERNEL_ATOMIC_TEXT}")
endif()

# Reapply source rewrites unconditionally. Gradle/CMake may configure the same
# FetchContent tree more than once; a marker from an earlier configure must not
# cause later atomic-operation replacements to be skipped.
set(PURE_SD_REAPPLY_SOURCE ${PURE_ROOT}/qwen_tts_speech_decoder.c)
file(READ ${PURE_SD_REAPPLY_SOURCE} PURE_SD_REAPPLY_TEXT)
string(REPLACE
    "typedef struct {\n    _Atomic long long panels, cols, amx_panels, fallback_panels;\n    _Atomic long long build_ns, prepare_ns, amx_ns, fallback_ns;\n    _Atomic long long build_bytes, prepared_bytes;\n    _Atomic long long scratch_allocs, scratch_bytes;\n    _Atomic long long nc_le32, nc_le64, nc_le96, nc_le128, nc_gt128;\n} sd_rag_atomic_stats_t;"
    "/* BRAT Android 64-bit decoder counters use __atomic builtins. */\ntypedef struct {\n    volatile long long panels, cols, amx_panels, fallback_panels;\n    volatile long long build_ns, prepare_ns, amx_ns, fallback_ns;\n    volatile long long build_bytes, prepared_bytes;\n    volatile long long scratch_allocs, scratch_bytes;\n    volatile long long nc_le32, nc_le64, nc_le96, nc_le128, nc_gt128;\n} sd_rag_atomic_stats_t;"
    PURE_SD_REAPPLY_TEXT "${PURE_SD_REAPPLY_TEXT}")
string(REPLACE
    "static void sd_rag_stats_merge(sd_rag_atomic_stats_t *a, const sd_rag_call_stats_t *s) {\n    atomic_fetch_add(&a->panels, s->panels);\n    atomic_fetch_add(&a->cols, s->cols);\n    atomic_fetch_add(&a->amx_panels, s->amx_panels);\n    atomic_fetch_add(&a->fallback_panels, s->fallback_panels);\n    atomic_fetch_add(&a->build_ns, (long long)(s->build_ms * 1e6));\n    atomic_fetch_add(&a->prepare_ns, (long long)(s->prepare_ms * 1e6));\n    atomic_fetch_add(&a->amx_ns, (long long)(s->amx_ms * 1e6));\n    atomic_fetch_add(&a->fallback_ns, (long long)(s->fallback_ms * 1e6));\n    atomic_fetch_add(&a->build_bytes, s->build_bytes);\n    atomic_fetch_add(&a->prepared_bytes, s->prepared_bytes);\n    atomic_fetch_add(&a->scratch_allocs, s->scratch_allocs);\n    atomic_fetch_add(&a->scratch_bytes, s->scratch_bytes);\n    atomic_fetch_add(&a->nc_le32, s->nc_le32);\n    atomic_fetch_add(&a->nc_le64, s->nc_le64);\n    atomic_fetch_add(&a->nc_le96, s->nc_le96);\n    atomic_fetch_add(&a->nc_le128, s->nc_le128);\n    atomic_fetch_add(&a->nc_gt128, s->nc_gt128);\n}"
    "/* BRAT Android stats increments use __atomic_fetch_add. */\nstatic void sd_rag_stats_merge(sd_rag_atomic_stats_t *a, const sd_rag_call_stats_t *s) {\n    __atomic_fetch_add(&a->panels, s->panels, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->cols, s->cols, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->amx_panels, s->amx_panels, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->fallback_panels, s->fallback_panels, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->build_ns, (long long)(s->build_ms * 1e6), __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->prepare_ns, (long long)(s->prepare_ms * 1e6), __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->amx_ns, (long long)(s->amx_ms * 1e6), __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->fallback_ns, (long long)(s->fallback_ms * 1e6), __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->build_bytes, s->build_bytes, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->prepared_bytes, s->prepared_bytes, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->scratch_allocs, s->scratch_allocs, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->scratch_bytes, s->scratch_bytes, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->nc_le32, s->nc_le32, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->nc_le64, s->nc_le64, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->nc_le96, s->nc_le96, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->nc_le128, s->nc_le128, __ATOMIC_SEQ_CST);\n    __atomic_fetch_add(&a->nc_gt128, s->nc_gt128, __ATOMIC_SEQ_CST);\n}"
    PURE_SD_REAPPLY_TEXT "${PURE_SD_REAPPLY_TEXT}")
string(REPLACE
    "        rs.panels = atomic_load(&job.stats.panels);\n        rs.cols = atomic_load(&job.stats.cols);\n        rs.amx_panels = atomic_load(&job.stats.amx_panels);\n        rs.fallback_panels = atomic_load(&job.stats.fallback_panels);\n        rs.build_ms = (double)atomic_load(&job.stats.build_ns) / 1e6;\n        rs.prepare_ms = (double)atomic_load(&job.stats.prepare_ns) / 1e6;\n        rs.amx_ms = (double)atomic_load(&job.stats.amx_ns) / 1e6;\n        rs.fallback_ms = (double)atomic_load(&job.stats.fallback_ns) / 1e6;\n        rs.build_bytes = atomic_load(&job.stats.build_bytes);\n        rs.prepared_bytes = atomic_load(&job.stats.prepared_bytes);\n        rs.scratch_allocs = atomic_load(&job.stats.scratch_allocs);\n        rs.scratch_bytes = atomic_load(&job.stats.scratch_bytes);"
    "        /* BRAT Android stats snapshots use __atomic_load_n. */\n        rs.panels = __atomic_load_n(&job.stats.panels, __ATOMIC_SEQ_CST);\n        rs.cols = __atomic_load_n(&job.stats.cols, __ATOMIC_SEQ_CST);\n        rs.amx_panels = __atomic_load_n(&job.stats.amx_panels, __ATOMIC_SEQ_CST);\n        rs.fallback_panels = __atomic_load_n(&job.stats.fallback_panels, __ATOMIC_SEQ_CST);\n        rs.build_ms = (double)__atomic_load_n(&job.stats.build_ns, __ATOMIC_SEQ_CST) / 1e6;\n        rs.prepare_ms = (double)__atomic_load_n(&job.stats.prepare_ns, __ATOMIC_SEQ_CST) / 1e6;\n        rs.amx_ms = (double)__atomic_load_n(&job.stats.amx_ns, __ATOMIC_SEQ_CST) / 1e6;\n        rs.fallback_ms = (double)__atomic_load_n(&job.stats.fallback_ns, __ATOMIC_SEQ_CST) / 1e6;\n        rs.build_bytes = __atomic_load_n(&job.stats.build_bytes, __ATOMIC_SEQ_CST);\n        rs.prepared_bytes = __atomic_load_n(&job.stats.prepared_bytes, __ATOMIC_SEQ_CST);\n        rs.scratch_allocs = __atomic_load_n(&job.stats.scratch_allocs, __ATOMIC_SEQ_CST);\n        rs.scratch_bytes = __atomic_load_n(&job.stats.scratch_bytes, __ATOMIC_SEQ_CST);"
    PURE_SD_REAPPLY_TEXT "${PURE_SD_REAPPLY_TEXT}")
string(REPLACE
    "        rs.nc_le32 = atomic_load(&job.stats.nc_le32);\n        rs.nc_le64 = atomic_load(&job.stats.nc_le64);\n        rs.nc_le96 = atomic_load(&job.stats.nc_le96);\n        rs.nc_le128 = atomic_load(&job.stats.nc_le128);\n        rs.nc_gt128 = atomic_load(&job.stats.nc_gt128);"
    "        rs.nc_le32 = __atomic_load_n(&job.stats.nc_le32, __ATOMIC_SEQ_CST);\n        rs.nc_le64 = __atomic_load_n(&job.stats.nc_le64, __ATOMIC_SEQ_CST);\n        rs.nc_le96 = __atomic_load_n(&job.stats.nc_le96, __ATOMIC_SEQ_CST);\n        rs.nc_le128 = __atomic_load_n(&job.stats.nc_le128, __ATOMIC_SEQ_CST);\n        rs.nc_gt128 = __atomic_load_n(&job.stats.nc_gt128, __ATOMIC_SEQ_CST);"
    PURE_SD_REAPPLY_TEXT "${PURE_SD_REAPPLY_TEXT}")
string(REPLACE "    _Atomic int next_panel;\n    _Atomic int failed;" "    /* BRAT Android ragged panel job flags use volatile storage and __atomic operations. */\n    volatile int next_panel;\n    volatile int failed;" PURE_SD_REAPPLY_TEXT "${PURE_SD_REAPPLY_TEXT}")
string(REPLACE "atomic_load(&j->failed)" "__atomic_load_n(&j->failed, __ATOMIC_SEQ_CST)" PURE_SD_REAPPLY_TEXT "${PURE_SD_REAPPLY_TEXT}")
string(REPLACE "atomic_fetch_add(&j->next_panel, 1)" "__atomic_fetch_add(&j->next_panel, 1, __ATOMIC_SEQ_CST)" PURE_SD_REAPPLY_TEXT "${PURE_SD_REAPPLY_TEXT}")
string(REPLACE "atomic_store(&j->failed, 1)" "__atomic_store_n(&j->failed, 1, __ATOMIC_SEQ_CST)" PURE_SD_REAPPLY_TEXT "${PURE_SD_REAPPLY_TEXT}")
string(REPLACE "atomic_store(&job.next_panel, 0)" "__atomic_store_n(&job.next_panel, 0, __ATOMIC_SEQ_CST)" PURE_SD_REAPPLY_TEXT "${PURE_SD_REAPPLY_TEXT}")
string(REPLACE "atomic_store(&job.failed, 0)" "__atomic_store_n(&job.failed, 0, __ATOMIC_SEQ_CST)" PURE_SD_REAPPLY_TEXT "${PURE_SD_REAPPLY_TEXT}")
string(REPLACE "atomic_load(&job.failed)" "__atomic_load_n(&job.failed, __ATOMIC_SEQ_CST)" PURE_SD_REAPPLY_TEXT "${PURE_SD_REAPPLY_TEXT}")
file(WRITE ${PURE_SD_REAPPLY_SOURCE} "${PURE_SD_REAPPLY_TEXT}")
file(READ ${PURE_SD_REAPPLY_SOURCE} PURE_SD_REAPPLY_VERIFY)
string(FIND "${PURE_SD_REAPPLY_VERIFY}" "atomic_load(&j->failed)" PURE_SD_REAPPLY_OLD_LOAD)
string(FIND "${PURE_SD_REAPPLY_VERIFY}" "atomic_store(&job.failed, 0)" PURE_SD_REAPPLY_OLD_STORE)
string(FIND "${PURE_SD_REAPPLY_VERIFY}" "atomic_fetch_add(&a->panels, s->panels)" PURE_SD_REAPPLY_OLD_STATS)
if(NOT PURE_SD_REAPPLY_OLD_LOAD EQUAL -1 OR NOT PURE_SD_REAPPLY_OLD_STORE EQUAL -1 OR NOT PURE_SD_REAPPLY_OLD_STATS EQUAL -1)
    message(FATAL_ERROR "Android Speech Decoder atomic reapply did not reach source file")
endif()

set(PURE_KERNEL_REAPPLY_SOURCE ${PURE_ROOT}/qwen_tts_kernels.c)
file(READ ${PURE_KERNEL_REAPPLY_SOURCE} PURE_KERNEL_REAPPLY_TEXT)
string(REPLACE "_Atomic int" "volatile int" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE
    "static _Atomic double g_mm_wb_t0, g_mm_wb_t1;"
    "/* BRAT Android kernel atomics use compiler builtins for job counters and timing stats. */\nstatic volatile double g_mm_wb_t0, g_mm_wb_t1;\nstatic inline double qwen_atomic_load_double(const volatile double *p) { double v; __atomic_load(p, &v, __ATOMIC_RELAXED); return v; }\nstatic inline void qwen_atomic_store_double(volatile double *p, double v) { __atomic_store(p, &v, __ATOMIC_RELAXED); }\nstatic inline int qwen_atomic_compare_exchange_double(volatile double *p, double *expected, double desired) { return __atomic_compare_exchange(p, expected, &desired, 0, __ATOMIC_RELAXED, __ATOMIC_RELAXED); }"
    PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_load_explicit(&g_mm_wb_t0, memory_order_relaxed)" "qwen_atomic_load_double(&g_mm_wb_t0)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_load_explicit(&g_mm_wb_t1, memory_order_relaxed)" "qwen_atomic_load_double(&g_mm_wb_t1)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_compare_exchange_strong_explicit(&g_mm_wb_t0, &expect, now,\n                                                memory_order_relaxed, memory_order_relaxed)" "qwen_atomic_compare_exchange_double(&g_mm_wb_t0, &expect, now)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_store_explicit(&g_mm_wb_t1, qwen_mm_now_s(), memory_order_relaxed)" "qwen_atomic_store_double(&g_mm_wb_t1, qwen_mm_now_s())" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_store_explicit(&g_mm_wb_t0, 0.0, memory_order_relaxed)" "qwen_atomic_store_double(&g_mm_wb_t0, 0.0)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_store_explicit(&g_mm_wb_t1, 0.0, memory_order_relaxed)" "qwen_atomic_store_double(&g_mm_wb_t1, 0.0)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_fetch_add(&counter, 1)" "__atomic_fetch_add(&counter, 1, __ATOMIC_SEQ_CST)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_fetch_add(&j->entered, 1)" "__atomic_fetch_add(&j->entered, 1, __ATOMIC_SEQ_CST)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_fetch_add(&j->next_panel, 1)" "__atomic_fetch_add(&j->next_panel, 1, __ATOMIC_SEQ_CST)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_fetch_add(&j->next, 1)" "__atomic_fetch_add(&j->next, 1, __ATOMIC_SEQ_CST)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_fetch_add(&j->next_block, 1)" "__atomic_fetch_add(&j->next_block, 1, __ATOMIC_SEQ_CST)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_store(&job.next_panel, 0)" "__atomic_store_n(&job.next_panel, 0, __ATOMIC_SEQ_CST)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_store(&job.entered, 0)" "__atomic_store_n(&job.entered, 0, __ATOMIC_SEQ_CST)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_store(&job.next, 0)" "__atomic_store_n(&job.next, 0, __ATOMIC_SEQ_CST)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_store(&job.next_block, 0)" "__atomic_store_n(&job.next_block, 0, __ATOMIC_SEQ_CST)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
string(REPLACE "atomic_load(&job.entered)" "__atomic_load_n(&job.entered, __ATOMIC_SEQ_CST)" PURE_KERNEL_REAPPLY_TEXT "${PURE_KERNEL_REAPPLY_TEXT}")
file(WRITE ${PURE_KERNEL_REAPPLY_SOURCE} "${PURE_KERNEL_REAPPLY_TEXT}")
file(READ ${PURE_KERNEL_REAPPLY_SOURCE} PURE_KERNEL_REAPPLY_VERIFY)
string(FIND "${PURE_KERNEL_REAPPLY_VERIFY}" "_Atomic int" PURE_KERNEL_REAPPLY_OLD_FIELD)
string(FIND "${PURE_KERNEL_REAPPLY_VERIFY}" "atomic_fetch_add(&j->entered, 1)" PURE_KERNEL_REAPPLY_OLD_FETCH)
string(FIND "${PURE_KERNEL_REAPPLY_VERIFY}" "atomic_load_explicit(&g_mm_wb_t0, memory_order_relaxed)" PURE_KERNEL_REAPPLY_OLD_DOUBLE)
if(NOT PURE_KERNEL_REAPPLY_OLD_FIELD EQUAL -1 OR NOT PURE_KERNEL_REAPPLY_OLD_FETCH EQUAL -1 OR NOT PURE_KERNEL_REAPPLY_OLD_DOUBLE EQUAL -1)
    message(FATAL_ERROR "Android Pure kernel atomic reapply did not reach source file")
endif()
message(STATUS "BRAT Android atomic source patches are reapplied and verified on every configure.")

# Android's older UAPI headers may omit runtime DOTPROD/I8MM bits. Supply the
# documented Linux arm64 values so compiled KleidiAI kernels are not silently
# disabled by feature detection.
set(PURE_KLEIDI_SOURCE ${PURE_ROOT}/qwen_tts_kleidi.c)
file(READ ${PURE_KLEIDI_SOURCE} PURE_KLEIDI_HWCAP_TEXT)
set(PURE_KLEIDI_HWCAP_MARKER "BRAT Android arm64 KleidiAI HWCAP2 definitions.")
string(FIND "${PURE_KLEIDI_HWCAP_TEXT}" "${PURE_KLEIDI_HWCAP_MARKER}" PURE_KLEIDI_HWCAP_PATCHED)
if(PURE_KLEIDI_HWCAP_PATCHED EQUAL -1)
    string(REPLACE
        "#if defined(__aarch64__) || defined(__arm__)\n#include <asm/hwcap.h>\n#endif"
        "#if (defined(__aarch64__) || defined(__arm__)) && !defined(__ANDROID__)\n#include <asm/hwcap.h>\n#endif\n#if defined(__ANDROID__) && defined(__aarch64__)\n/* ${PURE_KLEIDI_HWCAP_MARKER} */\n#ifndef HWCAP_ASIMDDP\n#define HWCAP_ASIMDDP (1UL << 20)\n#endif\n#ifndef HWCAP2_I8MM\n#define HWCAP2_I8MM (1UL << 13)\n#endif\n#ifndef AT_HWCAP2\n#define AT_HWCAP2 26\n#endif\n#endif"
        PURE_KLEIDI_HWCAP_TEXT "${PURE_KLEIDI_HWCAP_TEXT}")
    string(FIND "${PURE_KLEIDI_HWCAP_TEXT}" "${PURE_KLEIDI_HWCAP_MARKER}" PURE_KLEIDI_HWCAP_PATCHED)
    if(PURE_KLEIDI_HWCAP_PATCHED EQUAL -1)
        message(FATAL_ERROR "Failed to enable Android arm64 KleidiAI runtime feature detection")
    endif()
    file(WRITE ${PURE_KLEIDI_SOURCE} "${PURE_KLEIDI_HWCAP_TEXT}")
endif()

# Bionic exposes getauxval but not asm/hwcap.h; use the Linux arm64 UAPI
# bit assignments so runtime DOTPROD/I8MM dispatch remains enabled on A725.
set(PURE_Q8R_SOURCE ${PURE_ROOT}/qwen_tts_q8repack.c)
file(READ ${PURE_Q8R_SOURCE} PURE_Q8R_HWCAP_TEXT)
string(FIND "${PURE_Q8R_HWCAP_TEXT}" "HWCAP2_I8MM (1UL << 13)" PURE_Q8R_HWCAP_PATCHED)
if(PURE_Q8R_HWCAP_PATCHED EQUAL -1)
    string(REPLACE
        "#if defined(__aarch64__) || defined(__arm__)\n#include <asm/hwcap.h>\n#endif"
        "#if (defined(__aarch64__) || defined(__arm__)) && !defined(__ANDROID__)\n#include <asm/hwcap.h>\n#endif\n#if defined(__ANDROID__) && defined(__aarch64__)\n#ifndef HWCAP_ASIMDDP\n#define HWCAP_ASIMDDP (1UL << 20)\n#endif\n#ifndef HWCAP2_I8MM\n#define HWCAP2_I8MM (1UL << 13)\n#endif\n#ifndef AT_HWCAP2\n#define AT_HWCAP2 26\n#endif\n#endif"
        PURE_Q8R_HWCAP_TEXT "${PURE_Q8R_HWCAP_TEXT}")
    string(FIND "${PURE_Q8R_HWCAP_TEXT}" "HWCAP2_I8MM (1UL << 13)" PURE_Q8R_HWCAP_PATCHED)
    if(PURE_Q8R_HWCAP_PATCHED EQUAL -1)
        message(FATAL_ERROR "Failed to provide Android arm64 DOTPROD/I8MM HWCAP constants")
    endif()
    file(WRITE ${PURE_Q8R_SOURCE} "${PURE_Q8R_HWCAP_TEXT}")
endif()

# Keep Q8 repack's runtime NEON/DOTPROD/I8MM kernels, but remove only its
# optional GGUF-file self-test; the Android model package is Safetensors-only.
set(PURE_Q8R_SOURCE ${PURE_ROOT}/qwen_tts_q8repack.c)
set(PURE_Q8R_PATCH_MARKER "Android Safetensors-only build: GGUF-backed q8r self-test omitted.")
file(READ ${PURE_Q8R_SOURCE} PURE_Q8R_TEXT)
string(FIND "${PURE_Q8R_TEXT}" "${PURE_Q8R_PATCH_MARKER}" PURE_Q8R_PATCHED)
if(PURE_Q8R_PATCHED EQUAL -1)
    string(FIND "${PURE_Q8R_TEXT}" "#include \"ingot/gguf.h\"" PURE_Q8R_START)
    string(FIND "${PURE_Q8R_TEXT}" "static double q8r_now_ms(void)" PURE_Q8R_END)
    if(PURE_Q8R_START LESS 0 OR PURE_Q8R_END LESS 0 OR PURE_Q8R_END LESS PURE_Q8R_START)
        message(FATAL_ERROR "Failed to isolate the optional GGUF Q8-repack self-test")
    endif()
    string(SUBSTRING "${PURE_Q8R_TEXT}" 0 ${PURE_Q8R_START} PURE_Q8R_PREFIX)
    string(SUBSTRING "${PURE_Q8R_TEXT}" ${PURE_Q8R_END} -1 PURE_Q8R_SUFFIX)
    set(PURE_Q8R_TEXT "${PURE_Q8R_PREFIX}/* ${PURE_Q8R_PATCH_MARKER} */\n\n${PURE_Q8R_SUFFIX}")
    file(WRITE ${PURE_Q8R_SOURCE} "${PURE_Q8R_TEXT}")
    string(FIND "${PURE_Q8R_TEXT}" "${PURE_Q8R_PATCH_MARKER}" PURE_Q8R_PATCHED)
    if(PURE_Q8R_PATCHED EQUAL -1)
        message(FATAL_ERROR "Failed to apply the Android Safetensors-only Q8-repack patch")
    endif()
endif()

# Android defines __linux__, but Bionic does not expose the GNU cpu_set_t/
# affinity API used by Pure's optional decoder-lane pinning. That lane is not
# part of the Android execution path; keep the normal pthread pool and compile
# the affinity-only helpers out on Android.
set(PURE_THREAD_SOURCE ${PURE_ROOT}/qwen_tts_thread.c)
file(READ ${PURE_THREAD_SOURCE} PURE_THREAD_TEXT)
string(FIND "${PURE_THREAD_TEXT}" "!defined(__ANDROID__)" PURE_THREAD_PATCHED)
if(PURE_THREAD_PATCHED EQUAL -1)
    string(REPLACE
        "#if defined(__linux__)\n"
        "#if defined(__linux__) && !defined(__ANDROID__)\n"
        PURE_THREAD_TEXT "${PURE_THREAD_TEXT}")
    string(FIND "${PURE_THREAD_TEXT}" "!defined(__ANDROID__)" PURE_THREAD_PATCHED)
    if(PURE_THREAD_PATCHED EQUAL -1)
        message(FATAL_ERROR "Failed to disable the Linux-only CPU-affinity lane on Android")
    endif()
    file(WRITE ${PURE_THREAD_SOURCE} "${PURE_THREAD_TEXT}")
endif()
