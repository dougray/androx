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
