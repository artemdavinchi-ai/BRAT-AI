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
    file(WRITE "${BRAT_CODEC_CPP}" "${BRAT_CODEC_SOURCE}")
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
                    GGML_LOG_INFO("[BRAT_CODEC_PROFILE] stage=%s op=%s count=%u total_us=%llu\\n",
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
        const char * profile = std::getenv("BRAT_QWEN_CODEC_PROFILE");
        if (handled && params->ith == 0 && profile != nullptr && profile[0] == '1') {
            GGML_LOG_INFO("[BRAT_KLEIDIAI_HIT] op=%s weight_type=%s\\n",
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
