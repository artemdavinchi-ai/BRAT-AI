#include <jni.h>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <memory>
#include <string>
#include <unordered_map>
#include <vector>
#include <thread>
#include <ctime>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
extern "C" {
#include "qwen_tts.h"
#include "qwen_tts_thread.h"
#include "qwen_tts_kleidi.h"
void qwen_set_threads(int n);
int qwen_get_threads(void);
int qwen_blas_own_effective(void);
int qwen_blas_threads_now(void);
int qwen_sd_int8_enabled(void);
int qwen_sd_bf16_preup_active(void);
const char* qwen_sd_decoder_mode(void);
}

namespace {
JavaVM* g_vm = nullptr;
std::mutex g_engine_mutex;
std::mutex g_log_mutex;
std::mutex g_capture_mutex;
struct Engine;
std::unordered_map<jlong, std::shared_ptr<Engine>> g_engines;
bool g_engine_releasing = false;
jlong g_next_handle = 1;
std::vector<std::string> g_logs;
size_t g_log_bytes = 0;
uint64_t g_log_dropped = 0;
constexpr size_t kMaxLogBytes = 4 * 1024 * 1024;
constexpr size_t kMaxLogLines = 65536;

struct Engine {
    qwen_tts_ctx_t* ctx = nullptr;
    std::mutex request_mutex;
    std::atomic<uint64_t> cancel_epoch{0};
    int threads = 1;
};

bool required_file(const std::string& root, const char* relative) {
    std::string path = root + "/" + relative;
    struct stat st {};
    return stat(path.c_str(), &st) == 0 && S_ISREG(st.st_mode) && st.st_size > 0;
}

void append_log_line(std::string line) {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    if (g_logs.size() >= kMaxLogLines || g_log_bytes + line.size() > kMaxLogBytes) {
        ++g_log_dropped;
        return;
    }
    g_log_bytes += line.size();
    g_logs.emplace_back(std::move(line));
}

class StderrCapture {
public:
    StderrCapture() : capture_lock_(g_capture_mutex) {
        fflush(stderr);
        if (pipe(pipe_) != 0) return;
        saved_ = dup(STDERR_FILENO);
        if (saved_ < 0 || dup2(pipe_[1], STDERR_FILENO) < 0) {
            if (saved_ >= 0) close(saved_);
            close(pipe_[0]); close(pipe_[1]);
            saved_ = -1; pipe_[0] = pipe_[1] = -1;
            return;
        }
        close(pipe_[1]); pipe_[1] = -1;
        reader_ = std::thread([this] {
            char buf[4096];
            std::string pending;
            ssize_t n;
            while ((n = read(pipe_[0], buf, sizeof(buf))) > 0) {
                for (ssize_t i = 0; i < n; ++i) {
                    if (buf[i] == '\n') {
                        append_log_line(std::move(pending));
                        pending.clear();
                    } else if (pending.size() < 16384) pending.push_back(buf[i]);
                    else { ++dropped_local_; pending.clear(); }
                }
            }
            if (!pending.empty()) append_log_line(std::move(pending));
        });
        active_ = true;
    }
    ~StderrCapture() { stop(); }
    void stop() {
        if (!active_) return;
        fflush(stderr);
        dup2(saved_, STDERR_FILENO);
        close(saved_); saved_ = -1;
        if (reader_.joinable()) reader_.join();
        if (pipe_[0] >= 0) close(pipe_[0]);
        pipe_[0] = -1;
        active_ = false;
        if (dropped_local_) {
            std::lock_guard<std::mutex> lock(g_log_mutex);
            g_log_dropped += dropped_local_;
        }
    }
private:
    int pipe_[2]{-1,-1};
    int saved_ = -1;
    bool active_ = false;
    uint64_t dropped_local_ = 0;
    std::thread reader_;
    std::unique_lock<std::mutex> capture_lock_;
};

std::shared_ptr<Engine> get_engine(jlong handle) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    auto it = g_engines.find(handle);
    return it == g_engines.end() ? std::shared_ptr<Engine>{} : it->second;
}

struct CallbackState {
    jobject callback = nullptr;
    jmethodID method = nullptr;
    std::atomic<jlong> samples{0};
    std::atomic<jlong> chunks{0};
    std::atomic<jlong> first_ms{-1};
    int64_t started_ns = 0;
    Engine* engine = nullptr;
    uint64_t cancel_epoch = 0;
    jlong max_duration_ms = 0;
    std::atomic<bool> timed_out{false};
    std::atomic<bool> cancelled{false};
    std::atomic<bool> callback_rejected{false};
    std::atomic<bool> callback_exception{false};
};

