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
    fun retargetingSamplesCurrentBlendInsteadOfJumpingToNewStart() {
        val transition = GraphicsStateTransition()
        transition.setState(AssistantVisualState.LISTENING, 1.0)
        val beforeRetarget = transition.sample(1.2).progress

        transition.setState(AssistantVisualState.PROCESSING, 1.2)
        val afterRetarget = transition.sample(1.2).progress

        assertEquals(0.0, afterRetarget, 0.000001)
        assertTrue(beforeRetarget > 0.0)
        assertEquals(AssistantVisualState.LISTENING, transition.sample(1.2).from)
    }
}
