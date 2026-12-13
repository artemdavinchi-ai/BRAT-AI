package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphicsFramePacketViewportTest {
    @Test
    fun framePacketResolvesOrbViewportInsideSystemSafeArea() {
        val viewport = ViewportSize(widthPx = 1080, heightPx = 2400, density = 3f)
        val insets = InsetsPx(left = 24, top = 96, right = 24, bottom = 132)
        val packet = GraphicsFramePacket(
            time = GraphicsFrameTime(0.0, 0.0, 0),
            visualState = GraphicsStateSnapshot(),
            viewport = viewport,
            safeInsets = insets,
            objects = emptyList()
        )

        val expected = OrbViewportLayoutResolver.resolve(viewport, insets)
        assertEquals(expected, packet.orbViewport)
        assertTrue(packet.orbViewport.leftPx >= insets.left)
        assertTrue(packet.orbViewport.topPx >= insets.top)
        assertTrue(packet.orbViewport.leftPx + packet.orbViewport.widthPx <=
            viewport.widthPx - insets.right + 0.001f)
        assertTrue(packet.orbViewport.topPx + packet.orbViewport.heightPx <=
            viewport.heightPx - insets.bottom + 0.001f)
        assertEquals(packet.orbViewport.widthPx, packet.orbViewport.heightPx, 0.001f)
    }

    @Test
    fun changedSafeInsetsProduceANewResolvedOrbViewport() {
        val viewport = ViewportSize(widthPx = 1080, heightPx = 2400)
        val first = GraphicsFramePacket(
            time = GraphicsFrameTime(0.0, 0.0, 0),
            visualState = GraphicsStateSnapshot(),
            viewport = viewport,
            safeInsets = InsetsPx(top = 80, bottom = 100),
            objects = emptyList()
        )
        val second = GraphicsFramePacket(
            time = GraphicsFrameTime(0.016, 0.016, 1),
            visualState = GraphicsStateSnapshot(),
            viewport = viewport,
            safeInsets = InsetsPx(top = 180, bottom = 240),
            objects = emptyList()
        )

        assertTrue(first.orbViewport != second.orbViewport)
        assertTrue(second.orbViewport.topPx >= 180f)
        assertTrue(second.orbViewport.topPx + second.orbViewport.heightPx <= 2160f + 0.001f)
    }
}
