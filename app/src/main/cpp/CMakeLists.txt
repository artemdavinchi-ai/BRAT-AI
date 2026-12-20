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
    ${CMAKE_CURRENT_BINARY_DIR}
)
target_link_libraries(brat_pure PRIVATE brat_ingot Threads::Threads m log)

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
