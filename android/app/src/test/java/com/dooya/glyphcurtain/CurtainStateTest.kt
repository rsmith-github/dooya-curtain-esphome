package com.dooya.glyphcurtain

import com.dooya.glyphcurtain.mqtt.CurtainState
import com.dooya.glyphcurtain.mqtt.MqttTopics
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests for CurtainState toggle logic and payload parsing.
 */
class CurtainStateTest {
    
    // ======== Toggle Command Tests ========
    
    @Test
    fun `toggle while moving should return STOP`() {
        val state = CurtainState(
            movement = CurtainState.Movement.OPENING,
            position = 50,
            positionKnown = true
        )
        assertEquals(MqttTopics.CMD_STOP, state.getToggleCommand())
    }
    
    @Test
    fun `toggle while closing should return STOP`() {
        val state = CurtainState(
            movement = CurtainState.Movement.CLOSING,
            position = 30,
            positionKnown = true
        )
        assertEquals(MqttTopics.CMD_STOP, state.getToggleCommand())
    }
    
    @Test
    fun `toggle with unknown position should return OPEN`() {
        val state = CurtainState(
            movement = CurtainState.Movement.STOPPED,
            position = 0,
            positionKnown = false
        )
        assertEquals(MqttTopics.CMD_OPEN, state.getToggleCommand())
    }
    
    @Test
    fun `toggle when fully closed should return OPEN`() {
        val state = CurtainState(
            movement = CurtainState.Movement.STOPPED,
            position = 0,
            positionKnown = true
        )
        assertEquals(MqttTopics.CMD_OPEN, state.getToggleCommand())
    }
    
    @Test
    fun `toggle when mostly closed (20%) should return OPEN`() {
        val state = CurtainState(
            movement = CurtainState.Movement.STOPPED,
            position = 20,
            positionKnown = true
        )
        assertEquals(MqttTopics.CMD_OPEN, state.getToggleCommand())
    }
    
    @Test
    fun `toggle when partially open (21%) should return CLOSE`() {
        val state = CurtainState(
            movement = CurtainState.Movement.STOPPED,
            position = 21,
            positionKnown = true
        )
        assertEquals(MqttTopics.CMD_CLOSE, state.getToggleCommand())
    }
    
    @Test
    fun `toggle when fully open should return CLOSE`() {
        val state = CurtainState(
            movement = CurtainState.Movement.STOPPED,
            position = 100,
            positionKnown = true
        )
        assertEquals(MqttTopics.CMD_CLOSE, state.getToggleCommand())
    }
    
    @Test
    fun `toggle when half open should return CLOSE`() {
        val state = CurtainState(
            movement = CurtainState.Movement.STOPPED,
            position = 50,
            positionKnown = true
        )
        assertEquals(MqttTopics.CMD_CLOSE, state.getToggleCommand())
    }
    
    // ======== Movement Parsing Tests ========
    
    @Test
    fun `parse movement stopped`() {
        assertEquals(
            CurtainState.Movement.STOPPED,
            CurtainState.Movement.fromString("stopped")
        )
    }
    
    @Test
    fun `parse movement opening`() {
        assertEquals(
            CurtainState.Movement.OPENING,
            CurtainState.Movement.fromString("opening")
        )
    }
    
    @Test
    fun `parse movement closing`() {
        assertEquals(
            CurtainState.Movement.CLOSING,
            CurtainState.Movement.fromString("closing")
        )
    }
    
    @Test
    fun `parse unknown movement defaults to stopped`() {
        assertEquals(
            CurtainState.Movement.STOPPED,
            CurtainState.Movement.fromString("unknown")
        )
    }
    
    @Test
    fun `parse movement case insensitive`() {
        assertEquals(
            CurtainState.Movement.OPENING,
            CurtainState.Movement.fromString("OPENING")
        )
        assertEquals(
            CurtainState.Movement.CLOSING,
            CurtainState.Movement.fromString("Closing")
        )
    }
    
    // ======== State Property Tests ========
    
    @Test
    fun `isMostlyClosed when position unknown`() {
        val state = CurtainState(positionKnown = false, position = 50)
        assertTrue(state.isMostlyClosed)
    }
    
    @Test
    fun `isMostlyClosed when position is 0`() {
        val state = CurtainState(positionKnown = true, position = 0)
        assertTrue(state.isMostlyClosed)
    }
    
    @Test
    fun `isMostlyClosed when position is 20`() {
        val state = CurtainState(positionKnown = true, position = 20)
        assertTrue(state.isMostlyClosed)
    }
    
    @Test
    fun `not isMostlyClosed when position is 21`() {
        val state = CurtainState(positionKnown = true, position = 21)
        assertFalse(state.isMostlyClosed)
    }
    
    @Test
    fun `isMoving when opening`() {
        val state = CurtainState(movement = CurtainState.Movement.OPENING)
        assertTrue(state.isMoving)
    }
    
    @Test
    fun `isMoving when closing`() {
        val state = CurtainState(movement = CurtainState.Movement.CLOSING)
        assertTrue(state.isMoving)
    }
    
    @Test
    fun `not isMoving when stopped`() {
        val state = CurtainState(movement = CurtainState.Movement.STOPPED)
        assertFalse(state.isMoving)
    }
    
    // ======== Default State Tests ========
    
    @Test
    fun `default state values`() {
        val state = CurtainState()
        assertFalse(state.deviceOnline)
        assertEquals(0, state.position)
        assertFalse(state.positionKnown)
        assertEquals(CurtainState.Movement.STOPPED, state.movement)
        assertNull(state.movementStartMs)
    }
}
