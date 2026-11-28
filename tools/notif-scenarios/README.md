# AutoExpand device scenario kit (lane R2)

This directory is the reproducible device harness for the 78 scenarios in
`.pm/reports/REV1/scenarios.md`. It fires one scenario, captures a log and
three frames, then checks the log against the expected/forbidden lines.

The kit does **not** install the APK, does **not** restart SystemUI, and never
falls back to a second adb device.

---

## What the PM must do first

This lane cannot do either of these:

1. **Install the debug APK.** The debug build contains `TestTriggerReceiver`
   (`BuildConfig.DEBUG` guard), `DebugPrefReceiver`, and the `AETest` sender.
   Release builds have no trigger.
2. **Unlock the phone and keep it awake.** `run.sh` stops without posting if
   `dumpsys power` is not `Awake`/`Display Power: state=ON`, or if `dumpsys
   window` reports `mDreamingLockscreen=true`, `mShowingLockscreen=true` or
   `isStatusBarKeyguard=true`.

The PM also installs/sets the prefs a scenario needs (engine mode, probe,
excluded packages, group toggles). `run.sh` only records the relevant prefs in
`meta.txt`; it does not flip them.

Recommended baseline, matching the scenario catalogue:

```
notif_engine_mode=v2          # legacy notif_engine_v2=1 also selects V2
notif_debug_logging=1
notif_probe_enabled=1         # HUD/LS scenarios need T:setHeadsUp lines
```

`notif_probe_enabled=0` is allowed for the shade scenarios, but then the
`T:setHeadsUp` assertions cannot pass. HUD runs need probe ON.

---

## Run one scenario

```bash
./tools/notif-scenarios/run.sh --list          # table of all 78 ids
./tools/notif-scenarios/run.sh DEV-H1          # fire + capture + check
```

A manual scenario exits 2 and prints the tap/swipe/unlock steps; it never
posts anything.

The script:

1. verifies `adb devices` contains `192.168.100.245:6666` (the only device it
   will use — a second adb device is the TV);
2. verifies the screen is awake and unlocked;
3. runs `adb shell logcat -G 16M` and `logcat -c`, then streams
   `logcat -v threadtime` into `log.txt`;
4. clears previous test rows with `CANCEL_TEST` (debug build only);
5. executes the scenario plan from `check.py --print-plan`;
6. captures `frame_0000.png`, `frame_0300.png`, `frame_1000.png` at the
   requested wall offsets (actual offsets go in `meta.txt`);
7. optionally records 5 s of `screenrecord.mp4`;
8. runs `python3 -I tools/notif-scenarios/check.py <id> <dir>` and tees the
   result to `check.txt`.

A 256 KB log buffer evicts install lines during SystemUI boot. `-G 16M` is set
before `-c`; the script never restarts SystemUI, so the PM must have done a
restart before running install/engine assertions (X7, X9).

### Output layout

```
/home/abdulkarim/AutoExpandNotifications/.pm/device/R2/<scenario-id>/<timestamp>/
  meta.txt            scenario, device, UTC/local time, wake/keyguard, prefs, actual frame offsets
  log.txt             logcat -v threadtime for the whole run
  frame_0000.png      first frame after the capture step
  frame_0300.png      ~300 ms after
  frame_1000.png      ~1000 ms after
  screenrecord.mp4    optional, --time-limit 5
  check.txt           PASS/FAIL table from check.py
```

The requested offsets are **0 / 300 / 1000 ms**. `screencap` itself takes time,
so `meta.txt` records the measured offsets (`frame_0000_actual_ms`, …). Slow
devices can therefore legitimately show 40–120 ms rather than exactly 0/300/
1000; the checker reads the log, not the frame pixels.

---

## What PASS means

`check.py` prints one row per assertion with `PASS`/`FAIL`, the matching 1-based
line number or `MISSING`, and a short detail. Exit codes:

* `0` — every assertion passed.
* `1` — at least one assertion failed (or the log was missing/empty).
* `2` — scenario is MANUAL; the steps were printed and nothing ran.

A FAIL is evidence for the named bug, not a harness error. The explicit bug
checks are:

* **bug 1** (H18, L10, D20, D21): after a HUD, `v2 HUD auto-collapse key=<k>`
  must not be followed by `skip=UserCollapsed ... key=<k>`; there must be no
  auto-collapse inside the HUD window; there must be no `COLLAPSE_CHILD` for
  the HUD key after `T:setHeadsUp(false)`.
