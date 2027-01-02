#!/usr/bin/env python3
"""
tools/test_generate_release_verification_summary.py
Unit tests for release verification summary generator
(ASPICE SWE.6 BP5, REQ-PRO-074, TST-PRO-074).
"""

import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile
from unittest.mock import patch

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from generate_release_verification_summary import (
    check_release_gate,
    collect_coverage_summary,
    collect_sys4_summary,
    collect_sys5_summary,
    collect_unit_test_summary,
    compile_deviations,
    generate_release_verification_summary,
    main,
    normalize_release_tag,
    parse_args,
    render_markdown_summary,
)
from verify_requirement_governance import tst


class TestGenerateReleaseVerificationSummary(unittest.TestCase):

    def setUp(self):
        self.test_dir = tempfile.mkdtemp()
        self.tag = "V5.0.0"

    def tearDown(self):
        shutil.rmtree(self.test_dir, ignore_errors=True)

    def test_parse_args_defaults(self):
        """TST-PRO-074.1: Verify default CLI argument parsing."""
        args = parse_args(["--tag", "V5.0.0"])
        self.assertEqual(args.tag, "V5.0.0")
        self.assertIsNone(args.commit)
        self.assertIsNone(args.out)
        self.assertFalse(args.fail_on_deviations)
        self.assertFalse(args.check_release_gate)
        self.assertFalse(args.require_signed_deviations)
        self.assertIsNone(args.fresh_summary)

    def test_parse_args_custom(self):
        """TST-PRO-074.1: Verify custom CLI flags."""
        args = parse_args([
            "--tag", "V5.0.0__2026111201",
            "--commit", "abcdef123456",
            "--out", "/custom/path/summary.md",
            "--min-req-tst-coverage", "50.0",
            "--min-tst-code-coverage", "60.0",
            "--fail-on-deviations",
            "--check-release-gate",
            "--require-signed-deviations",
            "--fresh-summary", "/tmp/fresh.md",
        ])
        self.assertEqual(args.tag, "V5.0.0__2026111201")
        self.assertEqual(args.commit, "abcdef123456")
        self.assertEqual(args.out, "/custom/path/summary.md")
        self.assertEqual(args.min_req_tst_coverage, 50.0)
        self.assertEqual(args.min_tst_code_coverage, 60.0)
        self.assertTrue(args.fail_on_deviations)
        self.assertTrue(args.check_release_gate)
        self.assertTrue(args.require_signed_deviations)
        self.assertEqual(args.fresh_summary, "/tmp/fresh.md")

    def test_collect_unit_test_summary_success_xml(self):
        """TST-PRO-074.2: Parse successful JUnit XML test reports."""
        results_dir = os.path.join(self.test_dir, "test-results")
        os.makedirs(results_dir, exist_ok=True)
        xml_content = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="com.example.SampleTest" tests="5" failures="0" errors="0" skipped="1" time="2.34">
  <testcase name="testOne" classname="com.example.SampleTest" time="0.5"/>
  <testcase name="testTwo" classname="com.example.SampleTest" time="0.5"/>
  <testcase name="testThree" classname="com.example.SampleTest" time="0.5"/>
  <testcase name="testFour" classname="com.example.SampleTest" time="0.5"/>
  <testcase name="testSkipped" classname="com.example.SampleTest" time="0.0">
    <skipped/>
  </testcase>
</testsuite>
"""
        with open(os.path.join(results_dir, "TEST-SampleTest.xml"), "w") as f:
            f.write(xml_content)

        summary = collect_unit_test_summary(
            self.test_dir, self.tag, results_dir=results_dir
        )
        self.assertTrue(summary["available"])
        self.assertEqual(summary["total_tests"], 5)
        self.assertEqual(summary["passed_tests"], 4)
        self.assertEqual(summary["failed_tests"], 0)
        self.assertEqual(summary["skipped_tests"], 1)
        self.assertEqual(summary["execution_time_sec"], 2.34)
        self.assertEqual(len(summary["deviations"]), 0)

    def test_collect_unit_test_summary_with_failures(self):
        """TST-PRO-074.2: Detect unit test failures from XML."""
        results_dir = os.path.join(self.test_dir, "test-results")
        os.makedirs(results_dir, exist_ok=True)
        xml_content = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="com.example.FailingTest" tests="2" failures="1" errors="0" skipped="0" time="1.0">
  <testcase name="testPass" classname="com.example.FailingTest" time="0.5"/>
  <testcase name="testFail" classname="com.example.FailingTest" time="0.5">
    <failure message="AssertionError: Expected true but was false"/>
  </testcase>
</testsuite>
"""
        with open(os.path.join(results_dir, "TEST-FailingTest.xml"), "w") as f:
            f.write(xml_content)

        summary = collect_unit_test_summary(
            self.test_dir, self.tag, results_dir=results_dir
        )
        self.assertTrue(summary["available"])
        self.assertEqual(summary["total_tests"], 2)
        self.assertEqual(summary["failed_tests"], 1)
        self.assertEqual(len(summary["failed_cases"]), 1)
        self.assertEqual(summary["failed_cases"][0]["name"], "testFail")
        self.assertIn("Unit test failures", summary["deviations"][0])

    def test_collect_unit_test_summary_from_zip(self):
        """TST-PRO-074.2: Parse JUnit XML from versioned zip archive."""
        archive_path = os.path.join(self.test_dir, f"junit-test-results-{self.tag}.zip")
        xml_content = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="com.example.ArchiveTest" tests="3" failures="0" errors="0" skipped="0" time="0.75">
  <testcase name="testA" classname="com.example.ArchiveTest" time="0.25"/>
  <testcase name="testB" classname="com.example.ArchiveTest" time="0.25"/>
  <testcase name="testC" classname="com.example.ArchiveTest" time="0.25"/>
