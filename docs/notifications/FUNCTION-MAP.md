# Function map — installed hooks → core → writes

Code: `54cbfc8` on `merge/rc1`. Every location below is a repo-relative path verified at that
commit. "observe-only" means the hook sends an event or sets local state but executes no
`CoreWrite`.

## 1. Install / prefs plumbing

| hook | phase | core event | engine function | writes | code |
|---|---|---|---|---|---|
| `MainHook.Application.onCreate` | after | `Prefs` (via `NotifHooks.onPrefsReady`) | `handle(Prefs)` | none | `app/src/main/java/io/github/kvmy666/autoexpand/MainHook.kt:84`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:83-98`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:67-77` |
| `NotifHooks.install` (not a SystemUI hook) | install | `Install(engineCount=1)` | `handle(Install)` | none | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:41-76`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:91-96` |

## 2. Row hooks (NotifHooks)

| hook | phase | core event | engine function | writes → surface.property | code |
|---|---|---|---|---|---|
| `ExpandableNotificationRow.setPinnedStatus(PinnedStatus)` | before, value not pinned | `Pinned(key,false)` | `onPinned` → `onPinnedFalse` | `HUD.expandedWhenPinned=false` only when our pin expansion is still set; else none | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:134-145`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:658-662`, `:701-723` |
| same | after, value pinned | `Pinned(key,true)` | `onPinnedTrue` | `HUD.arrowExpand=true` (0 ms) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:147-158`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:664-699` |
| `ExpandableNotificationRow.setHeadsUp(boolean)` | before, only `false` and only when `setPinnedStatus` bound 0 | `Pinned(key,false)` | `onPinnedFalse` | `HUD.expandedWhenPinned=false` (fallback unpin) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:171-187` |
| same | after, `true` | `HeadsUp(key,true)` | `onHeadsUp` | `HUD.arrowExpand=true` only when pinned and the pin hook is absent | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:189-198`, `:200-207`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:611-651` |
| same | after, `false` | `HeadsUp(key,false)` → `HudEnd` | `onHudEnd` | `HUD.expandedWhenPinned=false` when our pin expansion is still set; else none | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:189-198`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:611-615`, `:725-749` |
| `ExpandableNotificationRow.onNotificationUpdated` | after | `Update(key)` | `onUpdate` → `coldTrigger` (`summaryFlow` / `childFlow` / `singleFlow`) | `SHADE.isSystemExpanded=true`, `GROUP.groupExpanded=true`, `SHADE.reselectLayout=true` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:214-238`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:118-128`, `:157-186` |
| `ExpandableNotificationRow.onAttachedToWindow` | after | `Attach(key)` | `onAttach` → `coldTrigger` | same as above | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:214-238`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:130-140` |
| `ExpandableNotificationRow.setOnKeyguard(boolean)` | after | `RowKeyguard(key,on)` | `noteKeyguard` only | none (session state) — observe-only | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:214-238`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:48-56` |
| `ExpandableNotificationRow.setSystemExpanded(boolean)` | before, `false`, non-summary | `ShadeSystemExpanded(key,false)` | `onShadeSystemExpanded` | `SHADE.isSystemExpanded=true` as the argument rewrite; child `SHADE.userExpansion=false` through `childFlow` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:242-264`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:224-269`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:469-484` |
| same | after, `false`, summary only | `ShadeSystemExpanded(key,false)` | `summaryFlow` | `GROUP.groupExpanded=true` + child expansion (children ON) + `SHADE.reselectLayout` per child | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:266-279`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:273-338`, `:394-453` |
| `ExpandableNotificationRow.isExpanded(boolean)` | before, `false`, keyguard only | `SystemIsExpanded(key,false)` | `onSystemIsExpanded` | `LS.allowOnKeyguard=true` (argument only; no row-state write) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:285-318`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:778-827` |
| `ExpandableNotificationRow.resetUserExpansion()` | after | `ResetUserExpansion(key)` | `onResetUserExpansion` | none — observe-only | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:347-363`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:831-844` |