* **bug 2** (H24, D17, D18): after the newest `AETest post ... key=<new>`, no
  `v2 arrow EXPAND key=<old>` and no `v2 setSystemExpanded rewritten key=<old>`
  for an older posted key; the newest key must be the only expanded posted key.
* **bug 3** (all HUD rows): `T:setHeadsUp(true)` must exist, and no
  `v2 HUD auto-collapse key=<hud>` may appear before `T:setHeadsUp(false)`
  (the legacy 250 ms collapse).
* **bug 4** (HUD rows): `v2 HUD pin seen` / `v2 HUD expand pinned` must exist,
  and the legacy `v2 HUD arrow EXPAND` 60 ms path must be absent. The 0 ms
  claim itself is proven by `frame_0000.png`; the checker only flags the log.

The checker also requires the HUD gate (`allow fresh`, `replace stale`,
`promote entry`) or pin/`setHeadsUp` evidence, and forbids `TweaksHud` under
Engine 2.

---

## TestNotifier kinds added for this kit

The debug-only sender now logs exactly one line per post under tag `AETest`:

```
AETest post kind=<Kind> key=0|io.github.kvmy666.autoexpand|<id>|<tag|null>|<uid> t=<uptimeMs>
```

Multi-post kinds log one line per post; `CancelDuringHud` also logs
`AETest cancel kind=... key=... t=...`. The key is the canonical SBN key, so a
capture can be joined to `v2 ... key=` lines without reading notification text.

| Kind | Shape |
|---|---|
| `HeadsUpSingle` | explicit HIGH channel BigText |
| `UpdateDuringHud` | tagged post, then the same tag/id re-posted after 500 ms with newer text/`when` |
| `GroupSummaryFirst` | summary first, then two children (the opposite of `Group`) |
| `WhenZero` | BigText with `setWhen(0)` |
| `Ongoing` | HIGH channel, `setOngoing(true)` / foreground-style |
| `CustomRemoteViews` | `RemoteViews("android", android.R.layout.simple_list_item_1)`; **no expand arrow exists** |
| `CancelDuringHud` | tagged HIGH post, cancelled after 700 ms |

`Messaging` already covers conversations and was not duplicated.

---

## Scenario table (78 ids)

`RUNNABLE` = the script can fire it and check the log. `MANUAL` = needs a
tap/swipe/lock/unlock/real chat and only prints steps. A `shell_post` row uses
`cmd notification post`; shell posts land on the LOW `shell_cmd` channel and
therefore can never be a heads-up.

