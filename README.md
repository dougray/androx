# Androx

Androx is a free, open-source, security-first cluster manager that turns old
Android phones into nodes of a small, portable home lab. It is inspired by
Proxmox VE but is an independent project, not compatible with or affiliated
with Proxmox.

Pillars: security, portability, scalability. See `docs/superpowers/specs/`.

**No third-party dependencies**: only the JDK, bash, and GitHub-provided CI.

## Run the tests

    ./test.sh

## CI and what "green" means

Workflow `.github/workflows/ci.yml` (GitHub Actions, public repo) runs
`test`, `scans` (home-grown secrets, identifier and dependency scans) and
`codeql`. A change may merge only when all three pass. Run the scans locally
with `scripts/scan-*.sh` and `scripts/test-scans.sh`.

## How pairing works

A new node joins a cluster only when someone approves it with a one-time code.

1. An existing node shows a short code. It works once and expires in minutes.
2. The new node enters the code. The code is never sent over the network:
   each side proves it knows the code, so the new node also knows it is
   talking to the real cluster.
3. Both sides check each other's cryptographic identity, then trust each other.
4. From then on every message is signed and numbered. Messages from strangers,
   removed (revoked) nodes, or replays of old messages are refused, and every
   decision is written to an audit log.

Right now this runs between simulated nodes in memory. Android discovery and
real network transport come next.
