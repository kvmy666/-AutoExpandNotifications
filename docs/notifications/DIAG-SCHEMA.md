# Diagnostic dump schema — `ae-diag/2`

The SystemUI process answers an ordered broadcast (`io.github.kvmy666.autoexpand.action.DIAG_DUMP`)
with a line-oriented text dump. The receiver is registered dynamically through `SafeHooks`, requires
the signature permission `io.github.kvmy666.autoexpand.permission.DIAG`, and writes no file: the app
stores the result under its own `files/diag/` directory.

A dump describes **what the running process believes**, never what a previous build believed. Every
run is a live read: adapter, capabilities, hook counters, write counters, the decision ring and the
bounded module log.

`ae-diag/2` adds `section log`. The reader accepts both `/1` (no log section) and `/2`, so an old
`last-dump.txt` still parses.

## Envelope

```
schema=ae-diag/2
generated=<epoch ms>
truncated=0|1
section <name>
...
end
```

- Values are single tokens: whitespace becomes `_`, and a value is capped at 300 characters.
- Unknown sections/lines are ignored by readers, so a newer module can add fields without a
  schema bump.
- `truncated=1` means the dump was trimmed to stay under the 200,000-character ordered-broadcast
  cap (decisions first, then hooks/counters).

## `section build`

| key | meaning |
|---|---|
| `app` / `appCode` | module versionName / versionCode |
| `android` / `sdk` | `Build.VERSION.RELEASE` / `SDK_INT` |
| `display` | `Build.DISPLAY` |
| `systemui` | SystemUI package versionName |
| `pid` | SystemUI process id |
| `startedAt` | process start, epoch ms (0 when unavailable) |

## `section runtime`

| key | meaning |
|---|---|
| `family` / `familyVia` | diagnostic family label and the class that produced it |
| `engineReady` | `EngineGate.ready` (all hooks installed, bodies may run) |
| `runtimeReady` | `Application.onCreate` context captured (lazy `ROOT_ENTRY` may be read) |
| `engineInstalled` | adapter has an attached engine |
| `logEnabled` | verbose module logging |
| `rootEntry` | `MISSING` / `DEFERRED` / `PRESENT` / `UNAVAILABLE` |

## `section caps`

One line per capability:

```
cap name=<piece> required=0|1 status=OK|MISSING resolved=<Class.member> tried=<a,b> fallback=<alt>
```

- `resolved` is the concrete member that supplied the piece (empty when missing).
- `tried` is the exact name list the resolver attempted.
- `fallback` names an alternate path that succeeded (for example `isGroupExpanded$1`,
  `GroupEntry.mSummary`, `shape-match`, `oplus-override`). A declared fallback is healthy.
- Required pieces: `row`, `expansionRead`, `expansionWrite`. A missing required piece stops the
  engine and is a HIGH diagnosis.

## `section hooks`

One `bound` row per hook target plus one row per failure key
(`name|phase|exception`):

```
hook name=<name> phase=bound|install|before|after bound=<n> failures=<n> first=<ms> last=<ms> exception=<class>
```

- `bound` is coverage (number of methods hooked), never a failure.
- `failures` counts every occurrence; `first`/`last` are elapsed-realtime ms.
- Retries and a second binding of the same name are not failures.

## `section counters`

One line per `surface.property` write the adapter executed:

```
counter surface=HUD|SHADE|GROUP|LS|STATE property=<property> applied=<n> skipped=<n> failed=<n> reasons=<reason=count,...>
```

Stable skip reasons include `no-row`, `no-snapshot`, `not-pinned`, `already-expanded`,
`arrow-unavailable`, `setter-missing`, `selectLayout-missing`, `no-content`, `no-state-change`,
`keyguard/dozing`, `value-false`, `ignored`. Failure reasons are exception class names.
`HUD.arrowFallback` is applied when the height/visible-type fallback carried the expansion after
the arrow was unavailable.

## `section decisions`

The bounded (60-row) engine decision ring, oldest first:

```
decision seq=<n> at=<elapsed ms> label=<event> decision=<CoreDecision> reason=<reason> pkg=<pkg> hash=<8 hex>
```

- `label` is the call site (`pinned(true)`, `headsup(true)`, `onNotificationUpdated`, `swipe`, …).
- `pkg` + `hash` is the only key form. The app computes the same hash from the exact SBN key it
  posted, so a self-test can attribute a decision without storing the tag or notification id.
- SHA-256, first 8 lowercase hex characters.

## `section log` (`ae-diag/2`)

The first 50 `NotifLog.i`/`NotifLog.e` lines of the process (install/caps/hook phase) plus the
newest 150, so recurring lines such as `shade open session …` cannot evict the install lines; caught
SafeHooks failures follow the same rule. Oldest first:

```
log at=<elapsed ms> level=I|E msg=<text>
```

- The ring lives in SystemUI; it is the required module log, so `module-log.txt` no longer needs
  root `logcat`.
- `msg` is a single token (300-character cap). It may contain raw SBN keys in the in-process ring;
  the app report pipeline runs `Redact` over the whole dump and every report section.
- `NotifLog.d` does not write to the ring and remains a no-op when verbose logging is off.
- When the dump is too large, decisions are trimmed first, then the log ring, then hooks/counters.

## Redaction

- Engine keys never appear raw: `package#hash`.
- The dump has no notification title/text and no user identifiers.
- The report pipeline runs every section through `Redact` again (phone, e-mail, serial/IMEI, SSID,
  account/text fields, bot-token shape).

## Reader tolerance

`DiagParser` requires the `schema=` line and a terminating `end`. It accepts `ae-diag/1` and
`ae-diag/2`; a `/1` dump yields an empty `logs` list. Missing optional fields default to 0/empty,
unknown lines are skipped, and a mismatched schema is reported as `schema-mismatch:<value>` rather
than guessed.
