# BRAT Talker Group B: fuse two MUL_MAT nodes and their SwiGLU epilogue
# in the GGML CPU graph scheduler. The existing per-weight-type vec_dot
# kernels are reused; the shared activation is quantized only once.

# BRAT paired ARM Q4_K kernel: one shared Q8_K K-loop updates Gate and Up accumulators.
set(BRAT_ARM_QUANTS_C "\${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/arch/arm/quants.c")
file(READ "\${BRAT_ARM_QUANTS_C}" BRAT_ARM_QUANTS_SOURCE)
if(NOT BRAT_ARM_QUANTS_SOURCE MATCHES "ggml_vec_dot_q4_K_q8_K_pair")
    set(BRAT_Q4K_PAIR_IMPL [=[
void ggml_vec_dot_q4_K_q8_K_pair(
        int n, float * GGML_RESTRICT sg, float * GGML_RESTRICT su,
        const void * GGML_RESTRICT vgate, const void * GGML_RESTRICT vup,
        const void * GGML_RESTRICT vy) {
    assert(n % QK_K == 0);
#if defined(__ARM_NEON)
    const block_q4_K * GGML_RESTRICT gate = vgate;
    const block_q4_K * GGML_RESTRICT up   = vup;
    const block_q8_K * GGML_RESTRICT y    = vy;
    const int nb = n / QK_K;
    const uint8x16_t m4b = vdupq_n_u8(0x0f);
    const int32x4_t mzero = vdupq_n_s32(0);
    float sum_gate = 0.0f;
    float sum_up = 0.0f;

    for (int i = 0; i < nb; ++i) {
        uint32_t gate_tmp[4] = {0}, up_tmp[4] = {0};
        memcpy(gate_tmp, gate[i].scales, 12);
        memcpy(up_tmp, up[i].scales, 12);
        uint32x2_t gate_mins8 = {0}, up_mins8 = {0};
        gate_mins8 = vset_lane_u32(gate_tmp[1] & 0x3f3f3f3f, gate_mins8, 0);
        gate_mins8 = vset_lane_u32(((gate_tmp[2] >> 4) & 0x0f0f0f0f) | (((gate_tmp[1] >> 6) & 0x03030303) << 4), gate_mins8, 1);
        up_mins8 = vset_lane_u32(up_tmp[1] & 0x3f3f3f3f, up_mins8, 0);
        up_mins8 = vset_lane_u32(((up_tmp[2] >> 4) & 0x0f0f0f0f) | (((up_tmp[1] >> 6) & 0x03030303) << 4), up_mins8, 1);
        gate_tmp[1] = (gate_tmp[2] & 0x0f0f0f0f) | (((gate_tmp[0] >> 6) & 0x03030303) << 4);
        gate_tmp[0] &= 0x3f3f3f3f;
        up_tmp[1] = (up_tmp[2] & 0x0f0f0f0f) | (((up_tmp[0] >> 6) & 0x03030303) << 4);
        up_tmp[0] &= 0x3f3f3f3f;

        const int16x8_t q8sums = vpaddq_s16(vld1q_s16(y[i].bsums), vld1q_s16(y[i].bsums + 8));
        const int16x8_t gate_mins = vreinterpretq_s16_u16(vmovl_u8(vreinterpret_u8_u32(gate_mins8)));
        const int16x8_t up_mins = vreinterpretq_s16_u16(vmovl_u8(vreinterpret_u8_u32(up_mins8)));
        const int32x4_t gate_min_prod = vaddq_s32(vmull_s16(vget_low_s16(q8sums), vget_low_s16(gate_mins)), vmull_s16(vget_high_s16(q8sums), vget_high_s16(gate_mins)));
        const int32x4_t up_min_prod = vaddq_s32(vmull_s16(vget_low_s16(q8sums), vget_low_s16(up_mins)), vmull_s16(vget_high_s16(q8sums), vget_high_s16(up_mins)));
        const uint8_t * gate_scales = (const uint8_t *) gate_tmp;
        const uint8_t * up_scales = (const uint8_t *) up_tmp;
        const uint8_t * gate_q4 = gate[i].qs;
        const uint8_t * up_q4 = up[i].qs;
        const int8_t * q8 = y[i].qs;
        int32_t gate_sumi1 = 0, gate_sumi2 = 0, up_sumi1 = 0, up_sumi2 = 0;
        sum_gate -= y[i].d * GGML_CPU_FP16_TO_FP32(gate[i].dmin) * vaddvq_s32(gate_min_prod);
        sum_up -= y[i].d * GGML_CPU_FP16_TO_FP32(up[i].dmin) * vaddvq_s32(up_min_prod);

        for (int j = 0; j < QK_K/64; ++j) {
            const ggml_uint8x16x2_t gate_bits = ggml_vld1q_u8_x2(gate_q4); gate_q4 += 32;
            const ggml_uint8x16x2_t up_bits = ggml_vld1q_u8_x2(up_q4); up_q4 += 32;
            const ggml_int8x16x2_t q8_low = ggml_vld1q_s8_x2(q8); q8 += 32;
            const int32x4_t gate_low = ggml_vdotq_s32(ggml_vdotq_s32(mzero, vreinterpretq_s8_u8(vandq_u8(gate_bits.val[0], m4b)), q8_low.val[0]), vreinterpretq_s8_u8(vandq_u8(gate_bits.val[1], m4b)), q8_low.val[1]);
            const int32x4_t up_low = ggml_vdotq_s32(ggml_vdotq_s32(mzero, vreinterpretq_s8_u8(vandq_u8(up_bits.val[0], m4b)), q8_low.val[0]), vreinterpretq_s8_u8(vandq_u8(up_bits.val[1], m4b)), q8_low.val[1]);
            gate_sumi1 += vaddvq_s32(gate_low) * gate_scales[2*j];
            up_sumi1 += vaddvq_s32(up_low) * up_scales[2*j];

            const ggml_int8x16x2_t q8_high = ggml_vld1q_s8_x2(q8); q8 += 32;
            const int32x4_t gate_high = ggml_vdotq_s32(ggml_vdotq_s32(mzero, vreinterpretq_s8_u8(vshrq_n_u8(gate_bits.val[0], 4)), q8_high.val[0]), vreinterpretq_s8_u8(vshrq_n_u8(gate_bits.val[1], 4)), q8_high.val[1]);
            const int32x4_t up_high = ggml_vdotq_s32(ggml_vdotq_s32(mzero, vreinterpretq_s8_u8(vshrq_n_u8(up_bits.val[0], 4)), q8_high.val[0]), vreinterpretq_s8_u8(vshrq_n_u8(up_bits.val[1], 4)), q8_high.val[1]);
            gate_sumi2 += vaddvq_s32(gate_high) * gate_scales[2*j+1];
            up_sumi2 += vaddvq_s32(up_high) * up_scales[2*j+1];
        }
        sum_gate += y[i].d * GGML_CPU_FP16_TO_FP32(gate[i].d) * (gate_sumi1 + gate_sumi2);
        sum_up += y[i].d * GGML_CPU_FP16_TO_FP32(up[i].d) * (up_sumi1 + up_sumi2);
    }
    *sg = sum_gate;
    *su = sum_up;
#else
    ggml_vec_dot_q4_K_q8_K_generic(n, sg, 0, vgate, 0, vy, 0, 1);
    ggml_vec_dot_q4_K_q8_K_generic(n, su, 0, vup, 0, vy, 0, 1);
#endif
}
]=])
    set(BRAT_Q4K_PAIR_ANCHOR [=[
void ggml_vec_dot_q5_K_q8_K(]=])
    string(FIND "\${BRAT_ARM_QUANTS_SOURCE}" "\${BRAT_Q4K_PAIR_ANCHOR}" BRAT_Q4K_PAIR_OFFSET)
    if(BRAT_Q4K_PAIR_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT paired Q4_K: pinned ARM quants insertion point changed.")
    endif()
    string(REPLACE "\${BRAT_Q4K_PAIR_ANCHOR}" "\${BRAT_Q4K_PAIR_IMPL}\\n\\n\${BRAT_Q4K_PAIR_ANCHOR}" BRAT_ARM_QUANTS_SOURCE "\${BRAT_ARM_QUANTS_SOURCE}")
    file(WRITE "\${BRAT_ARM_QUANTS_C}" "\${BRAT_ARM_QUANTS_SOURCE}")
endif()

set(BRAT_GGML_CPU_CPP "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu.c")
file(READ "${BRAT_GGML_CPU_CPP}" BRAT_GGML_CPU_SOURCE)

if(NOT BRAT_GGML_CPU_SOURCE MATCHES "brat_talker_mul_mat_swiglu_fused")
    set(BRAT_SWIGLU_FUSED_HELPER [=[
static int ggml_cpu_try_fuse_mul_mat_swiglu(
        const struct ggml_cgraph * cgraph,
        const int node_n,
        const struct ggml_compute_params * params,
        const struct ggml_cplan * cplan) {
    if (node_n + 2 >= cgraph->n_nodes || cplan->abort_callback || cplan->use_ref) {
        return 0;
    }

    struct ggml_tensor * gate = cgraph->nodes[node_n + 0];
    struct ggml_tensor * up   = cgraph->nodes[node_n + 1];
    struct ggml_tensor * glu  = cgraph->nodes[node_n + 2];

    if (gate->op != GGML_OP_MUL_MAT || up->op != GGML_OP_MUL_MAT || glu->op != GGML_OP_GLU ||
        ggml_get_op_params_i32(glu, 0) != GGML_GLU_OP_SWIGLU ||
        ggml_get_op_params_i32(glu, 1) != 0 ||
        gate->src[1] == NULL || gate->src[1] != up->src[1] ||
        gate->src[0] == up->src[0] ||
        gate->src[2] != NULL || up->src[2] != NULL ||
        ggml_get_op_params_i32(gate, 1) != 0 ||
        ggml_get_op_params_i32(up, 1) != 0) {
        return 0;
    }

    const int ids[] = { node_n + 0, node_n + 1, node_n + 2 };
    const enum ggml_op expected_ops[] = { GGML_OP_MUL_MAT, GGML_OP_MUL_MAT, GGML_OP_GLU };
    const int outputs[] = { node_n + 2 };
    if (!ggml_can_fuse_subgraph_ext(cgraph, ids, 3, expected_ops, outputs, 1)) {
        return 0;
    }

    const struct ggml_tensor * gw = gate->src[0];
    const struct ggml_tensor * uw = up->src[0];
    const struct ggml_tensor * x  = gate->src[1];

#if !defined(__aarch64__)
    if (params->ith == 0) GGML_LOG_INFO("[BRAT_TALKER_GLU_FUSED] active=0 reason=non_aarch64\\n");
    return 0;
#endif
    // The pinned KleidiAI Q4_K kernel is SME2-only. On non-SME2 ARM devices,
    // preserve the existing ARM Q4_K->Q8_K vec_dot kernel and fuse around it.
    if (gw->type != GGML_TYPE_Q4_K || gw->extra != NULL) {
        if (params->ith == 0) GGML_LOG_INFO("[BRAT_TALKER_GLU_FUSED] active=0 reason=not_plain_q4_k_or_backend_owned\\n");
        return 0;
    }

    // Talker prefill and batched decode both use contiguous F32 [hidden, tokens]
    // activations and 2-D projection weights. Reject anything outside that shape.
    if (x->type != GGML_TYPE_F32 || !ggml_is_contiguous(x) ||
        gate->type != GGML_TYPE_F32 || up->type != GGML_TYPE_F32 || glu->type != GGML_TYPE_F32 ||
        !ggml_is_contiguous(gate) || !ggml_is_contiguous(up) || !ggml_is_contiguous(glu) ||
        gw->type != uw->type || !ggml_is_contiguous(gw) || !ggml_is_contiguous(uw) ||
        gw->ne[0] != x->ne[0] || uw->ne[0] != x->ne[0] ||
        gw->ne[1] != gate->ne[0] || uw->ne[1] != up->ne[0] ||
        gate->ne[1] != x->ne[1] || up->ne[1] != x->ne[1] ||
        gate->ne[0] != up->ne[0] || !ggml_are_same_shape(gate, up) ||
        !ggml_are_same_shape(gate, glu) ||
        x->ne[2] != 1 || x->ne[3] != 1 ||
        gw->ne[2] != 1 || gw->ne[3] != 1 ||
        uw->ne[2] != 1 || uw->ne[3] != 1 ||
        gate->ne[2] != 1 || gate->ne[3] != 1) {
        return 0;
    }

    extern void ggml_vec_dot_q4_K_q8_K_pair(int n, float * sg, float * su, const void * gate, const void * up, const void * input);\n\n    const enum ggml_type weight_type = gw->type;
    const enum ggml_type vec_dot_type = type_traits_cpu[weight_type].vec_dot_type;
    ggml_vec_dot_t const vec_dot = type_traits_cpu[weight_type].vec_dot;
    ggml_from_float_t const from_float = type_traits_cpu[vec_dot_type].from_float;
    if (vec_dot == NULL || from_float == NULL || vec_dot_type != GGML_TYPE_Q8_K) {
        return 0;
    }

    const int64_t input_width = x->ne[0];
    const int64_t output_width = gate->ne[0];
    const int64_t token_count = ggml_nrows(x);
    const size_t input_row_size = ggml_row_size(vec_dot_type, input_width);
    if (input_width % ggml_blck_size(vec_dot_type) != 0) {
        return 0;
    }
    const bool input_already_packed = x->type == vec_dot_type;
    if (!input_already_packed &&
        (params->wdata == NULL || params->wsize < (size_t) token_count * input_row_size)) {
        return 0;
    }
    if (input_already_packed) {
        const uintptr_t x_begin = (uintptr_t) x->data;
        const uintptr_t y_begin = (uintptr_t) glu->data;
        const uintptr_t x_end = x_begin + ggml_nbytes(x);
        const uintptr_t y_end = y_begin + ggml_nbytes(glu);
        if (x_begin < y_end && y_begin < x_end) {
            return 0;
        }
    }

    void * packed_input = input_already_packed ? x->data : params->wdata;

    // Quantize the shared activation once for both projections.
    if (!input_already_packed) {
        for (int64_t token = params->ith; token < token_count; token += params->nth) {
            const float * src = (const float *) ((const char *) x->data + token * x->nb[1]);
            void * dst = (char *) packed_input + token * input_row_size;
            from_float(src, dst, input_width);
        }
    }
    ggml_barrier(params->threadpool);

    const int64_t total = output_width * token_count;
    for (int64_t task = params->ith; task < total; task += params->nth) {
        const int64_t row = task % output_width;
        const int64_t token = task / output_width;
        const void * input_row = (const char *) packed_input + token * input_row_size;
        const char * gate_row = (const char *) gw->data + row * gw->nb[1];
        const char * up_row   = (const char *) uw->data + row * uw->nb[1];
        float gate_value = 0.0f;
        float up_value = 0.0f;

        ggml_vec_dot_q4_K_q8_K_pair(input_width, &gate_value, &up_value, gate_row, up_row, input_row);

        float * out = (float *) ((char *) glu->data + token * glu->nb[1]) + row;
        ggml_vec_swiglu_f32(1, out, &gate_value, &up_value);
    }

    ggml_barrier(params->threadpool);
    if (params->ith == 0) {
        GGML_LOG_INFO("[BRAT_TALKER_GLU_FUSED] active=1 backend=arm_vec_dot weight_type=%s tokens=%lld width=%lld threads=%d\n",
            ggml_type_name(weight_type), (long long) token_count,
            (long long) output_width, params->nth);
    }
    return 2;
}
]=])

    set(BRAT_SWIGLU_ANCHOR [=[
static int ggml_cpu_try_fuse_ops(
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_SWIGLU_ANCHOR}" BRAT_SWIGLU_OFFSET)
    if(BRAT_SWIGLU_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Talker SwiGLU fusion: pinned ggml_cpu_try_fuse_ops anchor changed.")
    endif()
    string(REPLACE "${BRAT_SWIGLU_ANCHOR}" "${BRAT_SWIGLU_FUSED_HELPER}\n${BRAT_SWIGLU_ANCHOR}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    set(BRAT_SWIGLU_CALL_ANCHOR [=[
    if (ggml_cpu_disable_fusion || cplan->use_ref) {
        return 0;
    }

    struct ggml_tensor * node = cgraph->nodes[node_n];
]=])
    set(BRAT_SWIGLU_CALL_REPLACEMENT [=[
    if (ggml_cpu_disable_fusion || cplan->use_ref) {
        return 0;
    }

    const int brat_talker_mul_mat_swiglu_fused =
        ggml_cpu_try_fuse_mul_mat_swiglu(cgraph, node_n, params, cplan);
    if (brat_talker_mul_mat_swiglu_fused > 0) {
        return brat_talker_mul_mat_swiglu_fused;
    }

    struct ggml_tensor * node = cgraph->nodes[node_n];
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_SWIGLU_CALL_ANCHOR}" BRAT_SWIGLU_CALL_OFFSET)
    if(BRAT_SWIGLU_CALL_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT Talker SwiGLU fusion: scheduler fusion-dispatch anchor changed.")
    endif()
    string(REPLACE "${BRAT_SWIGLU_CALL_ANCHOR}" "${BRAT_SWIGLU_CALL_REPLACEMENT}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    file(WRITE "${BRAT_GGML_CPU_CPP}" "${BRAT_GGML_CPU_SOURCE}")
endif()
