# Androx Milestone 1: Core Engine, Simulated Node, CI Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A tested, platform-neutral core library with node identity, a swappable `NodeBackend`, a simulated node, and an exportable versioned cluster state, gated by CI and backed by a threat model.

**Architecture:** Pure Java 17 library with no dependencies beyond the JDK, so it runs on a Mac now and on Android later (portability pillar). Hardware is reached only through `NodeBackend`; this milestone ships `SimulatedBackend`. The Android app, discovery (milestone 2) and AVF backend (milestone 5) come later.

**Tech Stack:** JDK 17 (`javac`, `java`, `java.security`), bash, GitHub Actions with GitHub-provided actions only. Tests use a tiny home-made harness (no JUnit).

**Spec:** `docs/superpowers/specs/2026-12-16-androx-design.md`

## Global Constraints

- No third-party dependencies: no libraries, CI actions, scanners or build tools. Only the JDK, bash and GitHub-provided pieces (`actions/checkout`, CodeQL).
- Platform crypto only (`java.security`, `javax.crypto`); never home-made algorithms.
- Package root `org.androx`; Java 17 source level.
- Security is a headline pillar: deny by default, keys never leave the node, audit everything.
- Never push to GitHub without the scrub described in dugcanlift's global rules; this plan commits locally only.
- Commit messages end with `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`.

## Review Focus

