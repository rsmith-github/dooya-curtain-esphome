package com.curtainglyph.model

/**
 * Represents the current state of the curtains.
 * Position is 0-100 where 0=closed (fully down), 100=open (rolled up).
 * Position may be unknown (null) until a full open/close cycle completes.
 */
data class CurtainState(
    val position: Int?,
    val positionKnown: Boolean,
    val movement: Movement,
    val online: Boolean,
    val isFresh: Boolean = false,          // True if received since last connect
    val lastUpdateMs: Long = 0L,           // Timestamp of last MQTT update
    val estimatedPosition: Int? = null,    // Animated estimate during movement (not from MQTT)
    val movementStartPosition: Int? = null // Position when movement started (for animation)
) {
    enum class Movement {
        STOPPED, OPENING, CLOSING
    }

    val isMoving: Boolean
        get() = movement != Movement.STOPPED
    
    /** Position to display - real if fresh, otherwise estimated during movement */
    val displayPosition: Int?
        get() = if (isFresh || !isMoving) position else estimatedPosition ?: position
    
    /** True if currently showing an estimate rather than real MQTT data */
    val isEstimated: Boolean
        get() = !isFresh && isMoving && estimatedPosition != null

    companion object {
        val UNKNOWN = CurtainState(
            position = null,
            positionKnown = false,
            movement = Movement.STOPPED,
            online = false,
            isFresh = false
        )

        fun parse(
            position: String?,
            positionKnown: String?,
            movement: String?,
            availability: String?,
            isFresh: Boolean = true,
            timestamp: Long = System.currentTimeMillis()
        ): CurtainState {
            return CurtainState(
                position = position?.toIntOrNull(),
                positionKnown = positionKnown == "true",
                movement = when (movement?.lowercase()) {
                    "opening" -> Movement.OPENING
                    "closing" -> Movement.CLOSING
                    else -> Movement.STOPPED
                },
                online = availability == "online",
                isFresh = isFresh,
                lastUpdateMs = timestamp
            )
        }
    }
    
    /** Create a copy with updated estimated position for animation */
    fun withEstimate(estimated: Int, startPosition: Int?): CurtainState {
        return copy(
            estimatedPosition = estimated,
            movementStartPosition = startPosition ?: movementStartPosition
        )
    }
    
    /** Mark state as stale (not fresh) */
    fun markStale(): CurtainState {
        return copy(isFresh = false)
    }
}

/**
 * Commands that can be sent to control the curtains.
 */
enum class CurtainCommand(val payload: String) {
    OPEN("OPEN"),
    STOP("STOP"),
    CLOSE("CLOSE")
}
