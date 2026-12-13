package com.bratai.assistant.graphics.core

/**
 * Coordinates the host Activity and render-surface lifecycle.
 *
 * This class is deliberately platform-neutral: Android callbacks update its inputs,
 * while the host remains responsible for posting/removing the actual frame callback.
 * All methods are expected to be called serially on the host/UI thread.
 */
class GraphicsRuntimeLifecycleCoordinator {
    private var activityResumed = false
    private var surfaceReady = false
    private var shutdown = false
    private var frameCallbackPending = false

    val canRender: Boolean
        get() = activityResumed && surfaceReady && !shutdown

    val hasPendingFrameCallback: Boolean
        get() = frameCallbackPending

    fun onActivityResumed() {
        check(!shutdown) { "A shut down graphics runtime cannot resume" }
        activityResumed = true
    }

    fun onActivityPaused() {
        activityResumed = false
        cancelFrameCallback()
    }

    fun onSurfaceReady() {
        check(!shutdown) { "A shut down graphics runtime cannot attach a surface" }
        surfaceReady = true
    }

    fun onSurfaceUnavailable() {
        surfaceReady = false
        cancelFrameCallback()
    }

    fun onShutdown() {
        shutdown = true
        activityResumed = false
        surfaceReady = false
        cancelFrameCallback()
    }

    /** Returns true only when the caller should post a new frame callback. */
    fun tryScheduleFrame(): Boolean {
        if (!canRender || frameCallbackPending) return false
        frameCallbackPending = true
        return true
    }

    /**
     * Marks a posted callback as delivered. False means it arrived after pause,
     * surface loss, or shutdown and must not render.
     */
    fun onFrameCallbackDelivered(): Boolean {
        frameCallbackPending = false
        return canRender
    }

    fun cancelFrameCallback() {
        frameCallbackPending = false
    }
}
