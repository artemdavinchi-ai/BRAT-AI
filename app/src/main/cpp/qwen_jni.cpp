#include <jni.h>
#include <android/log.h>

#include "qwen.h"
#include "shine.h"

#include <atomic>
#include <chrono>
#include <cstdint>
#include <string>
#include <algorithm>
#include <cstdlib>
#include <vector>
#include <mutex>
#include <cstdio>
#include <cmath>
#include <limits>
#include <thread>
#include <functional>

#if defined(__ANDROID__) && defined(__aarch64__)
#include <sys/auxv.h>
#ifndef HWCAP_ASIMDDP
#define HWCAP_ASIMDDP (1UL << 20)
#endif
#endif


static JavaVM * g_java_vm = nullptr;
static std::mutex g_qt_synthesis_mutex;
static std::mutex g_profiler_mutex;
static std::vector<std::string> g_profiler_lines;
static std::vector<std::string> g_backend_snapshot_lines;
static std::atomic<uint64_t> g_profiler_dropped{0};

static bool is_backend_snapshot_message(const char * message) {
    if (message == nullptr) return false;
    const std::string line(message);
    return line.find("[BRAT_BACKEND_DEVICE]") != std::string::npos ||
        line.find("[BRAT_BACKEND_SELECTED]") != std::string::npos ||
        line.find("[BRAT_BACKEND_SCHED]") != std::string::npos ||
        line.find("[BRAT_CPU_SCHEDULER]") != std::string::npos ||
        line.find("[BRAT_CODEC_ASYNC_") != std::string::npos ||
        line.find("[BRAT_CODEC_BACKEND_SPLIT]") != std::string::npos ||
        line.find("[BRAT_TALKER_PACKED_GATE_UP]") != std::string::npos;
}

static bool is_profiler_message(const char * message) {
    if (message == nullptr) return false;
    const std::string line(message);
    return line.find("[Perf]") != std::string::npos ||
        line.find("[PCM_JNI]") != std::string::npos ||
        line.find("PromptBuild") != std::string::npos ||
        line.find("Prefill") != std::string::npos ||
        line.find("TTFA") != std::string::npos ||
        line.find("TalkerDecode") != std::string::npos ||
        line.find("CodePredictor") != std::string::npos ||
        line.find("HostCompose") != std::string::npos ||
        line.find("CodecDecode") != std::string::npos ||
        line.find("CPU threads") != std::string::npos ||
        line.find("backend:") != std::string::npos ||
        line.find("kleidiai") != std::string::npos ||
        line.find("KleidiAI") != std::string::npos ||
        line.find("JNIChunkCallback") != std::string::npos ||
        line.find("[CodecPerf]") != std::string::npos ||
        line.find("[CodecStreamPerf]") != std::string::npos ||
        line.find("[BRAT_CODEC_PROFILE]") != std::string::npos ||
        line.find("[BRAT_CONV_PROFILE]") != std::string::npos ||
        line.find("[BRAT_GEMM_") != std::string::npos ||
        line.find("[BRAT_DAC_F32_OP]") != std::string::npos ||
        line.find("[BRAT_DAC_F32_SUMMARY]") != std::string::npos ||
        line.find("[BRAT_DAC_WEIGHT]") != std::string::npos ||
        line.find("[BRAT_DAC_Q8_SHAPE]") != std::string::npos ||
        line.find("[BRAT_DAC_Q8_DECISION]") != std::string::npos ||
        line.find("[BRAT_DAC_Q8_LOAD]") != std::string::npos ||
        line.find("[BRAT_DAC_Q8_LOAD_SUMMARY]") != std::string::npos ||
        line.find("[BRAT_DAC_Q8_CONV]") != std::string::npos ||
        line.find("[BRAT_CONV_GATE]") != std::string::npos ||
        line.find("[BRAT_CONV_GATE_SUMMARY]") != std::string::npos ||
        line.find("[BRAT_KLEIDIAI_HIT]") != std::string::npos ||
        line.find("[BRAT_BACKEND_") != std::string::npos ||
        line.find("[BRAT_CODEC_BACKEND_SPLIT]") != std::string::npos ||
        line.find("[BRAT_STATEFUL_DECODER_HIT]") != std::string::npos ||
        line.find("[BRAT_SNAKE_NEON_HIT]") != std::string::npos ||
        line.find("[BRAT_Q8_0_SDOT_") != std::string::npos ||
        line.find("[BRAT_CPU_CAPS]") != std::string::npos ||
        line.find("[BRAT_Q8_0_SDOT_HIT]") != std::string::npos ||
        line.find("[BRAT_CPU_SCHEDULER]") != std::string::npos ||
        line.find("[BRAT_GGML_WORKER_CPU]") != std::string::npos;
}

