# UI matrix and Duo field identities

Code: `7e343a4` + this MATRIX2 docs commit. Every row with a sha256 was measured by
`Capabilities.buildForTest` — the engine's own presence-only resolver (`VendorProbeTest`) — against a
decoded vendor APK; no second name list exists. MATRIX2 probed 24 vendor UI sections, 23 of them new
(Samsung One UI 7, HyperOS 2, OxygenOS/ColorOS/realme UI 15, Pixel 15/16, Funtouch 15, Meizu Flyme 12,
Honor 9/10, Motorola 15/16, Nothing 3/4, nubia RedMagicOS 10, Asus 15/16, Sony 15/16, Lenovo ZUI 15,
Fairphone 6, ColorOS 17-base realme UI 7.0) plus MATRIX1's One UI 8.5, and re-ran the probe. **No engine behaviour changed and no catalog name was added**: every proven
replacement is a signature/identity change, not a name-only resolution (§5).

> **ENG1 update (2026-11-28, `r8/matrix-probe`).** The raw tables below are the pre-ENG1 probe
> snapshot. ENG1 added no catalog name and no brand branch; the adapter now resolves the same 47
> pieces through the shapes listed in §3.1/§3.2. Every A16/17 row that was "blocked: entry identity"
> now reports `entryKey=1 entrySbn=1`, `setGroupExpanded=1` (adapter parameter), `presenterOnExpandClicked=1`
> (3-arg), `notifyHeightChanged=1` (2-arg), and `setHeadsUp=1` (entry method). The A15 1-arg
> `showNotification` is the same `showNotification` piece.
>
> | corpus | before | after (probe) |
> |---|---|---|
> | oos16 · CPH2747 16.0.9.400 | full | full, 47/47 unchanged |
> | op611 · ColorOS 16 | full | full, 47/47 unchanged |
> | lhasa · HyperOS 4 / A17 | blocked: entry identity | fallback `hud-entry=onEntryAdded` |
> | b7s · One UI 8.5 / A16 | blocked: entry identity | fallback `hud-entry=onEntryAdded` |
> | fuxi · HyperOS 3 / A16 | blocked: entrySbn | fallback `hud-entry=onEntryAdded` |
> | aosp17 · API 37 | blocked: entry identity | fallback `hud-entry=onEntryAdded` (measured on emulator) |
>
> Raw after-probe: `.pm/ENG1-probe-core.md` and `.pm/ENG1-probe-all.md`. Emulator evidence:
> `.pm/device/ENG1-emu6-225102/`. The `setHeadsUp`/shade/update hook-bound 0s are gone; see
> ARCHITECTURE §4.1.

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

**Arithmetic:** probed **29** = measured **1** + vendor-static **27** + public-source **1**.
No-artifact rows: **6** (OriginOS 5, OriginOS 6, ZTE MyOS 15, Infinix XOS 15, Tecno HiOS 15, One UI 9).
LG is **out of scope** (newest public dump Android 13 / SDK 33, below minSdk 35). The OriginOS 6
named-APK row from REV1 is retained in §2C as vendor-static-but-unprobed. The exact OnePlus 15
CPH2747 ColorOS 17 build is absent; the ColorOS 17 row is the realme GT 8 Pro A17 proxy (RE60C8L1).

AOSP 17 also has an emulator runtime (`google_apis` API 37) recorded by MATRIX1; it is not the
owner's hardware, so the row stays `public-source` and does not award AUTO PASS.

## 2. Matrix — one row per UI-version

Column abbreviations: **req** `row` + `expansionRead` + `expansionWrite`; **arrow** `mExpandClickListener`
+ `onClick(View)`; **HUD** `showNotification(NotificationEntry,boolean)` / `onEntryAdded(HeadsUpEntry,
PinnedStatus)`; **dismiss** `StatusBarNotificationPresenter.onExpandClicked` (HUD auto-dismiss
suppression); **group** `GroupExpansionManagerImpl.setGroupExpanded` (sUE = `setUserExpanded` fallback);
**shade** `NotificationStackScrollLayout.setIsExpanded`; **entry** `NotificationEntry.getKey()` /
`getSbn()`; **collapse** `GroupExpansionManagerImpl.collapseGroups`. All 47 piece rows are in the probe
reports; this table keeps the decision-critical pieces.

