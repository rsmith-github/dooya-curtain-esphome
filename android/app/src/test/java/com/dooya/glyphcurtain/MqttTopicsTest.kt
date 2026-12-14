package com.dooya.glyphcurtain

import com.dooya.glyphcurtain.mqtt.MqttTopics
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests for MQTT topic constants.
 * Ensures topics match the ESPHome firmware configuration.
 */
class MqttTopicsTest {
    
    @Test
    fun `command topic matches firmware`() {
        assertEquals("dooya/curtain/command", MqttTopics.CURTAIN_COMMAND)
    }
    
    @Test
    fun `availability topic matches firmware`() {
        assertEquals("dooya/curtain/availability", MqttTopics.CURTAIN_AVAILABILITY)
    }
    
    @Test
    fun `position topic matches firmware`() {
        assertEquals("dooya/curtain/position", MqttTopics.CURTAIN_POSITION)
    }
    
    @Test
    fun `position known topic matches firmware`() {
        assertEquals("dooya/curtain/position_known", MqttTopics.CURTAIN_POSITION_KNOWN)
    }
    
    @Test
    fun `movement topic matches firmware`() {
        assertEquals("dooya/curtain/movement", MqttTopics.CURTAIN_MOVEMENT)
    }
    
    @Test
    fun `wildcard subscription covers all state topics`() {
        val wildcard = MqttTopics.CURTAIN_WILDCARD
        
        // Verify wildcard pattern
        assertEquals("dooya/curtain/#", wildcard)
        
        // All state topics should be under dooya/curtain/
        assertTrue(MqttTopics.CURTAIN_AVAILABILITY.startsWith("dooya/curtain/"))
        assertTrue(MqttTopics.CURTAIN_POSITION.startsWith("dooya/curtain/"))
        assertTrue(MqttTopics.CURTAIN_POSITION_KNOWN.startsWith("dooya/curtain/"))
        assertTrue(MqttTopics.CURTAIN_MOVEMENT.startsWith("dooya/curtain/"))
        assertTrue(MqttTopics.CURTAIN_MOVEMENT_START_MS.startsWith("dooya/curtain/"))
    }
    
    @Test
    fun `command payloads are uppercase`() {
        assertEquals("OPEN", MqttTopics.CMD_OPEN)
        assertEquals("STOP", MqttTopics.CMD_STOP)
        assertEquals("CLOSE", MqttTopics.CMD_CLOSE)
    }
    
    @Test
    fun `availability payloads match firmware`() {
        assertEquals("online", MqttTopics.AVAILABILITY_ONLINE)
        assertEquals("offline", MqttTopics.AVAILABILITY_OFFLINE)
    }
    
    @Test
    fun `movement payloads match firmware`() {
        assertEquals("stopped", MqttTopics.MOVEMENT_STOPPED)
        assertEquals("opening", MqttTopics.MOVEMENT_OPENING)
        assertEquals("closing", MqttTopics.MOVEMENT_CLOSING)
    }
    
    @Test
    fun `position known payloads match firmware`() {
        assertEquals("true", MqttTopics.POSITION_KNOWN_TRUE)
        assertEquals("false", MqttTopics.POSITION_KNOWN_FALSE)
    }
}
