#!/usr/bin/env python3
"""Scenario checker for the AutoExpand device scenario kit (lane R2, item C).

Usage:
    python3 -I tools/notif-scenarios/check.py <scenario-id> <capture-dir>
    python3 -I tools/notif-scenarios/check.py --list
    python3 -I tools/notif-scenarios/check.py --print-plan <scenario-id>

The checker reads ``<capture-dir>/log.txt`` (``logcat -v threadtime``), evaluates
scenario-specific assertions and prints a PASS/FAIL table.  Exit codes:

    0   every assertion passed
    1   at least one assertion failed
    2   scenario is MANUAL (manual steps printed, nothing was run)

Only the Python standard library is used, and the file is safe under ``-I``.
Fixtures and regexes use package names, notification ids and timestamps only --
never message text or real user keys.
"""

from __future__ import annotations

import os
import re
import sys
from dataclasses import dataclass
from typing import Iterable, Optional

# --------------------------------------------------------------------------- #
# Data model
# --------------------------------------------------------------------------- #


@dataclass(frozen=True)
class Step:
    action: str
    args: tuple = ()


def K(name: str, delay_ms: int = 0) -> Step:
    return Step("kind", (name, delay_ms))


def W(seconds: float) -> Step:
    return Step("sleep", (seconds,))


def SP(tag: str, title: str) -> Step:
    return Step("shell_post", (tag, title))


def SC(command: str) -> Step:
    return Step("shell_cmd", (command,))


def CANCEL() -> Step:
    return Step("cancel", ())


def NOTHING() -> Step:
    return Step("none", ())


@dataclass
class Scenario:
    id: str
    mode: str                 # "runnable" | "manual"
    steps: list               # Step objects
    profile: str              # key into PROFILES
    covers: str               # owner bug / spec covered
    bugs: tuple = ()          # explicit bug checks: "bug1" ... "bug4"
    manual: str = ""
    notes: str = ""
    capture_after: Optional[int] = None

    def resolved_capture_after(self) -> int:
        if self.capture_after is not None:
            return self.capture_after
        posts = [i for i, s in enumerate(self.steps)
                 if s.action in ("kind", "shell_post")]
        return posts[-1] if posts else 0

    def first_post_label(self) -> str:
        for s in self.steps:
            if s.action == "kind":
                return "kind " + s.args[0]
            if s.action == "shell_post":
                return "shell_post " + s.args[0]
        return "none"


@dataclass
class Assertion:
    name: str
    ok: bool
    line: Optional[int] = None
    detail: str = ""


@dataclass
class Post:
    line: int
    kind: str
    key: str


@dataclass
class Hit:
    line: int
    text: str
    match: re.Match


POST_RE = re.compile(r"AETest post kind=(?P<kind>\S+) key=(?P<key>\S+) t=(?P<t>\d+)")
CANCEL_RE = re.compile(r"AETest cancel kind=(?P<kind>\S+) key=(?P<key>\S+) t=(?P<t>\d+)")


class Ctx:
    """Parsed log plus small query helpers (line numbers are 1-based)."""

    def __init__(self, lines: Iterable[str]):
        self.lines = [(i, text.rstrip("\n")) for i, text in enumerate(lines, 1)]
        self.posts: list[Post] = []
        self.cancels: list[Post] = []
        for ln, text in self.lines:
            m = POST_RE.search(text)
            if m:
                self.posts.append(Post(ln, m.group("kind"), m.group("key")))
            m = CANCEL_RE.search(text)
            if m:
                self.cancels.append(Post(ln, m.group("kind"), m.group("key")))

    def find(self, pattern: str, after: int = 0,
             before: Optional[int] = None) -> Optional[Hit]:
        rx = re.compile(pattern)
        for ln, text in self.lines:
            if ln <= after:
                continue
            if before is not None and ln >= before:
                break
            m = rx.search(text)
            if m:
                return Hit(ln, text, m)
        return None

    def find_all(self, pattern: str, after: int = 0,
                 before: Optional[int] = None) -> list:
        rx = re.compile(pattern)
        out = []
        for ln, text in self.lines:
            if ln <= after:
                continue
            if before is not None and ln >= before:
                break
            m = rx.search(text)
            if m:
                out.append(Hit(ln, text, m))
        return out

    def post_keys(self) -> list:
        seen, out = set(), []
        for p in self.posts:
            if p.key not in seen:
                seen.add(p.key)
                out.append(p.key)
        return out

    def hud_key(self) -> Optional[str]:
        """Best-effort HUD subject key, newest traffic first."""
        patterns = [
            r"v2 HUD replace stale key=\S+ fresh=(?P<k>\S+)",
            r"v2 HUD promote entry key=\S+ .*?-> fresh=(?P<k>\S+)",
            r"v2 HUD (?:allow fresh|entry allow fresh) key=(?P<k>\S+)",
            r"T:setHeadsUp\(true\)\s+key=(?P<k>\S+)",
        ]
        for pat in patterns:
            hits = self.find_all(pat)
            if hits:
                return hits[-1].match.group("k")
        return self.posts[-1].key if self.posts else None


# --------------------------------------------------------------------------- #
# Regex helpers
# --------------------------------------------------------------------------- #


def esc(key: str) -> str:
    return re.escape(key)


def kpat(prefix: str, key: str, suffix: str = r"(?=\s|$)") -> str:
    return prefix + r"key=" + esc(key) + suffix


def tpat(key: str, up: bool) -> str:
    state = "true" if up else "false"
    return r"T:setHeadsUp\(" + state + r"\)\s+key=" + esc(key) + r"(?=\s|$)"


def auto_pat(key: str) -> str:
    return kpat(r"v2 HUD auto-collapse ", key)


def user_collapsed_pat(key: str) -> str:
    return r"skip=UserCollapsed.*?key=" + esc(key) + r"(?=\s|$)"