- Starting two workloads with the same name: second is rejected, not silently replaced (Task 3).
- Stopping an unknown or already-stopped workload id: a clear error, no state change (Task 3).
- Starting a workload when free memory or battery is exhausted (battery 0 or memory below the workload's need): refused with a reason (Task 3).
- Loading a node key file that is truncated, edited or the wrong version: refused, never a silently new identity (Task 2).
- Importing cluster state with an unknown version or a corrupt line: refused whole, existing state untouched (Task 4).

---

### Task 1: Repo, build, test harness

**Files:**
- Create: `build.sh`, `test.sh`, `.gitignore`, `README.md`
- Create: `core/src/test/java/org/androx/testing/Check.java`, `core/src/test/java/org/androx/testing/TestMain.java`

**Interfaces:**
- Produces: `Check.equal(Object expected, Object actual)`, `Check.isTrue(boolean cond, String msg)`, `Check.throwsIllegalArgument(Runnable r)`; `TestMain` runs every registered test class and exits non-zero on any failure.

- [ ] **Step 1: `git init` the folder, add `.gitignore` for `build/` and `.DS_Store`, and a README stating the project, "no third-party dependencies", and how to run `./test.sh`.
- [ ] **Step 2: Write the failing test** `SmokeTest.smokeRuns` asserting `Check.equal(4, 2 + 2)`, registered in `TestMain`.
- [ ] **Step 3: Run `./test.sh`; expected FAIL** (script missing).
- [ ] **Step 4: Implement `build.sh`** (`javac --release 17 -d build/main $(find core/src/main -name '*.java')`) and `test.sh` (build main, compile tests into `build/test`, run `java -cp build/main:build/test org.androx.testing.TestMain`). `Check` throws `AssertionError` with expected/actual on failure; `TestMain` prints `PASS name` or `FAIL name: reason` and exits 1 if any failed.
- [ ] **Step 5: Run `./test.sh`; expected `PASS smoke`, exit 0.**
- [ ] **Step 6: Commit** `chore: repo, build scripts, test harness`.

### Task 2: Node identity

**Files:**
- Create: `core/src/main/java/org/androx/identity/NodeIdentity.java`
- Test: `core/src/test/java/org/androx/identity/NodeIdentityTest.java`

**Interfaces:**
- Produces: `NodeIdentity.generate() -> NodeIdentity`; `String nodeId()` (hex SHA-256 of the public key, 64 chars); `byte[] sign(byte[] msg)`; `boolean verify(byte[] publicKey, byte[] msg, byte[] sig)` (static); `byte[] publicKey()`; `void save(Path file)` and `static NodeIdentity load(Path file)`. Algorithm: Ed25519 via `KeyPairGenerator`. File format: header line `androx-identity v1` then base64 private and public key lines. (Production Keystore storage on Android arrives with the Android app; the file form is for the JVM and tests.)

- [ ] **Step 1: Write failing tests:** `nodeIdIs64HexChars`; `signatureVerifiesAndTamperFails` (flip one message byte, verify false); `saveLoadKeepsSameNodeId`; `loadRejectsTruncatedFile`, `loadRejectsWrongVersionHeader`, `loadRejectsEditedPublicKey` (public key not matching private key) each via `throwsIllegalArgument`.
- [ ] **Step 2: Run `./test.sh`; expected FAIL** (class missing).
- [ ] **Step 3: Implement `NodeIdentity`** with the signatures above; `load` derives the public key from the private key and refuses on mismatch; file written with owner-only permissions where the OS supports it.
- [ ] **Step 4: Run `./test.sh`; expected all PASS.**
- [ ] **Step 5: Commit** `feat: node identity with Ed25519 keys`.

### Task 3: NodeBackend and SimulatedBackend

**Files:**
- Create: `core/src/main/java/org/androx/node/{NodeBackend,NodeStats,Workload,WorkloadState,SimulatedBackend}.java`
- Test: `core/src/test/java/org/androx/node/SimulatedBackendTest.java`

**Interfaces:**
- Produces: `record NodeStats(int cpuPercent, long memFreeBytes, int batteryPercent)`; `record Workload(String id, String name, String image, long memBytes, WorkloadState state)`; `enum WorkloadState {RUNNING, STOPPED}`; `interface NodeBackend { String backendName(); NodeStats stats(); Workload start(String name, String image, long memBytes); void stop(String workloadId); List<Workload> list(); }`; `new SimulatedBackend(int cpuPercent, long memFreeBytes, int batteryPercent)`. Failures throw `IllegalArgumentException` (bad name, duplicate, unknown id) or `IllegalStateException` (not enough memory, battery 0).

- [ ] **Step 1: Write failing tests:** `startReturnsRunningWorkload`; `startReducesFreeMemory`; `stopRestoresMemoryAndMarksStopped`; `duplicateNameRejected` (Review Focus 1); `stopUnknownIdRejected` and `stopTwiceRejected` with state unchanged (Review Focus 2); `startRefusedWhenMemoryTooLow` and `startRefusedAtZeroBattery` (Review Focus 3); `blankNameRejected`.
- [ ] **Step 2: Run `./test.sh`; expected FAIL.**
- [ ] **Step 3: Implement** the types and `SimulatedBackend` in memory; workload ids are `w1`, `w2`, ... per backend instance.
- [ ] **Step 4: Run `./test.sh`; expected all PASS.**
- [ ] **Step 5: Commit** `feat: NodeBackend interface and simulated node`.

### Task 4: Versioned cluster state export/import

**Files:**
- Create: `core/src/main/java/org/androx/cluster/ClusterState.java`
- Test: `core/src/test/java/org/androx/cluster/ClusterStateTest.java`

**Interfaces:**
- Consumes: `Workload`, `WorkloadState` (Task 3).
- Produces: `ClusterState.empty()`; `ClusterState withNode(String nodeId, List<Workload> workloads)` (immutable); `Map<String,List<Workload>> nodes()`; `String export()`; `static ClusterState importFrom(String text)`. Format: first line `androx-cluster v1`, then `node <id>` lines each followed by `workload <id>|<name>|<image>|<memBytes>|<STATE>` lines. Names containing `|` or newlines are rejected on `withNode`.

- [ ] **Step 1: Write failing tests:** `exportThenImportRoundTrips`; `importRejectsUnknownVersion` and `importRejectsCorruptLine` and `importRejectsWorkloadBeforeNode`, each asserting `IllegalArgumentException`; `failedImportLeavesExistingStateUntouched` (Review Focus 5); `withNodeRejectsPipeInName`.
- [ ] **Step 2: Run `./test.sh`; expected FAIL.**
- [ ] **Step 3: Implement** `ClusterState` as an immutable value; `importFrom` parses fully before returning, so partial results never escape.
- [ ] **Step 4: Run `./test.sh`; expected all PASS.**
- [ ] **Step 5: Commit** `feat: versioned exportable cluster state`.

### Task 5: CI workflow and home-grown scans

**Files:**
- Create: `.github/workflows/ci.yml`, `scripts/scan-secrets.sh`, `scripts/scan-identifiers.sh`, `scripts/scan-dependencies.sh`
- Test: `scripts/test-scans.sh`

**Interfaces:**
- Produces: each scan script exits 0 when clean and 1 with `file:line` output on a hit. `scan-secrets.sh` greps tracked files for private-key headers and long base64/hex tokens assigned to names like `key`, `token`, `secret`, `password`. `scan-identifiers.sh` greps for email addresses, IPv4 addresses (except `127.0.0.1` and `0.0.0.0`), MAC addresses and `.ts.net` names. `scan-dependencies.sh` fails if any `pom.xml`, `build.gradle*`, `package.json`, `*.jar` or `lib/` directory appears.
- CI jobs (GitHub Actions, public repo): `test` (JDK on the runner, `./test.sh`), `scans` (the three scripts), `codeql` (GitHub's CodeQL for Java). Only `actions/checkout` and GitHub's own CodeQL actions; no other actions.

- [ ] **Step 1: Write failing `scripts/test-scans.sh`:** creates a temp git repo with a fake email, a fake private-key header and a fake `build.gradle`; asserts each scan exits 1 and a clean repo exits 0.
- [ ] **Step 2: Run it; expected FAIL.**
- [ ] **Step 3: Implement the three scripts.**
- [ ] **Step 4: Run `scripts/test-scans.sh` and then each scan on this repo; expected all clean.**
- [ ] **Step 5: Add `ci.yml`.** "Green" = `test`, `scans` and `codeql` all pass on the PR before merge. Document this in README.
- [ ] **Step 6: Commit** `ci: tests, home-grown scans, CodeQL`.

### Task 6: Threat model

**Files:**
- Create: `docs/threat-model.md`

- [ ] **Step 1: Write the model:** assets (node keys, workloads, cluster state), actors (unpaired device on the LAN, stolen phone, malicious workload, malicious admin on cellular), and for each the threats and the planned control from the spec's security rules (pairing code, mutual auth, Keystore, least privilege, audit log, VPN-only UI on cellular). End with "residual risks / unknown until hardware" (AVF control surface, GrapheneOS behaviour).
- [ ] **Step 2: Run `scripts/scan-identifiers.sh`; expected clean.**
- [ ] **Step 3: Commit** `docs: threat model v1`.

---

## Self-review notes

- Spec coverage: node identity, `NodeBackend`, simulated backend, exportable state, CI and threat model are covered. Discovery, web UI, networking, VPN and AVF are later milestones.
- Language call changed from the spec: core is Java (JDK only) instead of Kotlin, to meet the no-third-party rule with zero installs. Spec to be updated.
- Open question for dugcanlift: JUnit is third-party, so tests use a home-made harness; the Android app (milestone 2) needs Gradle and the Android Gradle Plugin. Ask before adding either.
