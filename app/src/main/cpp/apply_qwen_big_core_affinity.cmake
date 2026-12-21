# BRAT_GGML_BIG_CORE_AFFINITY_V3
# Select the fastest process-allowed CPUs by cpuinfo_max_freq and apply a strict
# per-worker GGML cpumask. No thread-count, priority, or polling changes.
set(BRAT_GGML_CPU_C_SOURCE "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu.c")
if(NOT EXISTS "${BRAT_GGML_CPU_C_SOURCE}")
    message(FATAL_ERROR "BRAT big-core affinity: expected GGML CPU source is missing: ${BRAT_GGML_CPU_C_SOURCE}")
endif()

file(READ "${BRAT_GGML_CPU_C_SOURCE}" BRAT_GGML_CPU_SOURCE)
if(NOT BRAT_GGML_CPU_SOURCE MATCHES "BRAT_GGML_BIG_CORE_AFFINITY_V3")
    set(BRAT_GGML_THREADPOOL_NEW_OLD [=[
static struct ggml_threadpool * ggml_threadpool_new_impl(
    struct ggml_threadpool_params * tpp,
               struct ggml_cgraph * cgraph,
                struct ggml_cplan * cplan) {
]=])
    set(BRAT_GGML_THREADPOOL_NEW_NEW [=[
static struct ggml_threadpool * ggml_threadpool_new_impl(
    struct ggml_threadpool_params * tpp,
               struct ggml_cgraph * cgraph,
                struct ggml_cplan * cplan) {
#if defined(__linux__)
    // BRAT_GGML_BIG_CORE_AFFINITY_V3: frequency ranking within the process cpuset.
    const size_t brat_mask_capacity = sizeof(tpp->cpumask) / sizeof(tpp->cpumask[0]);
    const size_t brat_cpu_limit = CPU_SETSIZE < brat_mask_capacity ? CPU_SETSIZE : brat_mask_capacity;
    cpu_set_t brat_allowed;
    CPU_ZERO(&brat_allowed);
    int brat_allowed_count = 0;
    int brat_affinity_ok = sched_getaffinity(0, sizeof(brat_allowed), &brat_allowed) == 0;

    long long brat_freq[GGML_MAX_N_THREADS];
    for (size_t cpu = 0; cpu < brat_mask_capacity; ++cpu) {
        brat_freq[cpu] = -1;
    }

    char brat_allowed_text[256] = {0};
    size_t brat_allowed_used = 0;
    int brat_candidate_count = 0;
    if (brat_affinity_ok) {
        for (size_t cpu = 0; cpu < brat_cpu_limit; ++cpu) {
            if (!CPU_ISSET((int) cpu, &brat_allowed)) continue;
            ++brat_allowed_count;
            int brat_allowed_written = snprintf(brat_allowed_text + brat_allowed_used,
                sizeof(brat_allowed_text) - brat_allowed_used, "%s%zu",
                brat_allowed_count == 1 ? "" : ",", cpu);
            if (brat_allowed_written > 0) {
                brat_allowed_used += (size_t) brat_allowed_written;
                if (brat_allowed_used >= sizeof(brat_allowed_text)) {
                    brat_allowed_used = sizeof(brat_allowed_text) - 1;
                }
            }

            char brat_path[160];
            snprintf(brat_path, sizeof(brat_path),
                "/sys/devices/system/cpu/cpu%zu/cpufreq/cpuinfo_max_freq", cpu);
            FILE * brat_file = fopen(brat_path, "r");
            long long brat_value = -1;
            if (brat_file != NULL) {
                if (fscanf(brat_file, "%lld", &brat_value) == 1 && brat_value > 0) {
                    brat_freq[cpu] = brat_value;
                    ++brat_candidate_count;
                }
                fclose(brat_file);
            }
        }
    }

    int brat_target_count = tpp->n_threads > 4 ? tpp->n_threads : 4;
    if ((size_t) brat_target_count > brat_mask_capacity) {
        brat_target_count = (int) brat_mask_capacity + 1;
    }

    int brat_selected[GGML_MAX_N_THREADS];
    for (size_t i = 0; i < brat_mask_capacity; ++i) brat_selected[i] = -1;
    int brat_selected_count = 0;

    if (brat_affinity_ok && brat_target_count > 0 &&
        (size_t) brat_target_count <= brat_mask_capacity &&
        brat_candidate_count >= brat_target_count) {
        for (int slot = 0; slot < brat_target_count; ++slot) {
            int best_cpu = -1;
            long long best_freq = -1;
            for (size_t cpu = 0; cpu < brat_cpu_limit; ++cpu) {
                if (!CPU_ISSET((int) cpu, &brat_allowed) || brat_freq[cpu] <= 0) continue;
                bool already_selected = false;
                for (int k = 0; k < slot; ++k) {
                    if (brat_selected[k] == (int) cpu) {
                        already_selected = true;
                        break;
                    }
                }
                if (!already_selected &&
                    (brat_freq[cpu] > best_freq ||
                     (brat_freq[cpu] == best_freq && (best_cpu < 0 || (int) cpu < best_cpu)))) {
                    best_cpu = (int) cpu;
                    best_freq = brat_freq[cpu];
                }
            }
            if (best_cpu < 0) break;
            brat_selected[slot] = best_cpu;
            ++brat_selected_count;
        }
    }

    if (brat_selected_count == brat_target_count) {
        char brat_selected_text[256] = {0};
        size_t brat_used = 0;
        for (int i = 0; i < brat_selected_count; ++i) {
            int written = snprintf(brat_selected_text + brat_used,
                sizeof(brat_selected_text) - brat_used, "%s%d",
                i == 0 ? "" : ",", brat_selected[i]);
            if (written > 0) {
                brat_used += (size_t) written;
                if (brat_used >= sizeof(brat_selected_text)) {
                    brat_used = sizeof(brat_selected_text) - 1;
                    break;
                }
            }
        }

        memset(tpp->cpumask, 0, sizeof(tpp->cpumask));
        for (int i = 0; i < brat_selected_count; ++i) {
            tpp->cpumask[brat_selected[i]] = true;
        }
        tpp->strict_cpu = true;
        fprintf(stderr,
            "[BRAT_CPU_SCHEDULER] policy=big_core_affinity allowed=%d allowed_cpus=%s candidates=%d workers=%d selected=%s strict=1 source=cpuinfo_max_freq\n",
            brat_allowed_count, brat_allowed_text, brat_candidate_count, tpp->n_threads, brat_selected_text);
    } else {
        const char * brat_reason = !brat_affinity_ok ? "sched_getaffinity_failed" :
            (brat_candidate_count == 0 ? "sysfs_frequency_unavailable" :
            (brat_candidate_count < brat_target_count ? "insufficient_frequency_data" :
            "invalid_target_count"));
        fprintf(stderr,
            "[BRAT_CPU_SCHEDULER] policy=default allowed=%d allowed_cpus=%s candidates=%d workers=%d strict=unchanged fallback=ggml-default reason=%s\n",
            brat_allowed_count, brat_allowed_text, brat_candidate_count, tpp->n_threads, brat_reason);
    }
#endif
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_GGML_THREADPOOL_NEW_OLD}" BRAT_GGML_THREADPOOL_NEW_OFFSET)
    if(BRAT_GGML_THREADPOOL_NEW_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT big-core affinity: pinned ggml_threadpool_new_impl anchor changed.")
    endif()
    string(REPLACE "${BRAT_GGML_THREADPOOL_NEW_OLD}" "${BRAT_GGML_THREADPOOL_NEW_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    # Re-apply after GGML's NUMA placement and log the actual worker CPU.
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
    static __thread bool brat_worker_cpu_logged = false;
    if (!brat_worker_cpu_logged) {
        brat_worker_cpu_logged = true;
        fprintf(stderr, "[BRAT_GGML_WORKER_CPU] ith=%d cpu=%d\\n",
            state->ith, sched_getcpu());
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
