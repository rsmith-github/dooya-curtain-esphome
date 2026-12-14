package com.dooya.glyphcurtain.mqtt

/**
 * MQTT topics for Dooya curtain control.
 * Based on the ESPHome firmware configuration.
 */
object MqttTopics {
    // Command topic (write-only)
    const val CURTAIN_COMMAND = "dooya/curtain/command"
    
    // State topics (read via subscription)
    const val CURTAIN_AVAILABILITY = "dooya/curtain/availability"
    const val CURTAIN_POSITION = "dooya/curtain/position"
    const val CURTAIN_POSITION_KNOWN = "dooya/curtain/position_known"
    const val CURTAIN_MOVEMENT = "dooya/curtain/movement"
    const val CURTAIN_MOVEMENT_START_MS = "dooya/curtain/movement_start_ms"
    
    // Wildcard subscription to stay under EMQX 10-sub limit
    const val CURTAIN_WILDCARD = "dooya/curtain/#"
    
    // Command payloads
    const val CMD_OPEN = "OPEN"
    const val CMD_STOP = "STOP"
    const val CMD_CLOSE = "CLOSE"
    
    // Availability payloads
    const val AVAILABILITY_ONLINE = "online"
    const val AVAILABILITY_OFFLINE = "offline"
    
    // Movement state payloads
    const val MOVEMENT_STOPPED = "stopped"
    const val MOVEMENT_OPENING = "opening"
    const val MOVEMENT_CLOSING = "closing"
    
    // Position known payloads
    const val POSITION_KNOWN_TRUE = "true"
    const val POSITION_KNOWN_FALSE = "false"
}
