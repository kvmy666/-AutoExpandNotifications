"""Unit tests for the scenario checker.

Run with:

    python3 -I -m unittest discover -s tools/notif-scenarios/tests -v

Fixtures are redacted: package names, ids, uid and timestamps only. They are
modelled on lines seen in live-ae.log but never copy message text or real keys.
"""

import importlib.util
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
CHECK_PATH = os.path.join(os.path.dirname(HERE), "check.py")


def load_checker():
    spec = importlib.util.spec_from_file_location("ae_scenario_check", CHECK_PATH)
    module = importlib.util.module_from_spec(spec)
    # dataclasses looks the module up in sys.modules while executing the body.
    sys.modules["ae_scenario_check"] = module
    spec.loader.exec_module(module)
    return module


check = load_checker()

# Redacted canonical keys (package + test id + tag + fixed uid).
KEY_OLD = "0|com.example.chat|2001|ae_old|10123"
KEY_NEW = "0|com.example.chat|2002|ae_new|10123"
KEY_SUM = "0|com.example.chat|2003|ae_sum|10123"
KEY_HUD = "0|com.example.chat|2010|ae_hud|10123"
KEY_OTHER = "0|com.example.social|3001|null|10124"


def run(scenario_id, lines):
    return check.evaluate(scenario_id, lines)


def failed(assertions):
    return [a for a in assertions if not a.ok]


def by_name(assertions, needle):
    return [a for a in assertions if needle in a.name]


class Bug1Tests(unittest.TestCase):
    def test_auto_collapse_then_user_collapsed_fails(self):
        lines = [
            f"AETest post kind=HeadsUpSingle key={KEY_HUD} t=1000",
            f"T:setHeadsUp(true) key={KEY_HUD}",
            f"v2 HUD pin seen key={KEY_HUD}",
            f"v2 HUD auto-collapse key={KEY_HUD}",
            f"T:setHeadsUp(false) key={KEY_HUD}",
            f"v2 setOnKeyguard skip=UserCollapsed key={KEY_HUD} kg=true",
        ]
        _, assertions = run("DEV-H18", lines)
        self.assertTrue(failed(assertions), "the dirty HUD trace must fail")
        bug1 = by_name(failed(assertions), "bug1")
        self.assertTrue(bug1, "at least one bug1 assertion must fail")
        self.assertTrue(any("followed by skip=UserCollapsed" in a.name for a in bug1))


class HudPassTests(unittest.TestCase):
    def test_clean_hud_allow_and_veto_passes(self):
        lines = [
            f"AETest post kind=HeadsUpSingle key={KEY_HUD} t=1000",
            f"v2 HUD allow fresh key={KEY_OTHER} when=1000 age=90000",
            f"v2 HUD allow fresh key={KEY_HUD} when=1000 age=200",
            f"v2 HUD veto stale key={KEY_OTHER} when=1000 age=90000",
            f"T:setHeadsUp(true) key={KEY_HUD} usr=false sys=true",
            f"v2 HUD pin seen key={KEY_HUD}",
            f"v2 HUD visible-type key={KEY_HUD} 2->1",
            f"v2 HUD intrinsic height key={KEY_HUD} h=255",
            f"T:setHeadsUp(false) key={KEY_HUD}",
            f"v2 setSystemExpanded rewritten key={KEY_HUD} kg=false",
        ]
        _, assertions = run("DEV-H1", lines)
        self.assertFalse(failed(assertions),
                         "\n".join(f"{a.name}: {a.detail}" for a in failed(assertions)))

    def test_stale_replacement_passes(self):
        lines = [
            f"AETest post kind=StaleThenFresh key={KEY_OLD} t=1000",
            f"AETest post kind=StaleThenFresh key={KEY_NEW} t=1100",
            f"AETest post kind=StaleThenFresh key={KEY_SUM} t=1200",
            f"v2 HUD replace stale key={KEY_SUM} fresh={KEY_NEW} when=1100 age=200",
            f"T:setHeadsUp(true) key={KEY_NEW}",
            f"v2 HUD pin seen key={KEY_NEW}",
            f"T:setHeadsUp(false) key={KEY_NEW}",
        ]
        _, assertions = run("DEV-H9", lines)
        self.assertFalse(failed(assertions),
                         "\n".join(f"{a.name}: {a.detail}" for a in failed(assertions)))


class Bug2Tests(unittest.TestCase):
    def test_old_row_arrow_expand_fails(self):
        lines = [
            f"AETest post kind=BigText key={KEY_OLD} t=1000",
            f"AETest post kind=BigText key={KEY_NEW} t=2000",
            f"v2 arrow EXPAND key={KEY_OLD}",
            f"T:setHeadsUp(true) key={KEY_NEW}",
            f"v2 HUD pin seen key={KEY_NEW}",
            f"T:setHeadsUp(false) key={KEY_NEW}",
        ]
        _, assertions = run("DEV-H24", lines)
        bug2 = by_name(failed(assertions), "bug2")
        self.assertTrue(bug2, "the old-row expansion must be flagged")
        self.assertTrue(any("older posted key" in a.name for a in bug2))
        self.assertTrue(any("only expanded" in a.name for a in bug2))


class EmptyLogTests(unittest.TestCase):
    def test_silent_empty_log_fails(self):
        _, assertions = run("DEV-H1", [])
        self.assertTrue(failed(assertions), "an empty capture must never pass")
        self.assertTrue(any(a.detail == "MISSING" for a in failed(assertions)))


if __name__ == "__main__":
    unittest.main()