struct BratQwenHandle {
    qt_context * context = nullptr;
    std::atomic<bool> cancelled{false};
    std::atomic<bool> timedOut{false};
    std::atomic<int64_t> deadlineNs{0};
};

static void throw_java(JNIEnv * env, const char * message) {
    jclass exception_class = env->FindClass("java/lang/IllegalStateException");
    if (exception_class != nullptr) {
        env->ThrowNew(exception_class, message != nullptr ? message : "Qwen native error");
    }
}

static void throw_timeout(JNIEnv * env, jlong max_duration_ms) {
    jclass exception_class = env->FindClass("java/util/concurrent/TimeoutException");
    if (exception_class != nullptr) {
        const std::string message = "Qwen diagnostic synthesis exceeded " +
            std::to_string(static_cast<long long>(max_duration_ms)) + " ms";
        env->ThrowNew(exception_class, message.c_str());
    }
}

static std::string from_java(JNIEnv * env, jstring value, const char * field_name) {
    if (value == nullptr) {
        throw_java(env, field_name);
        return {};
    }
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) {
        throw_java(env, "Unable to access Java string");
        return {};
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

static BratQwenHandle * get_handle(JNIEnv * env, jlong value) {
    auto * handle = reinterpret_cast<BratQwenHandle *>(static_cast<intptr_t>(value));
    if (handle == nullptr || handle->context == nullptr) {
        throw_java(env, "Qwen native handle is not initialized");
        return nullptr;
    }
    return handle;
}

static int64_t monotonic_time_ns() {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::steady_clock::now().time_since_epoch()
    ).count();
}

static bool cancellation_requested(void * user_data) {
    auto * handle = static_cast<BratQwenHandle *>(user_data);
    if (handle == nullptr || handle->cancelled.load(std::memory_order_relaxed)) return true;
    const int64_t deadline = handle->deadlineNs.load(std::memory_order_relaxed);
    if (deadline > 0 && monotonic_time_ns() >= deadline) {
        handle->timedOut.store(true, std::memory_order_relaxed);
        return true;
    }
    return false;
}


struct BratQwenStreamCallback {
    JavaVM * vm = nullptr;
    jobject receiver = nullptr;
    jmethodID method = nullptr;
    std::atomic<int64_t> sampleCount{0};
    std::atomic<int64_t> chunkCount{0};
    std::atomic<int64_t> firstChunkNs{0};
    int64_t startedNs = 0;
};

// Qwen invokes PCM callbacks on its persistent native worker thread. Keep that
// thread attached across callbacks instead of attaching/detaching for every
// audio chunk. The thread-local destructor detaches only when the worker exits.
struct BratJniThreadAttachment {
    JavaVM * vm = nullptr;
    bool attached_by_us = false;

    ~BratJniThreadAttachment() {
        if (attached_by_us && vm != nullptr) {
            vm->DetachCurrentThread();
        }
    }
};

static thread_local BratJniThreadAttachment g_jni_thread_attachment;

