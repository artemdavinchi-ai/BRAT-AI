# BRAT_DAC_Q8_GUARD_V1: prove that all 26 ordinary DAC convolutions are loaded and routed through Q8 GEMM.
set(BRAT_DAC_WEIGHTS_FILE "${qwentts_source_SOURCE_DIR}/src/gguf-weights.h")
set(BRAT_DAC_DECODER_FILE "${qwentts_source_SOURCE_DIR}/src/dac-decoder-v2.h")
set(BRAT_DAC_CONV_FILE "${qwentts_source_SOURCE_DIR}/src/causal-trans-conv.h")

file(READ "${BRAT_DAC_WEIGHTS_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_COUNTER_DECLS_V2")
    set(OLD [=[
static struct ggml_tensor * gf_load_conv(WeightCtx * wctx, const GGUFModel & gf, const std::string & name) {
]=])
    set(NEW [=[
/* BRAT_DAC_Q8_COUNTER_DECLS_V2 */
static int brat_dac_q8_loaded_count = 0;
static struct ggml_tensor * gf_load_conv(WeightCtx * wctx, const GGUFModel & gf, const std::string & name) {
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "DAC Q8 guard: gf_load_conv declaration anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")
    set(OLD [=[
        if (written != bytes) qt_throw("[DAC Q8] quantized byte count mismatch for '%s'", name.c_str());
        wctx->pending.push_back({ tensor, qbuf.get(), bytes, 0 });
]=])
    set(NEW [=[
        if (written != bytes) qt_throw("[DAC Q8] quantized byte count mismatch for '%s'", name.c_str());
        ++brat_dac_q8_loaded_count;
        qt_log(QT_LOG_INFO, "[BRAT_DAC_Q8_LOAD] name=%s src=%s K=%lld OC=%lld dst=q8_0",
               name.c_str(), ggml_type_name(src->type), (long long) brat_k, (long long) brat_oc);
        wctx->pending.push_back({ tensor, qbuf.get(), bytes, 0 });
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "DAC Q8 guard: quantized load accounting anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")
    file(WRITE "${BRAT_DAC_WEIGHTS_FILE}" "${S}")
endif()

file(READ "${BRAT_DAC_WEIGHTS_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_ENTRY_DIAG_V2")
    set(OLD [=[
    struct ggml_tensor * src    = ggml_get_tensor(gf.meta, name.c_str());
    int                  n_dims = ggml_n_dims(src);
]=])
    set(NEW [=[
    struct ggml_tensor * src    = ggml_get_tensor(gf.meta, name.c_str());
    int                  n_dims = ggml_n_dims(src);
    // BRAT_DAC_Q8_ENTRY_DIAG_V2: report every target tensor before conversion gating.
    if (name.rfind("tok_dec.dec.", 0) == 0) {
        qt_log(QT_LOG_INFO, "[BRAT_DAC_Q8_TENSOR] name=%s type=%s dims=%d ne0=%lld ne1=%lld ne2=%lld ne3=%lld K=%lld",
               name.c_str(), ggml_type_name(src->type), n_dims,
               (long long) src->ne[0], (long long) src->ne[1],
               (long long) src->ne[2], (long long) src->ne[3],
               (long long) (src->ne[0] * src->ne[1]));
    }
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "DAC Q8 diagnostics: gf_load_conv entry anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")
    file(WRITE "${BRAT_DAC_WEIGHTS_FILE}" "${S}")
endif()
file(READ "${BRAT_DAC_DECODER_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_EXPECT_26_V4")
    set(OLD [=[
static bool dac_decoder_load(QwenDACDecoder * d, const GGUFModel & gf, ggml_backend_t backend) {
]=])
    set(NEW [=[
static bool dac_decoder_load(QwenDACDecoder * d, const GGUFModel & gf, ggml_backend_t backend) {
    brat_dac_q8_loaded_count = 0;
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "DAC Q8 guard: decoder load reset anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")

    set(OLD [=[
    if (!wctx_alloc(&wctx, backend)) {
]=])
    set(NEW [=[
    // BRAT_DAC_Q8_EXPECT_26_V4: never silently run a mixed-precision DAC.
    if (brat_dac_q8_loaded_count != 26) {
        qt_throw("[DAC Q8] FATAL: converted=%d expected=26; refusing native convolution fallback",
                 brat_dac_q8_loaded_count);
    }
    qt_log(QT_LOG_INFO, "[BRAT_DAC_Q8_LOAD_SUMMARY] converted=%d expected=26", brat_dac_q8_loaded_count);

    if (!wctx_alloc(&wctx, backend)) {
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "DAC Q8 guard: decoder load summary anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")
    file(WRITE "${BRAT_DAC_DECODER_FILE}" "${S}")
endif()

file(READ "${BRAT_DAC_CONV_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_ROUTE_LOG_V2")
    set(OLD [=[
    if (w->type == GGML_TYPE_Q8_0) {
        // BRAT_DAC_Q8_0_IM2COL_V3: keep im2col's kernel geometry 4D [K,1,IC,OC].
]=])
    set(NEW [=[
    if (w->type == GGML_TYPE_Q8_0) {
        // BRAT_DAC_Q8_ROUTE_LOG_V2
        qt_log(QT_LOG_INFO, "[BRAT_DAC_Q8_CONV] route=im2col_mul_mat kernel_width=%d in_channels=%lld out_channels=%lld",
               k, (long long) x->ne[1], (long long) w->ne[2]);
        // BRAT_DAC_Q8_0_IM2COL_V3: keep im2col kernel geometry 4D.
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "DAC Q8 guard: Q8 convolution route anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")

    set(OLD [=[
    struct ggml_tensor * y =
        ggml_conv_2d_direct(ctx, ggml_reshape_4d(ctx, w, w->ne[0], 1, w->ne[1], w->ne[2]),
]=])
    set(NEW [=[
    qt_throw("[DAC Q8] FATAL: ordinary DAC convolution '%s' reached non-Q8 weight type %s",
             w->name, ggml_type_name(w->type));
    struct ggml_tensor * y =
        ggml_conv_2d_direct(ctx, ggml_reshape_4d(ctx, w, w->ne[0], 1, w->ne[1], w->ne[2]),
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "DAC Q8 guard: legacy convolution fallback anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")
    file(WRITE "${BRAT_DAC_CONV_FILE}" "${S}")
endif()



# BRAT_Q8_CODEC_WIDE_V1: extend the same checked Q8 loader to codec encoder
# and pre-convolution weights. Keep depthwise on its required F16 stock op.
set(BRAT_CODEC_PIPELINE_CPP "${qwentts_source_SOURCE_DIR}/src/pipeline-codec.cpp")
file(READ "${BRAT_DAC_WEIGHTS_FILE}" S)
if(NOT S MATCHES "BRAT_Q8_CODEC_WIDE_V1")
    set(OLD [=[
    const bool brat_dac = name.rfind("tok_dec.dec.", 0) == 0;
    const int64_t brat_k = src->ne[0] * src->ne[1];
    const int64_t brat_kpad = (brat_k + 31) & ~INT64_C(31);
]=])
    set(NEW [=[
    // All ordinary codec convolutions share this loader. Depthwise remains
    // F16 because stock ggml_conv_1d_dw internally requires F16 im2col.
    const bool brat_dac = true;
    const bool brat_depthwise = name.find(".dwconv.weight") != std::string::npos;
    const int64_t brat_k = src->ne[0] * src->ne[1];
    const int64_t brat_kpad = brat_k;
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "BRAT Q8 wide: loader geometry anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")

    set(OLD [=[
    if (brat_dac && n_dims >= 2 && brat_k > 0 && brat_oc > 0 && brat_type_ok) {
]=])
    set(NEW [=[
    if (brat_dac && !brat_depthwise && n_dims >= 2 && brat_k > 0 &&
        (brat_k % 32) == 0 && brat_oc > 0 && brat_type_ok) {
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "BRAT Q8 wide: eligibility anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")

    set(OLD [=[
    if (src->type == GGML_TYPE_F16) {
        return gf_load_tensor(wctx, gf, name);
    }
    if (src->type != GGML_TYPE_F32 && src->type != GGML_TYPE_BF16) {
]=])
    set(NEW [=[
    if (brat_depthwise) {
        return gf_load_tensor(wctx, gf, name);
    }
    // Explicit F32 fallback for non-block-aligned convolution rows.
    return gf_load_tensor_f32(wctx, gf, name);
    if (src->type != GGML_TYPE_F32 && src->type != GGML_TYPE_BF16) {
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "BRAT Q8 wide: F32 fallback anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")
    file(WRITE "${BRAT_DAC_WEIGHTS_FILE}" "${S}")
endif()

# Remove the invalid private ggml_cgraph field inspection that prevented C++
# compilation. Keep the public status diagnostic.
file(READ "${BRAT_CODEC_PIPELINE_CPP}" S)
if(S MATCHES "BRAT_DAC_Q8_STREAM_FAILURE_NODES_V1")
    set(OLD [=[
    if (st != GGML_STATUS_SUCCESS) {
        qt_log(QT_LOG_ERROR, "[BRAT_DAC_Q8_STREAM_FAILURE_NODES_V1] status=%d nodes=%d",
               (int) st, sg->gf->n_nodes);
        for (int i = 0; i < sg->gf->n_nodes; ++i) {
            const struct ggml_tensor * node = sg->gf->nodes[i];
            qt_log(QT_LOG_ERROR,
                "[BRAT_DAC_Q8_FAIL_NODE] index=%d name=%s op=%s type=%s ne=[%lld,%lld,%lld,%lld]",
                i, node->name[0] ? node->name : "(unnamed)", ggml_op_name(node->op),
                ggml_type_name(node->type), (long long) node->ne[0], (long long) node->ne[1],
                (long long) node->ne[2], (long long) node->ne[3]);
        }
        return false;
    }
]=])
    set(NEW [=[
    if (st != GGML_STATUS_SUCCESS) {
        qt_log(QT_LOG_ERROR, "[BRAT_DAC_Q8_STREAM_FAILURE_V2] graph_compute status=%d", (int) st);
        return false;
    }
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "BRAT Q8 wide: invalid graph diagnostics anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")
    file(WRITE "${BRAT_CODEC_PIPELINE_CPP}" "${S}")
endif()
