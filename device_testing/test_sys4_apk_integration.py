#!/usr/bin/env python3
"""
device_testing/test_sys4_apk_integration.py
==================================
Unit tests for device_testing/run_sys4_apk_integration.py (ATT-9520, REQ-PRO-140, TST-PRO-140).

Verifies:
- Unified 1:1 SYS-INT-001..006 <-> SYS-IF-01..06 catalog coverage.
- Connected AndroidTest JUnit XML parsing (PASS, FAIL, missing method).
- Logcat crash/ANR/FGS exception detection.
- Commit-SHA & UTC-timestamp-bound evidence JSON schema with executes_android_app=True.
- Fail-closed behavior when a measure is missing, fails, or logcat contains a crash.
- CLI --from-xml execution and pure Python 3 standard library compliance.
"""

import ast
import json
import os
import subprocess
import sys
import tempfile
import unittest

TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
_GOVERNANCE_TOOLS_DIR = os.path.join(os.path.dirname(TOOLS_DIR), "tools")
for _p in (TOOLS_DIR, _GOVERNANCE_TOOLS_DIR):
    if _p not in sys.path:
        sys.path.insert(0, _p)

from verify_requirement_governance import tst
from run_sys4_apk_integration import (
    SYS_INT_CATALOG,
    TARGET_TEST_CLASS,
    build_sys4_evidence_report,
    check_logcat_clean,
    evaluate_logcat_result,
    parse_connected_junit_xml,
    validate_emulator_serial,
)


def _make_sample_junit_xml(statuses=None) -> str:
    statuses = statuses or {}
    cases = []
    for spec in SYS_INT_CATALOG:
        method = spec["android_method"]
        st = statuses.get(method, "PASS")
        if st == "FAIL":
            cases.append(
                f'  <testcase name="{method}" classname="{TARGET_TEST_CLASS}" time="0.42">'
                f'<failure message="Assertion failed on {spec["sys_if"]}">trace</failure></testcase>'
            )
        elif st == "OMIT":
            continue
        else:
            cases.append(
                f'  <testcase name="{method}" classname="{TARGET_TEST_CLASS}" time="0.35" />'
            )
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        f'<testsuite name="{TARGET_TEST_CLASS}" tests="{len(cases)}" failures="0" errors="0">\n'
        + "\n".join(cases)
        + "\n</testsuite>\n"
    )


