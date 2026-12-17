# Androx Milestone 2A: Pairing and Join Protocol Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Two simulated nodes pair with a one-time code, authenticate each other, trust each other, and exchange signed status messages, with unknown or revoked nodes refused and every decision audited.

**Architecture:** Pure Java 17 on the JDK, in the existing core. A `ClusterNode` owns an identity, a `PairingService`, a `TrustedNodes` list and an `AuditLog`, and talks through an `Endpoint` interface over an `InMemoryNetwork`. Real sockets and Android discovery are milestone 2B.

**Tech Stack:** JDK 17 (`java.security`, `javax.crypto`, `java.time`), bash, the existing home-made test harness. No third-party code.

**Spec:** `docs/superpowers/specs/2026-12-16-androx-design.md` (see "Milestone 2 decisions" and "Security rules").

## Global Constraints

- No third-party dependencies; platform crypto only, never home-made algorithms.
- Package root `org.androx`; Java 17; tests in `core/src/test/java`, run with `./test.sh`.
- Deny by default: a node can do nothing until paired; denials are generic (no hint which check failed).
- Pairing code: 10 characters from `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`, from `SecureRandom`; never sent over the wire.
- Never push to GitHub without dugcanlift's scrub; commits are local only; commit messages end with `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`; commit author `dugcanlift <noreply@example.invalid>` via `-c`.
- CI gate unchanged: `./test.sh`, `scripts/test-scans.sh`, the three scans (all must pass).

## Review Focus

- Replaying a captured successful `JoinRequest` after the code was used: denied, no second trust entry (Task 5).
- Failed guesses exhausting the code: after `maxAttempts` failures even the correct code is dead (Task 1).
- Expiry boundary: valid strictly before `issuedAt + ttl`, invalid at exactly `ttl` (Task 1).
- Re-joining with a new code by a node that is already trusted: succeeds without duplicating the entry (Task 5).
- Malformed, truncated or oversized messages: rejected as denied with no state change, never an exception to the sender (Tasks 4, 5, 6).
- A signed message replayed with an old counter, or addressed to a different node: refused (Task 6).

---

### Task 1: PairingService

**Files:**
- Create: `core/src/main/java/org/androx/join/PairingService.java`
- Create: `core/src/test/java/org/androx/testing/MutableClock.java` (a `java.time.Clock` subclass with `advance(Duration)`)
- Test: `core/src/test/java/org/androx/join/PairingServiceTest.java`

**Interfaces:**
- Produces: `PairingService(Clock clock, Duration ttl, int maxAttempts, SecureRandom rng)`; `String issue()`; `boolean redeem(Predicate<String> matches)` (consumes and returns true if some unexpired active code satisfies `matches`; otherwise counts one failed attempt and returns false; after `maxAttempts` failures every active code is cleared); `int activeCount()`; `static final String ALPHABET`.

- [ ] **Step 1: Write failing tests:** `issuedCodeIs10CharsFromAlphabet`; `codeWorksOnceThenNever` (second `redeem` false); `codeValidBeforeTtlInvalidAtTtl` (advance `ttl - 1ms` true on a fresh code; new code advance exactly `ttl` false) (Review Focus 2); `failedGuessesExhaustCodeEvenIfNextGuessCorrect` (`maxAttempts=3`: three wrong, then correct → false, `activeCount()==0`); `twoIssuedCodesAreDifferent`; `redeemWithNoActiveCodeCountsNothingAndIsFalse`.
- [ ] **Step 2: Run `./test.sh`; expected FAIL** (class missing).
- [ ] **Step 3: Implement `PairingService`** with codes stored with their expiry; `redeem` drops expired codes first.
- [ ] **Step 4: Run `./test.sh`; expected all PASS.**
- [ ] **Step 5: Commit** `feat: one-time pairing codes with expiry and attempt limit`.

### Task 2: TrustedNodes

**Files:**
- Create: `core/src/main/java/org/androx/join/TrustedNodes.java`
- Test: `core/src/test/java/org/androx/join/TrustedNodesTest.java`

**Interfaces:**
- Produces: `record Peer(String nodeId, byte[] publicKey, String address)`; `TrustedNodes()`; `void trust(Peer p)` (replaces an existing entry with the same node id; refuses a revoked id with `IllegalStateException`); `Optional<Peer> find(String nodeId)`; `void revoke(String nodeId)` (removes trust, blocks the id); `boolean isRevoked(String nodeId)`; `void clearRevocation(String nodeId)`; `List<Peer> peers()` (sorted by node id).

- [ ] **Step 1: Write failing tests:** `trustThenFind`; `trustTwiceKeepsOneEntry` (Review Focus 4); `revokeRemovesAndBlocksTrust`; `clearRevocationAllowsTrustAgain`; `unknownIdNotFound`; `peersSortedByNodeId`.
- [ ] **Step 2: Run `./test.sh`; expected FAIL.**
- [ ] **Step 3: Implement** with a `TreeMap` and a revoked set.
- [ ] **Step 4: Run `./test.sh`; expected all PASS.**
- [ ] **Step 5: Commit** `feat: trusted node list with revocation`.

