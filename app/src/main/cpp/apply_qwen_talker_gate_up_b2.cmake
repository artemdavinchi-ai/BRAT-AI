# Packed Gate-Up loader + combined projection + zero-copy views + stock SwiGLU.
set(W "${qwentts_source_SOURCE_DIR}/src/talker-weights.h")
set(F "${qwentts_source_SOURCE_DIR}/src/talker-forward.h")
set(G "${qwentts_source_SOURCE_DIR}/src/gguf-weights.h")

file(READ "${G}" GS)
if(NOT GS MATCHES "gf_load_gate_up_fused")
  set(A [=[
static struct ggml_tensor * gf_load_conv(WeightCtx * wctx, const GGUFModel & gf, const std::string & name) {
]=])
  set(B [=[
static struct ggml_tensor * gf_load_gate_up_fused(WeightCtx * wctx, const GGUFModel & gf,
                                                   const std::string & gn, const std::string & un) {
    struct ggml_tensor * g = ggml_get_tensor(gf.meta, gn.c_str());
    struct ggml_tensor * u = ggml_get_tensor(gf.meta, un.c_str());
    if (!g || !u) qt_throw("[GGUF] Gate-Up tensor missing: %s / %s", gn.c_str(), un.c_str());
    auto reject = [&](const char * why) -> struct ggml_tensor * {
        qt_log(QT_LOG_WARN, "[BRAT_TALKER_GATE_UP_LOAD] packed=0 reason=%s", why); return nullptr;
    };
    if (ggml_n_dims(g) != 2 || ggml_n_dims(u) != 2) return reject("not_2d");
    if (g->ne[0] != u->ne[0] || g->ne[1] != u->ne[1]) return reject("shape_mismatch");
    if (g->type != u->type) return reject("type_mismatch");
    const size_t row = ggml_row_size(g->type, g->ne[0]);
    if (!row || (uint64_t)g->ne[1] > SIZE_MAX / row) return reject("row_size_overflow");
    const size_t gb = (size_t)g->ne[1] * row, ub = (size_t)u->ne[1] * row;
    if (ggml_nbytes(g) != gb || ggml_nbytes(u) != ub) return reject("noncanonical_storage");
    const int64_t gi = gguf_find_tensor(gf.gguf, gn.c_str()), ui = gguf_find_tensor(gf.gguf, un.c_str());
    if (gi < 0 || ui < 0) qt_throw("[GGUF] Gate-Up tensor index missing");
    const size_t go = gguf_get_tensor_offset(gf.gguf, gi), uo = gguf_get_tensor_offset(gf.gguf, ui);
    if (gf.data_offset > gf.file_size || go > gf.file_size-gf.data_offset || uo > gf.file_size-gf.data_offset)
        return reject("offset_out_of_file");
    const size_t ga = gf.data_offset+go, ua = gf.data_offset+uo;
    if (gb > gf.file_size-ga || ub > gf.file_size-ua) return reject("bytes_out_of_file");
    if (u->ne[1] > INT64_MAX - g->ne[1]) return reject("dimension_overflow");
    const int64_t ne[2] = {g->ne[0], g->ne[1]+u->ne[1]};
    struct ggml_tensor * p = ggml_new_tensor(wctx->ctx, g->type, 2, ne);
    ggml_set_name(p, "brat_talker_gate_up_weight");
    wctx->pending.push_back({p, gf.mapping+ga, gb, 0});
    wctx->pending.push_back({p, gf.mapping+ua, ub, gb});
    qt_log(QT_LOG_INFO, "[BRAT_TALKER_GATE_UP_LOAD] packed=1 type=%s ne0=%lld rows=%lld+%lld",
           ggml_type_name(g->type), (long long)g->ne[0], (long long)g->ne[1], (long long)u->ne[1]);
    return p;
}

static struct ggml_tensor * gf_load_conv(WeightCtx * wctx, const GGUFModel & gf, const std::string & name) {
]=])
  string(FIND "${GS}" "${A}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "Gate-Up loader insertion anchor changed.")
  endif()
  string(REPLACE "${A}" "${B}" GS "${GS}")
  file(WRITE "${G}" "${GS}")
endif()

file(READ "${W}" WS)
if(NOT WS MATCHES "gate_up_proj_w")
  set(A [=[
struct TalkerMLP {
    struct ggml_tensor * gate_proj_w;
    struct ggml_tensor * up_proj_w;
    struct ggml_tensor * down_proj_w;
};
]=])
  set(B [=[
struct TalkerMLP {
    struct ggml_tensor * gate_up_proj_w;
    struct ggml_tensor * gate_proj_w;
    struct ggml_tensor * up_proj_w;
    struct ggml_tensor * down_proj_w;
};
]=])
  string(FIND "${WS}" "${A}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "TalkerMLP insertion anchor changed.")
  endif()
  string(REPLACE "${A}" "${B}" WS "${WS}")
  set(A [=[
        snprintf(name, sizeof(name), "talker.blk.%d.ffn_gate.weight", l);
        layer.mlp.gate_proj_w = gf_load_tensor(&wctx, gf, name);
        snprintf(name, sizeof(name), "talker.blk.%d.ffn_up.weight", l);
        layer.mlp.up_proj_w = gf_load_tensor(&wctx, gf, name);
]=])
  set(B [=[
        char gn[160], un[160];
        snprintf(gn, sizeof(gn), "talker.blk.%d.ffn_gate.weight", l);
        snprintf(un, sizeof(un), "talker.blk.%d.ffn_up.weight", l);
        layer.mlp.gate_up_proj_w = gf_load_gate_up_fused(&wctx, gf, gn, un);
        layer.mlp.gate_proj_w = nullptr; layer.mlp.up_proj_w = nullptr;
        if (!layer.mlp.gate_up_proj_w) {
            layer.mlp.gate_proj_w = gf_load_tensor(&wctx, gf, gn);
            layer.mlp.up_proj_w = gf_load_tensor(&wctx, gf, un);
            qt_log(QT_LOG_WARN, "[BRAT_TALKER_GATE_UP_LOAD] layer=%d path=separate_fallback", l);
        }
]=])
  string(FIND "${WS}" "${A}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "Talker Gate-Up loader anchor changed.")
  endif()
  string(REPLACE "${A}" "${B}" WS "${WS}")
  file(WRITE "${W}" "${WS}")
endif()

file(READ "${F}" FS)
if(NOT FS MATCHES "BRAT_TALKER_GATE_UP_GRAPH")
  set(A [=[
    struct ggml_tensor * gate = ggml_mul_mat(ctx, layer.mlp.gate_proj_w, h2);
    struct ggml_tensor * up   = ggml_mul_mat(ctx, layer.mlp.up_proj_w, h2);
    struct ggml_tensor * gu   = ggml_swiglu_split(ctx, gate, up);
]=])
  set(B [=[
    // BRAT_TALKER_GATE_UP_GRAPH: one projection, zero-copy split, stock SwiGLU.
    struct ggml_tensor * gate = nullptr, * up = nullptr, * gu = nullptr;
    if (layer.mlp.gate_up_proj_w) {
        struct ggml_tensor * packed = ggml_mul_mat(ctx, layer.mlp.gate_up_proj_w, h2);
        ggml_set_name(packed, "brat_talker_gate_up_projection");
        const int64_t I = tw->intermediate_size;
        gate = ggml_view_2d(ctx, packed, I, packed->ne[1], packed->nb[1], 0);
        up = ggml_view_2d(ctx, packed, I, packed->ne[1], packed->nb[1], (size_t)I * packed->nb[0]);
        ggml_set_name(gate, "brat_talker_gate_view");
        ggml_set_name(up, "brat_talker_up_view");
        gu = ggml_swiglu_split(ctx, gate, up);
        ggml_set_name(gu, "brat_talker_stock_swiglu_split");
        qt_log(QT_LOG_INFO, "[BRAT_TALKER_GATE_UP_GRAPH] path=packed projection=1 gate_up_ne0=%lld tokens=%lld gate_offset=0 up_offset=%zu glu=ggml_swiglu_split",
               (long long)packed->ne[0], (long long)packed->ne[1], (size_t)I * packed->nb[0]);
    } else {
        qt_log(QT_LOG_WARN, "[BRAT_TALKER_GATE_UP_GRAPH] path=separate_fallback");
        gate = ggml_mul_mat(ctx, layer.mlp.gate_proj_w, h2);
        up = ggml_mul_mat(ctx, layer.mlp.up_proj_w, h2);
        gu = ggml_swiglu_split(ctx, gate, up);
    }
]=])
  string(FIND "${FS}" "${A}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "Expected both Talker graph call sites; MLP anchor changed.")
  endif()
  string(REPLACE "${A}" "${B}" FS "${FS}")
  file(WRITE "${F}" "${FS}")
endif()
message(STATUS "BRAT Group B2: packed Gate-Up + one MUL_MAT + zero-copy views + stock ggml_swiglu_split.")
