# YaLa Troubleshooting

---

## Connection & VPN Issues

### Banner says `VPN / WireGuard is down — waiting to connect`
- **Cause:** `require_vpn` is enabled (automatic when `wg_interface` is non-empty in `yalt.toml`), and Android does not report an active `TRANSPORT_VPN` network.
- **Fix:** Tap **Open WireGuard** on the banner and toggle your tunnel on. YaLa detects the VPN coming up and connects automatically.
- **If you don't use a VPN:** Open **`⋮` → Settings**, toggle **Require active VPN (WireGuard)** off, and tap **Save & Connect**.

### Tabs show `config error: ssh_host must be in 'user@host' format`
- **Cause:** Desktop `yalt.toml` used an `~/.ssh/config` alias (such as `ssh_host = "irc"`), which Android cannot resolve.
- **Fix:** Either re-generate the QR using `./tools/yala-qr --config ~/.config/yalt/yalt.toml` (which auto-resolves aliases via `ssh -G`), or edit `ssh_host` directly in **Settings** to `user@<ip-or-hostname>`.

---

## SSH Authentication & Key Issues

### Status says `SSH key is passphrase-protected — enter passphrase in Settings` or `Incorrect SSH key passphrase`
- **Cause:** Your OpenSSH private key is encrypted with a passphrase (many workstation keys are unlocked silently by `ssh-agent` or a desktop keyring, so it's easy to forget they have one).
- **Fix:** Open **`⋮` → Settings**, enter the passphrase in **Optional key passphrase**, and tap **Apply**. You do **not** need to re-scan the key QR.
- **Check on Linux whether a key has a passphrase:**
  ```sh
  ssh-keygen -y -P "" -f ~/.ssh/id_ed25519 >/dev/null && echo "no passphrase" || echo "has passphrase"
  ```

### Status says `error: Auth fail` / `USERAUTH fail`
- **Cause:** The server rejected the public key for that username.
- **Check:**
  1. Confirm the username in `ssh_host` matches the account holding your public key (e.g., `viewer@10.20.0.1` vs `kermyt@10.20.0.1`).
  2. Confirm the `.pub` half of the imported key is in `~/.ssh/authorized_keys` on the server with permissions `0600` (and `~/.ssh` `0700`).
  3. Confirm `sshd` on the server allows your phone's WireGuard IP (firewall + `AllowUsers`).

### Dialog says `SSH Host Key CHANGED!`
- **Cause:** The remote host's SSH key does not match the key previously pinned in YaLa.
- **Action:** Verify the server's real fingerprint out-of-band (`ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub`). Only tap **Replace Pinned Key** if you know the server was rebuilt or its host key was intentionally rotated.

---

## Tab Output & Streaming Issues

### A streaming tab connects then immediately exits/reconnects in a loop
- **Likely cause 1 (`-n` flag unsupported):** By default, `mode = "stream"` appends `-n 200` (initial) and `-n 20` (reconnect). If your remote command does not accept `-n`, set `append_lines_flag = false` for that `[[tabs]]` entry in `yalt.toml`.
- **Likely cause 2 (`MaxSessions` limit on `sshd`):** YaLa multiplexes all tabs over a single SSH TCP connection. OpenSSH defaults `MaxSessions` to `10`. If you configure more than ~9 concurrent tabs, raise `MaxSessions` in `/etc/ssh/sshd_config` (or reduce concurrent streaming tabs).
- **Likely cause 3 (`sudo` password prompt):** YaLa runs with `setPty(false)` (like `ssh -T`). Any command invoked via `sudo` must have a `NOPASSWD` rule in `/etc/sudoers.d/` for that user.

### Polling tab (`mode = "every"`) stays red
- **Cause:** At least one `(should be 0)` counter in the command's output is non-zero and has changed since you last viewed the tab.
- **Fix:** Tap the red tab to acknowledge the current problem set (the red highlight clears and stays clear unless the failing lines change).

---

## QR Provisioning Issues

### Terminal QR code is too tall for the screen
- Split provisioning into two smaller QR codes:
  ```sh
  ./tools/yala-qr --config ~/.config/yalt/yalt.toml
  ./tools/yala-qr --key ~/.ssh/yala_phone_ed25519
  ```
- Or render to a PNG image and open it in an image viewer:
  ```sh
  ./tools/yala-qr --config ~/.config/yalt/yalt.toml --key ~/.ssh/yala_phone_ed25519 --png /tmp/yala-qr.png
  xdg-open /tmp/yala-qr.png && rm /tmp/yala-qr.png
  ```

### Scanner won't focus on a dark terminal screen
- YaLa automatically attempts both normal and color-inverted QR decoding, so dark terminals work, but high screen glare or very small fonts can hurt focus. Increase terminal brightness slightly or use `--png` on a white background.
