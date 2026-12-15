package com.curtainglyph

import com.curtainglyph.model.CurtainState
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit tests for CurtainState.parse() - payload parsing from MQTT messages.
 */
class CurtainStateParseTest {

    @Test
    fun `parse valid position`() {
        val state = CurtainState.parse(
            position = "75",
            positionKnown = "true",
            movement = "stopped",
            availability = "online"
        )
        assertEquals(75, state.position)
        assertTrue(state.positionKnown)
        assertEquals(CurtainState.Movement.STOPPED, state.movement)
        assertTrue(state.online)
        assertTrue(state.isFresh) // defaults to true
    }

    @Test
    fun `parse null position`() {
        val state = CurtainState.parse(
            position = null,
            positionKnown = "false",
            movement = "stopped",
            availability = "online"
        )
        assertNull(state.position)
        assertFalse(state.positionKnown)
    }

    @Test
    fun `parse invalid position string`() {
        val state = CurtainState.parse(
            position = "invalid",
            positionKnown = "true",
            movement = "stopped",
            availability = "online"
        )
        assertNull(state.position)
    }

    @Test
    fun `parse opening movement`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "opening",
            availability = "online"
        )
        assertEquals(CurtainState.Movement.OPENING, state.movement)
        assertTrue(state.isMoving)
    }

    @Test
    fun `parse closing movement`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "closing",
            availability = "online"
        )
        assertEquals(CurtainState.Movement.CLOSING, state.movement)
        assertTrue(state.isMoving)
    }

    @Test
    fun `parse stopped movement`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "stopped",
            availability = "online"
        )
        assertEquals(CurtainState.Movement.STOPPED, state.movement)
        assertFalse(state.isMoving)
    }

    @Test
    fun `parse unknown movement defaults to stopped`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "unknown_value",
            availability = "online"
        )
        assertEquals(CurtainState.Movement.STOPPED, state.movement)
    }

    @Test
    fun `parse null movement defaults to stopped`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = null,
            availability = "online"
        )
        assertEquals(CurtainState.Movement.STOPPED, state.movement)
    }

    @Test
    fun `parse online availability`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "stopped",
            availability = "online"
        )
        assertTrue(state.online)
    }

    @Test
    fun `parse offline availability`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "stopped",
            availability = "offline"
        )
        assertFalse(state.online)
    }

    @Test
    fun `parse null availability defaults to offline`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "stopped",
            availability = null
        )
        assertFalse(state.online)
    }

    @Test
    fun `movement parsing is case insensitive`() {
        val stateUpper = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "OPENING",
            availability = "online"
        )
        assertEquals(CurtainState.Movement.OPENING, stateUpper.movement)

        val stateMixed = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "Closing",
            availability = "online"
        )
        assertEquals(CurtainState.Movement.CLOSING, stateMixed.movement)
    }

    @Test
    fun `position 0 is valid closed position`() {
        val state = CurtainState.parse(
            position = "0",
            positionKnown = "true",
            movement = "stopped",
            availability = "online"
        )
        assertEquals(0, state.position)
    }

    @Test
    fun `position 100 is valid open position`() {
        val state = CurtainState.parse(
            position = "100",
            positionKnown = "true",
            movement = "stopped",
            availability = "online"
        )
        assertEquals(100, state.position)
    }

    // --- Fresh/Stale state tests ---

    @Test
    fun `isFresh defaults to true in parse`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "stopped",
            availability = "online"
        )
        assertTrue(state.isFresh)
    }

    @Test
    fun `isFresh can be set to false`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "stopped",
            availability = "online",
            isFresh = false
        )
        assertFalse(state.isFresh)
    }

    @Test
    fun `markStale sets isFresh to false`() {
        val fresh = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "stopped",
            availability = "online",
            isFresh = true
        )
        assertTrue(fresh.isFresh)
        
        val stale = fresh.markStale()
        assertFalse(stale.isFresh)
        // Other fields unchanged
        assertEquals(50, stale.position)
        assertTrue(stale.online)
    }

    // --- Estimated position tests ---

    @Test
    fun `displayPosition returns real position when fresh`() {
        val state = CurtainState.parse(
            position = "75",
            positionKnown = "true",
            movement = "stopped",
            availability = "online",
            isFresh = true
        )
        assertEquals(75, state.displayPosition)
        assertFalse(state.isEstimated)
    }

    @Test
    fun `displayPosition returns real position when stopped even if stale`() {
        val state = CurtainState.parse(
            position = "75",
            positionKnown = "true",
            movement = "stopped",
            availability = "online",
            isFresh = false
        )
        assertEquals(75, state.displayPosition)
        assertFalse(state.isEstimated)
    }

    @Test
    fun `displayPosition returns estimated position when stale and moving`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "opening",
            availability = "online",
            isFresh = false
        ).withEstimate(estimated = 65, startPosition = 50)
        
        assertEquals(65, state.displayPosition)
        assertTrue(state.isEstimated)
    }

    @Test
    fun `isEstimated is false when no estimate set`() {
        val state = CurtainState.parse(
            position = "50",
            positionKnown = "true",
            movement = "opening",
            availability = "online",
            isFresh = false
        )
        assertFalse(state.isEstimated)
        assertEquals(50, state.displayPosition) // falls back to real position
    }

    @Test
    fun `withEstimate preserves movement start position`() {
        val state = CurtainState.parse(
            position = "30",
            positionKnown = "true",
            movement = "opening",
            availability = "online"
        ).withEstimate(estimated = 45, startPosition = 30)
        
        assertEquals(30, state.movementStartPosition)
        assertEquals(45, state.estimatedPosition)
    }
}