The split is the one that decides whether the frozen engine can act at all: **2A** resolves
`NotificationEntry.getSbn()`; **2B** does not (field-only `mSbn` or `EntryAdapter`), so
`SystemUiAdapter.snapshot()` returns null. No probed UI renamed the row class itself: all 28 report
`row=1`, `arrow=1`, `expansionRead/Write=3/3`, `selectLayout=1`, and `setGroupExpanded` or the sUE
fallback.

### 2A. Same as AOSP — `NotificationEntry.getSbn()` resolves (13 rows)

| tier | OEM / skin · version / build · device | APK sha256 · SystemUI | req | arrow | HUD | dismiss | group | shade | entry | collapse | engine path / verdict |
|---|---|---|---|---|---|---|---|---|---|---|---|
| **measured** | OxygenOS 16 · CPH2747 16.0.9.400 · SystemUI 16.99.12 | `dbe67fd3…` | 3/3 | Y | show+onEntry | Y | setGroupExpanded | Y | 1/1 | Y | **full** (AUTO PASS) |
| vendor-static | ColorOS 16 family · `op611` BP2A.250605.015 inc 1785498910198 | `a2efb633…` · 16.99.12 | 3/3 | Y | show+onEntry | Y | setGroupExpanded | Y | 1/1 | Y | **full** |
| vendor-static | OxygenOS 15.0.1 · OnePlus 13 PJZ110 / AP3A.240617.008 inc 1745594110793 | `0b714149…` · 15 | 3/3 | Y | **OFF** | Y | setGroupExpanded | Y | 1/1 | Y | **partial: HUD entry off (A15 1-arg)** |
| vendor-static | Funtouch OS 15 · iQOO 13 I2401 / BP2A.250124.003.A1 (sdk 35) | `9adabe6d…` · 15.0.0.0 | 3/3 | Y | show+onEntry | N | setGroupExpanded | Y | 1/1 | Y | **partial: auto-dismiss suppression off** |
| vendor-static | ColorOS 15.0.0 · Find X8 Pro PKC110 / AP3A.240617.008 inc 1735035555324 | `1ead2894…` · 15 | 3/3 | Y | **OFF** | N | setGroupExpanded | Y* | 1/1 | Y | **partial: HUD entry off; dismiss off** |
| vendor-static | realme UI 6.0 · GT 7 Pro RMX5010 / AP3A.240617.008 inc 1734072560407 | `f1d58119…` · 15 | 3/3 | Y | **OFF** | N | setGroupExpanded | Y* | 1/1 | Y | **partial: HUD entry off; dismiss off** |
| vendor-static | Meizu Flyme 12 · 21 Pro / AQ3A.250129.001 | `65b0308e…` · 15 | 3/3 | Y | **OFF** | N | setGroupExpanded | Y | 1/1 | Y | **partial: HUD entry off** |
| vendor-static | Honor MagicOS 9.0.0.143 · ELI / AP3A.240905.015.A2 | `5bd19385…` · 15 | 3/3 | Y | **OFF** | N | setGroupExpanded | Y | 1/1 | Y | **partial: HUD entry off** |
| vendor-static | Nothing OS 3.2 · Phone (1) spacewar / AQ3A.240929.001 | `2d4eda27…` · 15.0.224_master | 3/3 | Y | **OFF** | N | setGroupExpanded | Y | 1/1 | Y | **partial: HUD entry off** |
| vendor-static | Nothing OS 4.1 · Frogger A069 / BQ2A.250913.001 | `8166f898…` · 16.0.0 | 3/3 | Y | show+onEntry | N | setGroupExpanded | Y | 1/1 | Y | **partial: auto-dismiss suppression off** |
| vendor-static | nubia RedMagicOS 10.0.4_EU · NX769J / AQ3A.240812.002 | `519e32e8…` · 15.0.003.502 | 3/3 | Y | **OFF** | N | setGroupExpanded | Y | 1/1 | Y | **partial: HUD entry off** |
| vendor-static | Asus ROG UI 15.30.4.58 · ROG Phone 9 AI2501 / AQ3A.240829.003 | `2895747e…` · 15.30.4.58 | 3/3 | Y | **OFF** | N | setGroupExpanded | Y | 1/1 | Y | **partial: HUD entry off** |
| vendor-static | Asus ROG UI 16.10.0.8 · ROG Phone 9 AI2501 / BQ2A.250525.001 | `41bdf744…` · 16.10.0.8 | 3/3 | Y | show+onEntry | N | setGroupExpanded | Y | 1/1 | Y | **partial: auto-dismiss suppression off** |
| vendor-static | **ColorOS 17 base** · realme UI 7.0 · GT 8 Pro RMX5210 / RE60C8L1 · CP21.260306.017 | `0cbc2520…` · 17.99.02 | 3/3 | Y | show+onEntry | N | **sUE fallback** | Y | 1/1 | Y | **partial: auto-dismiss off; adapter setGroupExpanded (sUE fallback); notifyHeightChanged/addNotification off** |

