# Androx Milestone 3 Implementation Plan (web UI)

> Executed natively in one session (dugcanlift's workflow), TDD on the JVM.

**Goal:** a secure, loopback-by-default web UI to see nodes, start/stop simulated workloads and view resource graphs.
**Spec:** `docs/superpowers/specs/2026-12-16-androx-design.md`, section "Milestone 3 decisions".
**Tech:** pure Java 17 core + plain-SDK Android app; no third-party code.

## Global Constraints
No third-party dependencies. Commits as `dugcanlift <noreply@example.invalid>`. Nothing pushed to GitHub. Emulators only, never the physical phone. No real IPs/names in files.

## Review Focus
Slow/oversized HTTP requests; DNS-rebinding Host header; cross-site POST; session fixation/expiry; login code brute force; replay of start/stop after restart; truncated or tampered trust file; huge workload lists over a 4096-byte frame; control characters in names.

### Task 1: Persistence and counters
Files: `TrustedNodes` (export/load), `ClusterNode` (store path, clock-seeded counters, persisted last-seen). Tests: round trip, strict rejection of corrupt/truncated/duplicate/oversized files, revocation survives restart, restarted sender still accepted, replay of pre-restart message refused.
### Task 2: Remote workload commands
Files: `ClusterNode` (`workloadsOf`, `startOn`, `stopOn`, local variants), signed `ok`/`err` payloads. Tests: list/start/stop across two nodes, untrusted/revoked refused, bad input refused, audit on both sides, big lists truncated under the frame limit.
### Task 3: HTTP server
Files: `web/MiniHttp.java`. Tests: parsing, limits (header 8 KB, body 4 KB), slow client timeout, connection cap, bad methods, Host check.
### Task 4: Auth and API
Files: `web/LoginCodes`, `web/Sessions`, `web/WebApi`, `web/StatsHistory`. Tests: one-time code, lockout, session expiry/cap/logout, CSRF (Origin, X-Androx), 401 without session, JSON escaping, all endpoints.
### Task 5: Pages
Files: `web/WebAssets` (HTML/JS/CSS). Tests: CSP-compatible (no inline script, no external URLs), served with security headers.
### Task 6: Android wiring and emulator check
Files: `NodeService`, `DeviceBackend`, `MainActivity`, `android/verify-web.sh`. Expected: login by adb-forwarded port returns the cluster JSON; page renders in the built-in browser.
### Task 7: CI, docs, final review
CI unchanged jobs cover new code; update README, threat model v4; final Opus review; fix Important findings test-first.