class TestSys4ApkIntegrationRunner(unittest.TestCase):
    """TST-PRO-140.1 / TST-PRO-140.2 / TST-PRO-140.4."""

    def test_catalog_covers_all_six_system_interfaces_one_to_one(self):
        self.assertEqual(6, len(SYS_INT_CATALOG))
        ids = [entry["id"] for entry in SYS_INT_CATALOG]
        ifs = [entry["sys_if"] for entry in SYS_INT_CATALOG]
        self.assertEqual([f"SYS-INT-{i:03d}" for i in range(1, 7)], ids)
        self.assertEqual([f"SYS-IF-{i:02d}" for i in range(1, 7)], ifs)
        for entry in SYS_INT_CATALOG:
            self.assertTrue(entry["sysreqs"], f"{entry['id']} must trace to >= 1 SYSREQ")
            self.assertTrue(entry["pass_criteria"], f"{entry['id']} must specify pass_criteria")

    def test_parse_connected_junit_xml_all_pass_and_build_report(self):
        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False, encoding="utf-8") as tmp:
            tmp.write(_make_sample_junit_xml())
            xml_path = tmp.name
        try:
            parsed = parse_connected_junit_xml([xml_path])
            self.assertEqual(6, len(parsed))
            report = build_sys4_evidence_report(
                method_results=parsed,
                git_commit="a" * 40,
                target_device={"serial": "emulator-5554", "api_level": "35"},
                simulator_parity={"passed": True, "executes_android_app": False, "total": 5, "passed_count": 5},
                logcat_clean=True,
                logcat_findings=[],
                timestamp_utc="2026-11-27T12:00:00Z",
            )
            self.assertEqual("PASS", report["overall_status"])
            self.assertIs(True, report["executes_android_app"])
            self.assertEqual(6, report["passed_test_cases"])
            self.assertEqual(0, report["failed_test_cases"])
            self.assertEqual("a" * 40, report["git_commit"])
            self.assertEqual("2026-11-27T12:00:00Z", report["timestamp_utc"])
            for i in range(1, 7):
                entry = report["test_results"][f"SYS-INT-{i:03d}"]
                self.assertEqual(f"SYS-IF-{i:02d}", entry["sys_if"])
                self.assertTrue(entry["passed"])
        finally:
            os.remove(xml_path)

    def test_fail_closed_on_missing_or_failing_measure_or_dirty_logcat(self):
        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False, encoding="utf-8") as tmp:
            tmp.write(_make_sample_junit_xml({"sysInt005_cloudRestStravaAndDemMockEndpoint": "FAIL"}))
            xml_path = tmp.name
        try:
            parsed = parse_connected_junit_xml([xml_path])
            report = build_sys4_evidence_report(
                method_results=parsed,
                git_commit="b" * 40,
                target_device={"serial": "emulator-5554"},
                simulator_parity={"passed": True, "executes_android_app": False},
                logcat_clean=True,
                logcat_findings=[],
            )
            self.assertEqual("FAIL", report["overall_status"])
            self.assertEqual(5, report["passed_test_cases"])
            self.assertEqual(1, report["failed_test_cases"])
            self.assertFalse(report["test_results"]["SYS-INT-005"]["passed"])
        finally:
            os.remove(xml_path)

        # Missing all methods -> executes_android_app must be False and verdict FAIL
        empty_report = build_sys4_evidence_report(
            method_results={},
            git_commit="c" * 40,
            target_device={"serial": "emulator-5554"},
            simulator_parity={"passed": True},
            logcat_clean=True,
            logcat_findings=[],
        )
        self.assertIs(False, empty_report["executes_android_app"])
        self.assertEqual("FAIL", empty_report["overall_status"])

        # Dirty logcat fails overall verdict even if XML tests passed
        clean, findings = check_logcat_clean(
            "11-27 12:00:01.000 E/AndroidRuntime(1234): FATAL EXCEPTION: main\n"
            "11-27 12:00:01.001 E/ActivityManager(500): ANR in com.atrainingtracker.debug\n"
        )
        self.assertFalse(clean)
        self.assertEqual(2, len(findings))

    def test_evaluate_logcat_result_fails_closed_on_nonzero_exit(self):
        """Non-zero adb logcat -d exit code must fail closed (logcat_clean=False, overall_status=FAIL)."""
        clean, findings = evaluate_logcat_result(returncode=1, stdout="", stderr="error: device offline")
        self.assertFalse(clean)
        self.assertEqual(1, len(findings))
        self.assertIn("exit code 1", findings[0])
        self.assertIn("device offline", findings[0])

        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False, encoding="utf-8") as tmp:
            tmp.write(_make_sample_junit_xml())
            xml_path = tmp.name
        try:
            parsed = parse_connected_junit_xml([xml_path])
            report = build_sys4_evidence_report(
                method_results=parsed,
                git_commit="d" * 40,
                target_device={"serial": "emulator-5554"},
                simulator_parity={"passed": True},
                logcat_clean=clean,
                logcat_findings=findings,
            )
            self.assertEqual("FAIL", report["overall_status"])
            self.assertIs(False, report["logcat_clean"])
            self.assertEqual(findings, report["logcat_findings"])
        finally:
            os.remove(xml_path)

    def test_cli_from_xml_exports_bound_json(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            xml_path = os.path.join(tmpdir, "TEST-sys4.xml")
            logcat_path = os.path.join(tmpdir, "clean_logcat.txt")
            out_path = os.path.join(tmpdir, "sys4_out.json")
            with open(xml_path, "w", encoding="utf-8") as fh:
                fh.write(_make_sample_junit_xml())
            with open(logcat_path, "w", encoding="utf-8") as fh:
                fh.write("12-25 14:00:00.000 I/ActivityManager(500): Displayed com.atrainingtracker.debug\n")
            proc = subprocess.run(
                [
                    sys.executable, os.path.join(TOOLS_DIR, "run_sys4_apk_integration.py"),
                    "--from-xml", xml_path,
                    "--commit-sha", "abc1234def5678",
                    "--logcat-file", logcat_path,
                    "--output", out_path,
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(0, proc.returncode, f"stdout={proc.stdout}\nstderr={proc.stderr}")
            with open(out_path, "r", encoding="utf-8") as fh:
                data = json.load(fh)
            self.assertIs(True, data["executes_android_app"])
            self.assertEqual("PASS", data["overall_status"])
            self.assertEqual("abc1234def5678", data["git_commit"])
            self.assertIs(True, data["logcat_clean"])
            self.assertEqual(6, data["passed_test_cases"])

    def test_standard_library_compliance(self):
        runner_file = os.path.join(TOOLS_DIR, "run_sys4_apk_integration.py")
        with open(runner_file, "r", encoding="utf-8") as fh:
            tree = ast.parse(fh.read(), filename=runner_file)
        allowed = {
            "argparse", "datetime", "glob", "json", "os", "re", "subprocess",
            "sys", "typing", "xml", "run_simulator_self_tests",
        }
        for node in ast.walk(tree):
            if isinstance(node, ast.Import):
                for alias in node.names:
                    self.assertIn(alias.name.split(".")[0], allowed)
            elif isinstance(node, ast.ImportFrom) and node.module:
                self.assertIn(node.module.split(".")[0], allowed)


class TestAtt10278Sys4ApkIntegration(unittest.TestCase):
    """ATT-10278 (G-03 / TST-PRO-180.3): Emulator-only serial guard and --from-xml SHA/logcat binding."""

    @tst("TST-PRO-180.3")
    def test_from_xml_guards_and_emulator_only_serial_enforcement(self):
        """TST-PRO-180.3 / ATT-10278 (G-03): Reject physical serials, missing --commit-sha, and missing/dirty --logcat-file."""
        script = os.path.join(TOOLS_DIR, "run_sys4_apk_integration.py")
        with self.assertRaises(ValueError):
            validate_emulator_serial("66020DLCR002FL")
        self.assertEqual("emulator-5554", validate_emulator_serial("emulator-5554"))

        with tempfile.TemporaryDirectory() as tmpdir:
            xml_path = os.path.join(tmpdir, "TEST-sys4.xml")
            out_path = os.path.join(tmpdir, "sys4_out.json")
            dirty_logcat = os.path.join(tmpdir, "dirty_logcat.txt")
            with open(xml_path, "w", encoding="utf-8") as fh:
                fh.write(_make_sample_junit_xml())
            with open(dirty_logcat, "w", encoding="utf-8") as fh:
                fh.write("12-25 14:00:01.000 E/AndroidRuntime(1234): FATAL EXCEPTION: main\n")

            # 1. Physical serial rejected
            p_phys = subprocess.run(
                [sys.executable, script, "--serial", "66020DLCR002FL", "--from-xml", xml_path, "--commit-sha", "abc1234", "--output", out_path],
                capture_output=True, text=True, check=False,
            )
            self.assertNotEqual(0, p_phys.returncode)
            self.assertIn("emulator-*", p_phys.stderr)

            # 2. Missing --commit-sha rejected
            p_nosha = subprocess.run(
                [sys.executable, script, "--from-xml", xml_path, "--output", out_path],
                capture_output=True, text=True, check=False,
            )
            self.assertNotEqual(0, p_nosha.returncode)
            self.assertIn("--commit-sha", p_nosha.stderr)

            # 3. Missing --logcat-file fails closed (logcat_clean=False, overall_status=FAIL, exit 1)
            p_nolog = subprocess.run(
                [sys.executable, script, "--from-xml", xml_path, "--commit-sha", "abc1234", "--output", out_path],
                capture_output=True, text=True, check=False,
            )
            self.assertEqual(1, p_nolog.returncode)
            with open(out_path, "r", encoding="utf-8") as fh:
                d_nolog = json.load(fh)
            self.assertIs(False, d_nolog["logcat_clean"])
            self.assertEqual("FAIL", d_nolog["overall_status"])

            # 4. Dirty --logcat-file fails closed (exit 1)
            p_dirty = subprocess.run(
                [sys.executable, script, "--from-xml", xml_path, "--commit-sha", "abc1234", "--logcat-file", dirty_logcat, "--output", out_path],
                capture_output=True, text=True, check=False,
            )
            self.assertEqual(1, p_dirty.returncode)
            with open(out_path, "r", encoding="utf-8") as fh:
                d_dirty = json.load(fh)
            self.assertIs(False, d_dirty["logcat_clean"])
            self.assertEqual("FAIL", d_dirty["overall_status"])


if __name__ == "__main__":
    unittest.main()
