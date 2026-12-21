# BRAT_DAC_Q8_GUARD_V1: prove that all 26 ordinary DAC convolutions are loaded and routed through Q8 GEMM.
set(BRAT_DAC_WEIGHTS_FILE "${qwentts_source_SOURCE_DIR}/src/gguf-weights.h")
set(BRAT_DAC_DECODER_FILE "${qwentts_source_SOURCE_DIR}/src/dac-decoder-v2.h")
set(BRAT_DAC_CONV_FILE "${qwentts_source_SOURCE_DIR}/src/causal-trans-conv.h")

file(READ "${BRAT_DAC_WEIGHTS_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_LOAD_COUNTER_V1")
    set(OLD [=[
static struct ggml_tensor * gf_load_conv(WeightCtx * wctx, const GGUFModel & gf, const std::string & name) {
]=])
    set(NEW [=[
/* BRAT_DAC_Q8_LOAD_COUNTER_V1: reset per decoder load and verify all 26 kernels. */
static int brat_dac_q8_loaded_count = 0;

static struct ggml_tensor * gf_load_conv(WeightCtx * wctx, const GGUFModel & gf, const std::string & name) {
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "DAC Q8 guard: gf_load_conv counter anchor missing")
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

file(READ "${BRAT_DAC_DECODER_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_EXPECT_26_V1")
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
    d->conv_post_b = gf_load_tensor(&wctx, gf, "tok_dec.dec.6.conv.bias");
]=])
    set(NEW [=[
    d->conv_post_b = gf_load_tensor(&wctx, gf, "tok_dec.dec.6.conv.bias");

    // BRAT_DAC_Q8_EXPECT_26_V1: fail closed; never silently benchmark a partial conversion.
    if (brat_dac_q8_loaded_count != 26) {
        qt_throw("[DAC Q8] expected 26 quantized conv weights, loaded %d", brat_dac_q8_loaded_count);
    }
    qt_log(QT_LOG_INFO, "[BRAT_DAC_Q8_LOAD_SUMMARY] converted=%d expected=26", brat_dac_q8_loaded_count);
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "DAC Q8 guard: decoder load summary anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")
    file(WRITE "${BRAT_DAC_DECODER_FILE}" "${S}")
endif()

file(READ "${BRAT_DAC_CONV_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_ROUTE_LOG_V1")
    set(OLD [=[
    if (w->type == GGML_TYPE_Q8_0) {
        // BRAT_DAC_Q8_0_IM2COL_V1: GGML packs F32 patches to Q8_0.
]=])
    set(NEW [=[
    if (w->type == GGML_TYPE_Q8_0) {
        // BRAT_DAC_Q8_ROUTE_LOG_V1
        qt_log(QT_LOG_INFO, "[BRAT_DAC_Q8_CONV] route=im2col_mul_mat kernel_width=%d in_channels=%lld out_channels=%lld",
               k, (long long) x->ne[1], (long long) w->ne[2]);
        // BRAT_DAC_Q8_0_IM2COL_V1: GGML packs F32 patches to Q8_0.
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
    qt_log(QT_LOG_WARN, "[BRAT_DAC_Q8_CONV] route=legacy_conv_2d_direct weight_type=%s",
           ggml_type_name(w->type));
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

message(STATUS "BRAT DAC Q8 guard active: require exactly 26 Q8_0 conv weights.")
