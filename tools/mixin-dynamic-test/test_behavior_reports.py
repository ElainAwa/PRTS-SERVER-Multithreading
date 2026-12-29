# SPDX-License-Identifier: GPL-3.0-or-later
"""Exercises the report boundary without launching a server."""

import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import run_behavior_smoke as smoke


class BehaviorReportsTest(unittest.TestCase):
    def run_profile(self, profile, ids):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            jar = root / "fixture.jar"
            jar.write_bytes(b"fixture")
            expected = "vanilla-enabled"
            report = root / expected / "smoke-report.json"
            report.parent.mkdir()
            stale = {"allPass": True, "profile": expected, "scenarios": [{"id": "S-1", "pass": True}]}
            report.write_text(json.dumps(stale), encoding="utf-8")

            def launch(cmd, **kwargs):
                kwargs["stdout"].write(b"Done (1s)\n")
                if ids is not None:
                    dest = next(arg.split("=", 1)[1] for arg in cmd if arg.startswith("-Dprts.smoke.output="))
                    current = {
                        "profile": profile,
                        "allPass": True,
                        "scenarios": [{"id": i, "pass": True} for i in ids],
                    }
                    Path(dest).write_text(json.dumps(current), encoding="utf-8")
                return subprocess.CompletedProcess(cmd, 0)

            with patch.object(smoke, "stage_path"), patch.object(smoke.subprocess, "run", side_effect=launch):
                result = smoke.run_smoke_profile(expected, jar, jar, [], True, False, 35711, root)
            self.assertEqual(result["report"], json.loads(report.read_text(encoding="utf-8")))
            return result["pass"]

    def test_prior_success_cannot_replace_a_missing_report(self):
        self.assertFalse(self.run_profile("vanilla-enabled", None))

    def test_checks_profile_and_each_expected_scenario(self):
        self.assertFalse(self.run_profile("modded-enabled", ["S-1", "S-2", "S-4"]))
        self.assertFalse(self.run_profile("vanilla-enabled", ["S-1", "S-2"]))
        self.assertFalse(self.run_profile("vanilla-enabled", ["S-1", "S-2", "S-2", "S-4"]))
        self.assertTrue(self.run_profile("vanilla-enabled", ["S-1", "S-2", "S-4"]))


if __name__ == "__main__":
    unittest.main()
