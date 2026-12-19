# Androx threat model, v5

Status: v5, updated for milestone 4 (encrypted node channel and network choice).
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

## Built in milestone 4 (encrypted node channel, network choice)

- **Node traffic is now encrypted.** Every connection between nodes is TLS 1.3 from the platform (JSSE/Conscrypt, no libraries). Each node's certificate is self-signed for its identity key, so the TLS peer is the node id. A node connecting to a paired peer requires the peer's key to hash to the stored node id and **fails closed** otherwise (an impostor on a paired address is refused before any request is sent; tested). An eavesdropper now sees only that two phones talk, their addresses, sizes and timing.
- **First pairing is the exception:** nothing is pinned yet, so the joiner accepts any well-formed certificate. The channel is encrypted but the other end is not yet known to be the right phone; that step is authenticated by the one-time code proof and the human fingerprint check, unchanged. An active attacker on the path can sit in the middle of that exchange: it sees the public keys and the joiner's proof, so the offline code-guessing attack described under residual risks below works the same way (TLS does not remove it, and an unpinned on-path attacker can now do it transparently). The 2-minute code lifetime, `cancelPairingCodes()` and the fingerprint check remain the defences.
- **Pins are by address.** The pin is looked up by the address stored for the peer. If a peer's address changes (for example a new DHCP lease) connections fail closed until it is paired again; nothing falls back to an unpinned connection to a paired peer.
- **Dates are not checked.** Certificates carry a fixed, very wide validity window and `checkPeer` ignores dates: the pinned key is the only trust anchor (anyone holding the key could write any dates), and a phone with a wrong or reset clock must not be locked out.
- **No plain fallback** in the Android app. The plain TCP transport exists in core for tests only.
- **Keystore key:** the identity key signs the TLS handshake inside the Keystore and never leaves it. Keys made before this milestone cannot (they lacked the no-digest permission), so the app refuses to start with one and shows "Could not start: ... clear this app's data" on the main screen; it never silently makes a new identity. Pre-release only.
- **Network choice:** the user picks Wi-Fi/Ethernet (default), a VPN interface (tun, wg, tailscale; private or the 100.64/10 shared range) or mobile data. There is no "any": a mode never uses another mode's interface, and with no address on the chosen network the node listens on loopback only. Public and loopback addresses are never chosen. Each mode is one explicit tap (the app never passes through another network on the way), and mobile data needs a second confirmation. Local discovery (mDNS) runs only in Wi-Fi mode.
- **VPN and mobile are shared networks.** A VPN's address range can hold other customers of a commercial VPN, and carrier ranges can hold other subscribers. Strangers there can reach the node's port and try to connect: they cannot pair without a code the user shows and cannot be mistaken for a paired peer (pinning), but they can use up connection slots and force handshake work (see below). The app says so on screen. Androx does not include a VPN; a VPN app you run (Tailscale, WireGuard) provides the network, and the node's own encryption sits on top. Peers over a VPN are added by typing host:port.
- **The plain-HTTP web UI is offered to other devices only in Wi-Fi mode.** In VPN or mobile mode the "allow other devices" opt-in is hidden and ignored, so the unencrypted page and its session cookie never go onto those networks (it stays reachable on this phone only).
- **Handshake cost (residual):** every inbound connection, from anyone who can reach the port, makes the node do a key exchange and a hardware-backed signature, and every outgoing request is a full handshake (no session resumption). This is bounded by the connection cap and deadlines but costs battery and can be used to block pairing (no data exposure).
- **Pins are looked up by address** (not by the target node id). A trust file with two peers at one address would make one unreachable; connections fail closed. Re-pairing a re-installed device at its old address needs the old entry revoked first.
- **Still not encrypted:** the web UI on the LAN opt-in (HTTP), and the web UI's loopback traffic (it never leaves the phone). Certificate rotation is not built: the certificate lives as long as the identity.
- **Residual:** TLS does not hide traffic metadata, and a compromised paired node can still command its peers (one trust domain).

## Built in milestone 3 (web UI, remote commands, persistence)