`Y*` = `setIsExpanded(boolean)` is present in the decoded source (`NotificationStackScrollLayout.java`;
ColorOS 15 `/tmp/oppo-nssl.java:3689`, realme `/tmp/realme-nssl.java:3689`) but the probe's dex2jar jar
throws `VerifyError: Expecting a stackmap frame` on `getDeclaredMethod`; the class is present, the probe
could not confirm it. On-device Xposed does not use that verifier.

### 2B. Vendor/Android-version migrated — `getSbn()` absent (`entrySbn=0`) (15 rows)

| tier | OEM / skin · version / build · device | APK sha256 · SystemUI | req | arrow | HUD | dismiss | group | shade | entry | collapse | engine path / verdict |
|---|---|---|---|---|---|---|---|---|---|---|---|
| vendor-static | Pixel 15 · shiba / BP1A.250405.005.B1 | `22809832…` · 15 | 3/3 | Y | **OFF** | Y | setGroupExpanded | Y | 1/0 | N | **blocked: entrySbn**; HUD off; shade-close off |
| vendor-static | Pixel 16 · komodo / BP3A.251105.015 | `bc11e58d…` · 16 | 3/3 | Y | onEntry | Y | setGroupExpanded | Y | 0/0 | N | **blocked: entry identity**; shade-close off |
| vendor-static | One UI 7 · S24 S921B / AP3A.240905.015.A2 | `d42b0f61…` · 15 | 3/3 | Y | **OFF** | Y | setGroupExpanded | Y | 1/0 | N | **blocked: entrySbn**; HUD off |
| vendor-static | One UI 8.5 · Z Flip7 F766B / BP4A.251205.006 | `de8fe984…` · 16 | 3/3 | Y | onEntry | N | sUE fallback | Y | 0/0 | Y | **blocked: entry identity** |
| vendor-static | HyperOS 2 · aurora/missi OS2.0.207.0 | `2e97223d…` · 20240808.0 | 3/3 | Y | **OFF** | Y | setGroupExpanded | Y | 1/0 | Y | **blocked: entrySbn**; HUD off |
| vendor-static | HyperOS 3 · fuxi OS3.0.303.0 | `fea003d8…` · 16.03.251211.r | 3/3 | Y | onEntry | Y | setGroupExpanded | Y | 1/0 | Y | **blocked: entrySbn** |
| vendor-static | HyperOS 4 · lhasa 17OS4.0.260902.230544913.XRPECN.S | `87a9f286…` · 17.03.260226.r | 3/3 | Y | **OFF** | N | sUE fallback | Y | 0/0 | Y | **blocked: entry identity** |
| public-source | AOSP 17 · API 37 `google_apis` image CE2A.260420.051.A3 | `a6340f94…` · 17 | 3/3 | Y | onEntry | N | sUE fallback | Y | 0/0 | Y | **blocked: entry identity** |
| vendor-static | Honor MagicOS 10.0.0.112 · LDY / BP2A.250605.031.A2 | `40beca3f…` · 16.0.0.2 | 3/3 | Y | onEntry | N | setGroupExpanded | Y | 1/0 | N | **blocked: entrySbn**; shade-close off |
| vendor-static | Motorola A15 · moto g34 fogos / V1UG35M.75-14 | `ec9994ad…` · 15 | 3/3 | Y | **OFF** | Y | setGroupExpanded | Y | 1/0 | N | **blocked: entrySbn**; HUD off |
| vendor-static | Motorola A16 · XT2651-4 blanc / W3WBC36M.36-114-ST4.15 | `7fa8fa94…` · 16 | 3/3 | Y | onEntry | Y | setGroupExpanded | Y | 1/0 | N | **blocked: entrySbn** |
| vendor-static | Sony Xperia A15 · 10 VI pdx256 / AQ3A.241126.002 | `8c3e4e6d…` · 15 | 3/3 | Y | **OFF** | Y | setGroupExpanded | Y | 1/0 | N | **blocked: entrySbn**; HUD off |
| vendor-static | Sony Xperia A16 · 1 VII pdx267 / BQ2A.251110.001 | `b6f137fd…` · 16 | 3/3 | Y | onEntry | Y | setGroupExpanded | Y | 1/0 | N | **blocked: entrySbn** |
| vendor-static | Lenovo ZUI A15 · TB321FU / AQ3A.240912.001 | `e300f5d1…` · 15 | 3/3 | Y | **OFF** | Y | setGroupExpanded | Y | 1/0 | Y | **blocked: entrySbn**; HUD off |
| vendor-static | Fairphone 6 A15 · FP6 / FP6.QREL.15.105.0 | `f974ee83…` · 15 | 3/3 | Y | **OFF** | Y | setGroupExpanded | Y | 1/0 | N | **blocked: entrySbn**; HUD off |

