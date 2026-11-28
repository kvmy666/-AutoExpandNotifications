# UI matrix and Duo field identities

Code: `da2b931` + this probe commit. Every row with a sha256 below was measured by
`Capabilities.buildForTest` — the engine's own presence-only resolver (`VendorProbeTest`) — against a
decoded vendor APK; no second name list exists. The 16-row table adds HyperOS 4 and promotes the
rows the owner asked about from `unverified` only where a named artifact exists.

## 1. Tier rule

| tier | meaning | self-test warranty |
|---|---|---|
| **measured** | local runtime on the named build (CPH2747 / OxygenOS 16.0.9.400 / SDK 36 only) | **AUTO PASS** |
| **vendor-static** | a decoded vendor APK is named in the row (sha256 + version) | **INVARIANT** |
| **public-source** | AOSP source/template, or a decoded AOSP SDK SystemUI dex | **INVARIANT** |
| **unverified** | no artifact on this host | **REFUSED** |

- **AUTO PASS** — only the measured row may award an automatic PASS from the on-device self-test.
  Required capabilities still gate the install.
- **INVARIANT** — the matrix may assert only capability invariants (required pieces present/absent,
  the documented fallback); a self-test PASS is not a UI warranty. A missing piece is SKIP/FAIL with
  the missing name and tried names.
- **REFUSED** — no support claim and no automatic PASS. The engine may still install on such a
  device, but the matrix does not certify the result.

**Arithmetic rule:** the tiers partition the table, not overlap it.
`measured 1 + vendor-static 5 + public-source 3 + unverified 7 = 16`. A third-party identity report
never moves a row out of `unverified`; only a local runtime (measured) or a named APK/source
(vendor-static/public-source) does.

AOSP 17 also has an emulator runtime (`google_apis` API 37) recorded in §3, but it is not the
owner's hardware, so the row stays `public-source` and does not award AUTO PASS.

## 2. 16-row matrix

Column abbreviations: **isExp(Z)** `isExpanded(boolean)`; **sUE** `setUserExpanded`; **sSE**
`setSystemExpanded`; **sHU** `setHeadsUp`; **gPHUH** `getPinnedHeadsUpHeight`; **AV** arrow view.
**probe** is `sha256[:8] · verdict` from §3.

