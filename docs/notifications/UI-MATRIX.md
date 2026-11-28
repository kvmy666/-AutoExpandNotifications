# UI matrix and Duo field identities

Code: `c223aab` on `merge/rc1`. The 15-row matrix is the REV1 review carried forward; no row gained
a new measurement after REV1. The Duo rows are third-party phone identities, not AutoExpand
measurements.

## 1. Tier rule

| tier | meaning | self-test warranty |
|---|---|---|
| **measured** | local runtime on the named build (CPH2747 / OxygenOS 16.0.9.400 / SDK 36 only) | **AUTO PASS** |
| **vendor-static** | a decoded vendor APK is named in the row | **INVARIANT** |
| **public-source** | AOSP source/template only; no vendor SystemUI dex | **INVARIANT** |
| **unverified** | no artifact on this host | **REFUSED** |

- **AUTO PASS** — only the measured row may award an automatic PASS from the on-device self-test.
  Required capabilities still gate the install.
- **INVARIANT** — the matrix may assert only capability invariants (required pieces present/absent,
  the documented fallback); a self-test PASS is not a UI warranty. A missing piece is SKIP/FAIL with
  the missing name and tried names.
- **REFUSED** — no support claim and no automatic PASS. The engine may still install on such a
  device, but the matrix does not certify the result.

**Arithmetic rule:** the tiers partition the table, not overlap it.
`measured 1 + vendor-static 2 + public-source 2 + unverified 10 = 15`. A third-party identity report
never moves a row out of `unverified`; only a local runtime (measured) or a named APK/source
(vendor-static/public-source) does.

## 2. 15-row matrix

Column abbreviations: **isExp(Z)** `isExpanded(boolean)`; **sUE** `setUserExpanded`; **sSE**
`setSystemExpanded`; **sHU** `setHeadsUp`; **gPHUH** `getPinnedHeadsUpHeight`; **AV** arrow view.

| tier | OEM / skin | version | state | warranty | why |
|---|---|---|---|---|---|
| public-source* | AOSP / Pixel 15 | SDK 35 | `ExpandableNotificationRow`; AV Y; listener `mExpandClickListener` → presenter/group; sUE/isExp(Z)/sSE/sHU/gPHUH Y*; group `GroupExpansionManagerImpl`; HUD `?` | INVARIANT | framework template (`R.id.expand_button`, `NotificationExpandButton`) only; no SDK-35 SystemUI dex |
| public-source* | AOSP / Pixel 16 | SDK 36 | same AOSP template; HUD `onEntryAdded(HeadsUpEntry, PinnedStatus)` per R6 | INVARIANT | template + one emulator-era fact; no SystemUI dex |
| unverified | AOSP / Pixel 17 | SDK 37 | all `?` | REFUSED | no artifact |
| unverified | OxygenOS / ColorOS / realme 15 | SDK 35 | all `?` | REFUSED | pull one ColorOS/OOS 15 `SystemUI.apk` |
| **measured** | OxygenOS 16 (OnePlus) | CPH2747 16.0.9.400 / SystemUI 16.99.12 / SDK 36 | `ExpandableNotificationRow`; AV Y; `mExpandClickListener` typed `ExpandableNotificationRow$1`; summary → `GroupExpansionManagerImpl.setGroupExpanded`, single → `setUserExpanded`, then `onExpandClicked`; sUE/isExp(Z)/sSE/sHU/gPHUH Y; group manager Y; HUD `showNotification(NotificationEntry, boolean)` | **AUTO PASS** | runtime + self-test on this device only |
| unverified | ColorOS 16 / realme UI 16 | SDK 36 | all `?` | REFUSED | no decoded Oplus sibling APK |
| unverified | HyperOS 2 | SDK 35 | all `?` | REFUSED | no APK |
| vendor-static | HyperOS 3 | Xiaomi System UI 16.03.251211.r / HyperOS 3.0.301.0 / SDK 36 | `ExpandableNotificationRow` present; sUE/isExp(Z)/sSE Y; `?` for AV listener, sHU, gPHUH; `GroupExpansionManagerImpl.setGroupExpanded` present; `showNotification` absent; `onEntryAdded` `?`; `GroupEntry` field-only summary | INVARIANT | named APK, no hardware trace |
| unverified | One UI 7 | SDK 35 | all `?` (`Sec…` guesses removed) | REFUSED | no APK |
| unverified | One UI 8 | SDK 36 | all `?` | REFUSED | no standalone APK |
| unverified | Nothing OS | SDK 35–36 | all `?` (AOSP-derived guess) | REFUSED | no APK |
| unverified | OriginOS 5 | SDK 35 | all `?` | REFUSED | no APK |
| vendor-static | OriginOS 6 | System UI 16.0.7.194 / SDK 36 | `ExpandableNotificationRow`; `isExp(Z)` **N**, only `isExpanded$1()`; other members `?` | INVARIANT | named APK; no LS argument gate |
| unverified | Honor MagicOS 9/10 | SDK 35–36 | all `?` | REFUSED | no named artifact; README claim unsupported |
| unverified | Motorola | SDK 35–36 | all `?` (AOSP-derived) | REFUSED | no APK |