def collapse_child_pat(key: str) -> str:
    return kpat(r"v2 \S+ COLLAPSE_CHILD ", key)


def hud_gate_pat(key: str) -> str:
    k = esc(key)
    end = r"(?=\s|$)"
    return (
        r"(?:v2 HUD (?:allow fresh|entry allow fresh) key=" + k + end +
        r"|v2 HUD replace stale key=\S+ fresh=" + k + end +
        r"|v2 HUD promote entry key=\S+ .*?-> fresh=" + k + end + r")"
    )


def hud_pin_pat(key: str) -> str:
    return kpat(r"v2 HUD (?:pin seen|expand pinned) ", key)


def hud_arrow_legacy_pat(key: str) -> str:
    return kpat(r"v2 HUD arrow EXPAND ", key)


def hud_entry_pat(key: str) -> str:
    """Any evidence that the HUD path handled this key at all."""
    return (r"(?:" + hud_gate_pat(key) + r"|" + tpat(key, True) + r"|" +
            hud_pin_pat(key) + r")")


def expansion_pat(key: str) -> str:
    k = esc(key)
    end = r"(?=\s|$)"
    return (
        r"(?:v2 setSystemExpanded rewritten key=" + k + end +
        r"|v2 \S+ EXPAND key=" + k + end +
        r"|v2 arrow GROUP key=" + k + end +
        r"|v2 \S+ EXPAND_GROUP key=" + k + end +
        r"|v2 HUD (?:auto-expand|arrow EXPAND|expand pinned) key=" + k + end + r")"
    )


def req(ctx: Ctx, name: str, pattern: str, after: int = 0,
        before: Optional[int] = None) -> Assertion:
    hit = ctx.find(pattern, after, before)
    if hit:
        return Assertion(name, True, hit.line)
    return Assertion(name, False, None, "MISSING")


def forb(ctx: Ctx, name: str, pattern: str, after: int = 0,
         before: Optional[int] = None) -> Assertion:
    hit = ctx.find(pattern, after, before)
    if hit:
        return Assertion(name, False, hit.line, "found: " + hit.text.strip()[:110])
    return Assertion(name, True)


def require_kind_post(ctx: Ctx, scen: Scenario) -> list:
    if not any(s.action == "kind" for s in scen.steps):
        return []
    return [req(ctx, "post: AETest post line", POST_RE.pattern)]


# --------------------------------------------------------------------------- #
# Explicit bug checks
# --------------------------------------------------------------------------- #


def bug1(ctx: Ctx) -> list:
    """HUD exit must not write user-collapse state via the 250 ms collapse."""
    out = []
    key = ctx.hud_key()
    if not key:
        return [Assertion("bug1: identify HUD key", False, None, "MISSING")]

    auto = ctx.find_all(auto_pat(key))
    user = ctx.find_all(user_collapsed_pat(key))
    bad = None
    for a in auto:
        later = [u for u in user if u.line > a.line]
        if later:
            bad = later[0]
            break
    out.append(Assertion(
        "bug1: auto-collapse not followed by skip=UserCollapsed",
        bad is None,
        bad.line if bad else None,
        "" if bad is None else "UserCollapsed after auto-collapse",
    ))

    tt = ctx.find(tpat(key, True))
    tf = ctx.find(tpat(key, False), after=tt.line if tt else 0)
    if tt and tf:
        inside = [a for a in auto if tt.line < a.line < tf.line]
        out.append(Assertion(
            "bug1: no auto-collapse inside the HUD window",
            not inside,
            inside[0].line if inside else None,
            "" if not inside else "auto-collapse between setHeadsUp(true/false)",
        ))
        late = ctx.find(collapse_child_pat(key), after=tf.line)
        out.append(Assertion(
            "bug1: no COLLAPSE_CHILD for HUD key after setHeadsUp(false)",
            late is None,
            late.line if late else None,
            "" if late is None else "late COLLAPSE_CHILD",
        ))
    else:
        out.append(Assertion(
            "bug1: HUD window (setHeadsUp true/false) present", False, None, "MISSING"
        ))
        out.append(Assertion(
            "bug1: no COLLAPSE_CHILD for HUD key after setHeadsUp(false)",
            False, None, "MISSING",
        ))
    return out


def bug2(ctx: Ctx) -> list:
    """A new arrival must not expand older posted rows."""
    out = []
    if len(ctx.posts) < 2:
        return [Assertion("bug2: at least two AETest posts", False, None, "MISSING")]

    newest = ctx.posts[-1]
    old_keys = []
    for p in ctx.posts[:-1]:
        if p.key != newest.key and p.key not in old_keys:
            old_keys.append(p.key)

    out.append(Assertion("bug2: at least two distinct posted keys", bool(old_keys),
                         None, "" if old_keys else "all posts used one key"))

    for key in old_keys:
        out.append(forb(
            ctx,
            "bug2: no arrow EXPAND for older posted key",
            kpat(r"v2 arrow EXPAND ", key),
            after=newest.line,
        ))
        out.append(forb(
            ctx,
            "bug2: no setSystemExpanded rewritten for older posted key",
            kpat(r"v2 setSystemExpanded rewritten ", key),
            after=newest.line,
        ))

    evidence = []
    for key in ctx.post_keys():
        hit = ctx.find(expansion_pat(key), after=newest.line)
        if hit:
            evidence.append((key, hit))
    extra = [(k, h) for k, h in evidence if k != newest.key]
    newest_seen = any(k == newest.key for k, _ in evidence)
    out.append(Assertion(
        "bug2: newest key is the only expanded posted key",
        newest_seen and not extra,
        extra[0][1].line if extra else None,
        "" if (newest_seen and not extra)
        else ("newest key not expanded" if not newest_seen else "older key expanded"),
    ))
    return out