The three E1 names `applyCollapsed`, `applyExpanded`, `applyGroupExpanded` are deleted
(`grep -rn 'applyCollapsed\|applyExpanded\|applyGroupExpanded' app/src/main` = 0 at `54cbfc8`).
Their final replacements are `childFlow` (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:455`),
`singleFlow` (`:190`) and `summaryFlow` (`:273`).

The old `isChildInGroup` HUD-arrow gate is also gone. The core emits the arrow only from the pinned
path, which excludes summaries but allows a group child
(`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:670` —
`if (s.isSummaryRow()) return skip("summary", "core.Pinned", key)`); on the live build a child's
arrow takes the row's pinned branch and toggles `mExpandedWhenPinned`, not the group setter
(R4 live `ExpandableNotificationRow` `:267`, `:293-295`).

## 3. Aux hooks (SystemUiAdapter)

| hook | phase | core event | engine function | writes → surface.property | code |
|---|---|---|---|---|---|
| `StatusBarNotificationPresenter.onExpandClicked(NotificationEntry, boolean)` | before | none | none | none; drops the call only inside `HudWriteScope` — observe/drop | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:934-960` |
| `HeadsUpManagerImpl.showNotification(NotificationEntry, boolean)` | before | `HudOffer(key)` | `onHudOffer` | `HUD.replaceEntry` on REPLACE; VETO drops the entry (no write); ALLOW/no-op writes nothing | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:962-981`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:517-608` |
| `HeadsUpManagerImpl.onEntryAdded(HeadsUpEntry, PinnedStatus)` | before; installed only when `showNotification` bound 0 | `HudOffer(key)` | `onHudOffer` | same as above; REPLACE calls `createHeadsUpEntry` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:983-1007`, `:1013-1049` |
| `ExpandableNotificationRow$1.onClick(View)` (`mExpandClickListener` type) | before/after | none | none | none; marks user-arrow intent for the group-memory hook — observe-only | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1051-1080`; marker `:37-66` |
| `GroupExpansionManagerImpl.setGroupExpanded(NotificationEntry, boolean)` | before, only under `ArrowIntent` | `UserGroupToggle(key,expanded)` | `onUserGroupToggle` → `rememberGroup` | `STATE.groupCollapsedByUser` (adapter logs only) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1086-1104`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:913-953` |
| `GroupExpansionManagerImpl.collapseGroups()` | after | `SessionEnd("collapseGroups")` | `endSession` | none — observe-only | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1113-1134`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:57-65` |
| `NotificationStackScrollLayout.setIsExpanded(boolean)` | after, `true` only | `SessionStart("shade-open")` | `onSessionStart` | `GROUP.groupExpanded=true` + child expansion + `SHADE.reselectLayout` per eligible summary | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1141-1168`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:345-388` |
| `HeadsUpManagerImpl.removeNotification(String, boolean, String)` | before | `Cancel(key)` | `onCancel` | none (HUD lifecycle removed) — observe-only | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1170-1192`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:955-964` |
| `NotificationContentView.calculateVisibleType()` | after; fallback only (`!arrowCapable`) | none | none | none as a `CoreWrite`; sets `param.result=1` for the current `fallbackKey` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1194-1218` |
| `ExpandableNotificationRow.getIntrinsicHeight()` | after; fallback only | none | none | none as a `CoreWrite`; sets `param.result` to the expanded child height for `fallbackKey` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1223-1244` |
| `ExpandableNotificationRow.getPinnedHeadsUpHeight()` | after; fallback only | none | none | same height override | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:1245-1249` |

Aux install order: `installPresenterSuppression`, `installEntryHooks`, `installGroupIntent`,
`installGroupSessionReset`, `installShadeOpenSession`, `installCancel`, then the layout fallback
only when `!caps.arrowCapable` (`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:920-928`).

## 4. Separate features

| hook | phase | core event | engine function | writes | code |
|---|---|---|---|---|---|
| `OplusHeadsUpTouchHelper.onInterceptTouchEvent(MotionEvent)` | after | none | none | none; tracks a downward swipe and the touching row — observe-only | `app/src/main/java/io/github/kvmy666/autoexpand/hook/HudSwipeToggle.kt:47-98` |
| `StatusBarNotificationActivityStarter.onNotificationClicked` | before | none (blocks the launch) then `Swipe(row)` via `NotifHooks.onSwipe` | `onSwipe` | `HUD.arrowToggle=true` for a pinned single; `GROUP.groupExpanded` + child/reselect for a summary | `app/src/main/java/io/github/kvmy666/autoexpand/hook/HudSwipeToggle.kt:112-138`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:102-115`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/core/ExpandEngine.kt:846-900` |
| `StatusBarNotificationActivityStarter.startNotificationIntent` | before | same | `onSwipe` | same | `app/src/main/java/io/github/kvmy666/autoexpand/hook/HudSwipeToggle.kt:139-142` |
| `StatusBarNotificationActivityStarter.startNotificationIntentPublic` | before | same | `onSwipe` | same | `app/src/main/java/io/github/kvmy666/autoexpand/hook/HudSwipeToggle.kt:143-147` |
| `MessagingTextMessage.setMaxDisplayedLines(int)` | before | none | none | none as a `CoreWrite`; clamps the argument to `headsup_max_lines` when the feature gate is on | `app/src/main/java/io/github/kvmy666/autoexpand/hook/MaxLinesClamp.kt:33-54` |

Swipe is present: the touch helper records direction, the activity-starter hooks block the launch
and call `onSwipe(row)` once (`app/src/main/java/io/github/kvmy666/autoexpand/hook/HudSwipeToggle.kt:121-130`).
Summary swipe is a toggle; a pinned single is `arrowToggle`, not an expand.

## 5. Writes and adapter primitives

| surface.property | value | adapter primitive | code |
|---|---|---|---|
| `HUD.arrowExpand` | `true` | row arrow click inside `HudWriteScope`; fallbacks: view-id arrow, direct field+listener+`notifyHeightChanged`, height hooks | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:448-452`, `:606-648` |
| `HUD.arrowToggle` | `true` | row arrow click outside the scope (user swipe) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:566-601` |
| `HUD.expandedWhenPinned` | `false` | `mExpandedWhenPinned` field clear | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:458-460`, `:752-770` |
| `HUD.replaceEntry` | fresh key | entry-hook delegation; `showNotification` `args[0]`, or `createHeadsUpEntry` in the `onEntryAdded` fallback | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:461-466`, `:1026-1046` |
| `SHADE.isSystemExpanded` | `true` | observed-call argument rewrite, else `setSystemExpanded(row,true)` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:469-479` |
| `SHADE.userExpansion` | `false` | `setUserExpanded(row,false,false)` (2-arg, else 1-arg) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:480-484`, `:833-860` |
| `SHADE.reselectLayout` | `true` | `selectLayout(false,true)` on `mPrivateLayout` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:485-489`, `:798-831` |
| `GROUP.groupExpanded` | `true`/`false` | `setGroupExpanded` on the row's `mGroupExpansionManager`, actual-state read-back, native `onExpansionChanged(true, was)`; fallback `setUserExpanded` | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:492-493`, `:862-916` |
| `LS.allowOnKeyguard` | `true` | `isExpanded(boolean)` argument only (the hook writes `param.args[0]`, the adapter branch is a marker) | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:497-502`; `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/NotifHooks.kt:303-310` |
| `STATE.groupCollapsedByUser` | `true`/`false` | log-only; no SystemUI member | `app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:503-506` |

Every executed write is counted by surface+property+outcome
(`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/systemui/SystemUiAdapter.kt:512-521`;
`app/src/main/java/io/github/kvmy666/autoexpand/hook/notif/diag/DiagCounters.kt:39-86`).