| ID | Mode | Fire | Covers |
|---|---|---|---|
| DEV-H1 | RUNNABLE | `kind HeadsUpSingle` | bug 3/4: HUD expanded at 0 ms |
| DEV-H2 | RUNNABLE | `kind Messaging` | bug 3/4: conversation HUD at 0 ms |
| DEV-H3 | RUNNABLE | `kind Inbox` | bug 3/4: inbox HUD at 0 ms |
| DEV-H4 | RUNNABLE | `kind LongText` | bug 3/4: clamped HUD at 0 ms |
| DEV-H5 | RUNNABLE | `kind Silent` | bug 3: no HUD for LOW channel |
| DEV-H6 | RUNNABLE | `kind Ongoing` | bug 4: ongoing when=0 freshness |
| DEV-H7 | RUNNABLE | `kind Group` | S3: group summary HUD shape |
| DEV-H8 | RUNNABLE | `kind Group` | bug 3/4: group child HUD at 0 ms |
| DEV-H9 | RUNNABLE | `kind StaleThenFresh` | S2/bug 2: stale sibling replaced by fresh chat |
| DEV-H10 | RUNNABLE | `kind StaleThenFresh` | S3: stale-only group must not HUD |
| DEV-H11 | RUNNABLE | `kind Group` | bug 3/4: group update, newer when |
| DEV-H12 | RUNNABLE | `kind Group` | S3: group update, same when |
| DEV-H13 | RUNNABLE | `kind Group` | bug 3/4: same-key repost, newer when |
| DEV-H14 | RUNNABLE | `shell_post ae_r2_h14` | S1/S3: same-key repost is stable |
| DEV-H15 | RUNNABLE | `kind CancelDuringHud` | S3: cancel while the HUD is visible |
| DEV-H16 | MANUAL | `none` | S2: HUD swipe toggle |
| DEV-H17 | MANUAL | `none` | E4: HUD body tap |
| DEV-H18 | RUNNABLE | `kind HeadsUpSingle` | bug 1/3: HUD timeout must not write user-collapse state |
| DEV-H19 | MANUAL | `none` | S1: unlock within 250 ms of HUD end |
| DEV-H20 | RUNNABLE | `kind HeadsUpSingle` | E5: excluded package keeps the OEM HUD |
| DEV-H21 | MANUAL | `none` | E5: `expand_headsup_enabled=0` |
| DEV-H22 | MANUAL | `none` | E5: `disable_headsup_hooks_enabled=1` |
| DEV-H23 | MANUAL | `none` | E4: first-frame measurement |
| DEV-H24 | RUNNABLE | `kind BigText` | bug 2: two singles, old row must not expand |
| DEV-H25 | RUNNABLE | `kind BigText` | S2: HUD ends before the 60 ms follow-up |
| DEV-H26 | RUNNABLE | `kind CustomRemoteViews` | bug 3/4: custom RemoteViews with no arrow |
| DEV-D1 | RUNNABLE | `shell_post ae_r2_d1` | S1: single expanded in shade |
| DEV-D2 | RUNNABLE | `kind Silent` | S1: silent row expanded in shade |
| DEV-D3 | RUNNABLE | `kind Messaging` | S1: conversation row expanded with clamp |
| DEV-D4 | RUNNABLE | `kind Group` | S1: group parent open, children one-line |
| DEV-D5 | MANUAL | `none` | E5: group parents OFF |
| DEV-D6 | RUNNABLE | `kind Group` | S3: group opens after children attach |
| DEV-D7 | RUNNABLE | `kind Group` | S1: closed-group child stays one-line |
| DEV-D8 | RUNNABLE | `kind Group` | S2/S3: HUD-expanded child returns to one-line |
| DEV-D9 | MANUAL | `none` | E5: children ON |
| DEV-D10 | RUNNABLE | `kind AutoGroupFlood` | S1: auto-bundle summary opens |
| DEV-D11 | RUNNABLE | `kind AutoGroupFlood` | S1: auto-bundle child stays one-line |
| DEV-D12 | RUNNABLE | `kind LoneGroupChild` | S2: lone group child is an ordinary single |
| DEV-D13 | RUNNABLE | `kind Group` | S2: lone child with a live same-pkg summary |
| DEV-D14 | MANUAL | `none` | S1: user collapses a group |
| DEV-D15 | MANUAL | `none` | S1: user reopens a group |
| DEV-D16 | RUNNABLE | `kind Group` | S3: app update clears collapse memory |
| DEV-D17 | RUNNABLE | `kind BigText` | bug 2: old single must not self-expand |
| DEV-D18 | RUNNABLE | `kind Group` | bug 2: re-parented child must not expand |
| DEV-D19 | MANUAL | `none` | S1/S3: shade close/open twice |
| DEV-D20 | MANUAL | `none` | bug 1: shade <250 ms after HUD end |
| DEV-D21 | MANUAL | `none` | bug 1: unlock then shade |
| DEV-D22 | MANUAL | `none` | S3: user expands a child by hand |
| DEV-D23 | MANUAL | `none` | E5: live children toggle |
| DEV-D24 | RUNNABLE | `shell_post ae_r2_d24` | S1: excluded package untouched |
| DEV-L1 | RUNNABLE | `shell_post ae_r2_l1` | S1: single expanded in place while locked |
| DEV-L2 | MANUAL | `none` | E5: lockscreen toggle OFF |
| DEV-L3 | RUNNABLE | `kind Group` | S1: group summary stays collapsed on keyguard |
| DEV-L4 | RUNNABLE | `kind Group` | S1: group child one-line on keyguard |
| DEV-L5 | MANUAL | `none` | S1: unlock after a lock-screen HUD |
| DEV-L6 | MANUAL | `none` | S1: lock an expanded shade row |
| DEV-L7 | MANUAL | `none` | L7: redacted/secret content |
| DEV-L8 | MANUAL | `none` | L8: private + public versions |
| DEV-L9 | RUNNABLE | `kind HeadsUpSingle` | bug 3/4: HUD expanded at 0 ms on the keyguard |
| DEV-L10 | RUNNABLE | `kind HeadsUpSingle` | bug 1/3: HUD ends on LS, row unchanged |
| DEV-L11 | MANUAL | `none` | S1: `resetUserExpansion` twice |
| DEV-L12 | RUNNABLE | `kind Ongoing` | bug 4: ongoing notification on LS |
| DEV-L13 | RUNNABLE | `kind AutoGroupFlood` | S1: bundle summary collapsed on keyguard |
| DEV-L14 | RUNNABLE | `kind CustomRemoteViews` | bug 3/4: custom RemoteViews on LS |
| DEV-L15 | RUNNABLE | `shell_post ae_r2_l15` | S1: excluded package untouched on LS |
| DEV-L16 | MANUAL | `none` | S1/S3: fast lock/unlock twice |
| DEV-X1 | RUNNABLE | `none` | E5: auto selects the single v2 engine |
| DEV-X2 | MANUAL | `none` | E5: explicit v1 boot |
| DEV-X3 | MANUAL | `none` | E5: mode change without restart |
| DEV-X4 | RUNNABLE | `kind HeadsUpSingle` | E8: logging off still leaves failure reasons |
| DEV-X5 | MANUAL | `none` | E8: probe ON truth |
| DEV-X6 | MANUAL | `none` | E5: live pref toggle |
| DEV-X7 | RUNNABLE | `none` | E8: restart install lines present |
| DEV-X8 | MANUAL | `none` | E5: HUD kill-switch ON |
| DEV-X9 | RUNNABLE | `none` | E5: both engines cannot write twice |
| DEV-X10 | RUNNABLE | `none` | E8: silent catch census |
| DEV-X11 | MANUAL | `none` | S2: `c:` vs `\|g:` group keys |
| DEV-X12 | RUNNABLE | `kind HeadsUpSingle` | E4/E8: `setExpandedWhenPinned` absent |

