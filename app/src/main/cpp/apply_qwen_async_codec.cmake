# BRAT_ASYNC_CODEC_STAGE_V1: bounded stateful codec execution overlapped with Talker.
set(BRAT_TTS_PIPELINE_CPP "${qwentts_source_SOURCE_DIR}/src/pipeline-tts.cpp")
if(NOT EXISTS "${BRAT_TTS_PIPELINE_CPP}")
    message(FATAL_ERROR "BRAT async codec: expected pinned pipeline source is missing: ${BRAT_TTS_PIPELINE_CPP}")
endif()
file(SIZE "${BRAT_TTS_PIPELINE_CPP}" BRAT_TTS_PIPELINE_SIZE)
file(READ "${BRAT_TTS_PIPELINE_CPP}" BRAT_TTS_PIPELINE_SOURCE)
string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "static bool tts_engine_codec_flush" BRAT_CODEC_FLUSH_SOURCE_START)
string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "// Attach a fresh streaming lane" BRAT_CODEC_FLUSH_SOURCE_END)
message(STATUS "BRAT async codec source: path=${BRAT_TTS_PIPELINE_CPP} bytes=${BRAT_TTS_PIPELINE_SIZE} start=${BRAT_CODEC_FLUSH_SOURCE_START} end=${BRAT_CODEC_FLUSH_SOURCE_END}")
if(BRAT_CODEC_FLUSH_SOURCE_START EQUAL -1 OR BRAT_CODEC_FLUSH_SOURCE_END EQUAL -1)
    file(STRINGS "${BRAT_TTS_PIPELINE_CPP}" BRAT_PIPELINE_CODEC_LINES REGEX "tts_engine_codec_flush|Attach a fresh streaming lane")
    message(STATUS "BRAT async codec source markers: ${BRAT_PIPELINE_CODEC_LINES}")