def bug3(ctx: Ctx) -> list:
    """The HUD must not self-collapse before setHeadsUp(false)."""
    out = []
    key = ctx.hud_key()
    if not key:
        return [Assertion("bug3: identify HUD key", False, None, "MISSING")]
    tt = ctx.find(tpat(key, True))
    tf = ctx.find(tpat(key, False), after=tt.line if tt else 0)
    out.append(Assertion("bug3: T:setHeadsUp(true) present", tt is not None,
                         tt.line if tt else None,
                         "" if tt else "MISSING"))
    out.append(Assertion("bug3: T:setHeadsUp(false) present", tf is not None,
                         tf.line if tf else None,
                         "" if tf else "MISSING"))
    auto = ctx.find_all(auto_pat(key), before=tf.line if tf else None)
    out.append(Assertion(
        "bug3: no 250 ms auto-collapse before setHeadsUp(false)",
        not auto,
        auto[0].line if auto else None,
        "" if not auto else "legacy auto-collapse in HUD window",
    ))
    return out


def bug4(ctx: Ctx) -> list:
    """Pin-driven 0 ms expansion, not the legacy 60 ms arrow click."""
    out = []
    key = ctx.hud_key()
    if not key:
        return [Assertion("bug4: identify HUD key", False, None, "MISSING")]
    pin = ctx.find(hud_pin_pat(key))
    out.append(Assertion(
        "bug4: HUD pin observed (pin seen / expand pinned)",
        pin is not None,
        pin.line if pin else None,
        "" if pin else "MISSING",
    ))
    legacy = ctx.find(hud_arrow_legacy_pat(key))
    out.append(Assertion(
        "bug4: legacy 60 ms arrow EXPAND absent",
        legacy is None,
        legacy.line if legacy else None,
        "" if legacy is None else "legacy arrow path used",
    ))
    return out


BUGS = {"bug1": bug1, "bug2": bug2, "bug3": bug3, "bug4": bug4}


# --------------------------------------------------------------------------- #
# Profiles: shared expected/forbidden shapes
# --------------------------------------------------------------------------- #


def hud_core(ctx: Ctx, scen: Scenario, pin: bool = True,
             require_false: bool = True) -> list:
    out = require_kind_post(ctx, scen)
    key = ctx.hud_key()
    if not key:
        out.append(Assertion("hud: identify HUD key", False, None, "MISSING"))
        return out
    out.append(Assertion("hud: identify HUD key", True, None, key))
    out.append(req(ctx, "hud: gate allowed/replaced", hud_entry_pat(key)))
    out.append(req(ctx, "hud: T:setHeadsUp(true)", tpat(key, True)))
    if require_false:
        out.append(req(ctx, "hud: T:setHeadsUp(false)", tpat(key, False)))
    out.append(forb(ctx, "hud: legacy TweaksHud absent", r"TweaksHud"))
    if pin:
        out.append(req(ctx, "hud: pin seen/expand pinned", hud_pin_pat(key)))
    return out


def profile_hud_single(ctx: Ctx, scen: Scenario) -> list:
    return hud_core(ctx, scen, pin=True)


def profile_hud_summary(ctx: Ctx, scen: Scenario) -> list:
    return hud_core(ctx, scen, pin=False)


def profile_hud_stale(ctx: Ctx, scen: Scenario) -> list:
    out = hud_core(ctx, scen, pin=True)
    key = ctx.hud_key()
    if key:
        out.append(req(
            ctx,
            "hud: stale offer replaced/promoted",
            r"v2 HUD (?:replace stale|promote entry) .*?fresh=" + esc(key) + r"(?=\s|$)",
        ))
        out.append(forb(ctx, "hud: newest key never vetoed",
                        kpat(r"v2 HUD (?:veto stale|entry veto stale) ", key)))
    return out


def profile_hud_excluded(ctx: Ctx, scen: Scenario) -> list:
    out = require_kind_post(ctx, scen)
    key = ctx.hud_key()
    if not key:
        out.append(Assertion("hud-excluded: identify key", False, None, "MISSING"))
        return out
    out.append(Assertion("hud-excluded: identify key", True, None, key))
    out.append(forb(ctx, "hud-excluded: engine does not expand",
                    kpat(r"v2 HUD (?:auto-expand|arrow EXPAND|expand pinned) ", key)))
    return out


def profile_hud_gap(ctx: Ctx, scen: Scenario) -> list:
    out = require_kind_post(ctx, scen)
    key = ctx.hud_key()
    if not key:
        out.append(Assertion("hud-gap: identify key", False, None, "MISSING"))
        return out
    out.append(Assertion("hud-gap: identify key", True, None, key))
    tt = ctx.find(tpat(key, True))
    tf = ctx.find(tpat(key, False), after=tt.line if tt else 0)
    out.append(Assertion("hud-gap: T:setHeadsUp(true)", tt is not None,
                         tt.line if tt else None, "" if tt else "MISSING"))
    out.append(Assertion("hud-gap: T:setHeadsUp(false)", tf is not None,
                         tf.line if tf else None, "" if tf else "MISSING"))
    anchor = tf.line if tf else 0
    out.append(forb(ctx, "hud-gap: no auto-expand after HUD end",
                    kpat(r"v2 (?:HUD )?(?:auto-expand|arrow EXPAND) ", key),
                    after=anchor))
    out.append(forb(ctx, "hud-gap: no deferred EXPAND_GROUP after HUD end",
                    r"defer EXPAND_GROUP hud", after=anchor))
    if scen.id == "DEV-H15":
        out.append(req(ctx, "hud-gap: cancel trace present", CANCEL_RE.pattern))
    return out


def profile_silent(ctx: Ctx, scen: Scenario) -> list:
    out = require_kind_post(ctx, scen)
    key = ctx.posts[-1].key if ctx.posts else None
    if key:
        out.append(forb(ctx, "silent: no heads-up for LOW channel", tpat(key, True)))
        out.append(req(ctx, "silent: shade row expanded",
                       kpat(r"v2 (?:\S+ )?EXPAND ", key)))
    else:
        out.append(Assertion("silent: identify key", False, None, "MISSING"))
    return out


