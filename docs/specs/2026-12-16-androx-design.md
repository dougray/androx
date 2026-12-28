# Androx: design

Date: 2026-12-16. Status: draft for dugcanlift's approval.

## Intent and why

Androx is a free, open-source cluster manager that turns old Android phones into
nodes of a small, portable home lab. It is inspired by Proxmox VE: a Proxmox-style
web UI to see nodes, start and stop workloads (Linux, containers such as Home
Assistant, Plex or Jellyfin), and watch resources. Each phone brings its own
battery as a built-in backup and can use Wi-Fi or cellular, with a VPN on top.

dugcanlift's why: let people learn home labbing, basic Linux servers and clustering,
using hardware that would otherwise sit in a drawer. Androx is the engine.
**Pocketlab** (a separate, later project) is the learning app that uses Androx.

## Goals

- A node agent that runs on Android and manages one Linux guest per phone.
- Two or more nodes discover each other, join one cluster and show in one UI.
- Start, stop and monitor workloads (containers inside the Linux guest).
- Wi-Fi or cellular selectable per node; a built-in VPN between nodes.
- Whole flow runnable in emulators today via a simulated node backend, with a
  real backend swapped in when a supported phone is available.
- **Secure by design (dugcanlift, 2026-12-16: replicating Proxmox is one thing, doing
  it in a very secure way is another).** Security is Androx's differentiator,
  not a later hardening pass. See "Security and GrapheneOS" and the security
  rules below; every milestone has a security acceptance check.

## Design pillars (dugcanlift, 2026-12-16): security, portability, scalability

These three decide trade-offs whenever they conflict with speed or convenience.
My reading of each, for dugcanlift to correct:

- **Security:** see "Security and GrapheneOS". Deny by default, encrypted and
  authenticated everywhere, least privilege, audited.
- **Portability:** two meanings, both wanted. (1) Physical: a small, battery-backed
  kit that moves with the user and works on Wi-Fi or cellular. (2) Software:
  nothing is welded to one phone model or OS. Androx talks to hardware only
  through a `NodeBackend` interface (simulated, AVF/Linux Terminal, and later
  postmarketOS or other Linux hosts), and the cluster protocol is
  platform-neutral so a non-Android node or an iPhone controller can join later.
  Cluster state lives in an exportable, versioned format.
- **Scalability:** from 2 phones to dozens. No single leader that the cluster
  cannot survive losing: agreement by quorum, state replicated across nodes,
  nodes join and leave without a restart, workload placement chosen by free
  CPU, memory and battery. Limits are measured by the simulated backend
  (hundreds of fake nodes) before real hardware exists.

## Non-goals

- Running real Proxmox, KVM or LXC on a phone (not possible on stock Android).
- Nested VMs inside a phone's guest (unconfirmed, treat as unavailable).
- iPhone as a node (iOS cannot run VMs or containers). iPhone may only be a
  controller or dashboard, later, via Pocketlab.
- postmarketOS or rooted "legacy node" support in v1 (possible later).

## Anti-goals

- Copying code from Homedroid (GPL-3.0) or any other project.
- A teaching app dressed up as infrastructure: Androx must be a real engine,
  not a simulation, once hardware exists.

## Constraints

