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

# Record proof that the production on_chunk route enters the persistent batched decoder.
if(NOT BRAT_CODEC_SOURCE MATCHES "BRAT_STATEFUL_DECODER_HIT_V1")
    set(BRAT_STATEFUL_STREAM_OLD [=[
    CodecStreamGraph * sg = codec_stream_graph_ensure(pc, cls, M, false);
]=])
    set(BRAT_STATEFUL_STREAM_NEW [=[
    // BRAT_STATEFUL_DECODER_HIT_V1: persistent conv/KV/overlap state, batched stream graph.
    qt_log(QT_LOG_INFO, "[BRAT_STATEFUL_DECODER_HIT] path=stream_batch T=%d M=%d persistent_state=1", T, M);
    CodecStreamGraph * sg = codec_stream_graph_ensure(pc, cls, M, false);
]=])
    string(FIND "${BRAT_CODEC_SOURCE}" "${BRAT_STATEFUL_STREAM_OLD}" BRAT_STATEFUL_STREAM_OFFSET)
    if(BRAT_STATEFUL_STREAM_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Stateful Decoder: pinned streaming batch entry point changed.")
    endif()
    string(REPLACE "${BRAT_STATEFUL_STREAM_OLD}" "${BRAT_STATEFUL_STREAM_NEW}" BRAT_CODEC_SOURCE "${BRAT_CODEC_SOURCE}")
endif()

file(WRITE "${BRAT_CODEC_CPP}" "${BRAT_CODEC_SOURCE}")


# BRAT_DAC_FULL_F32_V1: keep DAC convolution weights in F32 from model load
# through CONV_2D / MUL_MAT / COL2IM execution. Other model components retain
# the existing F16 convolution policy.
set(BRAT_DAC_CPP "${qwentts_source_SOURCE_DIR}/src/dac-decoder-v2.h")
file(READ "${BRAT_DAC_CPP}" BRAT_DAC_SOURCE)
if(NOT BRAT_DAC_SOURCE MATCHES "BRAT_DAC_FULL_F32_V1")
    set(BRAT_DAC_LOAD_ANCHOR [=[
static bool dac_decoder_load(QwenDACDecoder * d, const GGUFModel & gf, ggml_backend_t backend) {
]=])
    set(BRAT_DAC_LOAD_INSERT [=[
/* BRAT_DAC_FULL_F32_V1 */
static struct ggml_tensor * dac_load_f32(WeightCtx * wctx, const GGUFModel & gf, const std::string & name) {
    const struct ggml_tensor * source = ggml_get_tensor(gf.meta, name.c_str());
    if (source == nullptr) {
        qt_throw("[DAC] convolution weight '%s' is missing", name.c_str());
    }
    struct ggml_tensor * tensor = gf_load_tensor_f32(wctx, gf, name);
    if (tensor == nullptr || tensor->type != GGML_TYPE_F32) {
        qt_throw("[DAC] convolution weight '%s' could not be promoted to F32 (source=%s runtime=%s)",
                 name.c_str(), ggml_type_name(source->type),
                 tensor != nullptr ? ggml_type_name(tensor->type) : "null");
    }
    qt_log(QT_LOG_INFO, "[BRAT_DAC_WEIGHT] name=%s source_type=%s runtime_type=%s elements=%lld conversion=%s",
           name.c_str(), ggml_type_name(source->type), ggml_type_name(tensor->type),
           (long long) ggml_nelements(tensor),
           source->type == GGML_TYPE_F32 ? "none" : "widen_to_f32");
    return tensor;
}

static bool dac_decoder_load(QwenDACDecoder * d, const GGUFModel & gf, ggml_backend_t backend) {
]=])
    string(FIND "${BRAT_DAC_SOURCE}" "${BRAT_DAC_LOAD_ANCHOR}" BRAT_DAC_LOAD_OFFSET)
    if(BRAT_DAC_LOAD_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F32: pinned dac_decoder_load insertion point changed.")
    endif()
    string(REPLACE "${BRAT_DAC_LOAD_ANCHOR}" "${BRAT_DAC_LOAD_INSERT}" BRAT_DAC_SOURCE "${BRAT_DAC_SOURCE}")

    set(BRAT_DAC_CALL_OLD [=[
d->conv_pre_w = gf_load_conv(&wctx, gf, "tok_dec.dec.0.conv.weight");
]=])
    set(BRAT_DAC_CALL_NEW [=[
d->conv_pre_w = dac_load_f32(&wctx, gf, "tok_dec.dec.0.conv.weight");
]=])
    string(FIND "${BRAT_DAC_SOURCE}" "${BRAT_DAC_CALL_OLD}" BRAT_DAC_CALL_OFFSET)
    if(BRAT_DAC_CALL_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F32: pre-conv weight load call changed.")
    endif()
    string(REPLACE "${BRAT_DAC_CALL_OLD}" "${BRAT_DAC_CALL_NEW}" BRAT_DAC_SOURCE "${BRAT_DAC_SOURCE}")

    set(BRAT_DAC_C1_OLD [=[
ru.c1w = gf_load_conv(&wctx, gf, std::string(rp) + ".conv1.weight");
]=])
    set(BRAT_DAC_C1_NEW [=[
ru.c1w = dac_load_f32(&wctx, gf, std::string(rp) + ".conv1.weight");
]=])
    string(FIND "${BRAT_DAC_SOURCE}" "${BRAT_DAC_C1_OLD}" BRAT_DAC_C1_OFFSET)
    if(BRAT_DAC_C1_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F32: residual conv1 weight load call changed.")
    endif()
    string(REPLACE "${BRAT_DAC_C1_OLD}" "${BRAT_DAC_C1_NEW}" BRAT_DAC_SOURCE "${BRAT_DAC_SOURCE}")

    set(BRAT_DAC_C2_OLD [=[
ru.c2w = gf_load_conv(&wctx, gf, std::string(rp) + ".conv2.weight");
]=])
    set(BRAT_DAC_C2_NEW [=[
ru.c2w = dac_load_f32(&wctx, gf, std::string(rp) + ".conv2.weight");
]=])
    string(FIND "${BRAT_DAC_SOURCE}" "${BRAT_DAC_C2_OLD}" BRAT_DAC_C2_OFFSET)
    if(BRAT_DAC_C2_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F32: residual conv2 weight load call changed.")
    endif()
    string(REPLACE "${BRAT_DAC_C2_OLD}" "${BRAT_DAC_C2_NEW}" BRAT_DAC_SOURCE "${BRAT_DAC_SOURCE}")

    set(BRAT_DAC_POST_OLD [=[
d->conv_post_w = gf_load_conv(&wctx, gf, "tok_dec.dec.6.conv.weight");
]=])
    set(BRAT_DAC_POST_NEW [=[
d->conv_post_w = dac_load_f32(&wctx, gf, "tok_dec.dec.6.conv.weight");
]=])
    string(FIND "${BRAT_DAC_SOURCE}" "${BRAT_DAC_POST_OLD}" BRAT_DAC_POST_OFFSET)
    if(BRAT_DAC_POST_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F32: post-conv weight load call changed.")
    endif()
    string(REPLACE "${BRAT_DAC_POST_OLD}" "${BRAT_DAC_POST_NEW}" BRAT_DAC_SOURCE "${BRAT_DAC_SOURCE}")

    set(BRAT_DAC_PRE_B_OLD [=[
d->conv_pre_b = gf_load_tensor(&wctx, gf, "tok_dec.dec.0.conv.bias");
]=])
    set(BRAT_DAC_PRE_B_NEW [=[
d->conv_pre_b = dac_load_f32(&wctx, gf, "tok_dec.dec.0.conv.bias");
]=])
    string(FIND "${BRAT_DAC_SOURCE}" "${BRAT_DAC_PRE_B_OLD}" BRAT_DAC_PRE_B_OFFSET)
    if(BRAT_DAC_PRE_B_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F32: pre-conv bias load call changed.")
    endif()
    string(REPLACE "${BRAT_DAC_PRE_B_OLD}" "${BRAT_DAC_PRE_B_NEW}" BRAT_DAC_SOURCE "${BRAT_DAC_SOURCE}")

    set(BRAT_DAC_TCB_OLD [=[
b.tcb = gf_load_tensor(&wctx, gf, std::string(prefix) + ".conv_t.bias");
]=])
    set(BRAT_DAC_TCB_NEW [=[
b.tcb = dac_load_f32(&wctx, gf, std::string(prefix) + ".conv_t.bias");
]=])
    string(FIND "${BRAT_DAC_SOURCE}" "${BRAT_DAC_TCB_OLD}" BRAT_DAC_TCB_OFFSET)
    if(BRAT_DAC_TCB_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F32: transposed-conv bias load call changed.")
    endif()
    string(REPLACE "${BRAT_DAC_TCB_OLD}" "${BRAT_DAC_TCB_NEW}" BRAT_DAC_SOURCE "${BRAT_DAC_SOURCE}")

    set(BRAT_DAC_C1_B_OLD [=[
ru.c1b = gf_load_tensor(&wctx, gf, std::string(rp) + ".conv1.bias");
]=])
    set(BRAT_DAC_C1_B_NEW [=[
ru.c1b = dac_load_f32(&wctx, gf, std::string(rp) + ".conv1.bias");
]=])
    string(FIND "${BRAT_DAC_SOURCE}" "${BRAT_DAC_C1_B_OLD}" BRAT_DAC_C1_B_OFFSET)
    if(BRAT_DAC_C1_B_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F32: residual conv1 bias load call changed.")
    endif()
    string(REPLACE "${BRAT_DAC_C1_B_OLD}" "${BRAT_DAC_C1_B_NEW}" BRAT_DAC_SOURCE "${BRAT_DAC_SOURCE}")

    set(BRAT_DAC_C2_B_OLD [=[
ru.c2b = gf_load_tensor(&wctx, gf, std::string(rp) + ".conv2.bias");
]=])
    set(BRAT_DAC_C2_B_NEW [=[
ru.c2b = dac_load_f32(&wctx, gf, std::string(rp) + ".conv2.bias");
]=])
    string(FIND "${BRAT_DAC_SOURCE}" "${BRAT_DAC_C2_B_OLD}" BRAT_DAC_C2_B_OFFSET)
    if(BRAT_DAC_C2_B_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F32: residual conv2 bias load call changed.")
    endif()
    string(REPLACE "${BRAT_DAC_C2_B_OLD}" "${BRAT_DAC_C2_B_NEW}" BRAT_DAC_SOURCE "${BRAT_DAC_SOURCE}")

    set(BRAT_DAC_POST_B_OLD [=[
d->conv_post_b = gf_load_tensor(&wctx, gf, "tok_dec.dec.6.conv.bias");
]=])
    set(BRAT_DAC_POST_B_NEW [=[
d->conv_post_b = dac_load_f32(&wctx, gf, "tok_dec.dec.6.conv.bias");
]=])
    string(FIND "${BRAT_DAC_SOURCE}" "${BRAT_DAC_POST_B_OLD}" BRAT_DAC_POST_B_OFFSET)
    if(BRAT_DAC_POST_B_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F32: post-conv bias load call changed.")
    endif()
    string(REPLACE "${BRAT_DAC_POST_B_OLD}" "${BRAT_DAC_POST_B_NEW}" BRAT_DAC_SOURCE "${BRAT_DAC_SOURCE}")

    file(WRITE "${BRAT_DAC_CPP}" "${BRAT_DAC_SOURCE}")
endif()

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
        GGML_LOG_INFO("[BRAT_CONV_PROFILE] stage=dac kernel=%s src=[%lld,%lld,%lld,%lld] dst=[%lld,%lld,%lld,%lld] kernel=[%lld,%lld,%lld,%lld] threads=%d patches=%lld batches=%lld gather_us=%llu gemm_us=%llu scatter_us=%llu total_us=%llu\n",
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
    int32_t      brat_codec_stage;
    uint32_t     brat_conv_gate_count[GGML_OP_COUNT];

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
        ((const struct ggml_threadpool *) params->threadpool)->brat_codec_profile &&
        ((const struct ggml_threadpool *) params->threadpool)->brat_codec_stage == 4;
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
            tp->brat_codec_stage = brat_codec_stage;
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
            tp->brat_codec_stage = brat_codec_stage;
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
    memset(threadpool->brat_conv_gate_count, 0, sizeof(threadpool->brat_conv_gate_count));
    threadpool->brat_codec_stage = 0;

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
        for (int op = 0; op < GGML_OP_COUNT; ++op) {
            const uint32_t gate_count = threadpool->brat_conv_gate_count[op];
            if (gate_count != 0) {
                GGML_LOG_INFO("[BRAT_CONV_GATE_SUMMARY] stage=dac op=%s count=%u total_us=%llu\n",
                    ggml_op_name((enum ggml_op) op), gate_count,
                    (unsigned long long) threadpool->brat_codec_op_us[4][op]);
                GGML_LOG_INFO("[BRAT_DAC_F32_SUMMARY] stage=dac op=%s count=%u graph_total_us=%llu\n",
                    ggml_op_name((enum ggml_op) op), gate_count,
                    (unsigned long long) threadpool->brat_codec_op_us[4][op]);
            }
        }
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


    # BRAT_CONV_GATE_V1: observe every DAC convolution before backend/native dispatch.
    set(BRAT_CONV_GATE_OLD [=[
static void ggml_compute_forward(struct ggml_compute_params * params, struct ggml_tensor * tensor) {
    GGML_ASSERT(params);

    if (tensor->op == GGML_OP_NONE || ggml_is_empty(tensor)) {
        return;
    }

    // extra_buffer op?
    if (ggml_cpu_extra_compute_forward(params, tensor)) {
]=])
    set(BRAT_CONV_GATE_NEW [=[
static void ggml_compute_forward(struct ggml_compute_params * params, struct ggml_tensor * tensor) {
    GGML_ASSERT(params);

    if (tensor->op == GGML_OP_NONE || ggml_is_empty(tensor)) {
        return;
    }

    const bool brat_conv_gate_op =
        tensor->op == GGML_OP_CONV_2D ||
        tensor->op == GGML_OP_CONV_2D_DW ||
        tensor->op == GGML_OP_CONV_3D ||
        tensor->op == GGML_OP_CONV_TRANSPOSE_2D ||
        tensor->op == GGML_OP_CONV_TRANSPOSE_1D ||
        tensor->op == GGML_OP_MUL_MAT ||
        tensor->op == GGML_OP_COL2IM_1D;
    struct ggml_threadpool * brat_tp = (struct ggml_threadpool *) params->threadpool;
    const bool brat_dac_conv_gate = brat_conv_gate_op && params->ith == 0 &&
        brat_tp != NULL && brat_tp->brat_codec_profile && brat_tp->brat_codec_stage == 4;
    if (brat_dac_conv_gate) {
        brat_tp->brat_conv_gate_count[tensor->op]++;
    }

    // extra_buffer op?
    const bool brat_extra_handled = ggml_cpu_extra_compute_forward(params, tensor);
    if (brat_dac_conv_gate) {
        const struct ggml_tensor * brat_src0 = tensor->src[0];
        const struct ggml_tensor * brat_src1 = tensor->src[1];
        GGML_LOG_INFO("[BRAT_CONV_GATE] stage=dac op=%s route=%s src0_type=%s src1_type=%s dst_type=%s src0=[%lld,%lld,%lld,%lld] src1=[%lld,%lld,%lld,%lld] dst=[%lld,%lld,%lld,%lld]\n",
            ggml_op_name(tensor->op), brat_extra_handled ? "extra_backend" : "cpu_native",
            brat_src0 != NULL ? ggml_type_name(brat_src0->type) : "none",
            brat_src1 != NULL ? ggml_type_name(brat_src1->type) : "none",
            ggml_type_name(tensor->type),
            (long long) (brat_src0 != NULL ? brat_src0->ne[0] : 0),
            (long long) (brat_src0 != NULL ? brat_src0->ne[1] : 0),
            (long long) (brat_src0 != NULL ? brat_src0->ne[2] : 0),
            (long long) (brat_src0 != NULL ? brat_src0->ne[3] : 0),
            (long long) (brat_src1 != NULL ? brat_src1->ne[0] : 0),
            (long long) (brat_src1 != NULL ? brat_src1->ne[1] : 0),
            (long long) (brat_src1 != NULL ? brat_src1->ne[2] : 0),
            (long long) (brat_src1 != NULL ? brat_src1->ne[3] : 0),
            (long long) tensor->ne[0], (long long) tensor->ne[1],
            (long long) tensor->ne[2], (long long) tensor->ne[3]);
        const bool brat_dac_f32 = brat_src0 != NULL &&
            brat_src0->type == GGML_TYPE_F32 &&
            (brat_src1 == NULL || brat_src1->type == GGML_TYPE_F32) &&
            tensor->type == GGML_TYPE_F32;
        GGML_LOG_INFO("[BRAT_DAC_F32_OP] stage=dac op=%s route=%s src0_name=%s src0_type=%s src1_type=%s output_type=%s compute_type=%s accumulator_type=%s\n",
            ggml_op_name(tensor->op), brat_extra_handled ? "extra_backend" : "cpu_native",
            brat_src0 != NULL ? brat_src0->name : "none",
            brat_src0 != NULL ? ggml_type_name(brat_src0->type) : "none",
            brat_src1 != NULL ? ggml_type_name(brat_src1->type) : "none",
            ggml_type_name(tensor->type),
            brat_dac_f32 ? "F32" : "NOT_F32",
            brat_dac_f32 ? "F32" : "NOT_F32");
    }
    if (brat_extra_handled) {
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_CONV_GATE_OLD}" BRAT_CONV_GATE_OFFSET)
    if(BRAT_CONV_GATE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Conv Gate: pinned ggml compute-forward dispatch block changed.")
    endif()
    string(REPLACE "${BRAT_CONV_GATE_OLD}" "${BRAT_CONV_GATE_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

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
            // BRAT_Q8_SDOT_NATIVE_DISPATCH_V2: route Q8_0 through native SDOT when available.
#if defined(BRAT_GGML_Q8_0_SDOT)
            if (dst->src[0]->type == GGML_TYPE_Q8_0) {
                static int brat_q8_candidate_logged = 0;
                if (__atomic_exchange_n(&brat_q8_candidate_logged, 1, __ATOMIC_RELAXED) == 0) {
                    GGML_LOG_INFO("[BRAT_Q8_0_SDOT_CANDIDATE] src0=%s src1=%s ne0=%lld ne1=%lld\n",
                        ggml_type_name(dst->src[0]->type), ggml_type_name(dst->src[1]->type),
                        (long long) dst->src[0]->ne[0], (long long) dst->src[0]->ne[1]);
                }
                handled = false;
            } else
#endif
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

# Migrate already-patched KleidiAI source trees too: earlier BRAT diagnostic
# builds may contain BRAT_KLEIDIAI_HIT without the Q8_0 native-dispatch guard.
file(READ "${BRAT_KLEIDIAI_CPP}" BRAT_KLEIDIAI_Q8_SOURCE)
if(NOT BRAT_KLEIDIAI_Q8_SOURCE MATCHES "BRAT_Q8_SDOT_NATIVE_DISPATCH_V2")
    set(BRAT_KLEIDIAI_Q8_POSTPATCH_OLD [=[
            if (dst->src[0]->type == GGML_TYPE_Q4_0 || dst->src[0]->type == GGML_TYPE_Q4_K ||
                dst->src[0]->type == GGML_TYPE_Q8_0 || dst->src[0]->type == GGML_TYPE_Q6_K) {
                handled = compute_forward_qx(params, dst);
            } else if (dst->src[0]->type == GGML_TYPE_F32) {
]=])
    set(BRAT_KLEIDIAI_Q8_POSTPATCH_NEW [=[
            // BRAT_Q8_SDOT_NATIVE_DISPATCH_V2: route Q8_0 through native SDOT when available.
#if defined(BRAT_GGML_Q8_0_SDOT)
            if (dst->src[0]->type == GGML_TYPE_Q8_0) {
                handled = false;
            } else
#endif
            if (dst->src[0]->type == GGML_TYPE_Q4_0 || dst->src[0]->type == GGML_TYPE_Q4_K ||
                dst->src[0]->type == GGML_TYPE_Q8_0 || dst->src[0]->type == GGML_TYPE_Q6_K) {
                handled = compute_forward_qx(params, dst);
            } else if (dst->src[0]->type == GGML_TYPE_F32) {
]=])
    string(FIND "${BRAT_KLEIDIAI_Q8_SOURCE}" "${BRAT_KLEIDIAI_Q8_POSTPATCH_OLD}" BRAT_KLEIDIAI_Q8_POSTPATCH_OFFSET)
    if(BRAT_KLEIDIAI_Q8_POSTPATCH_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Q8 SDOT: existing KleidiAI diagnostic dispatch could not be migrated.")
    endif()
    string(REPLACE "${BRAT_KLEIDIAI_Q8_POSTPATCH_OLD}" "${BRAT_KLEIDIAI_Q8_POSTPATCH_NEW}" BRAT_KLEIDIAI_Q8_SOURCE "${BRAT_KLEIDIAI_Q8_SOURCE}")
    file(WRITE "${BRAT_KLEIDIAI_CPP}" "${BRAT_KLEIDIAI_Q8_SOURCE}")
endif()

# Migrate previously patched FetchContent trees from the retired DAC-wide SDOT flag.
if(BRAT_KLEIDIAI_Q8_SOURCE MATCHES "BRAT_Q8_SDOT_NATIVE_DISPATCH_V2" AND
   BRAT_KLEIDIAI_Q8_SOURCE MATCHES "BRAT_DAC_INT8_SDOT")
    string(REPLACE "BRAT_DAC_INT8_SDOT" "BRAT_GGML_Q8_0_SDOT" BRAT_KLEIDIAI_Q8_SOURCE "${BRAT_KLEIDIAI_Q8_SOURCE}")
    file(WRITE "${BRAT_KLEIDIAI_CPP}" "${BRAT_KLEIDIAI_Q8_SOURCE}")
endif()

# Experimental ARMv8.2 FP16-vector F16 x F32 dot path.
# It is opt-in for diagnostic synthesis only; the stock GGML path remains the default.
set(BRAT_GGML_VEC_CPP "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/vec.cpp")
file(READ "${BRAT_GGML_VEC_CPP}" BRAT_GGML_VEC_SOURCE)
if(NOT BRAT_GGML_VEC_SOURCE MATCHES "BRAT_ARM_F16F32_NATIVE_CONTROL_V2")
    set(BRAT_VEC_INCLUDE_OLD [=[
#include "vec.h"

#include <cassert>
]=])
    set(BRAT_VEC_INCLUDE_NEW [=[
#include "vec.h"

#include <cassert>
#include <atomic>
#include <cstdint>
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
// BRAT_ARM_F16F32_NATIVE_CONTROL_V2: the switch lives in GGML, not in JNI env state.
static std::atomic<bool> brat_arm_f16f32_enabled{false};

extern "C" void ggml_brat_arm_f16f32_set_enabled(bool enabled) {
    brat_arm_f16f32_enabled.store(enabled, std::memory_order_release);
}

#if defined(__ANDROID__) && defined(__aarch64__) && defined(__clang__)
// Isolated FP16-vector conversion + F32 accumulation.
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
    if (brat_arm_f16f32_enabled.load(std::memory_order_acquire)) {
        if (brat_arm_fp16_vector_available()) {
            // Report the path once per worker thread; never perform a contended
            // atomic increment inside the GEMM inner loop being benchmarked.
            static thread_local bool brat_arm_f16f32_hit_reported = false;
            if (!brat_arm_f16f32_hit_reported) {
                GGML_LOG_INFO("[BRAT_ARM_F16F32_HIT] path=ggml_vec_dot_f16_f32\n");
                brat_arm_f16f32_hit_reported = true;
            }
            *s = (float) brat_arm_f16_f32_dot(n, x, y);
            return;
        }
        static thread_local bool brat_arm_f16f32_fallback_reported = false;
        if (!brat_arm_f16f32_fallback_reported) {
            GGML_LOG_WARN("[BRAT_ARM_F16F32_FALLBACK] reason=HWCAP_ASIMDHP_unavailable\n");
            brat_arm_f16f32_fallback_reported = true;
        }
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



# ARM NEON SnakeBeta fast path for the fused DAC activation.
# AArch64 guarantees Advanced SIMD; range-reduction outliers/non-finite values
# retain the reference sinf path. Polynomial is evaluated on [-pi/2, pi/2].
set(BRAT_GGML_OPS_CPP "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ops.cpp")
file(READ "${BRAT_GGML_OPS_CPP}" BRAT_GGML_OPS_SOURCE)
if(NOT BRAT_GGML_OPS_SOURCE MATCHES "BRAT_SNAKE_NEON_POLY_V1")
    set(BRAT_OPS_INCLUDE_OLD [=[
#include <algorithm>
#include <cfloat>
#include <cmath>
]=])
    set(BRAT_OPS_INCLUDE_NEW [=[
#include <algorithm>
#include <cfloat>
#include <cmath>
#include <type_traits>
#if defined(__ANDROID__) && defined(__aarch64__)
#include <arm_neon.h>
#endif
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_OPS_INCLUDE_OLD}" BRAT_OPS_INCLUDE_OFFSET)
    if(BRAT_OPS_INCLUDE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT NEON Snake: pinned ops.cpp include block changed.")
    endif()
    string(REPLACE "${BRAT_OPS_INCLUDE_OLD}" "${BRAT_OPS_INCLUDE_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")

    set(BRAT_SNAKE_LOOP_OLD [=[
        for (int64_t t = 0; t < T; t++) {
            const float xi = type_conversion_table<elem_t>::to_f32(xc[t]);
            const float si = sinf(ac * xi);
            yc[t] = type_conversion_table<elem_t>::from_f32(xi + si * si * bc);
        }
]=])
    set(BRAT_SNAKE_LOOP_NEW [=[
        // BRAT_SNAKE_NEON_POLY_V1: vectorized F32 SnakeBeta; scalar reference fallback.
#if defined(__ANDROID__) && defined(__aarch64__)
        if constexpr (std::is_same_v<elem_t, float>) {
            static thread_local bool brat_snake_neon_hit_reported = false;
            if (!brat_snake_neon_hit_reported) {
                GGML_LOG_INFO("[BRAT_SNAKE_NEON_HIT] path=F32_polynomial_sin2\n");
                brat_snake_neon_hit_reported = true;
            }
            const float32x4_t va = vdupq_n_f32(ac);
            const float32x4_t vbc = vdupq_n_f32(bc);
            const float32x4_t vpi = vdupq_n_f32(3.14159265358979323846f);
            const float32x4_t vinv_pi = vdupq_n_f32(0.31830988618379067154f);
            int64_t t = 0;
            for (; t + 4 <= T; t += 4) {
                const float32x4_t vx = vld1q_f32(xc + t);
                const float32x4_t vax = vmulq_f32(va, vx);
                const float max_abs = vmaxvq_f32(vabsq_f32(vax));
                if (!std::isfinite(max_abs) || max_abs > 128.0f) {
                    for (int lane = 0; lane < 4; ++lane) {
                        const float xi = xc[t + lane];
                        const float si = sinf(ac * xi);
                        yc[t + lane] = xi + si * si * bc;
                    }
                    continue;
                }

                // sin² has period pi: nearest-integer reduction maps to [-pi/2, pi/2].
                const int32x4_t turns = vcvtnq_s32_f32(vmulq_f32(vax, vinv_pi));
                const float32x4_t z = vsubq_f32(vax, vmulq_f32(vcvtq_f32_s32(turns), vpi));
                const float32x4_t z2 = vmulq_f32(z, z);
                float32x4_t p = vdupq_n_f32(-1.0f / 39916800.0f);
                p = vfmaq_f32(vdupq_n_f32(1.0f / 362880.0f), p, z2);
                p = vfmaq_f32(vdupq_n_f32(-1.0f / 5040.0f), p, z2);
                p = vfmaq_f32(vdupq_n_f32(1.0f / 120.0f), p, z2);
                p = vfmaq_f32(vdupq_n_f32(-1.0f / 6.0f), p, z2);
                const float32x4_t vs = vmulq_f32(z, vfmaq_f32(vdupq_n_f32(1.0f), p, z2));
                const float32x4_t result = vfmaq_f32(vx, vbc, vmulq_f32(vs, vs));
                vst1q_f32(yc + t, result);
            }
            for (; t < T; ++t) {
                const float xi = xc[t];
                const float si = sinf(ac * xi);
                yc[t] = xi + si * si * bc;
            }
        } else
#endif
        {
            for (int64_t t = 0; t < T; t++) {
                const float xi = type_conversion_table<elem_t>::to_f32(xc[t]);
                const float si = sinf(ac * xi);
                yc[t] = type_conversion_table<elem_t>::from_f32(xi + si * si * bc);
            }
        }
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_SNAKE_LOOP_OLD}" BRAT_SNAKE_LOOP_OFFSET)
    if(BRAT_SNAKE_LOOP_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT NEON Snake: pinned fused SnakeBeta loop changed.")
    endif()
    string(REPLACE "${BRAT_SNAKE_LOOP_OLD}" "${BRAT_SNAKE_LOOP_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")
    file(WRITE "${BRAT_GGML_OPS_CPP}" "${BRAT_GGML_OPS_SOURCE}")
    message(STATUS "BRAT ARM NEON: fused F32 SnakeBeta polynomial path enabled with scalar fallback.")
endif()

# Runtime ON/OFF selector for the proven F32 NEON SnakeBeta implementation.
# ON executes the polynomial NEON path; OFF executes the original scalar sinf reference.
set(BRAT_GGML_OPS_CPP "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ops.cpp")
file(READ "${BRAT_GGML_OPS_CPP}" BRAT_GGML_OPS_SOURCE)
if(NOT BRAT_GGML_OPS_SOURCE MATCHES "BRAT_SNAKE_NEON_RUNTIME_SWITCH_V1")
    set(BRAT_SNAKE_RUNTIME_INCLUDE_OLD [=[
#include <type_traits>
#if defined(__ANDROID__) && defined(__aarch64__)
]=])
    set(BRAT_SNAKE_RUNTIME_INCLUDE_NEW [=[
#include <type_traits>
#include <atomic>
// BRAT_SNAKE_NEON_RUNTIME_SWITCH_V1: call-scoped runtime selector.
static std::atomic<bool> brat_snake_neon_enabled{true};
extern "C" void ggml_brat_snake_neon_set_enabled(bool enabled) {
    brat_snake_neon_enabled.store(enabled, std::memory_order_relaxed);
}
#if defined(__ANDROID__) && defined(__aarch64__)
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_SNAKE_RUNTIME_INCLUDE_OLD}" BRAT_SNAKE_RUNTIME_INCLUDE_OFFSET)
    if(BRAT_SNAKE_RUNTIME_INCLUDE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Snake runtime switch: include anchor changed.")
    endif()
    string(REPLACE "${BRAT_SNAKE_RUNTIME_INCLUDE_OLD}" "${BRAT_SNAKE_RUNTIME_INCLUDE_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")

    set(BRAT_SNAKE_RUNTIME_IF_OLD [=[
        if constexpr (std::is_same_v<elem_t, float>) {
            static thread_local bool brat_snake_neon_hit_reported = false;
]=])
    set(BRAT_SNAKE_RUNTIME_IF_NEW [=[
        if constexpr (std::is_same_v<elem_t, float>) {
            if (brat_snake_neon_enabled.load(std::memory_order_relaxed)) {
            static thread_local bool brat_snake_neon_hit_reported = false;
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_SNAKE_RUNTIME_IF_OLD}" BRAT_SNAKE_RUNTIME_IF_OFFSET)
    if(BRAT_SNAKE_RUNTIME_IF_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Snake runtime switch: vector path anchor changed.")
    endif()
    string(REPLACE "${BRAT_SNAKE_RUNTIME_IF_OLD}" "${BRAT_SNAKE_RUNTIME_IF_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")

    set(BRAT_SNAKE_RUNTIME_ELSE_OLD [=[
        } else
#endif
        {
            for (int64_t t = 0; t < T; t++) {
]=])
    set(BRAT_SNAKE_RUNTIME_ELSE_NEW [=[
            } else {
                static thread_local bool brat_snake_neon_off_reported = false;
                if (!brat_snake_neon_off_reported) {
                    GGML_LOG_INFO("[BRAT_SNAKE_NEON_OFF] path=scalar_sinf_reference\\n");
                    brat_snake_neon_off_reported = true;
                }
                for (int64_t t = 0; t < T; t++) {
                    const float xi = xc[t];
                    const float si = sinf(ac * xi);
                    yc[t] = xi + si * si * bc;
                }
            }
        } else
#endif
        {
            for (int64_t t = 0; t < T; t++) {
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_SNAKE_RUNTIME_ELSE_OLD}" BRAT_SNAKE_RUNTIME_ELSE_OFFSET)
    if(BRAT_SNAKE_RUNTIME_ELSE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Snake runtime switch: scalar fallback anchor changed.")
    endif()
    string(REPLACE "${BRAT_SNAKE_RUNTIME_ELSE_OLD}" "${BRAT_SNAKE_RUNTIME_ELSE_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")
    file(WRITE "${BRAT_GGML_OPS_CPP}" "${BRAT_GGML_OPS_SOURCE}")
endif()



# Extend the fused SnakeBeta CPU kernel to the batched streaming codec graph.
# The stream graph is [T, C, M]; the reference offline graph is [T, C].
set(BRAT_GGML_CPU_DISPATCH_C "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu.c")
file(READ "${BRAT_GGML_CPU_DISPATCH_C}" BRAT_GGML_CPU_DISPATCH_SOURCE)
if(NOT BRAT_GGML_CPU_DISPATCH_SOURCE MATCHES "BRAT_SNAKE_NEON_BATCH_FUSE_V1")
    set(BRAT_SNAKE_DIM_OLD [=[
            const bool dim_ok =
                x->ne[2] == 1 && x->ne[3] == 1 &&
                add->ne[2] == 1 && add->ne[3] == 1 &&
                a->ne[2] == 1 && a->ne[3] == 1 &&
                inv_b->ne[2] == 1 && inv_b->ne[3] == 1;
]=])
    set(BRAT_SNAKE_DIM_NEW [=[
            // BRAT_SNAKE_NEON_BATCH_FUSE_V1: allow the stream lane dimension M.
            const bool dim_ok =
                x->ne[3] == 1 && add->ne[3] == 1 &&
                a->ne[2] == 1 && a->ne[3] == 1 &&
                inv_b->ne[2] == 1 && inv_b->ne[3] == 1;
]=])
    string(FIND "${BRAT_GGML_CPU_DISPATCH_SOURCE}" "${BRAT_SNAKE_DIM_OLD}" BRAT_SNAKE_DIM_OFFSET)
    if(BRAT_SNAKE_DIM_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Snake batch fusion: pinned GGML fusion dimension guard changed.")
    endif()
    string(REPLACE "${BRAT_SNAKE_DIM_OLD}" "${BRAT_SNAKE_DIM_NEW}" BRAT_GGML_CPU_DISPATCH_SOURCE "${BRAT_GGML_CPU_DISPATCH_SOURCE}")
    file(WRITE "${BRAT_GGML_CPU_DISPATCH_C}" "${BRAT_GGML_CPU_DISPATCH_SOURCE}")
endif()

set(BRAT_GGML_OPS_CPP "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ops.cpp")
file(READ "${BRAT_GGML_OPS_CPP}" BRAT_GGML_OPS_SOURCE)
if(NOT BRAT_GGML_OPS_SOURCE MATCHES "BRAT_SNAKE_NEON_BATCH_KERNEL_V1")
    set(BRAT_SNAKE_M_OLD [=[
    const int64_t C = x->ne[1];
]=])
    set(BRAT_SNAKE_M_NEW [=[
    const int64_t C = x->ne[1];
    const int64_t M = x->ne[2];
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_SNAKE_M_OLD}" BRAT_SNAKE_M_OFFSET)
    if(BRAT_SNAKE_M_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Snake batch kernel: pinned fused handler shape block changed.")
    endif()
    string(REPLACE "${BRAT_SNAKE_M_OLD}" "${BRAT_SNAKE_M_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")

    set(BRAT_SNAKE_BATCH_LOOP_OLD [=[
    for (int64_t c = ith; c < C; c += nth) {
        const float ac = ad[c];
        const float bc = bd[c];
        const elem_t * xc = xd + c * T;
        elem_t       * yc = yd + c * T;
]=])
    set(BRAT_SNAKE_BATCH_LOOP_NEW [=[
    // BRAT_SNAKE_NEON_BATCH_KERNEL_V1: process every independent stream lane.
    for (int64_t m = 0; m < M; ++m) {
      for (int64_t c = ith; c < C; c += nth) {
        const float ac = ad[c];
        const float bc = bd[c];
        const elem_t * xc = xd + (m * C + c) * T;
        elem_t       * yc = yd + (m * C + c) * T;
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_SNAKE_BATCH_LOOP_OLD}" BRAT_SNAKE_BATCH_LOOP_OFFSET)
    if(BRAT_SNAKE_BATCH_LOOP_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Snake batch kernel: fused channel loop changed.")
    endif()
    string(REPLACE "${BRAT_SNAKE_BATCH_LOOP_OLD}" "${BRAT_SNAKE_BATCH_LOOP_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")

    set(BRAT_SNAKE_BATCH_END_OLD [=[
    }
}

void ggml_compute_forward_snake_fused(
]=])
    set(BRAT_SNAKE_BATCH_END_NEW [=[
      }
    }
}

void ggml_compute_forward_snake_fused(
]=])
    string(FIND "${BRAT_GGML_OPS_SOURCE}" "${BRAT_SNAKE_BATCH_END_OLD}" BRAT_SNAKE_BATCH_END_OFFSET)
    if(BRAT_SNAKE_BATCH_END_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Snake batch kernel: fused handler ending changed.")
    endif()
    string(REPLACE "${BRAT_SNAKE_BATCH_END_OLD}" "${BRAT_SNAKE_BATCH_END_NEW}" BRAT_GGML_OPS_SOURCE "${BRAT_GGML_OPS_SOURCE}")
    file(WRITE "${BRAT_GGML_OPS_CPP}" "${BRAT_GGML_OPS_SOURCE}")
endif()

# Native ARM DotProd path for Q8_0 x Q8_0 dot products.
# The path is selected only after the Android HWCAP_ASIMDDP runtime check.
set(BRAT_GGML_ARM_QUANTS_C "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/arch/arm/quants.c")
file(READ "${BRAT_GGML_ARM_QUANTS_C}" BRAT_GGML_ARM_QUANTS_SOURCE)
if(NOT BRAT_GGML_ARM_QUANTS_SOURCE MATCHES "BRAT_Q8_SDOT_NATIVE_V1")
    set(BRAT_Q8_INCLUDE_OLD [=[
#include <stdlib.h> // for qsort
]=])
    set(BRAT_Q8_INCLUDE_NEW [=[
#include <stdlib.h> // for qsort
#if defined(__ANDROID__) && defined(__aarch64__) && defined(__clang__)
#include <arm_neon.h>
#include <sys/auxv.h>
#ifndef HWCAP_ASIMDDP
#define HWCAP_ASIMDDP (1UL << 20)
#endif
#endif
]=])
    string(FIND "${BRAT_GGML_ARM_QUANTS_SOURCE}" "${BRAT_Q8_INCLUDE_OLD}" BRAT_Q8_INCLUDE_OFFSET)
    if(BRAT_Q8_INCLUDE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Q8 SDOT: pinned ARM quants.c include block changed.")
    endif()
    string(REPLACE "${BRAT_Q8_INCLUDE_OLD}" "${BRAT_Q8_INCLUDE_NEW}" BRAT_GGML_ARM_QUANTS_SOURCE "${BRAT_GGML_ARM_QUANTS_SOURCE}")

    set(BRAT_Q8_DOT_ANCHOR [=[
void ggml_vec_dot_q8_0_q8_0(int n, float * GGML_RESTRICT s, size_t bs, const void * GGML_RESTRICT vx, size_t bx, const void * GGML_RESTRICT vy, size_t by, int nrc) {
]=])
    set(BRAT_Q8_DOT_INSERT [=[
#if defined(BRAT_GGML_Q8_0_SDOT) && defined(__ANDROID__) && defined(__aarch64__) && defined(__clang__)
__attribute__((target("arch=armv8.2-a+dotprod")))
static float brat_q8_0_dot_sdot(int n, const block_q8_0 * x, const block_q8_0 * y) {
    const int nb = n / QK8_0;
    float sum = 0.0f;
    for (int ib = 0; ib < nb; ++ib) {
        int32x4_t acc = vdupq_n_s32(0);
        acc = vdotq_s32(acc, vld1q_s8(x[ib].qs),      vld1q_s8(y[ib].qs));
        acc = vdotq_s32(acc, vld1q_s8(x[ib].qs + 16), vld1q_s8(y[ib].qs + 16));
        const int32_t dot = vaddvq_s32(acc);
        sum += GGML_CPU_FP16_TO_FP32(x[ib].d) *
               GGML_CPU_FP16_TO_FP32(y[ib].d) * (float) dot;
    }
    return sum;
}

static bool brat_q8_0_sdot_available(void) {
    // C11 does not permit a function call in a static initializer; cache the
    // HWCAP probe with atomics because GGML worker threads enter this in parallel.
    static int available = -1;
    int cached = __atomic_load_n(&available, __ATOMIC_RELAXED);
    if (cached < 0) {
        const int detected = (getauxval(AT_HWCAP) & HWCAP_ASIMDDP) != 0;
        static int capability_logged = 0;
        if (__atomic_exchange_n(&capability_logged, 1, __ATOMIC_RELAXED) == 0) {
            GGML_LOG_INFO("[BRAT_Q8_0_SDOT_CAPABILITY] HWCAP_ASIMDDP=%d\n", detected);
        }
        int expected = -1;
        (void) __atomic_compare_exchange_n(&available, &expected, detected, 0,
                                           __ATOMIC_RELAXED, __ATOMIC_RELAXED);
        cached = __atomic_load_n(&available, __ATOMIC_RELAXED);
    }
    return cached != 0;
}
#endif

// BRAT_Q8_SDOT_NATIVE_V1: runtime-gated native signed-int8 dot product.
void ggml_vec_dot_q8_0_q8_0(int n, float * GGML_RESTRICT s, size_t bs, const void * GGML_RESTRICT vx, size_t bx, const void * GGML_RESTRICT vy, size_t by, int nrc) {
#if defined(BRAT_GGML_Q8_0_SDOT) && defined(__ANDROID__) && defined(__aarch64__) && defined(__clang__)
    const bool brat_sdot_capable = brat_q8_0_sdot_available();
    if (nrc != 1) {
        static int nrc_fallback_logged = 0;
        if (__atomic_exchange_n(&nrc_fallback_logged, 1, __ATOMIC_RELAXED) == 0) {
            GGML_LOG_INFO("[BRAT_Q8_0_SDOT_FALLBACK] reason=nrc_not_one nrc=%d\n", nrc);
        }
    } else if (!brat_sdot_capable) {
        static int capability_fallback_logged = 0;
        if (__atomic_exchange_n(&capability_fallback_logged, 1, __ATOMIC_RELAXED) == 0) {
            GGML_LOG_INFO("[BRAT_Q8_0_SDOT_FALLBACK] reason=dotprod_unavailable\n");
        }
    }
    if (nrc == 1 && brat_sdot_capable) {
        static int logged = 0;
        if (__atomic_exchange_n(&logged, 1, __ATOMIC_RELAXED) == 0) {
            GGML_LOG_INFO("[BRAT_Q8_0_SDOT_HIT] kernel=vdotq_s32 block=Q8_0\n");
        }
        *s = brat_q8_0_dot_sdot(n, (const block_q8_0 *) vx, (const block_q8_0 *) vy);
        return;
    }
#endif
]=])
    string(FIND "${BRAT_GGML_ARM_QUANTS_SOURCE}" "${BRAT_Q8_DOT_ANCHOR}" BRAT_Q8_DOT_OFFSET)
    if(BRAT_Q8_DOT_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Q8 SDOT: pinned Q8_0 dot function signature changed.")
    endif()
    string(REPLACE "${BRAT_Q8_DOT_ANCHOR}" "${BRAT_Q8_DOT_INSERT}" BRAT_GGML_ARM_QUANTS_SOURCE "${BRAT_GGML_ARM_QUANTS_SOURCE}")
    file(WRITE "${BRAT_GGML_ARM_QUANTS_C}" "${BRAT_GGML_ARM_QUANTS_SOURCE}")
endif()

# Migrate an already-patched native Q8 dot kernel away from the retired DAC flag.
if(BRAT_GGML_ARM_QUANTS_SOURCE MATCHES "BRAT_Q8_SDOT_NATIVE_V1" AND
   BRAT_GGML_ARM_QUANTS_SOURCE MATCHES "BRAT_DAC_INT8_SDOT")
    string(REPLACE "BRAT_DAC_INT8_SDOT" "BRAT_GGML_Q8_0_SDOT" BRAT_GGML_ARM_QUANTS_SOURCE "${BRAT_GGML_ARM_QUANTS_SOURCE}")
    file(WRITE "${BRAT_GGML_ARM_QUANTS_C}" "${BRAT_GGML_ARM_QUANTS_SOURCE}")
endif()

# Ensure diagnostics are also injected into already-patched FetchContent trees.
# This keeps incremental Android builds from silently retaining an uninstrumented kernel.
file(READ "${BRAT_KLEIDIAI_CPP}" BRAT_KLEIDIAI_DIAG_SOURCE)
if(NOT BRAT_KLEIDIAI_DIAG_SOURCE MATCHES "BRAT_Q8_0_SDOT_CANDIDATE")
    set(BRAT_Q8_CANDIDATE_OLD [=[
            if (dst->src[0]->type == GGML_TYPE_Q8_0) {
                handled = false;
            } else
]=])
    set(BRAT_Q8_CANDIDATE_NEW [=[
            if (dst->src[0]->type == GGML_TYPE_Q8_0) {
                static int brat_q8_candidate_logged = 0;
                if (__atomic_exchange_n(&brat_q8_candidate_logged, 1, __ATOMIC_RELAXED) == 0) {
                    GGML_LOG_INFO("[BRAT_Q8_0_SDOT_CANDIDATE] src0=%s src1=%s ne0=%lld ne1=%lld\n",
                        ggml_type_name(dst->src[0]->type), ggml_type_name(dst->src[1]->type),
                        (long long) dst->src[0]->ne[0], (long long) dst->src[0]->ne[1]);
                }
                handled = false;
            } else
]=])
    string(FIND "${BRAT_KLEIDIAI_DIAG_SOURCE}" "${BRAT_Q8_CANDIDATE_OLD}" BRAT_Q8_CANDIDATE_OFFSET)
    if(BRAT_Q8_CANDIDATE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Q8 SDOT diagnostics: KleidiAI Q8_0 dispatch anchor changed.")
    endif()
    string(REPLACE "${BRAT_Q8_CANDIDATE_OLD}" "${BRAT_Q8_CANDIDATE_NEW}" BRAT_KLEIDIAI_DIAG_SOURCE "${BRAT_KLEIDIAI_DIAG_SOURCE}")
    file(WRITE "${BRAT_KLEIDIAI_CPP}" "${BRAT_KLEIDIAI_DIAG_SOURCE}")
endif()

file(READ "${BRAT_GGML_ARM_QUANTS_C}" BRAT_GGML_ARM_QUANTS_DIAG_SOURCE)
if(BRAT_GGML_ARM_QUANTS_DIAG_SOURCE MATCHES "BRAT_Q8_SDOT_NATIVE_V1" AND
   NOT BRAT_GGML_ARM_QUANTS_DIAG_SOURCE MATCHES "BRAT_Q8_0_SDOT_CAPABILITY")
    set(BRAT_Q8_CAP_OLD [=[
        const int detected = (getauxval(AT_HWCAP) & HWCAP_ASIMDDP) != 0;
]=])
    set(BRAT_Q8_CAP_NEW [=[
        const int detected = (getauxval(AT_HWCAP) & HWCAP_ASIMDDP) != 0;
        static int capability_logged = 0;
        if (__atomic_exchange_n(&capability_logged, 1, __ATOMIC_RELAXED) == 0) {
            GGML_LOG_INFO("[BRAT_Q8_0_SDOT_CAPABILITY] HWCAP_ASIMDDP=%d\n", detected);
        }
]=])
    string(FIND "${BRAT_GGML_ARM_QUANTS_DIAG_SOURCE}" "${BRAT_Q8_CAP_OLD}" BRAT_Q8_CAP_OFFSET)
    if(BRAT_Q8_CAP_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Q8 SDOT diagnostics: HWCAP probe anchor changed.")
    endif()
    string(REPLACE "${BRAT_Q8_CAP_OLD}" "${BRAT_Q8_CAP_NEW}" BRAT_GGML_ARM_QUANTS_DIAG_SOURCE "${BRAT_GGML_ARM_QUANTS_DIAG_SOURCE}")

    set(BRAT_Q8_CALL_OLD [=[
    if (nrc == 1 && brat_q8_0_sdot_available()) {
]=])
    set(BRAT_Q8_CALL_NEW [=[
    const bool brat_sdot_capable = brat_q8_0_sdot_available();
    if (nrc != 1) {
        static int nrc_fallback_logged = 0;
        if (__atomic_exchange_n(&nrc_fallback_logged, 1, __ATOMIC_RELAXED) == 0) {
            GGML_LOG_INFO("[BRAT_Q8_0_SDOT_FALLBACK] reason=nrc_not_one nrc=%d\n", nrc);
        }
    } else if (!brat_sdot_capable) {
        static int capability_fallback_logged = 0;
        if (__atomic_exchange_n(&capability_fallback_logged, 1, __ATOMIC_RELAXED) == 0) {
            GGML_LOG_INFO("[BRAT_Q8_0_SDOT_FALLBACK] reason=dotprod_unavailable\n");
        }
    }
    if (nrc == 1 && brat_sdot_capable) {
]=])
    string(FIND "${BRAT_GGML_ARM_QUANTS_DIAG_SOURCE}" "${BRAT_Q8_CALL_OLD}" BRAT_Q8_CALL_OFFSET)
    if(BRAT_Q8_CALL_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Q8 SDOT diagnostics: native dispatch condition changed.")
    endif()
    string(REPLACE "${BRAT_Q8_CALL_OLD}" "${BRAT_Q8_CALL_NEW}" BRAT_GGML_ARM_QUANTS_DIAG_SOURCE "${BRAT_GGML_ARM_QUANTS_DIAG_SOURCE}")
    string(REPLACE "BRAT_Q8_SDOT_NATIVE_V1" "BRAT_Q8_SDOT_NATIVE_V1 BRAT_Q8_SDOT_DIAGNOSTICS_V1" BRAT_GGML_ARM_QUANTS_DIAG_SOURCE "${BRAT_GGML_ARM_QUANTS_DIAG_SOURCE}")
    file(WRITE "${BRAT_GGML_ARM_QUANTS_C}" "${BRAT_GGML_ARM_QUANTS_DIAG_SOURCE}")
endif()


# K-quant SDOT dispatch is temporarily disabled for a controlled RTF regression bisect.
# Keep upstream ggml_vdotq_s32 kernels intact. The Q8_0 SDOT path above is unchanged.
# Also undo the V1 patch in an already-configured FetchContent tree: CMake/Gradle
# caches may preserve the previously modified quants.c between builds.
file(READ "${BRAT_GGML_ARM_QUANTS_C}" BRAT_GGML_ARM_QUANTS_DOTPROD_SOURCE)
if(BRAT_GGML_ARM_QUANTS_DOTPROD_SOURCE MATCHES "BRAT_ARM_DOTPROD_KERNEL_V1")
    set(BRAT_DOTPROD_HELPER_REMOVE [=[
// BRAT_ARM_DOTPROD_KERNEL_V1: runtime-gated native DotProd for K-quant kernels.
__attribute__((target("arch=armv8.2-a+dotprod")))
static int32x4_t brat_arm_dotprod_vdotq_s32(int32x4_t acc, int8x16_t a, int8x16_t b) {
    return vdotq_s32(acc, a, b);
}

static inline int32x4_t brat_arm_vdotq_s32(int32x4_t acc, int8x16_t a, int8x16_t b) {
    if (brat_q8_0_sdot_available()) {
        static int logged = 0;
        if (__atomic_exchange_n(&logged, 1, __ATOMIC_RELAXED) == 0) {
            GGML_LOG_INFO("[BRAT_ARM_DOTPROD_HIT] kernel=QK_quant_dot\n");
        }
        return brat_arm_dotprod_vdotq_s32(acc, a, b);
    }
    return ggml_vdotq_s32(acc, a, b);
}
]=])
    string(FIND "${BRAT_GGML_ARM_QUANTS_DOTPROD_SOURCE}" "${BRAT_DOTPROD_HELPER_REMOVE}" BRAT_DOTPROD_REMOVE_OFFSET)
    if(BRAT_DOTPROD_REMOVE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT ARM DotProd bisect: cached helper block changed; refusing a partial unpatch.")
    endif()
    string(REPLACE "${BRAT_DOTPROD_HELPER_REMOVE}" "" BRAT_GGML_ARM_QUANTS_DOTPROD_SOURCE
        "${BRAT_GGML_ARM_QUANTS_DOTPROD_SOURCE}")
    string(REPLACE "brat_arm_vdotq_s32(" "ggml_vdotq_s32("
        BRAT_GGML_ARM_QUANTS_DOTPROD_SOURCE "${BRAT_GGML_ARM_QUANTS_DOTPROD_SOURCE}")
    file(WRITE "${BRAT_GGML_ARM_QUANTS_C}" "${BRAT_GGML_ARM_QUANTS_DOTPROD_SOURCE}")
endif()
