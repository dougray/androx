# Androx Milestone 4 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. Steps use checkbox syntax.

**Goal:** Encrypt and pin node-to-node traffic with TLS 1.3, and let the user choose the network the node listens on (Wi-Fi, VPN, mobile).

**Architecture:** `NodeTls` (identity package) builds a self-signed X.509 certificate from a `NodeIdentity` and SSL contexts that pin the peer's node id. `TcpNetwork` optionally wraps sockets in TLS. `LanAddress` gains a `NetworkMode`. The Android service and UI wire both.

**Tech Stack:** pure Java 17 JSSE, no libraries; Android plain SDK tools.

**Spec:** docs/superpowers/specs/2026-12-16-androx-design.md ("Milestone 4 decisions").

## Global Constraints

- No third-party dependencies of any kind (dugcanlift's account rule). No new Android permissions without a ledger note.
- Test harness: public no-arg methods of `*Test` classes with `Check`; `javac -Xlint:all -Werror`.
- Identifier scan: no IP literals in files; build fixtures from fragments.
- Every source file starts with the two SPDX/copyright header lines.
- Commits: `-c user.name="dugcanlift" -c user.email="noreply@example.invalid"`, ending with the Co-Authored-By line.

## CI/CD checks

Workflow `ci.yml` jobs `test`, `scans`, `android-build`, `codeql` on GitHub Actions (public repo; never yet run). Local: `./test.sh`, `scripts/scan-*.sh`, `scripts/test-scans.sh`, `android/build.sh`, `android/verify-two-emulators.sh`, `android/verify-web.sh`. Green = all pass before merge.

## Review Focus

- A peer presenting a different key than the pinned node id must be refused before any request is sent.
- A plain (non-TLS) client talking to a TLS listener, and the reverse, must fail without hanging.
- A client that opens TLS and stalls in the handshake must not hold a connection slot beyond the deadline.
- Certificates with the wrong curve, unsigned/forged signature, expired dates or extra chain entries must be refused.
- Network mode never falls back to another network silently.

### Task 1: Node certificate and pinning contexts
**Files:** Create `core/src/main/java/org/androx/identity/NodeTls.java`; Test `core/src/test/java/org/androx/identity/NodeTlsTest.java`.
**Interfaces:** Produces `static X509Certificate NodeTls.certificate(NodeIdentity, Instant now)`, `NodeTls(NodeIdentity, Clock, Function<String,String> expectedNodeIdForAddress)`, `SSLServerSocketFactory`-free helpers `SSLSocket NodeTls.serverSocket(Socket)` and `SSLSocket NodeTls.clientSocket(Socket, String address)`.
- [ ] Tests: cert parses with `CertificateFactory`, public key equals identity key, self-signature verifies, valid now; tampered cert refused by pin check; wrong id refused; unknown (null expected) accepted if well formed; non-P-256 refused.
- [ ] Implement DER writer, key manager, trust manager.
### Task 2: TLS in TcpNetwork
**Files:** Modify `join/TcpNetwork.java`; Test `join/TcpNetworkTlsTest.java`.
- [ ] Tests: round trip over TLS; pinned wrong key refused; plain client vs TLS server fails; TLS client vs plain server fails; stalled handshake freed by deadline.
- [ ] Add constructor `TcpNetwork(int, int, NodeTls)`.
### Task 3: ClusterNode over TLS
**Files:** Test `join/ClusterNodeTlsTest.java`; small ClusterNode hook if needed.
- [ ] Pair two nodes over TLS TcpNetwork, status works; after pairing a peer on the pinned address with another identity is refused.
### Task 4: Network modes
**Files:** Modify `join/LanAddress.java`, create `join/NetworkMode.java`; Test `LanAddressTest`.
- [ ] Wi-Fi default as before; VPN picks tun/wg/tailscale interfaces with a private or 100.64/10 address; MOBILE picks rmnet/ccmni/pdp interfaces; never a different mode's interface.
### Task 5: Android wiring, UI, emulator checks
- [ ] NodeService uses TLS, pins by trusted-peer address; pref `net_mode`; MainActivity selector with warnings; two-emulator script and web script still pass.
### Task 6: Docs, threat model v5, final review.
