package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneComposerTest {
    private val composer = SceneComposer()

    @Test
    fun composesWorldTransformsAndPropagatesParentVisibility() {
        val parentId = SceneObjectId("parent")
        val childId = SceneObjectId("child")
        val packet = composer.compose(
            time = GraphicsFrameTime(1.0, 0.016, 60),
            visualState = GraphicsStateSnapshot(),
            viewport = ViewportSize(1080, 2400),
            nodes = listOf(
                SceneNode(
                    id = childId,
                    parentId = parentId,
                    localTransform = Transform3D(position = Vector3(0f, 2f, 0f))
                ),
                SceneNode(
                    id = parentId,
                    visible = false,
                    localTransform = Transform3D(position = Vector3(3f, 0f, 0f))
                )
            )
        )

        val child = packet.objects.single { it.id == childId }
        assertEquals(Vector3(3f, 2f, 0f), child.worldTransform.transformPoint(Vector3.ZERO))
        assertFalse(child.visible)
    }

    @Test
    fun objectsAreSortedByLayerThenRenderOrderThenStableId() {
        val packet = composer.compose(
            time = GraphicsFrameTime(0.0, 0.0, 0),
            visualState = GraphicsStateSnapshot(),
            viewport = ViewportSize(400, 800),
            nodes = listOf(
                SceneNode(SceneObjectId("z"), sceneLayer = SceneLayer.FOREGROUND, renderOrder = 1),
                SceneNode(SceneObjectId("b"), sceneLayer = SceneLayer.BACKGROUND, renderOrder = 2),
                SceneNode(SceneObjectId("a"), sceneLayer = SceneLayer.BACKGROUND, renderOrder = 2),
                SceneNode(SceneObjectId("c"), sceneLayer = SceneLayer.BACKGROUND, renderOrder = 1)
            )
        )

        assertEquals(listOf("c", "a", "b", "z"), packet.objects.map { it.id.value })
    }

    @Test
    fun orbParametersAreAttachedToMatchingObjectOnly() {
        val orbId = SceneObjectId("orb")
        val otherId = SceneObjectId("dust")
        val parameters = LivingOrbParameters()
        val packet = composer.compose(
            time = GraphicsFrameTime(0.0, 0.0, 0),
            visualState = GraphicsStateSnapshot(),
            viewport = ViewportSize(400, 800),
            nodes = listOf(SceneNode(orbId), SceneNode(otherId)),
            orbParametersById = mapOf(orbId to parameters)
        )

        assertNotNull(packet.objects.single { it.id == orbId }.orbParameters)
        assertTrue(packet.objects.single { it.id == otherId }.orbParameters == null)
    }

    @Test
    fun duplicateIdsAreRejectedByTransformResolution() {
        val id = SceneObjectId("duplicate")
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            composer.compose(
                time = GraphicsFrameTime(0.0, 0.0, 0),
                visualState = GraphicsStateSnapshot(),
                viewport = ViewportSize(400, 800),
                nodes = listOf(SceneNode(id), SceneNode(id))
            )
        }
    }
}
