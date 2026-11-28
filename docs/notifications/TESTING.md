# Testing — JVM gates, device kit, self-test

Code: `54cbfc8` on `merge/rc1`. JVM totals below are the actual XML aggregate at that commit.
Device commands are read-only unless a brief explicitly allows a post; nothing here was re-run on
hardware for this document.

## 1. JVM gate

The lock and the two heap caps are part of the gate; do not raise workers or memory when the host
is under pressure. Run from the repo root:

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME=/home/abdulkarim/Android/Sdk
flock /tmp/autoexpand-gradle.lock ./gradlew --max-workers=2 \
  -Dorg.gradle.jvmargs=-Xmx1536m -Dkotlin.daemon.jvmargs=-Xmx1024m \
  :app:testDebugUnitTest --rerun-tasks
flock /tmp/autoexpand-gradle.lock ./gradlew --stop
```

Expected at `54cbfc8` (35 XML files in `app/build/test-results/testDebugUnitTest/`):

| tests | failures | errors | skipped |
|---:|---:|---:|---:|
| **310** | **0** | **0** | **4** |

Static gates, all clean at `54cbfc8`:

```bash
git diff --check
# exit 0, no output

grep -rnE 'catch[[:space:]]*\([^)]*\)[[:space:]]*\{[[:space:]]*\}' \
  app/src/main/java/io/github/kvmy666/autoexpand/hook \
  app/src/main/java/io/github/kvmy666/autoexpand/report \
  app/src/main/java/io/github/kvmy666/autoexpand/selftest | wc -l
