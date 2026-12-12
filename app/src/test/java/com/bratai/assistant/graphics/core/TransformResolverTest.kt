package com.bratai.assistant.graphics.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TransformResolverTest {
    private val resolver = TransformResolver()

    @Test
    fun parentAndChildTransformsComposeIntoWorldSpace() {
        val parent = SceneNode(
            id = SceneObjectId("parent"),
            localTransform = Transform3D(position = Vector3(10f, 0f, 0f))
        )
        val child = SceneNode(
            id = SceneObjectId("child"),
            parentId = parent.id,
            localTransform = Transform3D(position = Vector3(0f, 2f, 0f))
        )

        val world = resolver.resolve(listOf(child, parent))[child.id]!!
        assertEquals(Vector3(10f, 2f, 0f), world.transformPoint(Vector3.ZERO))
    }

    @Test
    fun rotationAndScaleAreAppliedToPoints() {
        val node = SceneNode(
            id = SceneObjectId("rotated"),
            localTransform = Transform3D(
                rotation = Quaternion(z = kotlin.math.sqrt(0.5f), w = kotlin.math.sqrt(0.5f)),
                scale = Vector3(2f, 2f, 2f)
            )
        )

        val point = resolver.resolve(listOf(node))[node.id]!!
            .transformPoint(Vector3(1f, 0f, 0f))
        assertEquals(0f, point.x, 0.0001f)
        assertEquals(2f, point.y, 0.0001f)
    }

    @Test
    fun missingParentIsRejected() {
        val child = SceneNode(
            id = SceneObjectId("child"),
            parentId = SceneObjectId("missing")
        )
        assertThrows(IllegalArgumentException::class.java) {
            resolver.resolve(listOf(child))
        }
    }

    @Test
    fun cyclesAreRejected() {
        val a = SceneNode(SceneObjectId("a"), parentId = SceneObjectId("b"))
        val b = SceneNode(SceneObjectId("b"), parentId = SceneObjectId("a"))
        assertThrows(IllegalStateException::class.java) {
            resolver.resolve(listOf(a, b))
        }
    }

    @Test
    fun duplicateIdsAreRejected() {
        val id = SceneObjectId("same")
        assertThrows(IllegalArgumentException::class.java) {
            resolver.resolve(listOf(SceneNode(id), SceneNode(id)))
        }
    }
}