### 2C. No artifact / out of scope (5 + 1)

| tier | OEM / skin | version | state | why |
|---|---|---|---|---|
| unverified | vivo OriginOS | 5 (A15) | all `?` | no vivo A15 dump: 124 vivo repos + 47 multi-build branches checked, max Android 14; site-wide 181 A15 repos, none under vivo/iqoo |
| unverified | vivo OriginOS | 6 (A16) | existing REV1 named APK only; **not re-probed** | no vivo A16 dump; iQOO `i2401` is A16-platform but sdk 35 / Funtouch OS 15, rejected |
| unverified | ZTE MyOS | 15 | all `?` | 31 ZTE repos, max Android 12; nubia A15 builds are RedMagicOS, which is the separate nubia row |
| unverified | Infinix XOS | 15 (A15) | all `?` | 37 Infinix repos, no A15/A16 tag; newest A14 (`x6531b`, `x6532`, `x6711`, `x6739`) |
| unverified | Tecno HiOS | 15 (A15) | all `?` | 24 Tecno repos, no A15/A16 tag; newest A14 (`ck8n`, `ck8nb`, `lh8n`) |
| unverified | Samsung One UI 9 | 9 (A17) | all `?` | 245 Samsung repos / every ref scanned: **0 Android-17 tags**; newest A16 `BP4A.251205.006` (`S938BXXU9CZDP`, `pa3q`); Fold8/Flip8/S26 codenames absent. Source: `.pm/MATRIX2-a/a17-addendum-notes.md` |
| out-of-scope | LG UX | 13 (SDK 33) | — | newest public dump `timelm`/`winglm` is Android 13 (2023-08/09), below minSdk 35 |

## 3. What the probe proves

**Counts: 2 full / 12 partial / 15 blocked** across the 29 probed UI-versions.

