# Androx Milestone 5 (real Linux VMs): findings and draft plan

Status: **draft, not buildable yet.** It needs a Pixel and one decision from dugcanlift.

## What was found (web search, 2026-12-18; confirm on the device)

- The Android Virtualization Framework (AVF) Java classes are `@SystemApi` and need the
  `MANAGE_VIRTUAL_MACHINE` permission. Ordinary apps cannot get it from the app store or a normal install.
  It can be granted for development with `adb shell pm grant`
  ([AOSP AVF API README](https://android.googlesource.com/platform/packages/modules/Virtualization/+/refs/tags/aml_net_351410000/libs/framework-virtualization/README.md)).
- Custom (Linux) VMs also need `USE_CUSTOM_VIRTUAL_MACHINE`, granted the same way
  ([AOSP custom VM notes](https://android.googlesource.com/platform/packages/modules/Virtualization/+/03569fbd8248b40144a7f124fedca36a32527de2/docs/custom_vm.md)).
- Community projects report also needing a hidden-API exemption set over adb. Unconfirmed, and it weakens a
  platform protection for the whole phone, so Androx should not require it without a separate decision.
- The classes are not in the public SDK, so the app cannot be compiled against them with our plain SDK build;
  it would need reflection or our own stub classes.

## Decision for dugcanlift (before buying hardware)

Real VMs mean every user runs `adb` commands from a computer to grant permissions. Options:
1. **Accept that** (a developer-style home lab tool). Recommended: it is honest and needs no root.
2. Wait until Google opens the API to apps.
3. Keep Androx as a cluster manager for simulated or remote workloads only.

## Draft tasks if option 1

1. Spike on the Pixel: grant the permissions, start a Microdroid VM by reflection, record what is required.
2. A `VirtualizationBackend` behind `NodeBackend`; manifest declares the two permissions only then.
3. UI: show the exact grant commands, and fall back to simulated with a clear label when not granted.
4. Threat model: a VM-hosting node, guest isolation, what a paired peer may start.

## CI/CD checks

`ci.yml` jobs `test`, `scans`, `android-build`, `codeql` must pass. CI cannot run a VM, so device checks are
manual and recorded in the pull request. Nothing has run on GitHub yet.
