package com.curtainglyph.mqtt

/**
 * MQTT topic definitions for the curtain control system.
 * These match the ESPHome firmware configuration.
 */
object MqttTopics {
    // Command topic - publish OPEN/STOP/CLOSE commands here
    const val CURTAIN_COMMAND = "dooya/curtain/command"

    // State topics - subscribe to these for status updates
    const val CURTAIN_AVAILABILITY = "dooya/curtain/availability"
    const val CURTAIN_POSITION = "dooya/curtain/position"
    const val CURTAIN_POSITION_KNOWN = "dooya/curtain/position_known"
    const val CURTAIN_MOVEMENT = "dooya/curtain/movement"

    // Wildcard subscription to get all curtain state topics
    // Using a narrow wildcard to stay under EMQX's 10 subscription limit
    const val CURTAIN_STATE_WILDCARD = "dooya/curtain/#"

    // Default broker configuration
    const val DEFAULT_BROKER = "se110229.ala.asia-southeast1.emqxsl.com"
    const val DEFAULT_PORT = 8883
}
