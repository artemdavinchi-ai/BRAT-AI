# BRAT_GEMM_TRACE_V1: opt-in, per-worker tracing of the DAC CONV_2D -> GEMM path.
# Applied after apply_qwen_diagnostics.cmake; reuses its codec-stage activation gate.

set(BRAT_GEMM_OPS_CPP "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ops.cpp")
file(READ "${BRAT_GEMM_OPS_CPP}" BRAT_GEMM_OPS_SOURCE)
if(NOT BRAT_GEMM_OPS_SOURCE MATCHES "BRAT_GEMM_TRACE_V1")
    set(BRAT_GEMM_INCLUDE_OLD [=[
#include "ggml-cpu-impl.h"
]=])
    set(BRAT_GEMM_INCLUDE_NEW [=[
#include "ggml-cpu-impl.h"
#include <sched.h>
]=])
    string(FIND "${BRAT_GEMM_OPS_SOURCE}" "${BRAT_GEMM_INCLUDE_OLD}" BRAT_GEMM_INCLUDE_OFFSET)
    if(BRAT_GEMM_INCLUDE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: ops.cpp profiler include anchor changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_INCLUDE_OLD}" "${BRAT_GEMM_INCLUDE_NEW}" BRAT_GEMM_OPS_SOURCE "${BRAT_GEMM_OPS_SOURCE}")

    set(BRAT_GEMM_TLS_OLD [=[
static void ggml_call_mul_mat(ggml_type src0_type, ggml_type src1_type, const ggml_compute_params * params, int64_t m, int64_t n, int64_t k,
]=])
    set(BRAT_GEMM_TLS_NEW [=[
/* BRAT_GEMM_TRACE_V1 */
static thread_local int64_t brat_gemm_batch_index = -1;

static void ggml_call_mul_mat(ggml_type src0_type, ggml_type src1_type, const ggml_compute_params * params, int64_t m, int64_t n, int64_t k,
]=])
    string(FIND "${BRAT_GEMM_OPS_SOURCE}" "${BRAT_GEMM_TLS_OLD}" BRAT_GEMM_TLS_OFFSET)
    if(BRAT_GEMM_TLS_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: ggml_call_mul_mat declaration changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_TLS_OLD}" "${BRAT_GEMM_TLS_NEW}" BRAT_GEMM_OPS_SOURCE "${BRAT_GEMM_OPS_SOURCE}")

    set(BRAT_GEMM_CALL_OLD [=[
    ggml_compute_forward_mul_mat(params, &dst);
]=])
    set(BRAT_GEMM_CALL_NEW [=[
    const bool brat_gemm_profile = ggml_cpu_brat_codec_profile_active(params);
    const uint64_t brat_gemm_start_us = brat_gemm_profile ? ggml_time_us() : 0;
    const int brat_gemm_cpu_start = brat_gemm_profile ? sched_getcpu() : -1;
    if (brat_gemm_profile && params->ith == 0) {
        GGML_LOG_INFO("[BRAT_GEMM_CALL] stage=dac batch=%lld m=%lld n=%lld k=%lld src0_type=%s src1_type=%s dst_type=f32 nth=%d wsize=%zu\n",
            (long long) brat_gemm_batch_index, (long long) m, (long long) n, (long long) k,
            ggml_type_name(src0_type), ggml_type_name(src1_type), params->nth, params->wsize);
    }
    ggml_compute_forward_mul_mat(params, &dst);
    if (brat_gemm_profile) {
        const uint64_t brat_gemm_end_us = ggml_time_us();
        const int brat_gemm_cpu_end = sched_getcpu();
        GGML_LOG_INFO("[BRAT_GEMM_WORKER] stage=dac batch=%lld ith=%d nth=%d cpu_start=%d cpu_end=%d start_us=%llu end_us=%llu elapsed_us=%llu\n",
            (long long) brat_gemm_batch_index, params->ith, params->nth,
            brat_gemm_cpu_start, brat_gemm_cpu_end,
            (unsigned long long) brat_gemm_start_us,
            (unsigned long long) brat_gemm_end_us,
            (unsigned long long) (brat_gemm_end_us - brat_gemm_start_us));
    }
]=])
    string(FIND "${BRAT_GEMM_OPS_SOURCE}" "${BRAT_GEMM_CALL_OLD}" BRAT_GEMM_CALL_OFFSET)
    if(BRAT_GEMM_CALL_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: nested GEMM call anchor changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_CALL_OLD}" "${BRAT_GEMM_CALL_NEW}" BRAT_GEMM_OPS_SOURCE "${BRAT_GEMM_OPS_SOURCE}")

    set(BRAT_GEMM_BATCH_OLD [=[
        ggml_call_mul_mat(kernel_type, GGML_TYPE_F32, params, patch_n_in_batch, oc, knl_n_total, tmp, knl_data, gemm_output);
]=])
    set(BRAT_GEMM_BATCH_NEW [=[
        brat_gemm_batch_index = batch_i;
        ggml_call_mul_mat(kernel_type, GGML_TYPE_F32, params, patch_n_in_batch, oc, knl_n_total, tmp, knl_data, gemm_output);
        brat_gemm_batch_index = -1;
]=])
    string(FIND "${BRAT_GEMM_OPS_SOURCE}" "${BRAT_GEMM_BATCH_OLD}" BRAT_GEMM_BATCH_OFFSET)
    if(BRAT_GEMM_BATCH_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: DAC Conv2D batch call anchor changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_BATCH_OLD}" "${BRAT_GEMM_BATCH_NEW}" BRAT_GEMM_OPS_SOURCE "${BRAT_GEMM_OPS_SOURCE}")

    file(WRITE "${BRAT_GEMM_OPS_CPP}" "${BRAT_GEMM_OPS_SOURCE}")
endif()

set(BRAT_GEMM_CPU_CPP "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu.c")
file(READ "${BRAT_GEMM_CPU_CPP}" BRAT_GEMM_CPU_SOURCE)
if(NOT BRAT_GEMM_CPU_SOURCE MATCHES "BRAT_GEMM_KERNEL_TRACE_V1")
    # Restrict replacements to ggml_compute_forward_mul_mat; similar pack code
    # exists in other operators and must not receive GEMM-only instrumentation.
    set(BRAT_GEMM_FUNC_START "void ggml_compute_forward_mul_mat(")
    set(BRAT_GEMM_FUNC_END "// ggml_compute_forward_mul_mat_id")
    string(FIND "${BRAT_GEMM_CPU_SOURCE}" "${BRAT_GEMM_FUNC_START}" BRAT_GEMM_FUNC_START_OFFSET)
    string(FIND "${BRAT_GEMM_CPU_SOURCE}" "${BRAT_GEMM_FUNC_END}" BRAT_GEMM_FUNC_END_OFFSET)
    if(BRAT_GEMM_FUNC_START_OFFSET EQUAL -1 OR BRAT_GEMM_FUNC_END_OFFSET EQUAL -1 OR BRAT_GEMM_FUNC_END_OFFSET LESS BRAT_GEMM_FUNC_START_OFFSET)
        message(FATAL_ERROR "BRAT GEMM trace: could not isolate ggml_compute_forward_mul_mat.")
    endif()
    math(EXPR BRAT_GEMM_FUNC_LENGTH "${BRAT_GEMM_FUNC_END_OFFSET} - ${BRAT_GEMM_FUNC_START_OFFSET}")
    string(SUBSTRING "${BRAT_GEMM_CPU_SOURCE}" ${BRAT_GEMM_FUNC_START_OFFSET} ${BRAT_GEMM_FUNC_LENGTH} BRAT_GEMM_FUNC_SOURCE)
    set(BRAT_GEMM_CPU_PROLOGUE_OLD [=[
    const struct ggml_tensor * src0 = dst->src[0];
    const struct ggml_tensor * src1 = dst->src[1];

    const int32_t hint = ggml_get_op_params_i32(dst, 1);
]=])
    set(BRAT_GEMM_CPU_PROLOGUE_NEW [=[
    const struct ggml_tensor * src0 = dst->src[0];
    const struct ggml_tensor * src1 = dst->src[1];

    /* BRAT_GEMM_KERNEL_TRACE_V1 */
    const bool brat_gemm_profile = ggml_cpu_brat_codec_profile_active(params);
    const uint64_t brat_gemm_worker_start_us = brat_gemm_profile ? ggml_time_us() : 0;

    const int32_t hint = ggml_get_op_params_i32(dst, 1);
]=])
    string(FIND "${BRAT_GEMM_FUNC_SOURCE}" "${BRAT_GEMM_CPU_PROLOGUE_OLD}" BRAT_GEMM_CPU_PROLOGUE_OFFSET)
    if(BRAT_GEMM_CPU_PROLOGUE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: ggml_compute_forward_mul_mat prologue changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_CPU_PROLOGUE_OLD}" "${BRAT_GEMM_CPU_PROLOGUE_NEW}" BRAT_GEMM_CPU_SOURCE "${BRAT_GEMM_FUNC_SOURCE}")

    set(BRAT_GEMM_TILED_OLD [=[
    // If tiled is supported, it will execute the full op here and we return
    if (ggml_compute_forward_mul_mat_tiled(params, dst)) {
        ggml_compute_forward_mul_mat_scale(params, dst);
        return;
    }
]=])
    set(BRAT_GEMM_TILED_NEW [=[
    // If tiled is supported, it will execute the full op here and we return
    if (ggml_compute_forward_mul_mat_tiled(params, dst)) {
        if (brat_gemm_profile && params->ith == 0) {
            GGML_LOG_INFO("[BRAT_GEMM_KERNEL] route=tiled src0_type=%s src1_type=%s dst_type=%s src0=[%lld,%lld,%lld,%lld] src1=[%lld,%lld,%lld,%lld] dst=[%lld,%lld,%lld,%lld] nth=%d wsize=%zu\n",
                ggml_type_name(src0->type), ggml_type_name(src1->type), ggml_type_name(dst->type),
                (long long) src0->ne[0], (long long) src0->ne[1], (long long) src0->ne[2], (long long) src0->ne[3],
                (long long) src1->ne[0], (long long) src1->ne[1], (long long) src1->ne[2], (long long) src1->ne[3],
                (long long) dst->ne[0], (long long) dst->ne[1], (long long) dst->ne[2], (long long) dst->ne[3],
                params->nth, params->wsize);
        }
        ggml_compute_forward_mul_mat_scale(params, dst);
        if (brat_gemm_profile) {
            const uint64_t brat_gemm_end_us = ggml_time_us();
            GGML_LOG_INFO("[BRAT_GEMM_TASKS] route=tiled ith=%d nth=%d chunks=backend_managed dot_us=backend_managed total_us=%llu\n",
                params->ith, params->nth,
                (unsigned long long) (brat_gemm_end_us - brat_gemm_worker_start_us));
        }
        return;
    }
]=])
    string(FIND "${BRAT_GEMM_FUNC_SOURCE}" "${BRAT_GEMM_TILED_OLD}" BRAT_GEMM_TILED_OFFSET)
    if(BRAT_GEMM_TILED_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: tiled dispatch anchor changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_TILED_OLD}" "${BRAT_GEMM_TILED_NEW}" BRAT_GEMM_CPU_SOURCE "${BRAT_GEMM_FUNC_SOURCE}")

    set(BRAT_GEMM_KERNEL_OLD [=[
    int64_t           const vec_dot_num_rows = type_traits_cpu[src0->type].nrows;

    // TODO: a more efficient F16 x F16 path can be used here if ggml_prec_get_src(dst, 1) allows converting src1 to F16
]=])
    set(BRAT_GEMM_KERNEL_NEW [=[
    int64_t           const vec_dot_num_rows = type_traits_cpu[src0->type].nrows;

    if (brat_gemm_profile && ith == 0) {
        GGML_LOG_INFO("[BRAT_GEMM_KERNEL] route=ggml_vec_dot src0_type=%s src1_type=%s dst_type=%s vec_dot_type=%s vec_dot_num_rows=%lld src0=[%lld,%lld,%lld,%lld] src1=[%lld,%lld,%lld,%lld] dst=[%lld,%lld,%lld,%lld] use_ref=%d wsize=%zu\n",
            ggml_type_name(src0->type), ggml_type_name(src1->type), ggml_type_name(dst->type),
            ggml_type_name(vec_dot_type), (long long) vec_dot_num_rows,
            (long long) ne00, (long long) ne01, (long long) ne02, (long long) ne03,
            (long long) ne10, (long long) ne11, (long long) ne12, (long long) ne13,
            (long long) ne0, (long long) ne1, (long long) ne2, (long long) ne3,
            params->use_ref ? 1 : 0, params->wsize);
    }

    // TODO: a more efficient F16 x F16 path can be used here if ggml_prec_get_src(dst, 1) allows converting src1 to F16
]=])
    string(FIND "${BRAT_GEMM_FUNC_SOURCE}" "${BRAT_GEMM_KERNEL_OLD}" BRAT_GEMM_KERNEL_OFFSET)
    if(BRAT_GEMM_KERNEL_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: vec_dot kernel descriptor anchor changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_KERNEL_OLD}" "${BRAT_GEMM_KERNEL_NEW}" BRAT_GEMM_CPU_SOURCE "${BRAT_GEMM_FUNC_SOURCE}")

    set(BRAT_GEMM_PACK_OLD [=[
    if (src1->type != vec_dot_type) {
        char * wdata = params->wdata;
]=])
    set(BRAT_GEMM_PACK_NEW [=[
    const uint64_t brat_gemm_pack_start_us = brat_gemm_profile ? ggml_time_us() : 0;
    if (src1->type != vec_dot_type) {
        char * wdata = params->wdata;
]=])
    string(FIND "${BRAT_GEMM_FUNC_SOURCE}" "${BRAT_GEMM_PACK_OLD}" BRAT_GEMM_PACK_OFFSET)
    if(BRAT_GEMM_PACK_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: input-pack start anchor changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_PACK_OLD}" "${BRAT_GEMM_PACK_NEW}" BRAT_GEMM_CPU_SOURCE "${BRAT_GEMM_FUNC_SOURCE}")

    set(BRAT_GEMM_PACK_END_OLD [=[
    }

    if (ith == 0) {
        // Every thread starts at ith, so the first unprocessed chunk is nth.  This save a bit of coordination right at the start.
]=])
    set(BRAT_GEMM_PACK_END_NEW [=[
    }
    const uint64_t brat_gemm_pack_us = brat_gemm_profile ? ggml_time_us() - brat_gemm_pack_start_us : 0;
    if (brat_gemm_profile) {
        GGML_LOG_INFO("[BRAT_GEMM_PACK] ith=%d nth=%d converted=%d duration_us=%llu\n",
            ith, nth, src1->type != vec_dot_type ? 1 : 0,
            (unsigned long long) brat_gemm_pack_us);
    }

    if (ith == 0) {
        // Every thread starts at ith, so the first unprocessed chunk is nth.  This save a bit of coordination right at the start.
]=])
    string(FIND "${BRAT_GEMM_FUNC_SOURCE}" "${BRAT_GEMM_PACK_END_OLD}" BRAT_GEMM_PACK_END_OFFSET)
    if(BRAT_GEMM_PACK_END_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: input-pack end anchor changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_PACK_END_OLD}" "${BRAT_GEMM_PACK_END_NEW}" BRAT_GEMM_CPU_SOURCE "${BRAT_GEMM_FUNC_SOURCE}")

    set(BRAT_GEMM_BARRIER_OLD [=[
    ggml_barrier(params->threadpool);

#if GGML_USE_LLAMAFILE
]=])
    set(BRAT_GEMM_BARRIER_NEW [=[
    const uint64_t brat_gemm_pack_barrier_start_us = brat_gemm_profile ? ggml_time_us() : 0;
    ggml_barrier(params->threadpool);
    if (brat_gemm_profile) {
        GGML_LOG_INFO("[BRAT_GEMM_SYNC] phase=after_pack ith=%d nth=%d wait_us=%llu\n",
            ith, nth, (unsigned long long) (ggml_time_us() - brat_gemm_pack_barrier_start_us));
    }

#if GGML_USE_LLAMAFILE
]=])
    string(FIND "${BRAT_GEMM_FUNC_SOURCE}" "${BRAT_GEMM_BARRIER_OLD}" BRAT_GEMM_BARRIER_OFFSET)
    if(BRAT_GEMM_BARRIER_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: post-pack barrier anchor changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_BARRIER_OLD}" "${BRAT_GEMM_BARRIER_NEW}" BRAT_GEMM_CPU_SOURCE "${BRAT_GEMM_FUNC_SOURCE}")

    set(BRAT_GEMM_PLAN_OLD [=[
    const int64_t dr1 = (nr1 + nchunk1 - 1) / nchunk1;

    // The first chunk comes from our thread_id, the rest will get auto-assigned.
]=])
    set(BRAT_GEMM_PLAN_NEW [=[
    const int64_t dr1 = (nr1 + nchunk1 - 1) / nchunk1;

    if (brat_gemm_profile && ith == 0) {
        GGML_LOG_INFO("[BRAT_GEMM_PLAN] route=ggml_vec_dot chunk_size=%d nchunk0=%lld nchunk1=%lld total_chunks=%lld dr0=%lld dr1=%lld nth=%d numa=%d\n",
            chunk_size, (long long) nchunk0, (long long) nchunk1,
            (long long) (nchunk0 * nchunk1), (long long) dr0, (long long) dr1,
            nth, ggml_is_numa() ? 1 : 0);
    }

    uint64_t brat_gemm_dot_us = 0;
    uint32_t brat_gemm_chunk_count = 0;

    // The first chunk comes from our thread_id, the rest will get auto-assigned.
]=])
    string(FIND "${BRAT_GEMM_FUNC_SOURCE}" "${BRAT_GEMM_PLAN_OLD}" BRAT_GEMM_PLAN_OFFSET)
    if(BRAT_GEMM_PLAN_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: chunk-plan anchor changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_PLAN_OLD}" "${BRAT_GEMM_PLAN_NEW}" BRAT_GEMM_CPU_SOURCE "${BRAT_GEMM_FUNC_SOURCE}")

    set(BRAT_GEMM_CHUNK_OLD [=[
        ggml_compute_forward_mul_mat_one_chunk(params, dst, src0->type, num_rows_per_vec_dot, ir0_start, ir0_end, ir1_start, ir1_end);

        if (nth >= nchunk0 * nchunk1) {
]=])
    set(BRAT_GEMM_CHUNK_NEW [=[
        const uint64_t brat_gemm_chunk_start_us = brat_gemm_profile ? ggml_time_us() : 0;
        ggml_compute_forward_mul_mat_one_chunk(params, dst, src0->type, num_rows_per_vec_dot, ir0_start, ir0_end, ir1_start, ir1_end);
        if (brat_gemm_profile) {
            brat_gemm_dot_us += ggml_time_us() - brat_gemm_chunk_start_us;
            brat_gemm_chunk_count++;
        }

        if (nth >= nchunk0 * nchunk1) {
]=])
    string(FIND "${BRAT_GEMM_FUNC_SOURCE}" "${BRAT_GEMM_CHUNK_OLD}" BRAT_GEMM_CHUNK_OFFSET)
    if(BRAT_GEMM_CHUNK_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: per-chunk dot call anchor changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_CHUNK_OLD}" "${BRAT_GEMM_CHUNK_NEW}" BRAT_GEMM_CPU_SOURCE "${BRAT_GEMM_FUNC_SOURCE}")

    set(BRAT_GEMM_TASKS_OLD [=[
    ggml_compute_forward_mul_mat_scale(params, dst);
}

// ggml_compute_forward_mul_mat_id
]=])
    set(BRAT_GEMM_TASKS_NEW [=[
    if (brat_gemm_profile) {
        const uint64_t brat_gemm_worker_end_us = ggml_time_us();
        GGML_LOG_INFO("[BRAT_GEMM_TASKS] route=ggml_vec_dot ith=%d nth=%d chunks=%u pack_us=%llu dot_us=%llu total_us=%llu\n",
            ith, nth, brat_gemm_chunk_count,
            (unsigned long long) brat_gemm_pack_us,
            (unsigned long long) brat_gemm_dot_us,
            (unsigned long long) (brat_gemm_worker_end_us - brat_gemm_worker_start_us));
    }
    ggml_compute_forward_mul_mat_scale(params, dst);
}

// ggml_compute_forward_mul_mat_id
]=])
    string(FIND "${BRAT_GEMM_FUNC_SOURCE}" "${BRAT_GEMM_TASKS_OLD}" BRAT_GEMM_TASKS_OFFSET)
    if(BRAT_GEMM_TASKS_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM trace: worker task summary anchor changed.")
    endif()
    string(REPLACE "${BRAT_GEMM_TASKS_OLD}" "${BRAT_GEMM_TASKS_NEW}" BRAT_GEMM_CPU_SOURCE "${BRAT_GEMM_FUNC_SOURCE}")

    string(SUBSTRING "${BRAT_GEMM_CPU_SOURCE}" 0 ${BRAT_GEMM_FUNC_START_OFFSET} BRAT_GEMM_CPU_PREFIX)
    string(SUBSTRING "${BRAT_GEMM_CPU_SOURCE}" ${BRAT_GEMM_FUNC_END_OFFSET} -1 BRAT_GEMM_CPU_SUFFIX)
    set(BRAT_GEMM_CPU_SOURCE "${BRAT_GEMM_CPU_PREFIX}${BRAT_GEMM_FUNC_SOURCE}${BRAT_GEMM_CPU_SUFFIX}")
    file(WRITE "${BRAT_GEMM_CPU_CPP}" "${BRAT_GEMM_CPU_SOURCE}")
endif()