- No third-party dependencies: no outside libraries, packages, CI actions,
  scanners or build tools. Only what Android/Google, Apple and GitHub ship, or
  our own code. (dugcanlift's account rule.) The Linux guest's own packages (for
  example Docker installed inside Debian) are a workload, not a project
  dependency, but anything the build or CI pulls in is not allowed.
- Official Linux Terminal / Android Virtualization Framework (AVF) baseline:
  Pixel 6 and newer on Android 15+ (unverified, secondary sources). Samsung
  and Snapdragon support is partial and conflicting. Confirm on a real phone
  with `getprop ro.virtualization.supported` and the Developer options entry
  "Linux development environment".
- Android kills background work: the node agent must be a foreground service.
- The VPN must use Android's `VpnService`; the tunnel protocol is ours to write.
- Name: "Androx" is original; do not call it Proxmox-compatible.
- Public open-source repo on GitHub. Scrub rules apply before every push.

## Approaches considered

1. **Android node app plus companion for any phone** (the whole vision). Most
   work; the end goal.
2. **Android only, lessons built in.** Simpler, but mixes engine and teaching.
3. **Guided simulator only.** Quick, but not a real lab.

Picked: build Androx (engine) first, as Android-only, with the teaching app
(Pocketlab) as a separate later project. Reason: homelab-style learning needs a
working engine; separating them keeps Androx useful on its own.

## Decisions made with dugcanlift

- Androx is the free open-source product; Pocketlab uses it.
- Androx first, tested in emulators with a simulated node, hardware later.
- Kotlin on Android's own APIs, no third-party libraries.
- Learning app renamed to Pocketlab.

## My calls (dugcanlift has not agreed to these)

- Language (changed 2026-12-16): the platform-neutral core is Java 17 using
  only the JDK, built with `javac` and bash scripts, tested with a home-made
  harness (no JUnit). This honours the no-third-party rule with no installs
  and keeps the core portable. The Android app wrapper (milestone 2) will need
  Gradle and the Android Gradle Plugin; ask dugcanlift before adding them.
- Node discovery: Android `NsdManager` (mDNS) on the local network.
- Cluster API: HTTP/JSON served by the node agent using the platform
  `java.net` / `HttpURLConnection` stack; web UI is plain HTML/JS served by
  the agent, no frameworks.
- Simulated node backend: an in-process fake that implements the same
  `NodeBackend` interface the real AVF backend will.
- Real backend: drive the AVF Linux VM and containers inside it; exact control
  surface is unknown today and is the main unknown to resolve with hardware.
- Tunnel: a small WireGuard-like design is **not** assumed; the first VPN
  milestone is a plain authenticated, encrypted channel using platform
  `javax.crypto`, then revisit. Never roll novel crypto: use platform primitives.
- Licence: to be chosen by dugcanlift (Apache-2.0 or AGPL-3.0 likely).

## Security and GrapheneOS

GrapheneOS is a hardened Android that only installs on Pixels, so it fits
Androx's Pixel baseline. Findings (today's search, plus my background
knowledge, which should be re-checked against grapheneos.org before we rely
on it):

- Verified boot with rollback protection is required for supported devices
  (from its FAQ).
- It wants hardware virtualization (pKVM on Pixels). Its developers backported
  Android's Linux Terminal / AVF VM support in 2025, with early stability
  complaints and limits (forum posts). Treat "Androx on GrapheneOS" as a
  target to test, not a given.
- Pixel 11 support was blocked on hardware memory tagging (MTE) firmware; a
  December 2026 report says Google's update fixes that (secondary source).
- From background knowledge, not re-verified: hardened_malloc, per-app
  network and sensor permission toggles, USB-C port control, auto-reboot,
  and sandboxed Google Play.

What Androx should take from this:

- Run on a Pixel with verified boot intact and the bootloader locked; document
  GrapheneOS as the recommended hardened OS for nodes.
- The node agent asks for the fewest permissions possible (network, foreground
  service, VPN) and works with network and sensor toggles off.
- Authenticate every node before it joins a cluster; encrypt all node-to-node
  traffic; no unauthenticated management port on any network.
- Keep the web UI off cellular and public networks unless the VPN is up.
- Test the real backend on both stock Android and GrapheneOS.

Security rules for every milestone (my proposals, for dugcanlift to adjust):

- Deny by default: a new node can do nothing until a person approves it with
  a one-time pairing code shown on an existing node.
- Per-node identity keys generated on the phone and stored in Android Keystore
  (platform hardware-backed storage); keys never leave the device.
- Mutual authentication and encryption on all node traffic, built only from
  platform crypto (`javax.crypto`, Keystore); no home-made algorithms.
- Least privilege: workloads run inside the Linux guest, never with access to
  the Android side or other nodes beyond what is granted.
- Management UI requires login, rate limits attempts, and logs every
  action to an audit log that the user cannot silently turn off.
- Secrets scan, dependency scan and CodeQL are required CI gates; a threat
  model is written before milestone 2 and updated each milestone.
- Release builds are signed; updates are verified before install.

## Milestones

1. Skeleton app, node identity, simulated backend, tests.
2. Discovery and join: two emulated nodes form a cluster.
3. Web UI: nodes, workloads, start/stop, resource graphs (simulated data).
4. Network selection (Wi-Fi/cellular) and VPN channel.
5. Real AVF backend on a supported Pixel (needs hardware).

## CI/CD checks

- Repo has no CI today. Step one of the plan adds it.
- Where: GitHub Actions (public repo). Workflows use only GitHub-provided
  actions (`actions/checkout`, CodeQL) and shell, no other third-party actions.
- Runs: unit tests, build, secrets scan (gitleaks is third-party: use a
  home-grown grep scan or ask dugcanlift first), identifier scan (our own script),
  dependency scan (trivially passes if there are no dependencies), CodeQL.
- Green means: every workflow above passes on the PR before merge. Never merge
  with no checks without saying so.

## Open for the builder

- Exact AVF control interface and whether Docker runs in the guest.
- Whether `NsdManager` works between emulators (may need a documented fallback).
- Test layout and package structure.