`*` The public-source tier covers the framework template (`R.id.expand_button`,
`NotificationExpandButton`) only. The SystemUI row/method/group/HUD names are the module's AOSP
catalog, not re-verified against a 35/36 SystemUI dex; no such dex is on this host.

Row counts: measured 1, vendor-static 2, public-source 2, unverified 10 → 15.

## 3. Duo field identities

Source: `.pm/ref/duo-field-devices.md` (owner's other module), identity fields only. These are
third-party field reports, not AutoExpand measurements, and they never promote a matrix row.

**41 distinct device identities / 61 reports.** There are two family cuts: the manufacturer cut
(exact, below) and Duo's own adapter guess (Oplus 5 devices/14 reports, Samsung 12/14, HyperOS 10/14,
AOSP 6/6, Motorola 1/1, unknown 7/12).

| family (manufacturer) | devices | reports |
|---|---:|---:|
| Samsung | 14 | 16 |
| Xiaomi (HyperOS) | 11 | 15 |
| OnePlus (OxygenOS) | 5 | 14 |
| INFINIX | 3 | 3 |
| Google | 2 | 2 |
| vivo | 1 | 2 |
| HONOR | 1 | 2 |
| ZTE | 1 | 2 |
| LGE | 1 | 1 |
| Motorola | 1 | 1 |
| unknown | 1 | 3 |
| **total** | **41** | **61** |

OS versions (reports): SDK 36 = 22, SDK 37 = 19, unknown = 14, SDK 33 = 3, SDK 35 = 2, SDK 34 = 1.

SystemUI versions (reports): 17-line = 18 (`17` 14, `17.99.02` 2, `17.03.260226.r` 2); 16-line = 19
(`16.99.12` 10, `16` 6, `16.03.251211.r` 2, `16.03.00.178` 1); 15-line = 2; `13.00.21` = 1;
`20250121.0` = 1; unknown = 20.

Identity fields the Duo summary does **not** carry (the four mechanisms the engine needs):

The mechanism cells are REV1 vendor-static facts for that family, not a per-report measurement; the
count is the Duo reports that belong to the family. The identity summary itself carries no row class,
HUD class or group-manager field.

| identity field | Oplus (14 reports) | Xiaomi/HyperOS (15) | vivo (2) | other (30) | per-report value |
|---|---|---|---|---|---|
| HUD class chain | `HeadsUpManagerImpl.showNotification(NotificationEntry, boolean)` present | `showNotification` absent; `onEntryAdded` `?` | `?` | `?` | 0/61 |
| row type | `ExpandableNotificationRow` | `ExpandableNotificationRow` | `ExpandableNotificationRow` | not decoded | 58/61 have a model; 0/61 a row class |
| group pipeline | `GroupEntry` + `GroupExpansionManagerImpl` | `GroupEntry` field-only summary; `GroupExpansionManagerImpl` present | `?` | `?` | 49/61 have a family guess; 0/61 a pipeline class |
| group manager | `GroupExpansionManagerImpl.setGroupExpanded` | `GroupExpansionManagerImpl.setGroupExpanded` | `?` | `?` | 0/61 |

Consequence: the Duo set is useful for **which ROM families to pull next** (Samsung 16 reports,
Xiaomi 15, OnePlus 14 are the field weight), not as UI capability evidence. The matrix stays at
1 measured / 2 vendor-static / 2 public-source / 10 unverified.
