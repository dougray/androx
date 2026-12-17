# Androx threat model, v3

Status: v2, updated for milestone 2A (pairing and join protocol, simulated network).
Update at every milestone. Controls marked "planned" do not exist yet.

## Assets

- Node private keys (identity; whoever holds one is that node).
- Workloads and their data inside each node's Linux guest.
- Cluster state (which node runs what) and the management UI.
- The user's Wi-Fi and cellular connections and the phone's other apps.

## Actors and threats

| Actor | Threat | Planned control |
|---|---|---|
| Unpaired device on the same Wi-Fi | Joins the cluster or reads node traffic | Deny by default; one-time pairing code shown on an existing node; mutual authentication; all node traffic encrypted |
| Same device, spoofing a node id | Claims to be an existing node | Node id is the hash of its public key; messages are signed (`NodeIdentity`, built) |
| Thief with a stolen phone | Extracts keys, joins the cluster later | Keys in Android Keystore (planned); locked bootloader and verified boot; an admin can revoke a node and the cluster rejects its key |
| Malicious or compromised workload | Escapes the guest, reads other workloads or the Android side | Workloads run only inside the Linux guest; least privilege; guest has no access to node keys |
| Attacker on cellular or the internet | Reaches the management UI | UI is off cellular and public networks unless the VPN is up; login with rate limiting |
| Malicious or mistaken admin | Wipes workloads, hides actions | Every action is written to an audit log the user cannot silently turn off |
| Tampered update or build | Ships a bad node agent | Signed releases; updates verified before install; CI scans (secrets, identifiers, dependencies, CodeQL) |
| Malformed or hostile input | Crashes a node or corrupts state | Strict parsing: key files and cluster state are rejected whole, never partially loaded (built and tested) |

## Built in milestone 2B (real TCP, Android app)

- Transport: length-prefixed frames (max 4096 bytes) over TCP with a connection cap, per-read timeout and an overall deadline. Messages are **signed but not encrypted**: an eavesdropper on the same network can read statuses and see who talks to whom; they cannot forge or replay them.
- Fingerprint confirmation is built: the joiner trusts a responder only after a person compares the fingerprints. This stops someone who knows the code from impersonating the real responder, if the person actually compares them. It does **not** close the fake-responder attack below (there the fake answers "denied", so no fingerprint is shown, and the attacker later joins the real node), and the responder side still trusts a joiner on the code alone: a person who sees the code on screen can pair first, and Decline on the joiner does not un-trust it on the responder. Revoke on the responder is the remedy.
- Identity key storage: on Android the key is generated inside the hardware-backed Keystore and cannot be read by the app or copied off the phone; JVM and headless nodes use an owner-only key file that refuses corruption instead of regenerating.
- Foreground service exposure: the node listens on one TCP port, bound to the Wi-Fi/Ethernet private address only (never cellular, never a wildcard). Anything on that LAN can open connections and try pairing codes; the attempt limit, 2-minute code life and generic denials are the defence. The service runs only while the app's node is started and the user can stop it from the app.
- Discovery: the mDNS advertisement carries only a random service name and the port, never a node id or fingerprint. Anyone on the LAN can see that an Androx node exists.
- Debug-only: debuggable builds log the pairing code (tag `androx-pairing-debug`) so the two-emulator check can read it. `android/build.sh` builds debuggable by default; `RELEASE=1 android/build.sh` builds without the flag and without the log. Debuggable builds also allow `run-as`. Never ship the default build.
- The app does not back itself up (`allowBackup=false`).

## Built in milestone 2A (pure-Java core, in-memory network only)

- One-time pairing codes (10 characters, 50 bits, short expiry, wiped after too many failed attempts). The code is never sent: both sides prove they know it with HMAC-SHA256 bound to their key and a nonce, so pairing is mutual.
- Each side also signs with its ECDSA P-256 identity; the responder checks the signature before it touches the pairing code, so a request with a broken signature cannot burn attempts. Keys are free to generate, though, so a stranger with fresh keys *can* burn attempts: the limit is set high (1000) because guessing a 50-bit code online is not the threat, and per-source limits are NOT built yet (anyone on the LAN can burn all attempts or fill the 32-connection cap and block pairing; planned). When the codes are wiped this way an audit event `pairing.exhausted` is recorded.
- Replayed join requests are refused; a revoked node id cannot rejoin even with a fresh code until an admin clears it.
- Every message after pairing is signed, addressed to one recipient and carries a per-sender counter: unknown, revoked, mis-addressed, tampered and replayed messages get a generic denial and an audit entry.
- An append-only audit log records joins, denials, and revocations without recording codes or proofs.
- All parsing is strict and size-limited; malformed input never throws to the sender.

## Built in milestone 1

- ECDSA P-256 node identity from the platform provider (Ed25519 is not available in software on Android, so it was not used); key files refuse truncation,
  version mismatch and key mismatch; saved with owner-only permissions where supported.
- Versioned cluster state that rejects any corrupt or unknown input as a whole.
- No third-party code in the build or in CI.

## Residual risks and unknowns until real hardware

- Trusted peers and revocations are kept in memory only: stopping or restarting the node (or a phone reboot) forgets all pairings **and revocations**, so a revoked node can pair again after a restart. Persisting both is the next milestone.
- Pairing is not rate-limited per source and the listener has a fixed connection cap, so a LAN neighbour can block pairing (denial of service, no data exposure).
- If Wi-Fi is down at start the node listens on loopback only and does not rebind when Wi-Fi returns.

- Offline guessing by a fake responder: the realistic attack is an active one. A fake node (for example one advertised through local discovery) collects the joiner's proof, answers "denied" so the real code stays live, brute-forces the 50-bit code offline, then pairs with the real cluster as itself. Mitigations so far: a 2-minute code lifetime and `cancelPairingCodes()`, which the user should use after any failed join they do not understand. Fingerprint confirmation now exists (milestone 2B). Still to consider: a password-authenticated key exchange if we are willing to write that crypto ourselves.
- Trust list is not yet copied to third nodes: a node trusts only the nodes it paired with directly. Replication and quorum are milestone 3.
- Encryption of node traffic on real sockets (and a VPN) is still planned; see milestone 2B above.
- Messages after pairing are signed but not encrypted yet.
- The audit log lives in memory only and keeps the newest 10,000 events (older ones are dropped and counted) so spam cannot exhaust memory; persistence, coalescing repeated denials and tamper evidence are planned.
- Peers are identified by node id; the address a joiner gives is only a routing hint. It is restricted to host/port characters, and a join claiming an address another trusted peer already uses is refused. Nothing yet proves a peer actually controls its address.

- How AVF's Linux VM exposes control and how strong its isolation is on each phone.
- Behaviour on GrapheneOS versus stock Android, including network and sensor toggles.
- Keystore availability and attestation on older phones.
- Cellular carrier networks may block or expose inbound ports in ways we cannot test yet.
- The simulated backend proves logic, not isolation.
