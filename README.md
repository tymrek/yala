# YaLa — Yet another Log app (Android)

Android companion to [YaLt](https://github.com/tymrek/yalt): tail remote logs over SSH in tabs over your WireGuard backnet, built with Kotlin, Jetpack Compose, and an embedded multiplexed SSH client.

## Features (v1)

- **One tab per source:** stream logs (`mode = "stream"`) with automatic reconnect + overlap deduplication (`--- reconnected ---` marker) or poll status commands (`mode = "every"`).
- **QR code provisioning (zero file transfers):** scan a QR code from your workstation monitor using the included `tools/yala-qr` helper to import your `yalt.toml`, Ed25519 private key, and pinned server host key in a single offline scan — keys go straight from camera memory into Android Keystore without ever touching `/sdcard`.
- **Desktop `yalt.toml` compatible:** import via QR code or Android's file picker, or start from the built-in `vanityhost` 6-tab preset and edit in-app.
- **Multiplexed SSH over WireGuard:** opens a single SSH session shared across all tabs (`ChannelExec`, no PTY / `-T`, public-key auth only), checking Android's active VPN transport (`TRANSPORT_VPN`) with one-tap launch into the WireGuard app if down.
- **Hardware-backed key vault & strict host-key pinning:** Ed25519/OpenSSH private keys (and optional passphrases) are encrypted via Android Keystore (AES-256-GCM, `allowBackup="false"`). Unknown or changed SSH host keys prompt for explicit SHA-256 fingerprint verification before connecting.
- **YaLt visual & alert parity:** ANSI SGR colors, `(should be 0)` and `DEFCON`/`HONEY-OUT` keyword highlighting, amber unread counters, red alert tabs that clear on view and only re-trigger when the problem signature changes.
- **Mobile-first log real estate:** single slim 40 dp top row combining scrollable tabs with follow-tail (`↓`), collapsible filter (`🔍`), and overflow menu (`⋮` for connection status, font size, word wrap, reconnect, and settings), plus tap/long-press actions to copy lines, copy extracted IPs, open URLs, or multi-select lines.
- **Foreground-only lifecycle:** connects while the app is open and cleanly disconnects when backgrounded (rely on `defcon` Discord/ntfy for background paging).

## Quick Start

1. Install the debug APK (`adb install -r app/build/outputs/apk/debug/app-debug.apk`).
2. Ensure WireGuard is active on your phone (so the backnet IP is reachable).
3. On your workstation, display an all-in-one QR code in your terminal (requires `qrencode`):
   ```sh
   ./tools/yala-qr \
     --config ~/.config/yalt/yalt.toml \
     --ssh-host viewer@<backnet-ip> \
     --key ~/.ssh/yala_phone_ed25519 \
     --known-hosts ~/.ssh/known_hosts
   ```
   *(You can also generate separate `--config` and `--key` QRs, or pass `--png /tmp/yala.png`.)*
4. Open **YaLa** → tap **`⋮` → Settings** → tap **Scan QR (Config, Key, or Bundle)** and point at the QR code.
   *(If you didn't include `--known-hosts`, YaLa will prompt you on first connect to verify the server's SHA-256 fingerprint and tap **Trust & Pin**.)*

## Documentation

### User Documentation
- **[User Guide](docs/user-guide.md)** — installation, QR and file-picker provisioning, top-bar controls, alert badges, and line actions
- **[Configuration Reference](docs/configuration.md)** — `yalt.toml` schema, tab modes (`stream` / `every`), `tools/yala-qr` options, and desktop YaLt compatibility
- **[Troubleshooting](docs/troubleshooting.md)** — SSH authentication, passphrase, host-key mismatch, WireGuard VPN, QR scanning, and `defcon` / logmon notes
- **[Example Profile](docs/profiles/vanityhost.toml)** — 6-tab reference `yalt.toml` configuration

### Developer Documentation
- **[Architecture](docs/architecture.md)** — package layout, pure-JVM `core/`, multiplexed SSH + Android BouncyCastle Ed25519 setup, Android Keystore vault, `yala://v1/` QR protocol, and dependency licenses
- **[Development Guide](docs/development.md)** — portable JDK 17 / Android SDK 35 setup, building & testing, device debugging, release signing, CI, and contribution rules
- **[Security Policy](SECURITY.md)** — threat model and vulnerability reporting

## Building from Source

Requires JDK 17 and Android SDK 35 (see [docs/development.md](docs/development.md) for setup details):

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## License

Licensed under either of Apache License, Version 2.0 ([LICENSE-APACHE](LICENSE-APACHE)) or MIT
license ([LICENSE-MIT](LICENSE-MIT)) at your option.
