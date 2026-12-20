# Keep Talker and Codec graph execution on independent GGML backend contexts.
set(BRAT_TTS_PIPELINE_CPP "${qwentts_source_SOURCE_DIR}/src/pipeline-tts.cpp")
if(NOT EXISTS "${BRAT_TTS_PIPELINE_CPP}")
    message(FATAL_ERROR "BRAT codec backend split: pipeline source missing: ${BRAT_TTS_PIPELINE_CPP}")
endif()
file(READ "${BRAT_TTS_PIPELINE_CPP}" BRAT_TTS_PIPELINE_SOURCE)
if(NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "BRAT_CODEC_BACKEND_SPLIT_V1")
    set(A [=[
    if (!pipeline_codec_load(&pt->codec, codec_gguf_path, bp)) {
]=])
    set(B [=[
    // BRAT_CODEC_BACKEND_SPLIT_V1: the codec owns a distinct backend context.
    BackendPair codec_bp = {};
    if (bp.has_gpu) {
        codec_bp = backend_init("Codec", ggml_backend_name(bp.backend));
    } else {
        int codec_threads = backend_cpu_n_threads() / 2;
        if (codec_threads < 1) codec_threads = 1;
        codec_bp.backend = cpu_backend_new(codec_threads);
        codec_bp.cpu_backend = codec_bp.backend;
        codec_bp.has_gpu = false;
        if (codec_bp.backend) {
            qt_log(QT_LOG_INFO, "[BRAT_CODEC_BACKEND_SPLIT] talker_threads=%d codec_threads=%d",
                backend_cpu_n_threads(), codec_threads);
        }
    }
    if (!codec_bp.backend || !pipeline_codec_load(&pt->codec, codec_gguf_path, codec_bp)) {
]=])
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "${A}" BRAT_CODEC_BACKEND_LOAD_OLD)
    if(BRAT_CODEC_BACKEND_LOAD_OLD EQUAL -1)
        message(FATAL_ERROR "BRAT codec backend split: codec load anchor changed.")
    endif()
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")

    set(A [=[
    pipeline_codec_free(&pt->codec);
]=])
    set(B [=[
    BackendPair codec_bp = pt->codec.bp;
    pipeline_codec_free(&pt->codec);
    if (codec_bp.backend && codec_bp.backend != pt->bp.backend) {
        backend_release(codec_bp.backend, codec_bp.cpu_backend);
    }
]=])
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "${A}" BRAT_CODEC_BACKEND_FREE_OLD)
    if(BRAT_CODEC_BACKEND_FREE_OLD EQUAL -1)
        message(FATAL_ERROR "BRAT codec backend split: codec free anchor changed.")
    endif()
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")

    if(NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "BRAT_CODEC_BACKEND_SPLIT_V1" OR
       NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "codec_threads = backend_cpu_n_threads\(\) / 2" OR
       NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "backend_release\\(codec_bp.backend, codec_bp.cpu_backend\\)")
        message(FATAL_ERROR "BRAT codec backend split patch incomplete.")
    endif()
    file(WRITE "${BRAT_TTS_PIPELINE_CPP}" "${BRAT_TTS_PIPELINE_SOURCE}")
endif()
