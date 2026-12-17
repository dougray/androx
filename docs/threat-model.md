# Androx threat model, v1

Status: written before milestone 2 (discovery and join), per the design doc.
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

## Built so far (milestone 1)

- Ed25519 node identity from the platform provider; key files refuse truncation,
  version mismatch and key mismatch; saved with owner-only permissions where supported.
- Versioned cluster state that rejects any corrupt or unknown input as a whole.
- No third-party code in the build or in CI.

## Residual risks and unknowns until real hardware

- How AVF's Linux VM exposes control and how strong its isolation is on each phone.
- Behaviour on GrapheneOS versus stock Android, including network and sensor toggles.
- Keystore availability and attestation on older phones.
- Cellular carrier networks may block or expose inbound ports in ways we cannot test yet.
- The simulated backend proves logic, not isolation.
