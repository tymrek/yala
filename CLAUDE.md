# CLAUDE.md: YaLa

Workflow: `~/Rust/dev-workflow/WORKFLOW.md`. `design/` = plans and parking lot (tracked), `docs/` = what exists, `.prompts/` = never tracked.

## Doc map

| File | Authoritative for |
|---|---|
| `STATUS.md` | current state, open questions, next steps; read it first |
| `README.md` | overview, quick start |
| `SECURITY.md` | security model, vulnerability reporting (GitHub private reporting), supported versions, scope |
| `docs/architecture.md` | design of what exists |
| `docs/development.md` | toolchain, build, tests, release signing, code conventions |
| `docs/user-guide.md`, `docs/configuration.md`, `docs/troubleshooting.md` | user documentation |
| `design/security-review-2026-12-16.md` | record that the review took place |
| `design/parking-lot.md` | ideas and scope creep, timestamped |

## Build and test

`./gradlew testDebugUnitTest`, `./gradlew assembleDebug` (JDK 17 and Android SDK 35; setup in `docs/development.md`).