static void qwen_android_log(enum qt_log_level level, const char * message, void *) {
    if (message == nullptr) return;
    int priority = ANDROID_LOG_INFO;
    if (level == QT_LOG_ERROR) priority = ANDROID_LOG_ERROR;
    else if (level == QT_LOG_WARN) priority = ANDROID_LOG_WARN;
    else if (level == QT_LOG_DEBUG) priority = ANDROID_LOG_DEBUG;
    __android_log_write(priority, "BRAT-QWEN", message);
    if (is_profiler_message(message)) {
        std::lock_guard<std::mutex> guard(g_profiler_mutex);
        if (g_profiler_lines.size() < 65536) g_profiler_lines.emplace_back(message);
        else g_profiler_dropped.fetch_add(1, std::memory_order_relaxed);
        if (is_backend_snapshot_message(message) && g_backend_snapshot_lines.size() < 4096) {
            g_backend_snapshot_lines.emplace_back(message);
        }
    }
}

static bool qwen_stream_chunk(const float * samples, int n_samples, void * user_data) {
    auto * callback = static_cast<BratQwenStreamCallback *>(user_data);
    if (callback == nullptr || samples == nullptr || n_samples <= 0 ||
        callback->vm == nullptr || callback->receiver == nullptr || callback->method == nullptr) {
        return false;
    }

    const int64_t callback_entry_ns = monotonic_time_ns();
    JNIEnv * env = nullptr;
    bool attached_now = false;
    const jint state = callback->vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
    if (state == JNI_EDETACHED) {
        if (callback->vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return false;
        g_jni_thread_attachment.vm = callback->vm;
        g_jni_thread_attachment.attached_by_us = true;
        attached_now = true;
    } else if (state != JNI_OK || env == nullptr) {
        return false;
    }

    int64_t expected_first = 0;
    const int64_t callback_started_ns = monotonic_time_ns();
    callback->firstChunkNs.compare_exchange_strong(expected_first, callback_started_ns, std::memory_order_relaxed);
    if (attached_now) {
        __android_log_write(ANDROID_LOG_INFO, "BRAT-QWEN", "[JNI] Qwen worker attached once; retained for worker lifetime");
    }

    // PCM inspection is intentionally performed by the independent Kotlin
    // PCM Producer after the bounded handoff. Keep this native callback limited
    // to ownership transfer and JNI delivery so inference does not scan/log PCM.
    bool accepted = false;
    jfloatArray chunk = env->NewFloatArray(static_cast<jsize>(n_samples));
    if (chunk != nullptr) {
        env->SetFloatArrayRegion(chunk, 0, static_cast<jsize>(n_samples), samples);
        if (!env->ExceptionCheck()) {
            accepted = env->CallBooleanMethod(callback->receiver, callback->method, chunk) == JNI_TRUE;
        }
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            accepted = false;
        }
        env->DeleteLocalRef(chunk);
    }
    const int64_t callback_elapsed_us = (monotonic_time_ns() - callback_entry_ns) / 1000;
    char perf_line[160];
    std::snprintf(perf_line, sizeof(perf_line),
                  "[Perf] JNIChunkCallback %.1f us (%d samples, accepted=%s)",
                  static_cast<double>(callback_elapsed_us), n_samples, accepted ? "true" : "false");
    qwen_android_log(QT_LOG_INFO, perf_line, nullptr);

    if (accepted) {
        callback->sampleCount.fetch_add(n_samples, std::memory_order_relaxed);
        callback->chunkCount.fetch_add(1, std::memory_order_relaxed);
    }
    return accepted;
}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM * vm, void *) {
    g_java_vm = vm;
    return JNI_VERSION_1_6;
}

static jobjectArray string_array(JNIEnv * env, const std::vector<std::string> & values) {
    jclass string_class = env->FindClass("java/lang/String");
    if (string_class == nullptr) return nullptr;

    jobjectArray result = env->NewObjectArray(static_cast<jsize>(values.size()), string_class, nullptr);
    if (result == nullptr) return nullptr;

    for (jsize i = 0; i < static_cast<jsize>(values.size()); ++i) {
        jstring value = env->NewStringUTF(values[static_cast<size_t>(i)].c_str());
        if (value == nullptr) return nullptr;
        env->SetObjectArrayElement(result, i, value);
        env->DeleteLocalRef(value);
    }
    return result;
}

