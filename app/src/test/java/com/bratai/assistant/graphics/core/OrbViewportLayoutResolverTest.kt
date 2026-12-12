package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbViewportLayoutResolverTest {
    @Test
    fun defaultLayoutUsesAreaTargetAndKeepsCircleInsideSafeViewport() {
        val viewport = ViewportSize(widthPx = 1080, heightPx = 2400, density = 3f)
        val insets = InsetsPx(left = 24, top = 90, right = 24, bottom = 120)
        val rect = OrbViewportLayoutResolver.resolve(viewport, insets)

        assertEquals(rect.widthPx, rect.heightPx, 0.001f)
        assertTrue(rect.leftPx >= insets.left)
        assertTrue(rect.topPx >= insets.top)
        assertTrue(rect.leftPx + rect.widthPx <= viewport.widthPx - insets.right + 0.001f)
        assertTrue(rect.topPx + rect.heightPx <= viewport.heightPx - insets.bottom + 0.001f)
    }

    @Test
    fun defaultOrbTargetIsTwentyThreePointFivePercentOfUsableScreenArea() {
        val viewport = ViewportSize(widthPx = 1080, heightPx = 2400)
        val insets = InsetsPx(left = 24, top = 90, right = 24, bottom = 120)
        val rect = OrbViewportLayoutResolver.resolve(viewport, insets)
        val usableArea = (viewport.widthPx - insets.left - insets.right).toDouble() *
            (viewport.heightPx - insets.top - insets.bottom).toDouble()
        val orbArea = Math.PI * rect.widthPx.toDouble() * rect.heightPx.toDouble() / 4.0
        assertEquals(0.235, orbArea / usableArea, 0.0005)
        assertEquals(0f, OrbLayoutRequest().preferredDiameterIncrease, 0f)
    }

    @Test
    fun anchorsAndOffsetsMoveOrbWithoutBreakingSafeBounds() {
        val viewport = ViewportSize(widthPx = 1000, heightPx = 1800)
        val request = OrbLayoutRequest(
            horizontalAnchor = ScreenAnchor.END,
            verticalAnchor = ScreenAnchor.START,
            offsetFractionX = 0.2f,
            offsetFractionY = -0.2f
        )
        val rect = OrbViewportLayoutResolver.resolve(viewport, request = request)
        assertTrue(rect.leftPx > 0f)
        assertTrue(rect.topPx > 0f)
        assertTrue(rect.leftPx + rect.widthPx <= viewport.widthPx)
        assertTrue(rect.topPx + rect.heightPx <= viewport.heightPx)
    }

    @Test
    fun tinyViewportClampsDiameterToAvailableSpace() {
        val viewport = ViewportSize(widthPx = 160, heightPx = 240)
        val rect = OrbViewportLayoutResolver.resolve(
            viewport,
            request = OrbLayoutRequest(minimumMarginFraction = 0.1f)
        )
        assertTrue(rect.widthPx <= 128.001f)
        assertEquals(rect.widthPx, rect.heightPx, 0.001f)
    }
}
