package com.curtainglyph

import com.curtainglyph.model.CurtainCommand
import com.curtainglyph.model.CurtainState
import com.curtainglyph.model.CurtainToggleLogic
import org.junit.Test
import kotlin.test.assertEquals

/**
 * Unit tests for CurtainToggleLogic.determineToggleCommand()
 *
 * Toggle rule:
 * - If curtains are currently moving, send STOP
 * - If position is below 50%, send OPEN
 * - If position is above 50%, send CLOSE
 * - If position is exactly 50%, send OPEN
 * - If position is unknown, send OPEN
 */
class CurtainToggleLogicTest {

    @Test
    fun `when curtains are opening, should return STOP`() {
        val state = CurtainState(
            position = 30,
            positionKnown = true,
            movement = CurtainState.Movement.OPENING,
            online = true
        )
        assertEquals(CurtainCommand.STOP, CurtainToggleLogic.determineToggleCommand(state))
    }

    @Test
    fun `when curtains are closing, should return STOP`() {
        val state = CurtainState(
            position = 70,
            positionKnown = true,
            movement = CurtainState.Movement.CLOSING,
            online = true
        )
        assertEquals(CurtainCommand.STOP, CurtainToggleLogic.determineToggleCommand(state))
    }

    @Test
    fun `when position is 0 percent, should return OPEN`() {
        val state = CurtainState(
            position = 0,
            positionKnown = true,
            movement = CurtainState.Movement.STOPPED,
            online = true
        )
        assertEquals(CurtainCommand.OPEN, CurtainToggleLogic.determineToggleCommand(state))
    }

    @Test
    fun `when position is 49 percent, should return OPEN`() {
        val state = CurtainState(
            position = 49,
            positionKnown = true,
            movement = CurtainState.Movement.STOPPED,
            online = true
        )
        assertEquals(CurtainCommand.OPEN, CurtainToggleLogic.determineToggleCommand(state))
    }

    @Test
    fun `when position is exactly 50 percent, should return OPEN`() {
        val state = CurtainState(
            position = 50,
            positionKnown = true,
            movement = CurtainState.Movement.STOPPED,
            online = true
        )
        assertEquals(CurtainCommand.OPEN, CurtainToggleLogic.determineToggleCommand(state))
    }

    @Test
    fun `when position is 51 percent, should return CLOSE`() {
        val state = CurtainState(
            position = 51,
            positionKnown = true,
            movement = CurtainState.Movement.STOPPED,
            online = true
        )
        assertEquals(CurtainCommand.CLOSE, CurtainToggleLogic.determineToggleCommand(state))
    }

    @Test
    fun `when position is 100 percent, should return CLOSE`() {
        val state = CurtainState(
            position = 100,
            positionKnown = true,
            movement = CurtainState.Movement.STOPPED,
            online = true
        )
        assertEquals(CurtainCommand.CLOSE, CurtainToggleLogic.determineToggleCommand(state))
    }

    @Test
    fun `when position is unknown with positionKnown false, should return OPEN`() {
        val state = CurtainState(
            position = 50, // Position value is ignored when positionKnown is false
            positionKnown = false,
            movement = CurtainState.Movement.STOPPED,
            online = true
        )
        assertEquals(CurtainCommand.OPEN, CurtainToggleLogic.determineToggleCommand(state))
    }

    @Test
    fun `when position is null, should return OPEN`() {
        val state = CurtainState(
            position = null,
            positionKnown = false,
            movement = CurtainState.Movement.STOPPED,
            online = true
        )
        assertEquals(CurtainCommand.OPEN, CurtainToggleLogic.determineToggleCommand(state))
    }

    @Test
    fun `when device is offline but stopped, should still apply position logic`() {
        val state = CurtainState(
            position = 75,
            positionKnown = true,
            movement = CurtainState.Movement.STOPPED,
            online = false
        )
        assertEquals(CurtainCommand.CLOSE, CurtainToggleLogic.determineToggleCommand(state))
    }

    @Test
    fun `movement takes priority over position - opening at high position should STOP`() {
        val state = CurtainState(
            position = 90,
            positionKnown = true,
            movement = CurtainState.Movement.OPENING,
            online = true
        )
        assertEquals(CurtainCommand.STOP, CurtainToggleLogic.determineToggleCommand(state))
    }

    @Test
    fun `movement takes priority over position - closing at low position should STOP`() {
        val state = CurtainState(
            position = 10,
            positionKnown = true,
            movement = CurtainState.Movement.CLOSING,
            online = true
        )
        assertEquals(CurtainCommand.STOP, CurtainToggleLogic.determineToggleCommand(state))
    }
}
