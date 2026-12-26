# BRAT-only diagnostic: dump actual GGUF dtypes and shapes of linear GEMM weights.
# This changes no tensor data, graph nodes, dispatch, or compute path.

set(BRAT_TALKER_WEIGHTS "${qwentts_source_SOURCE_DIR}/src/talker-weights.h")
set(BRAT_CP_WEIGHTS "${qwentts_source_SOURCE_DIR}/src/code-predictor-weights.h")

file(READ "${BRAT_TALKER_WEIGHTS}" BRAT_TALKER_SOURCE)
if(NOT BRAT_TALKER_SOURCE MATCHES "BRAT_GEMM_DTYPE_INVENTORY")
    set(BRAT_TALKER_ANCHOR [=[
    if (!wctx_alloc(&wctx, backend)) {
]=])
    set(BRAT_TALKER_INSERT [=[
    // BRAT_GEMM_DTYPE_INVENTORY: metadata only; no weight reads or conversions.
    auto brat_log_gemm_dtype = [](const char * model, const struct ggml_tensor * t) {
        if (t == nullptr) return;
        qt_log(QT_LOG_INFO,
               "[Perf] GEMM_DTYPE model=%s name=%s type=%s ne0=%lld ne1=%lld ne2=%lld ne3=%lld",
               model, t->name, ggml_type_name(t->type),
               (long long) t->ne[0], (long long) t->ne[1],
               (long long) t->ne[2], (long long) t->ne[3]);
    };
    brat_log_gemm_dtype("talker", tw->codec_head_w);
    for (size_t i = 0; i < tw->layers.size(); ++i) {
        const TalkerLayer & layer = tw->layers[i];
        if (layer.attn.qkv_w) {
            brat_log_gemm_dtype("talker", layer.attn.qkv_w);
        } else {
            brat_log_gemm_dtype("talker", layer.attn.q_proj_w);
            brat_log_gemm_dtype("talker", layer.attn.k_proj_w);
            brat_log_gemm_dtype("talker", layer.attn.v_proj_w);
        }
        brat_log_gemm_dtype("talker", layer.attn.o_proj_w);
        brat_log_gemm_dtype("talker", layer.mlp.gate_proj_w);
        brat_log_gemm_dtype("talker", layer.mlp.up_proj_w);
        brat_log_gemm_dtype("talker", layer.mlp.down_proj_w);
    }

    if (!wctx_alloc(&wctx, backend)) {
]=])
    string(FIND "${BRAT_TALKER_SOURCE}" "${BRAT_TALKER_ANCHOR}" BRAT_TALKER_OFFSET)
    if(BRAT_TALKER_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM dtype inventory: Talker weight-load anchor changed.")
    endif()
    string(REPLACE "${BRAT_TALKER_ANCHOR}" "${BRAT_TALKER_INSERT}" BRAT_TALKER_SOURCE "${BRAT_TALKER_SOURCE}")
    file(WRITE "${BRAT_TALKER_WEIGHTS}" "${BRAT_TALKER_SOURCE}")
endif()

file(READ "${BRAT_CP_WEIGHTS}" BRAT_CP_SOURCE)
if(NOT BRAT_CP_SOURCE MATCHES "BRAT_GEMM_DTYPE_INVENTORY")
    set(BRAT_CP_ANCHOR [=[
    if (!wctx_alloc(&wctx, backend)) {
]=])
    set(BRAT_CP_INSERT [=[
    // BRAT_GEMM_DTYPE_INVENTORY: metadata only; no weight reads or conversions.
    auto brat_log_gemm_dtype = [](const char * model, const struct ggml_tensor * t) {
        if (t == nullptr) return;
        qt_log(QT_LOG_INFO,
               "[Perf] GEMM_DTYPE model=%s name=%s type=%s ne0=%lld ne1=%lld ne2=%lld ne3=%lld",
               model, t->name, ggml_type_name(t->type),
               (long long) t->ne[0], (long long) t->ne[1],
               (long long) t->ne[2], (long long) t->ne[3]);
    };
    brat_log_gemm_dtype("code_predictor", cw->mtp_proj_w);
    for (size_t i = 0; i < cw->layers.size(); ++i) {
        const TalkerLayer & layer = cw->layers[i];
        if (layer.attn.qkv_w) {
            brat_log_gemm_dtype("code_predictor", layer.attn.qkv_w);
        } else {
            brat_log_gemm_dtype("code_predictor", layer.attn.q_proj_w);
            brat_log_gemm_dtype("code_predictor", layer.attn.k_proj_w);
            brat_log_gemm_dtype("code_predictor", layer.attn.v_proj_w);
        }
        brat_log_gemm_dtype("code_predictor", layer.attn.o_proj_w);
        brat_log_gemm_dtype("code_predictor", layer.mlp.gate_proj_w);
        brat_log_gemm_dtype("code_predictor", layer.mlp.up_proj_w);
        brat_log_gemm_dtype("code_predictor", layer.mlp.down_proj_w);
    }
    for (size_t i = 0; i < cw->lm_head.size(); ++i) {
        brat_log_gemm_dtype("code_predictor", cw->lm_head[i]);
    }

    if (!wctx_alloc(&wctx, backend)) {
]=])
    string(FIND "${BRAT_CP_SOURCE}" "${BRAT_CP_ANCHOR}" BRAT_CP_OFFSET)
    if(BRAT_CP_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT GEMM dtype inventory: Code Predictor weight-load anchor changed.")
    endif()
    string(REPLACE "${BRAT_CP_ANCHOR}" "${BRAT_CP_INSERT}" BRAT_CP_SOURCE "${BRAT_CP_SOURCE}")
    file(WRITE "${BRAT_CP_WEIGHTS}" "${BRAT_CP_SOURCE}")
endif()
