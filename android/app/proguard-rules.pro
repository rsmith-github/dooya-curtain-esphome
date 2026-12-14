# ProGuard rules for Glyph Curtain

# Keep Nothing Glyph SDK classes
-keep class com.nothing.sdk.glyph.** { *; }

# Keep Paho MQTT classes
-keep class org.eclipse.paho.** { *; }
-keep class org.eclipse.paho.client.mqttv3.** { *; }

# Keep Kotlin metadata
-keepattributes *Annotation*, Signature, InnerClasses

# Keep data classes
-keep class com.dooya.glyphcurtain.mqtt.CurtainState { *; }
-keep class com.dooya.glyphcurtain.mqtt.CurtainState$Movement { *; }