int64_t monotonic_ns() {
    timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return int64_t(ts.tv_sec) * 1000000000LL + ts.tv_nsec;
}

int pure_cancel_callback(void* opaque) {
    auto* s = static_cast<CallbackState*>(opaque);
    if (!s || !s->engine) return 1;
    if (s->engine->cancel_epoch.load() != s->cancel_epoch) {
        s->cancelled.store(true);
        return 1;
    }
    if (s->max_duration_ms > 0 &&
        (monotonic_ns() - s->started_ns) / 1000000LL >= s->max_duration_ms) {
        s->timed_out.store(true);
        return 1;
    }
    return 0;
}

int pcm_callback(const float* pcm, int count, void* opaque) {
    auto* s = static_cast<CallbackState*>(opaque);
    if (!s) return 1;
    if (!pcm || count <= 0) {
        s->callback_exception.store(true);
        return 1;
    }
    if (!s->engine || s->engine->cancel_epoch.load() != s->cancel_epoch) {
        s->cancelled.store(true);
        return 1;
    }
    JNIEnv* env = nullptr;
    bool attached = false;
    if (!g_vm || g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (!g_vm || g_vm->AttachCurrentThread(&env, nullptr) != JNI_OK) {
            s->callback_exception.store(true);
            return 1;
        }
        attached = true;
    }
    jfloatArray chunk = env->NewFloatArray(count);
    if (!chunk) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        s->callback_exception.store(true);
        if (attached) g_vm->DetachCurrentThread();
        return 1;
    }
    env->SetFloatArrayRegion(chunk, 0, count, pcm);
    jboolean accepted = JNI_FALSE;
    if (!env->ExceptionCheck()) accepted = env->CallBooleanMethod(s->callback, s->method, chunk);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        s->callback_exception.store(true);
        accepted = JNI_FALSE;
    }
    env->DeleteLocalRef(chunk);
    if (attached) g_vm->DetachCurrentThread();
    if (s->engine->cancel_epoch.load() != s->cancel_epoch) {
        s->cancelled.store(true);
        return 1;
    }
    if (accepted != JNI_TRUE) {
        s->callback_rejected.store(true);
        return 1;
    }
    if (s->chunks.fetch_add(1) == 0) {
        s->first_ms.store((monotonic_ns() - s->started_ns) / 1000000LL);
    }
    s->samples.fetch_add(count);
    return 0;
}

