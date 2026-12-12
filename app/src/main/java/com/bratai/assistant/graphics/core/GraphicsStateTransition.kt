package com.bratai.assistant.graphics.core

import kotlin.math.cos
import kotlin.math.PI

/**
 * State changes are parameter targets, not animation restarts.
 * A renderer samples the blend using the shared GraphicsFrameTime.
 */
class GraphicsStateTransition(
    initialState: AssistantVisualState = AssistantVisualState.IDLE,
    private val durationSeconds: Double = 0.42
) {
    private var fromState = initialState
    private var targetState = initialState
    private var transitionStartSeconds = 0.0

    init {
        require(durationSeconds > 0.0 && durationSeconds.isFinite())
    }

    fun setState(next: AssistantVisualState, elapsedSeconds: Double) {
        require(elapsedSeconds >= 0.0 && elapsedSeconds.isFinite())
        if (next == targetState) return

        // Sample the current transition before retargeting, avoiding a discontinuous reset.
        val current = sample(elapsedSeconds)
        fromState = if (current.progress >= 1.0) targetState else current.dominantState
        targetState = next
        transitionStartSeconds = elapsedSeconds
    }

    fun sample(elapsedSeconds: Double): TransitionSample {
        require(elapsedSeconds >= 0.0 && elapsedSeconds.isFinite())
        if (fromState == targetState) {
            return TransitionSample(fromState, targetState, 1.0, 1.0)
        }

        val linear = ((elapsedSeconds - transitionStartSeconds) / durationSeconds)
            .coerceIn(0.0, 1.0)
        val eased = 0.5 - 0.5 * cos(PI * linear)
        val dominant = if (eased < 0.5) fromState else targetState
        return TransitionSample(fromState, targetState, eased, linear, dominant)
    }
}

data class TransitionSample(
    val from: AssistantVisualState,
    val to: AssistantVisualState,
    val progress: Double,
    val linearProgress: Double,
    val dominantState: AssistantVisualState = to
)