extern "C" {

JNIEXPORT void JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeClearProfilerLogs(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> guard(g_profiler_mutex);
    // Keep the device/backend snapshot emitted during nativeInitialize().
    // Synthesis clears only per-run execution events, not initialization facts.
    g_profiler_lines = g_backend_snapshot_lines;
    g_profiler_dropped.store(0, std::memory_order_relaxed);
}

JNIEXPORT jobjectArray JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeDrainProfilerLogs(JNIEnv * env, jobject) {
    std::vector<std::string> lines;
    {
        std::lock_guard<std::mutex> guard(g_profiler_mutex);
        lines.swap(g_profiler_lines);
    }
    const uint64_t dropped = g_profiler_dropped.exchange(0, std::memory_order_relaxed);
    if (dropped > 0) lines.emplace_back("[BRAT_PROFILER_DROPPED] count=" + std::to_string(dropped));
    return string_array(env, lines);
}

JNIEXPORT jlong JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeInitialize(
    JNIEnv * env, jobject, jstring talker_path, jstring codec_path, jint cpu_threads
) {
    const std::string talker = from_java(env, talker_path, "Qwen talker model path is missing");
    if (env->ExceptionCheck()) return 0;
    const std::string codec = from_java(env, codec_path, "Qwen tokenizer model path is missing");
    if (env->ExceptionCheck()) return 0;

    qt_log_set(qwen_android_log, nullptr);

    if (cpu_threads < 0 || cpu_threads > 8) {
        throw_java(env, "Qwen CPU thread override must be 0 (auto) or 1..8");
        return 0;
    }
    if (cpu_threads == 0) {
        unsetenv("BRAT_QWEN_CPU_THREADS");
    } else {
        const std::string thread_value = std::to_string(cpu_threads);
        setenv("BRAT_QWEN_CPU_THREADS", thread_value.c_str(), 1);
    }

    qt_init_params params;
    qt_init_default_params(&params);
    params.talker_path = talker.c_str();
    params.codec_path = codec.c_str();
    params.device = "CPU";
    params.use_fa = false;
    params.max_batch = 1;

    auto * handle = new (std::nothrow) BratQwenHandle();
    if (handle == nullptr) {
        throw_java(env, "Not enough memory to allocate Qwen runtime handle");
        return 0;
    }

    handle->context = qt_init(&params);
    if (handle->context == nullptr) {
        const char * error = qt_last_error();
        throw_java(env, error != nullptr && error[0] != '\0'
            ? error
            : "Qwen model initialization failed");
        delete handle;
        return 0;
    }

    return static_cast<jlong>(reinterpret_cast<intptr_t>(handle));
}

JNIEXPORT jstring JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeModelType(
    JNIEnv * env, jobject, jlong handle_value
) {
    auto * handle = get_handle(env, handle_value);
    if (handle == nullptr) return nullptr;
    const char * model_type = qt_model_type(handle->context);
    if (model_type == nullptr) {
        throw_java(env, "Qwen runtime did not report its model type");
        return nullptr;
    }
    return env->NewStringUTF(model_type);
}

JNIEXPORT jobjectArray JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeLanguages(
    JNIEnv * env, jobject, jlong handle_value
) {
    auto * handle = get_handle(env, handle_value);
    if (handle == nullptr) return nullptr;

    std::vector<std::string> values;
    const int count = qt_n_languages(handle->context);
    values.reserve(static_cast<size_t>(count));
    for (int i = 0; i < count; ++i) {
        const char * name = qt_language_name(handle->context, i);
        if (name != nullptr) values.emplace_back(name);
    }
    return string_array(env, values);
}

JNIEXPORT jobjectArray JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeSpeakers(
    JNIEnv * env, jobject, jlong handle_value
) {
    auto * handle = get_handle(env, handle_value);
    if (handle == nullptr) return nullptr;

    std::vector<std::string> values;
    const int count = qt_n_speakers(handle->context);
    values.reserve(static_cast<size_t>(count));
    for (int i = 0; i < count; ++i) {
        const char * name = qt_speaker_name(handle->context, i);
        if (name != nullptr) values.emplace_back(name);
    }
    return string_array(env, values);
}

JNIEXPORT jfloatArray JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeSynthesize(
    JNIEnv * env,
    jobject,
    jlong handle_value,
    jstring text_value,
    jstring language_value,
    jstring speaker_value,
    jstring instruction_value,
    jlong seed,
    jfloat temperature,
    jint top_k,
    jfloat top_p,
    jfloat repetition_penalty,
    jfloat subtalker_temperature,
    jint subtalker_top_k,
    jfloat subtalker_top_p,
    jint max_new_tokens,
    jlong max_duration_ms
) {
    auto * handle = get_handle(env, handle_value);
    if (handle == nullptr) return nullptr;

    const std::string text = from_java(env, text_value, "Qwen synthesis text is missing");
    if (env->ExceptionCheck()) return nullptr;
    const std::string language = from_java(env, language_value, "Qwen language is missing");
    if (env->ExceptionCheck()) return nullptr;
    const std::string speaker = from_java(env, speaker_value, "Qwen speaker is missing");
    if (env->ExceptionCheck()) return nullptr;

    std::string instruction;
    if (instruction_value != nullptr) {
        instruction = from_java(env, instruction_value, "Unable to read Qwen style instruction");
        if (env->ExceptionCheck()) return nullptr;
    }

    if (max_duration_ms < 0) {
        throw_java(env, "Qwen max duration must be zero (disabled) or positive");
        return nullptr;
    }
    handle->cancelled.store(false, std::memory_order_relaxed);
    handle->timedOut.store(false, std::memory_order_relaxed);
    const int64_t deadline_ns = max_duration_ms > 0
        ? monotonic_time_ns() + static_cast<int64_t>(max_duration_ms) * 1'000'000LL
        : 0;
    handle->deadlineNs.store(deadline_ns, std::memory_order_relaxed);

    qt_tts_params params;
    qt_tts_default_params(&params);
    params.text = text.c_str();
    params.lang = language.c_str();
    params.speaker = speaker.c_str();
    params.instruct = instruction.empty() ? nullptr : instruction.c_str();
    params.seed = static_cast<int64_t>(seed);
    params.temperature = temperature;
    params.top_k = top_k;
    params.top_p = top_p;
    params.repetition_penalty = repetition_penalty;
    params.subtalker_temperature = subtalker_temperature;
    params.subtalker_top_k = subtalker_top_k;
    params.subtalker_top_p = subtalker_top_p;
    params.max_new_tokens = max_new_tokens;
    params.cancel = cancellation_requested;
    params.cancel_user_data = handle;

    // Diagnostic calls opt into profiling; GGML owns CPU-kernel selection.
    if (max_duration_ms > 0) {
        setenv("BRAT_QWEN_CODEC_PROFILE", "1", 1);
    } else {
        unsetenv("BRAT_QWEN_CODEC_PROFILE");
    }

    qt_audio audio = {};
    std::unique_lock<std::mutex> synthesis_guard(g_qt_synthesis_mutex);
#if defined(__ANDROID__) && defined(__aarch64__)
    const bool arm_dotprod_available = (getauxval(AT_HWCAP) & HWCAP_ASIMDDP) != 0;
    qwen_android_log(QT_LOG_INFO,
        arm_dotprod_available ? "[BRAT_CPU_CAPS] arm_dotprod=1" : "[BRAT_CPU_CAPS] arm_dotprod=0", nullptr);
#endif
    const enum qt_status status = qt_synthesize(handle->context, &params, &audio);
    synthesis_guard.unlock();
    unsetenv("BRAT_QWEN_CODEC_PROFILE");
    const bool timed_out = handle->timedOut.load(std::memory_order_relaxed);
    handle->deadlineNs.store(0, std::memory_order_relaxed);
    if (timed_out) {
        qt_audio_free(&audio);
        throw_timeout(env, max_duration_ms);
        return nullptr;
    }
    if (status != QT_STATUS_OK) {
        const char * error = qt_last_error();
        const std::string message = error != nullptr && error[0] != '\0'
            ? error
            : "Qwen synthesis failed with status " + std::to_string(static_cast<int>(status));
        qt_audio_free(&audio);
        throw_java(env, message.c_str());
        return nullptr;
    }

    if (audio.samples == nullptr || audio.n_samples <= 0 ||
        audio.sample_rate != 24000 || audio.channels != 1) {
        qt_audio_free(&audio);
        throw_java(env, "Qwen returned an invalid audio format; expected mono Float32 at 24 kHz");
        return nullptr;
    }

    jfloatArray result = env->NewFloatArray(static_cast<jsize>(audio.n_samples));
    if (result != nullptr) {
        env->SetFloatArrayRegion(result, 0, static_cast<jsize>(audio.n_samples), audio.samples);
    }
    qt_audio_free(&audio);
    return result;
}



JNIEXPORT jboolean JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeEncodeMp3(
    JNIEnv * env,
    jobject,
    jfloatArray samples_value,
    jstring output_path_value,
    jint bitrate_kbps
) {
    if (samples_value == nullptr || output_path_value == nullptr) {
        throw_java(env, "MP3 encoder requires PCM samples and an output path");
        return JNI_FALSE;
    }
    const std::string output_path = from_java(env, output_path_value, "MP3 output path is missing");
    if (env->ExceptionCheck()) return JNI_FALSE;
    const jsize total_samples = env->GetArrayLength(samples_value);
    if (total_samples <= 0) {
        throw_java(env, "MP3 encoder received empty PCM audio");
        return JNI_FALSE;
    }
    constexpr int sample_rate = 24000;
    if (shine_check_config(sample_rate, bitrate_kbps) < 0) {
        throw_java(env, "Unsupported MP3 bitrate for 24 kHz Qwen audio");
        return JNI_FALSE;
    }

    shine_config_t config = {};
    shine_set_config_mpeg_defaults(&config.mpeg);
    config.wave.channels = 1;
    config.wave.samplerate = sample_rate;
    config.mpeg.mode = SHINE_MONO;
    config.mpeg.bitrate = bitrate_kbps;
    config.mpeg.quality = SHINE_QUALITY_MAX;

    shine_t encoder = shine_initialise(&config);
    if (encoder == nullptr) {
        throw_java(env, "Unable to initialize the on-device MP3 encoder");
        return JNI_FALSE;
    }
    FILE * output = std::fopen(output_path.c_str(), "wb");
    if (output == nullptr) {
        shine_close(encoder);
        throw_java(env, "Unable to create the MP3 output file");
        return JNI_FALSE;
    }

    bool success = true;
    const int samples_per_pass = shine_samples_per_pass(encoder);
    std::vector<jfloat> float_samples(static_cast<size_t>(samples_per_pass), 0.0f);
    std::vector<int16_t> pcm_samples(static_cast<size_t>(samples_per_pass), 0);
    for (jsize offset = 0; offset < total_samples; offset += samples_per_pass) {
        std::fill(float_samples.begin(), float_samples.end(), 0.0f);
        std::fill(pcm_samples.begin(), pcm_samples.end(), 0);
        const jsize count = std::min<jsize>(
            static_cast<jsize>(samples_per_pass), total_samples - offset);
        env->GetFloatArrayRegion(samples_value, offset, count, float_samples.data());
        if (env->ExceptionCheck()) {
            success = false;
            break;
        }
        for (int i = 0; i < count; ++i) {
            const float value = std::clamp(float_samples[static_cast<size_t>(i)], -1.0f, 1.0f);
            const float scale = value < 0.0f ? 32768.0f : 32767.0f;
            const int converted = static_cast<int>(std::lrint(value * scale));
            pcm_samples[static_cast<size_t>(i)] = static_cast<int16_t>(
                std::clamp(converted, -32768, 32767));
        }
        int written = 0;
        unsigned char * encoded = shine_encode_buffer_interleaved(
            encoder, pcm_samples.data(), &written);
        if (written < 0 || (written > 0 &&
            std::fwrite(encoded, 1, static_cast<size_t>(written), output) !=
                static_cast<size_t>(written))) {
            success = false;
            break;
        }
    }

    if (success) {
        int written = 0;
        unsigned char * tail = shine_flush(encoder, &written);
        if (written < 0 || (written > 0 &&
            std::fwrite(tail, 1, static_cast<size_t>(written), output) !=
                static_cast<size_t>(written))) {
            success = false;
        }
    }

    shine_close(encoder);
    if (std::fclose(output) != 0) success = false;
    if (!success) {
        std::remove(output_path.c_str());
        if (!env->ExceptionCheck()) throw_java(env, "MP3 encoding or file writing failed");
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

JNIEXPORT jlongArray JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeSynthesizeStreaming(
    JNIEnv * env,
    jobject,
    jlong handle_value,
    jstring text_value,
    jstring language_value,
    jstring speaker_value,
    jstring instruction_value,
    jlong seed,
    jfloat temperature,
    jint top_k,
    jfloat top_p,
    jfloat repetition_penalty,
    jfloat subtalker_temperature,
    jint subtalker_top_k,
    jfloat subtalker_top_p,
    jint max_new_tokens,
    jlong max_duration_ms,
    jobject callback_receiver
) {
    auto * handle = get_handle(env, handle_value);
    if (handle == nullptr) return nullptr;

    const std::string text = from_java(env, text_value, "Qwen synthesis text is missing");
    if (env->ExceptionCheck()) return nullptr;
    const std::string language = from_java(env, language_value, "Qwen language is missing");
    if (env->ExceptionCheck()) return nullptr;
    const std::string speaker = from_java(env, speaker_value, "Qwen speaker is missing");
    if (env->ExceptionCheck()) return nullptr;

    std::string instruction;
    if (instruction_value != nullptr) {
        instruction = from_java(env, instruction_value, "Unable to read Qwen style instruction");
        if (env->ExceptionCheck()) return nullptr;
    }
    if (max_duration_ms < 0 || callback_receiver == nullptr || g_java_vm == nullptr) {
        throw_java(env, "Invalid Qwen streaming callback or duration");
        return nullptr;
    }

    jclass receiver_class = env->GetObjectClass(callback_receiver);
    if (receiver_class == nullptr) return nullptr;
    jmethodID receiver_method = env->GetMethodID(receiver_class, "onPcmChunk", "([F)Z");
    env->DeleteLocalRef(receiver_class);
    if (receiver_method == nullptr) return nullptr;

    jobject global_receiver = env->NewGlobalRef(callback_receiver);
    if (global_receiver == nullptr) return nullptr;

    handle->cancelled.store(false, std::memory_order_relaxed);
    handle->timedOut.store(false, std::memory_order_relaxed);
    const int64_t started_ns = monotonic_time_ns();
    const int64_t deadline_ns = max_duration_ms > 0
        ? started_ns + static_cast<int64_t>(max_duration_ms) * 1'000'000LL
        : 0;
    handle->deadlineNs.store(deadline_ns, std::memory_order_relaxed);

    BratQwenStreamCallback stream_callback;
    stream_callback.vm = g_java_vm;
    stream_callback.receiver = global_receiver;
    stream_callback.method = receiver_method;
    stream_callback.startedNs = started_ns;

    qt_tts_params params;
    qt_tts_default_params(&params);
    params.text = text.c_str();
    params.lang = language.c_str();
    params.speaker = speaker.c_str();
    params.instruct = instruction.empty() ? nullptr : instruction.c_str();
    params.seed = static_cast<int64_t>(seed);
    params.temperature = temperature;
    params.top_k = top_k;
    params.top_p = top_p;
    params.repetition_penalty = repetition_penalty;
    params.subtalker_temperature = subtalker_temperature;
    params.subtalker_top_k = subtalker_top_k;
    params.subtalker_top_p = subtalker_top_p;
    params.max_new_tokens = max_new_tokens;
    params.cancel = cancellation_requested;
    params.cancel_user_data = handle;
    params.on_chunk = qwen_stream_chunk;
    params.on_chunk_user_data = &stream_callback;

    if (max_duration_ms > 0) setenv("BRAT_QWEN_CODEC_PROFILE", "1", 1);
    else unsetenv("BRAT_QWEN_CODEC_PROFILE");

    qt_audio audio = {};
    std::unique_lock<std::mutex> synthesis_guard(g_qt_synthesis_mutex);
#if defined(__ANDROID__) && defined(__aarch64__)
    const bool arm_dotprod_available = (getauxval(AT_HWCAP) & HWCAP_ASIMDDP) != 0;
    qwen_android_log(QT_LOG_INFO,
        arm_dotprod_available ? "[BRAT_CPU_CAPS] arm_dotprod=1" : "[BRAT_CPU_CAPS] arm_dotprod=0", nullptr);
#endif
    const enum qt_status status = qt_synthesize(handle->context, &params, &audio);
    synthesis_guard.unlock();
    unsetenv("BRAT_QWEN_CODEC_PROFILE");
    const int64_t finished_ns = monotonic_time_ns();
    const bool timed_out = handle->timedOut.load(std::memory_order_relaxed);
    const bool cancelled = handle->cancelled.load(std::memory_order_relaxed);
    handle->deadlineNs.store(0, std::memory_order_relaxed);
    env->DeleteGlobalRef(global_receiver);
    qt_audio_free(&audio);

    if (timed_out) {
        throw_timeout(env, max_duration_ms);
        return nullptr;
    }
    if (status != QT_STATUS_OK) {
        const char * error = qt_last_error();
        const std::string message = error != nullptr && error[0] != '\0'
            ? error
            : "Qwen streaming synthesis failed with status " + std::to_string(static_cast<int>(status));
        if (cancelled || status == QT_STATUS_CANCELLED) {
            jclass exception_class = env->FindClass("java/util/concurrent/CancellationException");
            if (exception_class != nullptr) env->ThrowNew(exception_class, "Qwen streaming synthesis cancelled");
        } else {
            throw_java(env, message.c_str());
        }
        return nullptr;
    }
    if (stream_callback.sampleCount.load(std::memory_order_relaxed) <= 0 ||
        stream_callback.chunkCount.load(std::memory_order_relaxed) <= 0) {
        throw_java(env, "Qwen streaming synthesis returned no PCM chunks");
        return nullptr;
    }

    const int64_t first_ns = stream_callback.firstChunkNs.load(std::memory_order_relaxed);
    const jlong values[4] = {
        static_cast<jlong>(stream_callback.sampleCount.load(std::memory_order_relaxed)),
        static_cast<jlong>(stream_callback.chunkCount.load(std::memory_order_relaxed)),
        first_ns > 0 ? static_cast<jlong>((first_ns - started_ns) / 1'000'000LL) : 0,
        static_cast<jlong>((finished_ns - started_ns) / 1'000'000LL)
    };
    jlongArray result = env->NewLongArray(4);
    if (result != nullptr) env->SetLongArrayRegion(result, 0, 4, values);
    return result;
}

JNIEXPORT void JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeCancel(
    JNIEnv * env, jobject, jlong handle_value
) {
    auto * handle = get_handle(env, handle_value);
    if (handle != nullptr) handle->cancelled.store(true, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeRelease(
    JNIEnv * env, jobject, jlong handle_value
) {
    auto * handle = reinterpret_cast<BratQwenHandle *>(static_cast<intptr_t>(handle_value));
    if (handle == nullptr) return;
    if (handle->context != nullptr) {
        qt_free(handle->context);
        handle->context = nullptr;
    }
    delete handle;
}

} // extern "C"
