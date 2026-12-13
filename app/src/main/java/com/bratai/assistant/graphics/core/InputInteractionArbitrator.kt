package com.bratai.assistant.graphics.core

/**
 * Backend-neutral arbitration for a single-pointer gesture.
 *
 * The initial ACTION_DOWN decides the gesture owner. A gesture that starts on
 * an entity remains captured by that entity until ACTION_UP / ACTION_CANCEL,
 * even when the pointer leaves the entity's rendered bounds. A gesture that
 * starts outside an entity may become a camera orbit after the drag threshold.
 *
 * This class only arbitrates ownership; it does not mutate a camera or entity.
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
    private var entityGestureMoved = false
    private var owner = GestureOwner.NONE
    private var ownerBeforeMultiPointer = GestureOwner.NONE

    fun onPointerDown(
        pointerId: Int,
        x: Float,
        y: Float,
        eventTimeMillis: Long,
        hitEntity: Boolean
    ) {
        require(x.isFinite() && y.isFinite()) { "Pointer coordinates must be finite" }
        require(eventTimeMillis >= 0L) { "Event time cannot be negative" }

        // A second pointer transfers the recognizer to the platform's
        // multi-pointer handling, but does not erase the original gesture owner.
        if (activePointerId != null) {
            if (owner != GestureOwner.MULTI_POINTER) {
                ownerBeforeMultiPointer = owner
            }
            owner = GestureOwner.MULTI_POINTER
            return
        }

        beginPointer(
            pointerId = pointerId,
            x = x,
            y = y,
            eventTimeMillis = eventTimeMillis,
            hitEntity = hitEntity,
            initialOwner = if (hitEntity) GestureOwner.ENTITY_CONTACT else GestureOwner.UNDECIDED
        )
    }

    /**
     * Continues the same logical gesture with the remaining pointer after a
     * multi-pointer gesture loses one finger. The original owner is preserved;
     * a gesture captured by an entity can never turn into camera navigation.
     */
    fun onPointerHandoff(
        pointerId: Int,
        x: Float,
        y: Float,
        eventTimeMillis: Long
    ) {
        if (owner != GestureOwner.MULTI_POINTER || activePointerId == null) return
        require(x.isFinite() && y.isFinite()) { "Pointer coordinates must be finite" }
        require(eventTimeMillis >= startedAtMillis) {
            "Pointer event time cannot move backwards"
        }

        val preservedOwner = ownerBeforeMultiPointer
        beginPointer(
            pointerId = pointerId,
            x = x,
            y = y,
            eventTimeMillis = eventTimeMillis,
            hitEntity = startedOnEntity,
            initialOwner = preservedOwner
        )
        // A handoff is not a fresh tap, even if the remaining pointer is still.
        entityGestureMoved = startedOnEntity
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

        if (owner == GestureOwner.ENTITY_CONTACT) {
            val totalX = x - startX
            val totalY = y - startY
            if (totalX * totalX + totalY * totalY > dragThresholdPx * dragThresholdPx) {
                entityGestureMoved = true
            }
            lastX = x
            lastY = y
            // Surface movement will be delivered to the entity interaction
            // system in a later stage. It must never be reinterpreted as orbit.
            return emptyList()
        }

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

        if (owner != GestureOwner.CAMERA_ORBIT) return emptyList()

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

        val result = if (owner == GestureOwner.ENTITY_CONTACT && !entityGestureMoved) {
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

    /** True while the active gesture originated on an entity, including multi-touch. */
    fun isEntityGestureCaptured(): Boolean = activePointerId != null && startedOnEntity

    private fun beginPointer(
        pointerId: Int,
        x: Float,
        y: Float,
        eventTimeMillis: Long,
        hitEntity: Boolean,
        initialOwner: GestureOwner
    ) {
        activePointerId = pointerId
        startX = x
        startY = y
        lastX = x
        lastY = y
        startedAtMillis = eventTimeMillis
        startedOnEntity = hitEntity
        entityGestureMoved = false
        owner = initialOwner
        ownerBeforeMultiPointer = initialOwner
    }

    private fun reset() {
        activePointerId = null
        startedOnEntity = false
        entityGestureMoved = false
        owner = GestureOwner.NONE
        ownerBeforeMultiPointer = GestureOwner.NONE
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
