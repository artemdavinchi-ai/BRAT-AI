# BRAT_GGML_BIG_CORE_AFFINITY_V6
# Partition independent Talker and Codec GGML pools into disjoint frequency tiers.
# Codec/DAC receives the >=3.0 GHz tier; Talker receives the remaining lower-frequency tier.
# Runtime worker counts are detected from the same env/auto policy as backend_cpu_n_threads().
set(BRAT_GGML_CPU_C_SOURCE "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu.c")
if(NOT EXISTS "${BRAT_GGML_CPU_C_SOURCE}")
    message(FATAL_ERROR "BRAT big-core affinity: expected GGML CPU source is missing: ${BRAT_GGML_CPU_C_SOURCE}")
endif()

file(READ "${BRAT_GGML_CPU_C_SOURCE}" BRAT_GGML_CPU_SOURCE)
if(NOT BRAT_GGML_CPU_SOURCE MATCHES "BRAT_GGML_BIG_CORE_AFFINITY_V6")
    set(BRAT_GGML_LOG_FORWARD_OLD [=[
#include "common.h"
]=])
    set(BRAT_GGML_LOG_FORWARD_NEW [=[
#include "common.h"
static void brat_ggml_log_info(const char * format, ...);
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_GGML_LOG_FORWARD_OLD}" BRAT_GGML_LOG_FORWARD_OFFSET)
    if(BRAT_GGML_LOG_FORWARD_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT affinity logger: pinned common.h include anchor changed.")
    endif()
    string(REPLACE "${BRAT_GGML_LOG_FORWARD_OLD}" "${BRAT_GGML_LOG_FORWARD_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")
    set(BRAT_GGML_THREADPOOL_NEW_OLD [=[
static struct ggml_threadpool * ggml_threadpool_new_impl(
    struct ggml_threadpool_params * tpp,
               struct ggml_cgraph * cgraph,
                struct ggml_cplan * cplan) {
]=])
    set(BRAT_GGML_THREADPOOL_NEW_NEW [=[
static cpu_set_t brat_process_allowed_mask;
static atomic_flag brat_process_allowed_lock = ATOMIC_FLAG_INIT;
static bool brat_process_allowed_initialized = false;
static bool brat_process_allowed_ok = false;
// Thread pools are recreated during graph execution; emit each scheduler class once.
static atomic_flag brat_scheduler_talker_logged = ATOMIC_FLAG_INIT;
static atomic_flag brat_scheduler_codec_logged = ATOMIC_FLAG_INIT;
static atomic_flag brat_scheduler_default_logged = ATOMIC_FLAG_INIT;
// Keep only a small initial sample of worker placement across pool recreation.
static atomic_int brat_worker_cpu_log_count = ATOMIC_VAR_INIT(0);

static bool brat_get_initial_allowed(cpu_set_t * allowed) {
    while (atomic_flag_test_and_set_explicit(&brat_process_allowed_lock, memory_order_acquire)) {
    }
    if (!brat_process_allowed_initialized) {
        CPU_ZERO(&brat_process_allowed_mask);
        brat_process_allowed_ok = sched_getaffinity(0, sizeof(brat_process_allowed_mask),
            &brat_process_allowed_mask) == 0;
        brat_process_allowed_initialized = true;
    }
    const bool ok = brat_process_allowed_ok;
    if (ok) memcpy(allowed, &brat_process_allowed_mask, sizeof(*allowed));
    atomic_flag_clear_explicit(&brat_process_allowed_lock, memory_order_release);
    return ok;
}

static void brat_ggml_log_info(const char * format, ...) {
    char message[768];
    va_list args;
    va_start(args, format);
    vsnprintf(message, sizeof(message), format, args);
    va_end(args);
    ggml_log_callback callback = NULL;
    void * user_data = NULL;
    ggml_log_get(&callback, &user_data);
    if (callback != NULL) callback(GGML_LOG_LEVEL_INFO, message, user_data);
    else fprintf(stderr, "%s\n", message);
}

static struct ggml_threadpool * ggml_threadpool_new_impl(
    struct ggml_threadpool_params * tpp,
               struct ggml_cgraph * cgraph,
                struct ggml_cplan * cplan) {
#if defined(__linux__)
    // BRAT_GGML_BIG_CORE_AFFINITY_V6: disjoint frequency-tier masks per backend pool.
    const size_t brat_mask_capacity = sizeof(tpp->cpumask) / sizeof(tpp->cpumask[0]);
    const size_t brat_cpu_limit = CPU_SETSIZE < brat_mask_capacity ? CPU_SETSIZE : brat_mask_capacity;
    const long long brat_fast_threshold_khz = 3000000LL;
    cpu_set_t brat_allowed;
    CPU_ZERO(&brat_allowed);
    int brat_allowed_count = 0;
    // Snapshot once before the first pool pins its creator thread; reuse for both pools.
    int brat_affinity_ok = brat_get_initial_allowed(&brat_allowed);

    long long brat_freq[GGML_MAX_N_THREADS];
    for (size_t cpu = 0; cpu < brat_mask_capacity; ++cpu) brat_freq[cpu] = -1;

    char brat_allowed_text[256] = {0};
    size_t brat_allowed_used = 0;
    int brat_fast_count = 0;
    int brat_slow_count = 0;
    if (brat_affinity_ok) {
        for (size_t cpu = 0; cpu < brat_cpu_limit; ++cpu) {
            if (!CPU_ISSET((int) cpu, &brat_allowed)) continue;
            ++brat_allowed_count;
            int written = snprintf(brat_allowed_text + brat_allowed_used,
                sizeof(brat_allowed_text) - brat_allowed_used, "%s%zu",
                brat_allowed_count == 1 ? "" : ",", cpu);
            if (written > 0) {
                brat_allowed_used += (size_t) written;
                if (brat_allowed_used >= sizeof(brat_allowed_text)) brat_allowed_used = sizeof(brat_allowed_text) - 1;
            }

            char path[160];
            snprintf(path, sizeof(path),
                "/sys/devices/system/cpu/cpu%zu/cpufreq/cpuinfo_max_freq", cpu);
            FILE * file = fopen(path, "r");
            long long value = -1;
            if (file != NULL) {
                if (fscanf(file, "%lld", &value) == 1 && value > 0) {
                    brat_freq[cpu] = value;
                    if (value >= brat_fast_threshold_khz) ++brat_fast_count;
                    else ++brat_slow_count;
                }
                fclose(file);
            }
        }
    }

    // Match backend_cpu_n_threads(): explicit env override, otherwise reserve one CPU and cap at 8.
    int brat_talker_threads = 0;
    const char * brat_configured_threads = getenv("BRAT_QWEN_CPU_THREADS");
    if (brat_configured_threads != NULL && brat_configured_threads[0] != '\0') {
        char * brat_end = NULL;
        long brat_requested = strtol(brat_configured_threads, &brat_end, 10);
        if (brat_end != brat_configured_threads && *brat_end == '\0' && brat_requested >= 1 && brat_requested <= 64) {
            brat_talker_threads = (int) brat_requested;
            if (brat_talker_threads > brat_allowed_count) brat_talker_threads = brat_allowed_count;
        }
    }
    if (brat_talker_threads <= 0) {
        brat_talker_threads = brat_allowed_count >= 4 ? brat_allowed_count - 1 : brat_allowed_count;
        if (brat_talker_threads > 8) brat_talker_threads = 8;
        if (brat_talker_threads < 1) brat_talker_threads = 1;
    }
    int brat_codec_threads = brat_talker_threads / 2;
    if (brat_codec_threads < 1) brat_codec_threads = 1;

    bool brat_original_strict = tpp->strict_cpu;
    bool brat_original_mask[GGML_MAX_N_THREADS];
    memcpy(brat_original_mask, tpp->cpumask, sizeof(tpp->cpumask));
    int brat_pool_kind = tpp->n_threads == brat_talker_threads ? 1 :
        (tpp->n_threads == brat_codec_threads && brat_codec_threads != brat_talker_threads ? 2 : 0); // 1=Talker, 2=Codec
    int brat_min_tier_count = brat_pool_kind == 1 ? 4 : 2;
    // Never pin only one pool: both disjoint tiers must be complete, or both use GGML defaults.
    bool brat_partition_ok = brat_affinity_ok && brat_fast_count >= 4 && brat_slow_count >= 2;
    bool brat_tier_ok = brat_partition_ok && brat_pool_kind != 0;

    if (brat_tier_ok) {
        memset(tpp->cpumask, 0, sizeof(tpp->cpumask));
        int brat_selected_count = 0;
        char brat_selected_text[256] = {0};
        size_t brat_selected_used = 0;
        for (size_t cpu = 0; cpu < brat_cpu_limit; ++cpu) {
            if (!CPU_ISSET((int) cpu, &brat_allowed) || brat_freq[cpu] <= 0) continue;
            bool belongs_to_pool = brat_pool_kind == 2
                ? brat_freq[cpu] >= brat_fast_threshold_khz
                : brat_freq[cpu] < brat_fast_threshold_khz;
            if (belongs_to_pool) {
                tpp->cpumask[cpu] = true;
                int written = snprintf(brat_selected_text + brat_selected_used,
                    sizeof(brat_selected_text) - brat_selected_used, "%s%zu",
                    brat_selected_count == 0 ? "" : ",", cpu);
                if (written > 0) {
                    brat_selected_used += (size_t) written;
                    if (brat_selected_used >= sizeof(brat_selected_text)) brat_selected_used = sizeof(brat_selected_text) - 1;
                }
                ++brat_selected_count;
            }
        }
        if (brat_selected_count >= brat_min_tier_count) {
            tpp->strict_cpu = true;
            atomic_flag * brat_log_once = brat_pool_kind == 1
                ? &brat_scheduler_talker_logged : &brat_scheduler_codec_logged;
            if (!atomic_flag_test_and_set_explicit(brat_log_once, memory_order_relaxed)) {
                brat_ggml_log_info(
                    "[BRAT_CPU_SCHEDULER] policy=disjoint_frequency_tiers pool=%s workers=%d allowed=%d allowed_cpus=%s threshold_khz=%lld fast_cpus=%d slow_cpus=%d selected_count=%d selected_cpus=%s strict=1\n",
                    brat_pool_kind == 1 ? "talker" : "codec",
                    tpp->n_threads, brat_allowed_count, brat_allowed_text,
                    brat_fast_threshold_khz, brat_fast_count, brat_slow_count, brat_selected_count, brat_selected_text);
            }
        } else {
            // Restore the original default mask and strict flag on any validation failure.
            memcpy(tpp->cpumask, brat_original_mask, sizeof(tpp->cpumask));
            tpp->strict_cpu = brat_original_strict;
            if (!atomic_flag_test_and_set_explicit(
                    brat_pool_kind == 1 ? &brat_scheduler_talker_logged : &brat_scheduler_codec_logged,
                    memory_order_relaxed)) {
                brat_ggml_log_info(
                    "[BRAT_CPU_SCHEDULER] policy=default pool=%s workers=%d reason=mask_validation_failed strict=unchanged\n",
                    brat_pool_kind == 1 ? "talker" : "codec", tpp->n_threads);
            }
        }
    } else {
        const char * reason = !brat_affinity_ok ? "sched_getaffinity_failed" :
            (brat_pool_kind == 0 ? "unclassified_worker_count" :
            (brat_fast_count + brat_slow_count == 0 ? "frequency_data_unavailable" :
            (!brat_partition_ok ? "incomplete_disjoint_partition" : "insufficient_tier_cpus")));
        if (!atomic_flag_test_and_set_explicit(&brat_scheduler_default_logged, memory_order_relaxed)) {
            brat_ggml_log_info(
                "[BRAT_CPU_SCHEDULER] policy=default workers=%d allowed=%d allowed_cpus=%s threshold_khz=%lld fast_cpus=%d slow_cpus=%d strict=unchanged reason=%s\n",
                tpp->n_threads, brat_allowed_count, brat_allowed_text,
                brat_fast_threshold_khz, brat_fast_count, brat_slow_count, reason);
        }
    }
#endif
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_GGML_THREADPOOL_NEW_OLD}" BRAT_GGML_THREADPOOL_NEW_OFFSET)
    if(BRAT_GGML_THREADPOOL_NEW_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT big-core affinity: pinned ggml_threadpool_new_impl anchor changed.")
    endif()
    string(REPLACE "${BRAT_GGML_THREADPOOL_NEW_OLD}" "${BRAT_GGML_THREADPOOL_NEW_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    set(BRAT_GGML_WORKER_NUMA_OLD [=[
    ggml_backend_cpu_riscv64_spacemit_set_numa_thread_affinity(state->ith);
#else
    set_numa_thread_affinity(state->ith);
#endif
]=])
    set(BRAT_GGML_WORKER_NUMA_NEW [=[
    ggml_backend_cpu_riscv64_spacemit_set_numa_thread_affinity(state->ith);
#else
    set_numa_thread_affinity(state->ith);
#endif
#if defined(__linux__)
    if (ggml_thread_cpumask_is_valid(state->cpumask)) {
        ggml_thread_apply_affinity(state->cpumask);
    }
    int brat_worker_log_slot = atomic_fetch_add_explicit(
        &brat_worker_cpu_log_count, 1, memory_order_relaxed);
    if (brat_worker_log_slot >= 0 && brat_worker_log_slot < 8) {
        brat_ggml_log_info("[BRAT_GGML_WORKER_CPU] sample=%d ith=%d cpu=%d\n",
            brat_worker_log_slot + 1, state->ith, sched_getcpu());
    }
#endif
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_GGML_WORKER_NUMA_OLD}" BRAT_GGML_WORKER_NUMA_OFFSET)
    if(BRAT_GGML_WORKER_NUMA_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT big-core affinity: pinned GGML NUMA/worker anchor changed.")
    endif()
    string(REPLACE "${BRAT_GGML_WORKER_NUMA_OLD}" "${BRAT_GGML_WORKER_NUMA_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")
    file(WRITE "${BRAT_GGML_CPU_C_SOURCE}" "${BRAT_GGML_CPU_SOURCE}")
endif()
