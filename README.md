# wear-ancs-bridge

![CI](https://github.com/BoredDarkness/wear-ancs-bridge/actions/workflows/ci.yml/badge.svg)

iPhone notifications on a Wear OS watch (Pixel Watch) — without a companion app on the iPhone.

The watch connects to the iPhone as a regular Bluetooth LE accessory and talks to
**ANCS** (Apple Notification Center Service), the same public protocol that Garmin and
other third-party watches use.

> Pet project, work in progress. The protocol layer is done and covered by tests;
> the Wear OS app is next.

## How it works

```
 iPhone (GATT server: ANCS)                 Pixel Watch (GATT client)
 ──────────────────────────                 ─────────────────────────
 Notification Source ── 8-byte event ─────▶ NotificationSourceEvent.parse()
 Control Point       ◀─ "give me title" ─── ControlPointCommands
 Data Source         ── fragments ────────▶ DataSourceAssembler ─▶ watch notification
```

1. The watch advertises with the ANCS service-solicitation UUID, so it shows up in iPhone → Settings → Bluetooth.
2. After pairing (bonding is required by ANCS), the watch subscribes to Notification Source and Data Source.
3. For every new notification it requests the attributes it needs (app, title, message) and shows them locally.
4. Accept / decline actions are sent back through the Control Point.

## Modules

| Module | Status | Description |
|---|---|---|
| `protocol` | ✅ done | Pure Kotlin (no Android): packet parser, command builders, fragment reassembly |
| `wear` | 🚧 planned | Wear OS app: BLE advertising, GATT client, foreground service, notifications |

## Testing

```bash
./gradlew :protocol:test
```

The `protocol` module is tested on the JVM, no device needed. The tests cover:

- parsing every field of Notification Source events, including unsigned little-endian UIDs and all flag bits;
- byte-exact Control Point commands checked against the ANCS spec;
- reassembly of responses split at **every possible** fragment size (down to 1 byte, which splits UTF-8 characters such as Cyrillic and emoji);
- several responses in one packet, empty values, and recovery after malformed data.

The HTML test and coverage (JaCoCo) reports are uploaded as artifacts on every CI run.

## Roadmap

- [x] ANCS protocol layer + unit tests + CI
- [ ] Spike: watch advertises, iPhone sees it, bonding succeeds
- [ ] Notifications on the watch (app + title)
- [ ] Full text and accept / decline actions
- [ ] Media control via AMS (Apple Media Service)
- [ ] Reconnection, per-app filters, battery measurements

## References

- [Apple Notification Center Service (ANCS) Specification](https://developer.apple.com/library/archive/documentation/CoreBluetooth/Reference/AppleNotificationCenterServiceSpecification/Introduction/Introduction.html)

## License

MIT
