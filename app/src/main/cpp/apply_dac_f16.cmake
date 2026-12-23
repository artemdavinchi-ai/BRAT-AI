# Configure-time patch for the pinned DAC sources.
function(brat_replace_once file_path old_text new_text label)
    file(READ "${file_path}" src)
    string(FIND "${src}" "${old_text}" at)
    if(at EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F16 patch anchor missing: ${label}")
    endif()
    string(LENGTH "${old_text}" old_len)
    math(EXPR tail_at "${at} + ${old_len}")
    string(SUBSTRING "${src}" 0 ${at} prefix)
    string(SUBSTRING "${src}" ${tail_at} -1 suffix)
    set(src "${prefix}${new_text}${suffix}")
    file(WRITE "${file_path}" "${src}")
endfunction()

set(BRAT_GGUF "${qwentts_source_SOURCE_DIR}/src/gguf-weights.h")
set(BRAT_DAC "${qwentts_source_SOURCE_DIR}/src/dac-decoder-v2.h")
set(BRAT_TRANS "${qwentts_source_SOURCE_DIR}/src/causal-trans-conv.h")
set(BRAT_CODEC "${qwentts_source_SOURCE_DIR}/src/pipeline-codec.cpp")
set(BRAT_OPS "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ops.cpp")

# F16 convolution tensors and im2col operands; F32 GEMM accumulation.
file(READ "${BRAT_OPS}" ops)
if(NOT ops MATCHES "BRAT_CONV2D_F16_IO")
    brat_replace_once("${BRAT_OPS}"
"    const float * src_data = (float *) src->data;\n    void  * knl_data       = kernel->data;\n    float * dst_data       = (float *) dst->data;"
"    // BRAT_CONV2D_F16_IO: F16 tensor I/O, F32 im2col/GEMM accumulator.\n    const void * src_data = src->data;\n    void * knl_data = kernel->data;\n    void * dst_data = dst->data;"
"Conv2D pointers")
    brat_replace_once("${BRAT_OPS}"
"            const float * src_base = (const float *)((const char *)src_data + batch_n * src->nb[3]);\n            float *       dst_row  = (float *) tmp + (p % patches_per_batch) * knl_n;"
"            const char * src_base = (const char *)src_data + batch_n * src->nb[3];\n            float * dst_row = (float *) tmp + (p % patches_per_batch) * knl_n;"
"Conv2D im2col base")
    brat_replace_once("${BRAT_OPS}"
"                            const float * src_ptr = (const float *)((const char *)src_base + sx * src->nb[0] + sy * src->nb[1] + ic * src->nb[2]);\n                            src_val               = *src_ptr;"
"                            const char * src_ptr = src_base + sx * src->nb[0] + sy * src->nb[1] + ic * src->nb[2];\n                            src_val = src->type == GGML_TYPE_F16 ? ggml_fp16_to_fp32(*(const ggml_fp16_t *)src_ptr) : *(const float *)src_ptr;"
"Conv2D F16 read")
    brat_replace_once("${BRAT_OPS}"
"                float * dst_ptr = (float *)((char *)dst_data + dst_x * dst->nb[0] + dst_y * dst->nb[1] + oc * dst->nb[2] + batch_n * dst->nb[3]);\n                *dst_ptr = value;"
"                char * dst_ptr = (char *)dst_data + dst_x * dst->nb[0] + dst_y * dst->nb[1] + oc * dst->nb[2] + batch_n * dst->nb[3];\n                if (dst->type == GGML_TYPE_F16) *(ggml_fp16_t *)dst_ptr = ggml_fp32_to_fp16(value);\n                else *(float *)dst_ptr = value;"
"Conv2D F16 write")
    brat_replace_once("${BRAT_OPS}"
"    const int64_t space_per_patch   = knl_n * sizeof(float) + c_out * sizeof(float);"
"    const size_t im2col_elem_size = src->type == GGML_TYPE_F16 ? sizeof(ggml_fp16_t) : sizeof(float);\n    const int64_t space_per_patch = knl_n * im2col_elem_size + c_out * sizeof(float) + (src->type == GGML_TYPE_F16 ? knl_n * sizeof(float) + sizeof(float) - 1 : 0);"
"F16 im2col workspace sizing")
    brat_replace_once("${BRAT_OPS}"
"            float * dst_row = (float *) tmp + (p % patches_per_batch) * knl_n;"
"            void * dst_row = (char *)tmp + (p % patches_per_batch) * knl_n * im2col_elem_size;"
"F16 im2col row")
    brat_replace_once("${BRAT_OPS}"
"                        dst_row[dst_idx] = src_val;"
"                        if (src->type == GGML_TYPE_F16) ((ggml_fp16_t *)dst_row)[dst_idx] = ggml_fp32_to_fp16(src_val);\n                        else ((float *)dst_row)[dst_idx] = src_val;"
"F16 im2col write")
    brat_replace_once("${BRAT_OPS}"
"        float * gemm_output = (float *) ((char *) tmp + patches_per_batch * knl_n * sizeof(float));"
"        const size_t im2col_bytes = (size_t) patches_per_batch * (size_t) knl_n * im2col_elem_size;\n        const size_t gemm_output_offset = (im2col_bytes + sizeof(float) - 1) & ~(sizeof(float) - 1);\n        float * gemm_output = (float *) ((char *) tmp + gemm_output_offset);"
"F16 im2col/GEMM split")
    brat_replace_once("${BRAT_OPS}"
"        ggml_call_mul_mat(kernel_type, GGML_TYPE_F32, params, patch_n, c_out, knl_n, tmp, knl_data, gemm_output);"
"        // BRAT: keep the F16 im2col source intact while MUL_MAT widens its RHS into F32.
        ggml_compute_params gemm_params = *params;
        if (src->type == GGML_TYPE_F16) {
            const size_t output_bytes = (size_t) patches_per_batch * (size_t) c_out * sizeof(float);
            const size_t gemm_scratch_bytes = (size_t) patch_n * (size_t) knl_n * sizeof(float);
            gemm_params.wdata = (char *) tmp + gemm_output_offset + output_bytes;
            GGML_ASSERT(gemm_output_offset + output_bytes + gemm_scratch_bytes <= params->wsize);
            gemm_params.wsize = params->wsize - gemm_output_offset - output_bytes;
        }
        ggml_call_mul_mat(kernel_type, src->type, &gemm_params, patch_n, c_out, knl_n, tmp, knl_data, gemm_output);"
"F16xF16 contraction with F32 accumulation")
endif()

# F16 loader for DAC biases and SnakeBeta parameter vectors.
file(READ "${BRAT_GGUF}" w)
if(NOT w MATCHES "gf_load_tensor_f16")
    set(anchor "// Load tensor, converting to F32 at load time")
    set(helper [=[
static struct ggml_tensor * gf_load_tensor_f16(WeightCtx * wctx, const GGUFModel & gf, const std::string & name) {
    int64_t idx = gguf_find_tensor(gf.gguf, name.c_str());
    if (idx < 0) qt_throw("[GGUF] tensor '%s' not found (F16 load)", name.c_str());
    struct ggml_tensor * src = ggml_get_tensor(gf.meta, name.c_str());
    const int nd = ggml_n_dims(src);
    int64_t ne[4] = {1,1,1,1};
    for (int i=0; i<nd; ++i) ne[i] = src->ne[i];
    if (src->type == GGML_TYPE_F16) return gf_load_tensor(wctx, gf, name);
    if (src->type != GGML_TYPE_F32 && src->type != GGML_TYPE_BF16)
        qt_throw("[GGUF] unsupported source type for F16 tensor '%s'", name.c_str());
    struct ggml_tensor * dst = ggml_new_tensor(wctx->ctx, GGML_TYPE_F16, nd, ne);
    ggml_set_name(dst, name.c_str());
    const size_t n = (size_t) ggml_nelements(src);
    auto buf = std::make_unique<float[]>((n+1)/2);
    auto * p16 = (ggml_fp16_t *) buf.get();
    const void * raw = gf.mapping + gf.data_offset + gguf_get_tensor_offset(gf.gguf, idx);
    if (src->type == GGML_TYPE_F32) ggml_fp32_to_fp16_row((const float *)raw, p16, (int)n);
    else {
        std::vector<float> tmp(n);
        const uint16_t * p = (const uint16_t *)raw;
        for (size_t i=0; i<n; ++i) tmp[i] = ggml_bf16_to_fp32(*(const ggml_bf16_t *)&p[i]);
        ggml_fp32_to_fp16_row(tmp.data(), p16, (int)n);
    }
    wctx->pending.push_back({dst, p16, n*sizeof(ggml_fp16_t), 0});
    wctx->staging.push_back(std::move(buf));
    return dst;
}

]=])
    string(FIND "${w}" "${anchor}" at)
    if(at EQUAL -1)
        message(FATAL_ERROR "F16 loader insertion anchor missing")
    endif()
    string(REPLACE "${anchor}" "${helper}${anchor}" w "${w}")
    file(WRITE "${BRAT_GGUF}" "${w}")
endif()

# SnakeBeta selects F32 reference or F16 parameters from BRAT_DAC_SNAKEBETA.
file(READ "${BRAT_DAC}" dac)
if(NOT dac MATCHES "BRAT_DAC_F16_PATH")
    string(REPLACE "#include <cstdio>" "#include <cstdio>\n#include <cstring>" dac "${dac}")
    string(REPLACE "#define DAC_NUM_BLOCKS 4" "#define DAC_NUM_BLOCKS 4\n// BRAT_DAC_F16_PATH\nstatic bool g_dac_snakebeta_f16 = false;" dac "${dac}")
    string(REPLACE "    struct ggml_tensor * a;      // [1, C] f32\n    struct ggml_tensor * inv_b;  // [1, C] f32" "struct ggml_tensor * a;\n    struct ggml_tensor * inv_b;" dac "${dac}")
    string(REPLACE "s->a     = ggml_new_tensor_2d(wctx->ctx, GGML_TYPE_F32, 1, C);" "const ggml_type sb_type = g_dac_snakebeta_f16 ? GGML_TYPE_F16 : GGML_TYPE_F32;\n    s->a = ggml_new_tensor_2d(wctx->ctx, sb_type, 1, C);" dac "${dac}")
    string(REPLACE "s->inv_b = ggml_new_tensor_2d(wctx->ctx, GGML_TYPE_F32, 1, C);" "s->inv_b = ggml_new_tensor_2d(wctx->ctx, sb_type, 1, C);" dac "${dac}")
    set(_sb_old [=[
    wctx->pending.push_back({ s->a, a_buf.get(), (size_t) C * sizeof(float), 0 });
    wctx->pending.push_back({ s->inv_b, inv_b_buf.get(), (size_t) C * sizeof(float), 0 });
    wctx->staging.push_back(std::move(a_buf));
    wctx->staging.push_back(std::move(inv_b_buf));
]=])
    set(_sb_new [=[
    if (sb_type == GGML_TYPE_F16) {
        auto a16 = std::make_unique<float[]>((size_t)(C+1)/2);
        auto b16 = std::make_unique<float[]>((size_t)(C+1)/2);
        ggml_fp32_to_fp16_row(a_buf.get(), (ggml_fp16_t *)a16.get(), C);
        ggml_fp32_to_fp16_row(inv_b_buf.get(), (ggml_fp16_t *)b16.get(), C);
        wctx->pending.push_back({s->a, a16.get(), (size_t)C*sizeof(ggml_fp16_t), 0});
        wctx->pending.push_back({s->inv_b, b16.get(), (size_t)C*sizeof(ggml_fp16_t), 0});
        wctx->staging.push_back(std::move(a16));
        wctx->staging.push_back(std::move(b16));
    } else {
        wctx->pending.push_back({s->a, a_buf.get(), (size_t)C*sizeof(float), 0});
        wctx->pending.push_back({s->inv_b, inv_b_buf.get(), (size_t)C*sizeof(float), 0});
    }
    wctx->staging.push_back(std::move(a_buf));
    wctx->staging.push_back(std::move(inv_b_buf));
]=])
    string(FIND "${dac}" "${_sb_old}" _sb_at)
    if(_sb_at EQUAL -1)
        message(FATAL_ERROR "SnakeBeta parameter upload anchor missing")
    endif()
    string(LENGTH "${_sb_old}" _sb_len)
    math(EXPR _sb_tail "${_sb_at} + ${_sb_len}")
    string(SUBSTRING "${dac}" 0 ${_sb_at} _sb_prefix)
    string(SUBSTRING "${dac}" ${_sb_tail} -1 _sb_suffix)
    set(dac "${_sb_prefix}${_sb_new}${_sb_suffix}")
    string(REPLACE "static bool dac_decoder_load(QwenDACDecoder * d, const GGUFModel & gf, ggml_backend_t backend) {" "static bool dac_decoder_load(QwenDACDecoder * d, const GGUFModel & gf, ggml_backend_t backend) {\n    const char * sb = std::getenv(\"BRAT_DAC_SNAKEBETA\");\n    g_dac_snakebeta_f16 = sb != nullptr && std::strcmp(sb, \"F16\") == 0;" dac "${dac}")
    string(REPLACE "gf_load_tensor(&wctx, gf, \"tok_dec.dec.0.conv.bias\")" "gf_load_tensor_f16(&wctx, gf, \"tok_dec.dec.0.conv.bias\")" dac "${dac}")
    string(REPLACE "gf_load_tensor(&wctx, gf, std::string(prefix) + \".conv_t.bias\")" "gf_load_tensor_f16(&wctx, gf, std::string(prefix) + \".conv_t.bias\")" dac "${dac}")
    string(REPLACE "gf_load_tensor(&wctx, gf, std::string(rp) + \".conv1.bias\")" "gf_load_tensor_f16(&wctx, gf, std::string(rp) + \".conv1.bias\")" dac "${dac}")
    string(REPLACE "gf_load_tensor(&wctx, gf, std::string(rp) + \".conv2.bias\")" "gf_load_tensor_f16(&wctx, gf, std::string(rp) + \".conv2.bias\")" dac "${dac}")
    string(REPLACE "gf_load_tensor(&wctx, gf, \"tok_dec.dec.6.conv.bias\")" "gf_load_tensor_f16(&wctx, gf, \"tok_dec.dec.6.conv.bias\")" dac "${dac}")
    string(REPLACE "    x = qwen_causal_conv1d(ctx, d->conv_pre_w" "    if (x->type != GGML_TYPE_F16) x = ggml_cast(ctx, x, GGML_TYPE_F16);\n    x = qwen_causal_conv1d(ctx, d->conv_pre_w" dac "${dac}")
    string(REPLACE "    x = qwen_causal_conv1d(ctx, d->conv_post_w, d->conv_post_b, x, 7, 1);\n    return x;" "    x = qwen_causal_conv1d(ctx, d->conv_post_w, d->conv_post_b, x, 7, 1);\n    return ggml_cast(ctx, x, GGML_TYPE_F32);" dac "${dac}")
    string(REPLACE "    x = qwen_causal_conv1d_stream(ctx, gf, d->conv_pre_w" "    if (x->type != GGML_TYPE_F16) x = ggml_cast(ctx, x, GGML_TYPE_F16);\n    x = qwen_causal_conv1d_stream(ctx, gf, d->conv_pre_w" dac "${dac}")
    string(REPLACE "    x = qwen_causal_conv1d_stream(ctx, gf, d->conv_post_w, d->conv_post_b, x, 7, 1, st->post);\n    return x;" "    x = qwen_causal_conv1d_stream(ctx, gf, d->conv_post_w, d->conv_post_b, x, 7, 1, st->post);\n    return ggml_cast(ctx, x, GGML_TYPE_F32);" dac "${dac}")
    string(REPLACE "    g_dac_snakebeta_f16 = sb != nullptr && std::strcmp(sb, \"F16\") == 0;" "    g_dac_snakebeta_f16 = sb != nullptr && std::strcmp(sb, \"F16\") == 0;\n    qt_log(QT_LOG_INFO, \"[BRAT_DAC_PRECISION] conv_input=F16 conv_weights=F16 conv_output=F16 im2col=F16 accumulator=F32 matmul=F32 matmul_boundary_casts=8 dac_entry_exit_casts=2 inter_layer_casts=0 snakebeta_mode=%s snakebeta_f32_mode_casts=%s\", g_dac_snakebeta_f16 ? \"F16_storage_F32_internal\" : \"F32_reference\", g_dac_snakebeta_f16 ? \"0\" : \"58\");" dac "${dac}")
    set(old [=[
static struct ggml_tensor * dac_snake(struct ggml_context * ctx, struct ggml_tensor * x, const QwenDACSnake & s) {
    struct ggml_tensor * t = ggml_mul(ctx, x, s.a);      // a * x  (broadcast over T)
    t                      = ggml_sin(ctx, t);           // sin(a * x)
    t                      = ggml_sqr(ctx, t);           // sin^2(a * x)
    t                      = ggml_mul(ctx, t, s.inv_b);  // sin^2(a * x) * inv_b
    return ggml_add(ctx, x, t);                          // x + sin^2(a * x) * inv_b
}
]=])
    set(new [=[
static struct ggml_tensor * dac_snake(struct ggml_context * ctx, struct ggml_tensor * x, const QwenDACSnake & s) {
    const bool restore_f16 = x->type == GGML_TYPE_F16 && s.a->type == GGML_TYPE_F32;
    if (restore_f16) x = ggml_cast(ctx, x, GGML_TYPE_F32);
    struct ggml_tensor * t = ggml_mul(ctx, x, s.a);
    t = ggml_sin(ctx, t);
    t = ggml_sqr(ctx, t);
    t = ggml_mul(ctx, t, s.inv_b);
    t = ggml_add(ctx, x, t);
    return restore_f16 ? ggml_cast(ctx, t, GGML_TYPE_F16) : t;
}
]=])
    string(FIND "${dac}" "${old}" at)
    if(at EQUAL -1)
        message(FATAL_ERROR "SnakeBeta forward anchor missing")
    endif()
    string(REPLACE "${old}" "${new}" dac "${dac}")
    file(WRITE "${BRAT_DAC}" "${dac}")
endif()

# Preserve the F32 MUL_MAT island in ConvTranspose, returning to F16 before
# the convolution-side overlap/add and residual path.
file(READ "${BRAT_TRANS}" trans)
if(NOT trans MATCHES "BRAT_MATMUL_F32_BOUNDARY")
    string(REPLACE "    // Transpose x to channels-first for the mul_mat contraction" "    // BRAT_MATMUL_F32_BOUNDARY\n    const bool restore_f16 = x->type == GGML_TYPE_F16;\n    if (restore_f16) x = ggml_cast(ctx, x, GGML_TYPE_F32);\n    // Transpose x to channels-first for the mul_mat contraction" trans "${trans}")
    string(REPLACE "    if (b) {\n        // bias [OC]" "    if (restore_f16) y = ggml_cast(ctx, y, GGML_TYPE_F16);\n    if (b) {\n        // bias [OC]" trans "${trans}")
    string(REPLACE "    struct ggml_tensor * xt  = ggml_cont(ctx, ggml_transpose(ctx, x));  // [IC, T, N]" "    const bool restore_f16 = x->type == GGML_TYPE_F16;\n    if (restore_f16) x = ggml_cast(ctx, x, GGML_TYPE_F32);\n    struct ggml_tensor * xt  = ggml_cont(ctx, ggml_transpose(ctx, x));  // [IC, T, N]" trans "${trans}")
    string(REPLACE "    // Head rows [0, trim) receive the previous call's tail." "    if (restore_f16) raw = ggml_cast(ctx, raw, GGML_TYPE_F16);\n    // Head rows [0, trim) receive the previous call's tail." trans "${trans}")
    file(WRITE "${BRAT_TRANS}" "${trans}")
endif()

# DAC stream state alone is F16; upstream/transformer/upsample state stays F32.
file(READ "${BRAT_CODEC}" codec)
if(NOT codec MATCHES "BRAT_DAC_STREAM_STATE_F16")
    string(REPLACE "auto tensor3d = [&](int t, int c, const char * n) {\n        struct ggml_tensor * x = ggml_new_tensor_3d(pc->stream_ctx, GGML_TYPE_F32, t, c, S);" "auto tensor3d = [&](int t, int c, const char * n, ggml_type type = GGML_TYPE_F32) {\n        struct ggml_tensor * x = ggml_new_tensor_3d(pc->stream_ctx, type, t, c, S);" codec "${codec}")
    string(REPLACE "pc->stream_dac.pre = tensor3d(6, 1024, \"stream_dac_pre\");" "pc->stream_dac.pre = tensor3d(6, 1024, \"stream_dac_pre\", GGML_TYPE_F16); // BRAT_DAC_STREAM_STATE_F16" codec "${codec}")
    string(REPLACE "pc->stream_dac.carry[i] = tensor3d(b.kernel - b.stride, b.out_ch, name);" "pc->stream_dac.carry[i] = tensor3d(b.kernel - b.stride, b.out_ch, name, GGML_TYPE_F16);" codec "${codec}")
    string(REPLACE "pc->stream_dac.ru[i][r] = tensor3d(6 * b.ru[r].dilation, b.out_ch, name);" "pc->stream_dac.ru[i][r] = tensor3d(6 * b.ru[r].dilation, b.out_ch, name, GGML_TYPE_F16);" codec "${codec}")
    string(REPLACE "pc->stream_dac.post = tensor3d(6, pc->dac.channels[DAC_NUM_BLOCKS], \"stream_dac_post\");" "pc->stream_dac.post = tensor3d(6, pc->dac.channels[DAC_NUM_BLOCKS], \"stream_dac_post\", GGML_TYPE_F16);" codec "${codec}")
    string(REPLACE "    static thread_local std::vector<float> zeros;" "    static thread_local std::vector<float> zeros;" codec "${codec}")
    set(_reset_old [=[
    static thread_local std::vector<float> zeros;
    for (int i = 0; i < pc->stream_n_state; i++) {
        struct ggml_tensor * v = pc->stream_set_views[(size_t) set * (size_t) pc->stream_n_state + (size_t) i];
        size_t               n = (size_t) v->ne[0] * (size_t) v->ne[1];
        if (zeros.size() < n) {
            zeros.assign(n, 0.0f);
        }
        ggml_backend_tensor_set(v, zeros.data(), 0, n * sizeof(float));
    }
    for (int l = 0; l < pc->stream_kv.n_layers; l++) {
        for (struct ggml_tensor * v : { kv_cache_k(&pc->stream_kv, set, l), kv_cache_v(&pc->stream_kv, set, l) }) {
            size_t n = (size_t) ggml_nelements(v);
            if (zeros.size() < n) {
                zeros.assign(n, 0.0f);
            }
            ggml_backend_tensor_set(v, zeros.data(), 0, n * sizeof(float));
        }
    }
]=])
    set(_reset_new [=[
    static thread_local std::vector<unsigned char> zeros;
    auto zero_tensor = [&](struct ggml_tensor * v) {
        const size_t bytes = ggml_nbytes(v);
        zeros.assign(bytes, 0);
        ggml_backend_tensor_set(v, zeros.data(), 0, bytes);
    };
    for (int i = 0; i < pc->stream_n_state; i++) {
        struct ggml_tensor * v = pc->stream_set_views[(size_t) set * (size_t) pc->stream_n_state + (size_t) i];
        zero_tensor(v);
    }
    for (int l = 0; l < pc->stream_kv.n_layers; l++) {
        for (struct ggml_tensor * v : { kv_cache_k(&pc->stream_kv, set, l), kv_cache_v(&pc->stream_kv, set, l) }) {
            zero_tensor(v);
        }
    }
]=])
    string(FIND "${codec}" "${_reset_old}" _reset_at)
    if(_reset_at EQUAL -1)
        message(FATAL_ERROR "BRAT DAC F16 patch: stream reset zeroing anchor missing")
    endif()
    string(REPLACE "${_reset_old}" "${_reset_new}" codec "${codec}")
    file(WRITE "${BRAT_CODEC}" "${codec}")
endif()

message(STATUS "BRAT DAC F16 convolution patch applied; MUL_MAT stays F32; SnakeBeta mode is BRAT_DAC_SNAKEBETA=F32|F16")
