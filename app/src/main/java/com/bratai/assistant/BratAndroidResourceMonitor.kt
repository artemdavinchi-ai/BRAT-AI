package com.bratai.assistant

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock

/**
 * Takes an on-demand resource snapshot at task boundaries.
 *
 * This adapter deliberately does not poll, schedule work, or make admission
 * decisions. Sampling is synchronous and should be called sparingly.
 */
class BratAndroidResourceMonitor(context: Context) : BratResourceSnapshotProvider {
    private val appContext = context.applicationContext

    override fun captureSnapshot(): BratResourceSnapshot {
        val startedAtNanos = SystemClock.elapsedRealtimeNanos()
        val activityManager =
            appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = activityManager?.let { manager ->
            ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        }
        val processPssBytes = readProcessPssBytes()
        val javaHeapUsedBytes = readJavaHeapUsedBytes()
        val nativeHeapAllocatedBytes = Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L)
        val thermalCondition = readThermalCondition()
        val captureDurationNanos =
            (SystemClock.elapsedRealtimeNanos() - startedAtNanos).coerceAtLeast(0L)

        return BratResourceSnapshot(
            capturedAtEpochMs = System.currentTimeMillis().coerceAtLeast(0L),
            processPssBytes = processPssBytes,
            javaHeapUsedBytes = javaHeapUsedBytes,
            nativeHeapAllocatedBytes = nativeHeapAllocatedBytes,
            systemAvailableBytes = memoryInfo?.availMem?.takeIf { it >= 0L },
            systemTotalBytes = memoryInfo?.totalMem?.takeIf { it > 0L },
            thermalCondition = thermalCondition,
            captureDurationNanos = captureDurationNanos
        )
    }

    private fun readProcessPssBytes(): Long? = runCatching {
        Debug.getPss().takeIf { it >= 0L }?.let { pssKb ->
            Math.multiplyExact(pssKb, 1024L)
        }
    }.getOrNull()

    private fun readJavaHeapUsedBytes(): Long? = runCatching {
        val runtime = Runtime.getRuntime()
        (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)
    }.getOrNull()

    private fun readThermalCondition(): BratThermalCondition {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return BratThermalCondition.UNKNOWN
        }

        val powerManager =
            appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                ?: return BratThermalCondition.UNKNOWN

        return when (powerManager.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> BratThermalCondition.NOMINAL
            PowerManager.THERMAL_STATUS_LIGHT -> BratThermalCondition.LIGHT
            PowerManager.THERMAL_STATUS_MODERATE -> BratThermalCondition.MODERATE
            PowerManager.THERMAL_STATUS_SEVERE -> BratThermalCondition.SEVERE
            PowerManager.THERMAL_STATUS_CRITICAL -> BratThermalCondition.CRITICAL
            PowerManager.THERMAL_STATUS_EMERGENCY -> BratThermalCondition.EMERGENCY
            PowerManager.THERMAL_STATUS_SHUTDOWN -> BratThermalCondition.SHUTDOWN
            else -> BratThermalCondition.UNKNOWN
        }
    }
}
