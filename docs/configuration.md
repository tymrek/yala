# YaLa Configuration & `tools/yala-qr` Reference

YaLa shares the same TOML configuration format as desktop [YaLt](https://github.com/tymrek/yalt) (`yalt.toml`). Unknown keys are rejected with a line number so typos are caught immediately on import.

---

## `yalt.toml` Schema

### Top-Level Keys

| Key | Type | Default | Description |
|---|---|---|---|
| `title` | string | `"YaLa"` | Profile label (shown in Settings; preserved on export). |
| `ssh_host` | string | `"viewer@198.51.100.10"` | Target in `user@host`, `user@host:port`, or `user@[ipv6]:port` form. Desktop `~/.ssh/config` aliases (like `"irc"`) are automatically expanded by `tools/yala-qr` via `ssh -G`, but must be `user@host` inside YaLa itself. |
| `ssh_port` | int | `22` | Optional explicit SSH port (`1`–`65535`). |
| `ssh_args` | array of strings | `[]` | Desktop compatibility field. If `["-p", "<port>"]` is present, YaLa honours that port. Other flags (such as `-i`) are ignored on Android because keys live in Android Keystore. |
| `wg_interface` | string | `"wg0"` | When non-empty (and `require_vpn` is not explicitly set), enables Android's VPN check (`TRANSPORT_VPN`). Set to `""` to allow connecting without a VPN. |
| `require_vpn` | bool | `wg_interface != ""` | Android-specific explicit toggle for requiring an active VPN before dialing SSH. |
| `wg_unit` | string | *(ignored)* | Accepted for desktop `yalt.toml` compatibility; unused on Android. |
| `heartbeat_remote` | string | *(ignored)* | Accepted for desktop `yalt.toml` compatibility; unused in Android v1. |
| `heartbeat_key` | string | *(ignored)* | Accepted for desktop `yalt.toml` compatibility; unused in Android v1. |
| `digest_file` | string | *(ignored)* | Accepted for desktop `yalt.toml` compatibility; unused in Android v1. |

#### Port Resolution Precedence
1. Explicit `:port` inside `ssh_host` (e.g. `viewer@10.20.0.1:2222` or `viewer@[2001:db8::1]:2222`)
2. `-p <port>` inside `ssh_args`
3. `ssh_port`
4. Default `22`

---

### `[[tabs]]` Entries

At least one `[[tabs]]` entry is required when tabs are specified (if a file defines no `[[tabs]]`, YaLa falls back to 3 generic defaults: `System`, `Auth`, `Status`).

| Field | Type | Default | Description |
|---|---|---|---|
| `title` | string | *(required)* | Tab label shown in the top bar. |
| `command` | string | *(required)* | Whitespace-separated remote command tokens executed over SSH `exec` (each token is POSIX-quoted; no shell expansion). |
| `mode` | string | `"stream"` | `"stream"` (continuous stdout tail with reconnect overlap deduplication) or `"every"` (re-run periodically and replace tab contents atomically). |
| `interval_secs` | int | `60` | Re-run interval in seconds when `mode = "every"` (must be `>= 1`). |
| `append_lines_flag` | bool | `true` | When `mode = "stream"`, appends `-n 200` on initial connect and `-n 20` on reconnect. Set to `false` if the remote command does not accept a trailing `-n <N>` flag. |

### Example Profile

See [`docs/profiles/vanityhost.toml`](profiles/vanityhost.toml) for the complete 6-tab `vanityhost` profile (`Web · www`, `Telescope · host`, `Honeypot · honey`, `defcon · logmon`, `Attack check`, `DNS · ns`).

---

## `tools/yala-qr` CLI Reference

[`tools/yala-qr`](../tools/yala-qr) generates scannable QR codes from your workstation so you can provision YaLa without transferring plaintext files onto phone storage.

```text
tools/yala-qr [--config FILE] [--ssh-host USER@HOST] [--key FILE] [--key-label NAME]
              [--host-key LINE | --known-hosts FILE] [--raw] [--png FILE] [--print-payload]
```

| Flag | Description |
|---|---|
| `--config FILE` | Path to a `yalt.toml` file. Comments and blank lines are stripped automatically to minimize QR density. If `ssh_host` has no `@` (a `~/.ssh/config` alias like `irc`), `yala-qr` resolves it via `ssh -G` to `user@hostname` (and `:port` if non-22). |
| `--ssh-host USER@HOST` | Override `ssh_host` in the generated QR without modifying the source `yalt.toml`. |
| `--key FILE` | Path to an OpenSSH or PEM private key file. |
| `--key-label NAME` | Display label stored in YaLa Settings for the key (defaults to the key's filename). |
| `--host-key LINE` | Explicit OpenSSH host-key line (`host keyType base64Key`) to pre-pin in YaLa. |
| `--known-hosts FILE` | Look up the target host's unhashed key in `FILE` (prefers `ssh-ed25519`). Note: hashed `known_hosts` entries (`|1|...`) are skipped and YaLa will prompt for TOFU SHA-256 verification on first connect. |
| `--raw` | Emit uncompressed raw `yalt.toml` or raw key text instead of a `yala://v1/` gzip bundle (single item only). |
| `--png FILE` | Write a PNG image (`qrencode -l L -m 2 -s 6`) instead of terminal ANSI output. Remember to delete `FILE` after scanning if it includes a private key. |
| `--print-payload` | Print the encoded payload string to stdout instead of invoking `qrencode` (useful for debugging/tests). |

### Common Recipes

```sh
# 1. Config-only QR (compact, ~41 terminal lines)
./tools/yala-qr --config ~/.config/yalt/yalt.toml

# 2. Key-only QR (compact, ~38 terminal lines)
./tools/yala-qr --key ~/.ssh/yala_phone_ed25519

# 3. All-in-one PNG (config + key + pinned host key)
./tools/yala-qr \
  --config ~/.config/yalt/yalt.toml \
  --key ~/.ssh/yala_phone_ed25519 \
  --known-hosts ~/.ssh/known_hosts \
  --png /tmp/yala-qr.png && xdg-open /tmp/yala-qr.png
```
