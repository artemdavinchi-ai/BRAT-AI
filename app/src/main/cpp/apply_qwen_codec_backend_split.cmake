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
        ggml_backend_dev_t codec_device = ggml_backend_get_device(bp.backend);
        const char * codec_device_name = codec_device ? ggml_backend_dev_name(codec_device) : ggml_backend_name(bp.backend);
        codec_bp = backend_init("Codec", codec_device_name);
        backend_cpu_set_pool_role(codec_bp.cpu_backend, PoolRole::CODEC);
    } else {
        int codec_threads = 4;
        codec_bp.backend = cpu_backend_new(codec_threads);
        codec_bp.cpu_backend = codec_bp.backend;
        codec_bp.has_gpu = false;
        backend_cpu_set_pool_role(codec_bp.cpu_backend, PoolRole::CODEC);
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

    # Route every partial-load cleanup and normal teardown through one owner-aware helper.
    string(REPLACE "pipeline_codec_free(&pt->codec);" "brat_pipeline_codec_free(pt);" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")

    set(A [=[
bool pipeline_tts_load(PipelineTTS * pt,
]=])
    set(B [=[
static void brat_pipeline_codec_free(PipelineTTS * pt) {
    BackendPair codec_bp = pt->codec.bp;
    pipeline_codec_free(&pt->codec);
    if (codec_bp.backend && codec_bp.backend != pt->bp.backend) {
        backend_release(codec_bp.backend, codec_bp.cpu_backend);
    }
    pt->codec.bp = {};
    pt->codec.backend = NULL;
}

bool pipeline_tts_load(PipelineTTS * pt,
]=])
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "${A}" BRAT_CODEC_BACKEND_HELPER_ANCHOR)
    if(BRAT_CODEC_BACKEND_HELPER_ANCHOR EQUAL -1)
        message(FATAL_ERROR "BRAT codec backend split: helper insertion anchor changed.")
    endif()
    string(REPLACE "${A}" "${B}" BRAT_TTS_PIPELINE_SOURCE "${BRAT_TTS_PIPELINE_SOURCE}")

    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "brat_pipeline_codec_free(pt)" BRAT_CODEC_HELPER_MARKER)
    string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "pipeline_codec_free(&pt->codec);" BRAT_CODEC_RAW_FREE_FIRST)
    string(LENGTH "${BRAT_TTS_PIPELINE_SOURCE}" BRAT_CODEC_SOURCE_LENGTH)
    math(EXPR BRAT_CODEC_RAW_FREE_TAIL_START "${BRAT_CODEC_RAW_FREE_FIRST} + 1")
    math(EXPR BRAT_CODEC_RAW_FREE_TAIL_LENGTH "${BRAT_CODEC_SOURCE_LENGTH} - ${BRAT_CODEC_RAW_FREE_TAIL_START}")
    string(SUBSTRING "${BRAT_TTS_PIPELINE_SOURCE}" ${BRAT_CODEC_RAW_FREE_TAIL_START} ${BRAT_CODEC_RAW_FREE_TAIL_LENGTH} BRAT_CODEC_RAW_FREE_TAIL)
    string(FIND "${BRAT_CODEC_RAW_FREE_TAIL}" "pipeline_codec_free(&pt->codec);" BRAT_CODEC_RAW_FREE_SECOND)
    if(NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "BRAT_CODEC_BACKEND_SPLIT_V1" OR
       BRAT_CODEC_HELPER_MARKER EQUAL -1 OR BRAT_CODEC_RAW_FREE_FIRST EQUAL -1 OR
       NOT BRAT_CODEC_RAW_FREE_SECOND EQUAL -1)
        message(FATAL_ERROR "BRAT codec backend split: codec backend release path incomplete (helper=${BRAT_CODEC_HELPER_MARKER}, raw1=${BRAT_CODEC_RAW_FREE_FIRST}, raw2=${BRAT_CODEC_RAW_FREE_SECOND}).")
    endif()
    file(WRITE "${BRAT_TTS_PIPELINE_CPP}" "${BRAT_TTS_PIPELINE_SOURCE}")
endif()

file(READ "${BRAT_TTS_PIPELINE_CPP}" BRAT_TTS_PIPELINE_SOURCE)
string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "brat_pipeline_codec_free(pt)" BRAT_CODEC_HELPER_MARKER)
string(FIND "${BRAT_TTS_PIPELINE_SOURCE}" "pipeline_codec_free(&pt->codec);" BRAT_CODEC_RAW_FREE_FIRST)
string(LENGTH "${BRAT_TTS_PIPELINE_SOURCE}" BRAT_CODEC_SOURCE_LENGTH)
math(EXPR BRAT_CODEC_RAW_FREE_TAIL_START "${BRAT_CODEC_RAW_FREE_FIRST} + 1")
math(EXPR BRAT_CODEC_RAW_FREE_TAIL_LENGTH "${BRAT_CODEC_SOURCE_LENGTH} - ${BRAT_CODEC_RAW_FREE_TAIL_START}")
string(SUBSTRING "${BRAT_TTS_PIPELINE_SOURCE}" ${BRAT_CODEC_RAW_FREE_TAIL_START} ${BRAT_CODEC_RAW_FREE_TAIL_LENGTH} BRAT_CODEC_RAW_FREE_TAIL)
string(FIND "${BRAT_CODEC_RAW_FREE_TAIL}" "pipeline_codec_free(&pt->codec);" BRAT_CODEC_RAW_FREE_SECOND)
if(NOT BRAT_TTS_PIPELINE_SOURCE MATCHES "BRAT_CODEC_BACKEND_SPLIT_V1" OR
   BRAT_CODEC_HELPER_MARKER EQUAL -1 OR BRAT_CODEC_RAW_FREE_FIRST EQUAL -1 OR
   NOT BRAT_CODEC_RAW_FREE_SECOND EQUAL -1)
    message(FATAL_ERROR "BRAT codec backend split: final lifecycle validation failed.")
endif()