jstring to_jstring(JNIEnv* env, const char* value) {
    return env->NewStringUTF(value ? value : "");
}
}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    g_vm = vm;
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_bratai_assistant_PureQwenNativeBridge_nativeInitialize(
    JNIEnv* env, jobject, jstring model_dir, jint threads, jint use_int8, jint use_int4) {
    if (!model_dir || threads < 1 || threads > 8 || (use_int8 && use_int4)) return 0;
    const char* chars = env->GetStringUTFChars(model_dir, nullptr);
    if (!chars) return 0;
    std::string root(chars);
    env->ReleaseStringUTFChars(model_dir, chars);
    const char* files[] = {"config.json","generation_config.json","tokenizer_config.json",
        "preprocessor_config.json","model.safetensors","vocab.json","merges.txt",
        "speech_tokenizer/config.json","speech_tokenizer/configuration.json",
        "speech_tokenizer/model.safetensors","speech_tokenizer/preprocessor_config.json"};
    for (const char* f : files) if (!required_file(root, f)) return 0;
    if (root.size() >= sizeof(((qwen_tts_ctx_t*)nullptr)->model_dir)) return 0;

    std::lock_guard<std::mutex> serial(g_engine_mutex);
    if (g_engine_releasing || !g_engines.empty()) return 0;
    StderrCapture capture;
    // The A725 DotProd decoder path is opt-in upstream; enable it for this
    // device experiment and emit phase/scratch measurements for the same run.
    setenv("QWEN_SD_INT8", "1", 1);
    setenv("QWEN_SD_PHASE", "1", 1);
    setenv("QWEN_SD_SCRATCH_STATS", "1", 1);
    qwen_set_threads(threads);
    qwen_tts_ctx_t* ctx = qwen_tts_load_ex(root.c_str(), 0, use_int8 ? 1 : 0, use_int4 ? 1 : 0);
    if (!ctx || ctx->is_base_model || ctx->voice_design || ctx->config.num_layers != 28) {
        if (ctx) qwen_tts_unload(ctx);
        qwen_threadpool_stop();
        return 0;
    }
    int q4_count = 0, i8_count = 0, bf16_count = 0;
    size_t q4_bytes = 0, i8_bytes = 0, bf16_bytes = 0;
    qwen_kleidi_stats_by_kind(&q4_count, &q4_bytes, &i8_count, &i8_bytes, &bf16_count, &bf16_bytes);
    fprintf(stderr,
        "[BRAT_PURE] effective_config threads=%d a725_kernels_compiled=%d "
        "kleidi_supported=%d kleidi_enabled=%d kleidi_bf16_enabled=%d "
        "decoder_mode=%s decoder_int8=%d decoder_bf16_preup=%d "
        "blas_engine_owned=%d openblas_threads=%d\n",
        qwen_get_threads(), BRAT_PURE_A725_KERNELS,
        qwen_kleidi_supported(), qwen_kleidi_enabled(), qwen_kleidi_bf16_enabled(),
        qwen_sd_decoder_mode(), qwen_sd_int8_enabled(), qwen_sd_bf16_preup_active(),
        qwen_blas_own_effective(), qwen_blas_threads_now());
    fprintf(stderr,
        "[BRAT_PURE] kleidi_packed q4_count=%d q4_bytes=%zu i8_count=%d i8_bytes=%zu "
        "bf16_count=%d bf16_bytes=%zu\n",
        q4_count, q4_bytes, i8_count, i8_bytes, bf16_count, bf16_bytes);
    auto engine = std::make_shared<Engine>();
    engine->ctx = ctx;
    engine->threads = threads;
    jlong id = g_next_handle++;
    g_engines[id] = engine;
    return id;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_bratai_assistant_PureQwenNativeBridge_nativeModelType(JNIEnv* env, jobject, jlong handle) {
    auto e = get_engine(handle);
    if (!e) return to_jstring(env, "unknown");
    std::lock_guard<std::mutex> lock(e->request_mutex);
    return e->ctx && !e->ctx->is_base_model && !e->ctx->voice_design
        ? to_jstring(env, "custom_voice") : to_jstring(env, "unknown");
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_bratai_assistant_PureQwenNativeBridge_nativeLanguages(JNIEnv* env, jobject, jlong handle) {
    if (!get_engine(handle)) return env->NewObjectArray(0, env->FindClass("java/lang/String"), nullptr);
    const char* names[] = {"chinese","english","japanese","korean","german","french","russian","portuguese","spanish","italian"};
    jclass cls = env->FindClass("java/lang/String");
    jobjectArray out = env->NewObjectArray(10, cls, nullptr);
    for (int i=0;i<10;i++) env->SetObjectArrayElement(out,i,to_jstring(env,names[i]));
    return out;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_bratai_assistant_PureQwenNativeBridge_nativeSpeakers(JNIEnv* env, jobject, jlong handle) {
    auto e = get_engine(handle);
    jclass cls = env->FindClass("java/lang/String");
    if (!e) return env->NewObjectArray(0, cls, nullptr);
    std::lock_guard<std::mutex> lock(e->request_mutex);
    if (!e->ctx) return env->NewObjectArray(0, cls, nullptr);
    jobjectArray out = env->NewObjectArray(e->ctx->spk_count, cls, nullptr);
    for (int i=0;i<e->ctx->spk_count;i++) env->SetObjectArrayElement(out,i,to_jstring(env,e->ctx->spk_names[i]));
    return out;
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_bratai_assistant_PureQwenNativeBridge_nativeSynthesizeStreaming(
    JNIEnv* env, jobject, jlong handle, jstring text, jstring language, jstring speaker,
    jstring instruction, jlong seed, jfloat temperature, jint top_k, jfloat top_p,
    jfloat repetition_penalty, jfloat cp_temperature, jint cp_top_k, jint max_tokens,
    jlong max_duration_ms, jobject callback) {
    auto e = get_engine(handle);
    if (!e || !text || !language || !speaker || !callback ||
        !std::isfinite(temperature) || !std::isfinite(top_p) ||
        !std::isfinite(repetition_penalty) || !std::isfinite(cp_temperature) ||
        temperature <= 0 || temperature > 2 || top_p <= 0 || top_p > 1 ||
        repetition_penalty < 1 || repetition_penalty > 2 || cp_temperature <= 0 || cp_temperature > 2 ||
        seed < -1 || seed > 0xFFFFFFFFLL || top_k < 0 ||
        cp_top_k < 0 || max_tokens < 1 || max_tokens > 8192 || max_duration_ms < 0) return nullptr;

    const char* t = env->GetStringUTFChars(text,nullptr);
    const char* l = env->GetStringUTFChars(language,nullptr);
    const char* sp = env->GetStringUTFChars(speaker,nullptr);
    const char* ins = instruction ? env->GetStringUTFChars(instruction,nullptr) : nullptr;
    if (!t || !l || !sp || (instruction && !ins) || !*t || qwen_tts_language_id(l) < 0) {
        if(t) env->ReleaseStringUTFChars(text,t); if(l) env->ReleaseStringUTFChars(language,l);
        if(sp) env->ReleaseStringUTFChars(speaker,sp); if(ins) env->ReleaseStringUTFChars(instruction,ins);
        return nullptr;
    }
    const uint64_t request_epoch = e->cancel_epoch.load();
    std::lock_guard<std::mutex> request(e->request_mutex);
    if (!e->ctx || e->cancel_epoch.load() != request_epoch) {
        env->ReleaseStringUTFChars(text,t); env->ReleaseStringUTFChars(language,l);
        env->ReleaseStringUTFChars(speaker,sp); if(ins) env->ReleaseStringUTFChars(instruction,ins);
        return nullptr;
    }
    int speaker_id = qwen_tts_resolve_speaker(e->ctx, sp);
    if (speaker_id < 0) {
        env->ReleaseStringUTFChars(text,t); env->ReleaseStringUTFChars(language,l);
        env->ReleaseStringUTFChars(speaker,sp); if(ins) env->ReleaseStringUTFChars(instruction,ins);
        return nullptr;
    }

    StderrCapture capture;
    qwen_tts_set_language(e->ctx,l);
    qwen_tts_set_speaker(e->ctx,speaker_id);
    e->ctx->seed = seed < 0
        ? static_cast<uint32_t>(monotonic_ns() ^ (monotonic_ns() >> 32))
        : static_cast<uint32_t>(seed);
    e->ctx->temperature = temperature;
    e->ctx->top_k = top_k;
    e->ctx->top_p = top_p;
    e->ctx->rep_penalty = repetition_penalty;
    e->ctx->cp_temperature = cp_temperature;
    e->ctx->cp_top_k = cp_top_k;
    e->ctx->max_tokens = max_tokens;
    char* previous_instruction = e->ctx->instruct;
    char* request_instruction = (ins && *ins) ? strdup(ins) : nullptr;
    if (ins && *ins && !request_instruction) {
        env->ReleaseStringUTFChars(text,t); env->ReleaseStringUTFChars(language,l);
        env->ReleaseStringUTFChars(speaker,sp); env->ReleaseStringUTFChars(instruction,ins);
        return nullptr;
    }
    e->ctx->instruct = request_instruction;

    CallbackState state;
    state.engine = e.get();
    state.cancel_epoch = request_epoch;
    state.max_duration_ms = max_duration_ms;
    state.started_ns = monotonic_ns();
    state.callback = env->NewGlobalRef(callback);
    jclass cb_cls = env->GetObjectClass(callback);
    state.method = cb_cls ? env->GetMethodID(cb_cls,"onPcmChunk","([F)Z") : nullptr;
    if (!state.callback || !cb_cls || !state.method) {
        if (state.callback) env->DeleteGlobalRef(state.callback);
        if (cb_cls) env->DeleteLocalRef(cb_cls);
        free(e->ctx->instruct);
        e->ctx->instruct = previous_instruction;
        env->ReleaseStringUTFChars(text,t); env->ReleaseStringUTFChars(language,l);
        env->ReleaseStringUTFChars(speaker,sp); if(ins) env->ReleaseStringUTFChars(instruction,ins);
        return nullptr;
    }
    const int previous_stream = e->ctx->stream;
    const int previous_chunk_frames = e->ctx->stream_chunk_frames;
    auto previous_audio_cb = e->ctx->audio_cb;
    void* previous_audio_userdata = e->ctx->audio_cb_userdata;
    auto previous_cancel_cb = e->ctx->cancel_cb;
    void* previous_cancel_userdata = e->ctx->cancel_cb_userdata;
    e->ctx->cancel_cb = pure_cancel_callback;
    e->ctx->cancel_cb_userdata = &state;
    e->ctx->stream = 1;
    // Pure emits a 2-frame first chunk internally, then this 10-frame quantum.
    e->ctx->stream_chunk_frames = 10;
    fprintf(stderr, "[BRAT_PURE] stream_config first_chunk_frames=2 chunk_frames=10 generation_budget_ms=%lld\n",
        static_cast<long long>(max_duration_ms));
    qwen_tts_set_audio_callback(e->ctx,pcm_callback,&state);
    float* output = nullptr;
    int output_count = 0;
    int rc = state.method ? qwen_tts_generate(e->ctx,t,&output,&output_count) : -1;
    if (rc == 0) {
        if (state.timed_out.load()) rc = -1001;              // generation budget exceeded
        else if (state.cancelled.load() || e->cancel_epoch.load() != request_epoch) rc = -1002;
        else if (state.callback_exception.load()) rc = -1003;
        else if (state.callback_rejected.load()) rc = -1004;
        else if (output_count <= 0 || state.samples.load() <= 0) rc = -1005;
        else if (state.samples.load() != output_count) rc = -1006; // generated vs delivered PCM mismatch
    }
    fprintf(stderr,
        "[BRAT_PURE] request_result rc=%d generated_samples=%d accepted_samples=%lld "
        "accepted_chunks=%lld timed_out=%d cancelled=%d callback_rejected=%d callback_exception=%d\n",
        rc, output_count, static_cast<long long>(state.samples.load()),
        static_cast<long long>(state.chunks.load()), state.timed_out.load() ? 1 : 0,
        state.cancelled.load() ? 1 : 0, state.callback_rejected.load() ? 1 : 0,
        state.callback_exception.load() ? 1 : 0);
    qwen_tts_set_audio_callback(e->ctx,previous_audio_cb,previous_audio_userdata);
    e->ctx->cancel_cb = previous_cancel_cb;
    e->ctx->cancel_cb_userdata = previous_cancel_userdata;
    e->ctx->stream = previous_stream;
    e->ctx->stream_chunk_frames = previous_chunk_frames;
    free(output);
    free(e->ctx->instruct);
    e->ctx->instruct = previous_instruction;
    if (state.callback) env->DeleteGlobalRef(state.callback);
    if (cb_cls) env->DeleteLocalRef(cb_cls);
    env->ReleaseStringUTFChars(text,t); env->ReleaseStringUTFChars(language,l);
    env->ReleaseStringUTFChars(speaker,sp); if(ins) env->ReleaseStringUTFChars(instruction,ins);

    jlong values[6] = {state.samples.load(),state.chunks.load(),state.first_ms.load(),
        (monotonic_ns()-state.started_ns)/1000000LL,rc,static_cast<jlong>(output_count)};
    jlongArray result = env->NewLongArray(6);
    if (!result) return nullptr;
    env->SetLongArrayRegion(result,0,6,values);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_bratai_assistant_PureQwenNativeBridge_nativeCancel(JNIEnv*, jobject, jlong handle) {
    auto e = get_engine(handle); if (e) e->cancel_epoch.fetch_add(1);
}

extern "C" JNIEXPORT void JNICALL
Java_com_bratai_assistant_PureQwenNativeBridge_nativeRelease(JNIEnv*, jobject, jlong handle) {
    std::shared_ptr<Engine> e;
    {
        std::lock_guard<std::mutex> serial(g_engine_mutex);
        auto it = g_engines.find(handle);
        if (it == g_engines.end()) return;
        e = it->second;
        e->cancel_epoch.fetch_add(1);
        g_engines.erase(it);
        g_engine_releasing = true;
    }
    {
        std::lock_guard<std::mutex> req(e->request_mutex);
        if (e->ctx) { qwen_tts_unload(e->ctx); e->ctx = nullptr; }
    }
    {
        std::lock_guard<std::mutex> serial(g_engine_mutex);
        if (g_engines.empty()) qwen_threadpool_stop();
        g_engine_releasing = false;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_bratai_assistant_PureQwenNativeBridge_nativeClearLogs(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    g_logs.clear(); g_log_bytes = 0; g_log_dropped = 0;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_bratai_assistant_PureQwenNativeBridge_nativeDrainLogs(JNIEnv* env, jobject) {
    std::vector<std::string> lines;
    uint64_t dropped;
    { std::lock_guard<std::mutex> lock(g_log_mutex); lines.swap(g_logs); dropped=g_log_dropped; g_log_bytes=0; g_log_dropped=0; }
    if (dropped) lines.emplace_back("[BRAT_LOG_CAPTURE] dropped_lines="+std::to_string(dropped));
    jclass cls=env->FindClass("java/lang/String");
    jobjectArray out=env->NewObjectArray(static_cast<jsize>(lines.size()),cls,nullptr);
    for(jsize i=0;i<static_cast<jsize>(lines.size());i++) env->SetObjectArrayElement(out,i,to_jstring(env,lines[i].c_str()));
    return out;
}
