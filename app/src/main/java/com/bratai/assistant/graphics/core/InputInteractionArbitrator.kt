package com.bratai.assistant.graphics.core

/**
 * Backend-neutral arbitration for a single-pointer gesture.
 *
 * The platform adapter supplies hit-test information and normalized pointer data.
 * This class decides whether the gesture resolves to an entity tap/contact or to
 * observer-camera orbit. It never mutates a camera or an entity.
 *
 * A drag that starts over the entity is intentionally allowed to become a camera
 * orbit once it crosses [dragThresholdPx]. This is the initial Graphics Lab policy:
 * stationary contact belongs to the entity; deliberate movement belongs to camera
 * navigation. Rich surface strokes will require a later interaction profile.
 */
class InputInteractionArbitrator(
    private val dragThresholdPx: Float = DEFAULT_DRAG_THRESHOLD_PX
) {
    init {
        require(dragThresholdPx.isFinite() && dragThresholdPx > 0f) {
            "Drag threshold must be finite and greater than zero"
        }
    }

    private var activePointerId: Int? = null
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var startedAtMillis = 0L
    private var startedOnEntity = false
    private var owner = GestureOwner.NONE

    fun onPointerDown(
        pointerId: Int,
        x: Float,
        y: Float,
        eventTimeMillis: Long,
        hitEntity: Boolean
    ) {
        require(x.isFinite() && y.isFinite()) { "Pointer coordinates must be finite" }
        require(eventTimeMillis >= 0L) { "Event time cannot be negative" }
        // A second pointer invalidates single-pointer arbitration. The platform's
        // multi-pointer recognizer owns the gesture (for example, pinch-to-zoom).
        if (activePointerId != null) {
            owner = GestureOwner.MULTI_POINTER
            return
        }
        activePointerId = pointerId
        startX = x
        startY = y
        lastX = x
        lastY = y
        startedAtMillis = eventTimeMillis
        startedOnEntity = hitEntity
        owner = GestureOwner.UNDECIDED
    }

    fun onPointerMove(
        pointerId: Int,
        x: Float,
        y: Float
    ): List<InputInteractionIntent> {
        if (pointerId != activePointerId || owner == GestureOwner.MULTI_POINTER ||
            owner == GestureOwner.NONE
        ) return emptyList()
        require(x.isFinite() && y.isFinite()) { "Pointer coordinates must be finite" }

        if (owner == GestureOwner.UNDECIDED) {
            val totalX = x - startX
            val totalY = y - startY
            if (totalX * totalX + totalY * totalY <= dragThresholdPx * dragThresholdPx) {
                return emptyList()
            }
            owner = GestureOwner.CAMERA_ORBIT
            lastX = x
            lastY = y
            return listOf(InputInteractionIntent.CameraOrbitDelta(totalX, totalY))
        }

        val deltaX = x - lastX
        val deltaY = y - lastY
        lastX = x
        lastY = y
        return if (deltaX == 0f && deltaY == 0f) {
            emptyList()
        } else {
            listOf(InputInteractionIntent.CameraOrbitDelta(deltaX, deltaY))
        }
    }

    fun onPointerUp(
        pointerId: Int,
        x: Float,
        y: Float,
        eventTimeMillis: Long
    ): List<InputInteractionIntent> {
        if (pointerId != activePointerId) return emptyList()
        require(x.isFinite() && y.isFinite()) { "Pointer coordinates must be finite" }
        require(eventTimeMillis >= startedAtMillis) {
            "Pointer event time cannot move backwards"
        }

        val result = if (owner == GestureOwner.UNDECIDED && startedOnEntity) {
            listOf(
                InputInteractionIntent.EntityContactTap(
                    screenX = x,
                    screenY = y,
                    durationMillis = eventTimeMillis - startedAtMillis
                )
            )
        } else {
            emptyList()
        }
        reset()
        return result
    }

    /** Clears ownership after ACTION_CANCEL, lifecycle interruption, or surface loss. */
    fun onCancel() {
        reset()
    }

    fun currentOwner(): GestureOwner = owner

    private fun reset() {
        activePointerId = null
        startedOnEntity = false
        owner = GestureOwner.NONE
    }

    companion object {
        const val DEFAULT_DRAG_THRESHOLD_PX = 12f
    }
}

enum class GestureOwner {
    NONE,
    UNDECIDED,
    ENTITY_CONTACT,
    CAMERA_ORBIT,
    MULTI_POINTER
}

/** Semantic intents emitted by arbitration; consumers decide what they mean. */
sealed class InputInteractionIntent {
    data class CameraOrbitDelta(
        val deltaX: Float,
        val deltaY: Float
    ) : InputInteractionIntent()

    data class EntityContactTap(
        val screenX: Float,
        val screenY: Float,
        val durationMillis: Long
    ) : InputInteractionIntent()
}