</testsuite>
"""
        with zipfile.ZipFile(archive_path, "w") as z:
            z.writestr("test-results/TEST-ArchiveTest.xml", xml_content)

        summary = collect_unit_test_summary(
            self.test_dir, self.tag, results_dir=os.path.join(self.test_dir, "nonexistent"), archive_path=archive_path
        )
        self.assertTrue(summary["available"])
        self.assertEqual(summary["total_tests"], 3)
        self.assertEqual(summary["passed_tests"], 3)
        self.assertEqual(len(summary["deviations"]), 0)

    def test_collect_unit_test_summary_missing(self):
        """TST-PRO-074.2: Flag deviation when unit test evidence is absent."""
        summary = collect_unit_test_summary(
            self.test_dir, self.tag, results_dir=os.path.join(self.test_dir, "nonexistent")
        )
        self.assertFalse(summary["available"])
        self.assertIn("Unit test evidence missing", summary["deviations"][0])

    def test_collect_coverage_summary_threshold_detection(self):
        """TST-PRO-074.3: Evaluate coverage and detect threshold violations."""
        mock_report = {
            "summary": {
                "total_reqs": 100,
                "reqs_with_tst": 45,
                "req_tst_coverage_pct": 45.0,
                "total_tsts": 100,
                "tsts_with_code": 60,
                "tst_code_coverage_pct": 60.0,
                "code_tags_without_spec": 0,
                "bidirectional_coverage_pct": 40.0,
            },
        }
        mock_diag = ["FAIL: REQ-to-TST coverage 45.00% is below minimum threshold 50.00%."]

        with patch("generate_release_verification_summary.calculate_traceability_coverage", return_value=mock_report), \
             patch("generate_release_verification_summary.verify_coverage_thresholds", return_value=(False, mock_diag)):
            cov_summary = collect_coverage_summary(
                self.test_dir, min_req_tst_coverage=50.0
            )
            self.assertTrue(cov_summary["available"])
            self.assertFalse(cov_summary["gate_passed"])
            self.assertTrue(any("threshold violation" in d for d in cov_summary["deviations"]))

    def test_collect_coverage_summary_subprocess_fallback(self):
        """TST-PRO-074.3: Verify fallback to subprocess when direct module invocation fails."""
        mock_report = {
            "summary": {
                "total_reqs": 50,
                "reqs_with_tst": 25,
                "req_tst_coverage_pct": 50.0,
                "total_tsts": 50,
                "tsts_with_code": 25,
                "tst_code_coverage_pct": 50.0,
                "code_tags_without_spec": 0,
                "bidirectional_coverage_pct": 40.0,
            },
            "gate_result": {
                "passed": True,
                "diagnostics": ["PASS: OK"]
            }
        }
        with patch("generate_release_verification_summary.calculate_traceability_coverage", None), \
             patch("generate_release_verification_summary.subprocess.run") as mock_run:
            mock_run.return_value.stdout = json.dumps(mock_report)
            cov_summary = collect_coverage_summary(self.test_dir)
            self.assertTrue(cov_summary["available"])
            self.assertTrue(cov_summary["gate_passed"])
            self.assertEqual(len(cov_summary["deviations"]), 0)



    def test_collect_sys4_summary_legacy_informational(self):
        """TST-PRO-074.4 / TST-PRO-112.2: Parse optional legacy simulator JSON as non-blocking info."""
        rel_dir = os.path.join(self.test_dir, "docs", "releases", self.tag)
        os.makedirs(rel_dir, exist_ok=True)
        sys4_file = os.path.join(rel_dir, "system_integration_results.json")
        data = {
            "overall_status": "PASS",
            "total_test_cases": 6,
            "passed_test_cases": 6,
            "failed_test_cases": 0,
            "timestamp": "2026-11-12T10:00:00",
            "git_commit": "abcdef123",
            "test_results": {
                "SYS-INT-001": {"name": "BLE HRM Ingestion", "passed": True, "details": "PASS"},
                "SYS-INT-002": {"name": "BLE Cycling Power", "passed": True, "details": "PASS"},
            }
        }
        with open(sys4_file, "w") as f:
            json.dump(data, f)

        res = collect_sys4_summary(self.test_dir, self.tag)
        self.assertTrue(res["available"])
        self.assertFalse(res["blocking"])
        self.assertFalse(res["executes_android_app"])
        self.assertEqual(res["overall_status"], "PASS")
        self.assertEqual(res["passed_cases"], 6)
        self.assertEqual(len(res["deviations"]), 0)

    def test_collect_sys4_summary_real_apk_evidence_distinguished(self):
        """TST-PRO-140.4: Real APK SYS.4 JSON (executes_android_app=True) is recognized distinctly."""
        rel_dir = os.path.join(self.test_dir, "docs", "releases", self.tag)
        os.makedirs(rel_dir, exist_ok=True)
        sys4_file = os.path.join(rel_dir, "system_integration_results.json")
        data = {
            "classification": "sys4-apk-emulator-integration",
            "executes_android_app": True,
            "overall_status": "PASS",
            "total_test_cases": 6,
            "passed_test_cases": 6,
            "failed_test_cases": 0,
            "timestamp_utc": "2026-11-27T12:00:00Z",
            "git_commit": "1234567890abcdef",
            "test_results": {
                f"SYS-INT-{i:03d}": {"sys_if": f"SYS-IF-{i:02d}", "passed": True}
                for i in range(1, 7)
            },
        }
        with open(sys4_file, "w") as f:
            json.dump(data, f)

        res = collect_sys4_summary(self.test_dir, self.tag)
        self.assertTrue(res["available"])
        self.assertTrue(res["executes_android_app"])
        self.assertEqual(res["passed_cases"], 6)
        self.assertIn("Real APK SYS.4", res["note"])

    def test_render_markdown_summary_real_apk_sys4_vs_legacy_simulator(self):
        """TST-PRO-140.4: render_markdown_summary distinguishes real APK SYS.4 from legacy simulator records."""
        unit_stub = {"available": True, "passed_tests": 10, "total_tests": 10, "failed_tests": 0, "deviations": []}
        cov_stub = {
            "available": True,
            "summary": {
                "req_tst_coverage_pct": 100.0,
                "tst_code_coverage_pct": 95.0,
                "bidirectional_coverage_pct": 100.0,
            },
            "diagnostics": ["OK"],
            "deviations": [],
        }
        sys5_stub = {
            "available": True,
            "path": "docs/releases/V5.0.0/sys_verification_record.md",
            "overall_verdict": "PASS",
            "has_signoff": True,
            "has_po_attestation": True,
            "deviations": [],
            "cases": {},
        }

        real_sys4 = {
            "available": True,
            "blocking": False,
            "executes_android_app": True,
            "path": "docs/releases/V5.0.0/system_integration_results.json",
            "overall_status": "PASS",
            "total_cases": 6,
            "passed_cases": 6,
            "failed_cases": 0,
            "timestamp": "2026-11-27T12:25:32Z",
            "git_commit": "fd46badc",
            "target_device": {"serial": "emulator-5554", "model": "sdk_gphone64_x86_64", "android_version": "15", "api_level": "35"},
            "logcat_clean": True,
            "note": "Real APK SYS.4 system interface integration verification (SYS-INT-001..006).",
            "test_results": {
                "SYS-INT-001": {"sys_if": "SYS-IF-01", "name": "BLE GATT", "passed": True},
            },
            "deviations": [],
        }
        md_real = render_markdown_summary(
            self.tag, "fd46badc", unit_stub, cov_stub, real_sys4, sys5_stub, [], "PASS (READY FOR RELEASE)"
        )
        self.assertIn("[ PASS — APK SYS.4 ]", md_real)
        self.assertIn("System Interface Integration Verification Record (ASPICE SYS.4, REQ-PRO-140)", md_real)
        self.assertIn(real_sys4["note"], md_real)
        self.assertIn("emulator-5554", md_real)
        self.assertIn("| `SYS-INT-001` | `SYS-IF-01` | BLE GATT | [ PASS ] |", md_real)
        self.assertNotIn("INFO / SIMULATOR-ONLY", md_real)
        self.assertNotIn("[ SIMULATOR PASS ]", md_real)

        legacy_sys4 = {
            "available": True,
            "blocking": False,
            "executes_android_app": False,
            "path": "docs/releases/V5.0.0/system_integration_results.json",
            "overall_status": "PASS",
            "total_cases": 6,
            "passed_cases": 6,
            "failed_cases": 0,
            "timestamp": "2026-11-13T13:28:34",
            "git_commit": "9a3b72d9",
            "test_results": {
                "SYS-INT-001": {"name": "BLE HR Sim", "passed": True},
            },
            "deviations": [],
        }
        md_legacy = render_markdown_summary(
            self.tag, "9a3b72d9", unit_stub, cov_stub, legacy_sys4, sys5_stub, [], "PASS (READY FOR RELEASE)"
        )
        self.assertIn("[ INFO / SIMULATOR-ONLY ]", md_legacy)
        self.assertIn("[ SIMULATOR PASS ]", md_legacy)
        self.assertNotIn("[ PASS — APK SYS.4 ]", md_legacy)

    def test_collect_sys4_summary_legacy_failing_is_non_blocking(self):
        """TST-PRO-074.4 / TST-PRO-112.2: Legacy simulator JSON never acts as a blocking release gate."""
        rel_dir = os.path.join(self.test_dir, "docs", "releases", self.tag)
        os.makedirs(rel_dir, exist_ok=True)
        sys4_file = os.path.join(rel_dir, "system_integration_results.json")
        data = {
            "overall_status": "FAIL",
            "total_test_cases": 6,
            "passed_test_cases": 5,
            "failed_test_cases": 1,
            "test_results": {
                "SYS-INT-001": {"name": "BLE HRM Ingestion", "passed": False, "details": "Timeout"},
            }
        }
        with open(sys4_file, "w") as f:
            json.dump(data, f)

        res = collect_sys4_summary(self.test_dir, self.tag)
        self.assertTrue(res["available"])
        self.assertFalse(res["blocking"])
        self.assertEqual(res["overall_status"], "FAIL")
        self.assertEqual(len(res["deviations"]), 0)

    def test_collect_sys4_summary_missing_is_non_blocking(self):
        """TST-PRO-074.4 / TST-PRO-112.2: Missing system_integration_results.json raises zero deviations."""
        res = collect_sys4_summary(self.test_dir, self.tag)
        self.assertFalse(res["available"])
        self.assertFalse(res["blocking"])
        self.assertEqual(len(res["deviations"]), 0)

    def test_collect_sys5_summary_pass(self):
        """TST-PRO-074.4: Parse valid SYS.5 markdown sign-off record."""
        rel_dir = os.path.join(self.test_dir, "docs", "releases", self.tag)
        os.makedirs(rel_dir, exist_ok=True)
        sys5_file = os.path.join(rel_dir, "sys_verification_record.md")
        content = """# System Verification Sign-Off Record: Release V5.0.0

**Release Tag**: `V5.0.0`
**Overall Verdict**: **PASS**