### Task 3: AuditLog

**Files:**
- Create: `core/src/main/java/org/androx/join/AuditLog.java`
- Test: `core/src/test/java/org/androx/join/AuditLogTest.java`

**Interfaces:**
- Produces: `record AuditEvent(Instant at, String kind, String detail)`; `AuditLog(Clock clock)`; `void record(String kind, String detail)`; `List<AuditEvent> events()` (unmodifiable, oldest first). No delete or clear method exists (the user cannot silently turn it off). `detail` is rejected if it contains a newline.

- [ ] **Step 1: Write failing tests:** `recordsInOrderWithClockTime`; `eventsListCannotBeModified` (`throwsUnsupported`); `newlineInDetailRejected`.
- [ ] **Step 2: Run `./test.sh`; expected FAIL.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run `./test.sh`; expected all PASS.**
- [ ] **Step 5: Commit** `feat: append-only audit log`.

### Task 4: Join messages and proofs

**Files:**
- Create: `core/src/main/java/org/androx/join/JoinCrypto.java`, `JoinRequest.java`, `JoinAccept.java`
- Test: `core/src/test/java/org/androx/join/JoinMessagesTest.java`

**Interfaces:**
- Consumes: `NodeIdentity` (milestone 1).
- Produces:
  - `JoinCrypto.proof(String code, String role, byte[] publicKey, byte[] nonce) -> byte[]` = HMAC-SHA256 keyed with the code's UTF-8 bytes over `"androx-join-v1|" + role + "|"` + publicKey + nonce; `role` is `"joiner"` or `"responder"`; `JoinCrypto.equal(byte[] a, byte[] b)` constant-time (`MessageDigest.isEqual`).
  - `record JoinRequest(byte[] publicKey, byte[] nonce, String address, byte[] proof, byte[] signature)` with `byte[] signedBytes()` (domain `androx-join-req-v1` + the other fields), `byte[] encode()`, `static JoinRequest decode(byte[])`.
  - `record JoinAccept(byte[] publicKey, byte[] proof, byte[] signature)` with `byte[] signedBytes(byte[] joinerNonce)` (domain `androx-join-acc-v1`), `encode()`, `decode(byte[])`.
  - Format: first line `androx-join v1`, second line the kind (`req` or `acc`), then one Base64 or plain line per field. Decode limits: whole message at most 4096 bytes, each field at most 256 bytes, `address` a token without whitespace or `|`. Any violation throws `IllegalArgumentException`.

- [ ] **Step 1: Write failing tests:** `proofDiffersByRoleCodeKeyAndNonce`; `proofIsDeterministic`; `requestRoundTrips`; `acceptRoundTrips`; `decodeRejectsTruncatedWrongVersionWrongKindOversizedAndBadBase64` (Review Focus 5; five assertions with `throwsIllegalArgument`); `equalIsFalseForDifferentLengths`.
- [ ] **Step 2: Run `./test.sh`; expected FAIL.**
- [ ] **Step 3: Implement** the three classes.
- [ ] **Step 4: Run `./test.sh`; expected all PASS.**
- [ ] **Step 5: Commit** `feat: join messages, proofs and strict codec`.

### Task 5: JoinResponder and Joiner

**Files:**
- Create: `core/src/main/java/org/androx/join/Endpoint.java`, `JoinResponder.java`, `Joiner.java`, `JoinDeniedException.java`
- Test: `core/src/test/java/org/androx/join/JoinProtocolTest.java`

**Interfaces:**
- Consumes: `NodeIdentity`, `PairingService` (T1), `TrustedNodes`/`Peer` (T2), `AuditLog` (T3), `JoinRequest`/`JoinAccept`/`JoinCrypto` (T4).
- Produces: `interface Endpoint { byte[] request(byte[] message); }`; `JoinResponder(NodeIdentity self, PairingService pairing, TrustedNodes trusted, AuditLog audit)` with `byte[] handle(byte[] request)` returning an encoded `JoinAccept` on success or the fixed bytes `androx-join v1\ndenied\n` on every failure (never throws); `class JoinDeniedException extends RuntimeException`; `Joiner.join(NodeIdentity self, String selfAddress, Endpoint target, String targetAddress, String code, SecureRandom rng) -> Peer` (the responder as a verified peer; throws `JoinDeniedException` on a denied reply, a bad responder proof or a bad responder signature). The responder keeps a set of seen nonces and denies a repeated nonce before touching the pairing service. Audit kinds: `join.accepted`, `join.denied` (detail never contains the code or proof).