def _shade_target(scen: Scenario, ctx: Ctx) -> Optional[str]:
    return ctx.posts[-1].key if ctx.posts else None


def profile_shade_single(ctx: Ctx, scen: Scenario) -> list:
    out = require_kind_post(ctx, scen)
    key = _shade_target(scen, ctx)
    if key:
        out.append(req(ctx, "shade: single expanded",
                       r"(?:" + expansion_pat(key) + r"|v2 \S+ already key=" + esc(key) + r"(?=\s|$))"))
        out.append(forb(ctx, "shade: not treated as a group child",
                        kpat(r"v2 \S+ skip=GroupChild ", key)))
    else:
        out.append(req(ctx, "shade: an EXPAND/rewrite line exists",
                       r"v2 (?:\S+ )?EXPAND|v2 setSystemExpanded rewritten"))
    return out


def profile_shade_group_summary(ctx: Ctx, scen: Scenario) -> list:
    out = require_kind_post(ctx, scen)
    key = ctx.posts[-1].key if ctx.posts else None
    if key:
        out.append(req(ctx, "shade: group summary opened",
                       r"(?:v2 arrow GROUP key=" + esc(key) + r"(?=\s|$)"
                       r"|v2 \S+ EXPAND_GROUP key=" + esc(key) + r"(?=\s|$)"
                       r"|v2 \S+ already key=" + esc(key) + r"(?=\s|$))"))
    else:
        out.append(req(ctx, "shade: group opened",
                       r"v2 (?:arrow GROUP|\S+ EXPAND_GROUP)"))
    return out


def profile_shade_child(ctx: Ctx, scen: Scenario) -> list:
    out = require_kind_post(ctx, scen)
    key = ctx.posts[-1].key if ctx.posts else None
    if key:
        out.append(req(ctx, "shade: child kept one-line",
                       r"(?:v2 \S+ COLLAPSE_CHILD key=" + esc(key) + r"(?=\s|$)"
                       r"|v2 \S+ skip=GroupChild key=" + esc(key) + r"(?=\s|$)"
                       r"|v2 arrow COLLAPSE key=" + esc(key) + r"(?=\s|$))"))
    else:
        out.append(req(ctx, "shade: child collapse/skip exists",
                       r"COLLAPSE_CHILD|skip=GroupChild"))
    return out


def profile_shade_lone(ctx: Ctx, scen: Scenario) -> list:
    out = require_kind_post(ctx, scen)
    key = ctx.posts[-1].key if ctx.posts else None
    if key:
        out.append(req(ctx, "shade: lone child expanded as single",
                       kpat(r"v2 (?:\S+ )?EXPAND ", key)))
        out.append(forb(ctx, "shade: lone child not skipped as GroupChild",
                        kpat(r"v2 \S+ skip=GroupChild ", key)))
    else:
        out.append(Assertion("shade-lone: identify key", False, None, "MISSING"))
    return out


def profile_shade_repost(ctx: Ctx, scen: Scenario) -> list:
    out = []
    out.append(req(ctx, "repost: stable already-expanded state",
                   r"v2 setSystemExpanded already"))
    hits = ctx.find_all(r"v2 arrow EXPAND key=(\S+)")
    seen = {}
    for h in hits:
        seen.setdefault(h.match.group(1), []).append(h.line)
    bad = [k for k, lines in seen.items() if len(lines) > 1]
    out.append(Assertion(
        "repost: no key expanded twice",
        not bad,
        seen[bad[0]][1] if bad else None,
        "" if not bad else "key expanded more than once",
    ))
    return out


def profile_shade_ro(ctx: Ctx, scen: Scenario) -> list:
    return [
        req(ctx, "shade-ro: engine reconciled a row",
            r"v2 (?:setSystemExpanded (?:rewritten|already)|\S+ EXPAND)"),
        forb(ctx, "shade-ro: no legacy TweaksHud", r"TweaksHud"),
    ]


def profile_shade_ro_excluded(ctx: Ctx, scen: Scenario) -> list:
    return [
        req(ctx, "shade-excluded: row skipped as PkgExcluded", r"skip=PkgExcluded"),
        forb(ctx, "shade-excluded: no expand for excluded package",
             r"v2 \S+ EXPAND .*pkg=excluded"),
    ]


def profile_ls_single(ctx: Ctx, scen: Scenario) -> list:
    out = []
    if any(s.action == "kind" for s in scen.steps):
        out.append(req(ctx, "ls: AETest post line", POST_RE.pattern))
    key = ctx.posts[-1].key if ctx.posts else None
    if key:
        out.append(req(ctx, "ls: row expanded on keyguard",
                       r"(?:v2 setOnKeyguard (?:EXPAND|already) key=" + esc(key) + r"(?=\s|$)"
                       r"|T:setSystemExpanded\(true\) key=" + esc(key) + r"(?=\s|$)"
                       r"|v2 arrow EXPAND key=" + esc(key) + r"(?=\s|$))"))
        out.append(forb(ctx, "ls: not skipped as GroupOnKeyguard",
                        kpat(r"v2 \S+ skip=GroupOnKeyguard ", key)))
    else:
        out.append(req(ctx, "ls: keyguard reconcile line",
                       r"v2 setOnKeyguard (?:EXPAND|already)|T:setSystemExpanded"))
    return out


def profile_ls_group(ctx: Ctx, scen: Scenario) -> list:
    return [
        req(ctx, "ls: AETest post line", POST_RE.pattern),
        req(ctx, "ls: group kept collapsed on keyguard",
            r"skip=(?:GroupOnKeyguard|GroupChild|GroupCollapsed)"),
    ]


def profile_ls_excluded(ctx: Ctx, scen: Scenario) -> list:
    return [req(ctx, "ls-excluded: PkgExcluded skip", r"skip=PkgExcluded")]


