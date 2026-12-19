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
