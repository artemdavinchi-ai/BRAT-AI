# BRAT_DAC_Q8_GUARD_V1: prove that all 26 ordinary DAC convolutions are loaded and routed through Q8 GEMM.
set(BRAT_DAC_WEIGHTS_FILE "${qwentts_source_SOURCE_DIR}/src/gguf-weights.h")
set(BRAT_DAC_DECODER_FILE "${qwentts_source_SOURCE_DIR}/src/dac-decoder-v2.h")
set(BRAT_DAC_CONV_FILE "${qwentts_source_SOURCE_DIR}/src/causal-trans-conv.h")

file(READ "${BRAT_DAC_WEIGHTS_FILE}" S)
if(NOT S MATCHES "static int brat_dac_q8_calls")
    set(OLD [=[
static struct ggml_tensor * gf_load_conv(WeightCtx * wctx, const GGUFModel & gf, const std::string & name) {
]=])
    set(NEW [=[
/* BRAT_DAC_Q8_LOAD_COUNTER_V1: reset per decoder load and verify all 26 kernels. */
static int brat_dac_q8_loaded_count = 0;
static int brat_dac_q8_calls = 0;
static int brat_dac_q8_seen = 0;
static int brat_dac_q8_dims_ok = 0;
static int brat_dac_q8_k32_ok = 0;
static int brat_dac_q8_type_ok = 0;
static std::string brat_dac_q8_last_name;
static std::string brat_dac_q8_last_type;
static int brat_dac_q8_last_dims = 0;
static int64_t brat_dac_q8_last_k = 0;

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
    brat_dac_q8_calls = 0;
    brat_dac_q8_seen = 0;
    brat_dac_q8_dims_ok = 0;
    brat_dac_q8_k32_ok = 0;
    brat_dac_q8_type_ok = 0;
    brat_dac_q8_last_name.clear();
    brat_dac_q8_last_type.clear();
    brat_dac_q8_last_dims = 0;
    brat_dac_q8_last_k = 0;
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
    // BRAT_DAC_Q8_EXPECT_26_V1: fail closed; never silently benchmark a partial conversion.
    if (brat_dac_q8_loaded_count != 26) {
        qt_throw("[DAC Q8] expected 26 quantized conv weights, loaded %d; calls=%d dac=%d dims_ok=%d k32_ok=%d type_ok=%d last=%s type=%s dims=%d K=%lld",
                 brat_dac_q8_loaded_count, brat_dac_q8_calls, brat_dac_q8_seen,
                 brat_dac_q8_dims_ok, brat_dac_q8_k32_ok, brat_dac_q8_type_ok,
                 brat_dac_q8_last_name.c_str(), brat_dac_q8_last_type.c_str(),
                 brat_dac_q8_last_dims, (long long) brat_dac_q8_last_k);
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


# Instrument the loader entry separately from the conversion patch. This also
# works when Gradle reuses a FetchContent tree carrying an older Q8 patch.
file(READ "${BRAT_DAC_WEIGHTS_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_ENTRY_DIAG_V1")
    set(OLD [=[
    struct ggml_tensor * src    = ggml_get_tensor(gf.meta, name.c_str());
    int                  n_dims = ggml_n_dims(src);
]=])
    set(NEW [=[
    struct ggml_tensor * src    = ggml_get_tensor(gf.meta, name.c_str());
    int                  n_dims = ggml_n_dims(src);
    // BRAT_DAC_Q8_ENTRY_DIAG_V1: count entry independently of the Q8 conversion patch.
    ++brat_dac_q8_calls;
    brat_dac_q8_last_name = name;
    brat_dac_q8_last_type = ggml_type_name(src->type);
    brat_dac_q8_last_dims = n_dims;
    brat_dac_q8_last_k = src->ne[0] * src->ne[1];
    if (name.rfind("tok_dec.dec.", 0) == 0) {
        ++brat_dac_q8_seen;
        if (n_dims >= 2) ++brat_dac_q8_dims_ok;
        if (brat_dac_q8_last_k > 0 && brat_dac_q8_last_k % 32 == 0) ++brat_dac_q8_k32_ok;
        if (src->type == GGML_TYPE_F32 || src->type == GGML_TYPE_F16 || src->type == GGML_TYPE_BF16) ++brat_dac_q8_type_ok;
    }
]=])
    string(FIND "${S}" "${OLD}" P)
    if(P EQUAL -1)
        message(FATAL_ERROR "DAC Q8 entry diagnostics: gf_load_conv src/n_dims anchor missing")
    endif()
    string(REPLACE "${OLD}" "${NEW}" S "${S}")
    file(WRITE "${BRAT_DAC_WEIGHTS_FILE}" "${S}")
endif()

message(STATUS "BRAT DAC Q8 guard active: require exactly 26 Q8_0 conv weights.")
