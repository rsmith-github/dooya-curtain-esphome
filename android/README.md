# Glyph Curtain - Nothing Phone (3) Curtain Control

A Nothing Phone (3) Glyph Toy for controlling Dooya curtains via MQTT.

## Features

- **Glyph Toy**: Register as a Glyph Toy selectable from the Glyph Button carousel
- **Long Press Toggle**: Long press the Glyph Button to toggle curtains:
  - If currently moving → STOP
  - If position is unknown → OPEN (conservative default to let light in)
  - If mostly closed (≤20%) → OPEN
  - Otherwise → CLOSE
- **Glyph Matrix Animations**:
  - Two curtain panels with gap proportional to openness
  - Animated panels sliding apart/together during movement (~40s full travel)
  - Pulsing standby effect when position is unknown
  - Brief confirmation flash on press
  - X pattern when disconnected/error
- **Phone UI**: Simple status display with OPEN/STOP/CLOSE buttons for testing
- **Secure Credentials**: MQTT credentials stored with EncryptedSharedPreferences

## Requirements

- Nothing Phone (3) with Glyph Matrix support
- System version 20250801 or later (for Glyph Toys)
- EMQX Cloud account with the Dooya curtain system configured

## Installation

### Sideloading the APK

1. Download the debug APK from the CI artifacts or build it yourself
2. Enable "Install unknown apps" for your file manager in Android settings
3. Open the APK and tap "Install"
4. Open the app and configure your MQTT credentials

### Building from Source

```bash
cd android
./gradlew assembleDebug
# APK will be at app/build/outputs/apk/debug/app-debug.apk
```

### Running Tests

```bash
./gradlew test
```

## MQTT Configuration

### Broker Details

The app is pre-configured for the Dooya curtain system's EMQX Cloud broker:

- **Host**: `se110229.ala.asia-southeast1.emqxsl.com`
- **Port**: `8883` (TLS)

### Creating an MQTT User

1. Log in to your EMQX Cloud console
2. Go to **Authentication** > **Built-in Database**
3. Create a new user for your phone

### Required ACL Permissions

The phone MQTT user needs these permissions:

```
# Publish - send commands
Topic: dooya/curtain/command
Action: Publish

# Subscribe - receive state updates (uses wildcard to stay under 10-sub limit)
Topic: dooya/curtain/#
Action: Subscribe
```

Recommended ACL rules in EMQX:
```
{allow, {user, "phone-user"}, publish, ["dooya/curtain/command"]}.
{allow, {user, "phone-user"}, subscribe, ["dooya/curtain/#"]}.
{deny, {user, "phone-user"}, all, ["#"]}.
```

## Enabling the Glyph Toy

After installing and configuring credentials:

1. Open the app settings and tap **"Open Glyph Toys Manager"**
   - Or manually: Settings > Glyph Interface > Glyph Toys
2. Find "Curtain Control" in the list of available toys
3. Enable it to add it to your toy carousel

### Using the Toy

1. **Short press** the Glyph Button to cycle through toys until "Curtain Control" is selected
2. **Long press** the Glyph Button to toggle the curtains
3. Watch the Glyph Matrix display the current curtain state

## MQTT Topics

The app uses these topics (matching the ESPHome firmware):

| Topic | Direction | Payload |
|-------|-----------|---------|
| `dooya/curtain/command` | Publish | `OPEN`, `STOP`, `CLOSE` |
| `dooya/curtain/availability` | Subscribe | `online`, `offline` |
| `dooya/curtain/position` | Subscribe | `0`-`100` |
| `dooya/curtain/position_known` | Subscribe | `true`, `false` |
| `dooya/curtain/movement` | Subscribe | `stopped`, `opening`, `closing` |
| `dooya/curtain/movement_start_ms` | Subscribe | timestamp (ms) |

The app subscribes using `dooya/curtain/#` wildcard to stay under EMQX Serverless's 10-subscription limit.

## Battery Considerations

The app only maintains an MQTT connection while:
- The Glyph Toy is actively selected, OR
- The phone app is in the foreground

When deselected/backgrounded, the connection is closed to conserve battery.

## Architecture

```
com.dooya.glyphcurtain/
├── GlyphCurtainApp.kt         # Application class
├── mqtt/
│   ├── CurtainMqttClient.kt   # MQTT connection and state handling
│   ├── CurtainState.kt        # State model with toggle logic
│   ├── MqttCredentials.kt     # Encrypted credential storage
│   └── MqttTopics.kt          # Topic constants
├── glyph/
│   ├── CurtainGlyphToyService.kt  # Glyph Toy service
│   └── GlyphAnimations.kt         # Matrix frame generation
└── ui/
    ├── MainActivity.kt            # Main phone UI
    ├── SettingsActivity.kt        # Credential configuration
    └── CurtainVisualizationView.kt # Custom curtain view
```

## Untested Features

This app was developed without access to real Nothing Phone (3) hardware. The following features have not been verified on device:

- **Glyph Matrix rendering**: The 25x25 bitmap animations have not been tested on the actual Glyph Matrix hardware
- **Glyph Button events**: Long press detection via `GlyphToy.EVENT_CHANGE` is based on SDK documentation
- **Toy service lifecycle**: The `onBind`/`onUnbind` lifecycle and `Messenger` setup follow SDK examples
- **GlyphMatrixManager callbacks**: The `onServiceConnected` callback timing has not been verified

The MQTT connection logic, toggle decision logic, and state parsing are covered by unit tests.

## Troubleshooting

### Toy not appearing in Glyph Toys Manager

1. Ensure the app is installed (not just copied)
2. Restart the Glyph Interface service: Settings > Apps > Glyph Interface > Force Stop
3. Reboot the phone

### Connection fails

1. Check your network connection
2. Verify MQTT credentials in the app settings
3. Ensure your EMQX user has the correct ACL permissions
4. Check if the ESP32 device is online

### Position always shows "Unknown"

The curtain position is only known with confidence after:
- A full OPEN command completes (40 seconds), OR
- A full CLOSE command completes (40 seconds), OR
- A STOP after moving from a known position

## License

MIT License - see the main repository LICENSE file.

## Credits

- [Nothing Glyph Matrix Developer Kit](https://github.com/Nothing-Developer-Programme/GlyphMatrix-Developer-Kit)
- [Eclipse Paho MQTT](https://www.eclipse.org/paho/)