- [ ] **Step 1: Write failing tests:** `joinSucceedsAndBothSidesTrustEachOther`; `wrongCodeDenied` and `trustListUnchanged`; `expiredCodeDenied`; `usedCodeDenied`; `replayedSuccessfulRequestDeniedAndNoSecondEntry` (capture bytes via a recording `Endpoint`, send again) (Review Focus 1); `rejoinWithNewCodeKeepsOneEntry` (Review Focus 4); `forgedSignatureDenied` (request signed by a different identity than its public key); `impersonatingResponderRejectedByJoiner` (responder replies with a proof from a wrong code, expect `JoinDeniedException`); `revokedNodeCannotRejoinEvenWithFreshCode`; `garbageBytesGetDeniedReplyNotException` (Review Focus 5); `auditRecordsAcceptAndDenyWithoutSecrets`.
- [ ] **Step 2: Run `./test.sh`; expected FAIL.**
- [ ] **Step 3: Implement** responder checks in this order: decode, nonce unseen, signature valid for the stated key, then `pairing.redeem(code -> equal(JoinCrypto.proof(code,"joiner",pub,nonce), req.proof()))`, then revoked check (a revoked id consumes no code: check revocation before redeem), then trust and reply.
- [ ] **Step 4: Run `./test.sh`; expected all PASS.**
- [ ] **Step 5: Commit** `feat: mutual-auth join protocol`.

### Task 6: ClusterNode, InMemoryNetwork, signed messages

**Files:**
- Create: `core/src/main/java/org/androx/join/InMemoryNetwork.java`, `SignedMessage.java`, `ClusterNode.java`
- Test: `core/src/test/java/org/androx/join/ClusterNodeTest.java`

**Interfaces:**
- Consumes: everything above plus `NodeBackend`, `NodeStats` (milestone 1).
- Produces:
  - `InMemoryNetwork`: `void register(String address, Endpoint e)`; `Endpoint connect(String address)` (unknown address throws `IllegalArgumentException`).
  - `SignedMessage(String senderNodeId, String recipientNodeId, long counter, byte[] payload, byte[] signature)` with `signedBytes()` (domain `androx-msg-v1` + recipient + counter + payload), `encode()`, `decode(byte[])` (same limits as Task 4).
  - `ClusterNode(String address, NodeIdentity id, NodeBackend backend, Clock clock, InMemoryNetwork net)` registers itself on the network. Methods: `String issuePairingCode()`; `void joinCluster(String peerAddress, String code)`; `NodeStats statusOf(String peerAddress)` (sends a signed `status` request, verifies the signed reply); `void revoke(String nodeId)`; `List<Peer> peers()`; `AuditLog audit()`; `String nodeId()`. Inbound handling: a `join` message goes to `JoinResponder`; a signed message from an unknown or revoked sender, with a bad signature, a wrong recipient, or a counter not greater than the last seen from that sender gets the fixed `denied` bytes and an audit event `msg.denied`; a valid `status` request gets a signed `cpu|mem|battery` reply (domain `androx-rsp-v1`, same counter).

- [ ] **Step 1: Write failing tests:** `twoNodesFormClusterAndExchangeStatus` (A issues code, B joins, each lists the other in `peers()`, `statusOf` returns A's `NodeStats` seen from B, using `SimulatedBackend`); `unpairedNodeStatusRequestDenied`; `revokedNodeStatusRequestDeniedAfterRevoke`; `replayedSignedMessageWithOldCounterDenied` (Review Focus 6); `messageAddressedToDifferentNodeDenied` (Review Focus 6); `tamperedPayloadDenied`; `garbageBytesDeniedNotException`; `fiftyNodesEachPairWithHubAndHubSeesFiftyPeers` (scale smoke test with `SimulatedBackend`).
- [ ] **Step 2: Run `./test.sh`; expected FAIL.**
- [ ] **Step 3: Implement.** Counters start at 1 and increase per sender per recipient; the receiver stores the last counter per sender.
- [ ] **Step 4: Run `./test.sh`; expected all PASS.**
- [ ] **Step 5: Commit** `feat: cluster node with signed messages over in-memory network`.

### Task 7: Threat model, README, scans

**Files:**
- Modify: `docs/threat-model.md`, `README.md`

- [ ] **Step 1:** Update the threat model: move "pairing code, mutual authentication, signed messages, revocation, audit log" from planned to built, add the offline-guessing residual risk (50-bit code, short expiry, attempt limit), and list "trust list replication to third nodes" as an open item for milestone 3.
- [ ] **Step 2:** Add a README section "How pairing works" in plain words (no secrets, no real addresses).
- [ ] **Step 3: Run** `./test.sh`, `scripts/test-scans.sh`, `scripts/scan-secrets.sh`, `scripts/scan-identifiers.sh`, `scripts/scan-dependencies.sh`; expected all clean and green.
- [ ] **Step 4: Commit** `docs: threat model and README for pairing`.

---

## Self-review notes

- Spec coverage: pairing code, mutual auth, deny by default, revocation, audit log, signed messages, simulated multi-node scale smoke test. Trust replication, quorum, web UI, VPN, sockets and Android discovery are later.
- Types: `Peer`, `Endpoint`, `JoinDeniedException`, `AuditLog` are defined in Tasks 2, 5 and 3 and used consistently in Task 6.
- Part B (Android app, plain SDK tools) gets its own plan after this one lands.
