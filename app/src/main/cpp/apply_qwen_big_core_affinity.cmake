# BRAT_GGML_BIG_CORE_AFFINITY_V2
# Discover the four fastest CPUs from the process-allowed set at runtime.
# Prefer kernel cpu_capacity; fall back to cpuinfo_max_freq. If neither is
# available for at least four CPUs, leave GGML's default placement untouched.
set(BRAT_GGML_CPU_C_SOURCE "\${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu.c")
if(NOT EXISTS "\${BRAT_GGML_CPU_C_SOURCE}")
    message(FATAL_ERROR "BRAT big-core affinity: expected GGML CPU source is missing: \${BRAT_GGML_CPU_C_SOURCE}")
endif()

file(READ "\${BRAT_GGML_CPU_C_SOURCE}" BRAT_GGML_CPU_SOURCE)
if(NOT BRAT_GGML_CPU_SOURCE MATCHES "BRAT_GGML_BIG_CORE_AFFINITY_V2")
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
    // BRAT_GGML_BIG_CORE_AFFINITY_V2: rank only CPUs allowed to this process.
    cpu_set_t brat_allowed;
    CPU_ZERO(&brat_allowed);
    int brat_allowed_count = 0;
    if (sched_getaffinity(0, sizeof(brat_allowed), &brat_allowed) == 0) {
        for (int cpu = 0; cpu < CPU_SETSIZE && cpu < GGML_MAX_N_THREADS; ++cpu) {
            if (CPU_ISSET(cpu, &brat_allowed)) ++brat_allowed_count;
        }
    }

    long long brat_capacity[GGML_MAX_N_THREADS];
    long long brat_max_freq[GGML_MAX_N_THREADS];
    for (int cpu = 0; cpu < GGML_MAX_N_THREADS; ++cpu) {
        brat_capacity[cpu] = -1;
        brat_max_freq[cpu] = -1;
    }

    int brat_capacity_count = 0;
    int brat_freq_count = 0;
    for (int cpu = 0; cpu < CPU_SETSIZE && cpu < GGML_MAX_N_THREADS; ++cpu) {
        if (!CPU_ISSET(cpu, &brat_allowed)) continue;

        char brat_path[160];
        long long brat_value = -1;
        snprintf(brat_path, sizeof(brat_path),
            "/sys/devices/system/cpu/cpu%d/cpu_capacity", cpu);
        FILE * brat_file = fopen(brat_path, "r");
        if (brat_file != NULL) {
            if (fscanf(brat_file, "%lld", &brat_value) == 1 && brat_value > 0) {
                brat_capacity[cpu] = brat_value;
                ++brat_capacity_count;
            }
            fclose(brat_file);
        }

        brat_value = -1;
        snprintf(brat_path, sizeof(brat_path),
            "/sys/devices/system/cpu/cpu%d/cpufreq/cpuinfo_max_freq", cpu);
        brat_file = fopen(brat_path, "r");
        if (brat_file != NULL) {
            if (fscanf(brat_file, "%lld", &brat_value) == 1 && brat_value > 0) {
                brat_max_freq[cpu] = brat_value;
                ++brat_freq_count;
            }
            fclose(brat_file);
        }
    }

    const bool brat_use_capacity = brat_capacity_count >= 4;
    const bool brat_use_frequency = !brat_use_capacity && brat_freq_count >= 4;
    long long brat_score[GGML_MAX_N_THREADS];
    for (int cpu = 0; cpu < GGML_MAX_N_THREADS; ++cpu) {
        brat_score[cpu] = -1;
        if (brat_use_capacity && brat_capacity[cpu] > 0) {
            brat_score[cpu] = brat_capacity[cpu] * 1000000000LL +
                (brat_max_freq[cpu] > 0 ? brat_max_freq[cpu] : 0);
        } else if (brat_use_frequency && brat_max_freq[cpu] > 0) {
            brat_score[cpu] = brat_max_freq[cpu];
        }
    }

    int brat_selected[4] = {-1, -1, -1, -1};
    long long brat_selected_score[4] = {-1, -1, -1, -1};
    int brat_selected_count = 0;
    if (brat_use_capacity || brat_use_frequency) {
        for (int slot = 0; slot < 4; ++slot) {
            int best_cpu = -1;
            long long best_score = -1;
            for (int cpu = 0; cpu < CPU_SETSIZE && cpu < GGML_MAX_N_THREADS; ++cpu) {
                if (!CPU_ISSET(cpu, &brat_allowed) || brat_score[cpu] < 0) continue;
                bool already_selected = false;
                for (int k = 0; k < slot; ++k) {
                    if (brat_selected[k] == cpu) already_selected = true;
                }
                if (!already_selected && brat_score[cpu] > best_score) {
                    best_cpu = cpu;
                    best_score = brat_score[cpu];
                }
            }
            if (best_cpu < 0) break;
            brat_selected[slot] = best_cpu;
            brat_selected_score[slot] = best_score;
            ++brat_selected_count;
        }
    }

    if (brat_selected_count == 4) {
        memset(tpp->cpumask, 0, sizeof(tpp->cpumask));
        for (int i = 0; i < 4; ++i) tpp->cpumask[brat_selected[i]] = true;
        tpp->strict_cpu = true;
        fprintf(stderr,
            "[BRAT_GGML_AFFINITY] source=%s allowed=%d selected=%d,%d,%d,%d strict=1 workers=%d scores=%lld,%lld,%lld,%lld\n",
            brat_use_capacity ? "cpu_capacity" : "cpuinfo_max_freq",
            brat_allowed_count,
            brat_selected[0], brat_selected[1], brat_selected[2], brat_selected[3],
            tpp->n_threads,
            brat_selected_score[0], brat_selected_score[1],
            brat_selected_score[2], brat_selected_score[3]);
    } else {
        fprintf(stderr,
            "[BRAT_GGML_AFFINITY] source=default allowed=%d selected=%d strict=0 fallback=ggml-default\n",
            brat_allowed_count, brat_selected_count);
    }
#endif
]=])
    string(FIND "\${BRAT_GGML_CPU_SOURCE}" "\${BRAT_GGML_THREADPOOL_NEW_OLD}" BRAT_GGML_THREADPOOL_NEW_OFFSET)
    if(BRAT_GGML_THREADPOOL_NEW_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT big-core affinity: pinned ggml_threadpool_new_impl anchor changed.")
    endif()
    string(REPLACE "\${BRAT_GGML_THREADPOOL_NEW_OLD}" "\${BRAT_GGML_THREADPOOL_NEW_NEW}" BRAT_GGML_CPU_SOURCE "\${BRAT_GGML_CPU_SOURCE}")

    # Re-apply after GGML's NUMA placement and immediately before graph math.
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
        fprintf(stderr, "[BRAT_GGML_WORKER_CPU] ith=%d cpu=%d\n",
            state->ith, sched_getcpu());
    }
#endif
]=])
    string(FIND "\${BRAT_GGML_CPU_SOURCE}" "\${BRAT_GGML_WORKER_NUMA_OLD}" BRAT_GGML_WORKER_NUMA_OFFSET)
    if(BRAT_GGML_WORKER_NUMA_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT big-core affinity: pinned GGML NUMA/worker anchor changed.")
    endif()
    string(REPLACE "\${BRAT_GGML_WORKER_NUMA_OLD}" "\${BRAT_GGML_WORKER_NUMA_NEW}" BRAT_GGML_CPU_SOURCE "\${BRAT_GGML_CPU_SOURCE}")
    file(WRITE "\${BRAT_GGML_CPU_C_SOURCE}" "\${BRAT_GGML_CPU_SOURCE}")
endif()
