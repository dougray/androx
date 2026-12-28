# Androx Milestone 5: a small real VM on a Pixel

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Start and stop one kind of real virtual machine (a Microdroid VM running our own tiny program) behind the existing `NodeBackend` interface, without weakening the phone.

**Architecture:** Everything that can be wrong stays in plain Java in `core` and is tested on a Mac: what to tell the user, and the rules for starting a VM. A thin reflection driver in the Android app is the only code that touches the virtualization classes. A probe app confirms on the real phone what the emulator already showed.

**Tech Stack:** Java 17, plain Android SDK tools (no Gradle), the home-made test harness, Google's NDK for one small C file. No third-party code.

**Spec:** `docs/superpowers/specs/2026-12-16-androx-design.md` (milestone 5). Replaces `2026-12-19-androx-milestone-5-draft.md`.

## Read this first: what this milestone can and cannot do

Measured on 2026-12-26 with a throwaway probe on the Android 16 `google_apis` emulator, as an ordinary app, with `hidden_api_policy` and `hidden_api_blacklist_exemptions` both unset:

| Checked | Result |
|---|---|
| `adb shell pm grant` of `MANAGE_VIRTUAL_MACHINE` and `USE_CUSTOM_VIRTUAL_MACHINE` | Both succeeded |
| Reflection on the manager, VM and config members a Microdroid VM needs | Visible |
| `VirtualMachineCustomImageConfig` (builder, kernel, disks) and `setCustomImageConfig` | **Blocked** (`api=blocked`, "denied") |
| The feature `android.software.virtualization_framework`, and the manager service | Absent on the emulator, so no VM was started |

**So a full Linux guest (Debian, Docker) is not reachable without the hidden-API exemption**, which loosens a protection for every app on the phone. What is reachable is a Microdroid VM: a small Android-based VM that runs a native program we ship. It is not a Linux distribution and cannot run Docker.

**Not yet shown:** that any VM actually starts on a retail Pixel with these grants. That is the gate below. Retail builds and newer Android versions may differ from the emulator.

## Decisions for dugcanlift

| # | Question | My recommendation |
|---|---|---|
| D1 | Is Microdroid only (no Linux distribution, no Docker) worth buying a Pixel for? | Only if you want to prove real VM isolation now. If the point was Linux and Docker, do not buy yet |
| D2 | Accept the hidden-API exemption to get a Linux guest? | No. A separate plan would be needed |
| D3 | May a paired phone start a real VM here? | Off by default, one switch per phone |

Task 1 and Task 3 need no phone.

## Global Constraints

- No third-party dependencies (libraries, build tools, CI actions, guest images).
- `adb` permission grants are acceptable; no root (decided 2026-12-19).
- Never set `hidden_api_blacklist_exemptions` or `hidden_api_policy`.
- Anything that is not a real VM must say "simulated". Nothing claims a VM ran unless one did.
- A real VM's image name starts with `vm:`. The only one is `vm:hello`. A simulated backend refuses `vm:` names.
- Never install on or drive a physical phone without dugcanlift's yes at that time; scripts take the serial as an argument.
- Every source file starts with the SPDX line `AGPL-3.0-only` and `Copyright (C) 2026 dugcanlift`.

## Sources

