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
static int brat_emll_gemm_state = 0;

static int brat_emll_gemm_selftest(void) {
    // Non-square, odd-tail matrix test. Exercise the exact mixed layouts used
    // by GGML: A row-major MxK, B column-major KxN, C column-major MxN.
    // Also reproduce BRAT's four-worker output-column partitioning.
    enum { M = 5, N = 7, K = 3, THREADS = 4 };
    float a[M * K];
    float b[K * N];
    float c[M * N];
    float c_initial[M * N];
    float expected[M * N];
    for (int m = 0; m < M; ++m) {
        for (int k = 0; k < K; ++k) {
            a[m * K + k] = (float) ((m + 1) * 3 - k * 2) * 0.125f;
        }
    }
    for (int n = 0; n < N; ++n) {
        for (int k = 0; k < K; ++k) {
            b[n * K + k] = (float) ((n + 2) * (k + 1) - 4) * 0.0625f;
        }
        for (int m = 0; m < M; ++m) {
            const int idx = n * M + m;
            c_initial[idx] = (float) (idx % 9 - 4) * 0.03125f;
            c[idx] = c_initial[idx];
        }
    }

    for (int ith = 0; ith < THREADS; ++ith) {
        const int n_start = (N * ith) / THREADS;
        const int n_end = (N * (ith + 1)) / THREADS;
        if (n_start == n_end) continue;
        const int rc = sgemm(1, 0,
            a, b + n_start * K, c + n_start * M,
            M, n_end - n_start, K, 0.25f, 1);
        if (rc != 0) return 0;
    }

    double sum_sq = 0.0;
    float max_abs = 0.0f;
    float max_rel = 0.0f;
    int mismatches = 0;
    for (int n = 0; n < N; ++n) {
        for (int m = 0; m < M; ++m) {
            float dot = 0.0f;
            for (int k = 0; k < K; ++k) {
                dot += a[m * K + k] * b[n * K + k];
            }
            const int idx = n * M + m;
            expected[idx] = dot + 0.25f * c_initial[idx];
            const float diff = fabsf(c[idx] - expected[idx]);
            const float denom = fmaxf(fabsf(expected[idx]), 1.0e-6f);
            const float rel = diff / denom;
            if (diff > max_abs) max_abs = diff;
            if (rel > max_rel) max_rel = rel;
            sum_sq += (double) diff * (double) diff;
            if (diff > 1.0e-5f && rel > 1.0e-5f) ++mismatches;
        }
    }
    const float rms = (float) sqrt(sum_sq / (double) (M * N));
    const int pass = max_abs <= 1.0e-5f && mismatches == 0;
    GGML_LOG_INFO(
        "[BRAT_EMLL_LAYOUT_TEST] status=%s m=%d n=%d k=%d partitions=%d max_abs=%g max_rel=%g rms=%g mismatches=%d beta=0.25\n",
        pass ? "PASS" : "FAIL", M, N, K, THREADS,
        max_abs, max_rel, rms, mismatches);
    return pass;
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
        nb0  == sizeof(float) &&
        nb1  == (size_t) ne0  * sizeof(float) &&
        ne0 == ne01 && ne1 == ne11 && ne2 == ne12 && ne3 == ne13 &&
        ne00 == ne10 &&
        ne00 > 0 && ne01 > 0 && ne11 > 0 &&
        ne02 > 0 && ne03 > 0 &&
        ne12 % ne02 == 0 && ne13 % ne03 == 0 &&
        ne00 <= UINT32_MAX && ne01 <= UINT32_MAX && ne11 <= UINT32_MAX) {
        int emll_state = brat_emll_gemm_state;
        if (emll_state == 0) {
            if (ith == 0) {
                emll_state = brat_emll_gemm_selftest() ? 1 : -1;
                brat_emll_gemm_state = emll_state;
                GGML_LOG_INFO("[BRAT_EMLL_SELFTEST] status=%s layout=row-major-A,column-major-B,column-major-C\n",
                    emll_state == 1 ? "PASS" : "FAIL_FALLBACK_GGML");
            }
            ggml_barrier(params->threadpool);
            emll_state = brat_emll_gemm_state;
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

                        // BRAT_EMLL_MATMUL_TRACE: diagnostic-only scalar reference
                        // over the exact EMLL inputs and output. This deliberately
                        // costs extra CPU and is not a performance benchmark.
                        double brat_sq_error = 0.0;
                        float brat_max_abs = 0.0f;
                        float brat_max_rel = 0.0f;
                        float brat_ref_min = INFINITY;
                        float brat_ref_max = -INFINITY;
                        float brat_out_min = INFINITY;
                        float brat_out_max = -INFINITY;
                        uint64_t brat_mismatch_1e6 = 0;
                        uint64_t brat_mismatch_1e5 = 0;
                        uint64_t brat_checked = 0;
                        for (int64_t brat_n = 0; brat_n < emll_n_end - emll_n_start; ++brat_n) {
                            for (int64_t brat_m = 0; brat_m < ne01; ++brat_m) {
                                float brat_ref = 0.0f;
                                for (int64_t brat_k = 0; brat_k < ne00; ++brat_k) {
                                    brat_ref += emll_a[brat_m * ne00 + brat_k] *
                                        emll_b[brat_n * ne00 + brat_k];
                                }
                                const float brat_out = emll_c[brat_n * ne01 + brat_m];
                                const float brat_abs = fabsf(brat_out - brat_ref);
                                const float brat_rel = brat_abs / fmaxf(fabsf(brat_ref), 1.0e-12f);
                                if (brat_abs > brat_max_abs) brat_max_abs = brat_abs;
                                if (brat_rel > brat_max_rel) brat_max_rel = brat_rel;
                                if (brat_ref < brat_ref_min) brat_ref_min = brat_ref;
                                if (brat_ref > brat_ref_max) brat_ref_max = brat_ref;
                                if (brat_out < brat_out_min) brat_out_min = brat_out;
                                if (brat_out > brat_out_max) brat_out_max = brat_out;
                                if (brat_abs > 1.0e-6f) ++brat_mismatch_1e6;
                                if (brat_abs > 1.0e-5f) ++brat_mismatch_1e5;
                                brat_sq_error += (double) brat_abs * (double) brat_abs;
                                ++brat_checked;
                            }
                        }
                        const float brat_rms = brat_checked > 0
                            ? (float) sqrt(brat_sq_error / (double) brat_checked) : 0.0f;
                        GGML_LOG_INFO(
                            "[BRAT_EMLL_MATMUL_TRACE] node=%s src0=%s src1=%s ith=%d/%d batch=%lld,%lld src0_shape=[%lld,%lld,%lld,%lld] src1_shape=[%lld,%lld,%lld,%lld] dst_shape=[%lld,%lld,%lld,%lld] m=%lld n=%lld k=%lld n_part=[%lld,%lld) rc=%d "
                            "strides=nb01:%zu,nb11:%zu,nb1:%zu,nb02:%zu,nb03:%zu,nb12:%zu,nb13:%zu,nb2:%zu,nb3:%zu "
                            "checked=%llu max_abs=%g max_rel=%g rms=%g gt1e6=%llu gt1e5=%llu "
                            "ref_range=[%g,%g] out_range=[%g,%g] "
                            "A0=%g,%g,%g,%g B0=%g,%g,%g,%g C0=%g,%g,%g,%g\n",
                            dst->name, src0->name, src1->name, ith, nth,
                            (long long) emll_i12, (long long) emll_i13,
                            (long long) src0->ne[0], (long long) src0->ne[1], (long long) src0->ne[2], (long long) src0->ne[3],
                            (long long) src1->ne[0], (long long) src1->ne[1], (long long) src1->ne[2], (long long) src1->ne[3],
                            (long long) dst->ne[0], (long long) dst->ne[1], (long long) dst->ne[2], (long long) dst->ne[3],
                            (long long) ne01, (long long) (emll_n_end - emll_n_start),
                            (long long) ne00, (long long) emll_n_start, (long long) emll_n_end, emll_rc,
                            (size_t) nb01, (size_t) nb11, (size_t) nb1,
                            (size_t) nb02, (size_t) nb03, (size_t) nb12,
                            (size_t) nb13, (size_t) nb2, (size_t) nb3,
                            (unsigned long long) brat_checked, brat_max_abs, brat_max_rel,
                            brat_rms, (unsigned long long) brat_mismatch_1e6,
                            (unsigned long long) brat_mismatch_1e5,
                            brat_ref_min, brat_ref_max, brat_out_min, brat_out_max,
                            emll_a[0], emll_a[(ne01 * ne00 > 1) ? 1 : 0],
                            emll_a[(ne01 * ne00 > 2) ? 2 : 0],
                            emll_a[(ne01 * ne00 > 3) ? 3 : 0],
                            emll_b[0], emll_b[((emll_n_end - emll_n_start) * ne00 > 1) ? 1 : 0],
                            emll_b[((emll_n_end - emll_n_start) * ne00 > 2) ? 2 : 0],
                            emll_b[((emll_n_end - emll_n_start) * ne00 > 3) ? 3 : 0],
                            emll_c[0], emll_c[((emll_n_end - emll_n_start) * ne01 > 1) ? 1 : 0],
                            emll_c[((emll_n_end - emll_n_start) * ne01 > 2) ? 2 : 0],
                            emll_c[((emll_n_end - emll_n_start) * ne01 > 3) ? 3 : 0]);
                    }
                }
            }
            if (ith == 0) {
                GGML_LOG_INFO(
                    "[BRAT_EMLL_GEMM] kernel=sgemm dtype=f32 m=%lld n=%lld k=%lld batches=%lld ggml_threads=%d emll_threads_per_call=1 openmp_build=%d\n",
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