endif()
if(NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "BRAT_ASYNC_CODEC_STAGE_V1")
    set(A [=[
#include "timer.h"
]=])
    set(B [=[
#include "timer.h"
#include "brat_bounded_serial_worker.h"
#include <chrono>
#include <deque>
#include <future>
#include <functional>
#include <memory>
]=])
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "static bool tts_engine_codec_flush" BRAT_CODEC_CHECK_3)
    message(STATUS "BRAT async codec checkpoint BRAT_CODEC_CHECK_3: ${BRAT_CODEC_CHECK_3}")
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "static bool tts_engine_codec_flush" BRAT_CODEC_CHECK_2)
    message(STATUS "BRAT async codec checkpoint BRAT_CODEC_CHECK_2: ${BRAT_CODEC_CHECK_2}")
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "static bool tts_engine_codec_flush" BRAT_CODEC_CHECK_1)
    message(STATUS "BRAT async codec checkpoint BRAT_CODEC_CHECK_1: ${BRAT_CODEC_CHECK_1}")

    set(A [=[
struct TtsEngine {
]=])
    set(B [=[
/* BRAT_ASYNC_CODEC_STAGE_V1 */
struct BratCodecFlushResult {
    bool ok = false;
    double ms = 0.0;
    std::vector<std::vector<float>> audio;
};
struct BratPendingCodecFlush {
    std::future<BratCodecFlushResult> future;
    int T = 0;
    int M = 0;
    std::vector<TtsJob *> jobs;
    std::vector<std::function<bool(const float *, int)>> callbacks;
};
struct TtsEngine {
]=])
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "static bool tts_engine_codec_flush" BRAT_CODEC_CHECK_2)
    message(STATUS "BRAT async codec checkpoint 2: ${BRAT_CODEC_CHECK_2}")

    set(A [=[
    std::vector<float *> codec_outs;       // per lane out or NULL
};
]=])
    set(B [=[
    std::vector<float *> codec_outs;       // per lane out or NULL
    std::unique_ptr<BratBoundedSerialWorker> codec_worker;
    std::deque<BratPendingCodecFlush> codec_flushes;
};
]=])
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "static bool tts_engine_codec_flush" BRAT_CODEC_CHECK_3)
    message(STATUS "BRAT async codec checkpoint 3: ${BRAT_CODEC_CHECK_3}")

    string(REPLACE "TtsEngine * tts_engine_new(PipelineTTS * pt, BPETokenizer * tok) {"
                   "static bool tts_engine_codec_collect(TtsEngine * e, bool wait);\n\nTtsEngine * tts_engine_new(PipelineTTS * pt, BPETokenizer * tok) {"
                   BRAT_TTS_PIPELINE_SOURCE BRAT_TTS_PIPELINE_SOURCE)
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "static bool tts_engine_codec_flush" BRAT_CODEC_CHECK_4)
    message(STATUS "BRAT async codec checkpoint 4: ${BRAT_CODEC_CHECK_4}")
    string(REPLACE "    e->codec_outs.assign(maxM, nullptr);\n    e->slots.reserve(maxM);"
                   "    e->codec_outs.assign(maxM, nullptr);\n    e->codec_worker = std::make_unique<BratBoundedSerialWorker>(2);\n    e->slots.reserve(maxM);"
                   BRAT_TTS_PIPELINE_SOURCE BRAT_TTS_PIPELINE_SOURCE)
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "static bool tts_engine_codec_flush" BRAT_CODEC_CHECK_5)
    message(STATUS "BRAT async codec checkpoint 5: ${BRAT_CODEC_CHECK_5}")
    string(REPLACE "void tts_engine_free(TtsEngine * e) {\n    delete e;\n}"
                   "void tts_engine_free(TtsEngine * e) {\n    if (e == nullptr) return;\n    (void) tts_engine_codec_collect(e, true);\n    if (e->codec_worker) e->codec_worker->shutdown();\n    delete e;\n}"
                   BRAT_TTS_PIPELINE_SOURCE BRAT_TTS_PIPELINE_SOURCE)
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "static bool tts_engine_codec_flush" BRAT_CODEC_CHECK_6)
    message(STATUS "BRAT async codec checkpoint 6: ${BRAT_CODEC_CHECK_6}")

    # Use short literal anchors: CMake list/semicolon handling must not alter
    # the multi-line source while searching a large fetched translation unit.
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "static bool tts_engine_codec_flush" BRAT_CODEC_FLUSH_START)
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "// Attach a fresh streaming lane" BRAT_CODEC_FLUSH_END)
    if(BRAT_CODEC_FLUSH_START EQUAL -1 OR BRAT_CODEC_FLUSH_END EQUAL -1 OR BRAT_CODEC_FLUSH_END LESS BRAT_CODEC_FLUSH_START)
        message(FATAL_ERROR "BRAT async codec: codec flush anchors changed (start=${BRAT_CODEC_FLUSH_START}, end=${BRAT_CODEC_FLUSH_END}).")
    endif()
    math(EXPR L "${BRAT_CODEC_FLUSH_END} - ${BRAT_CODEC_FLUSH_START}")
    string(SUBSTRING "${BRAT_TTS_PIPELINE_SOURCE}" ${BRAT_CODEC_FLUSH_START} ${L} OLD)
    set(NEW [=[
static bool tts_engine_codec_flush(TtsEngine * e) {
    PipelineTTS * pt = e->pt;
    const int M = e->codec_M, K = pt->num_code_groups, hop = TOKENIZER_HOP_LENGTH;
    while (e->codec_pending_n > 0) {
        int T = 1 << (CODEC_STREAM_CLASSES - 1);
        while (T > e->codec_pending_n) T >>= 1;
        // Match upstream pipeline_codec_decode_stream_batch layout: [lane][codebook][time].
        std::vector<int32_t> codes((size_t) M * K * T);
        for (int m = 0; m < M; ++m)
            for (int k = 0; k < K; ++k)
                for (int t = 0; t < T; ++t)
                    codes[((size_t)m * K + k) * T + t] =
                        e->codec_pending[((size_t)t * M + m) * K + k];

        BratPendingCodecFlush pending;
        pending.T = T; pending.M = M;
        pending.jobs.resize((size_t)M, nullptr);
        pending.callbacks.resize((size_t)M);
        std::vector<uint8_t> wants((size_t)M, 0);
        for (int m = 0; m < M; ++m) {
            TtsSlot * slot = tts_engine_codec_lane_slot(e, m);
            if (!slot) continue;
            pending.jobs[(size_t)m] = slot->job;
            const auto * params = slot->job->params;
            if (e->codec_live[(size_t)m] && slot->fin_status != QT_STATUS_CANCELLED && params->on_chunk) {
                wants[(size_t)m] = 1;
                const auto callback = params->on_chunk;
                void * user = params->on_chunk_user_data;
                pending.callbacks[(size_t)m] = [callback, user](const float * pcm, int n) {
                    return callback(pcm, n, user);
                };
            }
        }
        qt_log(QT_LOG_INFO, "[BRAT_CODEC_ASYNC_ENQUEUE] T=%d M=%d pending=%zu worker_outstanding=%zu",
            T, M, e->codec_flushes.size(), e->codec_worker->outstanding());
        pending.future = e->codec_worker->submit_future<BratCodecFlushResult>(
            [pt, codes = std::move(codes), wants = std::move(wants), T, M, hop]() mutable {
                BratCodecFlushResult result;
                qt_log(QT_LOG_INFO, "[BRAT_CODEC_ASYNC_BEGIN] T=%d M=%d thread=%zu",
                    T, M, std::hash<std::thread::id>{}(std::this_thread::get_id()));
                result.audio.resize((size_t)M);
                std::vector<float *> outputs((size_t)M, nullptr);
                for (int m = 0; m < M; ++m) if (wants[(size_t)m]) {
                    result.audio[(size_t)m].resize((size_t)T * hop);
                    outputs[(size_t)m] = result.audio[(size_t)m].data();
                }
                const auto begin = std::chrono::steady_clock::now();
                result.ok = pipeline_codec_decode_stream_batch(&pt->codec, codes.data(), T, M, outputs.data());
                result.ms = std::chrono::duration<double, std::milli>(
                    std::chrono::steady_clock::now() - begin).count();
                qt_log(QT_LOG_INFO, "[BRAT_CODEC_ASYNC_END] T=%d M=%d ok=%d ms=%.3f",
                    T, M, result.ok ? 1 : 0, result.ms);
                return result;
            });
        e->codec_flushes.emplace_back(std::move(pending));
        e->codec_pending_n -= T;
        if (e->codec_pending_n > 0)
            std::memmove(e->codec_pending.data(), e->codec_pending.data() + (size_t)T * M * K,
                (size_t)e->codec_pending_n * M * K * sizeof(int32_t));
    }
    return true;
}

static bool tts_engine_codec_collect(TtsEngine * e, bool wait) {
    bool ok = true;
    while (!e->codec_flushes.empty()) {
        auto & front = e->codec_flushes.front();
        if (!wait && front.future.wait_for(std::chrono::seconds(0)) != std::future_status::ready) break;
        BratPendingCodecFlush pending = std::move(front);
        e->codec_flushes.pop_front();
        BratCodecFlushResult result;
        try { result = pending.future.get(); } catch (...) { result.ok = false; }
        qt_log(QT_LOG_INFO, "[BRAT_CODEC_ASYNC_COLLECT] T=%d M=%d ok=%d ms=%.3f",
            pending.T, pending.M, result.ok ? 1 : 0, result.ms);
        if (!result.ok) {
            ok = false;
            qt_set_error("BRAT async codec worker: streaming decode failed");
            qt_log(QT_LOG_ERROR, "[BRAT_CODEC_ASYNC_ERROR] T=%d M=%d", pending.T, pending.M);
        }
        for (int m = 0; m < pending.M; ++m) {
            TtsJob * job = pending.jobs[(size_t)m];
            if (!job) continue;
            TtsSlot * slot = nullptr;
            for (TtsSlot & candidate : e->slots) if (candidate.job == job) { slot = &candidate; break; }
            if (!slot) continue;
            slot->perf.codec_ms += result.ms;
            if (!result.ok) {
                slot->finished = true;
                slot->fin_status = QT_STATUS_GENERATE_FAILED;
            } else {
                auto & callback = pending.callbacks[(size_t)m];
                if (callback && !result.audio[(size_t)m].empty() &&
                    !callback(result.audio[(size_t)m].data(), pending.T * TOKENIZER_HOP_LENGTH)) {
                    qt_log(QT_LOG_INFO, "[Pipeline] on_chunk callback aborted the synthesis (lane %d)", m);
                    slot->finished = true;
                    slot->fin_status = QT_STATUS_CANCELLED;
                }
            }
        }
    }
    return ok;
}

]=])
    string(REPLACE "${OLD}" "${NEW}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")

    set(A [=[
    PipelineTTS *   pt = e->pt;
    PipelineCodec * pc = &pt->codec;
    const int       K  = pt->num_code_groups;
    if (e->codec_pending_n > 0 && !tts_engine_codec_flush(e)) {
]=])
    set(B [=[
    PipelineTTS *   pt = e->pt;
    PipelineCodec * pc = &pt->codec;
    const int       K  = pt->num_code_groups;
    if (!tts_engine_codec_collect(e, true)) return false;
    if (e->codec_pending_n > 0) {
        if (!tts_engine_codec_flush(e) || !tts_engine_codec_collect(e, true)) return false;
    }
]=])
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")

    # Keep every stateful PipelineCodec operation on the same worker owner thread.
    set(A [=[
    const int set = e->codec_M;
    if (s->ref_codes_ptr != NULL) {
        Timer          t_seed;
        const uint64_t key = pipeline_codec_ref_key(s->ref_codes_ptr, K, s->ref_codes_T);
        if (!pipeline_codec_stream_restore(pc, key, set)) {
            const int staging = pt->max_batch;
            if (!pipeline_codec_stream_reset(pc, staging)) {
                return false;
            }
            std::vector<int32_t> chunk((size_t) (1 << (CODEC_STREAM_CLASSES - 1)) * (size_t) K);
            int                  t0 = 0;
            while (t0 < s->ref_codes_T) {
                int T = 1 << (CODEC_STREAM_CLASSES - 1);
                while (T > s->ref_codes_T - t0) {
                    T >>= 1;
                }
                for (int k = 0; k < K; k++) {
                    for (int t = 0; t < T; t++) {
                        chunk[(size_t) k * (size_t) T + (size_t) t] =
                            s->ref_codes_ptr[(size_t) k * (size_t) s->ref_codes_T + (size_t) (t0 + t)];
                    }
                }
                if (!pipeline_codec_decode_stream(pc, chunk.data(), T, NULL)) {
                    return false;
                }
                t0 += T;
            }
            if (!pipeline_codec_stream_snapshot(pc, key, staging) ||
                !pipeline_codec_stream_copy_set(pc, staging, set)) {
                return false;
            }
        }
        s->perf.codec_ms += t_seed.ms();
    } else if (!pipeline_codec_stream_reset(pc, set)) {
        return false;
    }
]=])
    set(B [=[
    const int set = e->codec_M;
    double seed_ms = 0.0;
    const bool codec_admit_ok = e->codec_worker->call([&]() {
        if (s->ref_codes_ptr != NULL) {
            Timer t_seed;
            const uint64_t key = pipeline_codec_ref_key(s->ref_codes_ptr, K, s->ref_codes_T);
            if (!pipeline_codec_stream_restore(pc, key, set)) {
                const int staging = pt->max_batch;
                if (!pipeline_codec_stream_reset(pc, staging)) return false;
                std::vector<int32_t> chunk((size_t) (1 << (CODEC_STREAM_CLASSES - 1)) * (size_t) K);
                int t0 = 0;
                while (t0 < s->ref_codes_T) {
                    int T = 1 << (CODEC_STREAM_CLASSES - 1);
                    while (T > s->ref_codes_T - t0) T >>= 1;
                    for (int k = 0; k < K; ++k)
                        for (int t = 0; t < T; ++t)
                            chunk[(size_t) k * (size_t) T + (size_t) t] =
                                s->ref_codes_ptr[(size_t) k * (size_t) s->ref_codes_T + (size_t) (t0 + t)];
                    if (!pipeline_codec_decode_stream(pc, chunk.data(), T, NULL)) return false;
                    t0 += T;
                }
                if (!pipeline_codec_stream_snapshot(pc, key, staging) ||
                    !pipeline_codec_stream_copy_set(pc, staging, set)) return false;
            }
            seed_ms = t_seed.ms();
        } else if (!pipeline_codec_stream_reset(pc, set)) {
            return false;
        }
        return true;
    });
    if (!codec_admit_ok) return false;
    s->perf.codec_ms += seed_ms;
]=])
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "${A}" BRAT_CODEC_ADMIT_OWNER_OLD)
    if(BRAT_CODEC_ADMIT_OWNER_OLD EQUAL -1)
        message(FATAL_ERROR "BRAT async codec: stateful admission block changed.")
    endif()
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")

    set(A [=[
        s.ref_codes_store = pipeline_codec_encode(&pt->codec, params->ref_audio_24k, aligned_T, params->dump_dir);
        if (s.ref_codes_store.empty()) {
]=])
    set(B [=[
        const bool encode_ok = e->codec_worker->call([&]() {
            s.ref_codes_store = pipeline_codec_encode(&pt->codec, params->ref_audio_24k, aligned_T, params->dump_dir);
            return !s.ref_codes_store.empty();
        });
        if (!encode_ok) {
]=])
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "${A}" BRAT_CODEC_ENCODE_OLD)
    if(BRAT_CODEC_ENCODE_OLD EQUAL -1)
        message(FATAL_ERROR "BRAT async codec: reference encoder owner anchor changed.")
    endif()
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")

    set(A [=[
            Timer              t_codec;
            std::vector<float> audio =
                codec_chunked_decode(&pt->codec, codes_kt.data(), num_codebooks, T_dec, chunk_frames, left_ctx_frames);
            s.perf.codec_ms += t_codec.ms();
]=])
    set(B [=[
            std::vector<float> audio;
            const bool decode_ok = e->codec_worker->call([&]() {
                Timer t_codec;
                audio = codec_chunked_decode(&pt->codec, codes_kt.data(), num_codebooks, T_dec, chunk_frames, left_ctx_frames);
                s.perf.codec_ms += t_codec.ms();
                return !audio.empty();
            });
            if (!decode_ok) audio.clear();
]=])
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "${A}" BRAT_CODEC_BUFFERED_OLD)
    if(BRAT_CODEC_BUFFERED_OLD EQUAL -1)
        message(FATAL_ERROR "BRAT async codec: buffered decode owner anchor changed.")
    endif()
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")

    set(A [=[
            pipeline_codec_stream_copy_set(&pt->codec, tail, freed);
]=])
    set(B [=[
            const bool compact_ok = e->codec_worker->call([&]() {
                return pipeline_codec_stream_copy_set(&pt->codec, tail, freed);
            });
            if (!compact_ok) {
                qt_log(QT_LOG_ERROR, "[BRAT_CODEC_ASYNC_ERROR] lane compaction failed freed=%d tail=%d", freed, tail);
            }
]=])
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "${A}" BRAT_CODEC_COMPACT_OLD)
    if(BRAT_CODEC_COMPACT_OLD EQUAL -1)
        message(FATAL_ERROR "BRAT async codec: lane compaction owner anchor changed.")
    endif()
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")

    string(REPLACE "    // 2) Cancel poll and per slot c0 sampling: suppression, repetition"
                   "    (void) tts_engine_codec_collect(e, false);\n\n    // 2) Cancel poll and per slot c0 sampling: suppression, repetition"
                   BRAT_TTS_PIPELINE_SOURCE BRAT_TTS_PIPELINE_SOURCE)
    # Keep first-audio latency intact: the initial T=1 codec chunk is collected
    # immediately. Wider steady-state batches remain asynchronous and overlap Talker.
    set(A [=[
            } else if (e->codec_pending_n >= e->codec_target) {
                ok = tts_engine_codec_flush(e);
                if (ok && e->codec_target < (1 << (CODEC_STREAM_CLASSES - 1))) {
]=])
    set(B [=[
            } else if (e->codec_pending_n >= e->codec_target) {
                ok = tts_engine_codec_flush(e);
                if (ok && e->codec_target == 1) ok = tts_engine_codec_collect(e, true);
                if (ok && e->codec_target < (1 << (CODEC_STREAM_CLASSES - 1))) {
]=])
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")

    string(REPLACE "    // 6) Retirement: swap-remove keeps the active range consecutive."
                   "    bool brat_has_retiring_slot = false;\n    for (const TtsSlot & slot : e->slots) brat_has_retiring_slot = brat_has_retiring_slot || slot.finished;\n    if (brat_has_retiring_slot) (void) tts_engine_codec_collect(e, true);\n\n    // 6) Retirement: swap-remove keeps the active range consecutive."
                   BRAT_TTS_PIPELINE_SOURCE BRAT_TTS_PIPELINE_SOURCE)

    if(NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "BRAT_ASYNC_CODEC_STAGE_V1" OR
       NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "brat_bounded_serial_worker.h" OR
       NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "codec_worker = std::make_unique" OR
       NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "submit_future<BratCodecFlushResult>" OR
       NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "brat_has_retiring_slot" OR
       NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "codec_admit_ok" OR
       NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "encode_ok" OR
       NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "decode_ok" OR
       NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "compact_ok")
        message(FATAL_ERROR "BRAT async codec patch incomplete; refusing a partial scheduler integration.")
    endif()
    file(WRITE "${BRAT_TTS_PIPELINE_CPP}" "${BRAT_TTS_PIPELINE_SOURCE}")
endif()
