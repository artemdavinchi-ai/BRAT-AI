# BRAT_GGML_BIG_CORE_AFFINITY_V1
# Pin GGML graph workers to the fastest Dimensity 8400 Ultra CPUs (4-7),
# but only where Android's current cpuset allows it. If unavailable, preserve
# the upstream scheduler rather than failing inference.
set(BRAT_GGML_CPU_C_SOURCE "${qwentts_source_SOURCE_DIR}/ggml/src/ggml-cpu/ggml-cpu.c")
if(NOT EXISTS "${BRAT_GGML_CPU_C_SOURCE}")
    message(FATAL_ERROR "BRAT big-core affinity: expected GGML CPU source is missing: ${BRAT_GGML_CPU_C_SOURCE}")
endif()

file(READ "${BRAT_GGML_CPU_C_SOURCE}" BRAT_GGML_CPU_SOURCE)
if(NOT BRAT_GGML_CPU_SOURCE MATCHES "BRAT_GGML_BIG_CORE_AFFINITY_V1")
    set(BRAT_GGML_GRAPH_COMPUTE_OLD [=[
        struct ggml_threadpool_params ttp = ggml_threadpool_params_default(n_threads);
        threadpool = ggml_threadpool_new_impl(&ttp, cgraph, cplan);
]=])
    set(BRAT_GGML_GRAPH_COMPUTE_NEW [=[
        struct ggml_threadpool_params ttp = ggml_threadpool_params_default(n_threads);
#if defined(__linux__)
        // BRAT_GGML_BIG_CORE_AFFINITY_V1: use only allowed big CPUs 4-7.
        cpu_set_t brat_allowed_cpus;
        CPU_ZERO(&brat_allowed_cpus);
        int brat_big_core_count = 0;
        if (sched_getaffinity(0, sizeof(brat_allowed_cpus), &brat_allowed_cpus) == 0) {
            for (int cpu = 4; cpu <= 7 && cpu < GGML_MAX_N_THREADS && cpu < CPU_SETSIZE; ++cpu) {
                if (CPU_ISSET(cpu, &brat_allowed_cpus)) {
                    ttp.cpumask[cpu] = true;
                    ++brat_big_core_count;
                }
            }
        }
        if (brat_big_core_count == 4) {
            ttp.strict_cpu = true;
            fprintf(stderr, "[BRAT_GGML_AFFINITY] requested=4-7 selected=%d strict=1 workers=%d\n",
                brat_big_core_count, n_threads);
        } else {
            fprintf(stderr, "[BRAT_GGML_AFFINITY] requested=4-7 selected=%d strict=0 fallback=default\n", brat_big_core_count);
        }
#endif
        threadpool = ggml_threadpool_new_impl(&ttp, cgraph, cplan);
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_GGML_GRAPH_COMPUTE_OLD}" BRAT_GGML_GRAPH_COMPUTE_OFFSET)
    if(BRAT_GGML_GRAPH_COMPUTE_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT big-core affinity: pinned ggml_graph_compute disposable-threadpool anchor changed.")
    endif()
    string(REPLACE "${BRAT_GGML_GRAPH_COMPUTE_OLD}" "${BRAT_GGML_GRAPH_COMPUTE_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")

    set(BRAT_GGML_WORKER_ENTRY_OLD [=[
static thread_ret_t ggml_graph_compute_thread(void * data) {
    struct ggml_compute_state * state = (struct ggml_compute_state *) data;
    struct ggml_threadpool    * tp    = state->threadpool;
]=])
    set(BRAT_GGML_WORKER_ENTRY_NEW [=[
static thread_ret_t ggml_graph_compute_thread(void * data) {
    struct ggml_compute_state * state = (struct ggml_compute_state *) data;
    struct ggml_threadpool    * tp    = state->threadpool;
#if defined(__linux__)
    // Re-apply after GGML's optional NUMA placement so the requested big-core
    // mask remains authoritative for this worker.
    if (ggml_thread_cpumask_is_valid(state->cpumask)) {
        ggml_thread_apply_affinity(state->cpumask);
    }
    static __thread bool brat_worker_cpu_logged = false;
    if (!brat_worker_cpu_logged) {
        brat_worker_cpu_logged = true;
        fprintf(stderr, "[BRAT_GGML_WORKER_CPU] ith=%d cpu=%d\n", state->ith, sched_getcpu());
    }
#endif
]=])
    string(FIND "${BRAT_GGML_CPU_SOURCE}" "${BRAT_GGML_WORKER_ENTRY_OLD}" BRAT_GGML_WORKER_ENTRY_OFFSET)
    if(BRAT_GGML_WORKER_ENTRY_OFFSET EQUAL -1)
        message(FATAL_ERROR "BRAT big-core affinity: pinned GGML worker-entry anchor changed.")
    endif()
    string(REPLACE "${BRAT_GGML_WORKER_ENTRY_OLD}" "${BRAT_GGML_WORKER_ENTRY_NEW}" BRAT_GGML_CPU_SOURCE "${BRAT_GGML_CPU_SOURCE}")
    file(WRITE "${BRAT_GGML_CPU_C_SOURCE}" "${BRAT_GGML_CPU_SOURCE}")
endif()
