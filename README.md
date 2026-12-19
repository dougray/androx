<p align="center"><img src="docs/assets/androx-logo.png" alt="Androx" width="480"></p>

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
`test`, `scans` (home-grown secrets, identifier and dependency scans),
`android-build` (builds the APK with the SDK's own tools) and `codeql`. A change
may merge only when all four pass. **These jobs have never run on GitHub yet**:
the repo has not been pushed, so "green" so far means the same steps pass
locally. Run the scans locally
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

5. The new node shows the other node's short fingerprint and asks "does this
   match the other phone?". Nothing is trusted on the new node's side until a
   person confirms.

This runs over real TCP between Android nodes. Since milestone 4 every connection
is TLS 1.3 and pinned: a node only talks to the key it was paired with.

## Build and try the Android app

    android/build.sh                                   # builds android/build/androx-debug.apk
    android/run-on-emulator.sh <avd-name>              # installs on one emulator only
    android/verify-two-emulators.sh <avd-a> <avd-b>    # pairs two emulators, prints PAIRED

    android/verify-web.sh <avd>                        # web UI: login, cluster, start/stop, refusals

The scripts only ever target emulators, never a physical phone.

## The web UI

The node serves a small web UI (nodes, resource graphs, start/stop workloads).
By default it listens on **this phone only** (`http://127.0.0.1:8080`). In the app,
tap "Show web login code" and type the one-time code into the page. To open it from
a laptop, the app has an explicit "Allow other devices on this network" switch;
that web traffic is **not encrypted** (node-to-node traffic is), so only use it on a
network you trust. Workloads and graphs are simulated for now.

## Encrypted channel and network choice

Node-to-node traffic is TLS 1.3 from the platform, with no extra libraries. Each node's
certificate is made from its own identity key and each node pins the key of the peer it
paired with, so there are no certificate authorities. The app's "Change node network"
button picks where the node listens: **Wi-Fi / Ethernet** (default), **VPN** (a VPN app
you run, such as Tailscale or WireGuard; Androx does not bundle one; a commercial VPN is a shared network) or **Mobile data**
(opt-in with a confirmation; may cost money, and other people on the carrier network might reach the node's port). The web UI's "allow other devices" switch exists only in Wi-Fi mode. It never
switches networks by itself; with no address on the chosen network the node is
reachable on this phone only. Over a VPN or mobile data, nodes are paired by typing
`host:port` because local discovery works on the local network only.

## Real Linux VMs (not built)

Workloads are simulated. The app shows whether a phone reports Android virtualization, but running
real VMs needs permissions that only `adb` can grant; see
[the milestone 5 draft](docs/superpowers/plans/2026-12-19-androx-milestone-5-draft.md).

## Licence

Androx is free and open-source software, licensed under the **GNU Affero General Public License v3.0 only** (AGPL-3.0). See [LICENSE](LICENSE).

In plain words: you may use, study, change and share Androx. If you distribute it, or run a modified version as a network service for others, you must make your version's source available under the same licence. Anything built from Androx stays free and open source.

## Credit

Concept, design and code by **dugcanlift**. The idea of turning old phones into a secure, portable home-lab cluster, and the design record in `docs/`, are credited to dugcanlift. If you build on Androx or its ideas, please keep the notices in `NOTICE` and the source files and credit the project (see `CITATION.cff`).

Androx is an independent project. It is not affiliated with or endorsed by Proxmox.
