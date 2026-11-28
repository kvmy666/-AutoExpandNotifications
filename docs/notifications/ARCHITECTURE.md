# Notification architecture — RC1 single engine

Code: `54cbfc8` on `merge/rc1` (RC1 base `b643d4c`; repo base `f94ed22`) · app 4.0.0 / 40000
(`app/build.gradle.kts:33-34` — `versionCode = 40000` / `versionName = "4.0.0"`).

Everything below describes the final code at that commit. Runtime evidence is
CPH2747 / OxygenOS 16.0.9.400 / SDK 36 only; the R7 commit itself was JVM-gated, not installed.

محرّك واحد: حدث واحد ← نتيجة واحدة ← كتابة واحدة.

## 1. One engine

`MainHook` installs the notification engine exactly once, beside the two separate features
(swipe, max-lines):

`app/src/main/java/io/github/kvmy666/autoexpand/MainHook.kt:137` — `notif.install(lpparam)`

The install order is the only public path:

| step | code | what happens |
|---|---|---|
| 1 | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:43` — `SafeHooks.install("NotifHooks.install")` | the whole install is guarded; a throw is logged, never propagated |
| 2 | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:45` — `EngineGate.ready = false` | no observer body can run against a half-installed engine |
| 3 | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:49` — `if (!adapter.bind(lpparam, prefs))` | `Capabilities.resolve`; a missing required piece logs `notif engine NOT installed` |
| 4 | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:60` — `val core = ExpandEngine(adapter, prefsFacts)` | one pure core per process |
| 5 | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:63` — `core.handle(CoreEvent.Install(engineCount = 1))` | the core reports `install engineCount=1 effective=1` |
| 6 | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:67-68` — `adapter.installAuxHooks(lpparam, core)` / `installRowHooks(lpparam, core)` | aux hooks first, then row hooks |
| 7 | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:74` — `EngineGate.ready = true` | publish point; bodies may run from here |

`NotifHooks` is the only engine in the process and has no runtime selector, no second writer and
no timer (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:18` —
`The only notification engine in the process.`; `:20-22` — `each SystemUI call becomes exactly one [CoreEvent]`).
Static check at `54cbfc8`: `grep -rnE 'EngineSelection|notif_engine_mode|notif_engine_v2|NotificationExpander|NotifEngineV2|RowApi|RowStateStore|Attribution' app/src/main` = 0.

Flow per event:

```
SystemUI call ──► NotifHooks / SystemUiAdapter hook body
                 └─ CoreEvent(key, …)
                    └─ ExpandEngine.handle(event)      pure: no Android, no Xposed, no sleep
                       └─ CoreResult(decision, reason, logLine, writes)
                          └─ SystemUiAdapter.execute(writes)   ordered, one property per write
                             └─ DiagRecorder.record(write, outcome)
```

- The core contract is `CoreWorld` + `CoreEvent` (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/CoreTypes.kt:120` — `interface CoreWorld`;
  `:147` — `sealed interface CoreEvent`). The adapter implements `CoreWorld`; the core never reads a
  view or a field directly, and asks `CoreWorld` for wall/uptime time.
- `ExpandEngine.handle` is one exhaustive `when` over the event (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:35` —
  `fun handle(event: CoreEvent): CoreResult = when (event) {`). `SessionEnd` is NOOP/no-writes
  (`:57` — `is CoreEvent.SessionEnd -> {`); `SessionStart` runs the proactive path
  (`:66` — `is CoreEvent.SessionStart -> onSessionStart(event.reason)`); `Install` reports one engine
  (`:91` — `is CoreEvent.Install -> result(`).
- The core has no timers and no threads (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:22` —
  `The core has no timers and no threads.`). The 0 ms HUD expansion is a synchronous write inside the
  pin callback, not a posted task.
- The adapter executes the write list in order (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:439` —
  `fun execute(`) and counts every outcome (`:508` — `record(write, outcome)`).

