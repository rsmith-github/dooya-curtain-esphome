package com.curtainglyph.model

/**
 * Pure function that determines what command to send based on the toggle rule:
 * - If curtains are currently moving, send STOP
 * - Otherwise, if position is below 50%, send OPEN
 * - If position is above 50%, send CLOSE  
 * - If position is exactly 50%, send OPEN
 * - If position is unknown, send OPEN
 *
 * This logic is kept pure and stateless for easy unit testing.
 */
object CurtainToggleLogic {

    /**
     * Determines the command to send when the user toggles the curtain control.
     *
     * @param state Current curtain state
     * @return The command to send
     */
    fun determineToggleCommand(state: CurtainState): CurtainCommand {
        // If moving, always stop first
        if (state.isMoving) {
            return CurtainCommand.STOP
        }

        // If position is unknown, default to OPEN
        val position = state.position
        if (!state.positionKnown || position == null) {
            return CurtainCommand.OPEN
        }

        // Position-based decision: 50% threshold
        return when {
            position < 50 -> CurtainCommand.OPEN
            position > 50 -> CurtainCommand.CLOSE
            else -> CurtainCommand.OPEN // exactly 50%, open
        }
    }
}