AOSP `libs/framework-virtualization/` in [`platform/packages/modules/Virtualization`](https://android.googlesource.com/platform/packages/modules/Virtualization/+/refs/heads/main/libs/framework-virtualization/) (read from `main`, 2026-12-26):

- `VirtualMachineManager`, `VirtualMachine`, `VirtualMachineConfig` are `@SystemApi`; the custom-image classes are plain `@hide`.
- `MANAGE_VIRTUAL_MACHINE` is `signature|preinstalled|development`, so `pm grant` works.
- A stored VM survives app restarts and reboots, `getOrCreate` ignores a new config for an existing name, and an app update makes an old instance unrunnable.
- `run()` returns before the VM has booted; `STATUS_RUNNING` includes starting and stopping.

## Review Focus

1. The node restarts inside the app (network change, mode switch, Stop node): running VMs must stay listed and counted, and Stop node must stop them.
2. The app is updated or the phone reboots: an old stored VM must never be booted under a new workload.
3. A permission is revoked while a VM is listed as running: the list stops saying running, without crashing.
4. A peer sends a huge or negative memory size, many starts, or an unlisted image: refused before the driver is called.
5. The driver fails in an unexpected way (reflection errors include `LinkageError`): the node keeps running and replies with a refusal.

---

### Task 1: What to tell the user (core)

**Files:**
- Create: `core/src/main/java/org/androx/node/VmReadiness.java`
- Test: `core/src/test/java/org/androx/node/VmReadinessTest.java`

**Interfaces:**
- Produces: `enum VmReadiness { UNSUPPORTED, TOO_OLD, NEEDS_GRANT, API_BLOCKED, READY }` with nested `record VmFacts(int sdk, boolean feature, boolean granted, boolean apiVisible, int capabilities)`, `static VmReadiness of(VmFacts f)`, `String message()`, `static List<String> grantCommands(String packageName)`.

- [ ] **Step 1: Write the failing test**

```java
// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

import java.util.List;
import org.androx.node.VmReadiness.VmFacts;
import org.androx.testing.Check;

public class VmReadinessTest {
    private static VmReadiness of(int sdk, boolean feature, boolean granted, boolean api, int capabilities) {
        return VmReadiness.of(new VmFacts(sdk, feature, granted, api, capabilities));
    }

    public void theFirstThingMissingIsTheThingReported() {
        Check.equal(VmReadiness.UNSUPPORTED, of(36, false, true, true, 3));
        Check.equal(VmReadiness.TOO_OLD, of(35, true, true, true, 3));
        Check.equal(VmReadiness.NEEDS_GRANT, of(36, true, false, false, 0));
        Check.equal(VmReadiness.API_BLOCKED, of(36, true, true, false, 0));
        Check.equal(VmReadiness.UNSUPPORTED, of(36, true, true, true, 0));
        Check.equal(VmReadiness.READY, of(36, true, true, true, 2));
    }

    public void everyMessageExceptReadySaysWorkloadsAreSimulated() {
        for (VmReadiness r : VmReadiness.values()) {
            Check.equal(r != VmReadiness.READY, r.message().toLowerCase().contains("simulated"));
        }
    }

    public void theGrantCommandNamesOnlyThisApp() {
        Check.equal(List.of("adb shell pm grant org.androx.app android.permission.MANAGE_VIRTUAL_MACHINE"),
                VmReadiness.grantCommands("org.androx.app"));
        Check.throwsIllegalArgument(() -> VmReadiness.grantCommands("org.androx.app; reboot"));
    }
}
```

- [ ] **Step 2:** Run `./test.sh`. Expected: compile failure, `cannot find symbol VmReadiness`.
- [ ] **Step 3:** Implement. Checks in order: feature, `sdk >= 36` (only 16 has been looked at), `granted`, `apiVisible`, `capabilities != 0`. Package names must match `[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+`. `READY` says: this phone can run the small `vm:hello` VM; it is not a Linux system.
- [ ] **Step 4:** Run `./test.sh`. Expected: `0 failed`.
- [ ] **Step 5:** `git add core && git commit -m "feat: say exactly what stands between this phone and a VM"`

### Task 2: The probe app (needed for the gate)

A separate package, so the main app gains no permission before the phone has confirmed it is useful. It starts no VM.

**Files:**
- Create: `android/probe/AndroidManifest.xml`, `android/probe/src/org/androx/probe/ProbeActivity.java`, `android/probe/build.sh`, `android/probe/run.sh`
- Modify: `.github/workflows/ci.yml` (`android-build` also runs `android/probe/build.sh`)

**Interfaces:**
- Consumes: `VmReadiness` (compiled in from `../../core/src/main/java/org/androx/node/VmReadiness.java`).
- Produces: log lines tagged `androx-probe`, one `key=value` each: `sdk`, `feature`, `granted`, `method.<class>.<name>`, `service`, `capabilities`, `readiness`.

- [ ] **Step 1:** Manifest: package `org.androx.probe`, `uses-permission` `MANAGE_VIRTUAL_MACHINE`, one exported launcher activity, `allowBackup=false`.
- [ ] **Step 2:** `ProbeActivity`: `getMethod`/`getConstructor` each of these by name and signature, logging `visible` or the exception's simple name (class lookup alone proves nothing: blocked members show up as `NoSuchMethodException`):
  `VirtualMachineManager.{getCapabilities(), create(String,VirtualMachineConfig), get(String), delete(String)}`, `VirtualMachine.{run(), stop(), getStatus()}`, `VirtualMachineConfig$Builder.{<init>(Context), setProtectedVm(boolean), setPayloadBinaryName(String), setMemoryBytes(long), build()}`, and as a control that should stay blocked, `VirtualMachineCustomImageConfig$Builder.<init>()`. All in package `android.system.virtualmachine`. Get the manager with `getSystemService(Class)`; log `service=null` if absent, and log a failed `getCapabilities` as the exception name, not as 0.
- [ ] **Step 3:** `build.sh`: the steps of `android/build.sh` **without** `--debug-mode`; output `android/probe/build/androx-probe.apk`.
- [ ] **Step 4:** `run.sh <serial>`: refuse with no serial; print `settings get global hidden_api_policy` and `hidden_api_blacklist_exemptions` and abort unless both are `null`; for a serial not starting `emulator-`, require the typed word `yes`; install, `pm grant` (report failure, carry on), start, print the `androx-probe` and `Accessing hidden` log lines, then uninstall.
- [ ] **Step 5:** Run `android/probe/build.sh`, then `android/probe/run.sh emulator-<port>` on the test emulator. Expected: every `method.*` line `visible` except the control; `service=null`; `readiness=UNSUPPORTED`.
- [ ] **Step 6:** `git add android .github && git commit -m "feat: a probe that reports what a Pixel will let Androx do"`

### Gate: the probe on the Pixel (with dugcanlift; needs D1 first)

- [ ] `android/probe/run.sh <serial>`; paste the log lines (no serial number or device identifiers) into the pull request.

| Probe says | Next |
|---|---|
| `READY` | Tasks 4 and 5. Nothing has started a VM yet: the first real start in Task 4 is the final proof |
| `NEEDS_GRANT` | The grant failed: record why, stop |
| `UNKNOWN` | The result cannot be trusted; find out why before deciding |
| `API_BLOCKED`, `UNSUPPORTED` or `TOO_OLD` | Stop the milestone. Keep Tasks 1 and 2, record why |

### Task 3: The rules for starting a VM (core)

Can be built before the gate, but is wasted if the answer to D1 is no.

**Files:**
- Create: `core/src/main/java/org/androx/node/VmDriver.java`, `VmBackend.java`
- Modify: `core/src/main/java/org/androx/node/SimulatedBackend.java` (refuse `vm:` images)
- Test: `core/src/test/java/org/androx/node/VmBackendTest.java`, `SimulatedBackendTest.java`

**Interfaces:**
- Produces: `interface VmDriver { void start(String vmName, String image, long memBytes); void delete(String vmName); boolean running(String vmName); }`. `delete` stops and removes the stored VM, and does nothing if there is none. Any method may throw any `RuntimeException`.
- Produces: `final class VmBackend implements NodeBackend`: `VmBackend(VmDriver driver, Set<String> images, long maxMemBytes, int maxRunning, Supplier<NodeStats> stats)`; `backendName()` is `"android-vm"`. The VM name is the workload id (`w1`), never text from a user or peer.

- [ ] **Step 1: Write the failing tests**

```java
// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.node;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.androx.testing.Check;

public class VmBackendTest {
    private static final long MB = 1024 * 1024;

    private static final class FakeDriver implements VmDriver {
        final Set<String> up = new HashSet<>();
        final List<String> calls = new ArrayList<>();
        RuntimeException failStart;
        RuntimeException failDelete;
        RuntimeException failRunning;

        public void start(String vmName, String image, long memBytes) {
            calls.add("start " + vmName);
            if (failStart != null) throw failStart;
            up.add(vmName);
        }

        public void delete(String vmName) {
            calls.add("delete " + vmName);
            if (failDelete != null) throw failDelete;
            up.remove(vmName);
        }

        public boolean running(String vmName) {
            if (failRunning != null) throw failRunning;
            return up.contains(vmName);
        }
    }

    private final FakeDriver driver = new FakeDriver();
    private int battery = 80;
    private final VmBackend backend = new VmBackend(driver, Set.of("vm:hello"), 512 * MB, 2,
            () -> new NodeStats(0, 1024 * MB, battery));

    private Workload start(String name, long mem) {
        return backend.start(name, "vm:hello", mem);
    }

    public void anOldStoredVmIsDeletedBeforeItsNameIsUsedAgain() {
        Workload w = start("../../etc", 256 * MB);
        Check.equal(List.of("delete " + w.id(), "start " + w.id()), driver.calls);
        backend.stop(w.id());
        Check.equal("delete " + w.id(), driver.calls.get(2));
    }

    public void badRequestsNeverReachTheDriver() {
        Check.throwsIllegalArgument(() -> backend.start("a", "/sdcard/evil.img", MB));
        Check.throwsIllegalArgument(() -> backend.start("a", null, MB));
        Check.throwsIllegalArgument(() -> backend.start(" ", "vm:hello", MB));
        Check.throwsIllegalArgument(() -> start("a", 0));
        Check.throwsIllegalArgument(() -> start("a", -1));
        Check.throwsIllegalState(() -> start("a", 513 * MB));
        battery = 0;
        Check.throwsIllegalState(() -> start("a", MB));
        Check.equal(0, driver.calls.size());
    }

    public void memoryAndCountAreCappedAcrossRunningVms() {
        start("a", 100 * MB);
        Check.throwsIllegalState(() -> start("b", Long.MAX_VALUE));
        Check.throwsIllegalState(() -> start("b", 413 * MB));
        Check.throwsIllegalArgument(() -> start("a", MB));
        start("b", 100 * MB);
        Check.throwsIllegalState(() -> start("c", MB));
    }

    public void aVmThatDiedNoLongerCounts() {
        Workload w = start("a", 400 * MB);
        driver.up.clear();
        start("a", 400 * MB);
        Check.equal(2, backend.list().size());
        Check.throwsIllegalArgument(() -> backend.stop(w.id()));
    }

    public void runningVmsAreListedFirstAndOnlyRecentStoppedOnesKept() {
        Workload up = start("up", MB);
        for (int i = 0; i < 40; i++) backend.stop(start("s" + i, MB).id());
        Check.equal(33, backend.list().size());
        Check.equal(up.id(), backend.list().get(0).id());
    }

    public void driverFailuresBecomeRefusals() {
        driver.failStart = new SecurityException("not granted");
        Check.throwsIllegalState(() -> start("a", MB));
        Check.equal(0, backend.list().size());

        driver.failStart = null;
        Workload w = start("a", MB);
        driver.failDelete = new SecurityException("revoked");
        Check.throwsIllegalState(() -> backend.stop(w.id()));
        Check.equal(WorkloadState.RUNNING, backend.list().get(0).state());

        driver.failRunning = new SecurityException("revoked");
        Check.equal(WorkloadState.STOPPED, backend.list().get(0).state());
    }
}
```

and in `SimulatedBackendTest`:

```java
    public void aSimulatedNodeNeverAcceptsARealVmImage() {
        SimulatedBackend b = new SimulatedBackend(0, 1L << 30, 50);
        Check.throwsIllegalArgument(() -> b.start("a", "vm:hello", 1024));
    }
```

- [ ] **Step 2:** Run `./test.sh`. Expected: compile failure, `cannot find symbol VmDriver`.
- [ ] **Step 3:** Implement. All public methods `synchronized` (the driver's `start` returns without waiting for boot, so none blocks for long). `start`, `stop` and `list` first ask `driver.running` about each workload believed running; a throw counts as not running. Compare `memBytes > maxMemBytes - used`. `list()` returns running workloads first, then at most the newest 32 stopped.
- [ ] **Step 4:** Run `./test.sh`. Expected: `0 failed`.
- [ ] **Step 5:** `git add core && git commit -m "feat: VM backend rules, behind a driver"`

### Task 4: The payload and the reflection driver (after the gate)

**Files:**
- Create: `android/native/payload.c`, `android/src/org/androx/app/AvfDriver.java`
- Modify: `android/AndroidManifest.xml` (`MANAGE_VIRTUAL_MACHINE` only), `android/build.sh`

**Interfaces:**
- Consumes: `VmDriver`, `VmReadiness.VmFacts`.
- Produces: `static VmReadiness.VmFacts AvfDriver.facts(Context)`, `static AvfDriver AvfDriver.open(Context)` (null unless `facts` gives `READY`).

- [ ] **Step 1:** `payload.c` exports `int AVmPayload_main(void)`, which sleeps forever. It links no AVF library, so no headers are copied from AOSP. **To verify:** that a payload which never calls "ready" boots and stays up.
- [ ] **Step 2:** `build.sh`: compile it with the NDK's clang for `arm64-v8a` and `x86_64`, add as `lib/<abi>/libandroxhello.so` stored uncompressed (`zip -0`) before `zipalign -p`. If the NDK is absent, stop with a message naming it.
- [ ] **Step 3:** `AvfDriver`: look up every member once; a missing one makes `apiVisible` false. Wrap every call so that any `Throwable` that is not a `RuntimeException`, and the cause inside `InvocationTargetException`, becomes `IllegalStateException`. `start` uses `create` (never `getOrCreate`), `setProtectedVm` true when capabilities include protected VMs, `setPayloadBinaryName("libandroxhello.so")`, `setMemoryBytes`, no debug level set, then `run`.
- [ ] **Step 4:** Run `android/build.sh`. Expected: `built android/build/androx-debug.apk` with both libraries inside (`unzip -l`).
- [ ] **Step 5:** `git add android && git commit -m "feat: run a small Microdroid VM through the platform"`

### Task 5: The app, peers, web page and documents

**Files:** `android/src/org/androx/app/{MainActivity,NodeService,DeviceBackend}.java`, `core/src/main/java/org/androx/join/ClusterNode.java`, `core/src/test/java/org/androx/join/ClusterNodeCommandsTest.java`, `core/src/main/java/org/androx/web/WebAssets.java`, `docs/threat-model.md`, `README.md`; delete `AvfSupport.java` and `AvfSupportTest.java`.

- [ ] **Step 1 (test first):** `ClusterNode.setRemoteStartAllowed(boolean)`, default true. When false, a paired peer's `start` gets a refusal and an audit entry, while `workloads` and `stop` still work. Run `./test.sh`, see it fail, implement, see it pass.
- [ ] **Step 2:** `NodeService` keeps one `AvfDriver` and one `VmBackend` (images `vm:hello`, 1 GiB, 2 VMs) in `static` fields for the life of the process; a node restart reuses them. Stop node calls `stopAll()` and shows its refusal. A `VmBackend` node refuses peer starts from the first message; after each new `ClusterNode` call `setRemoteStartAllowed(prefs.getBoolean("vm_remote", false))`. **To verify on the phone:** that VMs die when the app process dies.
- [ ] **Step 3:** With `VmBackend`, the web page's "allow other devices" option is hidden and ignored: a stolen cookie on plain HTTP must not start real VMs.
- [ ] **Step 4:** The app shows `VmReadiness.message()`, the grant command when `NEEDS_GRANT`, and the peer switch when `READY`. The web page drops its fixed "Simulated workloads" note and labels each row "simulated" unless its image starts with `vm:`.
- [ ] **Step 5:** Threat model v6: guest escape, a paired peer starting VMs, memory and battery exhaustion, what the `adb` grant changes. README: grant, revoke (`adb shell pm revoke`), and that this is not a Linux system.
- [ ] **Step 6 (device check, recorded in the pull request):** start, list, stop, start again, change network mode with a VM up, Stop node, revoke the permission, reboot, update the app.
- [ ] **Step 7:** `git commit -m "feat: real VMs in the app, off for peers by default"`

## CI/CD checks

Public repository, GitHub Actions, `.github/workflows/ci.yml`. **Green means all four jobs pass on the pull request:**

| Job | Runs | Change in this milestone |
|---|---|---|
| `test` | `./test.sh` | New tests from Tasks 1, 3, 5 |
| `scans` | secrets, identifiers, dependencies, and the scans' own test | None. The payload is built from source, so no binary is committed |
| `android-build` | tests, `android/build.sh` | Also `android/probe/build.sh`; needs the runner's preinstalled NDK (Task 4) |
| `codeql` | Java analysis of `core` | None. `payload.c` and the Android sources are not analysed; say so in the pull request |

CI cannot run a VM. Device checks are manual. Before any push to GitHub: the scrub in the account rules, including `gitleaks` over the outgoing commits.

## Hardware

If D1 is yes: a Pixel 8a or newer (9a for longer updates), bought where it can be returned.