Decision vocabulary (`CoreDecision`, `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/CoreTypes.kt:41` — `enum class CoreDecision {`):
`REGISTERED, ATTACHED, UPDATED, EXPAND, ALREADY_EXPANDED, EXPAND_GROUP, COLLAPSE, SKIP, DEFER,
ALLOW, VETO, REPLACE, PINNED, UNPINNED, CANCELLED, SWIPED, READ_REWRITTEN, GROUP_MEMORY, TICK,
INSTALLED, PREFS_APPLIED, NOOP`. A `CoreResult` cannot be silent: reason, source and log line are
required non-blank (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/CoreTypes.kt:79-83`).

### Write ownership

`CoreSurface` is the ownership boundary (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/CoreTypes.kt:29` —
`enum class CoreSurface { HUD, SHADE, LS, GROUP, STATE }`). `CoreWrite` carries
`surface, key, property, value, source` (`:32` — `data class CoreWrite(`).

| surface | property | adapter primitive | code |
|---|---|---|---|
| SHADE | `isSystemExpanded` | argument rewrite on the observed `setSystemExpanded(false)`, else `setSystemExpanded(row, true)` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:469-479`; rewrite plumbing `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:254-260` |
| SHADE | `userExpansion` | `setUserExpanded(row, false, false)` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:480-484`; `:833` |
| SHADE | `reselectLayout` | `NotificationContentView.selectLayout(false, true)` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:485-489`; `:798-831` |
| HUD | `arrowExpand` | the row's own arrow, inside `HudWriteScope` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:448-452`; `:604-640` |
| HUD | `arrowToggle` | the row's own arrow, unsuppressed (user swipe) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:453-457`; `:566-601` |
| HUD | `expandedWhenPinned` | field clear before unpin | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:458-460`; `:752-770` |
| HUD | `replaceEntry` | `showNotification` `args[0]` substitution | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:461-466`; `:1026-1046` |
| GROUP | `groupExpanded` | `GroupExpansionManagerImpl.setGroupExpanded` + native `onExpansionChanged` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:492-493`; `:862-910` |
| LS | `allowOnKeyguard` | `isExpanded(boolean)` argument only | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:497-502`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:303-310` |
| STATE | `groupCollapsedByUser` | adapter bookkeeping log; no SystemUI write | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:503-506` |

## 2. Surfaces and live SystemUI members

Live member evidence is the R4 live-jadx table for `CPH2747_16.0.9.400(EX01)` / SystemUI
`16.99.12`; the quotes below are the R4 verbatim lines, not new decompilation. The repo-side code
column is verified at `54cbfc8`.