| outcome | count | rows |
|---|---:|---|
| full | 2 | OxygenOS 16 (measured), Oplus 16 qssi (`op611`) |
| partial — HUD entry off | 8 | OxygenOS 15, ColorOS 15, realme UI 6, Meizu Flyme 12, Honor MagicOS 9, Nothing OS 3, nubia RedMagicOS 10, Asus ROG UI 15 |
| partial — auto-dismiss suppression off (HUD entry present) | 3 | Funtouch OS 15, Nothing OS 4, Asus ROG UI 16 |
| partial — A17 adapter group setter / height / addNotification off | 1 | ColorOS 17 base (realme UI 7.0 proxy) |
| blocked — entrySbn (key resolves, SBN does not) | 11 | Pixel 15, One UI 7, HyperOS 2, HyperOS 3, Honor MagicOS 10, Motorola 15, Motorola 16, Sony 15, Sony 16, Lenovo ZUI 15, Fairphone 6 |
| blocked — entry identity (both key/SBN) | 4 | Pixel 16, One UI 8.5, HyperOS 4, AOSP 17 |

### 3.1 The A15 HUD entry is a 1-arg method the frozen engine does not resolve

**Resolved by ENG1:** `Capabilities.showNotification1` resolves `BaseHeadsUpManager.showNotification(NotificationEntry)`
and `SystemUiAdapter.installEntryHooks` hooks the resolved method directly; `onEntryAdded` is still
the fallback when no `showNotification` exists. The raw text below is the pre-ENG1 finding.

The engine looks for `HeadsUpManagerImpl.showNotification(NotificationEntry, boolean)`. The A15
family declares the entry point with **one** argument:

- `samsung-oneui7-a15/jadx/sources/com/android/systemui/statusbar/policy/BaseHeadsUpManager.java:838` — `public final void showNotification(NotificationEntry notificationEntry) {`
- `meizu-flyme-a15/.../statusbar/policy/BaseHeadsUpManager.java:130` — `public void showNotification(final NotificationEntry notificationEntry) {`
- `xiaomi-hyperos2-a15/.../statusbar/policy/BaseHeadsUpManager.java:737` — `public final void showNotification(NotificationEntry notificationEntry) {`
- `oppo-coloros15-a15/jadx/sources/com/android/systemui/statusbar/policy/HeadsUpManager.java:75` — `void showNotification(NotificationEntry notificationEntry);` (`HeadsUpManagerPhone extends BaseHeadsUpManager` is the implementation; the same source line is present in `realme-ui6-a15`)
- `google-pixel-a15/jadx/sources/com/android/systemui/statusbar/notification/headsup/HeadsUpManagerImpl.java:1257` — `public final void showNotification(final NotificationEntry notificationEntry) {`

Adding a class name alone cannot fix this: the same class carries the 1-arg method, and the engine's
hook expects the 2-arg call. This is a follow-up engine change, not a catalog-name gap (§5).

### 3.2 Entry identity moved off `NotificationEntry.getSbn()`

**Resolved by ENG1:** `SystemUiAdapter.identityOfRow/keyOfIdentity/sbnOfIdentity` reads
`NotificationEntry.getKey()/getSbn()`, then `PipelineEntry.key` / `NotificationEntry.mSbn`, then
`EntryAdapter.getKey()/getSbn()`; `EntryAdapter.getEntry()`/`mEntryAdapter`/`mEntry` supply the
identity object. HyperOS 3's `getKey`-but-no-`getSbn` shape is covered by the `mSbn` field. The raw
text below is the pre-ENG1 finding.

The engine reads the row SBN at `SystemUiAdapter.kt:268` — `val sbn = sbnOf(entry) ?: return null`.
The A15/A16 builds that report `entrySbn=0` carry the value in a field, or behind the A16
`EntryAdapter`:

- Samsung One UI 7 `.../collection/NotificationEntry.java:85` — `public StatusBarNotification mSbn;` (no `getSbn()`)
- Xiaomi HyperOS 2 `.../collection/NotificationEntry.java:68` — `public ExpandedNotification mSbn;` (no `getSbn()`)
- Pixel 15/16 `.../collection/NotificationEntry.java:56` — `public StatusBarNotification mSbn;` (no `getSbn()`)
- AOSP 16/17 `EntryAdapter` replacements (MATRIX1): HyperOS 4 `NotificationEntryAdapter.java:138/168`, One UI 8.5 `...:152/182`; `GroupExpansionManagerImpl.setGroupExpanded(EntryAdapter, boolean)` and `StatusBarNotificationPresenter.onExpandClicked(row, EntryAdapter, boolean)` are the adapter-typed signatures.

