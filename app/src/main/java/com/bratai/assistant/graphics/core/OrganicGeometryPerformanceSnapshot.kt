package com.bratai.assistant.graphics.core

data class OrganicGeometryPerformanceSnapshot(
    val submittedFrames: Long,
    val cadenceSkippedFrames: Long,
    val busySkippedFrames: Long,
    val completedJobs: Long,
    val lastRestMeshNanos: Long,
    val lastMatterPipelineNanos: Long,
    val lastJobTotalNanos: Long,
    val lastCompletedMeshAgeNanos: Long,
    val workerRunning: Boolean
)