| surface | write | live SystemUI member (R4 §HUD / §Capabilities) | repo code |
|---|---|---|---|
| HUD | arrow pin expansion | `ExpandableNotificationRow.mExpandClickListener` — `public final AnonymousClass1 mExpandClickListener;`; pinned branch — `z = !expandableNotificationRow.mExpandedWhenPinned;` / `expandableNotificationRow.mExpandedWhenPinned = z;` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:757-763`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:651-662` |
| HUD | clear pinned flag | `ExpandableNotificationRow` — `public boolean mExpandedWhenPinned;` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:701-749`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:752-770` |
| HUD | stale→fresh entry | `HeadsUpManagerImpl` — `public final void showNotification(NotificationEntry notificationEntry, boolean z) {` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:566-589`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1013-1049` |
| HUD | keep auto-dismiss | `StatusBarNotificationPresenter` — `public final void onExpandClicked(NotificationEntry notificationEntry, boolean z) {` / `this.mHeadsUpManager.setExpanded(notificationEntry, z);`; `HeadsUpManagerImpl` — `cancelAutoRemovalCallbacks("setExpanded(true)");` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:80-96`; `:934-960` |
| SHADE | single expand | `ExpandableNotificationRow.setSystemExpanded(boolean)` (R4 §Capabilities `:3273` `setSystemExpanded`) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:255-268`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:470-476` |
| SHADE | child collapse | `ExpandableNotificationRow` — `setUserExpanded(boolean z, boolean z2)` (R4 §Capabilities `:3784`) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:470-483`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:833-860` |
| SHADE | child layout | `NotificationContentView` — `public final void selectLayout(boolean z, boolean z2) {` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:438-453`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:798-831` |
| GROUP | open/close summary | `GroupExpansionManagerImpl` — `public final void setGroupExpanded(NotificationEntry notificationEntry, boolean z) {` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:394-409`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:862-910` |
| GROUP | session end | `GroupExpansionManagerImpl` — `public final void collapseGroups() {` (R4 Addendum 4) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1113-1134` |
| GROUP | session start | `NotificationStackScrollLayout` — `public void setIsExpanded(boolean z)` (R4 Addendum 5) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1141-1168` |
| LS | keyguard argument | `ExpandableNotificationRow` — `public final boolean isExpanded(boolean z) {` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:778-827`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:293-313` |

SHADE argument rewrite: the `setSystemExpanded(false)` before-hook filters the one rewrite out of the
result and hands it the hook parameter; ordering is deliberate, because SystemUI itself writes the
summary through the same setter.

`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:254-260` —
`result.writes.filter {` … `adapter.execute(rewrite, argParam = param)`;
`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:471-473` —
`if (argParam != null) {` / `argParam.args[0] = true`.

HUD presenter suppression: the auto-expand arrow runs only inside `HudWriteScope`; a real user tap
runs at depth 0 and still reaches the presenter, so the banner can be pinned open.

`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:85` —
`fun suppressPresenter(block: () -> Unit) {`;
`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:945` —
`if (!HudWriteScope.isSuppressed()) return@run`; `:946` — `param.result = null`.

The arrow still toggles `mExpandedWhenPinned` because that row listener is not the presenter; the
presenter is only its tail doorbell. With the doorbell muted, `HeadsUpManagerImpl` keeps its normal
auto-removal timer.

## 3. Capabilities

`Capabilities.resolve` measures the process's real classes once; a fully resolved answer is cached,
an incomplete one is rebuilt on retry (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/Capabilities.kt:300-309`).
Only three pieces are required; `missingRequired` stops the install
(`:205` — `fun missingRequired(): List<Piece> = pieces.filter { it.required && !it.present }`).

Required at `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/Capabilities.kt:480-485`:
`row`, `expansionRead`, `expansionWrite`. Everything else is optional and only disables its feature.

| piece | req | consumer |
|---|---|---|
| `row` | yes | row class; install gate |
| `expansionRead` | yes | `RowSnapshot.expandedUngated` |
| `expansionWrite` | yes | shade expansion writes |
| `arrowField` | no | HUD arrow presence (`fExpandClickListener`) |
| `arrowOnClick` | no | listener cast / `onClick(View)` invoke |
| `setHeadsUp` | no | `CoreEvent.HeadsUp`; row or `NotificationEntry` method |
| `setPinnedStatus` | no | 0 ms pin event (`CoreEvent.Pinned`) |
| `pinnedStatus` | no | `PinnedStatus.isPinned()` |
| `expandedWhenPinnedField` | no | read/clear the pinned flag |
| `notifyHeightChanged` | no | direct pinned-state fallback; 1- or 2-arg shape |
| `expansionChangedListener` | no | fallback listener field |
| `expansionListenerOnChanged` | no | fallback listener call |
| `getIntrinsicHeight` | no | height fallback |
| `getPinnedHeadsUpHeight` | no | height fallback |
| `contentView` | no | layout fallback |
| `calculateVisibleType` | no | 2→1 fallback |
| `selectLayout` | no | child layout reselect |
| `shadeSetExpanded` | no | `CoreEvent.SessionStart` |
| `isPinned` | no | HUD gates |
| `isChildInGroup` | no | child facts / reselect log |
| `isSummaryWithChildren` | no | group capability |
| `isGroupExpanded` | no | group state read |
| `onExpansionChanged` | no | native group-open notification |
| `groupExpansionManager` | no | manager field |
| `setGroupExpanded` | no | group write; `NotificationEntry` or `EntryAdapter` parameter |
| `collapseGroups` | no | `CoreEvent.SessionEnd` |
| `presenterOnExpandClicked` | no | presenter suppression; 2- or 3-arg shape |
| `showNotification` | no | HUD entry gate; 1- or 2-arg shape |
| `onEntryAdded` | no | HUD entry fallback + HUD pin when `setPinnedStatus` is absent |
| `createHeadsUpEntry` | no | fallback entry creation |
| `removeNotification` | no | `CoreEvent.Cancel`; either parameter order |
| `childrenContainer` | no | attached-child enumeration |
| `addNotification` | no | capability fact only; no hook in the single engine |
| `addChildNotification` | no | A16/17 summary/child registration before the first shade render |
| `messagingText` | no | max-lines feature target |
| `setMaxDisplayedLines` | no | max-lines feature write |
| `oplusTouchHelper` | no | swipe gesture tracker |
| `activityStarter` | no | swipe launch block |
| `groupEntrySummary` | no | parent→summary key |
| `entryGetParent` | no | legacy `pipelineGroupedOf`; A16/17 uses `EntryAdapter.getParent`/attach-state |
| `entryKey` | no | row key; entry method, `PipelineEntry.key`, or `EntryAdapter.getKey()` |
| `entrySbn` | no | `StatusBarNotification`; entry method, `mSbn` field, or `EntryAdapter.getSbn()` |
| `sbnKey` | no | key from SBN |
| `sbnPackage` | no | package |
| `sbnGroupKey` | no | raw group key |
| `sbnNotification` | no | `Notification.when` / flags |
| `sbnPostTime` | no | `when` fallback |

R4's expected-live column marks every piece `yes` except `setMaxDisplayedLines` (declared by the
framework `MessagingTextMessage`, not the SystemUI dex) and the `entryGetParent` / `entryKey` /
`entrySbn` / `sbn*` groups; R4 marks those UNVERIFIED rather than present or absent. The runtime
`caps` line at `54cbfc8` was not captured.
**Verified absent on this OxygenOS build:** `ExpandableNotificationRow.setExpandedWhenPinned(boolean)`
(no declaration in the row dex; R4 §Capabilities) and `setMaxDisplayedLines` in the SystemUI dex
(the framework `MessagingTextMessage` widget declares it). The absent pinned setter is deliberately
not a piece; the pinned path writes `mExpandedWhenPinned` through the arrow instead.

## 4.1 A16/17 EntryAdapter identity (ENG1)

The 47 piece names above are unchanged. On AOSP 16/17 a piece is present when **any** of its
documented shapes resolves; the legacy shape is always tried first, so OxygenOS 16 keeps its
original member and its `caps` line is byte-identical.

One identity primitive replaces the old direct `NotificationEntry.getKey()/getSbn()` reads
(`SystemUiAdapter.kt:421` — `private fun identityOfRow(row: Any): Identity {`). It resolves, in
order: `row.getEntry()/getEntryLegacy()`; `row.getEntryAdapter()` / `mEntryAdapter` →
`EntryAdapter.getEntry()`; raw `NotificationEntry.mEntry` / `.row` fields. Key/SBN are read from
the entry methods, then `PipelineEntry.key` / `NotificationEntry.mSbn`, then
`EntryAdapter.getKey()/getSbn()` (`SystemUiAdapter.kt:439`, `:449`; `Capabilities.kt:237-247`).
Tried signatures are data in the piece, never a brand branch (`Capabilities.kt:656-704`).

The adapter also learned the A16/17 write shapes, again legacy-first:

| intent | legacy (OOS 16) | A16/17 shape |
|---|---|---|
| group setter | `setGroupExpanded(NotificationEntry, boolean)` | `setGroupExpanded(EntryAdapter, boolean)` (`SystemUiAdapter.kt:1094`) |
| presenter suppression | `onExpandClicked(NotificationEntry, boolean)` | `onExpandClicked(row, EntryAdapter, boolean)` (`:1222`) |
| height refresh | `notifyHeightChanged(boolean)` | `notifyHeightChanged(String, boolean)` (`:887`) |
| HUD entry | `showNotification(NotificationEntry, boolean)` | `showNotification(NotificationEntry)` on `BaseHeadsUpManager` (A15) or `onEntryAdded(HeadsUpEntry, PinnedStatus)` |
| cancel | `removeNotification(String, boolean, String)` | `removeNotification(String, String, boolean)` |
| heads-up | `ExpandableNotificationRow.setHeadsUp(boolean)` | `NotificationEntry.setHeadsUp(boolean)` |
| update | row `onNotificationUpdated()` | `NotificationRowBinderImpl.inflateViews(entry, …)` + `NotificationEntry.rowExists()` |

`installHeadsUp` binds the resolved method object, not a name
(`NotifHooks.kt:170` — `private fun installHeadsUp(cls: Class<*>, core: ExpandEngine) {`), so AOSP 17's
`NotificationEntry.setHeadsUp` gives `notif headsup hook bound=1`. The shade observer binds
`setSystemExpanded` when present, otherwise `setUserExpanded(boolean, boolean)`, and ignores the
adapter's own writes through `EngineWriteScope` (`NotifHooks.kt:328`; `SystemUiAdapter.kt:80`).
The A17 update path has no row callback; `NotificationRowBinderImpl.inflateViews` is hooked and
`rowExists()` distinguishes a rebind from first inflation (`NotifHooks.kt:296`).

Two A16/17-only facts keep the HUD/group path honest without changing OOS 16:

- If the arrow click is a no-op (`mEnableNonGroupedNotificationExpand` false), the adapter verifies
  `mExpandedWhenPinned` and falls back to the pinned-state + `calculateVisibleType`/height path
  (`SystemUiAdapter.kt:718`, `:1552`). `hud expand pinned ... primitive=layout` is the log.
- A raw app group id without `g:`/`c:` is marked in the snapshot when the pipeline/live summary
  proves grouping; a second same-group row before the summary renders is enough for the freshness
  rule (`rememberGroupPeer`, `SystemUiAdapter.kt:527`). `addChildNotification` registers the summary
  before the first shade render (`:1184`).

Self-test capability gaps are now `SKIP capability missing: <name>`; they are not counted as engine
failures (`SelfTestVerdict.kt`).

Family is a diagnostic label, never a gate (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/Capabilities.kt:553-577`):
Oplus when a `com.oplus.*` container/touch-helper/heads-up class exists; HyperOS when the group
summary is field-only or `showNotification` is absent with `onEntryAdded` present; vivo when only
`isExpanded$1()` exists; AOSP otherwise. The class comment is explicit:
`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/Capabilities.kt:104-106` —
`Nothing here reads a brand string, a model name or an OEM prop`.

## 4. SafeHooks and the install gate

Every SystemUI hook install and every hook body goes through `SafeHooks`:

- Body guard: `app/src/main/java/io/github/kvmy666/autoexpand/hook/SafeHooks.kt:95` — `inline fun run(`.
  A body exception is caught, counted and logged once per name + phase + exception class
  (`:105-110` — `recordFailure(name, phase, t)` / `hook $name $phase failed: $t`). The body
  never throws back into SystemUI.
- Install guard: `app/src/main/java/io/github/kvmy666/autoexpand/hook/SafeHooks.kt:113` — `fun install(name: String, block: () -> Unit): Boolean`.
  Hook helpers (`hookMethod`, `hookAllMethods`, `findAndHookMethod`) return `null`/`0` on failure and
  record the failure; a failed install never crashes the process.
- Dedup: `logOnce` keeps one line per protocol key (`app/src/main/java/io/github/kvmy666/autoexpand/hook/SafeHooks.kt:44-48`).
- Gate: every notification hook body passes `enabled = { EngineGate.ready }`; before the flag is set,
  the body is skipped once with `hook <name> <phase> skipped (engine not ready)`
  (`app/src/main/java/io/github/kvmy666/autoexpand/hook/SafeHooks.kt:50-54`).
  `EngineGate` starts false (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/EngineGate.kt:12` —
  `@Volatile var ready = false`).
- Install order is gate order: aux hooks and row hooks are installed between `ready=false` and
  `ready=true` (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:45`, `:67-68`, `:74`).
  A mid-install failure leaves `ready=false`: the engine is inert and stock behaviour stays.

## 5. No-`<clinit>` rule

Install-time capability resolution may only load classes without initializing them and inspect
presence. It must not read a static field or create an instance: on OxygenOS, `GroupEntry`'s class
initializer calls SystemUI's dependency graph, which does not exist during `handleLoadPackage`; a
premature read poisons the class and a later `ShadeListBuilder` touch dies with
`NoClassDefFoundError` (R4 addendum 2).

`DeferredRootEntry` is the enforcement:

- `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/Capabilities.kt:78` —
  `no static access, no class initialization.`
- `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/Capabilities.kt:82-95` walks
  `declaredFields`, matches `Modifier.isStatic(...)` + `ROOT_ENTRY`, or the unique static field
  assignable to the class; nothing is read.
- State starts `DEFERRED` (`:96` — `return DeferredRootEntry(f, RootEntryState.DEFERRED)`), and the
  only read is gated by `runtimeReady` and cached
  (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:350` —
  `val rootEntry = if (runtimeReady) caps.rootEntry.resolve() else null`).
- `runtimeReady` flips only after `Application.onCreate` captured the process context
  (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:130-135`, `:188`).
- A failed read becomes `UNAVAILABLE` with one log and returns null; it never throws and never
  retries (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/Capabilities.kt:70-73` —
  `state = RootEntryState.UNAVAILABLE`).
- Class loads use `classLoader.loadClass(name)` (no initialization)
  (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/HookTargetResolver.kt:81-86`).

## 6. Surface sessions (shade and keyguard)

The session is the unit of "open a group once", and it is started by a stack signal, not by a row
callback. On a plain shade re-open no `onAttachedToWindow` / `setSystemExpanded` row callback fires;
SystemUI does call `NotificationStackScrollLayout.setIsExpanded(true)`.

| boundary | live call | CoreEvent | effect |
|---|---|---|---|
| shade open | `NotificationStackScrollLayout.setIsExpanded(true)` | `SessionStart("shade-open")` | core iterates `world.summaries()` and opens each eligible summary once |
| shade close | `GroupExpansionManagerImpl.collapseGroups()` | `SessionEnd("collapseGroups")` | `state.endSession()`, no writes; SystemUI has already closed the groups |
| keyguard on/off | per-row `setOnKeyguard` | `RowKeyguard(on)` | `noteKeyguard` ends the session on ON, starts one on OFF; no writes |

Code: `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1109-1134` —
`runs when the shade closes and already closes` / `CoreEvent.SessionEnd("collapseGroups")`;
`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1136-1168` —
`runs when the shade stack opens` /
`CoreEvent.SessionStart("shade-open")`.

State: `sessionOpen` starts true; `startSession` clears `openedThisSession`; `endSession` closes it
(`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/RowState.kt:51-60`, `:134-152`).
`beginSession` is idempotent, so the proactive signal and the lazy row trigger cannot both start a
second session (`:143-147`). `noteKeyguard` only reacts to a real transition (`:170-175`).

Core: `summaryFlow` starts a session on the first summary trigger after a close and emits one GROUP
set of writes; `onSessionStart` does the same proactively for every attached summary.

`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:278-286` —
`The shade closed (collapseGroups) or the keyguard ended the previous session.` /
`val sessionStarted = if (!state.isSessionOpen()) {`;
`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:314-323` —
`Within one surface session the GROUP setter fires at most once per summary.`;
`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:345-388` —
`onSessionStart` iterates `world.summaries()` and emits `groupOpenWrites` for each eligible closed
summary.

**Correction.** Groups reopen on every shade session. The PM brief line "open only on new content"
was an error: `collapseGroups()` runs on every shade close, shuts every group and sets no pending
flag, so a new-content-only rule left the next open closed. New content now only decides what an
already-open group does (`already-expanded-new`: clear pending and, with children ON, expand the new
child). It does not decide whether a closed group opens.

`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:292-311` —
`val pending = state.hasPendingNewContent(s.key)` / `group already open key=${s.key} no-new-content` /
`group already open key=${s.key} new-content`.

A real user collapse still wins until new content arrives
(`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:290` —
`if (state.isGroupCollapsedByUser(s.key)) return skip("usercollapsed", source, s.key)`), and the
keyguard never opens a group (`:276` — `if (s.onKeyguard) return skip("grouponkeyguard", source, s.key)`).

## 7. Diagnostics

`DiagProbe` is a `SafeHooks`-installed ordered broadcast receiver. It answers
`io.github.kvmy666.autoexpand.action.DIAG_DUMP`, requires the module's signature permission, and
returns the dump through `setResultData`; SystemUI writes no file.

`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/diag/DiagProbe.kt:98` — `fun install(context: Context) {`;
`:107` — `setResultData(text)`; `:112-118` — `app.registerReceiver(` with `DIAG_PERMISSION` and
`Context.RECEIVER_EXPORTED`.

`DiagSnapshot` has seven sections (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/diag/DiagModel.kt:101-165`):
`build` (app, Android, display, SystemUI version, pid), `runtime` (family, familyVia, engineReady,
runtimeReady, engineInstalled, logEnabled, rootEntry), `caps` (required/status/resolved/tried/fallback),
`hooks` (bound/failures/first/last/exception), `counters` (surface/property/applied/skipped/failed/reasons),
`decisions` (seq/time/label/decision/reason/pkg#hash), then `end`.

- `DiagCounterStore` counts applied/skipped/failed per surface+property with a bounded reason map
  (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/diag/DiagCounters.kt:39-86`); the adapter
  records every executed write (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:512-521`).
- `DecisionRing` keeps the last 60 answers (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/diag/DiagCounters.kt:88-118`);
  keys are reduced to package + hash (`:102-103`).
- The hook layer records one decision per engine answer; `isExpanded(boolean)` only records the rare
  `READ_REWRITTEN` to keep the hot path cheap (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:404-414`).
- `HotPathLog` keeps the first line per label+key+state and reports repeats as `repeats=<n>` on the
  next state-change line (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/HotPathLog.kt:21-43`).
  The five hot labels plus the LS gate use it
  (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:394-431`).

## 8. Self-test

The on-device self-test and replay fixtures are documented in [TESTING.md](TESTING.md). It takes a
diag dump before the scenario and after the post, slices the module log to the scenario window, and
judges the delta; a capability failure names the missing piece and the names tried.

`HUD_UPDATE` has one rule of its own: a live same-key update reaches the engine while the banner is
still pinned, so the engine may answer `SKIP reason=headsup` and write nothing again. PASS requires
pinned-expand evidence (an applied arrow/fallback, a `hud-pinned-0ms`/`already-pinned` decision, or
the `hud expand pinned` log line) and no applied `HUD.expandedWhenPinned` collapse write after the
update. The applied counter survives decision-ring eviction; the
`COLLAPSE`/`UNPINNED`/`CANCELLED` ring check remains for a no-write HUD end. A new write after the
update is not required.

`app/src/main/java/io/github/kvmy666/autoexpand/selftest/SelfTestVerdict.kt:131-197` — `judgeHudUpdate`
(`:140-142` comment; `:154-160` `pinnedEvidence`; `:163` `collapseWrites`; `:164-167` `collapseAfter`;
`:174-180` collapse-write FAIL; `:186` PASS text).