| tier | OEM / skin | version | state | probe | warranty | why |
|---|---|---|---|---|---|---|
| public-source | AOSP / Pixel 15 | SDK 35 | `ExpandableNotificationRow`; AV Y; listener `mExpandClickListener` → presenter/group; sUE/isExp(Z)/sSE/sHU/gPHUH Y*; group `GroupExpansionManagerImpl`; HUD `?` | — | INVARIANT | framework template (`R.id.expand_button`, `NotificationExpandButton`) only; no SDK-35 SystemUI dex |
| public-source | AOSP / Pixel 16 | SDK 36 | same AOSP template; HUD `onEntryAdded(HeadsUpEntry, PinnedStatus)` per R6; A16 OEM decodes show the `EntryAdapter` shape | — | INVARIANT | template + one emulator-era fact; no AOSP 16 SystemUI dex |
| public-source | AOSP / Pixel 17 | SDK 37 / API 37 `google_apis` image `CE2A.260420.051.A3` / SystemUI 17 | `ExpandableNotificationRow`; AV Y; `onEntryAdded` Y; `showNotification` **N**; `setGroupExpanded(EntryAdapter,boolean)` **N** for the resolver; `onExpandClicked(row,EntryAdapter,boolean)` **N**; `setIsExpanded`/`selectLayout` Y; `entryKey` **N**, `entrySbn` **N** | `a6340f94…` · **blocked: entry identity** | INVARIANT | decoded SDK dex + emulator runtime: engine installs (`missingRequired=0`) but cannot register/capture a row |
| unverified | OxygenOS / ColorOS / realme 15 | SDK 35 | all `?` | — | REFUSED | pull one ColorOS/OOS 15 `SystemUI.apk` |
| **measured** | OxygenOS 16 (OnePlus) | CPH2747 16.0.9.400 / SystemUI 16.99.12 / SDK 36 | `ExpandableNotificationRow`; AV Y; `mExpandClickListener` typed `ExpandableNotificationRow$1`; summary → `GroupExpansionManagerImpl.setGroupExpanded`, single → `setUserExpanded`, then `onExpandClicked`; sUE/isExp(Z)/sSE/sHU/gPHUH Y; group manager Y; HUD `showNotification(NotificationEntry, boolean)` | `dbe67fd3…` · **full (47/47)** | **AUTO PASS** | runtime + self-test + probe agrees piece-for-piece |
| vendor-static | ColorOS 16 / realme UI 16 (Oplus 16 qssi sibling) | `BP2A.250605.015` inc `1785498910198` / SystemUI 16.99.12 / SDK 36 | row/AV/`showNotification`+`onEntryAdded`/`onExpandClicked`/`setGroupExpanded`/`setIsExpanded`/`selectLayout` Y; `entryKey`/`entrySbn` Y; same probe as OOS 16 | `a2efb633…` · **full** | INVARIANT | decoded `op611` qssi APK; marketing ColorOS version is **UNVERIFIED** (dump carries only the build id) |
| unverified | HyperOS 2 | SDK 35 | all `?` | — | REFUSED | no APK |
| vendor-static | HyperOS 3 | Xiaomi 13 `fuxi` / `OS3.0.303.0.WMCMIXM` / SystemUI 16.03.251211.r / SDK 36 | row/AV/`onEntryAdded`/auto-dismiss/`setGroupExpanded`/`setIsExpanded`/`selectLayout` Y; `showNotification` N; `entryKey` Y, **`entrySbn` N** | `fea003d8…` · **blocked: SBN** | INVARIANT | second-device decode; `snapshot()` needs `getSbn()` and returns null without it |
| vendor-static | HyperOS 4 | Xiaomi `missi` / `17OS4.0.260902.230544913.XRPECN.S` / SystemUI 17.03.260226.r / SDK 37 | row/AV/`onEntryAdded`/`setPinnedStatus`/`setIsExpanded`/`selectLayout` Y; `setGroupExpanded` N (adapter signature), `onExpandClicked` N, `showNotification` N; `entryKey` N, `entrySbn` N; `setUserExpanded` fallback exists | `87a9f286…` · **blocked: entry identity** | INVARIANT | decoded APK + probe; HyperOS 4 runtime is not emulatable (arm64 + MIUI blobs only) |
| unverified | One UI 7 | SDK 35 | all `?` (`Sec…` guesses removed) | — | REFUSED | no APK |
| vendor-static | One UI 8 / 8.5 | Galaxy Z Flip7 `SM-F766B` / `BP4A.251205.006` / SystemUI 16 / SDK 36.1 | row/AV/`onEntryAdded`/`setIsExpanded`/`selectLayout` Y; `setPinnedStatus` N (field only), `setGroupExpanded` N, `onExpandClicked` N, `showNotification` N; `entryKey` N, `entrySbn` N | `de8fe984…` · **blocked: entry identity** | INVARIANT | decoded Samsung APK + probe; runtime needs Samsung hardware |
| unverified | Nothing OS | SDK 35–36 | all `?` (AOSP-derived guess) | — | REFUSED | no APK |
| unverified | OriginOS 5 | SDK 35 | all `?` | — | REFUSED | no APK |
| vendor-static | OriginOS 6 | System UI 16.0.7.194 / SDK 36 | `ExpandableNotificationRow`; `isExp(Z)` **N**, only `isExpanded$1()`; other members `?` | — | INVARIANT | named APK; no LS argument gate |
| unverified | Honor MagicOS 9/10 | SDK 35–36 | all `?` | — | REFUSED | no named artifact; README claim unsupported |
| unverified | Motorola | SDK 35–36 | all `?` (AOSP-derived) | — | REFUSED | no APK |

`*` The public-source tier covers the framework template (`R.id.expand_button`,
`NotificationExpandButton`) only. The SystemUI row/method/group/HUD names are the module's AOSP
catalog, not re-verified against a 35/36 SystemUI dex except where a sha256 is named.

Row counts: measured 1, vendor-static 5, public-source 3, unverified 7 → 16.

## 3. Vendor probe (TASK MATRIX1)

Method: every `classes*.dex` of SystemUI + framework/plugin jars → dex2jar 2.4 → `VendorProbeTest`
calls `Capabilities.buildForTest` (the engine's real resolver, presence-only; no `<clinit>`, no
`ROOT_ENTRY` read). The OxygenOS 16 probe matches the phone's RC2 `caps` line at
`.pm/ref/live-ae.log:32008` piece-for-piece (47/47) and `family=oplus via
OplusNotificationChildrenContainer` (0 mismatches); it is the calibration.

| UI | APK sha256 | SystemUI | req | arrow | HUD entry | dismiss | group setter | shade-open | selectLayout | entryKey/Sbn | verdict |
|---|---|---|---|---|---|---|---|---|---|---|---|
| OxygenOS 16 (CPH2747) | `dbe67fd3688a5bb5ebe7200190aaaac0bfbf88068a1534b6aebd62cd3f588ff4` | 16.99.12 | 3/3 | F+onClick | showNotification + onEntryAdded | Y | setGroupExpanded | setIsExpanded | Y | 1/1 | **full** |
| Oplus 16 qssi (`op611`) | `a2efb63336b37e8ab6c79ba9cda734392876d8df25be032640f44bc2d3868a83` | 16.99.12 | 3/3 | F+onClick | showNotification + onEntryAdded | Y | setGroupExpanded | setIsExpanded | Y | 1/1 | **full** |
| HyperOS 3 (`fuxi`, Xiaomi 13) | `fea003d811da7fdf48519e84213ea6a9d7a6598aac0f42b34b035c654a2510cb` | 16.03.251211.r | 3/3 | F+onClick | onEntryAdded only | Y | setGroupExpanded | setIsExpanded | Y | 1/0 | **blocked: SBN** |
| HyperOS 4 (`lhasa`, missi) | `87a9f286bf237b43c01458d172ef755d153dc32cbd945c18d8df6bd391ed05be` | 17.03.260226.r | 3/3 | F+onClick | onEntryAdded only | N | setUserExpanded fallback | setIsExpanded | Y | 0/0 | **blocked: entry identity** |
| One UI 8.5 (`b7s`, SM-F766B) | `de8fe9840d9a566de228185cb8dbc81b694c77e1119454fce252b065a9ddc7ef` | 16 | 3/3 | F+onClick | onEntryAdded only | N | setUserExpanded fallback | setIsExpanded | Y | 0/0 | **blocked: entry identity** |
| AOSP 17 (API 37 image) | `a6340f94dc027dc396a891b2ddb78997a9470e863e1f35cbb9568e6edfb01304` | 17 | 3/3 | F+onClick | onEntryAdded only | N | setUserExpanded fallback | setIsExpanded | Y | 0/0 | **blocked: entry identity** |

