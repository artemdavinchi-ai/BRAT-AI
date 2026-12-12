package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class LivingOrbParametersTest {
    @Test
    fun defaultParameterSetIsCompleteAndBackendNeutral() {
        val parameters = LivingOrbParameters()

        assertNotNull(parameters.geometry)
        assertNotNull(parameters.liquid)
        assertNotNull(parameters.reflections)
        assertNotNull(parameters.glow)
        assertNotNull(parameters.motion)
        assertNotNull(parameters.atmosphere)
        assertNotNull(parameters.reactivity)
        assertEquals(0.88f, parameters.liquid.cavityOpenness, 0.0001f)
    }

    @Test
    fun hollowCenterHasExplicitProtectionFromGlow() {
        val parameters = LivingOrbParameters()

        assertEquals(0.88f, parameters.liquid.cavityOpenness, 0.0001f)
        assertEquals(0.92f, parameters.glow.cavityProtection, 0.0001f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun opacityOutsideNormalizedRangeIsRejected() {
        LiquidOpticsParameters(bodyOpacity = 1.2f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun nonFiniteReflectionPowerIsRejected() {
        ReflectionParameters(fresnelPower = Float.NaN)
    }
}
