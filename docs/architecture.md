# YaLa Architecture

This document explains how YaLa is structured internally, how SSH sessions, reconnects, cryptography, and storage work, and why key platform-specific decisions were made.

## Design Goals

1. **Desktop YaLt parity:** Parse the same `yalt.toml` format, run the same remote commands (`tail -n ... -F`, `journalctl`, and periodic commands), use the same overlap-deduplication algorithm, and apply the same highlighting and alert semantics as desktop [YaLt](https://github.com/tymrek/yalt).
2. **Pure-JVM core:** Keep all config parsing, command building, reconnect deduplication, ANSI/alert parsing, and QR bundle encoding/decoding free of Android framework imports so business logic runs in fast JVM unit tests.
3. **Foreground-only lifecycle:** Connect while the activity is in the foreground (`onStart`) and cleanly tear down all channels and the SSH session on `onStop` — no background `Service`, no wake locks, and no battery drain.
4. **Offline-first & zero telemetry:** Zero Google Play Services dependencies, zero analytics, and zero network calls outside the operator's configured `ssh_host`.
5. **Permissive licensing:** Dual-licensed `MIT OR Apache-2.0` with 100% permissive runtime dependencies.

## Package Layout

```text
app/src/main/java/io/github/tymrek/yala/
├── core/                        # Pure JVM (zero android.* imports)
│   ├── YaltConfig.kt            # yalt.toml parser/serializer, TabConfig, SshEndpoint, vanityhost preset
│   ├── SshCommand.kt            # POSIX shQuote() and remote command builder (stream / every)
│   ├── ReconnectDeduper.kt      # Overlap deduplication on reconnect + "--- reconnected ---" marker
│   ├── LogParser.kt             # ANSI SGR parser, keyword/alert detectors, problemSignature, URL/IP extractors
│   └── QrPayload.kt             # yala://v1/ bundle encoder/decoder + raw key / TOML auto-detection
├── security/
│   └── SecureKeyStore.kt        # Android Keystore AES-256-GCM vault, known_hosts, UI SharedPreferences
├── ssh/
│   ├── SshClient.kt             # Multiplexed JSch Session manager, BouncyCastle crypto setup, strict host keys
│   └── VpnMonitor.kt            # ConnectivityManager TRANSPORT_VPN Flow + WireGuard launcher
└── ui/
    ├── MainActivity.kt          # Edge-to-edge ComponentActivity driving onStart()/onStop() lifecycle
    ├── YalaViewModel.kt         # Unidirectional StateFlow<YalaUiState> + per-tab coroutine loops
    ├── MainScreen.kt            # 40 dp merged tab/action bar, collapsible filter bar, LazyColumn log viewer
    ├── SettingsSheet.kt         # ModalBottomSheet for QR/file import, passphrase, host keys, config/tabs editor
    ├── LineActionsSheet.kt      # Tap-on-line bottom sheet (copy line, copy IPs, open URLs, multi-select)
    ├── HostKeyDialog.kt         # First-connect / mismatch SHA-256 host-key verification dialog
    ├── QrScannerDialog.kt       # Offline CameraX + ZXing QR scanner (in-RAM decode, dark-mode invert fallback)
    └── YalaTheme.kt             # Dark monospace palette matching desktop YaLt

tools/
└── yala-qr                      # Python 3 workstation CLI for generating yala://v1/ QR bundles

app/src/test/java/io/github/tymrek/yala/core/
├── YaltConfigTest.kt
├── ReconnectDeduperTest.kt
├── LogParserTest.kt
├── SshCommandTest.kt
├── QrPayloadTest.kt
└── SshEd25519CryptoTest.kt
```

## State Management & Lifecycle

YaLa follows a single-source-of-truth unidirectional data flow:

```text
MainActivity (onStart / onStop)
        │
        ▼
  YalaViewModel  ───────► StateFlow<YalaUiState> ───────► MainScreen (Compose)
    │       │                                                  │
    │       └── VpnMonitor.observeVpnActive()                  └── UI callbacks
    ▼
SshSessionManager (single multiplexed JSch Session)
    ├── Tab 0 coroutine (streamCommand or runOnce loop)
    ├── Tab 1 coroutine ...
    └── Tab N coroutine
```

### Foreground / Background Transitions

- `MainActivity.onStart()` calls `viewModel.onForeground()`. If not already foregrounded, `YalaViewModel` refreshes VPN state and calls `restartConnections()`.
- `MainActivity.onStop()` calls `viewModel.onBackground()`, which cancels `runnerJob`, calls `sshManager.disconnect()`, and sets every tab's status to `"paused"`.
- `YalaViewModel.init` collects `VpnMonitor.observeVpnActive()` (backed by `ConnectivityManager.registerDefaultNetworkCallback` checking `NetworkCapabilities.TRANSPORT_VPN`). When VPN transitions from inactive → active while foregrounded, `restartConnections()` is triggered automatically so tabs do not wait out a backoff timer.

### Ring Buffer & Selection Preservation

- Each `TabUiState` stores `lines: List<LogLine>` where each `LogLine` has a monotonic `seq: Long` and `raw: String`.
- Stream tabs cap `lines` at `YalaViewModel.MAX_LINES = 5_000`. When lines are evicted from the head, any evicted sequence IDs are also pruned from `selectedSeqs`.
- Periodic (`mode = "every"`) tabs replace the full buffer on each poll unless the user currently has lines selected (`tab.selectedSeqs.isNotEmpty()`), preventing multi-select copy from jumping underneath the user's finger.

## Multiplexed SSH Transport

`SshSessionManager` (`ssh/SshClient.kt`) maintains a single `com.jcraft.jsch.Session` guarded by a `kotlinx.coroutines.sync.Mutex` (`sessionMutex`):

- **Session sharing:** Every tab coroutine calls `ensureSession(endpoint)`. If the current session is connected and matches `endpoint`, it is reused directly; otherwise a single handshake is serialized under `sessionMutex`.
- **Per-tab `ChannelExec`:**
  - `streamCommand(endpoint, command, onConnected, onLine)` opens an `exec` channel with `setPty(false)` (equivalent to `ssh -T`) and `setInputStream(null)`, reads UTF-8 lines on `Dispatchers.IO`, and reports non-zero exit stderr (first line, truncated to 120 chars).
  - `runOnce(endpoint, command)` runs a one-shot `exec` channel with `setPty(false)` and collects all stdout lines.
- **Session parameters:**
  - `StrictHostKeyChecking = yes`
  - `PreferredAuthentications = publickey`
  - `MaxAuthTries = 2`
  - `serverAliveInterval = 15_000` ms, `serverAliveCountMax = 3`
  - `timeout = 20_000` ms, TCP/channel connect timeout `15_000` ms
- **Upfront key validation:** Before calling `jsch.addIdentity(...)`, `ensureSession` loads the private key via `KeyPair.load(jsch, keyBytes, null)`, checks `kp.isEncrypted`, and validates `kp.decrypt(passphrase)` (always calling `kp.dispose()` in `finally`). This surfaces explicit errors (*"SSH key is passphrase-protected"* or *"Incorrect SSH key passphrase"*) rather than letting JSch fall through to an opaque `USERAUTH fail`.
- **Reconnect backoff (`runStreamTab`):** Starts at `2_000` ms, doubles on consecutive failures up to `30_000` ms, and resets to `2_000` ms as soon as `onConnected` fires. If a transport drop closes the underlying session (`!s.isConnected`), `invalidateSession(s)` clears the stale session reference under `sessionMutex`.

### Android D8 / MRJAR JSch + BouncyCastle Ed25519 Workaround

`com.github.mwiede:jsch:2.28.9` is packaged as a multi-release JAR (MRJAR) whose Java 15+ EdDSA classes live under `META-INF/versions/15/`. Android's D8 dexer processes the Java 8 base classes of the JAR, where `com.jcraft.jsch.jce.SignatureEd25519` and `com.jcraft.jsch.jce.KeyPairGenEdDSA` are stubs that throw `"requires Java15+"` at runtime.

In addition, Android ships a stripped built-in `"BC"` JCA provider that lacks modern OpenSSH algorithms.

`SshSessionManager.ensureCryptoProvider()` resolves both issues once per process:

1. Removes Android's stripped `"BC"` provider and inserts full `BouncyCastleProvider()` (`org.bouncycastle:bcprov-jdk18on:1.80`) at provider position `1`.
2. Explicitly binds JSch's algorithm registry to JSch's BouncyCastle implementations:
   - `xdh` → `com.jcraft.jsch.bc.XDH`
   - `keypairgen.eddsa` → `com.jcraft.jsch.bc.KeyPairGenEdDSA`
   - `keypairgen_fromprivate.eddsa` → `com.jcraft.jsch.bc.KeyPairGenEdDSA`
   - `ssh-ed25519` → `com.jcraft.jsch.bc.SignatureEd25519`
   - `ssh-ed448` → `com.jcraft.jsch.bc.SignatureEd448`
   - `chacha20-poly1305@openssh.com` → `com.jcraft.jsch.bc.ChaCha20Poly1305`
   - `scrypt` → `com.jcraft.jsch.bc.SCrypt`
   - `Argon2d`, `Argon2i`, `Argon2id` → `com.jcraft.jsch.bc.Argon2`

`SshEd25519CryptoTest` exercises this exact `bc.*` configuration in JVM unit tests against generated unencrypted and passphrase-encrypted OpenSSH Ed25519 keys.

Because both `jsch` and `bcprov-jdk18on` include `META-INF/versions/15/OSGI-INF/MANIFEST.MF`, `app/build.gradle.kts` excludes `META-INF/versions/*/OSGI-INF/MANIFEST.MF` in `packaging.resources.excludes`.

## Reconnect Deduplication & Alert Semantics

### Stream Overlap Deduplication (`ReconnectDeduper`)

When a streaming tab reconnects after a drop:

1. On initial connect, `SshCommand.buildExecCommand` requests `DEFAULT_INITIAL_LINES` (`200`) backlog lines (e.g., `tail -n 200 -F -- '<file>'`).
2. On reconnect (`isFirstConnect = false`), it requests `DEFAULT_RECONNECT_BACKLOG` (`20`) lines and calls `deduper.startReconnect()`.
3. `ReconnectDeduper` keeps a sliding window of the last `N` (`20`) emitted lines. During reconnect, it buffers up to `N` incoming lines, matches the longest suffix of previously seen lines against a prefix of the new backlog, drops the overlap, emits `ReconnectEvent.Marker` (`\u001b[90m--- reconnected ---\u001b[0m`) followed by only genuinely new lines, and returns to normal pass-through mode.

### Highlighting & Alerts (`LogParser`)

- **ANSI SGR parsing:** Supports 16 standard/bright foreground colors (`30–37`, `90–97`), bold (`1`), reset (`0`/`39`), and 256-color foreground (`38;5;n`).
- **URL overlay:** `parseLineSpans` overlays detected `http://` and `https://` URLs with underlined accent styling on top of ANSI spans.
- **Stream alerts (`isStreamAlertLine`):** Fires on unselected stream tabs when a line contains `DEFCON`, `HONEY-OUT`, or a non-zero `(should be 0)` value. Selecting the tab clears both `unread` and `alert`.
- **Periodic alerts (`problemSignature`):** Extracts all non-zero `(should be 0)` lines from a polled tab, joins them into a canonical signature `currentSig`, and sets `alert = sig.isNotEmpty() && sig != seenProblems`. Viewing the tab records `seenProblems = currentSig` so repeated polls of the same already-acknowledged failure do not re-alert until the failure set changes or clears and recurs.

## Security & Vault Architecture

### At-Rest Encryption (`SecureKeyStore`)

All persistent files live inside app-private storage (`context.filesDir/yala_vault/`):

| File | Encrypted? | Contents |
|---|---|---|
| `ssh_key.enc` | Yes (AES-256-GCM) | Raw OpenSSH/PEM private key bytes |
| `ssh_pass.enc` | Yes (AES-256-GCM) | Optional UTF-8 key passphrase (deleted when empty) |
| `yalt.toml` | No (app-private) | Active configuration serialized via `YaltConfig.toToml()` |
| `known_hosts` | No (app-private) | Pinned SSH host keys (`hostPortKey keyType base64Key`) |

Non-secret UI preferences (`font_size_sp`, `word_wrap`, `ssh_key_label`) are stored in `SharedPreferences("yala_prefs", MODE_PRIVATE)`.

- **Master key:** 256-bit `AES/GCM/NoPadding` `SecretKey` stored in `AndroidKeyStore` under alias `yala_vault_aes256_gcm_v1` (hardware-backed TEE/StrongBox where supported by the device).
- **Ciphertext framing:** `[1-byte IV length][IV bytes][AES-GCM ciphertext + 128-bit auth tag]`.
- **Atomic writes:** Every vault file is written to `<name>.tmp` first and atomically renamed into place, preventing torn files on crash or power loss.
- **Backup & extraction exclusion:** `AndroidManifest.xml` sets `android:allowBackup="false"`, `android:fullBackupContent="false"`, `android:usesCleartextTraffic="false"`, and `android:dataExtractionRules="@xml/data_extraction_rules"`, which excludes `root`, `file`, `database`, and `sharedpref` from both `<cloud-backup>` and `<device-transfer>`.

### Host-Key Pinning

`SshSessionManager` installs a custom `HostKeyRepository` backed by `SecureKeyStore.loadPinnedHostKeys()`.

- Lookup checks `endpoint.hostPortKey` (`host` for port 22, `[host]:port` for non-22) first, then raw `host`.
- Unknown (`NOT_INCLUDED`) or mismatched (`CHANGED`) keys immediately abort the handshake and raise `HostKeyVerificationException(HostKeyPrompt)`, which `YalaViewModel` surfaces via `HostKeyDialog`.
- Keys are never pinned silently; the operator must explicitly verify the `SHA256:<base64>` fingerprint and tap **Trust & Pin** (or pre-pin via a `yala://v1/` QR bundle).

### Command Injection Defense

`SshCommand.shQuote()` wraps every file path (`file = "..."`) and journal unit (`unit = "..."`) in POSIX single quotes with internal single quotes escaped as `'\''`. User-supplied `cmd = "..."` tabs intentionally execute verbatim on the remote host (matching desktop YaLt).

## Offline QR Provisioning Protocol (`yala://v1/`)

### Wire Format (`QrPayload.kt` & `tools/yala-qr`)

`QrPayload.parse(rawInput)` accepts three payload types in order:

1. **Compressed bundle:** Starts with `yala://v1/`.
   - Everything after `yala://v1/` is URL-safe Base64 without padding (`Base64.getUrlDecoder()`).
   - Decompressed with `GZIPInputStream` under a strict `MAX_UNCOMPRESSED_BYTES = 64 * 1024` (64 KiB) bomb guard (`gunzipBounded`).
   - Plaintext UTF-8 body format:
     ```text
     YALA-BUNDLE-V1
     ---TOML---
     <stripped yalt.toml>
     ---KEY---
     -----BEGIN OPENSSH PRIVATE KEY-----
     ...
     -----END OPENSSH PRIVATE KEY-----
     ---KEY-LABEL---
     <filename label>
     ---HOST-KEY---
     <hostPortKey> <keyType> <base64Key>
     ---END---
     ```
   - All sections except the header and `---END---` are optional, but at least one of `---TOML---`, `---KEY---`, or `---HOST-KEY---` must be present.
2. **Raw OpenSSH/PEM private key:** Detected by standard `-----BEGIN ... PRIVATE KEY-----` header; imported as `QrImport.KeyOnly`.
3. **Raw `yalt.toml`:** Parsed with `YaltConfig.parseToml()`; imported as `QrImport.ConfigOnly`.

### Workstation Generator (`tools/yala-qr`)

`tools/yala-qr` is a standalone Python 3 script (standard library only, shells out to `qrencode` and optionally `ssh -G`):

- Strips `#` comments and blank lines from `yalt.toml` to shrink QR module density.
- Auto-resolves `~/.ssh/config` aliases (e.g., `ssh_host = "irc"`) via `ssh -G` to a concrete `user@ip[:port]` because the phone does not have the workstation's `~/.ssh/config`.
- Extracts the matching unhashed `known_hosts` entry (preferring `ssh-ed25519`, falling back to `ecdsa-*` or `ssh-rsa`).
- Renders compact UTF-8 ANSI half-block QR codes (`qrencode -t ANSIUTF8 -m 2 -l L`) or PNGs (`--png`).

### On-Device Scanner (`QrScannerDialog.kt`)

- Uses CameraX (`Preview` + `ImageAnalysis` with `STRATEGY_KEEP_ONLY_LATEST`) and ZXing `MultiFormatReader` (`BarcodeFormat.QR_CODE`, `TRY_HARDER = true`, `UTF-8`) on a dedicated single-thread executor.
- Decodes directly from the Y luminance plane (`PlanarYUVLuminanceSource`) in RAM — scanned private keys are never written to `/sdcard` or temporary files.
- If normal binarization returns `NotFoundException`, retries with `source.invert()` so dark-mode terminal QR codes (light modules on dark background) scan reliably.

## UI Layout & Ergonomics

`MainScreen.kt` prioritizes log real estate (especially in landscape orientation on phones):

- **Single 40 dp top row:** Combines a horizontal `ScrollableTabRow` (with amber unread counts and red alert styling) on the left with three compact `32 dp` actions on the right: Follow-tail (`↓`), Filter toggle (`🔍`, lit when active or non-empty), and Overflow menu (`⋮`).
- **Overflow menu (`⋮`):** Shows connection summary (`ssh_host · status`), Font `- / +` controls, Word wrap toggle, Reconnect, and Settings — eliminating a dedicated title/IP header bar.
- **Conditional bars:** The VPN-inactive banner (`Open WireGuard`), multi-select action bar, and collapsible `FilterBar` render only when needed.
- **Log viewer (`LogViewer`):** `LazyColumn` keyed by `LogLine.seq`; wraps horizontally when `wordWrap == true`, or attaches a shared horizontal scroll state when `wordWrap == false`.

## Dependency & License Inventory

All runtime dependencies are permissively licensed (zero GPL/LGPL runtime code):

| Dependency | Version | Purpose | License |
|---|---|---|---|
| AndroidX Compose BOM & UI / Material 3 / Icons | `2024.12.01` | Declarative UI | Apache-2.0 |
| `androidx.core:core-ktx` | `1.15.0` | Kotlin Android extensions | Apache-2.0 |
| `androidx.lifecycle:lifecycle-runtime-{ktx,compose}` & `viewmodel-compose` | `2.8.7` | Lifecycle & ViewModel | Apache-2.0 |
| `androidx.activity:activity-compose` | `1.9.3` | Activity Compose integration | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.9.0` | Structured concurrency | Apache-2.0 |
| `com.github.mwiede:jsch` | `2.28.9` | Pure-JVM SSH2 client | BSD-3-Clause |
| `org.bouncycastle:bcprov-jdk18on` | `1.80` | Ed25519 / X25519 / OpenSSH crypto | MIT |
| `androidx.camera:camera-{core,camera2,lifecycle,view}` | `1.4.1` | Offline QR camera pipeline | Apache-2.0 |
| `com.google.zxing:core` | `3.5.3` | Offline QR decoding | Apache-2.0 |
| `junit:junit` *(test only)* | `4.13.2` | JVM unit test runner | EPL-1.0 |
| `kotlinx-coroutines-test` *(test only)* | `1.9.0` | Coroutine unit tests | Apache-2.0 |

## See Also

- [Development Guide](development.md) — toolchain setup, builds, testing, signing, and contribution rules
- [Configuration Reference](configuration.md) — `yalt.toml` schema and strict key allowlist
- [User Guide](user-guide.md) — installation, QR provisioning, and day-to-day usage
- [Security Policy](../SECURITY.md)