This is why the engine installs with `missingRequired=0` and then cannot register or capture a row on
15 of the 29 probed UIs. HyperOS 3 and the field-only builds resolve `getKey()` but not `getSbn()`, so
they fail one step later (blocked: entrySbn). ColorOS 17 keeps `getSbn()` (`NotificationEntry.java:281`)
and is *not* blocked by identity.

### 3.3 Other frozen-engine gaps

**Resolved by ENG1 (except where noted):** the 3-arg `onExpandClicked` is suppressed on A16/17; the
`EntryAdapter` group setter is called directly (the `setUserExpanded` fallback stays for builds with
neither); `notifyHeightChanged(String, boolean)` is the height refresh; `removeNotification` resolves
either parameter order; and the A17 update path hooks `NotificationRowBinderImpl.inflateViews` when
the row callback is absent. `collapseGroups` remains genuinely absent on the seven listed UIs and is
reported as a SKIP/feature-off, not a new name.

- **Shade-close session end.** `GroupExpansionManagerImpl.collapseGroups()` is absent (probe 0) on
  Pixel 15/16, One UI 7, Motorola 15/16, Sony 15/16, Fairphone 6 and Honor MagicOS 10. The engine's
  shade-close `SessionEnd` does not install there; group reopen after a shade close is feature-off.
- **HUD auto-dismiss suppression.** `StatusBarNotificationPresenter.onExpandClicked` is absent (probe 0)
  on 13 UIs (both ColorOS/realme 15, Meizu, Funtouch 15, Honor 9/10, Nothing 3/4, nubia, Asus 15/16,
  ColorOS 17 base, One UI 8.5, HyperOS 4, AOSP 17); the sticky-HUD suppression is feature-off on those.
- **Group setter fallback.** One UI 8.5, HyperOS 4, AOSP 17 and ColorOS 17 resolve `setUserExpanded`,
  not `setGroupExpanded(NotificationEntry, boolean)`; the engine's documented fallback is used.
- **Probe artifacts / caveats.** ColorOS 15 and realme UI 6 `setIsExpanded` is present in source but
  the dex2jar jar throws `VerifyError` (see `Y*`). The Sony Xperia A15 APK as published has a
  4,096-byte hole in stored `resources.arsc`; its two dex files were recovered byte-exact by offset
  correction (3,378/3,379 entries CRC-verified), and the versionName is from the rebuilt manifest.
  Motorola tags/fingerprints differ in one build letter (H vs M); both are recorded in the META.
- **vivo Funtouch 15** is an SDK-35 SystemUI (versionName 15.0.0.0) on an Android-16 Beta platform
  (`BP2A.250124.003.A1`, preview_sdk=1); the row is kept as SDK 35 by the brief's gate and the platform
  difference is recorded.

### 3.4 Android 17 ColorOS-base diff vs the measured OOS 16

Measured side: `.local/corpus/oos16-systemui/16.0.9.400-live` decoded to
`/home/abdulkarim/vendor-sysui/oos16-live/jadx`. A17 side: realme GT 8 Pro
`/home/abdulkarim/vendor-sysui/realme-coloros17-a17/jadx` (realme UI 7.0 on the ColorOS 17 base,
versionName `17.99.02`, sha256 `0cbc2520…`). Probe: `.pm/MATRIX2-a/probe-add1.md`. **Exact CPH2747
ColorOS 17 build was not found** (`op611fl1` has A16 only); this is the Oplus-17 proxy.