## 2. Verification Test Results Matrix
| Test ID | Title | Traced Requirements | Environment | Result | Notes |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `SYS-VRF-001` | Multi-Sensor | `SYSREQ-TRK-001` | E2 | PASS | OK |
| `SYS-VRF-002` | RF Dropout | `SYSREQ-TRK-002` | E1 | PASS | OK |
| `SYS-VRF-003` | 1-Hz Sampling | `SYSREQ-TRK-003` | E4 | PASS | OK |
| `SYS-VRF-004` | GNSS Fusion | `SYSREQ-TRK-004` | E1 | PASS | OK |
| `SYS-VRF-005` | Battery | `SYSREQ-TRK-005` | E5 | PASS | OK |
| `SYS-VRF-006` | Radar Alert | `SYSREQ-TRK-006` | E2 | PASS | OK |
| `SYS-VRF-007` | FIT Export | `SYSREQ-DEX-001` | Storage | PASS | OK |
| `SYS-VRF-008` | Cloud Sync | `SYSREQ-DEX-003` | Cloud | PASS | OK |

## 4. Formal Sign-Off
* **Product Owner Physical Field Attestation**: PO Rainer Blind (Pixel 10 #66020DLCR002FL) Date: 2026-11-12
* **System Verification Engineer**: John Doe Date: 2026-11-12
* **Process Owner / Quality Gatekeeper**: Jane Smith Date: 2026-11-12
"""
        with open(sys5_file, "w") as f:
            f.write(content)

        res = collect_sys5_summary(self.test_dir, self.tag)
        self.assertTrue(res["available"])
        self.assertEqual(res["overall_verdict"], "PASS")
        self.assertTrue(res["has_signoff"])
        self.assertTrue(res["has_po_attestation"])
        self.assertEqual(len(res["deviations"]), 0)

    def test_collect_sys5_summary_synthetic_serials_blocked(self):
        """TST-PRO-098.1: Detect and block synthetic placeholder serial numbers (Finding K1)."""
        rel_dir = os.path.join(self.test_dir, "docs", "releases", self.tag)
        os.makedirs(rel_dir, exist_ok=True)
        sys5_file = os.path.join(rel_dir, "sys_verification_record.md")
        content = """# System Verification Sign-Off Record: Release V5.0.0
**Release Tag**: `V5.0.0`
**Overall Verdict**: **PASS**

## 1. Hardware Log
* **Primary Phone**: Google Pixel 8 (Serial: `P8-REF-2024-001`)
* **Secondary Phone**: Google Pixel 6 (Serial: `P6-REF-2022-044`)

## 2. Verification Test Results Matrix
| Test ID | Title | Traced Requirements | Environment | Result | Notes |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `SYS-VRF-001` | Multi-Sensor | `SYSREQ-TRK-001` | E2 | PASS | OK |
| `SYS-VRF-002` | RF Dropout | `SYSREQ-TRK-002` | E1 | PASS | OK |
| `SYS-VRF-003` | 1-Hz Sampling | `SYSREQ-TRK-003` | E4 | PASS | OK |
| `SYS-VRF-004` | GNSS Fusion | `SYSREQ-TRK-004` | E1 | PASS | OK |
| `SYS-VRF-005` | Battery | `SYSREQ-TRK-005` | E5 | PASS | OK |
| `SYS-VRF-006` | Radar Alert | `SYSREQ-TRK-006` | E2 | PASS | OK |
| `SYS-VRF-007` | FIT Export | `SYSREQ-DEX-001` | Storage | PASS | OK |
| `SYS-VRF-008` | Cloud Sync | `SYSREQ-DEX-003` | Cloud | PASS | OK |

## 4. Formal Sign-Off
* **Product Owner Physical Field Attestation**: PO Attested Date: 2026-11-12
* **System Verification Engineer**: John Doe Date: 2026-11-12
* **Process Owner / Quality Gatekeeper**: Jane Smith Date: 2026-11-12
"""
        with open(sys5_file, "w") as f:
            f.write(content)

        res = collect_sys5_summary(self.test_dir, self.tag)
        self.assertTrue(res["available"])
        self.assertTrue(any("synthetic placeholder serial numbers" in d for d in res["deviations"]))

    def test_collect_sys5_summary_missing_po_attestation_blocked(self):
        """TST-PRO-098.2: Block release when human PO attestation is missing or pending."""
        rel_dir = os.path.join(self.test_dir, "docs", "releases", self.tag)
        os.makedirs(rel_dir, exist_ok=True)
        sys5_file = os.path.join(rel_dir, "sys_verification_record.md")
        # Missing PO attestation
        content = """# System Verification Sign-Off Record: Release V5.0.0
**Release Tag**: `V5.0.0`
**Overall Verdict**: **PASS**

## 2. Verification Test Results Matrix
| `SYS-VRF-001` | Multi-Sensor | `SYSREQ-TRK-001` | E2 | PASS | OK |
| `SYS-VRF-002` | RF Dropout | `SYSREQ-TRK-002` | E1 | PASS | OK |
| `SYS-VRF-003` | 1-Hz Sampling | `SYSREQ-TRK-003` | E4 | PASS | OK |
| `SYS-VRF-004` | GNSS Fusion | `SYSREQ-TRK-004` | E1 | PASS | OK |
| `SYS-VRF-005` | Battery | `SYSREQ-TRK-005` | E5 | PASS | OK |
| `SYS-VRF-006` | Radar Alert | `SYSREQ-TRK-006` | E2 | PASS | OK |
| `SYS-VRF-007` | FIT Export | `SYSREQ-DEX-001` | Storage | PASS | OK |
| `SYS-VRF-008` | Cloud Sync | `SYSREQ-DEX-003` | Cloud | PASS | OK |

## 4. Formal Sign-Off
* **System Verification Engineer**: John Doe Date: 2026-11-12
* **Process Owner / Quality Gatekeeper**: Jane Smith Date: 2026-11-12
"""
        with open(sys5_file, "w") as f:
            f.write(content)

        res = collect_sys5_summary(self.test_dir, self.tag)
        self.assertTrue(res["available"])
        self.assertFalse(res["has_po_attestation"])
        self.assertTrue(any("human PO attestation section missing" in d for d in res["deviations"]))

        # Pending PO attestation placeholder
        content_pending = content.replace(
            "## 4. Formal Sign-Off",
            "## 4. Formal Sign-Off\n* **Product Owner Physical Field Attestation**: [AWAITING PO SIGN-OFF]",
        )
        with open(sys5_file, "w") as f:
            f.write(content_pending)

        res_pending = collect_sys5_summary(self.test_dir, self.tag)
        self.assertFalse(res_pending["has_po_attestation"])
        self.assertTrue(any("human PO attestation pending" in d for d in res_pending["deviations"]))

    def test_collect_sys5_summary_placeholders(self):
        """TST-PRO-074.4: Detect unedited placeholder template in SYS.5 record."""
        rel_dir = os.path.join(self.test_dir, "docs", "releases", self.tag)
        os.makedirs(rel_dir, exist_ok=True)
        sys5_file = os.path.join(rel_dir, "sys_verification_record.md")
        content = """# System Verification Sign-Off Record: Release V5.0.0

**Overall Verdict**: **[ PASS / REVISION / FAIL ]**

## 2. Verification Test Results Matrix
| Test ID | Title | Traced Requirements | Environment | Result | Notes |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `SYS-VRF-001` | Multi-Sensor | `SYSREQ-TRK-001` | E2 | [ PASS / FAIL ] | |

## 4. Formal Sign-Off
* **System Verification Engineer**: ___________________________ Date: ____________
* **Process Owner / Quality Gatekeeper**: _____________________ Date: ____________
"""
        with open(sys5_file, "w") as f:
            f.write(content)

        res = collect_sys5_summary(self.test_dir, self.tag)
        self.assertTrue(res["available"])
        self.assertTrue(any("SYS.5 overall verdict unapproved" in d for d in res["deviations"]))
        self.assertTrue(any("SYS.5 formal sign-off incomplete" in d for d in res["deviations"]))

    def test_compile_deviations_status(self):
        """TST-PRO-074.5: Compile deviations and set overall status."""
        # 1. Clean run -> PASS
        u1 = {"deviations": []}
        c1 = {"deviations": []}
        s4_1 = {"deviations": []}
        s5_1 = {"deviations": []}
        devs, status = compile_deviations(u1, c1, s4_1, s5_1)
        self.assertEqual(len(devs), 0)
        self.assertEqual(status, "PASS (READY FOR RELEASE)")

        # 2. Deviations present -> BLOCKED
        u2 = {"deviations": ["Test failure"]}
        devs, status = compile_deviations(u2, c1, s4_1, s5_1)
        self.assertEqual(len(devs), 1)
        self.assertEqual(status, "BLOCKED / REQUIRES HUMAN APPROVAL")

    def test_render_markdown_and_end_to_end(self):
        """TST-PRO-074.5 / TST-PRO-112.2: End-to-end summary passes without system_integration_results.json."""
        rel_dir = os.path.join(self.test_dir, "docs", "releases", self.tag)
        os.makedirs(rel_dir, exist_ok=True)

        # Create valid SYS.5 (no system_integration_results.json required)
        with open(os.path.join(rel_dir, "sys_verification_record.md"), "w") as f:
            f.write("""# Record
**Overall Verdict**: **PASS**
| `SYS-VRF-001` | T1 | R1 | Env | PASS | Notes |
| `SYS-VRF-002` | T2 | R2 | Env | PASS | Notes |
| `SYS-VRF-003` | T3 | R3 | Env | PASS | Notes |
| `SYS-VRF-004` | T4 | R4 | Env | PASS | Notes |
| `SYS-VRF-005` | T5 | R5 | Env | PASS | Notes |
| `SYS-VRF-006` | T6 | R6 | Env | PASS | Notes |
| `SYS-VRF-007` | T7 | R7 | Env | PASS | Notes |
| `SYS-VRF-008` | T8 | R8 | Env | PASS | Notes |
* **Product Owner Physical Field Attestation**: PO Lead Date: 2026-11-12
* **System Verification Engineer**: QA Lead Date: 2026-11-12
* **Process Owner / Quality Gatekeeper**: Lead Date: 2026-11-12
""")

        # Create valid unit test results
        test_res_dir = os.path.join(self.test_dir, "app", "build", "test-results", "testDebugUnitTest")
        os.makedirs(test_res_dir, exist_ok=True)
        with open(os.path.join(test_res_dir, "TEST-A.xml"), "w") as f:
            f.write('<testsuite name="A" tests="10" failures="0" errors="0" skipped="0" time="1.0"/>')

        out_file = os.path.join(rel_dir, "verification_summary.md")
        generated_path, passed = generate_release_verification_summary(
            tag=self.tag,
            commit_sha="fedcba987654",
            out_path=out_file,
            repo_root=self.test_dir,
            test_results_dir=test_res_dir,
        )

        self.assertEqual(generated_path, out_file)
        self.assertTrue(os.path.isfile(out_file))

        with open(out_file, "r") as f:
            content = f.read()

        self.assertIn(f"Release Verification Summary: Release {self.tag}", content)
        self.assertIn("fedcba987654", content)
        self.assertIn("Executive Verification Dashboard", content)
        self.assertIn("Unit & Regression Testing Evidence", content)
        self.assertIn("Bidirectional Requirement & Test Traceability Matrix", content)
        self.assertIn("Legacy Simulator Self-Test Record (Informational / Non-Gating, REQ-PRO-112)", content)
        self.assertIn("[ INFO / NON-GATING ]", content)
        self.assertIn("System Verification Protocol Sign-Off Summary", content)
        self.assertIn("Deviations Requiring Human Approval", content)

    def test_normalize_release_tag_canonical_and_existing_override(self):
        """TST-PRO-074.1: Normalize V<ver>__<code> tags while respecting explicit existing raw dossier dirs."""
        self.assertEqual(
            normalize_release_tag("V5.0.0__273", repo_root=self.test_dir),
            ("V5.0.0__273", "V5.0.0", "273"),
        )
        self.assertEqual(
            normalize_release_tag("V5.0.0", repo_root=self.test_dir),
            ("V5.0.0", "V5.0.0", None),
        )
        raw_dir = os.path.join(self.test_dir, "docs", "releases", "V5.0.0__273")
        os.makedirs(raw_dir, exist_ok=True)
        self.assertEqual(
            normalize_release_tag("V5.0.0__273", repo_root=self.test_dir),
            ("V5.0.0__273", "V5.0.0__273", "273"),
        )

    def test_collect_unit_test_summary_raw_tag_zip_priority_and_fallback(self):
        """TST-PRO-074.2: Check raw-tag JUnit archive first, then fall back to dossier-tag archive."""
        evidence_dir = os.path.join(self.test_dir, "build-evidence")
        os.makedirs(evidence_dir, exist_ok=True)
        missing_dir = os.path.join(self.test_dir, "nonexistent")

        fallback_zip = os.path.join(evidence_dir, "junit-test-results-V5.0.0.zip")
        with zipfile.ZipFile(fallback_zip, "w") as z:
            z.writestr("TEST-Fallback.xml", '<testsuite name="F" tests="2" failures="0" errors="0" skipped="0" time="0.2"/>')

        res_fallback = collect_unit_test_summary(
            self.test_dir, "V5.0.0__273", results_dir=missing_dir, dossier_tag="V5.0.0"
        )
        self.assertTrue(res_fallback["available"])
        self.assertEqual(res_fallback["total_tests"], 2)

        raw_zip = os.path.join(evidence_dir, "junit-test-results-V5.0.0__273.zip")
        with zipfile.ZipFile(raw_zip, "w") as z:
            z.writestr("TEST-Raw.xml", '<testsuite name="R" tests="4" failures="0" errors="0" skipped="0" time="0.4"/>')

        res_raw = collect_unit_test_summary(
            self.test_dir, "V5.0.0__273", results_dir=missing_dir, dossier_tag="V5.0.0"
        )
        self.assertTrue(res_raw["available"])
        self.assertEqual(res_raw["total_tests"], 4)

    def test_collect_coverage_summary_error_prefix_and_cat3_cat4_keys(self):
        """TST-PRO-074.3: Catch ERROR: Gate violated: diagnostics, fallback on gate_ok=False, and read exact cat3/cat4 keys."""
        mock_report = {
            "summary": {
                "total_reqs": 100,
                "reqs_with_tst": 80,
                "req_tst_coverage_pct": 80.0,
                "total_tsts": 100,
                "tsts_with_code": 70,
                "tst_code_coverage_pct": 70.0,
                "total_code_tsts": 75,
                "code_tags_with_spec": 70,
                "code_tags_without_spec": 5,
                "code_spec_match_pct": 93.33,
                "tsts_cited_back": 88,
                "bidirectional_coverage_pct": 88.0,
            },
            "category_1_reqs_without_tst": {"gap_count": 20, "gap_items": ["REQ-X"]},
            "category_2_tsts_without_code": {"gap_count": 30, "gap_items": ["TST-X"]},
            "category_3_code_tags_without_spec": {"gap_count": 5, "gap_items": ["TST-ORPHAN"]},
            "category_4_tsts_not_cited_back": {"gap_count": 12, "gap_items": ["TST-UNBACKED"]},
        }
        error_diag = ["ERROR: Gate violated: REQ-TST coverage 80.00% is below threshold 90.00%."]

        with patch("generate_release_verification_summary.calculate_traceability_coverage", return_value=mock_report), \
             patch("generate_release_verification_summary.verify_coverage_thresholds", return_value=(False, error_diag)):
            cov = collect_coverage_summary(self.test_dir, min_req_tst_coverage=90.0)
            self.assertTrue(cov["available"])
            self.assertFalse(cov["gate_passed"])
            self.assertEqual(cov["categories"]["cat3"]["gap_count"], 5)
            self.assertEqual(cov["categories"]["cat4"]["gap_count"], 12)
            self.assertTrue(any("ERROR: Gate violated:" in d for d in cov["deviations"]))

        # Even if verify_coverage_thresholds returns empty/unprefixed diagnostics with gate_ok=False, never pass silently
        with patch("generate_release_verification_summary.calculate_traceability_coverage", return_value=mock_report), \
             patch("generate_release_verification_summary.verify_coverage_thresholds", return_value=(False, [])):
            cov_fallback = collect_coverage_summary(self.test_dir, min_req_tst_coverage=90.0)
            self.assertFalse(cov_fallback["gate_passed"])
            self.assertEqual(len(cov_fallback["deviations"]), 1)

    def test_collect_coverage_summary_subprocess_nonzero_json(self):
        """TST-PRO-074.3: Subprocess fallback parses stdout JSON even when exit code is 1 on threshold breach."""
        mock_report = {
            "summary": {
                "total_reqs": 50,
                "reqs_with_tst": 20,
                "req_tst_coverage_pct": 40.0,
                "total_tsts": 50,
                "tsts_with_code": 25,
                "tst_code_coverage_pct": 50.0,
                "code_tags_without_spec": 3,
                "bidirectional_coverage_pct": 40.0,
            },
            "category_3_code_tags_without_spec": {"gap_count": 3, "gap_items": ["TST-999"]},
            "category_4_tsts_not_cited_back": {"gap_count": 7, "gap_items": ["TST-888"]},
            "gate_result": {
                "passed": False,
                "diagnostics": ["ERROR: Gate violated: REQ-TST coverage 40.00% is below threshold 50.00%."],
            },
        }
        with patch("generate_release_verification_summary.calculate_traceability_coverage", None), \
             patch("generate_release_verification_summary.subprocess.run") as mock_run:
            mock_run.return_value.returncode = 1
            mock_run.return_value.stdout = json.dumps(mock_report)
            mock_run.return_value.stderr = ""
            cov = collect_coverage_summary(self.test_dir, min_req_tst_coverage=50.0)
            self.assertTrue(cov["available"])
            self.assertFalse(cov["gate_passed"])
            self.assertEqual(cov["categories"]["cat3"]["gap_count"], 3)
            self.assertEqual(cov["categories"]["cat4"]["gap_count"], 7)
            self.assertTrue(any("ERROR: Gate violated:" in d for d in cov["deviations"]))

    def test_end_to_end_canonical_tag_and_error_gate_exit_code(self):
        """TST-PRO-074.1 / TST-PRO-074.4 / TST-PRO-074.5: Canonical V5.0.0__273 resolves V5.0.0 dossier and blocks on ERROR gate."""
        rel_dir = os.path.join(self.test_dir, "docs", "releases", "V5.0.0")
        os.makedirs(rel_dir, exist_ok=True)
        with open(os.path.join(rel_dir, "sys_verification_record.md"), "w") as f:
            f.write("""# Record
**Overall Verdict**: **PASS**
| `SYS-VRF-001` | T1 | R1 | Env | PASS | Notes |
| `SYS-VRF-002` | T2 | R2 | Env | PASS | Notes |
| `SYS-VRF-003` | T3 | R3 | Env | PASS | Notes |
| `SYS-VRF-004` | T4 | R4 | Env | PASS | Notes |
| `SYS-VRF-005` | T5 | R5 | Env | PASS | Notes |
| `SYS-VRF-006` | T6 | R6 | Env | PASS | Notes |
| `SYS-VRF-007` | T7 | R7 | Env | PASS | Notes |
| `SYS-VRF-008` | T8 | R8 | Env | PASS | Notes |
* **Product Owner Physical Field Attestation**: PO Lead Date: 2026-11-12
* **System Verification Engineer**: QA Lead Date: 2026-11-12
* **Process Owner / Quality Gatekeeper**: Lead Date: 2026-11-12
""")

        evidence_dir = os.path.join(self.test_dir, "build-evidence")
        os.makedirs(evidence_dir, exist_ok=True)
        with zipfile.ZipFile(os.path.join(evidence_dir, "junit-test-results-V5.0.0__273.zip"), "w") as z:
            z.writestr("TEST-A.xml", '<testsuite name="A" tests="10" failures="0" errors="0" skipped="0" time="1.0"/>')

        passing_report = {
            "summary": {"req_tst_coverage_pct": 100.0, "tst_code_coverage_pct": 100.0, "code_tags_without_spec": 0, "bidirectional_coverage_pct": 100.0},
            "category_1_reqs_without_tst": {"gap_count": 0},
            "category_2_tsts_without_code": {"gap_count": 0},
            "category_3_code_tags_without_spec": {"gap_count": 0},
            "category_4_tsts_not_cited_back": {"gap_count": 0},
        }
        with patch("generate_release_verification_summary.calculate_traceability_coverage", return_value=passing_report), \
             patch("generate_release_verification_summary.verify_coverage_thresholds", return_value=(True, ["PASS: OK"])):
            rc = main(["--tag", "V5.0.0__273", "--commit", "deadbeef", "--repo-root", self.test_dir, "--fail-on-deviations"])
            self.assertEqual(rc, 0)

        out_file = os.path.join(rel_dir, "verification_summary.md")
        self.assertTrue(os.path.isfile(out_file))
        self.assertFalse(os.path.exists(os.path.join(self.test_dir, "docs", "releases", "V5.0.0__273")))
        with open(out_file, "r") as f:
            content = f.read()
        self.assertIn("**Release Tag**: `V5.0.0__273`", content)
        self.assertIn("**Version Code**: `273`", content)
        self.assertIn("**Release Dossier**: `docs/releases/V5.0.0/`", content)
        self.assertIn("PASS (READY FOR RELEASE)", content)
        self.assertIn("Production release is approved for distribution.", content)
        self.assertNotIn("Release candidate", content)

        # Now simulate ERROR: Gate violated: and verify non-zero exit + BLOCKED
        with patch("generate_release_verification_summary.calculate_traceability_coverage", return_value=passing_report), \
             patch("generate_release_verification_summary.verify_coverage_thresholds", return_value=(False, ["ERROR: Gate violated: below threshold"])):
            rc_fail = main(["--tag", "V5.0.0__273", "--commit", "deadbeef", "--repo-root", self.test_dir, "--fail-on-deviations"])
            self.assertEqual(rc_fail, 1)
        with open(out_file, "r") as f:
            blocked_content = f.read()
        self.assertIn("BLOCKED / REQUIRES HUMAN APPROVAL", blocked_content)
        self.assertIn("production release tag creation and Google Play Store distribution are **BLOCKED**", blocked_content)
        self.assertNotIn("release candidate", blocked_content.lower())
        self.assertIn("ERROR: Gate violated: below threshold", blocked_content)

    def test_collect_sys5_summary_awaiting_and_pending_qa_signoff_blocked(self):
        """TST-PRO-074.4 / ATT-9495 (K1-R): Reject [AWAITING...] and [PENDING...] QA sign-off placeholders."""
        rel_dir = os.path.join(self.test_dir, "docs", "releases", self.tag)
        os.makedirs(rel_dir, exist_ok=True)
        sys5_file = os.path.join(rel_dir, "sys_verification_record.md")

        base_header = """# System Verification Sign-Off Record: Release V5.0.0
**Overall Verdict**: **PASS**
| `SYS-VRF-001` | T1 | R1 | Env | PASS | OK |
| `SYS-VRF-002` | T2 | R2 | Env | PASS | OK |
| `SYS-VRF-003` | T3 | R3 | Env | PASS | OK |
| `SYS-VRF-004` | T4 | R4 | Env | PASS | OK |
| `SYS-VRF-005` | T5 | R5 | Env | PASS | OK |
| `SYS-VRF-006` | T6 | R6 | Env | PASS | OK |
| `SYS-VRF-007` | T7 | R7 | Env | PASS | OK |
| `SYS-VRF-008` | T8 | R8 | Env | PASS | OK |
* **Product Owner Physical Field Attestation**: Rainer Blind Date: 2026-11-27
"""

        cases = [
            (
                "awaiting_verification_and_gatekeeper",
                "* **System Verification Engineer**: `[AWAITING VERIFICATION]` Date: `[AWAITING SIGN-OFF]`\n"
                "* **Process Owner / Quality Gatekeeper**: `[AWAITING GATEKEEPER APPROVAL]` Date: `[AWAITING SIGN-OFF]`\n",
            ),
            (
                "pending_uppercase",
                "* **System Verification Engineer**: `[PENDING]` Date: `2026-11-27`\n"
                "* **Process Owner / Quality Gatekeeper**: Jane Smith Date: `2026-11-27`\n",
            ),
            (
                "pending_lowercase",
                "* **System Verification Engineer**: John Doe Date: `2026-11-27`\n"
                "* **Process Owner / Quality Gatekeeper**: `[pending gatekeeper review]` Date: `[pending]`\n",
            ),
            (
                "blank_signer_and_date",
                "* **System Verification Engineer**:   Date:   \n"
                "* **Process Owner / Quality Gatekeeper**: Jane Smith Date: 2026-11-27\n",
            ),
            (
                "short_underscores",
                "* **System Verification Engineer**: ____ Date: ____\n"
                "* **Process Owner / Quality Gatekeeper**: Jane Smith Date: 2026-11-27\n",
            ),
            (
                "missing_date_label",
                "* **System Verification Engineer**: John Doe\n"
                "* **Process Owner / Quality Gatekeeper**: Jane Smith Date: 2026-11-27\n",
            ),
            (
                "template_tokens",
                "* **System Verification Engineer**: <NAME> Date: YYYY-MM-DD\n"
                "* **Process Owner / Quality Gatekeeper**: Jane Smith Date: 2026-11-27\n",
            ),
            (
                "duplicate_single_role_missing_gatekeeper",
                "* **System Verification Engineer**: John Doe Date: 2026-11-27\n"
                "* **System Verification Engineer**: Jane Smith Date: 2026-11-27\n",
            ),
        ]

        for label, signoff_block in cases:
            with self.subTest(case=label):
                with open(sys5_file, "w") as f:
                    f.write(base_header + signoff_block)
                res = collect_sys5_summary(self.test_dir, self.tag)
                self.assertTrue(res["available"])
                self.assertFalse(res["has_signoff"])
                self.assertTrue(
                    any("SYS.5 formal sign-off" in d for d in res["deviations"]),
                    f"Expected open deviation for {label}, got {res['deviations']}",
                )

        # Genuine signed QA sign-offs must still yield has_signoff=True
        with open(sys5_file, "w") as f:
            f.write(
                base_header
                + "* **System Verification Engineer**: John Doe Date: 2026-11-27\n"
                + "* **Process Owner / Quality Gatekeeper**: Jane Smith Date: 2026-11-27\n"
            )
        res_signed = collect_sys5_summary(self.test_dir, self.tag)
        self.assertTrue(res_signed["has_signoff"])
        self.assertEqual(len(res_signed["deviations"]), 0)

    def test_check_release_gate_modes(self):
        """TST-PRO-074.5 / ATT-9495 (SWER-05): Enforce --check-release-gate on missing, PASS, blocked, and human-signed deviations."""
        # 1. Missing file -> FAIL
        ok_missing, msgs_missing = check_release_gate(self.test_dir, "V5.0.0__273")
        self.assertFalse(ok_missing)
        self.assertIn("does not exist", msgs_missing[0])
        self.assertEqual(main(["--tag", "V5.0.0__273", "--repo-root", self.test_dir, "--check-release-gate"]), 1)

        rel_dir = os.path.join(self.test_dir, "docs", "releases", "V5.0.0")
        os.makedirs(rel_dir, exist_ok=True)
        summary_file = os.path.join(rel_dir, "verification_summary.md")

        # 2. PASS summary -> PASS (and commit matching check)
        with open(summary_file, "w") as f:
            f.write(
                "# Release Verification Summary: Release V5.0.0__273\n"
                "**Baseline Commit**: `abcdef1234567890`\n"
                "**Overall Verification Status**: **PASS (READY FOR RELEASE)**\n"
            )
        self.assertEqual(main(["--tag", "V5.0.0__273", "--repo-root", self.test_dir, "--check-release-gate"]), 0)
        self.assertEqual(
            main(["--tag", "V5.0.0__273", "--commit", "abcdef12", "--repo-root", self.test_dir, "--check-release-gate"]),
            0,
        )
        self.assertEqual(
            main(["--tag", "V5.0.0__273", "--commit", "deadbeef", "--repo-root", self.test_dir, "--check-release-gate"]),
            1,
        )
        # 2a. Short/1-char commit prefix must be rejected (>=7 hex chars required)
        with open(summary_file, "w") as f:
            f.write(
                "# Release Verification Summary: Release V5.0.0__273\n"
                "**Baseline Commit**: `a`\n"
                "**Overall Verification Status**: **PASS (READY FOR RELEASE)**\n"
            )
        self.assertEqual(
            main(["--tag", "V5.0.0__273", "--commit", "abcdef123456", "--repo-root", self.test_dir, "--check-release-gate"]),
            1,
        )
        # Restore full SHA for subsequent checks
        with open(summary_file, "w") as f:
            f.write(
                "# Release Verification Summary: Release V5.0.0__273\n"
                "**Baseline Commit**: `abcdef1234567890`\n"
                "**Overall Verification Status**: **PASS (READY FOR RELEASE)**\n"
            )
        # 2b. --require-signed-deviations must reject a stale PASS summary
        self.assertEqual(
            main([
                "--tag", "V5.0.0__273", "--commit", "abcdef12", "--repo-root", self.test_dir,
                "--check-release-gate", "--require-signed-deviations",
            ]),
            1,
        )

        # 2c. PASS summary with unchecked [ ] **DEVIATION** -> FAIL
        with open(summary_file, "w") as f:
            f.write(
                "# Release Verification Summary: Release V5.0.0__273\n"
                "**Baseline Commit**: `abcdef1234567890`\n"
                "**Overall Verification Status**: **PASS (READY FOR RELEASE)**\n\n"
                "## 6. Deviations Requiring Human Approval\n"
                "- [ ] **DEVIATION**: Unresolved discrepancy.\n"
            )
        self.assertEqual(main(["--tag", "V5.0.0__273", "--repo-root", self.test_dir, "--check-release-gate"]), 1)

        # 3. BLOCKED with unchecked deviations and blank Section 7 -> FAIL
        with open(summary_file, "w") as f:
            f.write(
                "# Release Verification Summary: Release V5.0.0\n"
                "**Baseline Commit**: `abcdef1234567890`\n"
                "**Overall Verification Status**: **BLOCKED / REQUIRES HUMAN APPROVAL**\n\n"
                "## 6. Deviations Requiring Human Approval\n"
                "- [ ] **DEVIATION**: SYS.5 overall verdict not PASS.\n\n"
                "## 7. Release Authorization & Audit Sign-Off\n"
                "* **Release Manager**: ___________________________ Date: ____________\n"
                "* **Quality Assurance Gatekeeper**: _______________ Date: ____________\n"
                "* **Process Owner (ASPICE Lead)**: ________________ Date: ____________\n"
            )
        ok_blocked, msgs_blocked = check_release_gate(self.test_dir, "V5.0.0")
        self.assertFalse(ok_blocked)
        self.assertIn("unapproved deviation", msgs_blocked[0])
        self.assertEqual(main(["--tag", "V5.0.0", "--repo-root", self.test_dir, "--check-release-gate"]), 1)

        # 4. BLOCKED with checked [x] deviation but Section 7 still blank / [AWAITING -> FAIL
        with open(summary_file, "w") as f:
            f.write(
                "# Release Verification Summary: Release V5.0.0\n"
                "**Baseline Commit**: `abcdef1234567890`\n"
                "**Overall Verification Status**: **BLOCKED / REQUIRES HUMAN APPROVAL**\n\n"
                "## 6. Deviations Requiring Human Approval\n"
                "- [x] **DEVIATION**: SYS.5 overall verdict not PASS.\n\n"
                "## 7. Release Authorization & Audit Sign-Off\n"
                "* **Release Manager**: Rainer Blind Date: 2026-11-27\n"
                "* **Quality Assurance Gatekeeper**: [AWAITING GATEKEEPER] Date: ____________\n"
                "* **Process Owner (ASPICE Lead)**: ________________ Date: ____________\n"
            )
        ok_unsigned, msgs_unsigned = check_release_gate(self.test_dir, "V5.0.0")
        self.assertFalse(ok_unsigned)
        self.assertIn("missing Section 7 human authorization sign-off", msgs_unsigned[0])

        # 5. BLOCKED with all deviations checked [x] AND genuine Section 7 human sign-offs -> PASS
        with open(summary_file, "w") as f:
            f.write(
                "# Release Verification Summary: Release V5.0.0\n"
                "**Baseline Commit**: `abcdef1234567890`\n"
                "**Overall Verification Status**: **BLOCKED / REQUIRES HUMAN APPROVAL**\n\n"
                "## 6. Deviations Requiring Human Approval\n"
                "- [x] **DEVIATION**: Known non-critical deviation approved for hotfix release.\n\n"
                "## 7. Release Authorization & Audit Sign-Off\n"
                "* **Release Manager**: Rainer Blind Date: 2026-11-27\n"
                "* **Quality Assurance Gatekeeper**: Jane Smith Date: 2026-11-27\n"
                "* **Process Owner (ASPICE Lead)**: ________________ Date: ____________\n"
            )
        ok_signed_dev, msgs_signed_dev = check_release_gate(self.test_dir, "V5.0.0")
        self.assertTrue(ok_signed_dev, f"Expected human-signed deviation to pass, got {msgs_signed_dev}")
        self.assertEqual(main(["--tag", "V5.0.0", "--repo-root", self.test_dir, "--check-release-gate"]), 0)
        self.assertEqual(
            main([
                "--tag", "V5.0.0", "--commit", "abcdef12", "--repo-root", self.test_dir,
                "--check-release-gate", "--require-signed-deviations",
            ]),
            0,
        )

        # 5b. Section 7 single-line role spoofing must be rejected
        with open(summary_file, "w") as f:
            f.write(
                "# Release Verification Summary: Release V5.0.0\n"
                "**Baseline Commit**: `abcdef1234567890`\n"
                "**Overall Verification Status**: **BLOCKED / REQUIRES HUMAN APPROVAL**\n\n"
                "## 6. Deviations Requiring Human Approval\n"
                "- [x] **DEVIATION**: Known non-critical deviation approved for hotfix release.\n\n"
                "## 7. Release Authorization & Audit Sign-Off\n"
                "* **Release Manager**: Rainer Blind (acting for Quality Assurance Gatekeeper) Date: 2026-11-27\n"
                "* **Quality Assurance Gatekeeper**: _______________ Date: ____________\n"
                "* **Process Owner (ASPICE Lead)**: ________________ Date: ____________\n"
            )
        ok_spoof, msgs_spoof = check_release_gate(self.test_dir, "V5.0.0")
        self.assertFalse(ok_spoof)
        self.assertIn("missing Section 7 human authorization sign-off", msgs_spoof[0])

    def test_check_release_gate_git_ancestor_docs_only_and_fresh_summary(self):
        """TST-PRO-074.5 / ATT-9495 (SWER-05): Ancestor commit with docs/releases/-only diff & --fresh-summary matching."""
        git_repo = tempfile.mkdtemp()
        try:
            def git(*args):
                return subprocess.check_output(
                    ["git", *args], cwd=git_repo, text=True, stderr=subprocess.STDOUT
                ).strip()

            git("init")
            git("config", "user.email", "ci@example.com")
            git("config", "user.name", "CI Test")

            app_dir = os.path.join(git_repo, "app")
            rel_dir = os.path.join(git_repo, "docs", "releases", "V5.0.0")
            os.makedirs(app_dir, exist_ok=True)
            os.makedirs(rel_dir, exist_ok=True)
            with open(os.path.join(app_dir, "Tracker.kt"), "w") as f:
                f.write("class Tracker\n")
            git("add", ".")
            git("commit", "-m", "Base commit C1")
            c1_sha = git("rev-parse", "HEAD")

            # Commit C2 adds signed verification_summary.md referencing C1 (only docs/releases/ touched)
            summary_file = os.path.join(rel_dir, "verification_summary.md")
            with open(summary_file, "w") as f:
                f.write(
                    "# Release Verification Summary: Release V5.0.0__273\n"
                    f"**Baseline Commit**: `{c1_sha}`\n"
                    "**Overall Verification Status**: **BLOCKED / REQUIRES HUMAN APPROVAL**\n\n"
                    "## 6. Deviations Requiring Human Approval\n"
                    "- [x] **DEVIATION**: SYS.5 human PO attestation pending.\n\n"
                    "## 7. Release Authorization & Audit Sign-Off\n"
                    "* **Release Manager**: Rainer Blind Date: 2026-11-27\n"
                    "* **Quality Assurance Gatekeeper**: Jane Smith Date: 2026-11-27\n"
                    "* **Process Owner (ASPICE Lead)**: ________________ Date: ____________\n"
                )
            git("add", ".")
            git("commit", "-m", "Sign release summary C2")
            c2_sha = git("rev-parse", "HEAD")

            # Fresh summary matching the approved deviation passes on C2 despite C1 baseline
            fresh_ok = os.path.join(git_repo, "fresh_ok.md")
            with open(fresh_ok, "w") as f:
                f.write(
                    "## 6. Deviations Requiring Human Approval\n"
                    "- [ ] **DEVIATION**: SYS.5 human PO attestation pending.\n"
                )
            self.assertEqual(
                main([
                    "--tag", "V5.0.0__273", "--commit", c2_sha, "--repo-root", git_repo,
                    "--fresh-summary", fresh_ok, "--check-release-gate", "--require-signed-deviations",
                ]),
                0,
            )

            # Fresh summary with an extra unapproved deviation fails
            fresh_extra = os.path.join(git_repo, "fresh_extra.md")
            with open(fresh_extra, "w") as f:
                f.write(
                    "## 6. Deviations Requiring Human Approval\n"
                    "- [ ] **DEVIATION**: SYS.5 human PO attestation pending.\n"
                    "- [ ] **DEVIATION**: Unit test failures: 2 test(s) failed.\n"
                )
            ok_extra, msgs_extra = check_release_gate(
                git_repo, "V5.0.0__273", expected_commit=c2_sha,
                require_signed_deviations=True, fresh_summary_path=fresh_extra,
            )
            self.assertFalse(ok_extra)
            self.assertIn("fresh deviation(s) not covered by [x] approval", msgs_extra[0])

            # Commit C3 touches app/Tracker.kt -> must fail because non-docs/releases/ file changed after C1
            with open(os.path.join(app_dir, "Tracker.kt"), "w") as f:
                f.write("class Tracker { val changed = true }\n")
            git("add", ".")
            git("commit", "-m", "Modify app code C3")
            c3_sha = git("rev-parse", "HEAD")
            ok_code, msgs_code = check_release_gate(
                git_repo, "V5.0.0__273", expected_commit=c3_sha,
                require_signed_deviations=True, fresh_summary_path=fresh_ok,
            )
            self.assertFalse(ok_code)
            self.assertIn("non-release-dossier changes exist", msgs_code[0])
        finally:
            shutil.rmtree(git_repo, ignore_errors=True)


class TestV5SysVerificationReconciliation(unittest.TestCase):
    """ATT-10792 (Q51-05/Q51-06): REQ-PRO-170.1 / TST-PRO-170.1."""

    @tst("TST-PRO-170.1")
    def test_v5_dossier_sys5_and_verification_summary_reconciled(self):
        """TST-PRO-170.1 / ATT-10792: V5.0.0 sys_verification_record.md and verification_summary.md reconcile 1:1 across SYS-VRF-001..008 (8/8 PASS post-V5.0.0 GA)."""
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        sys5 = collect_sys5_summary(repo_root, "V5.0.0")
        self.assertTrue(sys5["available"])
        self.assertEqual(sys5["overall_verdict"], "PASS")
        self.assertTrue(sys5["has_po_attestation"])

        summary_path = os.path.join(repo_root, "docs", "releases", "V5.0.0", "verification_summary.md")
        with open(summary_path, "r", encoding="utf-8") as fh:
            summary_md = fh.read()
        for cid in (
            "SYS-VRF-001", "SYS-VRF-002", "SYS-VRF-003", "SYS-VRF-004",
            "SYS-VRF-005", "SYS-VRF-006", "SYS-VRF-007", "SYS-VRF-008",
        ):
            self.assertEqual(sys5["cases_found"].get(cid), "PASS", f"Expected {cid} PASS in V5.0.0 sys_verification_record.md")
            self.assertRegex(summary_md, rf"\|\s*`{cid}`\s*\|[^|\n]*\|\s*\[\s*PASS\s*\]\s*\|")
            self.assertNotIn(f"'{cid}' has result 'OPEN'", summary_md)

    @tst("TST-PRO-074.2")
    def test_collect_unit_test_summary_play_flavor_and_committed_json_fallback(self):
        """TST-PRO-074.2 / ATT-10796: Support testPlayDebugUnitTest and fail-closed docs/engineering/test_evidence JSON fallback."""
        with tempfile.TemporaryDirectory() as tmpdir:
            # 1. Flavor-qualified app/build/test-results/testPlayDebugUnitTest/ discovery
            play_dir = os.path.join(tmpdir, "app", "build", "test-results", "testPlayDebugUnitTest")
            os.makedirs(play_dir, exist_ok=True)
            with open(os.path.join(play_dir, "TEST-Play.xml"), "w", encoding="utf-8") as fh:
                fh.write('<testsuite name="P" tests="4" failures="0" errors="0" skipped="0" time="1.25"/>')
            res_play = collect_unit_test_summary(tmpdir, "V5.0.0")
            self.assertTrue(res_play["available"])
            self.assertEqual(res_play["total_tests"], 4)
            self.assertEqual(res_play["passed_tests"], 4)
            self.assertEqual(res_play["deviations"], [])

        with tempfile.TemporaryDirectory() as tmpdir:
            # 2. Committed weekly_*.json fallback (picks latest KW) when build/ and build-evidence/ absent
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            with open(os.path.join(ev_dir, "weekly_2026_KW50.json"), "w", encoding="utf-8") as fh:
                json.dump({"overall_result": "PASS", "unit_tests": {"total": 100, "passed": 100, "failures": 0, "errors": 0, "skipped": 0, "time": 10.0}}, fh)
            with open(os.path.join(ev_dir, "weekly_2026_KW51.json"), "w", encoding="utf-8") as fh:
                json.dump({
                    "commit": "abc1234",
                    "timestamp": "2026-12-20T10:47:39Z",
                    "overall_result": "PASS (reconciled)",
                    "unit_tests": {"total": 12146, "passed": 12146, "failures": 0, "errors": 0, "skipped": 0, "time": 10044.19},
                }, fh)
            res_wk = collect_unit_test_summary(tmpdir, "V5.0.0")
            self.assertTrue(res_wk["available"])
            self.assertEqual(res_wk["total_tests"], 12146)
            self.assertEqual(res_wk["passed_tests"], 12146)
            self.assertEqual(res_wk["archive_path"], os.path.join("docs", "engineering", "test_evidence", "weekly_2026_KW51.json"))
            self.assertEqual(res_wk["deviations"], [])

            # Tag-specific JSON takes precedence over weekly_*.json
            with open(os.path.join(ev_dir, "V5.0.0.json"), "w", encoding="utf-8") as fh:
                json.dump({"overall_result": "PASS", "unit_tests": {"total": 500, "passed": 500, "failures": 0, "errors": 0, "skipped": 0, "time": 42.0}}, fh)
            res_tag = collect_unit_test_summary(tmpdir, "V5.0.0")
            self.assertEqual(res_tag["total_tests"], 500)
            self.assertEqual(res_tag["archive_path"], os.path.join("docs", "engineering", "test_evidence", "V5.0.0.json"))

            # Fail-closed when committed JSON reports failure
            with open(os.path.join(ev_dir, "V5.0.0.json"), "w", encoding="utf-8") as fh:
                json.dump({"overall_result": "FAIL", "unit_tests": {"total": 500, "passed": 498, "failures": 2, "errors": 0, "skipped": 0, "time": 42.0}}, fh)
            res_fail = collect_unit_test_summary(tmpdir, "V5.0.0")
            self.assertTrue(res_fail["available"])
            self.assertEqual(res_fail["failed_tests"], 2)
            self.assertTrue(any("Unit test failures" in d for d in res_fail["deviations"]))

            # Fail-closed when committed JSON has total == 0
            with open(os.path.join(ev_dir, "V5.0.0.json"), "w", encoding="utf-8") as fh:
                json.dump({"overall_result": "UNKNOWN", "unit_tests": {"total": 0, "passed": 0, "failures": 0, "errors": 0, "skipped": 0, "time": 0.0}}, fh)
            res_zero = collect_unit_test_summary(tmpdir, "V5.0.0")
            self.assertFalse(res_zero["available"])
            self.assertTrue(any("Unit test evidence missing" in d for d in res_zero["deviations"]))


class TestATT11011NonJunitFailWording(unittest.TestCase):
    """ATT-11011 / TST-PRO-200.4: Non-JUnit FAIL deviation wording with 0 JUnit failures vs genuine JUnit failures."""

    @tst("TST-PRO-200.4")
    def test_non_junit_overall_fail_deviation_wording_and_causes(self):
        with tempfile.TemporaryDirectory() as tmp:
            ev_dir = os.path.join(tmp, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            ev_file = os.path.join(ev_dir, "weekly_2026_KW52.json")

            # 1. Top-level + nested non-JUnit causes with 0 JUnit failures -> fail-closed & truthful wording
            with open(ev_file, "w", encoding="utf-8") as fh:
                json.dump({
                    "overall_result": "FAIL",
                    "lint_status": "FAIL",
                    "lint_errors": 3,
                    "coverage": {"critical_floors_status": "FAIL"},
                    "instrumented_tests": {"failures": 1, "errors": 0},
                    "unit_tests": {"total": 12923, "passed": 12923, "failures": 0, "errors": 0, "skipped": 0, "time": 120.0},
                }, fh)
            res = collect_unit_test_summary(tmp, "V5.0.1")
            self.assertTrue(res["available"])
            self.assertEqual(res["failed_tests"], 0)
            self.assertEqual(len(res["deviations"]), 1)
            dev = res["deviations"][0]
            self.assertNotIn("0 test(s) failed", dev)
            self.assertIn("overall_result='FAIL'", dev)
            self.assertIn("0 JUnit failures", dev)
            self.assertIn("12923/12923 unit tests passed", dev)
            self.assertIn("lint_status=FAIL", dev)
            self.assertIn("lint_errors=3", dev)
            self.assertIn("critical_floors_status=FAIL", dev)
            self.assertIn("instrumented_tests_failures=1", dev)

            # End-to-end generate_release_verification_summary() -> render_markdown_summary() keeps unit_gate=FAIL (TST-PRO-200.4)
            out_md = os.path.join(tmp, "docs", "releases", "V5.0.1", "verification_summary.md")
            cov_ok = {"available": True, "summary": {"req_tst_coverage_pct": 100.0, "tst_code_coverage_pct": 100.0, "bidirectional_coverage_pct": 100.0}, "categories": {}, "gate_passed": True, "diagnostics": [], "deviations": []}
            sys5_ok = {"available": True, "path": "docs/releases/V5.0.1/sys_verification_record.md", "overall_verdict": "PASS", "has_signoff": True, "has_po_attestation": True, "cases_found": {}, "deviations": []}
            with patch("generate_release_verification_summary.collect_coverage_summary", return_value=cov_ok), \
                 patch("generate_release_verification_summary.collect_sys5_summary", return_value=sys5_ok):
                gen_path, all_passed = generate_release_verification_summary(tag="V5.0.1", commit_sha="abcdef123456", out_path=out_md, repo_root=tmp)
            self.assertFalse(all_passed)
            with open(gen_path, "r", encoding="utf-8") as mf:
                md_text = mf.read()
            self.assertIn("| 12923/12923 passed (0 failed) | [ FAIL ] |", md_text)
            self.assertIn(f"- [ ] **DEVIATION**: {dev}", md_text)
            self.assertNotIn("0 test(s) failed", md_text)

            # 2. Top-level critical_floors_status & instrumented_failures + bare FAIL without causes
            with open(ev_file, "w", encoding="utf-8") as fh:
                json.dump({
                    "overall_result": "FAIL",
                    "critical_floors_status": "FAIL",
                    "instrumented_failures": 2,
                    "unit_tests": {"total": 500, "passed": 500, "failures": 0, "errors": 0, "skipped": 0, "time": 10.0},
                }, fh)
            res_top = collect_unit_test_summary(tmp, "V5.0.1")
            self.assertIn("critical_floors_status=FAIL", res_top["deviations"][0])
            self.assertIn("instrumented_failures=2", res_top["deviations"][0])

            with open(ev_file, "w", encoding="utf-8") as fh:
                json.dump({
                    "overall_result": "FAIL",
                    "unit_tests": {"total": 500, "passed": 500, "failures": 0, "errors": 0, "skipped": 0, "time": 10.0},
                }, fh)
            res_bare = collect_unit_test_summary(tmp, "V5.0.1")
            self.assertIn("overall_result='FAIL' despite 0 JUnit failures", res_bare["deviations"][0])
            self.assertNotIn("0 test(s) failed", res_bare["deviations"][0])

            # 3. Genuine JUnit failures > 0 preserves exact legacy wording
            with open(ev_file, "w", encoding="utf-8") as fh:
                json.dump({
                    "overall_result": "FAIL",
                    "unit_tests": {"total": 500, "passed": 498, "failures": 2, "errors": 0, "skipped": 0, "time": 10.0},
                }, fh)
            res_ju = collect_unit_test_summary(tmp, "V5.0.1")
            self.assertEqual(res_ju["deviations"], ["Unit test failures: 2 test(s) failed out of 500 executed."])


if __name__ == "__main__":
    unittest.main()