def profile_x_engine(ctx: Ctx, scen: Scenario) -> list:
    return [
        req(ctx, "x: engine selected line", r"engine selected"),
        req(ctx, "x: effective engine is v2", r"effective=v2"),
    ]


def profile_x_install(ctx: Ctx, scen: Scenario) -> list:
    return [
        req(ctx, "x: RowApi caps line", r"RowApi caps"),
        req(ctx, "x: v2 engine installed", r"v2 engine installed"),
    ]


def profile_x_logging(ctx: Ctx, scen: Scenario) -> list:
    out = require_kind_post(ctx, scen)
    post_line = ctx.posts[-1].line if ctx.posts else 0
    out.append(Assertion(
        "x: a reason/trace line follows the post",
        ctx.find(r"\bv2 ", after=post_line) is not None,
        None,
        "" if ctx.find(r"\bv2 ", after=post_line) else "MISSING",
    ))
    return out


def profile_x_census(ctx: Ctx, scen: Scenario) -> list:
    return [
        req(ctx, "x: engine installed (census precondition)",
            r"v2 engine installed"),
        Assertion("x: static census needs a code review, not a log",
                  True, None, "informational"),
    ]


PROFILES = {
    "hud_single": profile_hud_single,
    "hud_summary": profile_hud_summary,
    "hud_stale": profile_hud_stale,
    "hud_excluded": profile_hud_excluded,
    "hud_gap": profile_hud_gap,
    "silent": profile_silent,
    "shade_single": profile_shade_single,
    "shade_group_summary": profile_shade_group_summary,
    "shade_child": profile_shade_child,
    "shade_lone": profile_shade_lone,
    "shade_repost": profile_shade_repost,
    "shade_ro": profile_shade_ro,
    "shade_ro_excluded": profile_shade_ro_excluded,
    "ls_single": profile_ls_single,
    "ls_group": profile_ls_group,
    "ls_excluded": profile_ls_excluded,
    "x_engine": profile_x_engine,
    "x_install": profile_x_install,
    "x_logging": profile_x_logging,
    "x_census": profile_x_census,
}


# --------------------------------------------------------------------------- #
# Scenario table: DEV-H1..H26, DEV-D1..D24, DEV-L1..L16, DEV-X1..X12
# --------------------------------------------------------------------------- #

EXPAND_SHADE = "cmd statusbar expand-notifications"

SCENARIOS: dict[str, Scenario] = {}


def add(scen: Scenario) -> None:
    SCENARIOS[scen.id] = scen


# ---- HUD ------------------------------------------------------------------ #

add(Scenario("DEV-H1", "runnable", [K("HeadsUpSingle"), W(1)], "hud_single",
             "bug 3/4: HUD expanded at 0 ms", ("bug3", "bug4")))
add(Scenario("DEV-H2", "runnable", [K("Messaging"), W(1)], "hud_single",
             "bug 3/4: conversation HUD at 0 ms", ("bug3", "bug4")))
add(Scenario("DEV-H3", "runnable", [K("Inbox"), W(1)], "hud_single",
             "bug 3/4: inbox HUD at 0 ms", ("bug3", "bug4")))
add(Scenario("DEV-H4", "runnable", [K("LongText"), W(1)], "hud_single",
             "bug 3/4: clamped HUD at 0 ms", ("bug3", "bug4")))