| piece | OOS 16 measured | ColorOS 17 base (A17) | probe |
|---|---|---|---|
| required row/exp | 3/3 | 3/3 | pass |
| arrow | `mExpandClickListener` + `onClick(View)` | same names | 1/1 |
| HUD `showNotification` | `HeadsUpManagerImpl.java:1179` — `public final void showNotification(NotificationEntry notificationEntry, boolean z) {` | `:940` — same 2-arg name/signature | 1/1 |
| HUD `onEntryAdded` | `:863` — `public void onEntryAdded(HeadsUpEntry headsUpEntry, PinnedStatus pinnedStatus) {` | `:598` — same | 1/1 |
| entry key / SBN | `NotificationEntry.java:251` `getKey()` / `:302` `getSbn()` | `PipelineEntry.java:51` `getKey()` / `EntryAdapter.java:35`; `NotificationEntry.java:281` `getSbn()` | 1/1 |
| shade-open | `NotificationStackScrollLayout.java:6126` `setIsExpanded(boolean)` | `:5017` — same | 1/1 |
| group setter | `GroupExpansionManagerImpl.java:102` `setGroupExpanded(NotificationEntry, boolean)` | `:113` — `setGroupExpanded(EntryAdapter, boolean)`; fallback `ExpandableNotificationRow.java:3386` `setUserExpanded(boolean, boolean)` | 0; fallback |
| `collapseGroups` | `GroupExpansionManagerImpl.java:71` | `:78` | 1/1 |
| HUD dismiss | `StatusBarNotificationPresenter.java:136` `onExpandClicked(NotificationEntry, boolean)` | `:330` — `onExpandClicked(ExpandableNotificationRow, EntryAdapter, boolean)` | 0 |
| height refresh | `ExpandableNotificationRow.java:1627` `notifyHeightChanged(boolean)` | `:1782` — `notifyHeightChanged(String, boolean)` | 0 |
| child add | `NotificationChildrenContainer.java:141` `addNotification(row, int)` | container `:55` has no `addNotification`; `ExpandableNotificationRow.java:785` `addChildNotification(row, int)` | add 0 / child 1 |
| expansion listener | probe 0; interface emitted empty at `ExpandableNotificationRow.java:400` | probe 0; empty at `:414`; exact signature **UNVERIFIED** | 0/0 |
| Oplus carrier | `oplusTouchHelper=1` | `1` (`OplusNotificationChildrenContainer.java:15`) | 1/1 |

The core path survives: required pieces, HUD `showNotification`/`onEntryAdded`, arrow, shade-open,
`collapseGroups`, group summary and `getKey`/`getSbn` all resolve. The A17 regressions are the
adapter-typed `setGroupExpanded` (fallback `setUserExpanded` works), the 3-arg `onExpandClicked`
(auto-dismiss suppression off), the `notifyHeightChanged(String, boolean)` change (height refresh off)
and the dropped `NotificationChildrenContainer.addNotification` (`addChildNotification` still present).
`expansionListenerOnChanged=0` is **not** an A17 regression: the measured OOS 16 probe already reports 0.
So the owner's phone should keep the core expansion/HUD/group/shade behaviour after ColorOS 17, but the
sticky-HUD suppression and height invalidation are at risk until the engine learns the A17 shapes.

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
| HUD class chain | `showNotification(NotificationEntry,boolean)` on 16; **1-arg `showNotification(NotificationEntry)` on 15** | `onEntryAdded` only on 16/17; no `showNotification` | Funtouch 15 decode: both | A15 decodes: 1-arg | 0/61 |
| row type | `ExpandableNotificationRow` | `ExpandableNotificationRow` | `ExpandableNotificationRow` | `ExpandableNotificationRow` on all probed | 0/61 |
| group pipeline | `GroupEntry` + `GroupExpansionManagerImpl` | `GroupEntry` field-only summary; `GroupExpansionManagerImpl` present; `setGroupExpanded(EntryAdapter)` on A17 | `GroupEntry.getSummary` | field-only summary on A15/A16 Motorola/Sony/Lenovo/Fairphone | 0/61 |
| group manager | `setGroupExpanded` | `setGroupExpanded` (EntryAdapter on A16/17) | `setGroupExpanded` | `setGroupExpanded` (sUE fallback on One UI 8.5/HyperOS 4/AOSP 17) | 0/61 |

