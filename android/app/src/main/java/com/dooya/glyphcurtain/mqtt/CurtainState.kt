package com.dooya.glyphcurtain.mqtt

/**
 * Represents the current state of the curtain.
 * Position is 0-100 (0 = fully closed, 100 = fully open).
 */
data class CurtainState(
    val deviceOnline: Boolean = false,
    val position: Int = 0,
    val positionKnown: Boolean = false,
    val movement: Movement = Movement.STOPPED,
    val movementStartMs: Long? = null
) {
    enum class Movement {
        STOPPED,
        OPENING,
        CLOSING;
        
        companion object {
            fun fromString(value: String): Movement = when (value.lowercase()) {
                MqttTopics.MOVEMENT_OPENING -> OPENING
                MqttTopics.MOVEMENT_CLOSING -> CLOSING
                else -> STOPPED
            }
        }
    }
    
    /**
     * Determines what command to send on a toggle action.
     * - If currently moving: STOP
     * - If position is unknown: OPEN (conservative default to let light in)
     * - If mostly closed (position <= 20%): OPEN
     * - Otherwise: CLOSE
     */
    fun getToggleCommand(): String = when {
        movement != Movement.STOPPED -> MqttTopics.CMD_STOP
        !positionKnown -> MqttTopics.CMD_OPEN
        position <= 20 -> MqttTopics.CMD_OPEN
        else -> MqttTopics.CMD_CLOSE
    }
    
    /**
     * Whether the curtain is considered "mostly closed" for display purposes.
     */
    val isMostlyClosed: Boolean
        get() = !positionKnown || position <= 20
    
    /**
     * Whether the curtain is currently in motion.
     */
    val isMoving: Boolean
        get() = movement != Movement.STOPPED
}
