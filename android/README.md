# Roller Blind Control Glyph Toy

A Nothing Phone (3) Glyph Toy for controlling Dooya roller blinds via MQTT.

## Features

- **Glyph Matrix Display**: Shows blind position visually on the rear LED matrix
  - Vertical roller blind visualization: shade hangs from roller at top
  - Open (100%) = rolled up, just the roller bar visible at top
  - Closed (0%) = shade fully down, fills to bottom
  - Animated shade edge rolling up/down during movement (~40s full travel)
  - Pulsing standby icon when position is unknown
  - Error/disconnected icon when broker is unreachable
  
- **Glyph Button Control**:
  - Short press: Cycle through Glyph Toys (Nothing OS behavior)
  - Long press: Toggle blind control using smart logic:
    - If moving → STOP
    - If position < 50% → OPEN (roll up)
    - If position > 50% → CLOSE (roll down)
    - If position = 50% → OPEN
    - If position unknown → OPEN

- **In-App UI**: Simple status display and manual OPEN/STOP/CLOSE buttons

## Installation

### 1. Sideload the APK

1. Enable "Install unknown apps" for your file manager or browser in Android Settings
2. Transfer `curtain-glyph-debug.apk` to your phone
3. Open the APK and install

### 2. Configure MQTT Credentials

1. Open the Curtain Control app
2. Tap the settings icon (gear) in the top-right
3. Enter your MQTT credentials:
   - **Broker**: `se110229.ala.asia-southeast1.emqxsl.com` (pre-filled)
   - **Port**: `8883` (pre-filled)
   - **Username**: Your EMQX phone user
   - **Password**: Your EMQX phone password
4. Tap Save

### 3. Enable the Glyph Toy

1. In the app, tap "Open Glyph Toys Manager"
   - Or go to: Settings → Glyph Interface → Manage Glyph Toys
2. Enable "Curtain Control" in the list of available toys
3. Short-press the Glyph Button to cycle to the Curtain Control toy

## EMQX Phone User Setup

Create a dedicated MQTT user for the phone in [EMQX Cloud Console](https://cloud.emqx.com):

1. Go to your EMQX Cloud deployment
2. Navigate to Authentication & ACL → Authentication
3. Add a new user (e.g., username: `phone`)
4. Set ACL rules for this user:

```
# Required ACL permissions for the phone user:
# Subscribe to blind state topics
dooya/curtain/#    subscribe

# Publish to command topic
dooya/curtain/command    publish
```

Minimal ACL (restrictive):
- **Subscribe**: `dooya/curtain/#` (position, movement, availability)
- **Publish**: `dooya/curtain/command` (OPEN/STOP/CLOSE commands)

## MQTT Topics Used

| Topic | Direction | Payload | Description |
|-------|-----------|---------|-------------|
| `dooya/curtain/command` | Publish | `OPEN`, `STOP`, `CLOSE` | Send blind commands |
| `dooya/curtain/availability` | Subscribe | `online`, `offline` | ESP32 device status |
| `dooya/curtain/position` | Subscribe | `0`-`100` | Current position (%) |
| `dooya/curtain/position_known` | Subscribe | `true`, `false` | Position confidence |
| `dooya/curtain/movement` | Subscribe | `stopped`, `opening`, `closing` | Movement state |

## Battery Considerations

- The MQTT connection runs as a foreground service only while the toy is active
- When switching away from the Curtain Control toy, the service stops to save battery
- Reconnection is automatic when the toy is selected again

## Building from Source

Requires Android SDK 34 and JDK 17.

```bash
cd android

# Run unit tests
./gradlew test

# Build debug APK
./gradlew assembleDebug

# APK location: app/build/outputs/apk/debug/app-debug.apk
```

## Technical Notes

### Glyph Matrix SDK
- Uses Nothing's GlyphMatrix SDK 2.0
- Device identifier: `Glyph.DEVICE_23112` (Phone 3)
- Matrix size: 25x25 LEDs

### Roller Blind Visualization
- Shade area represents the blind material (lit LEDs)
- Roller bar always visible at top
- Bottom edge of shade indicates current position
- Opening: shade rolls up (edge moves up)
- Closing: shade rolls down (edge moves down)

### Security
- Credentials stored using Android EncryptedSharedPreferences
- TLS connection to EMQX broker (port 8883)
- Never commits or logs credentials

### What's Not Tested on Real Hardware
- Actual Glyph Matrix rendering (SDK requires Nothing Phone)
- Glyph Button event handling
- Real MQTT connection to the broker

The toggle logic, state parsing, and animation frame generation are covered by unit tests.

## License

Same as parent repository.
