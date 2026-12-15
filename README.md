# YaLa — Yet another Log app (Android)

Android companion to [YaLt](https://github.com/tymrek/yalt): tail remote logs over SSH in tabs over your WireGuard backnet, built with Kotlin, Jetpack Compose, and an embedded multiplexed SSH client.

## Features (v1)

- **One tab per source:** stream logs (`mode = "stream"`) with automatic reconnect + overlap deduplication (`--- reconnected ---` marker) or poll status commands (`mode = "every"`).
- **Desktop `yalt.toml` compatible:** import your existing `yalt.toml` directly via Android's file picker, or start from the built-in `vanityhost` 6-tab preset and edit in-app.
- **Multiplexed SSH over WireGuard:** opens a single SSH session shared across all tabs (`ChannelExec`, no PTY / `-T`, public-key auth only), checking Android's active VPN transport (`TRANSPORT_VPN`) with one-tap launch into the WireGuard app if down.
- **Hardware-backed key vault & strict host-key pinning:** Ed25519/OpenSSH private keys (and optional passphrases) are encrypted via Android Keystore (AES-256-GCM, `allowBackup="false"`). Unknown or changed SSH host keys prompt for explicit SHA-256 fingerprint verification before connecting.
- **YaLt visual & alert parity:** ANSI SGR colors, `(should be 0)` and `DEFCON`/`HONEY-OUT` keyword highlighting, amber unread counters, red alert tabs that clear on view and only re-trigger when the problem signature changes.
- **Mobile ergonomics:** dark monospace viewer, filter bar, follow-tail toggle, font size `A-`/`A+`, word-wrap toggle, and tap/long-press actions to copy lines, copy extracted IPs, open URLs, or multi-select lines.
- **Foreground-only lifecycle:** connects while the app is open and cleanly disconnects when backgrounded (rely on `defcon` Discord/ntfy for background paging).

## Setup on Your Phone

1. Install the debug APK (`adb install -r app/build/outputs/apk/debug/app-debug.apk`).
2. Ensure WireGuard is active on your phone (so the backnet IP is reachable).
3. Open **YaLa** → tap the **Settings** gear icon:
   - Tap **Import yalt.toml** (or tap **vanityhost preset** and set `ssh_host` to `viewer@<backnet-ip>`).
   - Tap **Import Key File** (or **Paste Key**) to store your read-only viewer Ed25519 private key in Android Keystore.
   - Tap **Save & Connect**.
4. On first connection, verify the server's SHA-256 SSH host-key fingerprint against `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub` and tap **Trust & Pin**.

## Building from Source

Requires JDK 17 and Android SDK 35:

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## License

Licensed under either of Apache License, Version 2.0 ([LICENSE-APACHE](LICENSE-APACHE)) or MIT
license ([LICENSE-MIT](LICENSE-MIT)) at your option.
