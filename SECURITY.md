# Security Policy

## Security Model

- **Public-key authentication only:** YaLa disables password auth (`PreferredAuthentications=publickey`) and allocates no PTY (`setPty(false)`).
- **Strict host-key verification:** Unknown or changed SSH host keys are rejected until the operator explicitly verifies and pins the SHA-256 fingerprint.
- **Android Keystore encryption:** Imported SSH private keys and optional passphrases are encrypted at rest with an AES-256-GCM key stored in Android Keystore. Android cloud/device backups are disabled (`android:allowBackup="false"`).
- **No phone-home or telemetry:** YaLa connects only to the configured `ssh_host`.

## Reporting a Vulnerability

Please report security issues privately via GitHub Security Advisories on this repository rather than opening a public issue.