# 0
```

`LegacyKnownFailures` is the four skipped tests. It encodes owner bugs 1–4 as the **legacy**
model's expected end state; each test first calls
`assumeTrue(System.getenv("LEGACY_KNOWN_FAILURES") == "1")`, so the normal suite reports four skips
and an explicit `LEGACY_KNOWN_FAILURES=1` run is 4/4 red on the legacy model. They are not
live-engine failures.

`app/src/test/java/io/github/kvmy666/autoexpand/hook/notif/spec/LegacyKnownFailures.kt:10-23` —
`The four owner bugs, asserted as the **owner's** expected end state.` / `without the variable the
four methods are reported as *skipped*, not failed.`; `:52` — `assumeTrue(System.getenv("LEGACY_KNOWN_FAILURES") == "1")`.

## 2. Device kit (read-only)

Rules: `adb logcat`, `dumpsys`, `getprop`, `screencap`, `uiautomator dump` are read-only. No
install, no `input`, no SystemUI restart, no `cmd notification post` on a deviceless brief; a post is
allowed only when the brief says so. Do not put a device address, serial or account in a doc or a
report.

The 16 MB tip matters on SystemUI boot: a small ring evicts the install/caps lines before the app
can read them.

```bash
adb shell logcat -G 16M
adb logcat -c
# … restart/observe per the brief …
adb logcat -d -v time -s 'AENotif:D' 'AENotifProbe:D'
```

If a filtered capture is empty, capture all and grep by tag:

```bash
adb logcat -d -v time > /tmp/ae_device.log
grep -nE 'notif |hud |group |ls gate|diag ' /tmp/ae_device.log
```

Read-only state and frame capture:

```bash
adb shell dumpsys notification
adb shell getprop ro.build.display.id
adb exec-out screencap -p > /tmp/ae_frame.png
adb shell uiautomator dump /sdcard/ae-window.xml && adb pull /sdcard/ae-window.xml /tmp/
```

Tags: `AENotif` (engine), `AENotifProbe` (opt-in probe), `AETest` (self-test log read),
`TweaksHud` (swipe + max-lines, `app/src/main/java/io/github/kvmy666/autoexpand/hook/HudSwipeToggle.kt:24`
and `app/src/main/java/io/github/kvmy666/autoexpand/hook/MaxLinesClamp.kt:18`), `AutoExpand`
(top-level hook errors). `TweaksLS` is the deleted Engine-1 lock-screen tag; this build does not
emit it.

## 3. On-device self-test

The runner posts 13 scenarios, waits the scenario window, takes a diag dump before and after, then
slices the module log to the window. Verdicts are pure functions of that evidence.

Scenarios (`app/src/main/java/io/github/kvmy666/autoexpand/selftest/SelfTestModel.kt:36-53`):
`hud-single`, `hud-update`, `hud-group-summary-first`, `hud-group-child-first`,
`hud-stale-fresh`, `hud-when-zero`, `hud-cancel`, `hud-messaging`, `hud-ongoing`,
`hud-custom-view`, `shade-single`, `shade-group`, `lockscreen-row`.

Lock-screen skip: `lockscreen-row` requires a locked device and every other scenario requires an
unlocked device; the runner reports SKIPPED with a reason instead of posting into the wrong state.

`app/src/main/java/io/github/kvmy666/autoexpand/selftest/SelfTestRunner.kt:145-150` —
`unlocked — reason=lock-screen rows require a locked device` /
`locked — reason=this scenario needs an unlocked device`.

Before/after dump and log slice: `run()` takes an initial dump, loops `post → wait → dump`, keeps
the last dump, then captures the bounded module log and slices each scenario
(`app/src/main/java/io/github/kvmy666/autoexpand/selftest/SelfTestRunner.kt:68-113`,
`:119-125`). The log read is `logcat -d -t 500 -v epoch -s AENotif:D AENotifProbe:D AETest:D`
(`app/src/main/java/io/github/kvmy666/autoexpand/selftest/ModuleLog.kt:22`).

`HUD_UPDATE` PASS rule: a same-key update can arrive while the banner is still pinned, and the
engine answers `SKIP reason=headsup` without a new write. PASS requires pinned-expand evidence
(applied `HUD.arrowExpand`/`HUD.arrowFallback`, an `EXPAND` with `hud-pinned-0ms`/`already-pinned`,
or the `hud expand pinned` log line) **and** no applied `HUD.expandedWhenPinned` collapse write
after the update; that applied counter survives decision-ring eviction, while the
`COLLAPSE`/`UNPINNED`/`CANCELLED` ring check remains for a no-write HUD end. A new write after the
update is **not** required.

`app/src/main/java/io/github/kvmy666/autoexpand/selftest/SelfTestVerdict.kt:131-197` —
`judgeHudUpdate`; `:140-142` — `answers SKIP/headsup and does not write again`;
`:163` — `collapseWrites`; `:174-180` — `collapse write after the same-key update` / `(HUD.expandedWhenPinned applied=$collapseWrites);`; `:186` —
`update kept the pinned-expanded banner; no collapse write`.

Replay fixtures (sanitized keys only; they exercise the same judge directly):

| fixture | scenario | expectation |
|---|---|---|
| `app/src/test/resources/replay/hud-single-pass.txt` | `hud-single` | PASS |
| `app/src/test/resources/replay/hud-single-no-arrow.txt` | `hud-single` | FAIL (`arrowField=MISSING`) |
| `app/src/test/resources/replay/shade-single-pass.txt` | `shade-single` | PASS |
| `app/src/test/resources/replay/stale-fresh-pass.txt` | `hud-stale-fresh` | PASS |
| `app/src/test/resources/replay/hud-update-headsup-pass.txt` | `hud-update` | PASS (no new write) |
| `app/src/test/resources/replay/hud-update-headsup-collapsed-fail.txt` | `hud-update` | FAIL (collapse after the update) |

The two `hud-update` fixtures are derived from the sanitized R7 capture
`selftest-log.txt` lines 132-137 (initial `hud expand pinned … age=0`) and line 204
(`onNotificationUpdated SKIP reason=headsup`); the failing fixture adds a synthetic HUD end.

Log-volume rule: the R7 capture is 1989 lines with **1988 `AENotif` messages** for ~75 s. The two
noisy rewrite lines were 598 each, and `shade-expanded(false)`/`shade-summary(false)` repeated every
render. At `54cbfc8`, `HotPathLog` keeps the first line per label + key + state, counts repeats, and
prints `repeats=<n>` only on the next state-change line; the duplicate adapter `shade rewrite` line
is removed (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/HotPathLog.kt:21-43`;
`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:394-419`).

**Projection, not a device re-run:** applying that rule to the same capture yields **197 `AENotif`
lines** (top types after: `diag dump served` 13, `notif shade-expanded(false) EXPAND
reason=shade-rewrite` 13, `hud entry ALLOW` 13, `notif headsup(true) ALLOW` 13, `hud expand pinned`
13). No device install or capture was performed for the projection, and every write is still counted
by `DiagCounters`; only the D log line and the duplicate decision-ring write are suppressed.

## 4. Report and evidence format

- Every code claim: repo-relative `path:line` plus a short verbatim quote. No absolute worktree
  paths.
- Runtime claims: measured counts and the capture file; a projection is labelled a projection.
- Anything not measured at the stated commit: `UNVERIFIED`, with the missing artifact named.
- No user data: keys are package + id/hash only; no chat ids, serials, e-mails, SSIDs, PIN or
  keystore material.
