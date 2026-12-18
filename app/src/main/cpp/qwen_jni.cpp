#include <jni.h>

#include "qwen.h"

#include <atomic>
#include <cstdint>
#include <string>
#include <vector>

struct BratQwenHandle {
    qt_context * context = nullptr;
    std::atomic<bool> cancelled{false};
};

static void throw_java(JNIEnv * env, const char * message) {
    jclass exception_class = env->FindClass("java/lang/IllegalStateException");
    if (exception_class != nullptr) {
        env->ThrowNew(exception_class, message != nullptr ? message : "Qwen native error");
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

static bool cancellation_requested(void * user_data) {
    auto * handle = static_cast<BratQwenHandle *>(user_data);
    return handle == nullptr || handle->cancelled.load(std::memory_order_relaxed);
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

JNIEXPORT jlong JNICALL
Java_com_bratai_assistant_QwenNativeBridge_nativeInitialize(
    JNIEnv * env, jobject, jstring talker_path, jstring codec_path
) {
    const std::string talker = from_java(env, talker_path, "Qwen talker model path is missing");
    if (env->ExceptionCheck()) return 0;
    const std::string codec = from_java(env, codec_path, "Qwen tokenizer model path is missing");
    if (env->ExceptionCheck()) return 0;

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
    jint max_new_tokens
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

    handle->cancelled.store(false, std::memory_order_relaxed);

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

    qt_audio audio = {};
    const enum qt_status status = qt_synthesize(handle->context, &params, &audio);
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
