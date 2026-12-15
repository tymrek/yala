# YaLa Development Guide

This guide covers setting up the Android build environment (including a portable, no-`sudo` Linux setup), building APKs, running the unit test suite, testing on a device, signing release builds, and following repository conventions.

## Toolchain Requirements

| Component | Version |
|---|---|
| JDK | 17 (Temurin / OpenJDK 17) |
| Android `compileSdk` / `targetSdk` | 35 (Android 15) |
| Android `minSdk` | 26 (Android 8.0) |
| Android Build-Tools | 35.0.0 (optional 34.0.0) |
| Android Gradle Plugin (AGP) | 8.7.3 |
| Gradle | 8.11.1 (bundled via `./gradlew`) |
| Kotlin & Compose Compiler | 2.0.21 |
| Workstation QR helper (`tools/yala-qr`) | Python 3.8+ and `qrencode` |

## Portable Linux Toolchain Setup (No `sudo` Required)

You do not need Android Studio or root privileges to build and test YaLa. You can install a self-contained toolchain under `~/.local/android-toolchain`:

```sh
mkdir -p ~/.local/android-toolchain/sdk/cmdline-tools
```

1. **Install OpenJDK 17** (Eclipse Temurin Linux x64) into `~/.local/android-toolchain/jdk`.
2. **Install Android `commandlinetools`** into `~/.local/android-toolchain/sdk/cmdline-tools/latest`.
3. **Export environment variables:**
   ```sh
   export JAVA_HOME="$HOME/.local/android-toolchain/jdk"
   export ANDROID_HOME="$HOME/.local/android-toolchain/sdk"
   export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/35.0.0:$PATH"
   ```
4. **Accept licenses and install required SDK packages:**
   ```sh
   yes | sdkmanager --licenses
   sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
   ```

Verify the toolchain:

```sh
java -version
adb version
```

If you use Android Studio instead, open the repository root directly; Android Studio will download SDK 35 and sync Gradle 8.11.1 automatically.

## Building & Testing

Run all Gradle commands from the repository root using the bundled wrapper (`./gradlew`).

### Run JVM Unit Tests

```sh
./gradlew testDebugUnitTest
```

Unit tests run purely on the host JVM (no emulator or device required) and execute in a few seconds. The suite currently contains **18 tests** across 6 files in `app/src/test/java/io/github/tymrek/yala/core/`:

| Test Class | Coverage |
|---|---|
| `YaltConfigTest` | `yalt.toml` parsing, endpoint resolution, IPv6/port handling, unknown-key rejection, TOML round-trip |
| `ReconnectDeduperTest` | Overlap matching, `--- reconnected ---` marker emission, non-overlapping reconnects, backlog flush |
| `LogParserTest` | ANSI SGR colors, URL span overlays, `(should be 0)` & `DEFCON`/`HONEY-OUT` detection, `problemSignature`, IP/URL extraction |
| `SshCommandTest` | POSIX `shQuote` escaping, `stream` (`tail -F`, `journalctl`) and `every` command construction |
| `QrPayloadTest` | `yala://v1/` round-trip encoding/decoding, raw key / raw TOML auto-detection, host-key parsing, decompression/truncation error cases |
| `SshEd25519CryptoTest` | BouncyCastle `JSch.setConfig` Ed25519 keygen, unencrypted & passphrase-encrypted OpenSSH Ed25519 `KeyPair.load` + `decrypt` |

### Build a Debug APK

```sh
./gradlew assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`.

### Build a Release APK (Minified + Resource-Shrunk)

```sh
./gradlew assembleRelease
```

Output: `app/build/outputs/apk/release/app-release-unsigned.apk`.

Release builds enable R8 minification (`isMinifyEnabled = true`) and resource shrinking (`isShrinkResources = true`) using `app/proguard-rules.pro`.

> **Important:** JSch loads KEX, cipher, and signature algorithms reflectively by class name (including `com.jcraft.jsch.bc.*`), and JCA loads BouncyCastle providers reflectively. Whenever you add a new JSch algorithm or BouncyCastle class, verify `app/proguard-rules.pro` keeps it and test a release APK on a physical device.

## Device Testing

### Install via ADB

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Inspect Logs

```sh
adb logcat --pid="$(adb shell pidof -s io.github.tymrek.yala)"
```

Or filter by Android runtime crashes:

