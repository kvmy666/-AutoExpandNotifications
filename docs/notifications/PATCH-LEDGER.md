# Patch ledger — 53 legacy patches carried to the single engine

Code: `54cbfc8` on `merge/rc1`. The ids and order are the R2 canonical ledger; the "what" text is
condensed from the R2 ledger, and the locations are the final symbols at `54cbfc8`, not the R2/E1
paths.

**53/53 rows carried; 96 locations verified at 54cbfc8; 0 UNVERIFIED.**

Status legend: **JVM green** = covered by the 310-test suite (`310 / 0 failures / 0 errors /
4 skipped`, 35 XML files) at `54cbfc8`; **static** = grep/path check, no JUnit; **device
PENDING** = not run at this commit. `KF-*` ids in `ExpandEngineContractTest` are the new-engine
green twins; the four `LegacyKnownFailures` are skipped by default and are the legacy model, not
live-engine failures (see `docs/notifications/TESTING.md`).

| # | patch (what) | final location | test / status |
|---|---|---|---|
| PL-01 | 400 ms keyguard click-suppress window → LS argument gate | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:778` `onSystemIsExpanded`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:285` `installIsExpanded` | L1 — JVM green |
| PL-02 | lazy `onExpandClicked` hook with a latched bind → native boolean gate | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:119` `installRowHooks`; `:211` `notif headsup hook bound=`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/Capabilities.kt:207` `capsLine` | OneWriterPerPropertyTest — JVM green |
| PL-03 | substring arrow-field search cached forever → exact capability | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/Capabilities.kt:404` `fExpandClickListener`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:538` `expandPinned` | HUD-0ms — JVM green |
| PL-04 | silent keyguard arrow click with a nulled listener → LS argument gate | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:727` `findExpandButton`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:285` `installIsExpanded` | L1/L2 — JVM green |
| PL-05 | `expandGroupIfNeeded` grouped-HUD pass → one HUD entry choice + group setter | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:664` `onPinnedTrue`; `:751` `hudExpandAllowed`; `:517` `onHudOffer`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1013` `offer` | HUD grouped child expands at 0 ms — JVM green |
| PL-06 | `collapseChildNoAnim` direct `setUserExpanded(false)` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:455` `childFlow`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:833` `setUserExpanded` | CT-D4 — JVM green |
| PL-07 | 3.3.5 swipe toggle wrote `mExpandedWhenPinned`/height directly | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:846` `onSwipe`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:566` `toggle` branch of `expandPinned` | CT-H16 — JVM green |
| PL-08 | `handleChildAttached` heads-up child branch | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:273` `summaryFlow`; `:415` `expandEligibleChildren`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:318` `childrenOf` | CT-D9 — JVM green |
| PL-09 | render-time `repairChildLayouts` → one reselect per group-state change; symbol renamed | deleted — `reselectGroupChildLayout`; replacement `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:798` `reselectChildLayout` | CT-D9 — JVM green; DEV-D9 layout device PENDING |
| PL-10 | `applyCollapsed` arrow toggle → non-user collapse setter | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:455` `childFlow`; `:470` `CoreWrite`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:833` `setUserExpanded` | KF-BUG1 / CT-D4 — JVM green |
| PL-11 | `Attribution` presenter suppressor (always) → scoped suppression | deleted — `Attribution`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:80` `HudWriteScope`; `:566` unsuppressed user path | KF-BUG3 — JVM green; live HUD auto-dismiss device PENDING |
| PL-12 | grouped-HUD `setUserExpanded(true,true)` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:664` `onPinnedTrue`; `:670` `if (s.isSummaryRow())` | KF-BUG4 / HUD grouped child — JVM green |
| PL-13 | `toggleFromSwipe` two-engine bridge | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:846` `onSwipe` | CT-H16 — JVM green |
| PL-14 | `swipeCollapsed` read the E1 `aeCollapsed` flag | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/HudLifecycle.kt:22` `HudLifecycle` | CT-H16 / OneWriter — JVM green |
| PL-15 | 250 ms HUD-exit collapse → clear only `mExpandedWhenPinned` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:701` `onPinnedFalse`; `:725` `onHudEnd` | KF-BUG1 / HUD end — JVM green |
| PL-16 | `promoteNewest` stale-entry substitution | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:517` `onHudOffer` | CT-H9 — JVM green |
| PL-17 | `installHudEntryFallback` `onEntryAdded` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:983` `installOnEntryAdded` | CT-H10 — JVM green; DEV-H10 device PENDING |
| PL-18 | `promoteOnEntry` create + swap heads-up entry | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1013` `offer`; `:1035` `if (create)`; `:1041` `param.args[0] = replacement` | CT-H10 — JVM green |
| PL-19 | `initiator` stack-walk collapse classifier → arrow-intent marker | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:37` `ArrowIntent`; `:1051` `installGroupIntent` | CT-D14 — JVM green |
| PL-20 | 60 ms single HUD arrow post → synchronous 0 ms write | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:664` `onPinnedTrue`; `:696` `hud expand pinned age=0 key=` | KF-BUG4 / HUD-0ms — JVM green |
| PL-21 | `hudPendingKey` / 5 s pending slot → per-key lifecycle | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/HudLifecycle.kt:46` `HudLifecycles`; `:63` `offer` | KF-BUG3 / OneWriter — JVM green |
| PL-22 | `groupSummaryPkgs` + 120 s TTL → live summary registry + group-key normalization | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:357` `pkgHasLiveSummary`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:981` `policyGroupKey` | D13 c re-parent — JVM green |
| PL-23 | `RowStateStore` back-off (1.5 s/5 s) → observe-only reset | deleted — `RowStateStore`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:831` `onResetUserExpansion` | D19 — JVM green |
| PL-24 | quiet-gap one-shots (`aeAutoExpanded`, 300 ms) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:190` `singleFlow` | CT-D1 — JVM green |
| PL-25 | cold-trigger strings / not-newest strings → event types + per-scope newest | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/CoreTypes.kt:148` `Post`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/RowState.kt:94` `refreshNewest`; `:107` `isNewest` | KF-BUG2 / M1 — JVM green |
| PL-26 | `Attribution` re-entrancy/user-vs-us token → strict surface ownership | deleted — `Attribution`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/CoreTypes.kt:29` `CoreSurface` | OneWriterPerPropertyTest — JVM green |
| PL-27 | Engine-1 body gates (`v2OwnsHud`/`useV2`) | `app/src/main/java/io/github/kvmy666/autoexpand/MainHook.kt:137` `notif.install(lpparam)` | CT-X9 — JVM green |
| PL-28 | global `newestChildKey` / `hudKey` slot → per-entry lifecycle | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/HudLifecycle.kt:22` per-entry record; `:63` `offer` | HUD grouped child / OneWriter — JVM green |
| PL-29 | E1/E2 kill-switch split → one HUD block reason | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:765` `hudBlockReason` | H21 / H22 — JVM green |
| PL-30 | Engine-1 install block | deleted — E1 install; `app/src/main/java/io/github/kvmy666/autoexpand/MainHook.kt:137` one `notif.install` | CT-X9 — JVM green |
| PL-31 | E1 `onLayout` per-open arrow driver | deleted — E1 `onLayout`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:214` `installColdTriggers` | CT-D1 / L6 — JVM green |
| PL-32 | E1 `setSystemExpanded` after-hook post-expand → core argument rewrite | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:224` `onShadeSystemExpanded`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:472` `argParam.args[0] = true` | CT-D1 — JVM green |
| PL-33 | attach-time child collapse via `addNotification` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:455` `childFlow`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:318` `childrenOf` | CT-D4 — JVM green |
| PL-34 | attach-time child collapse via `addChildNotification` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/Capabilities.kt:462` `addNotification`; `:463` `addChildNotification`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/HookTargets.kt:42` `childrenContainers`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:381` `attachedChildren` | CT-D4 — JVM green; DEV-D9 / HyperOS static |
| PL-35 | E1 `setExpandedWhenPinned` before-hook state sync | deleted — E1 `setExpandedWhenPinned` hook; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:160` `setPinnedStatus`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:664` `onPinnedTrue` | KF-BUG4 — JVM green |
| PL-36 | resource-id arrow discovery fallback | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:727` `findExpandButton`; `:740` `isExpandButton` | HUD-0ms — JVM green; DEV-H1 fallback device PENDING |
| PL-37 | Oplus heads-up touch-helper swipe tracking | `app/src/main/java/io/github/kvmy666/autoexpand/hook/HudSwipeToggle.kt:47` `installTouchHelper` | CT-H16 — JVM green |
| PL-38 | activity-starter click/launch block | `app/src/main/java/io/github/kvmy666/autoexpand/hook/HudSwipeToggle.kt:100` `installLaunchBlock` | CT-H16 — JVM green |
| PL-39 | `MessagingTextMessage.setMaxDisplayedLines` clamp | `app/src/main/java/io/github/kvmy666/autoexpand/hook/MaxLinesClamp.kt:22` `fun install`; `:33` `findAndHookMethod` | CT-D3 — JVM green; DEV-D3 device PENDING |
| PL-40 | E1→E2 swipe bridge static | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:102` `onSwipe`; `app/src/main/java/io/github/kvmy666/autoexpand/MainHook.kt:39` lambda wiring | CT-H16 — JVM green |
| PL-41 | `swipeToggleBypass` global E1 re-enable | deleted — `swipeToggleBypass`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:102` `onSwipe`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/HudLifecycle.kt:22` | CT-H16 / CT-X9 — JVM green |
| PL-42 | `EngineSelection` + `notif_engine_mode`/`notif_engine_v2` | deleted — `EngineSelection`; `app/src/main/java/io/github/kvmy666/autoexpand/MainHook.kt:137` one install; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:41` `fun install` | CT-X9 + GATE-NO-ENGINE — JVM green / static |
| PL-43 | Settings engine selector + restart card | deleted — Settings engine card; `app/src/main/java/io/github/kvmy666/autoexpand/SettingsScreens.kt:377` `"notifications" ->`; `:380` `SectionLabel("Auto-expand")` | GATE-NO-ENGINE — static |
| PL-44 | `OemDetector` / `autoWantsV2` brand routing | deleted — brand routing; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/Capabilities.kt:556` `val family: String` | CT-X9 + GATE-NO-BRAND — JVM green / static |
| PL-45 | `NotifProbe` third hook layer always installed | `app/src/main/java/io/github/kvmy666/autoexpand/MainHook.kt:105` probe opt-in; `app/src/main/java/io/github/kvmy666/autoexpand/hook/NotifProbe.kt:117` `if (!on())` | CT-X5 + GATE-PROBE — JVM green / static |
| PL-46 | duplicate E1/E2 visible-type/height hooks | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1194` `installHudLayoutFallback`; `:927` `if (!caps.arrowCapable)` | CT-X9 — JVM green |
| PL-47 | E2 `resetUserExpansion` reconcile → observe-only | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:831` `onResetUserExpansion` | D19 — JVM green |
| PL-48 | E2 pinned-path `setExpandedWhenPinned` call (absent setter) | deleted — absent-setter call; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:757` `hudArrowWrite`; `:664` `onPinnedTrue` | KF-BUG4 — JVM green |
| PL-49 | `applyExpanded` arrow toggle in reconcile | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:224` `onShadeSystemExpanded` | CT-D1 / KF-BUG2 — JVM green |
| PL-50 | dead `ungroup_notifications_enabled` pref (owner decision) | deleted — dead pref; `docs/notifications/notifications-ar.md:341` `headsup_max_lines` (no ungroup pref row) | GATE-NO-UNGROUP — static |
| PL-51 | dead `HookTargets.childrenContainer` | deleted — `childrenContainer`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/HookTargets.kt:42` `childrenContainers` remains | GATE-NO-DEAD + CT-D4 — static / JVM green |
| PL-52 | dead `RowStateStore.forget` / `clear` | deleted — `RowStateStore.forget/clear`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/RowState.kt:18` `class RowState` | GATE-NO-DEAD + D19 — static / JVM green |
| PL-53 | `applyGroupExpanded` arrow-open summary → group setter | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:400` `surface = CoreSurface.GROUP`; `:403` `value = true`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:862` `setGroupExpanded` | CT-D4 — JVM green |

## Static gates at 54cbfc8

| gate | result |
|---|---|
| `grep -rn -e EngineSelection -e notif_engine_mode -e notif_engine_v2 -e NotificationExpander -e NotifEngineV2 -e RowApi -e RowStateStore -e Attribution app/src/main` | 0 |
| `grep -rn 'ungroup_notifications_enabled' app/src/main docs/notifications` | 0 |
| `grep -rn 'childrenContainer(' app/src/main` | 0 |
| empty `catch (...) {}` in `hook/`, `report/`, `selftest/` | 0 |
| `git diff --check` | clean |