Consequence: the Duo set is useful for **which ROM families to pull next** (Samsung 16 reports,
Xiaomi 15, OnePlus 14 are the field weight), not as UI capability evidence. The A16/17 entry-identity
blocker and the A15 1-arg HUD gap below are the two field-wide issues.

## 5. What a follow-up needs

The 15 blocked rows and the 12 partial rows are **not a catalog-name gap**. A follow-up engine round
must:

1. **Entry identity.** Read `NotificationEntry.getSbn()` when present, else the `mSbn` field, else
   `EntryAdapter.getSbn()`; read `getKey()` from `PipelineEntry.key`/`EntryAdapter.getKey()`. This is
   the single largest win: 15 of 29 probed UIs cannot register/capture a row today.
2. **A15 HUD entry.** Hook `BaseHeadsUpManager.showNotification(NotificationEntry)` (or the
   `HeadsUpManagerPhone`/`HeadsUpManagerImpl` 1-arg override), substituting `args[0]` exactly as the
   2-arg path does. This restores the stale-sibling veto/expansion entry on OxygenOS/ColorOS/realme 15,
   Flyme 12, MagicOS 9, Nothing OS 3, RedMagicOS 10 and ROG UI 15.
3. **Shade-close signal.** `collapseGroups()` is absent on seven UI-versions; find the A15/A16
   equivalent or carry the session end another way.
4. **HUD auto-dismiss suppression.** `presenter.onExpandClicked` is absent on 13 UI-versions; keep the
   documented fallback or add the vendor presenter name if one is proven.
5. **A17 adapter shapes.** On the ColorOS 17 base the group setter is `setGroupExpanded(EntryAdapter,
   boolean)` (sUE fallback works), the presenter is `onExpandClicked(row, EntryAdapter, boolean)`, and
   `notifyHeightChanged(String, boolean)`; the direct `NotificationChildrenContainer.addNotification`
   is gone (`addChildNotification` remains). The engine's HUD suppression and height invalidation need
   these shapes. Also fetch the exact CPH2747 ColorOS 17 build when it is dumped to confirm the realme
   proxy; no APK exists on the public server today.

All five are behaviour changes and were outside this freeze. The decoded names/lines above are the
evidence base. **Catalog names added: none. JVM tests added: none.**

## 6. Probe evidence and artifacts

| artifact | path |
|---|---|
| MATRIX1 probe (6 UIs + calibration) | `.pm/MATRIX1-a/probe-canonical.md`, `.pm/MATRIX1-a/probe-final.md` |
| MATRIX2 core probe (10 UIs) | `.pm/MATRIX2-a/probe-core.md` |
| MATRIX2 all-vendor probe (16 → 23 UIs) | `.pm/MATRIX2-a/probe-all.md`, `.pm/MATRIX2-a/probe-final.md` |
| MATRIX2 A17 addendum probe (24 UIs) | `.pm/MATRIX2-a/probe-add1.md`, `.pm/MATRIX2-a/a17-addendum-notes.md` |
| probe corpus (24 UIs, dex2jar 2.4 jars) | `/home/abdulkarim/vendor-sysui/probe2/` |
| APKs + META (outside git) | `/home/abdulkarim/vendor-sysui/<ui>/` |
| ColorOS 17 proxy APK + OOS 16 baseline | `/home/abdulkarim/vendor-sysui/realme-coloros17-a17/`, `/home/abdulkarim/vendor-sysui/oos16-live/` |
| jadx trees | core 10 + One UI 8.5 + ColorOS 17 + OOS 16 baseline; the 13 late-added MATRIX2 rows (Honor 9/10, Motorola 15/16, Nothing 3/4, nubia, Asus 15/16, Sony 15/16, Lenovo, Fairphone) are **dex2jar-probe only, no jadx tree** |
| per-row TSVs | `/home/abdulkarim/vendor-sysui/_matrix2/waveA1.tsv`, `waveA4.tsv`, `waveC2.tsv`, `waveC3.tsv` |

Every probed row's APK sha256 is in its `META.txt` / `probe2/<ui>/meta.txt`; the report
`.pm/MATRIX2-report.md` repeats them in one table. All artifacts are outside the repo and are not
committed.