## Milestone 2 decisions (2026-12-16, approved by dugcanlift)

Scope: Part A, a pure-Java join protocol (this section); Part B, the Android app
with `NsdManager` discovery, built with plain Android SDK build-tools (`aapt2`,
`d8`, `apksigner`) and a bash script, **no Gradle** (dugcanlift's choice).

Part A, my calls:
- Pairing: a one-time code (10 characters from a 32-symbol alphabet, 50 bits,
  from `SecureRandom`) shown on an existing node, with a short expiry and a
  limit on failed attempts. The code is never sent: each side proves it knows
  it with an HMAC-SHA256 (`javax.crypto`) bound to its public key and a nonce.
  This gives mutual authentication using platform crypto only. Residual risk:
  a captured exchange allows offline guessing of a 50-bit code within its
  short lifetime; a real PAKE would mean writing our own crypto, which we avoid.
- Joiner and responder each sign with their ECDSA P-256 identity (proof of key
  possession). The responder records the joiner as trusted; the joiner records
  the responder. Denials are generic (no hint which check failed) and logged.
- After joining, every message is signed and carries a per-sender counter;
  unknown or revoked senders are refused (deny by default). A revoked node id
  cannot rejoin even with a fresh code until an admin clears it.
- Transport is an `Endpoint` interface with an in-memory network now; real
  sockets arrive with the Android app.
- Out of scope for Part A: copying the trust list to third nodes and quorum
  (milestone 3 design), the web UI, VPN.

## Milestone 2B decisions (Part B: Android app, 2026-12-16)

Recon: this Mac has JDK 17, Android SDK platforms 36/37, build-tools 35 to 37
(`aapt2`, `d8`, `zipalign`, `apksigner`), an android-36 emulator image and
several AVDs. Build is plain SDK tools plus bash, no Gradle (dugcanlift's choice).

My calls:
- Keep the Android layer thin. All logic stays in the pure-Java core so it is
  tested on the JVM; the app is a wrapper (service, UI, discovery).
- Real transport is plain TCP carrying our signed messages, length-prefixed,
  size-limited, with timeouts and a connection cap. Messages are signed but
  not yet encrypted; encryption (with the VPN work) is the next security step
  and stays on the threat model until done.
- Fix the fake-responder risk from the review: pairing becomes two-step. The
  joiner learns the responder's fingerprint from the join, shows it, and only
  trusts the responder after a person confirms it matches the fingerprint
  shown on the responder's screen beside the code.
- `minSdk` 33. Where the identity key lives (Android Keystore versus an app-private
  file) is decided by that spike; the file fallback is acceptable for now and
  is recorded in the threat model.
- Discovery: `NsdManager` service type `_androx._tcp`. Two emulators cannot
  see each other's mDNS, so cross-device discovery needs real phones; emulator
  tests pair by typing `host:port` through `adb` port forwarding.
- Not testable without hardware: Keystore attestation, battery behaviour of the
  foreground service, discovery between two phones, AVF Linux VM.

### Finding from the on-device spike (2026-12-16, Android 36 emulator)

Android has **no software Ed25519**: the only provider offering it is the
Keystore's signing-only one, so a node cannot verify a peer's Ed25519 signature
with platform APIs. The identity algorithm therefore changed from Ed25519 to
**ECDSA P-256** (`SHA256withECDSA`), which the JDK and the hardware-backed
Android Keystore both support, keeping the "platform crypto only, never
home-made" rule. `NodeIdentity.fromKeys(...)` wraps a non-exportable Keystore
private key; such an identity can sign but can never be written to a file. On
Android the node identity key is generated inside the Keystore.

## Milestone 3 decisions (web UI, 2026-12-17)

dugcanlift opted out of questions ("just pick the safest default and go"), so these
are my calls, safest first:

- **Where it listens:** the web UI binds to this phone's loopback only by
  default. Opening it from another device is an explicit opt-in in the app,
  bound to the Wi-Fi/LAN address only, with a warning that HTTP is not
  encrypted. Never cellular, never a wildcard address.
- **Login:** a one-time code shown on the phone (same alphabet as pairing,
  2 minute life, wiped after 5 wrong tries). Sessions are random 256-bit
  tokens, HttpOnly + SameSite=Strict cookies, 15 minute idle and 1 hour
  absolute limits, at most 8 at once, logout available.
- **Web hardening:** `Host` must match the bound address (stops DNS rebinding);
  every POST needs a matching `Origin` and an `X-Androx: 1` header (CSRF);
  strict Content-Security-Policy (no inline script, no external resources),
  `nosniff`, `no-store`, `no-referrer`. HTTP/1.1 parsed by our own strict,
  size-limited server (`com.sun.net.httpserver` does not exist on Android).
- **Remote commands:** signed requests `workloads`, `start`, `stop` between
  trusted peers, answered with signed replies and audited on both sides. Any
  trusted peer may command any other (a cluster is one trust domain); that is
  stated in the threat model.
- **Replay safety across restarts:** the signed-message counter is seeded from
  the clock and each receiver's highest-seen counter per peer is persisted, so
  a captured start/stop cannot be replayed after a restart.
- **Persistence:** trusted peers, revocations and last-seen counters are saved
  atomically to a strict-parsed file (closes the milestone 2B review finding).
- **Data:** workloads and graphs are simulated (real VMs wait for hardware);
  real CPU/battery/memory come from the phone. Graph history is an in-memory
  ring buffer sampled every 5 seconds.
- **Assets:** HTML, JS and CSS live as Java text blocks in the core, so they are
  tested on the JVM and need no Android asset packaging. Graphs are drawn on a
  `<canvas>` by our own JS. No framework, no CDN.
- **Non-goals:** TLS (planned with the VPN milestone), multi-user accounts,
  real VM control, an iPhone client.

### CI/CD checks for milestone 3
Same gate as before: GitHub Actions `test`, `scans`, `android-build`, `codeql`
(public repo; never run on GitHub yet). Green means all four pass. Locally:
`./test.sh`, `scripts/test-scans.sh`, the three scans, `android/build.sh`, and
`android/verify-web.sh` on one emulator (login over an adb-forwarded port).


## Milestone 4 decisions (encrypted channel and network choice, 2026-12-18)

dugcanlift said "continue with the build plan and brief me in the morning", and earlier "just pick the safest
default and go", so these are my calls, open to change.

- **Scope:** the spec's milestone 4 is "network selection and a VPN channel". Androx cannot bundle a VPN
  (no third-party code), so this milestone does two things it can do itself: (1) an **encrypted, pinned node
  channel** using the platform's TLS 1.3, and (2) **choosing which network the node listens on**: Wi-Fi
  (default), a VPN interface the user already runs (Tailscale, WireGuard, any), or mobile data (opt-in).
  A built-in VPN and a bundled Tailscale are non-goals: a VPN app the user installs is not our dependency,
  Androx simply listens on its interface.
- **TLS 1.3 only**, JDK/Android JSSE, no library. Each node has a self-signed X.509 certificate for its own
  identity key (ECDSA P-256), made with our own small DER writer (the JDK has no public API for it) and signed
  with the identity key, so on Android the Keystore key never leaves the hardware. The certificate's public key
  IS the node identity, so the TLS peer is identified by the same node id used everywhere else.
- **Pinning, not certificate authorities:** when a node connects to a trusted peer it requires the peer's key
  to match the stored node id and fails closed otherwise. During first pairing the joiner does not yet know the
  responder, so the TLS check accepts any well-formed self-signed certificate; the one-time code proof and the
  human fingerprint check still authenticate the pairing, as before. No client certificates: callers are
  authenticated by the signed messages inside the channel.
- **No plain fallback in the app.** The Android node always uses TLS. The plain TCP transport stays in core
  for tests only.
- **Network choice:** Wi-Fi/Ethernet is the default; VPN and Mobile are explicit choices; there is no
  "any". The node never silently moves to another network: if the chosen one has no address it falls back to
  loopback only (the existing behaviour). Mobile data is opt-in with a warning (carrier NAT usually blocks
  inbound connections and data may cost money). Discovery (mDNS) works only on Wi-Fi/LAN; over a VPN or mobile
  data peers are added by typing host:port.
- **Web UI** stays HTTP on loopback by default. A TLS web UI needs a certificate a browser will trust, which
  is a separate design (a browser warns on self-signed certificates). Non-goal for this milestone; the LAN
  opt-in warning stays.
- **Non-goals:** built-in VPN, relay/NAT traversal, TLS for the web UI, certificate rotation (the certificate
  is derived from the identity and lives as long as the identity).

### CI/CD checks for milestone 4

- Workflow `ci.yml` (GitHub Actions for a public repo; never yet run on GitHub): `test`, `scans`
  (secrets, identifier, dependency), `android-build`, `codeql`. Local equivalents: `./test.sh`,
  `scripts/scan-*.sh`, `scripts/test-scans.sh`, `android/build.sh`.
- Green means all of them pass, plus the emulator checks `android/verify-two-emulators.sh` (now over TLS) and
  `android/verify-web.sh`, before merge into main.