`req` = `row` + `expansionRead` + `expansionWrite`. The Oplus `ossi` April build is **not** a matrix
row: its dump's `framework.jar` carries only 19 `com.android.internal` classes, so its probe is a
corpus mismatch (`ossi-op611fw` with the `op611` framework reproduces the full Oplus path and shows
the `ossi` APK row itself is complete). It is kept only as a diagnostic.

### Why `blocked: entry identity`

AOSP 16/17 moved row identity off `NotificationEntry` onto `EntryAdapter` (implemented by
`NotificationEntryAdapter`). The engine resolves and calls the old names:

- `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:196` —
  `val key = callString(caps.entryGetKey, entry) ?: return null` (`register`).
- `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:268` —
  `val sbn = sbnOf(entry) ?: return null` (`snapshot`).

The decoded replacements are `NotificationEntryAdapter.getKey()` / `getSbn()` (HyperOS 4 lines
138/168; One UI 8.5 lines 152/182), and the raw fields are `PipelineEntry.key` /
`NotificationEntry.mSbn`. `GroupExpansionManagerImpl.setGroupExpanded(EntryAdapter, boolean)` and
`StatusBarNotificationPresenter.onExpandClicked(row, EntryAdapter, boolean)` are the matching
adapter-typed signatures. These are **not simple catalog names**: the current shell has no adapter
instance, so no name was added. The engine therefore installs with `missingRequired=0` and then
cannot register or capture a single row — the silent failure this matrix exists to expose.
HyperOS 3 has `getKey()` but not `getSbn()` (`snapshot` still returns null), so it is blocked one
step later.

### HyperOS 4 runtime

There is no HyperOS 4 emulator: HyperOS ships only as arm64 images for Xiaomi hardware with MIUI
framework jars and vendor blobs, and the Android emulator cannot boot it; no x86_64 HyperOS image
exists. HyperOS 4 coverage is (A) the static decode/probe above and (B) the AOSP 17 runtime, which
is its Android base. The AOSP 17 runtime reproduced the same blocked capability set.

## 4. Duo field identities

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

| identity field | Oplus (14 reports) | Xiaomi/HyperOS (15) | vivo (2) | other (30) | per-report value |
|---|---|---|---|---|---|
| HUD class chain | `HeadsUpManagerImpl.showNotification(NotificationEntry, boolean)` present | `showNotification` absent; `onEntryAdded` present (both A16 and A17 decodes) | `?` | `?` | 0/61 |
| row type | `ExpandableNotificationRow` | `ExpandableNotificationRow` | `ExpandableNotificationRow` | not decoded | 58/61 have a model; 0/61 a row class |
| group pipeline | `GroupEntry` + `GroupExpansionManagerImpl` | `GroupEntry` field-only summary; `GroupExpansionManagerImpl` present; `setGroupExpanded` takes `EntryAdapter` on A17 (plain entry on HyperOS 3) | `?` | `?` | 49/61 have a family guess; 0/61 a pipeline class |
| group manager | `GroupExpansionManagerImpl.setGroupExpanded` | `GroupExpansionManagerImpl.setGroupExpanded` | `?` | `?` | 0/61 |

Consequence: the Duo set is useful for **which ROM families to pull next** (Samsung 16 reports,
Xiaomi 15, OnePlus 14 are the field weight), not as UI capability evidence. The A16/17
entry-identity blocker above applies to the Samsung/Xiaomi field families; it does not change the
identity counts. The matrix is 1 measured / 5 vendor-static / 3 public-source / 7 unverified.

## 5. What a follow-up needs

The blocked rows are not a catalog-name gap. A follow-up engine round must add an entry-identity
strategy: read `EntryAdapter.getKey()/getSbn()` when present (or `PipelineEntry.key` /
`NotificationEntry.mSbn`), and use the adapter-typed `setGroupExpanded`/`onExpandClicked`
signatures. That is a behaviour change, outside TASK MATRIX1's freeze; the probe results here are
the evidence base for that round.
