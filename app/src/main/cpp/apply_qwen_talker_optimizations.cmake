# BRAT_TALKER_PACKED_GATE_UP_V1: fuse compatible SwiGLU gate/up projections.
set(W "${qwentts_source_SOURCE_DIR}/src/talker-weights.h")
set(F "${qwentts_source_SOURCE_DIR}/src/talker-forward.h")
set(G "${qwentts_source_SOURCE_DIR}/src/gguf-weights.h")
file(READ "${W}" WS)
file(READ "${F}" FS)
file(READ "${G}" GS)

if(NOT WS MATCHES "BRAT_TALKER_PACKED_GATE_UP_V1")
    set(A [=[
static struct ggml_tensor * gf_load_conv(WeightCtx * wctx, const GGUFModel & gf, const std::string & name) {
]=])
    set(B [=[
/* BRAT_TALKER_PACKED_GATE_UP_V1 */
static struct ggml_tensor * gf_load_pair_fused(WeightCtx * wctx, const GGUFModel & gf,
                                                const std::string & a_name, const std::string & b_name) {
    struct ggml_tensor * a_src = ggml_get_tensor(gf.meta, a_name.c_str());
    struct ggml_tensor * b_src = ggml_get_tensor(gf.meta, b_name.c_str());
    if (!a_src || !b_src) qt_throw("[GGUF] fused pair tensor missing: %s / %s", a_name.c_str(), b_name.c_str());
    if (a_src->ne[0] != b_src->ne[0] || a_src->type != b_src->type) return NULL;

    int64_t ne[2] = { a_src->ne[0], a_src->ne[1] + b_src->ne[1] };
    struct ggml_tensor * fused = ggml_new_tensor(wctx->ctx, a_src->type, 2, ne);
    const size_t row_size = ggml_row_size(a_src->type, a_src->ne[0]);
    const size_t a_bytes = (size_t)a_src->ne[1] * row_size;
    const size_t b_bytes = (size_t)b_src->ne[1] * row_size;
    auto get_data = [&](const std::string & name) -> const void * {
        const int64_t idx = gguf_find_tensor(gf.gguf, name.c_str());
        return gf.mapping + gf.data_offset + gguf_get_tensor_offset(gf.gguf, idx);
    };
    wctx->pending.push_back({ fused, get_data(a_name), a_bytes, 0 });
    wctx->pending.push_back({ fused, get_data(b_name), b_bytes, a_bytes });
    return fused;
}

static struct ggml_tensor * gf_load_conv(WeightCtx * wctx, const GGUFModel & gf, const std::string & name) {
]=])
    string(FIND "${GS}" "${A}" POS)
    if(POS EQUAL -1)
        message(FATAL_ERROR "BRAT packed gate/up: GGUF loader anchor changed.")
    endif()
    string(REPLACE "${A}" "${B}" GS "${GS}")

    set(A [=[
struct TalkerMLP {
    struct ggml_tensor * gate_proj_w;
    struct ggml_tensor * up_proj_w;
    struct ggml_tensor * down_proj_w;
};
]=])
    set(B [=[
/* BRAT_TALKER_PACKED_GATE_UP_V1 */
struct TalkerMLP {
    struct ggml_tensor * gate_up_w;
    struct ggml_tensor * gate_proj_w;
    struct ggml_tensor * up_proj_w;
    struct ggml_tensor * down_proj_w;
};
]=])
    string(FIND "${WS}" "${A}" POS)
    if(POS EQUAL -1)
        message(FATAL_ERROR "BRAT packed gate/up: TalkerMLP declaration changed.")
    endif()
    string(REPLACE "${A}" "${B}" WS "${WS}")

    set(A [=[
// Q, K and V of h [H, cols] as [hd, heads, cols]. With the fused weight
]=])
    set(B [=[
static void talker_load_gate_up(WeightCtx * wctx, const GGUFModel & gf, int layer, TalkerMLP & mlp) {
    char gate[128], up[128];
    snprintf(gate, sizeof(gate), "talker.blk.%d.ffn_gate.weight", layer);
    snprintf(up, sizeof(up), "talker.blk.%d.ffn_up.weight", layer);
    mlp.gate_up_w = gf_load_pair_fused(wctx, gf, gate, up);
    if (!mlp.gate_up_w) {
        mlp.gate_proj_w = gf_load_tensor(wctx, gf, gate);
        mlp.up_proj_w = gf_load_tensor(wctx, gf, up);
    }
}

 // Q, K and V of h [H, cols] as [hd, heads, cols]. With the fused weight
]=])
    string(FIND "${WS}" "${A}" POS)
    if(POS EQUAL -1)
        message(FATAL_ERROR "BRAT packed gate/up: Talker loader insertion anchor changed.")
    endif()
    string(REPLACE "${A}" "${B}" WS "${WS}")

    set(A [=[
        snprintf(name, sizeof(name), "talker.blk.%d.ffn_gate.weight", l);
        layer.mlp.gate_proj_w = gf_load_tensor(&wctx, gf, name);
        snprintf(name, sizeof(name), "talker.blk.%d.ffn_up.weight", l);
        layer.mlp.up_proj_w = gf_load_tensor(&wctx, gf, name);
]=])
    set(B [=[
        talker_load_gate_up(&wctx, gf, l, layer.mlp);
        if (layer.mlp.gate_up_w) {
            qt_log(QT_LOG_INFO, "[BRAT_TALKER_PACKED_GATE_UP] layer=%d type=%s rows=%lld",
                l, ggml_type_name(layer.mlp.gate_up_w->type),
                (long long) layer.mlp.gate_up_w->ne[1]);
        } else {
            qt_log(QT_LOG_INFO, "[BRAT_TALKER_GATE_UP_FALLBACK] layer=%d gate=%s up=%s",
                l, ggml_type_name(layer.mlp.gate_proj_w->type), ggml_type_name(layer.mlp.up_proj_w->type));
        }
]=])
    string(FIND "${WS}" "${A}" POS)
    if(POS EQUAL -1)
        message(FATAL_ERROR "BRAT packed gate/up: Talker weight-load anchor changed.")
    endif()
    string(REPLACE "${A}" "${B}" WS "${WS}")

    set(A [=[
    struct ggml_tensor * gate = ggml_mul_mat(ctx, layer.mlp.gate_proj_w, h2);
    struct ggml_tensor * up   = ggml_mul_mat(ctx, layer.mlp.up_proj_w, h2);
    struct ggml_tensor * gu   = ggml_swiglu_split(ctx, gate, up);
]=])
    set(B [=[
    struct ggml_tensor * gate;
    struct ggml_tensor * up;
    if (layer.mlp.gate_up_w) {
        struct ggml_tensor * gate_up = ggml_mul_mat(ctx, layer.mlp.gate_up_w, h2);
        ggml_set_name(gate_up, "brat_talker_gate_up_packed");
        gate = ggml_view_2d(ctx, gate_up, tw->intermediate_size, h2->ne[1], gate_up->nb[1], 0);
        up = ggml_view_2d(ctx, gate_up, tw->intermediate_size, h2->ne[1], gate_up->nb[1],
                          (size_t) tw->intermediate_size * gate_up->nb[0]);
    } else {
        gate = ggml_mul_mat(ctx, layer.mlp.gate_proj_w, h2);
        up = ggml_mul_mat(ctx, layer.mlp.up_proj_w, h2);
    }
    struct ggml_tensor * gu = ggml_swiglu_split(ctx, gate, up);
]=])
    string(FIND "${FS}" "${A}" POS)
    if(POS EQUAL -1)
        message(FATAL_ERROR "BRAT packed gate/up: Talker MLP graph anchor changed.")
    endif()
    string(REPLACE "${A}" "${B}" FS "${FS}")

    if(NOT GS MATCHES "gf_load_pair_fused" OR
       NOT WS MATCHES "BRAT_TALKER_PACKED_GATE_UP_V1" OR
       NOT WS MATCHES "talker_load_gate_up" OR
       NOT FS MATCHES "brat_talker_gate_up_packed")
        message(FATAL_ERROR "BRAT packed gate/up patch incomplete.")
    endif()
    file(WRITE "${G}" "${GS}")
    file(WRITE "${W}" "${WS}")
    file(WRITE "${F}" "${FS}")
endif()

# Migrate V1 builds that used T in both prefill and batched decode.
file(READ "${F}" FS)
string(REPLACE "tw->intermediate_size, T, gate_up->nb[1]" "tw->intermediate_size, h2->ne[1], gate_up->nb[1]" FS "${FS}")
file(WRITE "${F}" "${FS}")
