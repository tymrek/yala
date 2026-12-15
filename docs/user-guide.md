# YaLa User Guide

**YaLa** (*Yet another Log app*) is the Android companion to [YaLt](https://github.com/tymrek/yalt). It tails remote logs and runs periodic status checks over SSH in color-coded tabs — designed for small screens in landscape and portrait over a WireGuard backnet.

---

## Requirements

- **Android 8.0 (API 26) or newer**
- **Network path to your SSH host** (for `vanityhost`, the official **WireGuard** Android app connected to your cluster backnet)
- **An SSH private key** (OpenSSH Ed25519 strongly recommended; RSA and ECDSA are also supported, with or without a passphrase) authorized on your server
- **Optional (for QR provisioning on your workstation):** `qrencode` (`sudo apt install qrencode`) and Python 3

> **Security recommendation:** Create a dedicated phone SSH key rather than reusing your workstation's master admin key, and pair it with a restricted read-only `viewer` account (or `ForceCommand` such as `vh-view`). If your phone is ever lost, you can revoke that single key without rotating workstation keys.

---

## 1. Installing YaLa

### Via USB (`adb`)

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Using `-r` upgrades YaLa in place while preserving your imported `yalt.toml`, encrypted SSH private key, passphrase, and pinned host keys.

### Direct Sideloading

Copy the APK to your phone and open it from your file manager (grant "Install unknown apps" if prompted). If downloading from a GitHub release, verify the APK against `SHA256SUMS` before installing.

---

## 2. Provisioning Config & SSH Key

YaLa supports three ways to import your configuration and SSH key: **QR code scanning** (recommended — private keys never touch `/sdcard`), **file picker**, or **manual edit / paste**.

### Method A: Scan QR Code (Recommended)

Run the included [`tools/yala-qr`](../tools/yala-qr) script on your workstation and point YaLa's camera at your monitor.

* **Two compact QR codes (easiest on normal terminal fonts):**
  ```sh
  # QR #1 — Configuration (auto-resolves ~/.ssh/config aliases like "irc"):
  ./tools/yala-qr --config ~/.config/yalt/yalt.toml

  # QR #2 — SSH private key:
  ./tools/yala-qr --key ~/.ssh/yala_phone_ed25519
  ```
* **Single all-in-one QR bundle** (config + key + pinned host key in one scan):
  ```sh
  ./tools/yala-qr \
    --config ~/.config/yalt/yalt.toml \
    --key ~/.ssh/yala_phone_ed25519 \
    --known-hosts ~/.ssh/known_hosts
  ```
* **Display as a PNG** (handy if a combined QR is taller than your terminal):
  ```sh
  ./tools/yala-qr --config ~/.config/yalt/yalt.toml --key ~/.ssh/yala_phone_ed25519 --png /tmp/yala-qr.png
  xdg-open /tmp/yala-qr.png
  # Delete after scanning:
  rm /tmp/yala-qr.png
  ```

On your phone:
1. Open **YaLa** → tap **`⋮` → Settings** (or tap **Setup** on the initial banner).
2. If your private key has a passphrase, type it in **Optional key passphrase** *before* scanning (or enter it afterward and tap **Apply**).
3. Tap **Scan QR (Config, Key, or Bundle)** and point the camera at the QR code.
   - YaLa scans completely offline (CameraX + ZXing Core) and automatically handles both light and dark-mode terminal QR codes.
   - Scanned private keys go directly from camera RAM into **Android Keystore (AES-256-GCM)** without ever being written to shared storage.

### Method B: Import Files or Paste Key

In **Settings**:
- Tap **Import yalt.toml** to load an existing desktop `yalt.toml` via Android's document picker (or tap **vanityhost preset** to populate the 6 standard `vanityhost` tabs and edit `ssh_host`).
- Tap **Import Key File** to pick a key file from your device, or **Paste Key** to paste an OpenSSH/PEM private key directly.
- Tap **Save & Connect**.

### Updating a Key Passphrase Later

If you already imported a passphrase-protected key and need to enter or change the passphrase:
1. Open **`⋮` → Settings**.
2. Type the passphrase in **Optional key passphrase**.
3. Tap **Apply** — YaLa saves the encrypted passphrase and reconnects immediately without re-importing the key.

---

## 3. First Connection & SSH Host-Key Pinning

YaLa enforces **`StrictHostKeyChecking=yes`** and never silently trusts an unknown server.

1. On first connection to a new host, YaLa pauses and opens the **Verify SSH Host Key** dialog showing the key type and `SHA256:...` fingerprint.
2. Compare that fingerprint against your server:
   ```sh
   ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub
   ```
3. Tap **Trust & Pin** to save the key in YaLa's private `known_hosts` file, or **Reject** to stay disconnected.

> **If you see `SSH Host Key CHANGED!`:** The server presented a different key than the one you previously pinned. YaLa refuses to connect unless you explicitly tap **Replace Pinned Key** (which you should only do if you intentionally rebuilt the server or rotated its SSH host key).

You can view or remove pinned host keys at any time under **Settings → Pinned SSH Host Keys**.

---

## 4. Daily Usage & Interface

YaLa uses a minimal **single 40 dp top bar** to maximize log real estate in both portrait and landscape (horizontal) orientation:

```text
[ ● Web · www | ● Telescope · host | ● Honeypot · honey | … ]   ↓   🔍   ⋮
```

### Tab Indicators
- **Green dot:** tab is `live`.
- **Amber dot / amber title + count badge:** connecting/reconnecting, or unread lines arrived while viewing another tab.
- **Red dot + red tab background:** an alert triggered on that tab:
  - **Streaming tabs (`mode = "stream"`):** triggers on `DEFCON 1`, `DEFCON 2`, `HONEY-OUT`, `CANARY-OUT`, or non-zero `(should be 0)` lines.
  - **Polling tabs (`mode = "every"`):** triggers when any `(should be 0)` counter is non-zero. Opening the tab acknowledges the current problem set (`problemSignature`); the tab clears and only turns red again if the failing lines change.

### Top-Bar Controls
- **`↓` (Follow tail):** shown on streaming tabs. Green when auto-scrolling to new output. Scrolling up manually pauses follow; tap `↓` to jump back to the bottom.
- **`🔍` (Filter):** toggles the inline case-insensitive substring filter bar for the active tab (turns amber whenever a filter is active). Tap `✕` inside the filter bar to clear and hide it.
- **`⋮` (Menu):**
  - Top line shows current `ssh_host · status` (read-only).
  - **Font size `+` / `-`** (`9sp`–`22sp`, persisted across launches).
  - **Word wrap** (off by default for clean horizontal scrolling in landscape; persisted across launches).
  - **Reconnect** (drops and re-establishes the multiplexed SSH session).
  - **Settings** (QR scan, `yalt.toml`, key vault, tab editor, pinned host keys).

### Reading, Copying & Selecting Lines
- **Tap any log line** to open the **Line Actions** bottom sheet:
  - **Copy line** (ANSI escape codes stripped automatically)
  - **Select / multi-select lines**
  - **Copy IP:** one entry for each IPv4 or IPv6 address detected on the line (port suffixes stripped; timestamps and MACs ignored)
  - **Open URL / Copy URL:** one entry for each `http://` or `https://` URL detected on the line
- **Long-press any line** to enter multi-select mode directly; tap additional lines to toggle them, then tap **Copy** on the top bar.

### Color Coding
- Lines with ANSI SGR escape sequences render their native terminal colors (`31`/`32`/`33`/`35`/`36`/`90`/`97` and red background `41`).
- Plain lines without ANSI codes get automatic YaLt keyword highlighting:
  - **Red:** `DEFCON 1`, `HONEY-OUT`, non-zero `(should be 0)`
  - **Orange:** `DEFCON 2`, `silent`, `failed`
  - **Yellow:** `DEFCON 3`
  - **Green:** zero `(should be 0)`, `acknowledged`, `logging again`
  - **Cyan:** `---` / `===` headers
  - **Blue underlined:** detected `http://` / `https://` URLs
  - **Dim gray:** `--- reconnected ---` reconnect markers

### WireGuard & Lifecycle Behavior
- When **Require active VPN (WireGuard)** is enabled (default when `wg_interface` is non-empty in `yalt.toml`), YaLa checks Android's `TRANSPORT_VPN` state before dialing. If the VPN is down, an amber banner appears with a one-tap **Open WireGuard** button; YaLa connects automatically as soon as the tunnel comes up.
- **Foreground-only:** YaLa connects when the app is in the foreground (`onStart`) and cleanly closes the SSH session when backgrounded (`onStop`) to save mobile battery. Rely on `defcon` (Discord / ntfy) for background alerting.
