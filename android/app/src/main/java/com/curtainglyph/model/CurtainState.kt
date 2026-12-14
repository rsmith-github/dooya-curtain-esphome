package com.curtainglyph.model

/**
 * Represents the current state of the curtains.
 * Position is 0-100 where 0=closed, 100=open.
 * Position may be unknown (null) until a full open/close cycle completes.
 */
data class CurtainState(
    val position: Int?,
    val positionKnown: Boolean,
    val movement: Movement,
    val online: Boolean
) {
    enum class Movement {
        STOPPED, OPENING, CLOSING
    }

    val isMoving: Boolean
        get() = movement != Movement.STOPPED

    companion object {
        val UNKNOWN = CurtainState(
            position = null,
            positionKnown = false,
            movement = Movement.STOPPED,
            online = false
        )

        fun parse(
            position: String?,
            positionKnown: String?,
            movement: String?,
            availability: String?
        ): CurtainState {
            return CurtainState(
                position = position?.toIntOrNull(),
                positionKnown = positionKnown == "true",
                movement = when (movement?.lowercase()) {
                    "opening" -> Movement.OPENING
                    "closing" -> Movement.CLOSING
                    else -> Movement.STOPPED
                },
                online = availability == "online"
            )
        }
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