```sh
adb logcat -s AndroidRuntime:E
```

### Test Offline QR Provisioning

Generate a test QR bundle from your workstation and scan it inside **Settings → Scan QR**:

```sh
./tools/yala-qr \
  --config docs/profiles/vanityhost.toml \
  --ssh-host viewer@198.51.100.10 \
  --key ~/.ssh/yala_test_ed25519 \
  --known-hosts ~/.ssh/known_hosts
```

Use `--print-uri` to inspect the raw `yala://v1/...` URI without rendering a QR code, or `--png /tmp/yala-test.png` to write a PNG image.

## Release Signing & Verification

Release APKs built with `./gradlew assembleRelease` are unsigned. Sign them with a dedicated release keystore stored **outside** the repository:

```sh
# 1. Create a release keystore once (store securely off-repo)
keytool -genkeypair -v \
  -keystore ~/yala-release.jks \
  -alias yala-release \
  -keyalg RSA -keysize 4096 -validity 10000

# 2. Align (if needed) and sign the release APK
zipalign -p -f -v 4 \
  app/build/outputs/apk/release/app-release-unsigned.apk \
  app/build/outputs/apk/release/app-release-aligned.apk

apksigner sign \
  --ks ~/yala-release.jks \
  --ks-key-alias yala-release \
  --out app/build/outputs/apk/release/yala-v0.1.0.apk \
  app/build/outputs/apk/release/app-release-aligned.apk

# 3. Verify signature and generate checksum
apksigner verify --verbose app/build/outputs/apk/release/yala-v0.1.0.apk
sha256sum app/build/outputs/apk/release/yala-v0.1.0.apk > SHA256SUMS
```

Ensure `java` (`$JAVA_HOME/bin`) is on `PATH` when running `apksigner`.

## Continuous Integration

GitHub Actions (`.github/workflows/ci.yml`) runs on every push to `main` and every pull request on `ubuntu-latest` with Temurin JDK 17:

1. `./gradlew testDebugUnitTest --stacktrace`
2. `./gradlew assembleDebug --stacktrace`
3. Uploads `app/build/outputs/apk/debug/app-debug.apk` as the `yala-debug-apk` workflow artifact.

## Code Conventions & Contribution Guidelines

- **License headers:** Every Kotlin source file starts with:
  ```kotlin
  // SPDX-License-Identifier: MIT OR Apache-2.0
  ```
- **Permissive dependencies only:** Do not add GPL, AGPL, or LGPL runtime dependencies, and do not add Google Play Services / proprietary telemetry SDKs.
- **Keep `core/` pure JVM:** Never import `android.*` inside `io.github.tymrek.yala.core`. Pure Kotlin/JVM code ensures fast unit tests and clean separation from Android lifecycle concerns.
- **Desktop YaLt config compatibility:** `TomlConfigParser` enforces a strict allowlist of keys matching desktop YaLt (plus YaLa's `require_vpn`). If desktop YaLt adds a config key, update `YaltConfig.kt`, `YaltConfigTest.kt`, and [`docs/configuration.md`](configuration.md) together.
- **Crypto & MRJAR packaging:** Keep `SshSessionManager.ensureCryptoProvider()`'s `com.jcraft.jsch.bc.*` bindings intact when upgrading JSch or BouncyCastle, and retain the `META-INF/versions/*/OSGI-INF/MANIFEST.MF` packaging exclusion in `app/build.gradle.kts` if both JARs ship multi-release manifests.
- **Security invariants to preserve in every PR:**
  - Never disable `StrictHostKeyChecking=yes` or allow password authentication.
  - Never allocate a remote PTY (`setPty(false)`).
  - Never write private keys or passphrases to `/sdcard`, logs, or Android backups.
  - Always quote file paths and journal units through `SshCommand.shQuote()`.
  - Keep `QrPayload.gunzipBounded` bounded (currently 64 KiB) to prevent zip-bomb DoS.
  - Never commit private IP addresses, real hostnames, SSH keys, or `.kotlin/` build artifacts.

## See Also

- [Architecture](architecture.md) — internal design, SSH transport, vault layout, and `yala://v1/` wire format
- [User Guide](user-guide.md) — installation and daily operation
- [Configuration Reference](configuration.md) — `yalt.toml` format
- [Troubleshooting](troubleshooting.md) — diagnosing connection, key, QR, and VPN issues
