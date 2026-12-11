"""T-M5-013: every privacy, safety and content AC in REQ-03 has a gate case (TST-01 §2)."""
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
AC = re.compile(r"AC-(?:PR|SR|CR)-\d+")


class GateCasesTest(unittest.TestCase):
    def test_every_gate_ac_has_a_case(self):
        acs = set(AC.findall((ROOT / "docs/01-requirements/acceptance-criteria.md").read_text(encoding="utf-8")))
        rows = [l for l in (ROOT / "docs/08-testing/cases/TC-PR-SR-CR.md").read_text(encoding="utf-8").splitlines()
                if l.startswith("| TC-")]
        covered = {cells[2].strip() for cells in (r.split("|") for r in rows)}
        self.assertGreaterEqual(len(acs), 19)
        self.assertEqual(sorted(acs - covered), [])

    def test_every_status_is_pass_or_named_pending(self):
        # T-M5-013: Pass | Pass (emulator) | Pass (N/A) | Pending <blocker>; nothing waits on finished T-M5-003
        rows = [l for l in (ROOT / "docs/08-testing/cases/TC-PR-SR-CR.md").read_text(encoding="utf-8").splitlines()
                if l.startswith("| TC-")]
        for r in rows:
            tc, status = r.split("|")[1].strip(), r.strip().strip("|").split("|")[-1].strip()
            self.assertRegex(status, r"^(Pass|Pending \S+)", tc)  # a bare "Pending" names no blocker
            self.assertNotIn("T-M5-003", status, tc)
            if "pending" in status.lower():
                self.assertRegex(status.lower(), r"pending[^;]*?(t-m\d-\d{3}|m4)", tc)


if __name__ == "__main__":
    unittest.main()
