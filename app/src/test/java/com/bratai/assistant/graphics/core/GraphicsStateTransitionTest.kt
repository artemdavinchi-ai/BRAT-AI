package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphicsStateTransitionTest {
    @Test
    fun transitionStartsAtZeroAndCompletesAtOne() {
        val transition = GraphicsStateTransition()
        transition.setState(AssistantVisualState.LISTENING, 5.0)

        assertEquals(0.0, transition.sample(5.0).progress, 0.000001)
        assertEquals(1.0, transition.sample(5.42).progress, 0.000001)
    }

    @Test
    fun retargetingPreservesCurrentBlendWithoutAVisualJump() {
        val transition = GraphicsStateTransition()
        transition.setState(AssistantVisualState.LISTENING, 1.0)
        val beforeRetarget = transition.sample(1.2)

        transition.setState(AssistantVisualState.PROCESSING, 1.2)
        val afterRetarget = transition.sample(1.2)

        assertEquals(0.0, afterRetarget.progress, 0.000001)
        assertTrue(beforeRetarget.progress > 0.0)
        AssistantVisualState.values().forEach { state ->
            assertEquals(
                beforeRetarget.weights[state] ?: 0.0,
                afterRetarget.weights[state] ?: 0.0,
                0.000001
            )
        }
    }

    @Test
    fun stateWeightsRemainNormalizedDuringTransition() {
        val transition = GraphicsStateTransition()
        transition.setState(AssistantVisualState.LISTENING, 2.0)
        transition.setState(AssistantVisualState.PROCESSING, 2.15)

        listOf(2.15, 2.25, 2.4, 2.57).forEach { time ->
            val totalWeight = transition.sample(time).weights.values.sum()
            assertEquals(1.0, totalWeight, 0.000001)
        }
    }
}