Counts: **50 RUNNABLE, 28 MANUAL**. The split follows the `DBG`/`RO` → runnable
and `OWN` → manual rule in `scenarios.md`.

### Lock-screen rows and the wake/unlock gate

`run.sh` always refuses a locked or sleeping phone, as required for this round.
That means the `DEV-L*` rows that need the keyguard (L1, L3, L4, L9, L10, L12,
L13, L14, L15) are listed as RUNNABLE by the classification above but cannot
physically run until a locked-mode variant exists. They are kept in the table
so the coverage is visible; use their manual steps (or a future `--locked`
mode) for now. This is the main UNVERIFIED surface of the kit.

---

## Known limitations

* **One APK cannot look like two app-like packages.** All `TestNotifier` posts
  share `io.github.kvmy666.autoexpand`, so cross-package ordering, per-package
  exclusion of two different senders, and "app A's summary makes app B's lone
  child look grouped" cannot be reproduced from one install. Use real apps for
  those cases (D24, L15, X11), and use package names only in fixtures.
* **Shell posts never HUD.** `cmd notification post` uses the shell package and
  lands on LOW `shell_cmd`. HUD rows therefore use the debug sender.
* **The same key is required for update/cancel.** `UpdateDuringHud` (500 ms) and
  `CancelDuringHud` (700 ms) re-use the same tag/id; changing either would make
  it a different notification and invalidate the scenario.
* **`setExpandedWhenPinned` may be absent.** On the verified OxygenOS 16 build
  only the field exists, so `v2 HUD expand pinned` may not appear. `pin seen`
  is logged before that call and is the assertion that must pass.
* **No install, no SystemUI restart.** The PM installs the debug APK, sets
  prefs and does any restart; this lane only fires and captures.
* **`T:setHeadsUp` requires the probe.** Set `notif_probe_enabled=1` for HUD/LS
  rows or bug 3/4 assertions cannot pass.
* **D17/D18 use the debug sender** even though `scenarios.md` marks them RO, so
  the checker can join `AETest post key=` to the old/new keys. They still only
  need a debug build, not a real chat.
* **D16 uses a single `Group` post** because no TestNotifier kind can update a
  group child in place; the "app update" half is manual in that row.

---

## Files

```
tools/notif-scenarios/
  run.sh                 fire one scenario + capture + check
  check.py               scenario table, bug checks, --list, --print-plan
  tests/test_check.py    stdlib unittest for the checker
  README.md              this file
```

`check.py` is the single source of truth: `run.sh` reads its plan, and the
README table is generated from the same `SCENARIOS` dict. To add a scenario,
add one entry to `SCENARIOS` and (if needed) a profile function; do not duplicate
the post recipe in the shell script.

The checker never reads notification text. Fixtures use package names,
notification ids, a fixed test uid and timestamps only. The real WhatsApp token
line and every real chat key from `live-ae.log` were deliberately **not**
copied; the one device address in `run.sh`/`meta.txt` is the mandated test
device serial, not user data.
