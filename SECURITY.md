# Security Policy

## Reporting a vulnerability

**Do not open a public issue or pull request for a security vulnerability.**

Report it privately through GitHub: open this repository's **Security** tab and choose
**Report a vulnerability**, or go straight to
<https://github.com/tymrek/yala/security/advisories/new>. Only you and the maintainer can
see the report.

Please include:
- the version or commit (the app's version from Android's app info, or `git rev-parse --short HEAD`);
- the Android version and device model, if the issue is in the app;
- reproduction steps or a minimal proof of concept, using placeholder addresses (`198.51.100.10`, `example.com`)
  and a throwaway SSH key, never a real one;
- what an attacker could achieve, as you see it.

YaLa has a single maintainer, and reports are handled on a best-effort basis, without promised response times. A fix
and its disclosure will be coordinated with you.

## Supported versions

There are no releases yet. Only the current `main` branch is supported; fixes land there.

## Scope

In scope:
- the Android app (`app/`);
- its companion tooling in this repository: `tools/yala-qr`, which builds provisioning QR codes on a workstation;
- the build and CI configuration (`build.gradle.kts`, `app/build.gradle.kts`, `.github/workflows/`).

Out of scope:
- issues that need a device that is already rooted or otherwise compromised;
- vulnerabilities in Android itself, in the SSH server, or in third-party libraries, unless YaLa uses them unsafely;
- the configuration of the servers YaLa connects to.

## Security Model

- **Public-key authentication only:** YaLa disables password auth (`PreferredAuthentications=publickey`) and allocates no PTY (`setPty(false)`).
- **Strict host-key verification:** Unknown or changed SSH host keys are rejected until the operator explicitly verifies and pins the SHA-256 fingerprint.
- **Android Keystore encryption:** Imported SSH private keys and optional passphrases are encrypted at rest with an AES-256-GCM key stored in Android Keystore. Android cloud/device backups are disabled (`android:allowBackup="false"`).
- **No phone-home or telemetry:** YaLa connects only to the configured `ssh_host`.
