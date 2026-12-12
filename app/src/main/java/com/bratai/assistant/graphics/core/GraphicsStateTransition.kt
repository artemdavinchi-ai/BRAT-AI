package com.bratai.assistant.graphics.core

import kotlin.math.cos
import kotlin.math.PI

/**
 * State changes retarget a normalized blend of visual-state weights.
 * Retargeting samples the current blend, so rapid state changes remain continuous.
 */
class GraphicsStateTransition(
    initialState: AssistantVisualState = AssistantVisualState.IDLE,
    private val durationSeconds: Double = 0.42
) {
    private var fromWeights = oneHot(initialState)
    private var targetState = initialState
    private var transitionStartSeconds = 0.0

    init {
        require(durationSeconds > 0.0 && durationSeconds.isFinite())
    }

    fun setState(next: AssistantVisualState, elapsedSeconds: Double) {
        require(elapsedSeconds >= 0.0 && elapsedSeconds.isFinite())
        if (next == targetState) return

        fromWeights = sample(elapsedSeconds).weights
        targetState = next
        transitionStartSeconds = elapsedSeconds
    }

    fun sample(elapsedSeconds: Double): TransitionSample {
        require(elapsedSeconds >= 0.0 && elapsedSeconds.isFinite())
        val linear = ((elapsedSeconds - transitionStartSeconds) / durationSeconds)
            .coerceIn(0.0, 1.0)
        val eased = 0.5 - 0.5 * cos(PI * linear)
        val targetWeights = oneHot(targetState)
        val weights = AssistantVisualState.values().associateWith { state ->
            val start = fromWeights[state] ?: 0.0
            val end = targetWeights[state] ?: 0.0
            start + (end - start) * eased
        }
        return TransitionSample(weights, eased, linear)
    }

    private fun oneHot(state: AssistantVisualState): Map<AssistantVisualState, Double> =
        AssistantVisualState.values().associateWith { if (it == state) 1.0 else 0.0 }
}

data class TransitionSample(
    val weights: Map<AssistantVisualState, Double>,
    val progress: Double,
    val linearProgress: Double
) {
    init {
        require(progress in 0.0..1.0)
        require(linearProgress in 0.0..1.0)
    }
}
