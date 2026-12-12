package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Test

class GraphicsRendererContractTest {
    @Test
    fun capabilitiesDescribeBackendWithoutLeakingBackendTypes() {
        val value = GraphicsRendererCapabilities("test-backend", "1.0", 4096, 2, true, false, true)
        assertEquals("test-backend", value.backendId)
        assertEquals(4096, value.maxTextureSize)
        assertEquals(2, value.maxFramesInFlight)
    }

    @Test
    fun rendererFrameResultAcceptsCpuSubmissionMetrics() {
        val value = RendererFrameResult(RendererFrameStatus.RENDERED, 42L, 850_000L)
        assertEquals(RendererFrameStatus.RENDERED, value.status)
        assertEquals(42L, value.frameIndex)
        assertEquals(850_000L, value.cpuSubmissionNanos)
    }

    @Test(expected = IllegalArgumentException::class)
    fun capabilitiesRejectInvalidTextureLimit() {
        GraphicsRendererCapabilities("test", "1", 0, 1, false, false, false)
    }

    @Test(expected = IllegalArgumentException::class)
    fun initializationRejectsBlankApplicationName() {
        RendererInitialization(applicationName = " ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun frameResultRejectsNegativeSubmissionTime() {
        RendererFrameResult(RendererFrameStatus.RENDERED, 0L, -1L)
    }
}
