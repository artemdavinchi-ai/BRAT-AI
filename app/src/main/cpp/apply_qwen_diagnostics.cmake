# Applies BRAT-only profiling instrumentation to the pinned qwentts.cpp/GGML checkout.
# This runs at configure time and is safe on repeated CMake configuration.

set(BRAT_CODEC_CPP "${qwentts_source_SOURCE_DIR}/src/pipeline-codec.cpp")
set(BRAT_GGML_CPU_CPP "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu.c")
set(BRAT_KLEIDIAI_CPP "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/kleidiai/kleidiai.cpp")

file(READ "${BRAT_CODEC_CPP}" BRAT_CODEC_SOURCE)
if(NOT BRAT_CODEC_SOURCE MATCHES "brat_codec_stage_quantizer")
    set(BRAT_CODEC_OLD [=[
    struct ggml_tensor * h = quant_decode(gctx, &pc->qdec, codes_in);                            // [512, T] C-first
    h                      = ggml_cont(gctx, ggml_transpose(gctx, h));                           // [T, 512] T-first
    h                      = qwen_causal_conv1d(gctx, pc->pre_conv_w, pc->pre_conv_b, h, 3, 1);  // [T, 1024] T-first
    h                      = ggml_cont(gctx, ggml_transpose(gctx, h));                           // [1024, T] C-first
    h                      = tok_trans_forward(gctx, &pc->transformer, h, positions, mask);      // [1024, T]
    h                      = ggml_cont(gctx, ggml_transpose(gctx, h));                           // [T, 1024] T-first
    h                      = upsample_stage_forward(gctx, &pc->upsample, h);                     // [T*4, 1024]
    h                      = dac_decoder_forward(gctx, &pc->dac, h);                             // [T*1920, 1]
    h                      = ggml_clamp(gctx, h, -1.0f, 1.0f);
]=])
    set(BRAT_CODEC_NEW [=[
    struct ggml_tensor * h = quant_decode(gctx, &pc->qdec, codes_in);                            // [512, T] C-first
    ggml_set_name(h, "brat_codec_stage_quantizer");
    h                      = ggml_cont(gctx, ggml_transpose(gctx, h));                           // [T, 512] T-first
    h                      = qwen_causal_conv1d(gctx, pc->pre_conv_w, pc->pre_conv_b, h, 3, 1);  // [T, 1024] T-first
    ggml_set_name(h, "brat_codec_stage_preconv");
    h                      = ggml_cont(gctx, ggml_transpose(gctx, h));                           // [1024, T] C-first
    h                      = tok_trans_forward(gctx, &pc->transformer, h, positions, mask);      // [1024, T]
    ggml_set_name(h, "brat_codec_stage_transformer");
    h                      = ggml_cont(gctx, ggml_transpose(gctx, h));                           // [T, 1024] T-first
    h                      = upsample_stage_forward(gctx, &pc->upsample, h);                     // [T*4, 1024]
    ggml_set_name(h, "brat_codec_stage_upsample");
    h                      = dac_decoder_forward(gctx, &pc->dac, h);                             // [T*1920, 1]
    ggml_set_name(h, "brat_codec_stage_dac");
    h                      = ggml_clamp(gctx, h, -1.0f, 1.0f);
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_CODEC_OLD}" BRAT_CODEC_OFFSET)
    if(BRAT_CODEC_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned pipeline-codec.cpp graph-build block changed.")
    endif()
    string(REPLACE "${BRAT_CODEC_OLD}" "${BRAT_CODEC_NEW}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")
endif()

if(NOT BRAT_CODEC_SOURCE MATCHES "BRAT_CODEC_PHASE_TIMING")
    set(BRAT_CODEC_TIMER_ANCHOR [=[
    // Persistent arena: identical slice widths rebuild every node at
]=])
    set(BRAT_CODEC_TIMER_INSERT [=[
    // BRAT_CODEC_PHASE_TIMING: host-side decode phases, enabled only for diagnostic runs.
    Timer codec_total_timer;
    Timer codec_phase_timer;
    double codec_build_ms = 0.0;
    double codec_alloc_ms = 0.0;
    double codec_upload_ms = 0.0;
    double codec_compute_ms = 0.0;
    double codec_readback_ms = 0.0;

    // Persistent arena: identical slice widths rebuild every node at
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_CODEC_TIMER_ANCHOR}" BRAT_CODEC_TIMER_OFFSET)
    if(BRAT_CODEC_TIMER_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned codec decode prologue changed.")
    endif()
    string(REPLACE "${BRAT_CODEC_TIMER_ANCHOR}" "${BRAT_CODEC_TIMER_INSERT}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")

    set(BRAT_CODEC_BUILD_ANCHOR [=[
    ggml_build_forward_expand(graph, h);

    ggml_backend_sched_reset(pc->sched);
]=])
    set(BRAT_CODEC_BUILD_INSERT [=[
    ggml_build_forward_expand(graph, h);
    codec_build_ms = codec_phase_timer.ms();
    codec_phase_timer.reset();

    ggml_backend_sched_reset(pc->sched);
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_CODEC_BUILD_ANCHOR}" BRAT_CODEC_BUILD_OFFSET)
    if(BRAT_CODEC_BUILD_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned graph-build boundary changed.")
    endif()
    string(REPLACE "${BRAT_CODEC_BUILD_ANCHOR}" "${BRAT_CODEC_BUILD_INSERT}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")

    set(BRAT_CODEC_ALLOC_ANCHOR [=[
    }

    // Upload inputs
]=])
    set(BRAT_CODEC_ALLOC_INSERT [=[
    }
    codec_alloc_ms = codec_phase_timer.ms();
    codec_phase_timer.reset();

    // Upload inputs
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_CODEC_ALLOC_ANCHOR}" BRAT_CODEC_ALLOC_OFFSET)
    if(BRAT_CODEC_ALLOC_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned scheduler allocation boundary changed.")
    endif()
    string(REPLACE "${BRAT_CODEC_ALLOC_ANCHOR}" "${BRAT_CODEC_ALLOC_INSERT}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")

    set(BRAT_CODEC_UPLOAD_ANCHOR [=[
    ggml_backend_tensor_set(mask, mask_buf.data(), 0, mask_buf.size() * sizeof(float));

    // Compute
]=])
    set(BRAT_CODEC_UPLOAD_INSERT [=[
    ggml_backend_tensor_set(mask, mask_buf.data(), 0, mask_buf.size() * sizeof(float));
    codec_upload_ms = codec_phase_timer.ms();
    codec_phase_timer.reset();

    // Compute
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_CODEC_UPLOAD_ANCHOR}" BRAT_CODEC_UPLOAD_OFFSET)
    if(BRAT_CODEC_UPLOAD_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned input-upload boundary changed.")
    endif()
    string(REPLACE "${BRAT_CODEC_UPLOAD_ANCHOR}" "${BRAT_CODEC_UPLOAD_INSERT}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")

    set(BRAT_CODEC_COMPUTE_ANCHOR [=[
    }

    // Fetch audio output. The arena and the sched allocation persist
]=])
    set(BRAT_CODEC_COMPUTE_INSERT [=[
    }
    codec_compute_ms = codec_phase_timer.ms();
    codec_phase_timer.reset();

    // Fetch audio output. The arena and the sched allocation persist
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_CODEC_COMPUTE_ANCHOR}" BRAT_CODEC_COMPUTE_OFFSET)
    if(BRAT_CODEC_COMPUTE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned graph-compute boundary changed.")
    endif()
    string(REPLACE "${BRAT_CODEC_COMPUTE_ANCHOR}" "${BRAT_CODEC_COMPUTE_INSERT}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")

    set(BRAT_CODEC_READBACK_ANCHOR [=[
    ggml_backend_tensor_get(h, audio.data(), 0, (size_t) n_samples * sizeof(float));
    return audio;
]=])
    set(BRAT_CODEC_READBACK_INSERT [=[
    ggml_backend_tensor_get(h, audio.data(), 0, (size_t) n_samples * sizeof(float));
    codec_readback_ms = codec_phase_timer.ms();
    const char * codec_profile_env = std::getenv("BRAT_QWEN_CODEC_PROFILE");
    if (codec_profile_env != nullptr && codec_profile_env[0] == '1') {
        qt_log(QT_LOG_INFO,
               "[CodecPerf] build=%.3fms alloc=%.3fms upload=%.3fms graph=%.3fms readback=%.3fms total=%.3fms",
               codec_build_ms, codec_alloc_ms, codec_upload_ms, codec_compute_ms,
               codec_readback_ms, codec_total_timer.ms());
    }
    return audio;
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_CODEC_READBACK_ANCHOR}" BRAT_CODEC_READBACK_OFFSET)
    if(BRAT_CODEC_READBACK_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned PCM readback boundary changed.")
    endif()
    string(REPLACE "${BRAT_CODEC_READBACK_ANCHOR}" "${BRAT_CODEC_READBACK_INSERT}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")
endif()

if(NOT BRAT_CODEC_SOURCE MATCHES "BRAT_CODEC_STREAM_STAGE_MARKERS")
    set(BRAT_STREAM_GRAPH_OLD [=[
    struct ggml_tensor * h = quant_decode_stream_batch(gctx, &pc->qdec, codes_in);  // [512, T, M] C-first
    h                      = ggml_cont(gctx, ggml_transpose(gctx, h));              // [T, 512, M] T-first
    h = qwen_causal_conv1d_stream(gctx, gf, pc->pre_conv_w, pc->pre_conv_b, h, 3, 1, slice(pc->stream_pre_conv));
    h = ggml_cont(gctx, ggml_transpose(gctx, h));                                   // [1024, T, M] C-first
    h = tok_trans_forward_stream_span(gctx, gf, &pc->transformer, h, pos_in, mask_in, rows_in, kv, set0, M);
    h = ggml_cont(gctx, ggml_transpose(gctx, h));                                   // [T, 1024, M] T-first
    h = upsample_stage_forward_stream(gctx, gf, &pc->upsample, h, &up_sl);
    h = dac_decoder_forward_stream(gctx, gf, &pc->dac, h, &dac_sl);
    h = ggml_clamp(gctx, h, -1.0f, 1.0f);
]=])
    set(BRAT_STREAM_GRAPH_NEW [=[
    // BRAT_CODEC_STREAM_STAGE_MARKERS
    struct ggml_tensor * h = quant_decode_stream_batch(gctx, &pc->qdec, codes_in);  // [512, T, M] C-first
    ggml_set_name(h, "brat_codec_stage_quantizer");
    h                      = ggml_cont(gctx, ggml_transpose(gctx, h));              // [T, 512, M] T-first
    h = qwen_causal_conv1d_stream(gctx, gf, pc->pre_conv_w, pc->pre_conv_b, h, 3, 1, slice(pc->stream_pre_conv));
    ggml_set_name(h, "brat_codec_stage_preconv");
    h = ggml_cont(gctx, ggml_transpose(gctx, h));                                   // [1024, T, M] C-first
    h = tok_trans_forward_stream_span(gctx, gf, &pc->transformer, h, pos_in, mask_in, rows_in, kv, set0, M);
    ggml_set_name(h, "brat_codec_stage_transformer");
    h = ggml_cont(gctx, ggml_transpose(gctx, h));                                   // [T, 1024, M] T-first
    h = upsample_stage_forward_stream(gctx, gf, &pc->upsample, h, &up_sl);
    ggml_set_name(h, "brat_codec_stage_upsample");
    h = dac_decoder_forward_stream(gctx, gf, &pc->dac, h, &dac_sl);
    ggml_set_name(h, "brat_codec_stage_dac");
    h = ggml_clamp(gctx, h, -1.0f, 1.0f);
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_STREAM_GRAPH_OLD}" BRAT_STREAM_GRAPH_OFFSET)
    if(BRAT_STREAM_GRAPH_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned streaming graph module chain changed.")
    endif()
    string(REPLACE "${BRAT_STREAM_GRAPH_OLD}" "${BRAT_STREAM_GRAPH_NEW}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")
endif()

if(NOT BRAT_CODEC_SOURCE MATCHES "BRAT_CODEC_STREAM_PHASE_TIMING")
    set(BRAT_STREAM_PROLOGUE_OLD [=[
    const int ring = CODEC_STREAM_RING;

    ggml_backend_tensor_set(sg->codes, codes, 0, (size_t) T * (size_t) K * (size_t) M * sizeof(int32_t));
]=])
    set(BRAT_STREAM_PROLOGUE_NEW [=[
    const int ring = CODEC_STREAM_RING;

    // BRAT_CODEC_STREAM_PHASE_TIMING: per-chunk host/compute breakdown.
    Timer codec_stream_total_timer;
    Timer codec_stream_phase_timer;
    double codec_stream_upload_ms = 0.0;
    double codec_stream_compute_ms = 0.0;

    ggml_backend_tensor_set(sg->codes, codes, 0, (size_t) T * (size_t) K * (size_t) M * sizeof(int32_t));
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_STREAM_PROLOGUE_OLD}" BRAT_STREAM_PROLOGUE_OFFSET)
    if(BRAT_STREAM_PROLOGUE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned streaming decode prologue changed.")
    endif()
    string(REPLACE "${BRAT_STREAM_PROLOGUE_OLD}" "${BRAT_STREAM_PROLOGUE_NEW}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")

    set(BRAT_STREAM_UPLOAD_OLD [=[
    ggml_backend_tensor_set(sg->mask, sg->mask_buf.data(), 0, sg->mask_buf.size() * sizeof(float));

    enum ggml_status st = ggml_backend_graph_compute(pc->backend, sg->gf);
]=])
    set(BRAT_STREAM_UPLOAD_NEW [=[
    ggml_backend_tensor_set(sg->mask, sg->mask_buf.data(), 0, sg->mask_buf.size() * sizeof(float));
    codec_stream_upload_ms = codec_stream_phase_timer.ms();
    codec_stream_phase_timer.reset();

    enum ggml_status st = ggml_backend_graph_compute(pc->backend, sg->gf);
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_STREAM_UPLOAD_OLD}" BRAT_STREAM_UPLOAD_OFFSET)
    if(BRAT_STREAM_UPLOAD_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned stream input upload boundary changed.")
    endif()
    string(REPLACE "${BRAT_STREAM_UPLOAD_OLD}" "${BRAT_STREAM_UPLOAD_NEW}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")

    set(BRAT_STREAM_COMPUTE_OLD [=[
    }

    const size_t lane_samples = (size_t) T * (size_t) TOKENIZER_HOP_LENGTH;
]=])
    set(BRAT_STREAM_COMPUTE_NEW [=[
    }
    codec_stream_compute_ms = codec_stream_phase_timer.ms();
    codec_stream_phase_timer.reset();

    const size_t lane_samples = (size_t) T * (size_t) TOKENIZER_HOP_LENGTH;
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_STREAM_COMPUTE_OLD}" BRAT_STREAM_COMPUTE_OFFSET)
    if(BRAT_STREAM_COMPUTE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned stream graph-compute boundary changed.")
    endif()
    string(REPLACE "${BRAT_STREAM_COMPUTE_OLD}" "${BRAT_STREAM_COMPUTE_NEW}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")

    set(BRAT_STREAM_RETURN_OLD [=[
    }
    return true;
}

bool pipeline_codec_decode_stream_batch]=])
    set(BRAT_STREAM_RETURN_NEW [=[
    }
    const char * stream_profile_env = std::getenv("BRAT_QWEN_CODEC_PROFILE");
    if (stream_profile_env != nullptr && stream_profile_env[0] == '1') {
        qt_log(QT_LOG_INFO,
               "[CodecStreamPerf] T=%d M=%d upload=%.3fms graph=%.3fms readback=%.3fms total=%.3fms",
               T, M, codec_stream_upload_ms, codec_stream_compute_ms,
               codec_stream_phase_timer.ms(), codec_stream_total_timer.ms());
    }
    return true;
}

bool pipeline_codec_decode_stream_batch]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_STREAM_RETURN_OLD}" BRAT_STREAM_RETURN_OFFSET)
    if(BRAT_STREAM_RETURN_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned stream decode return boundary changed.")
    endif()
    string(REPLACE "${BRAT_STREAM_RETURN_OLD}" "${BRAT_STREAM_RETURN_NEW}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")
endif()

file(WRITE "${BRAT_CODEC_CPP}" "${BRAT_CODEC_SOURCE}")

# Profile the three internal phases of every codec CONV_2D node. This separates
# patch gathering (im2col), GEMM, and output scatter without changing math.
set(BRAT_GGML_OPS_CPP "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ops.cpp")
file(READ "${BRAT_GGML_OPS_CPP}" BRAT_GGML_OPS_SOURCE)
if(NOT BRAT_GGML_OPS_SOURCE MATCHES "BRAT_CONV_PHASE_PROFILE")
    set(BRAT_OPS_INCLUDE_OLD [=[
#include "ggml-cpu.h"
]=])
    set(BRAT_OPS_INCLUDE_NEW [=[
#include "ggml-cpu.h"
#include "ggml-cpu-impl.h"
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_OPS_INCLUDE_OLD}" BRAT_OPS_INCLUDE_OFFSET)
    if(BRAT_OPS_INCLUDE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT conv profiler: pinned ops.cpp include block changed.")
    endif()
    string(REPLACE "${BRAT_OPS_INCLUDE_OLD}" "${BRAT_OPS_INCLUDE_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")

    set(BRAT_OPS_PROFILE_ANCHOR [=[
    const int64_t patch_total     = dst->ne[3] * dst_w * dst_h;
]=])
    set(BRAT_OPS_PROFILE_INSERT [=[
    const int64_t patch_total     = dst->ne[3] * dst_w * dst_h;

    // BRAT_CONV_PHASE_PROFILE: isolate im2col gather, GEMM, and output scatter.
    const bool brat_conv_profile = ggml_cpu_brat_codec_profile_active(params);
    const int64_t brat_conv_total_start = brat_conv_profile ? ggml_time_us() : 0;
    uint64_t brat_conv_gather_us = 0;
    uint64_t brat_conv_gemm_us = 0;
    uint64_t brat_conv_scatter_us = 0;
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_OPS_PROFILE_ANCHOR}" BRAT_OPS_PROFILE_OFFSET)
    if(BRAT_OPS_PROFILE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT conv profiler: pinned CONV_2D setup block changed.")
    endif()
    string(REPLACE "${BRAT_OPS_PROFILE_ANCHOR}" "${BRAT_OPS_PROFILE_INSERT}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")

    set(BRAT_OPS_GATHER_OLD [=[
        //im2col for a patch
        for (int64_t p = patch_start; p < patch_end; ++p) {
]=])
    set(BRAT_OPS_GATHER_NEW [=[
        const int64_t brat_gather_start = brat_conv_profile ? ggml_time_us() : 0;
        //im2col for a patch
        for (int64_t p = patch_start; p < patch_end; ++p) {
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_OPS_GATHER_OLD}" BRAT_OPS_GATHER_OFFSET)
    if(BRAT_OPS_GATHER_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT conv profiler: pinned CONV_2D gather loop changed.")
    endif()
    string(REPLACE "${BRAT_OPS_GATHER_OLD}" "${BRAT_OPS_GATHER_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")

    set(BRAT_OPS_GEMM_OLD [=[
        ggml_barrier(params->threadpool);

        float * gemm_output = (float *) ((char *) tmp + patches_per_batch * knl_n * sizeof(float));
]=])
    set(BRAT_OPS_GEMM_NEW [=[
        ggml_barrier(params->threadpool);
        if (brat_conv_profile && params->ith == 0) {
            brat_conv_gather_us += (uint64_t) (ggml_time_us() - brat_gather_start);
        }
        const int64_t brat_gemm_start = brat_conv_profile ? ggml_time_us() : 0;

        float * gemm_output = (float *) ((char *) tmp + patches_per_batch * knl_n * sizeof(float));
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_OPS_GEMM_OLD}" BRAT_OPS_GEMM_OFFSET)
    if(BRAT_OPS_GEMM_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT conv profiler: pinned CONV_2D GEMM boundary changed.")
    endif()
    string(REPLACE "${BRAT_OPS_GEMM_OLD}" "${BRAT_OPS_GEMM_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")

    set(BRAT_OPS_SCATTER_OLD [=[
        ggml_barrier(params->threadpool);


        //permute back [OC, N, OH, OW] to [N, OC, OH, OW]
]=])
    set(BRAT_OPS_SCATTER_NEW [=[
        ggml_barrier(params->threadpool);
        if (brat_conv_profile && params->ith == 0) {
            brat_conv_gemm_us += (uint64_t) (ggml_time_us() - brat_gemm_start);
        }
        const int64_t brat_scatter_start = brat_conv_profile ? ggml_time_us() : 0;

        //permute back [OC, N, OH, OW] to [N, OC, OH, OW]
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_OPS_SCATTER_OLD}" BRAT_OPS_SCATTER_OFFSET)
    if(BRAT_OPS_SCATTER_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT conv profiler: pinned CONV_2D scatter boundary changed.")
    endif()
    string(REPLACE "${BRAT_OPS_SCATTER_OLD}" "${BRAT_OPS_SCATTER_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")

    set(BRAT_OPS_RETURN_OLD [=[
        }
    }
}

void ggml_compute_forward_conv_2d(
]=])
    set(BRAT_OPS_RETURN_NEW [=[
        }
        if (brat_conv_profile) {
            ggml_barrier(params->threadpool);
            if (params->ith == 0) {
                brat_conv_scatter_us += (uint64_t) (ggml_time_us() - brat_scatter_start);
            }
        }
    }

    if (brat_conv_profile && params->ith == 0) {
        GGML_LOG_INFO("[BRAT_CONV_PROFILE] kernel=%s src=[%lld,%lld,%lld,%lld] dst=[%lld,%lld,%lld,%lld] kernel=[%lld,%lld,%lld,%lld] threads=%d patches=%lld batches=%lld gather_us=%llu gemm_us=%llu scatter_us=%llu total_us=%llu\n",
            ggml_type_name(kernel_type),
            (long long) src->ne[0], (long long) src->ne[1], (long long) src->ne[2], (long long) src->ne[3],
            (long long) dst->ne[0], (long long) dst->ne[1], (long long) dst->ne[2], (long long) dst->ne[3],
            (long long) kernel->ne[0], (long long) kernel->ne[1], (long long) kernel->ne[2], (long long) kernel->ne[3],
            params->nth, (long long) patch_total, (long long) batch_n,
            (unsigned long long) brat_conv_gather_us,
            (unsigned long long) brat_conv_gemm_us,
            (unsigned long long) brat_conv_scatter_us,
            (unsigned long long) (ggml_time_us() - brat_conv_total_start));
    }
}

void ggml_compute_forward_conv_2d(
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_OPS_RETURN_OLD}" BRAT_OPS_RETURN_OFFSET)
    if(BRAT_OPS_RETURN_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT conv profiler: pinned CONV_2D return boundary changed.")
    endif()
    string(REPLACE "${BRAT_OPS_RETURN_OLD}" "${BRAT_OPS_RETURN_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")
    file(WRITE "${BRAT_GGML_OPS_CPP}" "${BRAT_GGML_OPS_SOURCE}")
endif()

set(BRAT_GGML_CPU_IMPL_H "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu-impl.h")
file(READ "${BRAT_GGML_CPU_IMPL_H}" BRAT_GGML_CPU_IMPL_SOURCE)
if(NOT BRAT_GGML_CPU_IMPL_SOURCE MATCHES "ggml_cpu_brat_codec_profile_active")
    set(BRAT_CPU_IMPL_ANCHOR [=[
    bool use_ref;
};
]=])
    set(BRAT_CPU_IMPL_INSERT [=[
    bool use_ref;
};

bool ggml_cpu_brat_codec_profile_active(const struct ggml_compute_params * params);
]=])
    string(FIND "${BRAT_GGML_CPU_IMPL_SOURCE}" "${BRAT_CPU_IMPL_ANCHOR}" BRAT_CPU_IMPL_OFFSET)
    if(BRAT_CPU_IMPL_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned ggml compute params declaration changed.")
    endif()
    string(REPLACE "${BRAT_CPU_IMPL_ANCHOR}" "${BRAT_CPU_IMPL_INSERT}" BRAT_GGML_CPU_IMPL_SOURCE "${BRAT_GGML_CPU_IMPL_SOURCE}")
    file(WRITE "${BRAT_GGML_CPU_IMPL_H}" "${BRAT_GGML_CPU_IMPL_SOURCE}")
endif()

file(READ "${BRAT_GGML_CPU_CPP}" BRAT_GGML_CPU_SOURCE)
if(NOT BRAT_GGML_CPU_SOURCE MATCHES "brat_codec_op_us")
    set(BRAT_TP_OLD [=[
    int32_t      prio;        // Scheduling priority
    uint32_t     poll;        // Polling level (0 - no polling)

    enum ggml_status ec;
]=])
    set(BRAT_TP_NEW [=[
    int32_t      prio;        // Scheduling priority
    uint32_t     poll;        // Polling level (0 - no polling)

    bool         brat_codec_profile;
    uint64_t     brat_codec_op_us[6][GGML_OP_COUNT];
    uint32_t     brat_codec_op_count[6][GGML_OP_COUNT];

    enum ggml_status ec;
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_TP_OLD}" BRAT_TP_OFFSET)
    if(BRAT_TP_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned ggml threadpool layout changed.")
    endif()
    string(REPLACE "${BRAT_TP_OLD}" "${BRAT_TP_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    set(BRAT_CPU_PROFILE_ACCESSOR_OLD [=[
    enum ggml_status ec;
};

// Per-thread state
]=])
    set(BRAT_CPU_PROFILE_ACCESSOR_NEW [=[
    enum ggml_status ec;
};

bool ggml_cpu_brat_codec_profile_active(const struct ggml_compute_params * params) {
    return params != NULL && params->threadpool != NULL &&
        ((const struct ggml_threadpool *) params->threadpool)->brat_codec_profile;
}

// Per-thread state
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_CPU_PROFILE_ACCESSOR_OLD}" BRAT_CPU_PROFILE_ACCESSOR_OFFSET)
    if(BRAT_CPU_PROFILE_ACCESSOR_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned ggml threadpool/accessor insertion point changed.")
    endif()
    string(REPLACE "${BRAT_CPU_PROFILE_ACCESSOR_OLD}" "${BRAT_CPU_PROFILE_ACCESSOR_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    set(BRAT_PARAMS_OLD [=[
        /*.use_ref    =*/ cplan->use_ref,
    };

#ifdef GGML_USE_OPENMP
]=])
    set(BRAT_PARAMS_NEW [=[
        /*.use_ref    =*/ cplan->use_ref,
    };

    int brat_codec_stage = 0;
#ifdef GGML_USE_OPENMP
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_PARAMS_OLD}" BRAT_PARAMS_OFFSET)
    if(BRAT_PARAMS_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned ggml compute params block changed.")
    endif()
    string(REPLACE "${BRAT_PARAMS_OLD}" "${BRAT_PARAMS_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    set(BRAT_LOOP_OLD [=[
        if (node_n + 1 < cgraph->n_nodes) {
            ggml_barrier(state->threadpool);
        }
    }
]=])
    set(BRAT_LOOP_NEW [=[
        if (node_n + 1 < cgraph->n_nodes) {
            ggml_barrier(state->threadpool);
        }

        if (state->ith == 0 && tp->brat_codec_profile) {
            const uint64_t elapsed_us = ggml_time_us() - brat_codec_op_start_us;
            if (brat_codec_stage >= 0 && brat_codec_stage < 6 && node->op < GGML_OP_COUNT) {
                tp->brat_codec_op_us[brat_codec_stage][node->op] += elapsed_us;
                tp->brat_codec_op_count[brat_codec_stage][node->op]++;
            }
            if (strcmp(node->name, "brat_codec_stage_quantizer") == 0) {
                brat_codec_stage = 1;
            } else if (strcmp(node->name, "brat_codec_stage_preconv") == 0) {
                brat_codec_stage = 2;
            } else if (strcmp(node->name, "brat_codec_stage_transformer") == 0) {
                brat_codec_stage = 3;
            } else if (strcmp(node->name, "brat_codec_stage_upsample") == 0) {
                brat_codec_stage = 4;
            } else if (strcmp(node->name, "brat_codec_stage_dac") == 0) {
                brat_codec_stage = 5;
            }
        }
    }
]=])
    set(BRAT_LOOP_NEW [=[
        if (node_n + 1 < cgraph->n_nodes) {
            ggml_barrier(state->threadpool);
        }

        if (state->ith == 0 && tp->brat_codec_profile) {
            const uint64_t elapsed_us = ggml_time_us() - brat_codec_op_start_us;
            if (brat_codec_stage >= 0 && brat_codec_stage < 6 && node->op < GGML_OP_COUNT) {
                tp->brat_codec_op_us[brat_codec_stage][node->op] += elapsed_us;
                tp->brat_codec_op_count[brat_codec_stage][node->op]++;
            }
            if (strcmp(node->name, "brat_codec_stage_quantizer") == 0) {
                brat_codec_stage = 1;
            } else if (strcmp(node->name, "brat_codec_stage_preconv") == 0) {
                brat_codec_stage = 2;
            } else if (strcmp(node->name, "brat_codec_stage_transformer") == 0) {
                brat_codec_stage = 3;
            } else if (strcmp(node->name, "brat_codec_stage_upsample") == 0) {
                brat_codec_stage = 4;
            } else if (strcmp(node->name, "brat_codec_stage_dac") == 0) {
                brat_codec_stage = 5;
            }
        }
    }
]=])
    # Insert the operation timer immediately before dispatch.
    set(BRAT_DISPATCH_OLD [=[
        // TODO: move fused-op detection into ggml_graph_plan so fusion decisions are made once at planning time
]=])
    set(BRAT_DISPATCH_NEW [=[
        const uint64_t brat_codec_op_start_us =
            (state->ith == 0 && tp->brat_codec_profile) ? ggml_time_us() : 0;
        // TODO: move fused-op detection into ggml_graph_plan so fusion decisions are made once at planning time
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_DISPATCH_OLD}" BRAT_DISPATCH_OFFSET)
    if(BRAT_DISPATCH_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned ggml node-dispatch block changed.")
    endif()
    string(REPLACE "${BRAT_DISPATCH_OLD}" "${BRAT_DISPATCH_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_LOOP_OLD}" BRAT_LOOP_OFFSET)
    if(BRAT_LOOP_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned ggml node-loop barrier changed.")
    endif()
    string(REPLACE "${BRAT_LOOP_OLD}" "${BRAT_LOOP_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    set(BRAT_GRAPH_SETUP_OLD [=[
        threadpool->ec               = GGML_STATUS_SUCCESS;
    }

#ifdef GGML_USE_OPENMP
]=])
    set(BRAT_GRAPH_SETUP_NEW [=[
        threadpool->ec               = GGML_STATUS_SUCCESS;
    }

    threadpool->brat_codec_profile = false;
    const char * brat_codec_profile_env = getenv("BRAT_QWEN_CODEC_PROFILE");
    if (brat_codec_profile_env != NULL && brat_codec_profile_env[0] == '1') {
        for (int i = 0; i < cgraph->n_nodes; ++i) {
            if (strncmp(cgraph->nodes[i]->name, "brat_codec_stage_", 17) == 0) {
                threadpool->brat_codec_profile = true;
                break;
            }
        }
    }
    memset(threadpool->brat_codec_op_us, 0, sizeof(threadpool->brat_codec_op_us));
    memset(threadpool->brat_codec_op_count, 0, sizeof(threadpool->brat_codec_op_count));

#ifdef GGML_USE_OPENMP
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_GRAPH_SETUP_OLD}" BRAT_GRAPH_SETUP_OFFSET)
    if(BRAT_GRAPH_SETUP_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned ggml graph setup block changed.")
    endif()
    string(REPLACE "${BRAT_GRAPH_SETUP_OLD}" "${BRAT_GRAPH_SETUP_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    set(BRAT_REPORT_OLD [=[
    enum ggml_status ret = threadpool->ec;

    if (disposable_threadpool) {
]=])
    set(BRAT_REPORT_NEW [=[
    enum ggml_status ret = threadpool->ec;

    if (threadpool->brat_codec_profile) {
        static const char * stage_names[6] = {
            "quantizer", "preconv", "transformer", "upsample", "dac", "post"
        };
        for (int stage = 0; stage < 6; ++stage) {
            for (int op = 0; op < GGML_OP_COUNT; ++op) {
                const uint32_t count = threadpool->brat_codec_op_count[stage][op];
                if (count != 0) {
                    GGML_LOG_INFO("[BRAT_CODEC_PROFILE] stage=%s op=%s count=%u total_us=%llu\n",
                        stage_names[stage], ggml_op_name((enum ggml_op) op), count,
                        (unsigned long long) threadpool->brat_codec_op_us[stage][op]);
                }
            }
        }
    }

    if (disposable_threadpool) {
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_REPORT_OLD}" BRAT_REPORT_OFFSET)
    if(BRAT_REPORT_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned ggml graph return block changed.")
    endif()
    string(REPLACE "${BRAT_REPORT_OLD}" "${BRAT_REPORT_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    file(WRITE "${BRAT_GGML_CPU_CPP}" "${BRAT_GGML_CPU_SOURCE}")
endif()

file(READ "${BRAT_KLEIDIAI_CPP}" BRAT_KLEIDIAI_SOURCE)
if(NOT BRAT_KLEIDIAI_SOURCE MATCHES "BRAT_KLEIDIAI_HIT")
    set(BRAT_KAI_OLD [=[
    bool compute_forward(struct ggml_compute_params * params, struct ggml_tensor * dst) override {
        if (dst->op == GGML_OP_MUL_MAT) {
            if (dst->src[0]->type == GGML_TYPE_Q4_0 || dst->src[0]->type == GGML_TYPE_Q4_K ||
                dst->src[0]->type == GGML_TYPE_Q8_0 || dst->src[0]->type == GGML_TYPE_Q6_K) {
                return compute_forward_qx(params, dst);
            } else if (dst->src[0]->type == GGML_TYPE_F32) {
                return compute_forward_f32(params, dst);
            } else if (dst->src[0]->type == GGML_TYPE_F16) {
                return compute_forward_fp16(params, dst);
            }
        }
        return false;
    }
]=])
    set(BRAT_KAI_NEW [=[
    bool compute_forward(struct ggml_compute_params * params, struct ggml_tensor * dst) override {
        bool handled = false;
        if (dst->op == GGML_OP_MUL_MAT) {
            if (dst->src[0]->type == GGML_TYPE_Q4_0 || dst->src[0]->type == GGML_TYPE_Q4_K ||
                dst->src[0]->type == GGML_TYPE_Q8_0 || dst->src[0]->type == GGML_TYPE_Q6_K) {
                handled = compute_forward_qx(params, dst);
            } else if (dst->src[0]->type == GGML_TYPE_F32) {
                handled = compute_forward_f32(params, dst);
            } else if (dst->src[0]->type == GGML_TYPE_F16) {
                handled = compute_forward_fp16(params, dst);
            }
        }
        if (handled && params->ith == 0 && ggml_cpu_brat_codec_profile_active(params)) {
            GGML_LOG_INFO("[BRAT_KLEIDIAI_HIT] op=%s weight_type=%s\n",
                ggml_op_name(dst->op), ggml_type_name(dst->src[0]->type));
        }
        return handled;
    }
]=])
    string(FIND "${BRAT_KLEIDIAI_SOURCE}" "${BRAT_KAI_OLD}" BRAT_KAI_OFFSET)
    if(BRAT_KAI_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec profiler: pinned KleidiAI dispatch block changed.")
    endif()
    string(REPLACE "${BRAT_KAI_OLD}" "${BRAT_KAI_NEW}" BRAT_KLEIDIAI_SOURCE "${BRAT_KLEIDIAI_SOURCE}")
    file(WRITE "${BRAT_KLEIDIAI_CPP}" "${BRAT_KLEIDIAI_SOURCE}")
endif()

# Experimental ARMv8.2 FP16-vector F16 x F32 dot path.
# It is opt-in for diagnostic synthesis only; the stock GGML path remains the default.
set(BRAT_GGML_VEC_CPP "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/vec.cpp")
file(READ "${BRAT_GGML_VEC_CPP}" BRAT_GGML_VEC_SOURCE)
if(NOT BRAT_GGML_VEC_SOURCE MATCHES "BRAT_ARM_F16F32_KERNEL")
    set(BRAT_VEC_INCLUDE_OLD [=[
#include "vec.h"

#include <cassert>
]=])
    set(BRAT_VEC_INCLUDE_NEW [=[
#include "vec.h"

#include <cassert>
#include <cstdlib>

#if defined(__ANDROID__) && defined(__aarch64__) && defined(__clang__)
#include <arm_neon.h>
#include <sys/auxv.h>
#ifndef HWCAP_ASIMDHP
#define HWCAP_ASIMDHP (1UL << 10)
#endif
#endif
]=])
    string(FIND "${BRAT_GGML_VEC_SOURCE}" "${BRAT_VEC_INCLUDE_OLD}" BRAT_VEC_INCLUDE_OFFSET)
    if(BRAT_VEC_INCLUDE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT ARM F16xF32: pinned vec.cpp include block changed.")
    endif()
    string(REPLACE "${BRAT_VEC_INCLUDE_OLD}" "${BRAT_VEC_INCLUDE_NEW}" BRAT_GGML_VEC_SOURCE "${BRAT_GGML_VEC_SOURCE}")

    set(BRAT_ARM_KERNEL_ANCHOR [=[
void ggml_vec_dot_f16_f32(int n, float * GGML_RESTRICT s, size_t bs, const ggml_fp16_t * GGML_RESTRICT x, size_t bx, const float * GGML_RESTRICT y, size_t by, int nrc) {
]=])
    set(BRAT_ARM_KERNEL_INSERT [=[
#if defined(__ANDROID__) && defined(__aarch64__) && defined(__clang__)
// BRAT_ARM_F16F32_KERNEL: isolated FP16-vector conversion + F32 accumulation.
// The function is compiled for ARMv8.2-A FP16, but called only after HWCAP dispatch.
__attribute__((target("arch=armv8.2-a+fp16")))
static ggml_float brat_arm_f16_f32_dot(int n, const ggml_fp16_t * x, const float * y) {
    int i = 0;
    float32x4_t acc0 = vdupq_n_f32(0.0f);
    float32x4_t acc1 = vdupq_n_f32(0.0f);
    float32x4_t acc2 = vdupq_n_f32(0.0f);
    float32x4_t acc3 = vdupq_n_f32(0.0f);
    for (; i + 16 <= n; i += 16) {
        const float16x8_t h0 = vreinterpretq_f16_u16(vld1q_u16(reinterpret_cast<const uint16_t *>(x + i)));
        const float16x8_t h1 = vreinterpretq_f16_u16(vld1q_u16(reinterpret_cast<const uint16_t *>(x + i + 8)));
        acc0 = vfmaq_f32(acc0, vcvt_f32_f16(vget_low_f16(h0)), vld1q_f32(y + i));
        acc1 = vfmaq_f32(acc1, vcvt_f32_f16(vget_high_f16(h0)), vld1q_f32(y + i + 4));
        acc2 = vfmaq_f32(acc2, vcvt_f32_f16(vget_low_f16(h1)), vld1q_f32(y + i + 8));
        acc3 = vfmaq_f32(acc3, vcvt_f32_f16(vget_high_f16(h1)), vld1q_f32(y + i + 12));
    }
    const float32x4_t sum = vaddq_f32(vaddq_f32(acc0, acc1), vaddq_f32(acc2, acc3));
    ggml_float result = (ggml_float) vaddvq_f32(sum);
    for (; i < n; ++i) {
        result += (ggml_float) (GGML_CPU_FP16_TO_FP32(x[i]) * y[i]);
    }
    return result;
}

static bool brat_arm_fp16_vector_available() {
    static const bool available = (getauxval(AT_HWCAP) & HWCAP_ASIMDHP) != 0;
    return available;
}
#endif

void ggml_vec_dot_f16_f32(int n, float * GGML_RESTRICT s, size_t bs, const ggml_fp16_t * GGML_RESTRICT x, size_t bx, const float * GGML_RESTRICT y, size_t by, int nrc) {
]=])
    string(FIND "${BRAT_GGML_VEC_SOURCE}" "${BRAT_ARM_KERNEL_ANCHOR}" BRAT_ARM_KERNEL_OFFSET)
    if(BRAT_ARM_KERNEL_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT ARM F16xF32: pinned F16 dot function signature changed.")
    endif()
    string(REPLACE "${BRAT_ARM_KERNEL_ANCHOR}" "${BRAT_ARM_KERNEL_INSERT}" BRAT_GGML_VEC_SOURCE "${BRAT_GGML_VEC_SOURCE}")

    set(BRAT_ARM_DISPATCH_OLD [=[
    ggml_float sumf = 0.0;
    int i = 0;
]=])
    set(BRAT_ARM_DISPATCH_NEW [=[
#if defined(__ANDROID__) && defined(__aarch64__) && defined(__clang__)
    const char * brat_arm_f16f32_env = std::getenv("BRAT_QWEN_ARM_F16F32");
    if (brat_arm_f16f32_env != nullptr && brat_arm_f16f32_env[0] == '1' && brat_arm_fp16_vector_available()) {
        *s = (float) brat_arm_f16_f32_dot(n, x, y);
        return;
    }
#endif
    ggml_float sumf = 0.0;
    int i = 0;
]=])
    string(FIND "${BRAT_GGML_VEC_SOURCE}" "${BRAT_ARM_DISPATCH_OLD}" BRAT_ARM_DISPATCH_OFFSET)
    if(BRAT_ARM_DISPATCH_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT ARM F16xF32: pinned F16 dot body changed.")
    endif()
    string(REPLACE "${BRAT_ARM_DISPATCH_OLD}" "${BRAT_ARM_DISPATCH_NEW}" BRAT_GGML_VEC_SOURCE "${BRAT_GGML_VEC_SOURCE}")
    file(WRITE "${BRAT_GGML_VEC_CPP}" "${BRAT_GGML_VEC_SOURCE}")
endif()


# Install the bounded single-owner worker helper into the pinned Qwen source tree.
set(BRAT_CODEC_WORKER_HEADER_SOURCE "\${CMAKE_CURRENT_LIST_DIR}/brat_bounded_serial_worker.h")
set(BRAT_CODEC_WORKER_HEADER_DEST "\${qwentts_source_SOURCE_DIR}/src/brat_bounded_serial_worker.h")
configure_file("\${BRAT_CODEC_WORKER_HEADER_SOURCE}" "\${BRAT_CODEC_WORKER_HEADER_DEST}" COPYONLY)

set(BRAT_QWEN_PIPELINE_SOURCE "\${qwentts_source_SOURCE_DIR}/src/pipeline-tts.cpp")
file(READ "\${BRAT_QWEN_PIPELINE_SOURCE}" BRAT_QWEN_PIPELINE_CONTENT)
if(NOT BRAT_QWEN_PIPELINE_CONTENT MATCHES "BRAT_CODEC_WORKER_SCAFFOLD")
    set(BRAT_CODEC_WORKER_INCLUDE_OLD [=[
#include "pipeline-tts.h"
]=])
    set(BRAT_CODEC_WORKER_INCLUDE_NEW [=[
#include "pipeline-tts.h"
#include "brat_bounded_serial_worker.h" // BRAT_CODEC_WORKER_SCAFFOLD
]=])
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_WORKER_INCLUDE_OLD}" BRAT_CODEC_WORKER_INCLUDE_OFFSET)
    if(BRAT_CODEC_WORKER_INCLUDE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: pinned pipeline header include changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_WORKER_INCLUDE_OLD}" "\${BRAT_CODEC_WORKER_INCLUDE_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_WORKER_FIELD_OLD [=[
    std::vector<float *> codec_outs;       // per lane out or NULL
};
]=])
    set(BRAT_CODEC_WORKER_FIELD_NEW [=[
    std::vector<float *> codec_outs;       // per lane out or NULL
    BratBoundedSerialWorker codec_worker{2};
};
]=])
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_WORKER_FIELD_OLD}" BRAT_CODEC_WORKER_FIELD_OFFSET)
    if(BRAT_CODEC_WORKER_FIELD_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: pinned TtsEngine fields changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_WORKER_FIELD_OLD}" "\${BRAT_CODEC_WORKER_FIELD_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_WORKER_FREE_OLD [=[
void tts_engine_free(TtsEngine * e) {
    delete e;
}
]=])
    set(BRAT_CODEC_WORKER_FREE_NEW [=[
void tts_engine_free(TtsEngine * e) {
    if (!e) return;
    e->codec_worker.barrier();
    e->codec_worker.shutdown();
    delete e;
}
]=])
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_WORKER_FREE_OLD}" BRAT_CODEC_WORKER_FREE_OFFSET)
    if(BRAT_CODEC_WORKER_FREE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: pinned TtsEngine free function changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_WORKER_FREE_OLD}" "\${BRAT_CODEC_WORKER_FREE_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")
    file(WRITE "\${BRAT_QWEN_PIPELINE_SOURCE}" "\${BRAT_QWEN_PIPELINE_CONTENT}")
endif()

# Activate the bounded worker: asynchronous decode tasks overlap the next Talker
# frame; all codec lane lifecycle operations are serialized on the same worker.
set(BRAT_QWEN_PIPELINE_SOURCE "\${qwentts_source_SOURCE_DIR}/src/pipeline-tts.cpp")
file(READ "\${BRAT_QWEN_PIPELINE_SOURCE}" BRAT_QWEN_PIPELINE_CONTENT)
if(NOT BRAT_QWEN_PIPELINE_CONTENT MATCHES "BRAT_CODEC_WORKER_ACTIVE")
    set(BRAT_CODEC_RESULT_FIELDS_OLD [=[
    BratBoundedSerialWorker codec_worker{2};
};
]=])
    set(BRAT_CODEC_RESULT_FIELDS_NEW [=[
    BratBoundedSerialWorker codec_worker{2};
    std::mutex codec_worker_result_mu;
    std::vector<std::pair<int64_t, double>> codec_worker_perf;
    std::vector<int64_t> codec_worker_cancelled;
    bool codec_worker_failed = false;
};
]=])
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_RESULT_FIELDS_OLD}" BRAT_CODEC_RESULT_FIELDS_OFFSET)
    if(BRAT_CODEC_RESULT_FIELDS_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: result fields insertion point changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_RESULT_FIELDS_OLD}" "\${BRAT_CODEC_RESULT_FIELDS_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_DRAIN_ANCHOR [=[
static bool tts_engine_codec_flush(TtsEngine * e) {
]=])
    set(BRAT_CODEC_DRAIN_INSERT [=[
static void tts_engine_codec_drain_results(TtsEngine * e) {
    std::vector<std::pair<int64_t, double>> perf;
    std::vector<int64_t> cancelled;
    bool failed = false;
    {
        std::lock_guard<std::mutex> lock(e->codec_worker_result_mu);
        perf.swap(e->codec_worker_perf);
        cancelled.swap(e->codec_worker_cancelled);
        failed = e->codec_worker_failed;
        e->codec_worker_failed = false;
    }
    for (const auto & item : perf) {
        for (TtsSlot & slot : e->slots) {
            if (slot.serial == item.first) {
                slot.perf.codec_ms += item.second;
                break;
            }
        }
    }
    for (int64_t serial : cancelled) {
        for (TtsSlot & slot : e->slots) {
            if (slot.serial == serial) {
                slot.finished = true;
                slot.fin_status = QT_STATUS_CANCELLED;
                break;
            }
        }
    }
    if (failed) {
        for (TtsSlot & slot : e->slots) {
            if (slot.codec_set >= 0 && !slot.finished) {
                slot.finished = true;
                slot.fin_status = QT_STATUS_GENERATE_FAILED;
            }
        }
        qt_log(QT_LOG_ERROR, "[Pipeline] asynchronous codec decode failed");
    }
}

// BRAT_CODEC_WORKER_ACTIVE
static bool tts_engine_codec_flush(TtsEngine * e) {
]=])
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_DRAIN_ANCHOR}" BRAT_CODEC_DRAIN_OFFSET)
    if(BRAT_CODEC_DRAIN_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: flush function start changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_DRAIN_ANCHOR}" "\${BRAT_CODEC_DRAIN_INSERT}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_FLUSH_START "static bool tts_engine_codec_flush(TtsEngine * e) {")
    set(BRAT_FLUSH_END "// Attach a fresh streaming lane for an admitted slot:")
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_FLUSH_START}" BRAT_FLUSH_START_OFFSET)
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_FLUSH_END}" BRAT_FLUSH_END_OFFSET)
    if(BRAT_FLUSH_START_OFFSET EQUAL -1 OR BRAT_FLUSH_END_OFFSET EQUAL -1 OR BRAT_FLUSH_END_OFFSET LESS BRAT_FLUSH_START_OFFSET)
        message(FATAL_ERROR "BRAT codec worker: flush function boundaries changed.")
    endif()
    math(EXPR BRAT_FLUSH_OLD_LENGTH "\${BRAT_FLUSH_END_OFFSET} - \${BRAT_FLUSH_START_OFFSET}")
    string(SUBSTRING "\${BRAT_QWEN_PIPELINE_CONTENT}" \${BRAT_FLUSH_START_OFFSET} \${BRAT_FLUSH_OLD_LENGTH} BRAT_FLUSH_OLD)
    set(BRAT_FLUSH_NEW [=[
static bool tts_engine_codec_flush(TtsEngine * e) {
    PipelineTTS * pt = e->pt;
    const int M = e->codec_M;
    const int K = pt->num_code_groups;
    const int hop = TOKENIZER_HOP_LENGTH;

    while (e->codec_pending_n > 0) {
        int T = 1 << (CODEC_STREAM_CLASSES - 1);
        while (T > e->codec_pending_n) T >>= 1;

        std::vector<int32_t> codes((size_t) M * (size_t) K * (size_t) T);
        for (int m = 0; m < M; m++) {
            for (int k = 0; k < K; k++) {
                for (int t = 0; t < T; t++) {
                    codes[(size_t) (m * K + k) * (size_t) T + (size_t) t] =
                        e->codec_pending[((size_t) t * (size_t) M + (size_t) m) * (size_t) K + (size_t) k];
                }
            }
        }

        std::vector<float> audio((size_t) M * (size_t) T * (size_t) hop, 0.0f);
        std::vector<float *> outs((size_t) M, nullptr);
        std::vector<int64_t> serials;
        struct Callback {
            int lane;
            int64_t serial;
            qt_audio_chunk_cb fn;
            void * user_data;
        };
        std::vector<Callback> callbacks;
        for (int m = 0; m < M; m++) {
            TtsSlot * slot = tts_engine_codec_lane_slot(e, m);
            const bool want = slot && e->codec_live[(size_t) m] &&
                slot->fin_status != QT_STATUS_CANCELLED && slot->job->params->on_chunk != nullptr;
            if (slot) serials.push_back(slot->serial);
            if (want) {
                outs[(size_t) m] = audio.data() + (size_t) m * (size_t) T * (size_t) hop;
                callbacks.push_back({m, slot->serial, slot->job->params->on_chunk,
                                     slot->job->params->on_chunk_user_data});
            }
        }

        e->codec_pending_n -= T;
        if (e->codec_pending_n > 0) {
            std::memmove(e->codec_pending.data(), e->codec_pending.data() + (size_t) T * (size_t) M * (size_t) K,
                         (size_t) e->codec_pending_n * (size_t) M * (size_t) K * sizeof(int32_t));
        }

        const bool queued = e->codec_worker.submit(
            [e, M, T, hop, codes = std::move(codes), audio = std::move(audio),
             outs = std::move(outs), serials = std::move(serials),
             callbacks = std::move(callbacks)]() mutable {
                const auto started = std::chrono::steady_clock::now();
                const bool decoded = pipeline_codec_decode_stream_batch(
                    &e->pt->codec, codes.data(), T, M, outs.data());
                std::vector<int64_t> cancelled;
                if (decoded) {
                    for (const Callback & cb : callbacks) {
                        const float * pcm = audio.data() + (size_t) cb.lane * (size_t) T * (size_t) hop;
                        if (!cb.fn(pcm, T * hop, cb.user_data)) cancelled.push_back(cb.serial);
                    }
                }
                const double elapsed_ms = std::chrono::duration<double, std::milli>(
                    std::chrono::steady_clock::now() - started).count();
                std::lock_guard<std::mutex> lock(e->codec_worker_result_mu);
                if (!decoded) e->codec_worker_failed = true;
                for (int64_t serial : serials) e->codec_worker_perf.emplace_back(serial, elapsed_ms);
                for (int64_t serial : cancelled) e->codec_worker_cancelled.push_back(serial);
            });
        if (!queued) return false;
    }
    return true;
}

]=])
    string(REPLACE "\${BRAT_FLUSH_OLD}" "\${BRAT_FLUSH_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    # Keep every codec access in the same FIFO owner, including ICL stream setup.
    set(BRAT_CODEC_CALLS_OLD [=[
if (!pipeline_codec_stream_restore(pc, key, set)) {
]=])
    set(BRAT_CODEC_CALLS_NEW [=[
if (!e->codec_worker.call([pc, key, set] { return pipeline_codec_stream_restore(pc, key, set); })) {
]=])
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_CALLS_OLD}" BRAT_CODEC_CALLS_OFFSET)
    if(BRAT_CODEC_CALLS_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: stream restore call site changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_CALLS_OLD}" "\${BRAT_CODEC_CALLS_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_RESET_OLD "if (!pipeline_codec_stream_reset(pc, staging)) {")
    set(BRAT_CODEC_RESET_NEW "if (!e->codec_worker.call([pc, staging] { return pipeline_codec_stream_reset(pc, staging); })) {")
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_RESET_OLD}" BRAT_CODEC_RESET_OFFSET)
    if(BRAT_CODEC_RESET_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: staging reset call site changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_RESET_OLD}" "\${BRAT_CODEC_RESET_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_PRIME_OLD "if (!pipeline_codec_decode_stream(pc, chunk.data(), T, NULL)) {")
    set(BRAT_CODEC_PRIME_NEW "if (!e->codec_worker.call([pc, &chunk, T] { return pipeline_codec_decode_stream(pc, chunk.data(), T, NULL); })) {")
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_PRIME_OLD}" BRAT_CODEC_PRIME_OFFSET)
    if(BRAT_CODEC_PRIME_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: ICL prime call site changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_PRIME_OLD}" "\${BRAT_CODEC_PRIME_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_SNAPSHOT_OLD [=[
            if (!pipeline_codec_stream_snapshot(pc, key, staging) ||
                !pipeline_codec_stream_copy_set(pc, staging, set)) {
]=])
    set(BRAT_CODEC_SNAPSHOT_NEW [=[
            if (!e->codec_worker.call([pc, key, staging, set] {
                    return pipeline_codec_stream_snapshot(pc, key, staging) &&
                           pipeline_codec_stream_copy_set(pc, staging, set);
                })) {
]=])
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_SNAPSHOT_OLD}" BRAT_CODEC_SNAPSHOT_OFFSET)
    if(BRAT_CODEC_SNAPSHOT_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: ICL snapshot call site changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_SNAPSHOT_OLD}" "\${BRAT_CODEC_SNAPSHOT_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_RESET_SET_OLD "} else if (!pipeline_codec_stream_reset(pc, set)) {")
    set(BRAT_CODEC_RESET_SET_NEW "} else if (!e->codec_worker.call([pc, set] { return pipeline_codec_stream_reset(pc, set); })) {")
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_RESET_SET_OLD}" BRAT_CODEC_RESET_SET_OFFSET)
    if(BRAT_CODEC_RESET_SET_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: lane reset call site changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_RESET_SET_OLD}" "\${BRAT_CODEC_RESET_SET_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_ENCODE_OLD "s.ref_codes_store = pipeline_codec_encode(&pt->codec, params->ref_audio_24k, aligned_T, params->dump_dir);")
    set(BRAT_CODEC_ENCODE_NEW "e->codec_worker.call([&] { s.ref_codes_store = pipeline_codec_encode(&pt->codec, params->ref_audio_24k, aligned_T, params->dump_dir); return true; });")
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_ENCODE_OLD}" BRAT_CODEC_ENCODE_OFFSET)
    if(BRAT_CODEC_ENCODE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: reference encode call site changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_ENCODE_OLD}" "\${BRAT_CODEC_ENCODE_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_BUFFERED_OLD [=[
            std::vector<float> audio =
                codec_chunked_decode(&pt->codec, codes_kt.data(), num_codebooks, T_dec, chunk_frames, left_ctx_frames);
]=])
    set(BRAT_CODEC_BUFFERED_NEW [=[
            std::vector<float> audio;
            e->codec_worker.call([&] {
                audio = codec_chunked_decode(&pt->codec, codes_kt.data(), num_codebooks, T_dec,
                                             chunk_frames, left_ctx_frames);
                return !audio.empty();
            });
]=])
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_BUFFERED_OLD}" BRAT_CODEC_BUFFERED_OFFSET)
    if(BRAT_CODEC_BUFFERED_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: buffered decode call site changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_BUFFERED_OLD}" "\${BRAT_CODEC_BUFFERED_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_STEP_OLD [=[
void tts_engine_step(TtsEngine * e, std::vector<TtsJob *> * retired) {
    PipelineTTS * pt = e->pt;
]=])
    set(BRAT_CODEC_STEP_NEW [=[
void tts_engine_step(TtsEngine * e, std::vector<TtsJob *> * retired) {
    tts_engine_codec_drain_results(e);
    PipelineTTS * pt = e->pt;
]=])
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_STEP_OLD}" BRAT_CODEC_STEP_OFFSET)
    if(BRAT_CODEC_STEP_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: engine step entry changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_STEP_OLD}" "\${BRAT_CODEC_STEP_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_RETIRE_OLD "    // 6) Retirement: swap-remove keeps the active range consecutive.")
    set(BRAT_CODEC_RETIRE_NEW [=[
    // 6) Retirement: wait until every queued PCM callback for a finished slot
    // has returned before moving lane state or releasing callback user_data.
    bool brat_retiring = false;
    for (const TtsSlot & slot : e->slots) brat_retiring = brat_retiring || slot.finished;
    if (brat_retiring) {
        e->codec_worker.barrier();
        tts_engine_codec_drain_results(e);
    }
    // 6) Retirement: swap-remove keeps the active range consecutive.]=])
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_RETIRE_OLD}" BRAT_CODEC_RETIRE_OFFSET)
    if(BRAT_CODEC_RETIRE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: retirement insertion point changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_RETIRE_OLD}" "\${BRAT_CODEC_RETIRE_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    set(BRAT_CODEC_COMPACT_OLD "pipeline_codec_stream_copy_set(&pt->codec, tail, freed);")
    set(BRAT_CODEC_COMPACT_NEW "e->codec_worker.call([&] { return pipeline_codec_stream_copy_set(&pt->codec, tail, freed); });")
    string(FIND "\${BRAT_QWEN_PIPELINE_CONTENT}" "\${BRAT_CODEC_COMPACT_OLD}" BRAT_CODEC_COMPACT_OFFSET)
    if(BRAT_CODEC_COMPACT_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT codec worker: lane compaction call site changed.")
    endif()
    string(REPLACE "\${BRAT_CODEC_COMPACT_OLD}" "\${BRAT_CODEC_COMPACT_NEW}" BRAT_QWEN_PIPELINE_CONTENT "\${BRAT_QWEN_PIPELINE_CONTENT}")

    file(WRITE "\${BRAT_QWEN_PIPELINE_SOURCE}" "\${BRAT_QWEN_PIPELINE_CONTENT}")
endif()
