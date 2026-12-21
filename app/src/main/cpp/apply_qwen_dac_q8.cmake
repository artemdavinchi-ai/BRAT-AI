set(BRAT_CONV_FILE "${qwentts_source_SOURCE_DIR}/src/causal-trans-conv.h")
set(BRAT_WEIGHTS_FILE "${qwentts_source_SOURCE_DIR}/src/gguf-weights.h")

file(READ "${BRAT_WEIGHTS_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_0_LOAD_V1")
  set(OLD [=[
    // F16 source: direct passthrough, no conversion.
    if (src->type == GGML_TYPE_F16) {
        return gf_load_tensor(wctx, gf, name);
    }
]=])
  set(NEW [=[
    // BRAT_DAC_Q8_0_LOAD_V1: quantize only DAC convolution weights.
    if (name.rfind("tok_dec.dec.", 0) == 0) {
        qt_log(QT_LOG_INFO, "[BRAT_DAC_Q8_SHAPE] name=%s dims=%d type=%s ne0=%lld ne1=%lld ne2=%lld ne3=%lld",
               name.c_str(), n_dims, ggml_type_name(src->type),
               (long long) src->ne[0], (long long) src->ne[1],
               (long long) src->ne[2], (long long) src->ne[3]);
    }
    const bool brat_dac = name.rfind("tok_dec.dec.", 0) == 0;
    const int64_t brat_k = src->ne[0] * src->ne[1];
    const int64_t brat_oc = src->ne[2];
    const bool brat_type_ok = src->type == GGML_TYPE_F32 || src->type == GGML_TYPE_F16 || src->type == GGML_TYPE_BF16;
    ++brat_dac_q8_calls;
    brat_dac_q8_last_name = name;
    brat_dac_q8_last_type = ggml_type_name(src->type);
    brat_dac_q8_last_dims = n_dims;
    brat_dac_q8_last_k = brat_k;
    if (brat_dac) {
        ++brat_dac_q8_seen;
        if (n_dims >= 2) ++brat_dac_q8_dims_ok;
        if (brat_k > 0 && brat_k % 32 == 0) ++brat_dac_q8_k32_ok;
        if (brat_type_ok) ++brat_dac_q8_type_ok;
    }
    qt_log(QT_LOG_INFO, "[BRAT_DAC_Q8_DECISION] name=%s dac=%d dims=%d type=%s K=%lld OC=%lld type_ok=%d",
           name.c_str(), brat_dac ? 1 : 0, n_dims, ggml_type_name(src->type),
           (long long) brat_k, (long long) brat_oc, brat_type_ok ? 1 : 0);
    if (brat_dac && n_dims >= 2 && brat_k > 0 && brat_k % 32 == 0 && brat_type_ok) {
        struct ggml_tensor * tensor = ggml_new_tensor_3d(wctx->ctx, GGML_TYPE_Q8_0, brat_k, 1, brat_oc);
        ggml_set_name(tensor, name.c_str());
        const void * raw = gf.mapping + gf.data_offset + gguf_get_tensor_offset(gf.gguf, idx);
        const size_t n = (size_t) ggml_nelements(src);
        auto f32 = std::make_unique<float[]>(n);
        for (size_t i = 0; i < n; ++i) {
            if (src->type == GGML_TYPE_F32) f32[i] = ((const float *) raw)[i];
            else if (src->type == GGML_TYPE_F16) f32[i] = ggml_fp16_to_fp32(((const ggml_fp16_t *) raw)[i]);
            else f32[i] = ggml_bf16_to_fp32(((const ggml_bf16_t *) raw)[i]);
        }
        const size_t bytes = ggml_nbytes(tensor);
        auto qbuf = std::make_unique<float[]>((bytes + 3) / 4);
        const size_t written = ggml_quantize_chunk(GGML_TYPE_Q8_0, f32.get(), qbuf.get(), 0, brat_oc, brat_k, nullptr);
        if (written != bytes) qt_throw("[DAC Q8] quantized byte count mismatch for '%s'", name.c_str());
        wctx->pending.push_back({ tensor, qbuf.get(), bytes, 0 });
        wctx->staging.push_back(std::move(qbuf));
        return tensor;
    }
    if (src->type == GGML_TYPE_F16) {
        return gf_load_tensor(wctx, gf, name);
    }
]=])
  string(FIND "${S}" "${OLD}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "DAC Q8: gf_load_conv anchor not found")
  endif()
  string(REPLACE "${OLD}" "${NEW}" S "${S}")
  file(WRITE "${BRAT_WEIGHTS_FILE}" "${S}")
endif()

file(READ "${BRAT_CONV_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_0_CTW_V1")
  set(OLD [=[
    struct ggml_tensor * dst = ggml_new_tensor_2d(wctx->ctx, GGML_TYPE_F32, IC, K * OC);
    ggml_set_name(dst, name.c_str());
]=])
  set(NEW [=[
    // BRAT_DAC_Q8_0_CTW_V1: preserve permutation, quantize rows over IC.
    const bool brat_q8 = (IC % 32) == 0;
    struct ggml_tensor * dst = brat_q8
        ? ggml_new_tensor_2d(wctx->ctx, GGML_TYPE_Q8_0, IC, K * OC)
        : ggml_new_tensor_2d(wctx->ctx, GGML_TYPE_F32, IC, K * OC);
    ggml_set_name(dst, name.c_str());
]=])
  string(FIND "${S}" "${OLD}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "DAC Q8: transposed allocation anchor not found")
  endif()
  string(REPLACE "${OLD}" "${NEW}" S "${S}")
  set(OLD [=[
    wctx->pending.push_back({ dst, dstp, (size_t) IC * (size_t) K * (size_t) OC * sizeof(float), 0 });
    wctx->staging.push_back(std::move(buf));
    return dst;
]=])
  set(NEW [=[
    if (brat_q8) {
        const size_t rows = (size_t) K * (size_t) OC;
        const size_t bytes = ggml_nbytes(dst);
        auto qbuf = std::make_unique<float[]>((bytes + 3) / 4);
        const size_t written = ggml_quantize_chunk(GGML_TYPE_Q8_0, dstp, qbuf.get(), 0, rows, IC, nullptr);
        if (written != bytes) qt_throw("[DAC Q8] transposed quantized byte count mismatch for '%s'", name.c_str());
        wctx->pending.push_back({ dst, qbuf.get(), bytes, 0 });
        wctx->staging.push_back(std::move(qbuf));
    } else {
        wctx->pending.push_back({ dst, dstp, (size_t) IC * (size_t) K * (size_t) OC * sizeof(float), 0 });
    }
    wctx->staging.push_back(std::move(buf));
    return dst;
]=])
  string(FIND "${S}" "${OLD}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "DAC Q8: transposed staging anchor not found")
  endif()
  string(REPLACE "${OLD}" "${NEW}" S "${S}")
  file(WRITE "${BRAT_CONV_FILE}" "${S}")
endif()

file(READ "${BRAT_CONV_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_0_IM2COL_V1")
  set(OLD [=[
static struct ggml_tensor * qwen_conv1d(struct ggml_context * ctx,
                                        struct ggml_tensor *  w,
                                        struct ggml_tensor *  x,
                                        int                   s,
                                        int                   d) {
    struct ggml_tensor * y =
        ggml_conv_2d_direct(ctx, ggml_reshape_4d(ctx, w, w->ne[0], 1, w->ne[1], w->ne[2]),
                            ggml_reshape_4d(ctx, x, x->ne[0], 1, x->ne[1], x->ne[2]), s, 1, 0, 0, d, 1);
    return ggml_reshape_3d(ctx, y, y->ne[0], y->ne[2], y->ne[3]);
}
]=])
  set(NEW [=[
static struct ggml_tensor * qwen_conv1d(struct ggml_context * ctx,
                                        struct ggml_tensor *  w,
                                        struct ggml_tensor *  x,
                                        int k, int s, int d) {
    if (w->type == GGML_TYPE_Q8_0) {
        // BRAT_DAC_Q8_0_IM2COL_V1: GGML packs F32 patches to Q8_0.
        const int64_t ic = x->ne[1], oc = w->ne[2], kk = (int64_t) k * x->ne[1];
        if (kk != w->ne[0] || kk % 32) qt_throw("[DAC Q8] invalid conv row width");
        struct ggml_tensor * shape = ggml_new_tensor_4d(ctx, GGML_TYPE_F32, k, ic, oc, 1);
        struct ggml_tensor * input = ggml_reshape_4d(ctx, x, x->ne[0], 1, ic, x->ne[2]);
        struct ggml_tensor * patches = ggml_im2col(ctx, shape, input, s, 1, 0, 0, d, 1, false, GGML_TYPE_F32);
        const int64_t out_t = patches->ne[1];
        struct ggml_tensor * p2 = ggml_reshape_2d(ctx, patches, kk, out_t * x->ne[2]);
        struct ggml_tensor * w2 = ggml_reshape_2d(ctx, w, kk, oc);
        struct ggml_tensor * m = ggml_mul_mat(ctx, w2, p2);
        struct ggml_tensor * y = ggml_reshape_3d(ctx, m, oc, out_t, x->ne[2]);
        return ggml_cont(ctx, ggml_permute(ctx, y, 1, 0, 2, 3));
    }
    struct ggml_tensor * y =
        ggml_conv_2d_direct(ctx, ggml_reshape_4d(ctx, w, w->ne[0], 1, w->ne[1], w->ne[2]),
                            ggml_reshape_4d(ctx, x, x->ne[0], 1, x->ne[1], x->ne[2]), s, 1, 0, 0, d, 1);
    return ggml_reshape_3d(ctx, y, y->ne[0], y->ne[2], y->ne[3]);
}
]=])
  string(FIND "${S}" "${OLD}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "DAC Q8: qwen_conv1d anchor not found")
  endif()
  string(REPLACE "${OLD}" "${NEW}" S "${S}")
  string(REPLACE "qwen_conv1d(ctx, w, ggml_reshape_3d(ctx, y, y->ne[0], y->ne[1], 1), s, d)"
                 "qwen_conv1d(ctx, w, ggml_reshape_3d(ctx, y, y->ne[0], y->ne[1], 1), k, s, d)" S "${S}")
  string(REPLACE "qwen_conv1d(ctx, w, x_ext, 1, d)" "qwen_conv1d(ctx, w, x_ext, k, 1, d)" S "${S}")
  string(REPLACE "qwen_conv1d(ctx, ru->c2w, x, 1, 1)" "qwen_conv1d(ctx, ru->c2w, x, 1, 1, 1)" S "${S}")
  # Ensure causal helper passes its original kernel width; direct pointwise callers retain a 5-arg wrapper.
  string(REPLACE
    "y = qwen_conv1d(ctx, w, ggml_reshape_3d(ctx, y, y->ne[0], y->ne[1], 1), s, d);"
    "y = qwen_conv1d(ctx, w, ggml_reshape_3d(ctx, y, y->ne[0], y->ne[1], 1), k, s, d);"
    S "${S}")
  set(OLD_WRAPPER [=[
static struct ggml_tensor * qwen_causal_conv1d(struct ggml_context * ctx,
]=])
  set(WRAPPER [=[
static struct ggml_tensor * qwen_conv1d(struct ggml_context * ctx,
                                        struct ggml_tensor * w,
                                        struct ggml_tensor * x,
                                        int s, int d) {
    return qwen_conv1d(ctx, w, x, 1, s, d);
}

static struct ggml_tensor * qwen_causal_conv1d(struct ggml_context * ctx,
]=])
  string(FIND "${S}" "${OLD_WRAPPER}" WRAP_POS)
  if(WRAP_POS EQUAL -1)
    message(FATAL_ERROR "DAC Q8: causal wrapper insertion point missing")
  endif()
  string(REPLACE "${OLD_WRAPPER}" "${WRAPPER}" S "${S}")
  file(WRITE "${BRAT_CONV_FILE}" "${S}")
endif()

file(READ "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu.c" GGML_CPU_SOURCE)
if(NOT GGML_CPU_SOURCE MATCHES "ggml_vec_dot_q8_0_q8_0")
  message(FATAL_ERROR "DAC Q8: pinned GGML has no Q8_0 x Q8_0 vec_dot")
endif()
message(STATUS "BRAT DAC Q8_0 patch active; Q8_0 vec_dot registration found.")