- **Web UI exposure:** listens on loopback only by default. "Allow other devices" binds it to the Wi-Fi/LAN address only (never cellular, never a wildcard) and shows a warning, because HTTP is **not encrypted**: on that network an eavesdropper can read the page and steal the session cookie. Use only on a trusted network; milestone 4 encrypted node traffic but not the web UI.
- **Login:** one-time 10-character code shown on the phone (2 minutes, at most 4 live; wrong guesses are deliberately not punished, because wiping codes would let anyone who can reach the port lock the owner out, and 31^10 codes make guessing hopeless). Sessions are 256-bit random tokens (only their hash is kept), HttpOnly + SameSite=Strict, 15 minutes idle / 1 hour absolute, at most 8, with logout.
- **Browser attacks:** `Host` must match a bound address (DNS rebinding); every API request (GET too) needs `X-Androx: 1`, and POSTs also need a same-origin `Origin` and `X-Androx: 1` (CSRF); strict CSP with no inline script, no external resources, `nosniff`, `no-store`, `no-referrer`, `X-Frame-Options: DENY`; the page script only uses `textContent` (a test forbids `innerHTML`); JSON output escapes `<`, `>`, `&` and control characters.
- **Our own HTTP parser:** GET/POST only, 8 KB headers, 4 KB body, per-read timeout, overall deadline, 8-connection cap, no chunking or keep-alive. Requests to one peer are sent one at a time so their counters arrive in order. Remaining risk: a LAN neighbour (when the LAN switch is on) can hold the 8 connections for a few seconds at a time; the loopback default avoids this.
- **Remote commands:** `workloads`, `start`, `stop` are signed requests with signed replies, strict argument limits, and audit entries on both sides. **Any trusted peer can start or stop workloads on any other**: a cluster is one trust domain, so pair only phones you control. Revoke removes that power immediately.
- **Replay across restarts:** counters follow the clock and each node persists the highest counter seen per peer, so a captured command cannot be replayed after a restart. A sender whose clock is set far forward leaves the receiver expecting huge counters, so after the clock is corrected that sender is refused until the receiver revokes it, clears the revocation and pairs again (plain re-pairing keeps the stored counter). A counter is kept even across revoke, so messages sent before a revoke stay dead after re-trust.
- **Persistence:** trusted peers, revocations and counters are saved atomically (owner-only where supported); a corrupt file stops the node rather than silently forgetting revocations. A change is applied only if it was saved (a failed save is undone and reported), the file is synced to disk before it replaces the old one, and peer addresses are validated so the node can never save something it cannot reload. This closes the 2B finding that revocations were lost on restart. The audit log is still in memory only.
- **The web UI controls only simulated workloads today;** nothing it starts runs a real process.
- Debug builds also log the web login code (tag `androx-web-debug`), like the pairing code. Never ship the default build; use `RELEASE=1 android/build.sh`.

## Built in milestone 2B (real TCP, Android app)

- Transport: length-prefixed frames (max 4096 bytes) over TCP with a connection cap, per-read timeout and an overall deadline. Messages were **signed but not encrypted** at this milestone (encrypted since milestone 4): an eavesdropper on the same network can read statuses and see who talks to whom; they cannot forge or replay them.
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

- Each source address may open at most 120 connections per 10 seconds; extra connections are closed before any handshake or read, so one neighbour cannot use up the connection slots or force endless handshakes. The limit is per address, so several attackers (or one behind shared NAT, such as a carrier or VPN) can still occupy the fixed connection cap and block pairing (denial of service, no data exposure). Behind NAT, all users of one address share a limit.
- Every 15 seconds the node checks the chosen network's address and restarts on it if it appeared, vanished or changed (never on another network). A change must be seen on two checks in a row. A restart drops web sessions, live pairing codes, graph history and the in-memory audit log; the replaced node object can no longer write the trust file.
- The app's screens are marked secure (no screenshots or recents preview), the pairing-code field asks the keyboard not to learn, and shown codes disappear after two minutes.

- Offline guessing by a fake responder: the realistic attack is an active one. A fake node (for example one advertised through local discovery) collects the joiner's proof, answers "denied" so the real code stays live, brute-forces the 50-bit code offline, then pairs with the real cluster as itself. Mitigations so far: a 2-minute code lifetime and `cancelPairingCodes()`, which the user should use after any failed join they do not understand. Fingerprint confirmation now exists (milestone 2B). Still to consider: a password-authenticated key exchange if we are willing to write that crypto ourselves.
- Trust list is not yet copied to third nodes: a node trusts only the nodes it paired with directly. Replication and quorum are milestone 3.
- Node traffic is encrypted since milestone 4 (see above); the web UI over HTTP on the LAN opt-in is not.
- The audit log lives in memory only and keeps the newest 10,000 events (older ones are dropped and counted) so spam cannot exhaust memory; persistence, coalescing repeated denials and tamper evidence are planned.
- Peers are identified by node id; the address a joiner gives is only a routing hint. It is restricted to host/port characters, and a join claiming an address another trusted peer already uses is refused. Nothing yet proves a peer actually controls its address.

- How AVF's Linux VM exposes control and how strong its isolation is on each phone.
- Behaviour on GrapheneOS versus stock Android, including network and sensor toggles.
- Keystore availability and attestation on older phones.
- Cellular carrier networks may block or expose inbound ports in ways we cannot test yet.
- The simulated backend proves logic, not isolation.