add(Scenario("DEV-H5", "runnable", [K("Silent"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "silent", "bug 3: no HUD for LOW channel", (), capture_after=2))
add(Scenario("DEV-H6", "runnable", [K("Ongoing"), W(1)], "hud_single",
             "bug 4: ongoing when=0 freshness", ("bug3", "bug4")))
add(Scenario("DEV-H7", "runnable", [K("Group"), W(1)], "hud_summary",
             "S3: group summary HUD shape", ("bug3",)))
add(Scenario("DEV-H8", "runnable", [K("Group"), W(1)], "hud_single",
             "bug 3/4: group child HUD at 0 ms", ("bug3", "bug4")))
add(Scenario("DEV-H9", "runnable", [K("StaleThenFresh"), W(1)], "hud_stale",
             "S2/bug 2: stale sibling replaced by fresh chat", ("bug3", "bug4")))
add(Scenario("DEV-H10", "runnable",
             [K("StaleThenFresh"), W(62), K("StaleThenFresh"), W(1)],
             "hud_stale", "S3: stale-only group must not HUD", ("bug3", "bug4")))
add(Scenario("DEV-H11", "runnable", [K("Group"), W(1.2), K("UpdateDuringHud"), W(1)],
             "hud_single", "bug 3/4: group update, newer when", ("bug3", "bug4")))
add(Scenario("DEV-H12", "runnable", [K("Group"), W(1.2), K("UpdateDuringHud"), W(1)],
             "hud_single", "S3: group update, same when", ("bug3", "bug4")))
add(Scenario("DEV-H13", "runnable", [K("Group"), W(1.2), K("UpdateDuringHud"), W(1)],
             "hud_single", "bug 3/4: same-key repost, newer when", ("bug3", "bug4")))
add(Scenario("DEV-H14", "runnable",
             [SP("ae_r2_h14", "AutoExpand_R2_H14"), W(1),
              SP("ae_r2_h14", "AutoExpand_R2_H14"), W(1)],
             "shade_repost", "S1/S3: same-key repost is stable"))
add(Scenario("DEV-H15", "runnable", [K("CancelDuringHud"), W(2)], "hud_gap",
             "S3: cancel while the HUD is visible", ()))
add(Scenario("DEV-H16", "manual", [], "hud_gap", "S2: HUD swipe toggle",
             manual="Swipe down on a visible HUD. It must toggle expansion and must not "
                    "launch the app. Repeat with Messenger and Telegram."))
add(Scenario("DEV-H17", "manual", [], "hud_gap", "E4: HUD body tap",
             manual="Tap a visible HUD body. The app must launch exactly once; no second "
                    "activity and no expander interception."))
add(Scenario("DEV-H18", "runnable", [K("HeadsUpSingle"), W(7)], "hud_single",
             "bug 1/3: HUD timeout must not write user-collapse state",
             ("bug1", "bug3", "bug4")))
add(Scenario("DEV-H19", "manual", [], "hud_gap", "S1: unlock within 250 ms of HUD end",
             ("bug1",),
             manual="Let a HUD time out, then unlock and open the shade within 250 ms. "
                    "The row must not collapse or double-toggle."))
add(Scenario("DEV-H20", "runnable", [K("HeadsUpSingle"), W(1)], "hud_excluded",
             "E5: excluded package keeps the OEM HUD",
             notes="Set the test package as excluded before running."))
add(Scenario("DEV-H21", "manual", [], "hud_gap", "E5: expand_headsup_enabled=0",
             manual="Set expand_headsup_enabled=0, post a grouped fresh child, confirm the "
                    "OEM HUD is not rewritten by the engine."))
add(Scenario("DEV-H22", "manual", [], "hud_gap", "E5: disable_headsup_hooks_enabled=1",
             manual="Set disable_headsup_hooks_enabled=1, post a fresh child, confirm the "
                    "OEM HUD is untouched."))
add(Scenario("DEV-H23", "manual", [], "hud_single", "E4: first-frame measurement",
             manual="Record a 120 fps screen recording of a fresh single HUD. Frame 0 must "
                    "already show the expanded body."))
add(Scenario("DEV-H24", "runnable", [K("BigText"), W(1.2), K("BigText"), W(1)],
             "hud_single", "bug 2: two singles, old row must not expand",
             ("bug2", "bug3", "bug4")))
add(Scenario("DEV-H25", "runnable", [K("BigText"), W(0.06), CANCEL(), W(1.5)],
             "hud_gap", "S2: HUD ends before the 60 ms follow-up", (),
             capture_after=2))
add(Scenario("DEV-H26", "runnable", [K("CustomRemoteViews"), W(1)], "hud_single",
             "bug 3/4: custom RemoteViews with no arrow", ("bug3", "bug4")))

# ---- Shade ---------------------------------------------------------------- #

add(Scenario("DEV-D1", "runnable",
             [SP("ae_r2_d1", "AutoExpand_R2_D1"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "shade_ro", "S1: single expanded in shade", (), capture_after=2))
add(Scenario("DEV-D2", "runnable",
             [K("Silent"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "shade_single", "S1: silent row expanded in shade", (), capture_after=2))
add(Scenario("DEV-D3", "runnable",
             [K("Messaging"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "shade_single", "S1: conversation row expanded with clamp", (), capture_after=2))
add(Scenario("DEV-D4", "runnable",
             [K("Group"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "shade_group_summary", "S1: group parent open, children one-line",
             (), capture_after=2))
add(Scenario("DEV-D5", "manual", [], "shade_group_summary", "E5: group parents OFF",
             manual="Set expand_group_parents_enabled=0, post a Group, open the shade. "
                    "The summary must stay closed (skip=GroupParentsOff)."))
add(Scenario("DEV-D6", "runnable",
             [K("Group"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "shade_group_summary", "S3: group opens after children attach",
             (), capture_after=2))
add(Scenario("DEV-D7", "runnable",
             [K("Group"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "shade_child", "S1: closed-group child stays one-line",
             (), capture_after=2))
add(Scenario("DEV-D8", "runnable",
             [K("Group"), W(1), SC(EXPAND_SHADE), W(1.5)],
             "shade_child", "S2/S3: HUD-expanded child returns to one-line",
             (), capture_after=2))
add(Scenario("DEV-D9", "manual", [], "shade_child", "E5: children ON",
             manual="Set expand_group_children_enabled=1, open a group, expand the parent. "
                    "Children must expand once and stay expanded."))
add(Scenario("DEV-D10", "runnable",
             [K("AutoGroupFlood"), W(0.6), SC(EXPAND_SHADE), W(1.5)],
             "shade_group_summary", "S1: auto-bundle summary opens",
             (), capture_after=2))
add(Scenario("DEV-D11", "runnable",
             [K("AutoGroupFlood"), W(0.6), SC(EXPAND_SHADE), W(1.5)],
             "shade_child", "S1: auto-bundle child stays one-line",
             (), capture_after=2))
add(Scenario("DEV-D12", "runnable",
             [K("LoneGroupChild"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "shade_lone", "S2: lone group child is an ordinary single",
             (), capture_after=2))
add(Scenario("DEV-D13", "runnable",
             [K("Group"), W(0.4), K("LoneGroupChild"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "shade_lone", "S2: lone child with a live same-pkg summary",
             (), capture_after=4))
add(Scenario("DEV-D14", "manual", [], "shade_group_summary", "S1: user collapses a group",
             manual="Open a group, tap its arrow closed, close and reopen the shade. The "
                    "group must stay closed (Skip=UserCollapsed)."))
add(Scenario("DEV-D15", "manual", [], "shade_group_summary", "S1: user reopens a group",
             manual="After D14, tap the summary arrow again. The group must reopen and the "
                    "UserCollapsed memory must clear."))
add(Scenario("DEV-D16", "runnable",
             [K("Group"), W(1.2), SC(EXPAND_SHADE), W(1.5)],
             "shade_group_summary", "S3: app update clears collapse memory",
             (), capture_after=2))
add(Scenario("DEV-D17", "runnable",
             [K("BigText"), W(2), K("BigText"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "shade_single", "bug 2: old single must not self-expand",
             ("bug2",), capture_after=4))
add(Scenario("DEV-D18", "runnable",
             [K("Group"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "shade_group_summary", "bug 2: re-parented child must not expand",
             ("bug2",), capture_after=2))
add(Scenario("DEV-D19", "manual", [], "shade_single", "S1/S3: shade close/open twice",
             manual="Open and close the shade twice in quick succession. Rows must not "
                    "thrash or back off into a collapsed state."))
add(Scenario("DEV-D20", "manual", [], "hud_single", "bug 1: shade <250 ms after HUD end",
             ("bug1",),
             manual="Let a HUD time out and open the shade within 250 ms. The row must stay "
                    "expanded; no auto-collapse may fire."))
add(Scenario("DEV-D21", "manual", [], "hud_single", "bug 1: unlock then shade",
             ("bug1",),
             manual="With the HUD active, unlock and open the shade. Row expand/collapse "
                    "must not conflict; no self-collapse."))
add(Scenario("DEV-D22", "manual", [], "shade_child", "S3: user expands a child by hand",
             manual="With children OFF, expand a group child by hand. The user's expansion "
                    "must stand; no one-shot snap shut."))
add(Scenario("DEV-D23", "manual", [], "shade_group_summary", "E5: live children toggle",
             manual="Toggle expand_group_children_enabled while the group is open. The "
                    "change must apply without waiting for a notification update."))
add(Scenario("DEV-D24", "runnable",
             [SP("ae_r2_d24", "AutoExpand_R2_D24"), W(0.4), SC(EXPAND_SHADE), W(1.5)],
             "shade_ro_excluded", "S1: excluded package untouched",
             notes="Add com.android.shell to excluded packages first.",
             capture_after=2))

# ---- Lock screen ---------------------------------------------------------- #

add(Scenario("DEV-L1", "runnable",
             [SP("ae_r2_l1", "AutoExpand_R2_L1"), W(1)],
             "ls_single", "S1: single expanded in place while locked", ()))
add(Scenario("DEV-L2", "manual", [], "ls_single", "E5: lockscreen toggle OFF",
             manual="Set the lockscreen expansion toggle OFF, post while locked. The row "
                    "must be untouched (skip=FeatureOff)."))
add(Scenario("DEV-L3", "runnable", [K("Group"), W(1)], "ls_group",
             "S1: group summary stays collapsed on keyguard", ()))
add(Scenario("DEV-L4", "runnable", [K("Group"), W(1)], "ls_group",
             "S1: group child one-line on keyguard", ()))
add(Scenario("DEV-L5", "manual", [], "ls_single", "S1: unlock after a lock-screen HUD",
             manual="Let a keyguard HUD end, unlock and open the shade. No open/closed "
                    "conflict; the row must be stable."))
add(Scenario("DEV-L6", "manual", [], "ls_single", "S1: lock an expanded shade row",
             manual="Expand a shade row, lock the phone. The row must stay expanded with "
                    "no locked-shade transition."))
add(Scenario("DEV-L7", "manual", [], "ls_single", "L7: redacted/secret content",
             manual="Post a real notification with a public version while locked. Only the "
                    "public version may be visible; content must never expand."))
add(Scenario("DEV-L8", "manual", [], "ls_single", "L8: private + public versions",
             manual="As L7, with an explicit private and public version. Confirm the public "
                    "version is shown and never expanded."))
add(Scenario("DEV-L9", "runnable", [K("HeadsUpSingle"), W(1)], "hud_single",
             "bug 3/4: HUD expanded at 0 ms on the keyguard", ("bug3", "bug4")))
add(Scenario("DEV-L10", "runnable", [K("HeadsUpSingle"), W(7)], "hud_single",
             "bug 1/3: HUD ends on LS, row unchanged",
             ("bug1", "bug3", "bug4")))
add(Scenario("DEV-L11", "manual", [], "ls_single", "S1: resetUserExpansion twice",
             manual="Lock/unlock twice in quick succession. The row must not enter a "
                    "collapse loop or stall the engine writes."))
add(Scenario("DEV-L12", "runnable", [K("Ongoing"), W(1)], "hud_single",
             "bug 4: ongoing notification on LS", ("bug3", "bug4")))
add(Scenario("DEV-L13", "runnable", [K("AutoGroupFlood"), W(1)], "ls_group",
             "S1: bundle summary collapsed on keyguard", ()))
add(Scenario("DEV-L14", "runnable", [K("CustomRemoteViews"), W(1)], "hud_single",
             "bug 3/4: custom RemoteViews on LS", ("bug3", "bug4")))
add(Scenario("DEV-L15", "runnable",
             [SP("ae_r2_l15", "AutoExpand_R2_L15"), W(1)],
             "ls_excluded", "S1: excluded package untouched on LS",
             notes="Add com.android.shell to excluded packages first."))
add(Scenario("DEV-L16", "manual", [], "ls_single", "S1/S3: fast lock/unlock twice",
             manual="Lock/unlock twice quickly. No self-collapse; the 5 s back-off must not "
                    "leave rows collapsed."))

# ---- Cross-cutting -------------------------------------------------------- #

add(Scenario("DEV-X1", "runnable", [NOTHING()], "x_engine",
             "E5: auto selects the single v2 engine"))
add(Scenario("DEV-X2", "manual", [], "x_engine", "E5: explicit v1 boot",
             manual="Set notif_engine_mode=v1 and restart SystemUI. Only Engine 1 hooks may "
                    "install; capture the boot log."))
add(Scenario("DEV-X3", "manual", [], "x_engine", "E5: mode change without restart",
             manual="Toggle the engine mode without restarting SystemUI. The UI must say a "
                    "restart is required; the resolved engine must not change silently."))
add(Scenario("DEV-X4", "runnable", [K("HeadsUpSingle"), W(1)], "x_logging",
             "E8: logging off still leaves failure reasons"))
add(Scenario("DEV-X5", "manual", [], "x_census", "E8: probe ON truth",
             manual="Set notif_probe_enabled=1, post a notification and confirm the T: "
                    "snapshots describe the live row state."))
add(Scenario("DEV-X6", "manual", [], "x_engine", "E5: live pref toggle",
             manual="Toggle an excluded/group pref while the process is alive. It must take "
                    "effect on the next notification without a restart."))
add(Scenario("DEV-X7", "runnable", [NOTHING()], "x_install",
             "E8: restart install lines present",
             notes="PM restarts SystemUI before this run; the script never does."))
add(Scenario("DEV-X8", "manual", [], "hud_stale", "E5: HUD kill-switch ON",
             manual="Set disable_headsup_hooks_enabled=1, post StaleThenFresh. The OEM HUD "
                    "must be untouched (no veto, no promotion)."))
add(Scenario("DEV-X9", "runnable", [NOTHING()], "x_engine",
             "E5: both engines cannot write twice"))
add(Scenario("DEV-X10", "runnable", [NOTHING()], "x_census",
             "E8: silent catch census",
             notes="Static check: pair with a code review of catch blocks."))
add(Scenario("DEV-X11", "manual", [], "shade_child", "S2: c: vs |g: group keys",
             manual="Send a real Telegram channel message; dump the key with dumpsys "
                    "notification --noredact and confirm the c: group is handled."))
add(Scenario("DEV-X12", "runnable", [K("HeadsUpSingle"), W(1)], "hud_single",
             "E4/E8: setExpandedWhenPinned absent",
             ("bug3", "bug4")))


# --------------------------------------------------------------------------- #
# Evaluation + CLI
# --------------------------------------------------------------------------- #


def evaluate(scenario_id: str, lines: Iterable[str]) -> tuple:
    scen = SCENARIOS[scenario_id]
    if scen.mode == "manual":
        return scen, []
    ctx = Ctx(lines)
    profile = PROFILES[scen.profile]
    assertions = list(profile(ctx, scen))
    for bug in scen.bugs:
        assertions.extend(BUGS[bug](ctx))
    return scen, assertions


def _fmt(assertions: list) -> str:
    width = max([len("ASSERTION")] + [len(a.name) for a in assertions])
    rows = [f"{'ASSERTION':<{width}}  RESULT  LINE     DETAIL"]
    rows.append("-" * len(rows[0]))
    for a in assertions:
        result = "PASS" if a.ok else "FAIL"
        if a.line is not None:
            line = str(a.line)
        else:
            line = "MISSING" if not a.ok else "-"
        rows.append(f"{a.name:<{width}}  {result:<6}  {line:<7}  {a.detail}")
    return "\n".join(rows)


def print_list() -> None:
    width = max([len(sid) for sid in SCENARIOS] + [len("SCENARIO")])
    print(f"{'SCENARIO':<{width}}  MODE      POST                         BUGS       COVERS")
    print("-" * 110)
    for sid in SCENARIOS:
        s = SCENARIOS[sid]
        print(f"{sid:<{width}}  {s.mode:<8}  {s.first_post_label():<28} "
              f"{','.join(s.bugs) or '-':<10} {s.covers}")


def print_plan(scenario_id: str) -> None:
    s = SCENARIOS[scenario_id]
    print("MODE", s.mode)
    print("COVERS", s.covers)
    if s.notes:
        print("NOTE", s.notes)
    if s.mode == "manual":
        for line in _wrap(s.manual):
            print("MANUAL", line)
        return
    print("CAPTURE_AFTER", s.resolved_capture_after())
    for step in s.steps:
        if step.action == "kind":
            print("STEP kind", step.args[0], step.args[1])
        elif step.action == "sleep":
            print("STEP sleep", step.args[0])
        elif step.action == "shell_post":
            print("STEP shell_post", step.args[0], step.args[1])
        elif step.action == "shell_cmd":
            print("STEP shell_cmd", step.args[0])
        elif step.action == "cancel":
            print("STEP cancel")
        elif step.action == "none":
            print("STEP none")


def _wrap(text: str, width: int = 92) -> list:
    words, lines, cur = text.split(), [], ""
    for w in words:
        if cur and len(cur) + 1 + len(w) > width:
            lines.append(cur)
            cur = w
        else:
            cur = (cur + " " + w).strip()
    if cur:
        lines.append(cur)
    return lines


def main(argv: list) -> int:
    if len(argv) == 2 and argv[1] == "--list":
        print_list()
        return 0
    if len(argv) == 3 and argv[1] == "--print-plan":
        if argv[2] not in SCENARIOS:
            print(f"unknown scenario: {argv[2]}", file=sys.stderr)
            return 1
        print_plan(argv[2])
        return 0
    if len(argv) != 3:
        print(__doc__.strip(), file=sys.stderr)
        return 1

    scenario_id, capture_dir = argv[1], argv[2]
    if scenario_id not in SCENARIOS:
        print(f"unknown scenario: {scenario_id}", file=sys.stderr)
        return 1

    scen = SCENARIOS[scenario_id]
    if scen.mode == "manual":
        print(f"{scenario_id} is MANUAL — {scen.covers}")
        for line in _wrap(scen.manual):
            print("  " + line)
        return 2

    log_path = os.path.join(capture_dir, "log.txt")
    if not os.path.isfile(log_path):
        print(f"FAIL: missing {log_path}")
        return 1
    with open(log_path, "r", encoding="utf-8", errors="replace") as fh:
        lines = fh.readlines()

    scen, assertions = evaluate(scenario_id, lines)
    print(f"scenario : {scenario_id}")
    print(f"covers   : {scen.covers}")
    print(f"log      : {log_path}")
    print(f"posts    : {len(Ctx(lines).posts)}    lines: {len(lines)}")
    print()
    print(_fmt(assertions))
    failures = [a for a in assertions if not a.ok]
    print()
    print("RESULT:", "PASS" if not failures else f"FAIL ({len(failures)} assertion(s))")
    return 0 if not failures else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
