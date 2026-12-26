# Patch the pinned GGML CPU MUL_MAT implementation to use EMLL SGEMM
# only for contiguous F32 x F32 matrices. All other dtypes/shapes retain GGML.
set(GGML_CPU_C_FILE "${GGML_SOURCE_DIR}/src/ggml-cpu/ggml-cpu.c")
if(NOT EXISTS "${GGML_CPU_C_FILE}")
    message(FATAL_ERROR "EMLL integration: pinned ggml-cpu.c not found: ${GGML_CPU_C_FILE}")
endif()

file(READ "${GGML_CPU_C_FILE}" GGML_CPU_C_CONTENT)
if(NOT GGML_CPU_C_CONTENT MATCHES "BRAT_EMLL_GEMM_DISPATCH")
    set(GGML_INCLUDE_ANCHOR "#include \"tiled/tiled.h\"")
    set(GGML_INCLUDE_PATCH "#include \"tiled/tiled.h\"\n#include \"Gemm.h\" // BRAT_EMLL_GEMM_DISPATCH")
    string(FIND "${GGML_CPU_C_CONTENT}" "${GGML_INCLUDE_ANCHOR}" GGML_INCLUDE_OFFSET)
    if(GGML_INCLUDE_OFFSET EQUAL -1)
        message(FATAL_ERROR "EMLL integration: ggml-cpu.c include anchor changed; refusing patch.")
    endif()
    string(REPLACE "${GGML_INCLUDE_ANCHOR}" "${GGML_INCLUDE_PATCH}" GGML_CPU_C_CONTENT "${GGML_CPU_C_CONTENT}")

    set(GGML_SELFTEST_ANCHOR [=[// Note: once we move threading into a separate C++ file]=])
    set(GGML_SELFTEST_CODE [=[
static atomic_int brat_emll_gemm_state = ATOMIC_VAR_INIT(0);

static int brat_emll_gemm_selftest(void) {
    const float a[6] = { 1.0f, 2.0f, 3.0f, 4.0f, 5.0f, 6.0f }; // row-major 2x3
    const float b[6] = { 7.0f, 9.0f, 11.0f, 8.0f, 10.0f, 12.0f }; // column-major 3x2
    float c[4] = { 0.0f, 0.0f, 0.0f, 0.0f }; // column-major 2x2
    const int rc = sgemm(1, 0, a, b, c, 2, 2, 3, 0.0f, 1);
    if (rc != 0) return 0;
    return fabsf(c[0] - 58.0f) < 0.0001f &&
           fabsf(c[1] - 139.0f) < 0.0001f &&
           fabsf(c[2] - 64.0f) < 0.0001f &&
           fabsf(c[3] - 154.0f) < 0.0001f;
}

]=])
    string(FIND "${GGML_CPU_C_CONTENT}" "${GGML_SELFTEST_ANCHOR}" GGML_SELFTEST_OFFSET)
    if(GGML_SELFTEST_OFFSET EQUAL -1)
        message(FATAL_ERROR "EMLL integration: self-test insertion anchor changed; refusing patch.")
    endif()
    string(REPLACE "${GGML_SELFTEST_ANCHOR}" "${GGML_SELFTEST_CODE}\n${GGML_SELFTEST_ANCHOR}" GGML_CPU_C_CONTENT "${GGML_CPU_C_CONTENT}")

    set(GGML_MUL_MAT_ANCHOR "    // TODO: a more efficient F16 x F16 path can be used here if ggml_prec_get_src(dst, 1) allows converting src1 to F16")
    set(GGML_EMLL_DISPATCH [=[
    // BRAT_EMLL_GEMM_DISPATCH:
    // GGML src0 [K,M] is row-major MxK; src1 [K,N] is column-major KxN;
    // EMLL writes column-major MxN, matching GGML dst [M,N] byte layout.
    // No physical transpose or intermediate copy is required.
    if (!params->use_ref &&
        src0->type == GGML_TYPE_F32 &&
        src1->type == GGML_TYPE_F32 &&
        dst->type == GGML_TYPE_F32 &&
        ggml_is_contiguous(src0) &&
        ggml_is_contiguous(src1) &&
        nb01 == (size_t) ne00 * sizeof(float) &&
        nb11 == (size_t) ne10 * sizeof(float) &&
        nb0  == sizeof(float) &&\n        nb1  == (size_t) ne0  * sizeof(float) &&
        ne0 == ne01 && ne1 == ne11 && ne2 == ne12 && ne3 == ne13 &&\n        ne00 == ne10 &&\n        ne00 > 0 && ne01 > 0 && ne11 > 0 &&
        ne02 > 0 && ne03 > 0 &&
        ne12 % ne02 == 0 && ne13 % ne03 == 0 &&
        ne00 <= UINT32_MAX && ne01 <= UINT32_MAX && ne11 <= UINT32_MAX) {
        int emll_state = atomic_load_explicit(&brat_emll_gemm_state, memory_order_acquire);
        if (emll_state == 0) {
            if (ith == 0) {
                emll_state = brat_emll_gemm_selftest() ? 1 : -1;
                atomic_store_explicit(&brat_emll_gemm_state, emll_state, memory_order_release);
                GGML_LOG_INFO("[BRAT_EMLL_SELFTEST] status=%s layout=row-major-A,column-major-B,column-major-C\\n",
                    emll_state == 1 ? "PASS" : "FAIL_FALLBACK_GGML");
            }
            ggml_barrier(params->threadpool);
            emll_state = atomic_load_explicit(&brat_emll_gemm_state, memory_order_acquire);
        }
        if (emll_state == 1) {
            const int64_t emll_r2 = ne12 / ne02;
            const int64_t emll_r3 = ne13 / ne03;
            // Partition output columns across GGML's existing workers. Each EMLL
            // call is serial (one thread), so no nested thread pool is created.
            const int64_t emll_n_start = (ne11 * ith) / nth;
            const int64_t emll_n_end = (ne11 * (ith + 1)) / nth;
            if (emll_n_start < emll_n_end) {
                for (int64_t emll_i13 = 0; emll_i13 < ne13; ++emll_i13) {
                    for (int64_t emll_i12 = 0; emll_i12 < ne12; ++emll_i12) {
                        const float * emll_a = (const float *) (
                            (const char *) src0->data +
                            (emll_i12 / emll_r2) * nb02 +
                            (emll_i13 / emll_r3) * nb03);
                        const float * emll_b = (const float *) (
                            (const char *) src1->data +
                            emll_i12 * nb12 +
                            emll_i13 * nb13 +
                            emll_n_start * nb11);
                        float * emll_c = (float *) (
                            (char *) dst->data +
                            emll_i12 * nb2 +
                            emll_i13 * nb3 +
                            emll_n_start * nb1);
                        const int emll_rc = sgemm(
                            1, 0,
                            emll_a, emll_b, emll_c,
                            (uint32_t) ne01,
                            (uint32_t) (emll_n_end - emll_n_start),
                            (uint32_t) ne00,
                            0.0f,
                            1);
                        GGML_ASSERT(emll_rc == 0);
                    }
                }
            }
            if (ith == 0) {
                GGML_LOG_INFO(
                    "[BRAT_EMLL_GEMM] kernel=sgemm dtype=f32 m=%lld n=%lld k=%lld batches=%lld ggml_threads=%d emll_threads_per_call=1 openmp_build=%d\\n",
                    (long long) ne01, (long long) ne11, (long long) ne00,
                    (long long) (ne12 * ne13), nth,
                    (int) BRAT_EMLL_OPENMP_ENABLED);
            }
            ggml_barrier(params->threadpool);
            ggml_compute_forward_mul_mat_scale(params, dst);
            return;
        }
    }
]=])

    string(FIND "${GGML_CPU_C_CONTENT}" "${GGML_MUL_MAT_ANCHOR}" GGML_MUL_MAT_OFFSET)
    if(GGML_MUL_MAT_OFFSET EQUAL -1)
        message(FATAL_ERROR "EMLL integration: pinned MUL_MAT anchor changed; refusing patch.")
    endif()
    string(REPLACE "${GGML_MUL_MAT_ANCHOR}" "${GGML_EMLL_DISPATCH}\n${GGML_MUL_MAT_ANCHOR}" GGML_CPU_C_CONTENT "${GGML_CPU_C_CONTENT}")
    file(WRITE "${GGML_CPU_C_FILE}" "${GGML_CPU_C_CONTENT}")
endif()
