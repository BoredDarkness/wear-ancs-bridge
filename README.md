# wear-ancs-bridge

![CI](https://github.com/BoredDarkness/wear-ancs-bridge/actions/workflows/ci.yml/badge.svg)

iPhone notifications on a Wear OS watch (Pixel Watch), without any app on the iPhone.

The watch connects to the iPhone as a regular Bluetooth LE accessory and uses
**ANCS** (Apple Notification Center Service). Garmin and other third-party watches
use the same public Apple protocol.

> **Status:** work in progress. The protocol layer is finished and covered by tests.
> The Wear OS app builds in CI but has not been tested on real hardware yet.

## Features

- iPhone notifications shown on the watch: app, title and message text
- Accept / decline actions (for example, for incoming calls) sent back to the iPhone
- Notifications on the watch disappear when they are dismissed on the iPhone
- Status screen on the watch with a live connection log

## How it works

```
 iPhone (GATT server: ANCS)                 Pixel Watch (GATT client)
 ──────────────────────────                 ─────────────────────────
 Notification Source ── 8-byte event ─────▶ NotificationSourceEvent.parse()
 Control Point       ◀─ "give me title" ─── ControlPointCommands
 Data Source         ── fragments ────────▶ DataSourceAssembler ─▶ watch notification
```

1. The watch advertises with the ANCS service-solicitation UUID, so it shows up in
   iPhone → Settings → Bluetooth.
2. The iPhone connects and the devices pair. ANCS is available only after pairing.
3. The watch subscribes to the Notification Source and Data Source characteristics.
4. For each new notification the watch requests its attributes (app, title, message,
   action labels) and shows a local notification.
5. Accept / decline buttons write a Perform Notification Action command to the Control Point.

On the link layer the watch is a *peripheral* (it advertises and the iPhone connects).
For GATT it is a *client* of the iPhone's ANCS server.

## Project structure

| Module | Status | Description |
|---|---|---|
| `protocol` | ✅ Done | Pure Kotlin, no Android: packet parser, command builders, fragment reassembly |
| `wear` | 🧪 Untested on hardware | Wear OS app: BLE advertising, GATT client, foreground service, Compose UI |

```
wear/src/main/kotlin/.../wear/
├── AncsService.kt            # Foreground service: advertising, link events, pairing
├── AncsClient.kt             # GATT client for ANCS: subscriptions, requests, responses
├── GattOperationQueue.kt     # One GATT operation at a time
├── NotificationPresenter.kt  # iPhone notification → watch notification
├── BridgeState.kt            # Status and log shared with the UI
└── MainActivity.kt           # Compose for Wear OS screen
```

## Requirements

- Wear OS 4 or newer (API 33+), tested target: Pixel Watch
- iPhone with Bluetooth on
- JDK 17 and Android SDK 35 to build from source

## Installation

The watch must be set up once with an Android phone. After that the app runs standalone.

1. On the watch, enable developer options: Settings → System → About → tap
   **Build number** 7 times.
2. Enable **ADB debugging** and **Debug over Wi-Fi** in Settings → Developer options.
3. Download the APK from the latest [CI run](https://github.com/BoredDarkness/wear-ancs-bridge/actions)
   (artifact `wear-debug-apk`), or build it yourself:
   ```bash
   ./gradlew :wear:assembleDebug
   ```
4. Install it:
   ```bash
   adb connect <watch-ip>:<port>
   adb install wear/build/outputs/apk/debug/wear-debug.apk
   ```
5. Open **iPhone Bridge** on the watch, tap **Start** and grant the Bluetooth permissions.
6. On the iPhone, open Settings → Bluetooth, select the watch and confirm pairing.
7. Turn on **Share System Notifications** for the watch in the iPhone's Bluetooth device settings.

To remove the app: `adb uninstall io.github.boreddarkness.wearancs`.
The app does not modify system files or firmware.

## Testing

```bash
./gradlew :protocol:test
```

The `protocol` module runs on the JVM, so no device is needed. The tests cover:

- every field of Notification Source events, including unsigned little-endian UIDs and all flag bits
- byte-exact Control Point commands, checked against the ANCS specification
- responses split at **every possible** fragment size, down to 1 byte, which also splits
  multi-byte UTF-8 characters (Cyrillic, emoji)
- several responses in one packet, empty values, rejected requests and recovery after malformed data

CI runs on every push and pull request. It runs the tests, publishes HTML test and
JaCoCo coverage reports, and builds the debug APK.

## Known limitations

- Notifications that were already on the iPhone when the watch connected are skipped.
- The app name is taken from the bundle ID (`com.apple.MobileSMS` → `MobileSMS`).
  Real names via Get App Attributes are planned.
- The watch keeps its normal connection to its Android companion phone. Battery impact
  of a second Bluetooth link has not been measured yet.

## Roadmap

- [x] ANCS protocol layer, unit tests and CI
- [x] Wear OS app: advertising, pairing, subscriptions, notifications, actions
- [ ] Test on real hardware (Pixel Watch + iPhone)
- [ ] Real app names via Get App Attributes
- [ ] Media control via AMS (Apple Media Service)
- [ ] Automatic reconnection, per-app filters, battery measurements

## References

- [Apple Notification Center Service (ANCS) Specification](https://developer.apple.com/library/archive/documentation/CoreBluetooth/Reference/AppleNotificationCenterServiceSpecification/Introduction/Introduction.html)
- [Bluetooth LE on Android](https://developer.android.com/develop/connectivity/bluetooth/ble/ble-overview)

## License

[MIT](LICENSE)
