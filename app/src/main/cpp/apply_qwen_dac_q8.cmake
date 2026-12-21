set(BRAT_CONV_FILE "${qwentts_source_SOURCE_DIR}/src/causal-trans-conv.h")
set(BRAT_WEIGHTS_FILE "${qwentts_source_SOURCE_DIR}/src/gguf-weights.h")

file(READ "${BRAT_WEIGHTS_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_0_LOAD_V3")
  set(OLD [=[
    // F16 source: direct passthrough, no conversion.
    if (src->type == GGML_TYPE_F16) {
        return gf_load_tensor(wctx, gf, name);
    }
]=])
  set(NEW [=[
    // BRAT_DAC_Q8_0_LOAD_V3: quantize only ordinary DAC convolution weights.
    const bool brat_dac = name.rfind("tok_dec.dec.", 0) == 0;
    const int64_t brat_k = src->ne[0] * src->ne[1];
    const int64_t brat_kpad = (brat_k + 31) & ~INT64_C(31);
    const int64_t brat_oc = src->ne[2];
    const bool brat_type_ok = src->type == GGML_TYPE_F32 || src->type == GGML_TYPE_F16 || src->type == GGML_TYPE_BF16;
    if (brat_dac && n_dims >= 2 && brat_k > 0 && brat_oc > 0 && brat_type_ok) {
        struct ggml_tensor * tensor = ggml_new_tensor_3d(wctx->ctx, GGML_TYPE_Q8_0, brat_kpad, 1, brat_oc);
        ggml_set_name(tensor, name.c_str());
        const void * raw = gf.mapping + gf.data_offset + gguf_get_tensor_offset(gf.gguf, idx);
        auto f32 = std::make_unique<float[]>((size_t) brat_kpad * (size_t) brat_oc);
        std::fill_n(f32.get(), (size_t) brat_kpad * (size_t) brat_oc, 0.0f);
        for (int64_t oc = 0; oc < brat_oc; ++oc) {
            for (int64_t k = 0; k < brat_k; ++k) {
                const size_t si = (size_t) oc * (size_t) brat_k + (size_t) k;
                const size_t di = (size_t) oc * (size_t) brat_kpad + (size_t) k;
                if (src->type == GGML_TYPE_F32) f32[di] = ((const float *) raw)[si];
                else if (src->type == GGML_TYPE_F16) f32[di] = ggml_fp16_to_fp32(((const ggml_fp16_t *) raw)[si]);
                else f32[di] = ggml_bf16_to_fp32(((const ggml_bf16_t *) raw)[si]);
            }
        }
        const size_t bytes = ggml_nbytes(tensor);
        auto qbuf = std::make_unique<float[]>((bytes + 3) / 4);
        const size_t written = ggml_quantize_chunk(GGML_TYPE_Q8_0, f32.get(), qbuf.get(), 0, brat_oc, brat_kpad, nullptr);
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

# The padding/quantization paths use the standard copy/fill algorithms.
file(READ "${BRAT_WEIGHTS_FILE}" S)
if(NOT S MATCHES "#include <algorithm>")
  string(REPLACE "#include <cstdio>" "#include <algorithm>\n#include <cstdio>" S "${S}")
  file(WRITE "${BRAT_WEIGHTS_FILE}" "${S}")
endif()
file(READ "${BRAT_CONV_FILE}" S)
if(NOT S MATCHES "#include <algorithm>")
  string(REPLACE "#include <cstdio>" "#include <algorithm>\n#include <cstdio>" S "${S}")
  file(WRITE "${BRAT_CONV_FILE}" "${S}")
endif()

file(READ "${BRAT_CONV_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_0_CTW_V2")
  set(OLD [=[
    struct ggml_tensor * dst = ggml_new_tensor_2d(wctx->ctx, GGML_TYPE_F32, IC, K * OC);
    ggml_set_name(dst, name.c_str());
]=])
  set(NEW [=[
    // BRAT_DAC_Q8_0_CTW_V2: preserve permutation, quantize rows over IC.
    const int Ipad = (IC + 31) & ~31;
    const bool brat_q8 = true;
    struct ggml_tensor * dst = ggml_new_tensor_2d(wctx->ctx, GGML_TYPE_Q8_0, Ipad, K * OC);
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
        auto padded = std::make_unique<float[]>((size_t) Ipad * rows);
        std::fill_n(padded.get(), (size_t) Ipad * rows, 0.0f);
        for (size_t row = 0; row < rows; ++row) {
            std::copy_n(dstp + row * (size_t) IC, (size_t) IC, padded.get() + row * (size_t) Ipad);
        }
        const size_t bytes = ggml_nbytes(dst);
        auto qbuf = std::make_unique<float[]>((bytes + 3) / 4);
        const size_t written = ggml_quantize_chunk(GGML_TYPE_Q8_0, padded.get(), qbuf.get(), 0, rows, Ipad, nullptr);
        if (written != bytes) qt_throw("[DAC Q8] transposed quantized byte count mismatch for '%s'", name.c_str());
        wctx->pending.push_back({ dst, qbuf.get(), bytes, 0 });
        wctx->staging.push_back(std::move(qbuf));
        wctx->staging.push_back(std::move(padded));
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
if(NOT S MATCHES "BRAT_DAC_Q8_0_IM2COL_V2")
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
        // BRAT_DAC_Q8_0_IM2COL_V2: GGML packs F32 patches to Q8_0.
        const int64_t ic = x->ne[1], oc = w->ne[2], kk = (int64_t) k * x->ne[1], kpad = w->ne[0];
        if (kk <= 0 || kk > kpad || (kpad % 32) != 0) qt_throw("[DAC Q8] invalid padded conv row width");
        struct ggml_tensor * shape = ggml_new_tensor_4d(ctx, GGML_TYPE_F32, k, ic, oc, 1);
        struct ggml_tensor * input = ggml_reshape_4d(ctx, x, x->ne[0], 1, ic, x->ne[2]);
        struct ggml_tensor * patches = ggml_im2col(ctx, shape, input, s, 1, 0, 0, d, 1, false, GGML_TYPE_F32);
        if (kpad > kk) patches = ggml_pad(ctx, patches, (int) (kpad - kk), 0, 0, 0);
        const int64_t out_t = patches->ne[1];
        struct ggml_tensor * p2 = ggml_reshape_2d(ctx, patches, kpad, out_t * x->ne[2]);
        struct ggml_tensor * w2 = ggml_reshape_2d(ctx, w, kpad, oc);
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

# ConvTranspose weights are Q8_0 with IC padded to a full block; pad both
# offline and streaming inputs identically before the Q8_0 x Q8_0 GEMM.
file(READ "${BRAT_CONV_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_CTW_INPUT_PAD_V1")
  set(OLD [=[
    struct ggml_tensor * xt = ggml_cont(ctx, ggml_transpose(ctx, x));

    // mul_mat contracts over IC: col [K*OC, T_in(, N)]
]=])
  set(NEW [=[
    struct ggml_tensor * xt = ggml_cont(ctx, ggml_transpose(ctx, x));
    if (w_perm->type == GGML_TYPE_Q8_0 && w_perm->ne[0] > xt->ne[0]) {
        xt = ggml_pad(ctx, xt, (int) (w_perm->ne[0] - xt->ne[0]), 0, 0, 0);
    }

    // BRAT_DAC_Q8_CTW_INPUT_PAD_V1
    // mul_mat contracts over padded IC: col [K*OC, T_in(, N)]
]=])
  string(FIND "${S}" "${OLD}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "DAC Q8: offline ConvTranspose input anchor missing")
  endif()
  string(REPLACE "${OLD}" "${NEW}" S "${S}")
  set(OLD [=[
    struct ggml_tensor * xt  = ggml_cont(ctx, ggml_transpose(ctx, x));  // [IC, T, N]
    struct ggml_tensor * col = ggml_mul_mat(ctx, w_perm, xt);           // [K*OC, T, N]
]=])
  set(NEW [=[
    struct ggml_tensor * xt  = ggml_cont(ctx, ggml_transpose(ctx, x));  // [IC, T, N]
    if (w_perm->type == GGML_TYPE_Q8_0 && w_perm->ne[0] > xt->ne[0]) {
        xt = ggml_pad(ctx, xt, (int) (w_perm->ne[0] - xt->ne[0]), 0, 0, 0);
    }
    struct ggml_tensor * col = ggml_mul_mat(ctx, w_perm, xt);           // [K*OC, T, N]
]=])
  string(FIND "${S}" "${OLD}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "DAC Q8: streaming ConvTranspose input anchor missing")
  endif()
  string(REPLACE "${OLD}" "${NEW}" S "${S}")
  file(WRITE "${BRAT_CONV_FILE}" "${S}")
endif()


# BRAT_DAC_Q8_FORCE_LOADER_V1
# apply_qwen_diagnostics.cmake redirects the 26 ordinary DAC weights to
# dac_load_f32(). The Q8 experiment must route those same call sites through
# gf_load_conv(), whose loader above creates the padded Q8_0 tensors.
set(BRAT_DAC_DECODER_FILE "${qwentts_source_SOURCE_DIR}/src/dac-decoder-v2.h")
file(READ "${BRAT_DAC_DECODER_FILE}" S)
if(NOT S MATCHES "BRAT_DAC_Q8_FORCE_LOADER_V1")
  set(OLD [=[
d->conv_pre_w = dac_load_f32(&wctx, gf, "tok_dec.dec.0.conv.weight");
]=])
  set(NEW [=[
d->conv_pre_w = gf_load_conv(&wctx, gf, "tok_dec.dec.0.conv.weight");
]=])
  string(FIND "${S}" "${OLD}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "DAC Q8: pre-conv F32 loader call not found")
  endif()
  string(REPLACE "${OLD}" "${NEW}" S "${S}")

  set(OLD [=[
ru.c1w = dac_load_f32(&wctx, gf, std::string(rp) + ".conv1.weight");
]=])
  set(NEW [=[
ru.c1w = gf_load_conv(&wctx, gf, std::string(rp) + ".conv1.weight");
]=])
  string(FIND "${S}" "${OLD}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "DAC Q8: residual conv1 F32 loader call not found")
  endif()
  string(REPLACE "${OLD}" "${NEW}" S "${S}")

  set(OLD [=[
ru.c2w = dac_load_f32(&wctx, gf, std::string(rp) + ".conv2.weight");
]=])
  set(NEW [=[
ru.c2w = gf_load_conv(&wctx, gf, std::string(rp) + ".conv2.weight");
]=])
  string(FIND "${S}" "${OLD}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "DAC Q8: residual conv2 F32 loader call not found")
  endif()
  string(REPLACE "${OLD}" "${NEW}" S "${S}")

  set(OLD [=[
d->conv_post_w = dac_load_f32(&wctx, gf, "tok_dec.dec.6.conv.weight");
]=])
  set(NEW [=[
d->conv_post_w = gf_load_conv(&wctx, gf, "tok_dec.dec.6.conv.weight");
]=])
  string(FIND "${S}" "${OLD}" P)
  if(P EQUAL -1)
    message(FATAL_ERROR "DAC Q8: post-conv F32 loader call not found")
  endif()
  string(REPLACE "${OLD}" "${NEW}" S "${S}")
  string(REPLACE "/* BRAT_DAC_FULL_F32_V1 */" "/* BRAT_DAC_FULL_F32_V1; overridden by BRAT_DAC_Q8_FORCE_LOADER_V1 */" S "${S}")
  file(WRITE "${BRAT_DAC_DECODER_FILE}" "${S}")
endif()

file(READ "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu.c" GGML_CPU_SOURCE)
if(NOT GGML_CPU_SOURCE MATCHES "ggml_vec_dot_q8_0_q8_0")
  message(FATAL_ERROR "DAC Q8: pinned GGML has no Q8_0 x Q8_0 vec_dot")
endif()
message(STATUS "BRAT DAC Q8_0 patch active; Q8_0 vec_dot registration found.")
