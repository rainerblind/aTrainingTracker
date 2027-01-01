#!/usr/bin/env python3
"""
tools/test_generate_test_evidence.py
Unit test suite for tools/generate_test_evidence.py (REQ-PRO-100 / TST-PRO-100).
"""

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(__file__))

try:
    from tools.generate_test_evidence import (
        CRITICAL_SUBSYSTEMS,
        GROUP_B_MANUAL_NFRS,
        classify_nfr_measurement_sanity,
        generate_test_evidence,
        get_git_commit,
        inspect_kover_error_log,
        parse_kover_xml_report,
        parse_nfr_measurements,
        render_markdown_evidence,
    )
    from tools.verify_requirement_governance import tst
except ImportError:
    from generate_test_evidence import (  # type: ignore
        CRITICAL_SUBSYSTEMS,
        GROUP_B_MANUAL_NFRS,
        classify_nfr_measurement_sanity,
        generate_test_evidence,
        get_git_commit,
        inspect_kover_error_log,
        parse_kover_xml_report,
        parse_nfr_measurements,
        render_markdown_evidence,
    )
    from verify_requirement_governance import tst  # type: ignore


class TestGenerateTestEvidence(unittest.TestCase):
    """
    TST-PRO-100: Unit test suite for test and coverage evidence generation (REQ-PRO-100).
    """

    def setUp(self):
        self.sample_kover_xml = """<?xml version="1.0" encoding="UTF-8"?>
<report name="reportDebug">
    <counter type="INSTRUCTION" missed="500" covered="1500"/>
    <counter type="LINE" missed="200" covered="800"/>
    <counter type="BRANCH" missed="100" covered="300"/>
    <package name="com/atrainingtracker/trainingtracker/tracker">
        <counter type="LINE" missed="40" covered="60"/>
        <counter type="BRANCH" missed="50" covered="50"/>
    </package>
    <package name="com/atrainingtracker/banalservice/filters">
        <counter type="LINE" missed="20" covered="80"/>
        <counter type="BRANCH" missed="30" covered="70"/>
    </package>
    <package name="com/atrainingtracker/banalservice/devices">
        <counter type="LINE" missed="30" covered="70"/>
        <counter type="BRANCH" missed="40" covered="60"/>
    </package>
    <package name="com/atrainingtracker/banalservice/sensor">
        <counter type="LINE" missed="10" covered="30"/>
        <counter type="BRANCH" missed="10" covered="30"/>
    </package>
</report>
"""

    def test_parse_kover_xml_report_with_metrics(self):
        """TST-PRO-100.3: Verify Kover XML parser extracts global and critical package metrics."""
        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False) as f:
            f.write(self.sample_kover_xml)
            tmp_path = f.name

        try:
            res = parse_kover_xml_report(tmp_path)
            self.assertTrue(res["measured"])
            self.assertEqual(res["global"]["line_percent"], 80.0)  # 800 / 1000
            self.assertEqual(res["global"]["branch_percent"], 75.0)  # 300 / 400

            crit = res["critical_packages"]
            self.assertIn("tracking", crit)
            self.assertIn("filters", crit)
            self.assertIn("sensors", crit)

            # Tracking: 60/100 = 60.0% LINE (floor 55.0 => PASS), 50/100 = 50.0% BRANCH (floor 45.0 => PASS)
            self.assertEqual(crit["tracking"]["line_percent"], 60.0)
            self.assertEqual(crit["tracking"]["line_status"], "PASS")
            self.assertEqual(crit["tracking"]["branch_percent"], 50.0)
            self.assertEqual(crit["tracking"]["branch_status"], "PASS")

            # Filters: 80/100 = 80.0% LINE (floor 70.0 => PASS), 70/100 = 70.0% BRANCH (floor 50.0 => PASS)
            self.assertEqual(crit["filters"]["line_percent"], 80.0)
            self.assertEqual(crit["filters"]["line_status"], "PASS")
            self.assertEqual(crit["filters"]["branch_percent"], 70.0)
            self.assertEqual(crit["filters"]["branch_status"], "PASS")

            # Sensors (devices + sensor aggregated):
            # LINE: (70+30)/(70+30 + 30+10) = 100/140 = 71.43% (floor 60.0 => PASS)
            # BRANCH: (60+30)/(60+30 + 40+10) = 90/140 = 64.29% (floor 50.0 => PASS)
            self.assertEqual(crit["sensors"]["line_percent"], 71.43)
            self.assertEqual(crit["sensors"]["line_status"], "PASS")
            self.assertEqual(crit["sensors"]["branch_percent"], 64.29)
            self.assertEqual(crit["sensors"]["branch_status"], "PASS")

            # ATT-10231 / REQ-GEO-004.4: physiology, geo, elevation registered in CRITICAL_SUBSYSTEMS
            for sub_id in ("physiology", "geo", "elevation"):
                self.assertIn(sub_id, crit)
                self.assertIn(sub_id, CRITICAL_SUBSYSTEMS)
            # ATT-10251 / REQ-GEO-005.4: segments, climbs registered in CRITICAL_SUBSYSTEMS
            for sub_id in ("segments", "climbs"):
                self.assertIn(sub_id, crit)
                self.assertIn(sub_id, CRITICAL_SUBSYSTEMS)
            # ATT-10947 / REQ-UI-2824.3: ui_map registered in CRITICAL_SUBSYSTEMS
            self.assertIn("ui_map", crit)
            self.assertIn("ui_map", CRITICAL_SUBSYSTEMS)
            # ATT-10140: database and database.hrv registered in CRITICAL_SUBSYSTEMS
            self.assertIn("database", crit)
            self.assertIn("database", CRITICAL_SUBSYSTEMS)
            self.assertEqual(
                CRITICAL_SUBSYSTEMS["database"]["packages"],
                [
                    "com.atrainingtracker.trainingtracker.database",
                    "com.atrainingtracker.trainingtracker.database.hrv",
                ],
            )
            # ATT-11040 / REQ-ARC-014.4: repositories registered in CRITICAL_SUBSYSTEMS
            self.assertIn("repositories", crit)
            self.assertIn("repositories", CRITICAL_SUBSYSTEMS)
            self.assertEqual(
                CRITICAL_SUBSYSTEMS["repositories"]["packages"],
                ["com.atrainingtracker.trainingtracker.repositories"],
            )
        finally:
            if os.path.exists(tmp_path):
                os.remove(tmp_path)

    def test_parse_kover_xml_report_tracks_database_and_hrv_without_double_counting(self):
        """ATT-10140: Verify Kover critical_packages aggregates database and database.hrv without double-counting."""
        xml = """<?xml version="1.0" ?>
<report name="Kover">
    <counter type="LINE" missed="20" covered="80"/>
    <counter type="BRANCH" missed="30" covered="70"/>
    <package name="com/atrainingtracker/trainingtracker/database">
        <counter type="LINE" missed="20" covered="80"/>
        <counter type="BRANCH" missed="40" covered="60"/>
    </package>
    <package name="com/atrainingtracker/trainingtracker/database/hrv">
        <counter type="LINE" missed="40" covered="60"/>
        <counter type="BRANCH" missed="60" covered="40"/>
    </package>
</report>
"""
        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False) as f:
            f.write(xml)
            tmp_path = f.name
        try:
            res = parse_kover_xml_report(tmp_path)
            self.assertTrue(res["measured"])
            crit = res["critical_packages"]
            self.assertIn("database", crit)
            # Exact combined totals (140/200 = 70.0% line, 100/200 = 50.0% branch);
            # double-counting database.hrv would wrongly yield 200/300 = 66.67% and 140/300 = 46.67%.
            self.assertEqual(crit["database"]["line_percent"], 70.0)
            self.assertEqual(crit["database"]["line_status"], "PASS")
            self.assertEqual(crit["database"]["branch_percent"], 50.0)
            self.assertEqual(crit["database"]["branch_status"], "PASS")
        finally:
            if os.path.exists(tmp_path):
                os.remove(tmp_path)

    @tst("TST-ARC-014.4")
    def test_parse_kover_xml_report_tracks_repositories_floor(self):
        """TST-ARC-014.4 (ATT-11040): Verify Kover critical_packages tracks repositories 65%/50% floor."""
        xml = """<?xml version="1.0" ?>
<report name="Kover">
    <counter type="LINE" missed="20" covered="80"/>
    <counter type="BRANCH" missed="30" covered="70"/>
    <package name="com/atrainingtracker/trainingtracker/repositories">
        <counter type="LINE" missed="30" covered="70"/>
        <counter type="BRANCH" missed="45" covered="55"/>
    </package>
</report>
"""
        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False) as f:
            f.write(xml)
            tmp_path = f.name
        try:
            res = parse_kover_xml_report(tmp_path)
            self.assertTrue(res["measured"])
            crit = res["critical_packages"]
            self.assertIn("repositories", crit)
            self.assertTrue(crit["repositories"]["matched"])
            self.assertEqual(crit["repositories"]["line_percent"], 70.0)
            self.assertEqual(crit["repositories"]["line_floor"], 65.0)
            self.assertEqual(crit["repositories"]["line_status"], "PASS")
            self.assertEqual(crit["repositories"]["branch_percent"], 55.0)
            self.assertEqual(crit["repositories"]["branch_floor"], 50.0)
            self.assertEqual(crit["repositories"]["branch_status"], "PASS")
        finally:
            if os.path.exists(tmp_path):
                os.remove(tmp_path)

        failing_xml = xml.replace('missed="30" covered="70"', 'missed="40" covered="60"').replace(
            'missed="45" covered="55"', 'missed="55" covered="45"'
        )
        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False) as f:
            f.write(failing_xml)
            fail_path = f.name
        try:
            res_fail = parse_kover_xml_report(fail_path)
            crit_fail = res_fail["critical_packages"]
            self.assertEqual(crit_fail["repositories"]["line_status"], "FAIL")
            self.assertEqual(crit_fail["repositories"]["branch_status"], "FAIL")
        finally:
            if os.path.exists(fail_path):
                os.remove(fail_path)

    def test_parse_kover_xml_report_tracks_segments_and_climbs_packages(self):
        """TST-GEO-005.4 (ATT-10251): Verify Kover critical_packages aggregates segments and climbs."""
        xml = """<?xml version="1.0" ?>
<report name="Kover">
    <counter type="LINE" missed="20" covered="80"/>
    <counter type="BRANCH" missed="30" covered="70"/>
    <package name="com/atrainingtracker/trainingtracker/segments">
        <counter type="LINE" missed="20" covered="80"/>
        <counter type="BRANCH" missed="35" covered="65"/>
    </package>
    <package name="com/atrainingtracker/trainingtracker/climbs">
        <counter type="LINE" missed="15" covered="85"/>
        <counter type="BRANCH" missed="30" covered="70"/>
    </package>
</report>
"""
        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False) as f:
            f.write(xml)
            tmp_path = f.name
        try:
            res = parse_kover_xml_report(tmp_path)
            self.assertTrue(res["measured"])
            crit = res["critical_packages"]
            self.assertEqual(crit["segments"]["line_percent"], 80.0)
            self.assertEqual(crit["segments"]["line_status"], "PASS")
            self.assertEqual(crit["segments"]["branch_percent"], 65.0)
            self.assertEqual(crit["segments"]["branch_status"], "PASS")
            self.assertEqual(crit["climbs"]["line_percent"], 85.0)
            self.assertEqual(crit["climbs"]["line_status"], "PASS")
            self.assertEqual(crit["climbs"]["branch_percent"], 70.0)
            self.assertEqual(crit["climbs"]["branch_status"], "PASS")
        finally:
            if os.path.exists(tmp_path):
                os.remove(tmp_path)

    def test_parse_kover_xml_report_tracks_ui_map_package_and_subpackages(self):
        """TST-UI-2824.3 (ATT-10947): Verify Kover critical_packages tracks ui_map line/branch floors."""
        xml = """<?xml version="1.0" ?>
<report name="Kover">
    <counter type="LINE" missed="20" covered="80"/>
    <counter type="BRANCH" missed="30" covered="70"/>
    <package name="com/atrainingtracker/trainingtracker/ui/map">
        <counter type="LINE" missed="16" covered="84"/>
        <counter type="BRANCH" missed="41" covered="59"/>
    </package>
    <package name="com/atrainingtracker/trainingtracker/ui/map/offline">
        <counter type="LINE" missed="20" covered="80"/>
        <counter type="BRANCH" missed="50" covered="50"/>
    </package>
</report>
"""
        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False) as f:
            f.write(xml)
            tmp_path = f.name
        try:
            res = parse_kover_xml_report(tmp_path)
            self.assertTrue(res["measured"])
            crit = res["critical_packages"]
            self.assertIn("ui_map", crit)
            self.assertEqual(crit["ui_map"]["packages"], ["com.atrainingtracker.trainingtracker.ui.map"])
            self.assertEqual(crit["ui_map"]["line_percent"], 82.0)
            self.assertEqual(crit["ui_map"]["line_floor"], 60.0)
            self.assertEqual(crit["ui_map"]["line_status"], "PASS")
            self.assertEqual(crit["ui_map"]["branch_percent"], 54.5)
            self.assertEqual(crit["ui_map"]["branch_floor"], 45.0)
            self.assertEqual(crit["ui_map"]["branch_status"], "PASS")
        finally:
            if os.path.exists(tmp_path):
                os.remove(tmp_path)

    def test_parse_kover_xml_report_tracks_physiology_geo_and_elevation_packages(self):
        """TST-GEO-004.4 (ATT-10231): Verify Kover critical_packages aggregates physiology, geo, and elevation."""
        xml = """<?xml version="1.0" ?>
<report name="Kover">
    <counter type="LINE" missed="20" covered="80"/>
    <counter type="BRANCH" missed="30" covered="70"/>
    <package name="com/atrainingtracker/trainingtracker/physiology">
        <counter type="LINE" missed="10" covered="90"/>
        <counter type="BRANCH" missed="20" covered="80"/>
    </package>
    <package name="com/atrainingtracker/trainingtracker/geo">
        <counter type="LINE" missed="15" covered="85"/>
        <counter type="BRANCH" missed="30" covered="70"/>
    </package>
    <package name="com/atrainingtracker/trainingtracker/elevation">
        <counter type="LINE" missed="25" covered="75"/>
        <counter type="BRANCH" missed="40" covered="60"/>
    </package>
</report>
"""
        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False) as f:
            f.write(xml)
            tmp_path = f.name
        try:
            res = parse_kover_xml_report(tmp_path)
            self.assertTrue(res["measured"])
            crit = res["critical_packages"]
            self.assertEqual(crit["physiology"]["line_percent"], 90.0)
            self.assertEqual(crit["physiology"]["line_status"], "PASS")
            self.assertEqual(crit["physiology"]["branch_percent"], 80.0)
            self.assertEqual(crit["physiology"]["branch_status"], "PASS")
            self.assertEqual(crit["geo"]["line_percent"], 85.0)
            self.assertEqual(crit["geo"]["line_status"], "PASS")
            self.assertEqual(crit["geo"]["branch_percent"], 70.0)
            self.assertEqual(crit["geo"]["branch_status"], "PASS")
            self.assertEqual(crit["elevation"]["line_percent"], 75.0)
            self.assertEqual(crit["elevation"]["line_status"], "PASS")
            self.assertEqual(crit["elevation"]["branch_percent"], 60.0)
            self.assertEqual(crit["elevation"]["branch_status"], "PASS")
        finally:
            if os.path.exists(tmp_path):
                os.remove(tmp_path)

    def test_parse_kover_xml_report_missing_file(self):
        """TST-PRO-100.3: Verify parser handles missing Kover XML gracefully without failure."""
        res = parse_kover_xml_report("/non/existent/path/reportDebug.xml")
        self.assertFalse(res["measured"])
        self.assertIn("not found", res["reason"])
        self.assertIsNone(res["global"]["line_percent"])
        self.assertEqual(res["critical_packages"], {})

    def test_parse_kover_xml_report_malformed_xml(self):
        """TST-PRO-100.3: Verify parser handles malformed XML gracefully."""
        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False) as f:
            f.write("<not>closed xml report")
            tmp_path = f.name

        try:
            res = parse_kover_xml_report(tmp_path)
            self.assertFalse(res["measured"])
            self.assertIn("Failed to parse", res["reason"])
        finally:
            if os.path.exists(tmp_path):
                os.remove(tmp_path)

    def test_render_markdown_evidence(self):
        """TST-PRO-100.1: Verify Markdown test evidence render structure and tables."""
        test_summary = {
            "total": 100,
            "passed": 98,
            "failures": 2,
            "errors": 0,
            "skipped": 0,
            "time": 4.5,
        }
        tst_results = {
            "TST-PRO-100": {"status": "PASS", "passing_cases": [{"name": "testA"}], "failing_cases": []},
            "TST-BUG-001": {"status": "FAIL", "passing_cases": [], "failing_cases": [{"name": "testB"}]},
        }
        cov_summary = {
            "measured": True,
            "global": {"line_percent": 55.5, "branch_percent": 45.0},
            "critical_packages": {
                "tracking": {
                    "name": "Critical Tracking",
                    "line_percent": 60.0,
                    "line_floor": 55.0,
                    "line_status": "PASS",
                    "branch_percent": 50.0,
                    "branch_floor": 45.0,
                    "branch_status": "PASS",
                }
            },
        }

        md = render_markdown_evidence(
            target_id="sprint_2026-46.8",
            target_type="sprint",
            commit_sha="abcd1234efgh5678",
            timestamp="2026-11-16T00:00:00Z",
            test_summary=test_summary,
            tst_results=tst_results,
            coverage_summary=cov_summary,
        )

        self.assertIn("# Test & Coverage Evidence: sprint_2026-46.8", md)
        self.assertIn("abcd1234efgh5678", md)
        self.assertIn("FAIL", md)  # overall result due to 2 failures
        self.assertIn("Critical Tracking", md)
        self.assertIn("`TST-PRO-100`", md)
        self.assertIn("`TST-BUG-001`", md)

    def test_generate_test_evidence_e2e_sprint_and_release(self):
        """TST-PRO-100.1 / TST-PRO-100.4: End-to-end evidence generation for sprint and release targets."""
        with tempfile.TemporaryDirectory() as tmp_root:
            out_dir = os.path.join(tmp_root, "docs", "engineering", "test_evidence")
            results_dir = os.path.join(tmp_root, "app", "build", "test-results")
            os.makedirs(results_dir, exist_ok=True)

            # Synthetic passing JUnit XML
            junit_xml = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="com.atrainingtracker.TestEvidenceTest" tests="2" failures="0" errors="0" skipped="0" time="1.2">
    <testcase name="testA_TST_PRO_100" classname="com.atrainingtracker.TestEvidenceTest" time="0.6"/>
    <testcase name="testB" classname="com.atrainingtracker.TestEvidenceTest" time="0.6"/>
</testsuite>
"""
            with open(os.path.join(results_dir, "TEST-SampleTest.xml"), "w", encoding="utf-8") as f:
                f.write(junit_xml)

            # Synthetic Kover XML
            kover_path = os.path.join(tmp_root, "reportDebug.xml")
            with open(kover_path, "w", encoding="utf-8") as f:
                f.write(self.sample_kover_xml)

            # 1. Sprint target
            md_path, json_path, payload = generate_test_evidence(
                target_id="sprint_2026-46.8",
                target_type="sprint",
                repo_root=tmp_root,
                results_dir=results_dir,
                kover_xml_path=kover_path,
                out_dir=out_dir,
                commit_sha="c0ffee1234567890",
                timestamp="2026-11-16T01:00:00Z",
            )

            self.assertTrue(os.path.isfile(md_path))
            self.assertTrue(os.path.isfile(json_path))
            self.assertEqual(payload["target"], "sprint_2026-46.8")
            self.assertEqual(payload["unit_tests"]["total"], 2)
            self.assertEqual(payload["unit_tests"]["failures"], 0)
            self.assertTrue(payload["coverage"]["measured"])

            with open(json_path, "r", encoding="utf-8") as f:
                disk_json = json.load(f)
            self.assertEqual(disk_json["commit"], "c0ffee1234567890")

            # 2. Release target
            md_rel, json_rel, payload_rel = generate_test_evidence(
                target_id="V5.0.0",
                target_type="release",
                repo_root=tmp_root,
                results_dir=results_dir,
                kover_xml_path=kover_path,
                out_dir=out_dir,
                commit_sha="c0ffee1234567890",
            )
            self.assertTrue(os.path.isfile(md_rel))
            self.assertTrue(os.path.isfile(json_rel))
            self.assertEqual(payload_rel["type"], "release")


    def test_kover_skipped_for_all_regular_schichten_but_measured_for_weekly_and_release(self):
        """All regular Schicht sprints skip Kover; weekly audit targets and releases measure it."""
        with tempfile.TemporaryDirectory() as tmp_root:
            out_dir = os.path.join(tmp_root, "docs", "engineering", "test_evidence")
            results_dir = os.path.join(tmp_root, "app", "build", "test-results")
            kover_dir = os.path.join(tmp_root, "app", "build", "reports", "kover")
            os.makedirs(results_dir, exist_ok=True)
            os.makedirs(kover_dir, exist_ok=True)
            with open(os.path.join(results_dir, "TEST-SampleTest.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="T" tests="1" failures="0" errors="0" skipped="0" time="0.1"><testcase name="t" classname="T" time="0.1"/></testsuite>')
            with open(os.path.join(kover_dir, "reportDebug.xml"), "w", encoding="utf-8") as f:
                f.write(self.sample_kover_xml)

            for sprint_id in ("sprint_2026-11-17_01_Früh", "sprint_2026-11-22_02_Spät", "sprint_2026-11-16_03_Nacht"):
                _, _, payload = generate_test_evidence(
                    target_id=sprint_id,
                    target_type="sprint",
                    repo_root=tmp_root,
                    results_dir=results_dir,
                    out_dir=out_dir,
                    commit_sha="deadbeef",
                )
                self.assertFalse(payload["coverage"]["measured"], f"Expected Kover skipped for {sprint_id}")

            _, _, payload_weekly = generate_test_evidence(
                target_id="weekly_2026-KW47",
                target_type="generic",
                repo_root=tmp_root,
                results_dir=results_dir,
                out_dir=out_dir,
                commit_sha="deadbeef",
            )
            self.assertTrue(payload_weekly["coverage"]["measured"])

            _, _, payload_forced = generate_test_evidence(
                target_id="weekly_2026-KW47",
                target_type="generic",
                repo_root=tmp_root,
                results_dir=results_dir,
                out_dir=out_dir,
                commit_sha="deadbeef",
                skip_kover=True,
            )
            self.assertFalse(payload_forced["coverage"]["measured"])

    def test_parse_nfr_measurements_valid_missing_and_malformed(self):
        """TST-PRO-113.3: Verify NFR JSON parser handles valid, missing, and malformed inputs cleanly."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            manual_tpl = os.path.join(tmp_dir, "nfr_manual_protocol_template.md")
            with open(manual_tpl, "w", encoding="utf-8") as f:
                f.write("[MANUAL PROTOCOL — NOT EXECUTED IN JVM]\n")

            missing_res = parse_nfr_measurements(
                os.path.join(tmp_dir, "missing.json"),
                manual_protocol_path=manual_tpl,
            )
            self.assertFalse(missing_res["measured"])
            self.assertEqual(missing_res["measured_count"], 0)
            self.assertTrue(missing_res["manual_protocol_present"])
            self.assertEqual(len(missing_res["manual_protocols"]), len(GROUP_B_MANUAL_NFRS))
            self.assertTrue(all(m["status"] == "PENDING MANUAL" for m in missing_res["manual_protocols"]))

            malformed_path = os.path.join(tmp_dir, "bad.json")
            with open(malformed_path, "w", encoding="utf-8") as f:
                f.write("{broken json")
            malformed_res = parse_nfr_measurements(malformed_path, manual_protocol_path=manual_tpl)
            self.assertFalse(malformed_res["measured"])
            self.assertIn("Failed to parse NFR measurement report", malformed_res["reason"])

            valid_path = os.path.join(tmp_dir, "nfr_measurements.json")
            with open(valid_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "schema_version": 1,
                        "suite": "MeasuredNfrBenchmarkTest",
                        "measurements": [
                            {
                                "req_id": "REQ-NFR-001",
                                "tst_id": "TST-NFR-001",
                                "name": "Deterministic EKF Timing",
                                "metric": "ekf_cycle_p95_ms",
                                "measured_value": 0.042,
                                "unit": "ms",
                                "budget": "<= 2.0 ms",
                                "passed": True,
                                "warmup_iterations": 200,
                                "measured_iterations": 1000,
                                "details": "max_dt_error_ms=0.0000",
                            },
                            {
                                "req_id": "REQ-NFR-011",
                                "tst_id": "TST-NFR-011",
                                "name": "Telemetry Storage Growth Rate Ceiling",
                                "metric": "storage_growth_kb_per_h",
                                "measured_value": 240.0,
                                "unit": "KB/h",
                                "budget": "<= 360.0 KB/h",
                                "passed": True,
                                "warmup_iterations": 0,
                                "measured_iterations": 3600,
                                "details": "bytes_per_sample=68.2",
                            },
                        ],
                    },
                    f,
                )

            valid_res = parse_nfr_measurements(valid_path, manual_protocol_path=manual_tpl)
            self.assertTrue(valid_res["measured"])
            self.assertEqual(valid_res["measured_count"], 2)
            self.assertEqual(valid_res["passed_count"], 2)
            self.assertEqual(valid_res["failed_count"], 0)

            # Verify missing manual protocol template reports MISSING PROTOCOL honestly
            missing_tpl_res = parse_nfr_measurements(
                valid_path,
                manual_protocol_path=os.path.join(tmp_dir, "absent_template.md"),
            )
            self.assertFalse(missing_tpl_res["manual_protocol_present"])
            self.assertTrue(all(m["status"] == "MISSING PROTOCOL" for m in missing_tpl_res["manual_protocols"]))

            # Verify attested PASS / FAIL rows in nfr_manual_protocol_template.md are parsed accurately
            attested_tpl = os.path.join(tmp_dir, "attested_manual.md")
            with open(attested_tpl, "w", encoding="utf-8") as f:
                f.write(
                    "| REQ / TST ID | Budget Target | Verification Procedure & Exact Tooling | Device / Build | Date | Operator | Measured Value | Verdict |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `REQ-NFR-004` / `TST-NFR-004` | `< 5.0%` | simpleperf | `Pixel 8 / AP3A` | `2026-11-17` | `Rainer` | `3.2%` | `PASS` |\n"
                    "| `REQ-NFR-006` / `TST-NFR-006` | `<= 5.0%/h` | Battery Historian | `Pixel 8 / AP3A` | `2026-11-17` | `Rainer` | `6.1%/h` | `FAIL` |\n"
                    "| `REQ-NFR-012` / `TST-NFR-012` | `< 16.6 ms` | gfxinfo | `<TBD>` | `<TBD>` | `<TBD>` | `<NOT MEASURED>` | `PENDING MANUAL` |\n"
                )
            attested_res = parse_nfr_measurements(valid_path, manual_protocol_path=attested_tpl)
            by_req = {m["req_id"]: m for m in attested_res["manual_protocols"]}
            self.assertEqual(by_req["REQ-NFR-004"]["status"], "PASS")
            self.assertEqual(by_req["REQ-NFR-004"]["device_build"], "Pixel 8 / AP3A")
            self.assertEqual(by_req["REQ-NFR-004"]["measured_value"], "3.2%")
            self.assertEqual(by_req["REQ-NFR-006"]["status"], "FAIL")
            self.assertEqual(by_req["REQ-NFR-012"]["status"], "PENDING MANUAL")

            # Verify per-NFR atomic REQ-NFR-*.json fallback/merge without combined nfr_measurements.json
            per_nfr_path = os.path.join(tmp_dir, "REQ-NFR-007.json")
            with open(per_nfr_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "req_id": "REQ-NFR-007",
                        "tst_id": "TST-NFR-007",
                        "name": "Sensor Dispatch",
                        "metric": "dispatch_p99_ms",
                        "measured_value": 0.01,
                        "unit": "ms",
                        "budget": "< 25.0 ms",
                        "passed": True,
                        "warmup_iterations": 200,
                        "measured_iterations": 1000,
                        "verification_mode": "design_constant_and_virtual_clock",
                        "details": "ok",
                    },
                    f,
                )
            merged_res = parse_nfr_measurements(
                os.path.join(tmp_dir, "missing_combined.json"),
                manual_protocol_path=attested_tpl,
            )
            self.assertTrue(merged_res["measured"])
            self.assertEqual(merged_res["measured_count"], 1)
            self.assertEqual(merged_res["measurements"][0]["req_id"], "REQ-NFR-007")
            self.assertEqual(
                merged_res["measurements"][0]["verification_mode"],
                "design_constant_and_virtual_clock",
            )

    def test_generate_test_evidence_ingests_nfr_measurements_and_manual_protocols(self):
        """TST-PRO-113.3: Verify end-to-end evidence generation renders NFR Group A metrics & Group B manual status."""
        with tempfile.TemporaryDirectory() as tmp_root:
            out_dir = os.path.join(tmp_root, "docs", "engineering", "test_evidence")
            results_dir = os.path.join(tmp_root, "app", "build", "test-results")
            nfr_dir = os.path.join(tmp_root, "app", "build", "reports", "nfr")
            os.makedirs(out_dir, exist_ok=True)
            os.makedirs(results_dir, exist_ok=True)
            os.makedirs(nfr_dir, exist_ok=True)

            with open(os.path.join(out_dir, "nfr_manual_protocol_template.md"), "w", encoding="utf-8") as f:
                f.write("[MANUAL PROTOCOL — NOT EXECUTED IN JVM]\n")
            with open(os.path.join(results_dir, "TEST-SampleTest.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="T" tests="1" failures="0" errors="0" skipped="0" time="0.1"><testcase name="t_TST_PRO_113" classname="T" time="0.1"/></testsuite>')

            nfr_json = os.path.join(nfr_dir, "nfr_measurements.json")
            with open(nfr_json, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "schema_version": 1,
                        "suite": "MeasuredNfrBenchmarkTest",
                        "measurements": [
                            {
                                "req_id": "REQ-NFR-003",
                                "tst_id": "TST-NFR-003",
                                "name": "Periodic Tick Latency Budget",
                                "metric": "tick_p99_ms",
                                "measured_value": 4.25,
                                "unit": "ms",
                                "budget": "< 50.0 ms",
                                "passed": True,
                                "warmup_iterations": 20,
                                "measured_iterations": 200,
                                "details": "p99_ms=4.250",
                            }
                        ],
                    },
                    f,
                )

            md_path, json_path, payload = generate_test_evidence(
                target_id="sprint_2026-11-17_01_Früh",
                target_type="sprint",
                repo_root=tmp_root,
                results_dir=results_dir,
                out_dir=out_dir,
                commit_sha="12345678",
                timestamp="2026-11-17T09:00:00Z",
            )

            self.assertTrue(payload["nfr_verification"]["measured"])
            self.assertEqual(payload["nfr_verification"]["passed_count"], 1)
            self.assertEqual(len(payload["nfr_verification"]["manual_protocols"]), 7)

            with open(md_path, "r", encoding="utf-8") as f:
                md_text = f.read()
            self.assertIn("4. Non-Functional Requirements (NFR) Verification Summary", md_text)
            self.assertIn("`REQ-NFR-003`", md_text)
            self.assertIn("`4.2500 ms`", md_text)
            self.assertIn("`REQ-NFR-004`", md_text)
            self.assertIn("PENDING MANUAL", md_text)
            self.assertIn("[MANUAL PROTOCOL — NOT EXECUTED IN JVM]", md_text)

            with open(json_path, "r", encoding="utf-8") as f:
                disk_payload = json.load(f)
            self.assertIn("nfr_verification", disk_payload)
            self.assertEqual(disk_payload["nfr_verification"]["measurements"][0]["measured_value"], 4.25)

    def test_nfr_sanity_guard_flags_zero_and_equals_budget_while_preserving_discriminating(self):
        """ATT-10518 / C50-11: Sanity guard flags exact 0.0 and equals-budget measurements cleanly."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            manual_tpl = os.path.join(tmp_dir, "nfr_manual_protocol_template.md")
            with open(manual_tpl, "w", encoding="utf-8") as f:
                f.write("[MANUAL PROTOCOL — NOT EXECUTED IN JVM]\n")

            nfr_path = os.path.join(tmp_dir, "nfr_measurements.json")
            with open(nfr_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "schema_version": 1,
                        "suite": "MeasuredNfrBenchmarkTest",
                        "measurements": [
                            {
                                "req_id": "REQ-NFR-002",
                                "tst_id": "TST-NFR-002",
                                "name": "Stationary Pinning",
                                "metric": "stationary_drift_m_per_min",
                                "measured_value": 0.0,
                                "unit": "m/min",
                                "budget": "< 0.5 m/min",
                                "passed": True,
                            },
                            {
                                "req_id": "REQ-NFR-005",
                                "tst_id": "TST-NFR-005",
                                "name": "Heap Footprint",
                                "metric": "thread_allocated_mb",
                                "measured_value": 2.15,
                                "unit": "MB",
                                "budget": "< 40.0 MB delta (total <= 150.0 MB)",
                                "baseline_allocated_mb": 2.15,
                                "passed": True,
                            },
                            {
                                "req_id": "REQ-NFR-008",
                                "tst_id": "TST-NFR-008",
                                "name": "Failover Watchdog",
                                "metric": "virtual_clock_watchdog_failover_ms",
                                "measured_value": 3500.0,
                                "unit": "ms",
                                "budget": "<= 3500 ms (design-constant + virtual-clock looper; not wall-clock)",
                                "verification_mode": "design_constant_and_virtual_clock",
                                "passed": True,
                            },
                            {
                                "req_id": "REQ-NFR-014",
                                "tst_id": "TST-NFR-014",
                                "name": "Cockpit Throttling",
                                "metric": "emissions_in_5s",
                                "measured_value": 5.0,
                                "unit": "emissions",
                                "budget": "<= 5 emissions / 5s (<= 1.0 Hz)",
                                "passed": True,
                            },
                        ],
                    },
                    f,
                )

            parsed = parse_nfr_measurements(nfr_path, manual_protocol_path=manual_tpl)
            self.assertEqual(parsed["non_discriminating_count"], 2)
            self.assertEqual(parsed["non_discriminating_reqs"], ["REQ-NFR-002", "REQ-NFR-008"])
            by_req = {m["req_id"]: m for m in parsed["measurements"]}
            self.assertFalse(by_req["REQ-NFR-002"]["discriminating"])
            self.assertIn("exact 0.0", by_req["REQ-NFR-002"]["sanity_status"])
            self.assertTrue(by_req["REQ-NFR-005"]["discriminating"])
            self.assertEqual(by_req["REQ-NFR-005"]["baseline_allocated_mb"], 2.15)
            self.assertFalse(by_req["REQ-NFR-008"]["discriminating"])
            self.assertIn("equals budget", by_req["REQ-NFR-008"]["sanity_status"])
            self.assertTrue(by_req["REQ-NFR-014"]["discriminating"])

            md_text = render_markdown_evidence(
                target_id="ATT-10518",
                target_type="ticket",
                commit_sha="deadbeef",
                timestamp="2026-12-15T01:55:00Z",
                test_summary={"total": 1, "passed": 1, "failures": 0, "errors": 0, "skipped": 0, "time": 0.1},
                tst_results={},
                coverage_summary={"measured": False, "reason": "skipped"},
                nfr_summary=parsed,
            )
            self.assertIn("2 non-discriminating/tautological flagged", md_text)
            self.assertIn("**PASS** *(NOT DISCRIMINATING)*", md_text)
            self.assertIn("| `REQ-NFR-005` | `TST-NFR-005` | `thread_allocated_mb` | `2.1500 MB` |", md_text)

    def test_snapshot_merge_and_guardrails_reject_truncated_or_failing_evidence(self):
        """ATT-9497 / Finding K3: Merge full Tier-2 snapshot with targeted re-run and enforce min_tests/allow_failure."""
        try:
            from tools.generate_test_evidence import main as gte_main, snapshot_junit_results
        except ImportError:
            from generate_test_evidence import main as gte_main, snapshot_junit_results

        with tempfile.TemporaryDirectory() as tmp_root:
            tier2_dir = os.path.join(tmp_root, "tier2_results")
            snap_dir = os.path.join(tmp_root, "tier2_snapshot")
            rerun_dir = os.path.join(tmp_root, "rerun_results")
            out_dir = os.path.join(tmp_root, "out")
            os.makedirs(tier2_dir, exist_ok=True)
            os.makedirs(rerun_dir, exist_ok=True)

            # Full Tier-2 suite A (2 tests, passing) + flaky suite B (1 failing)
            with open(os.path.join(tier2_dir, "TEST-SuiteA.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="SuiteA" tests="2" failures="0" errors="0" skipped="0" time="0.2">'
                        '<testcase name="t1" classname="SuiteA" time="0.1"/>'
                        '<testcase name="t2" classname="SuiteA" time="0.1"/></testsuite>')
            with open(os.path.join(tier2_dir, "TEST-SuiteB.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="SuiteB" tests="1" failures="1" errors="0" skipped="0" time="0.1">'
                        '<testcase name="t3" classname="SuiteB" time="0.1"><failure message="flaky"/></testcase></testsuite>')

            copied = snapshot_junit_results(tier2_dir, snap_dir)
            self.assertEqual(copied, 2)

            # Targeted re-run only has SuiteB (now passing)
            with open(os.path.join(rerun_dir, "TEST-SuiteB.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="SuiteB" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                        '<testcase name="t3" classname="SuiteB" time="0.1"/></testsuite>')

            # 1. Refuses failing evidence without allow_failure=True
            with self.assertRaises(ValueError):
                generate_test_evidence(
                    target_id="sprint_2026-47.9",
                    target_type="sprint",
                    repo_root=tmp_root,
                    results_dir=tier2_dir,
                    out_dir=out_dir,
                    commit_sha="deadbeef",
                    skip_kover=True,
                )

            # 2. Explicit allow_failure=True permits archiving failing evidence
            _, _, fail_payload = generate_test_evidence(
                target_id="sprint_2026-47.9_fail",
                target_type="sprint",
                repo_root=tmp_root,
                results_dir=tier2_dir,
                out_dir=out_dir,
                commit_sha="deadbeef",
                skip_kover=True,
                allow_failure=True,
            )
            self.assertEqual(fail_payload["unit_tests"]["failures"], 1)

            # 3. Refuses truncated test count below min_tests threshold
            with self.assertRaises(ValueError):
                generate_test_evidence(
                    target_id="sprint_2026-47.9_trunc",
                    target_type="sprint",
                    repo_root=tmp_root,
                    results_dir=rerun_dir,
                    out_dir=out_dir,
                    commit_sha="deadbeef",
                    skip_kover=True,
                    min_tests=3,
                )

            # 4. Merging snapshot + targeted re-run preserves SuiteA and updates SuiteB -> 3 passing tests!
            md_path, _, merged_payload = generate_test_evidence(
                target_id="sprint_2026-47.9_merged",
                target_type="sprint",
                repo_root=tmp_root,
                results_dir=rerun_dir,
                merge_results_dirs=[snap_dir],
                out_dir=out_dir,
                commit_sha="deadbeef",
                skip_kover=True,
                min_tests=3,
            )
            self.assertTrue(os.path.isfile(md_path))
            self.assertEqual(merged_payload["unit_tests"]["total"], 3)
            self.assertEqual(merged_payload["unit_tests"]["failures"], 0)

            # 5. CLI exits non-zero when default min-tests threshold (100) is not met
            rc = gte_main([
                "--sprint", "2026-47.9_cli",
                "--repo-root", tmp_root,
                "--test-results-dir", rerun_dir,
                "--out-dir", out_dir,
                "--commit", "deadbeef",
                "--no-kover",
                "--force",
            ])
            self.assertEqual(rc, 1)

    def test_att_9900_multi_batch_archive_preserves_batch1_after_results_dir_wipe(self):
        """ATT-9900 AC2: Sequential Tier-2 batches preserve Batch 1 XMLs even when Batch 2 wipes results_dir."""
        import shutil
        try:
            from tools.generate_test_evidence import main as gte_main
        except ImportError:
            from generate_test_evidence import main as gte_main

        with tempfile.TemporaryDirectory() as tmp_root:
            results_dir = os.path.join(tmp_root, "app", "build", "test-results", "testDebugUnitTest")
            out_dir = os.path.join(tmp_root, "docs", "engineering", "test_evidence")
            os.makedirs(results_dir, exist_ok=True)

            # Batch 1: SuiteA (3 tests) + SuiteB (1 failing test)
            with open(os.path.join(results_dir, "TEST-SuiteA.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="SuiteA" tests="3" failures="0" errors="0" skipped="0" time="0.3">'
                        '<testcase name="t1" classname="SuiteA" time="0.1"/>'
                        '<testcase name="t2" classname="SuiteA" time="0.1"/>'
                        '<testcase name="t3" classname="SuiteA" time="0.1"/></testsuite>')
            with open(os.path.join(results_dir, "TEST-SuiteB.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="SuiteB" tests="1" failures="1" errors="0" skipped="0" time="0.1">'
                        '<testcase name="t4" classname="SuiteB" time="0.1"><failure message="flaky"/></testcase></testsuite>')

            # Archive Batch 1 via CLI --archive-batch before Batch 2 runs
            rc_arch = gte_main([
                "--sprint", "2026-11-30_01_Früh",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--commit", "abc12345",
                "--archive-batch",
                "--force",
            ])
            self.assertEqual(rc_arch, 0)

            # Simulate Gradle wiping test-results before Batch 2
            shutil.rmtree(results_dir)
            os.makedirs(results_dir, exist_ok=True)

            # Batch 2: SuiteB re-run (now passing) + SuiteC (2 build/localization tests)
            with open(os.path.join(results_dir, "TEST-SuiteB.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="SuiteB" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                        '<testcase name="t4" classname="SuiteB" time="0.1"/></testsuite>')
            with open(os.path.join(results_dir, "TEST-SuiteC.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="SuiteC" tests="2" failures="0" errors="0" skipped="0" time="0.2">'
                        '<testcase name="t5" classname="SuiteC" time="0.1"/>'
                        '<testcase name="t6" classname="SuiteC" time="0.1"/></testsuite>')

            rc_gen = gte_main([
                "--sprint", "2026-11-30_01_Früh",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--commit", "abc12345",
                "--min-tests", "6",
                "--no-kover",
                "--force",
            ])
            self.assertEqual(rc_gen, 0)
            with open(os.path.join(out_dir, "sprint_2026-11-30_01_Früh.json"), "r", encoding="utf-8") as f:
                data = json.load(f)
            # SuiteA (3) + updated SuiteB (1) + SuiteC (2) == 6 passing tests!
            self.assertEqual(data["unit_tests"]["total"], 6)
            self.assertEqual(data["unit_tests"]["failures"], 0)

            # --fresh-batches clears prior Batch 1 archive so only current results_dir (3 tests) remain
            rc_fresh = gte_main([
                "--sprint", "2026-11-30_01_Früh",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--commit", "abc12345",
                "--fresh-batches",
                "--min-tests", "3",
                "--no-kover",
                "--force",
            ])
            self.assertEqual(rc_fresh, 0)
            with open(os.path.join(out_dir, "sprint_2026-11-30_01_Früh.json"), "r", encoding="utf-8") as f:
                fresh_data = json.load(f)
            self.assertEqual(fresh_data["unit_tests"]["total"], 3)

    def test_kover_error_log_clean_and_missing_remain_measured(self):
        """ATT-9890 / KW48 E-02: Missing or benign coverage-error.log keeps valid Kover report Measured."""
        with tempfile.TemporaryDirectory() as tmp_root:
            kover_xml = os.path.join(tmp_root, "reportDebug.xml")
            with open(kover_xml, "w", encoding="utf-8") as f:
                f.write(self.sample_kover_xml)

            # 1. Missing coverage-error.log
            missing_log = os.path.join(tmp_root, "missing", "coverage-error.log")
            res_missing = parse_kover_xml_report(kover_xml, kover_error_log_path=missing_log)
            self.assertTrue(res_missing["measured"])
            self.assertEqual(res_missing["status"], "Measured")
            self.assertFalse(res_missing["error_log"]["present"])

            # 2. Empty coverage-error.log
            empty_log = os.path.join(tmp_root, "empty-error.log")
            with open(empty_log, "w", encoding="utf-8") as f:
                f.write("   \n")
            res_empty = parse_kover_xml_report(kover_xml, kover_error_log_path=empty_log)
            self.assertTrue(res_empty["measured"])
            self.assertEqual(res_empty["status"], "Measured")
            self.assertTrue(res_empty["error_log"]["present"])
            self.assertFalse(res_empty["error_log"]["has_error"])

            # 3. Info-only coverage-error.log
            info_log = os.path.join(tmp_root, "info-error.log")
            with open(info_log, "w", encoding="utf-8") as f:
                f.write("[2026.11.30 06:00:00] (Coverage  INFO): Agent initialized cleanly\n")
            res_info = parse_kover_xml_report(kover_xml, kover_error_log_path=info_log)
            self.assertTrue(res_info["measured"])
            self.assertEqual(res_info["status"], "Measured")

    def test_kover_worker_oom_in_error_log_marks_invalid_in_json_and_markdown(self):
        """ATT-9890 / KW48 E-02: OutOfMemoryError in coverage-error.log marks Kover INVALID (worker OOM)."""
        try:
            from tools.generate_test_evidence import main as gte_main
        except ImportError:
            from generate_test_evidence import main as gte_main  # type: ignore

        with tempfile.TemporaryDirectory() as tmp_root:
            out_dir = os.path.join(tmp_root, "docs", "engineering", "test_evidence")
            results_dir = os.path.join(tmp_root, "app", "build", "test-results")
            kover_dir = os.path.join(tmp_root, "app", "build", "reports", "kover")
            bin_dir = os.path.join(tmp_root, "app", "build", "kover", "bin-reports")
            os.makedirs(results_dir, exist_ok=True)
            os.makedirs(kover_dir, exist_ok=True)
            os.makedirs(bin_dir, exist_ok=True)

            with open(os.path.join(results_dir, "TEST-SampleTest.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="T" tests="1" failures="0" errors="0" skipped="0" time="0.1"><testcase name="t" classname="T" time="0.1"/></testsuite>')
            with open(os.path.join(kover_dir, "reportDebug.xml"), "w", encoding="utf-8") as f:
                f.write(self.sample_kover_xml)

            default_err_log = os.path.join(bin_dir, "coverage-error.log")
            with open(default_err_log, "w", encoding="utf-8") as f:
                f.write(
                    "[2026.11.29 06:12:01] (Coverage  WARN): Out of memory error occurred during previous report loading.\n"
                    "java.lang.OutOfMemoryError: Java heap space\n"
                    "\tat com.intellij.rt.coverage.data.ClassData.mergeLines(ClassData.java:142)\n"
                    "\tat com.intellij.rt.coverage.util.CoverageReport.save(CoverageReport.java:49)\n"
                )

            md_path, json_path, payload = generate_test_evidence(
                target_id="weekly_2026_KW48",
                target_type="generic",
                repo_root=tmp_root,
                results_dir=results_dir,
                out_dir=out_dir,
                commit_sha="deadbeef",
                min_tests=1,
            )

            cov = payload["coverage"]
            self.assertFalse(cov["measured"])
            self.assertEqual(cov["status"], "INVALID (worker OOM)")
            self.assertIsNone(cov["global"]["line_percent"])
            self.assertIsNone(cov["global"]["branch_percent"])
            self.assertEqual(cov["critical_packages"], {})
            self.assertIn("OutOfMemoryError", cov["error_summary"])
            self.assertTrue(cov["error_log"]["is_oom"])

            with open(json_path, "r", encoding="utf-8") as f:
                disk_json = json.load(f)
            self.assertEqual(disk_json["coverage"]["status"], "INVALID (worker OOM)")
            self.assertFalse(disk_json["coverage"]["measured"])

            with open(md_path, "r", encoding="utf-8") as f:
                md_text = f.read()
            self.assertIn("- **Status**: INVALID (worker OOM)", md_text)
            self.assertNotIn("- **Status**: Measured", md_text)
            self.assertIn("- **Kover Error Summary**:", md_text)
            self.assertIn("OutOfMemoryError", md_text)

            # Verify custom --kover-error-log CLI path works identically
            custom_err_log = os.path.join(tmp_root, "custom-coverage-error.log")
            with open(custom_err_log, "w", encoding="utf-8") as f:
                f.write("java.lang.OutOfMemoryError: Java heap space\n")
            os.remove(default_err_log)
            rc = gte_main([
                "--target", "weekly_2026_KW48_cli",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--kover-xml", os.path.join(kover_dir, "reportDebug.xml"),
                "--kover-error-log", custom_err_log,
                "--out-dir", out_dir,
                "--commit", "deadbeef",
                "--min-tests", "1",
            ])
            self.assertEqual(rc, 0)
            with open(os.path.join(out_dir, "weekly_2026_KW48_cli.json"), "r", encoding="utf-8") as f:
                cli_json = json.load(f)
            self.assertEqual(cli_json["coverage"]["status"], "INVALID (worker OOM)")
            self.assertFalse(cli_json["coverage"]["measured"])

    def test_kover_non_oom_fatal_error_in_error_log_marks_invalid(self):
        """ATT-9890 / KW48 E-02: Non-OOM fatal error in coverage-error.log invalidates Kover evidence."""
        with tempfile.TemporaryDirectory() as tmp_root:
            kover_xml = os.path.join(tmp_root, "reportDebug.xml")
            err_log = os.path.join(tmp_root, "coverage-error.log")
            with open(kover_xml, "w", encoding="utf-8") as f:
                f.write(self.sample_kover_xml)
            with open(err_log, "w", encoding="utf-8") as f:
                f.write(
                    "[2026.11.30 06:15:00] (Coverage ERROR): Unexpected error during report saving\n"
                    "java.io.IOException: Stream closed while writing testDebugUnitTest.ic\n"
                )

            info = inspect_kover_error_log(err_log)
            self.assertTrue(info["has_error"])
            self.assertFalse(info["is_oom"])
            self.assertEqual(info["status"], "INVALID (coverage error)")

            res = parse_kover_xml_report(kover_xml, kover_error_log_path=err_log)
            self.assertFalse(res["measured"])
            self.assertEqual(res["status"], "INVALID (coverage error)")
            self.assertIn("IOException", res["error_summary"])
            self.assertEqual(res["critical_packages"], {})

            md = render_markdown_evidence(
                target_id="weekly_2026_KW48_err",
                target_type="generic",
                commit_sha="deadbeef",
                timestamp="2026-11-30T00:00:00Z",
                test_summary={"total": 1, "passed": 1, "failures": 0, "errors": 0, "skipped": 0, "time": 0.1},
                tst_results={},
                coverage_summary=res,
            )
            self.assertIn("- **Status**: INVALID (coverage error)", md)
            self.assertNotIn("- **Status**: Measured", md)
            self.assertIn("IOException", md)

    def test_method_level_correlation_eliminates_class_inflation_and_emits_passed_methods(self):
        """ATT-9515 / Finding C-01 (AC 2, AC 3, AC 4, AC 5): Real per-method counts, comment/doc-lint rejection, and archived passed_methods reload."""
        from tools.verify_requirement_governance import (
            extract_method_level_tst_links,
            has_verified_test_evidence,
            load_archived_baseline_test_results,
        )

        with tempfile.TemporaryDirectory() as tmp_root:
            test_pkg = os.path.join(tmp_root, "app", "src", "test", "java", "com", "example")
            os.makedirs(test_pkg, exist_ok=True)
            with open(os.path.join(test_pkg, "MeasuredNfrBenchmarkTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example\n"
                    "// Linked test specs: TST-NFR-099\n"
                    "class MeasuredNfrBenchmarkTest {\n"
                    '    @Test @Tst("TST-NFR-001") fun testNfr001() {}\n'
                    '    @Test @Tst("TST-NFR-002") fun testNfr002() {}\n'
                    '    @Test @Tst("TST-NFR-003") fun testNfr003Skipped() {}\n'
                    "    @Test fun testUnlinkedHelperCase() {}\n"
                    "}\n"
                )
            with open(os.path.join(test_pkg, "SystemArchitectureDesignContractTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example\n"
                    "class SystemArchitectureDesignContractTest {\n"
                    '    @Test @Tst("TST-PRO-120") fun testProcessHeader() {}\n'
                    '    @Test @Tst("TST-TRK-999") fun testSwBehaviorExcluded() {}\n'
                    "}\n"
                )

            results_dir = os.path.join(tmp_root, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(results_dir, exist_ok=True)
            with open(os.path.join(results_dir, "TEST-com.example.MeasuredNfrBenchmarkTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.MeasuredNfrBenchmarkTest" tests="4" failures="0" errors="0" skipped="1" time="0.4">'
                    '<testcase classname="com.example.MeasuredNfrBenchmarkTest" name="testNfr001" time="0.1"/>'
                    '<testcase classname="com.example.MeasuredNfrBenchmarkTest" name="testNfr002" time="0.1"/>'
                    '<testcase classname="com.example.MeasuredNfrBenchmarkTest" name="testNfr003Skipped" time="0.0"><skipped message="wip"/></testcase>'
                    '<testcase classname="com.example.MeasuredNfrBenchmarkTest" name="testUnlinkedHelperCase" time="0.2"/>'
                    "</testsuite>"
                )
            with open(os.path.join(results_dir, "TEST-com.example.SystemArchitectureDesignContractTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.SystemArchitectureDesignContractTest" tests="2" failures="0" errors="0" skipped="0" time="0.1">'
                    '<testcase classname="com.example.SystemArchitectureDesignContractTest" name="testProcessHeader" time="0.05"/>'
                    '<testcase classname="com.example.SystemArchitectureDesignContractTest" name="testSwBehaviorExcluded" time="0.05"/>'
                    "</testsuite>"
                )

            out_dir = os.path.join(tmp_root, "docs", "engineering", "test_evidence")
            md_path, json_path, payload = generate_test_evidence(
                target_id="weekly_2026_KW49",
                target_type="generic",
                repo_root=tmp_root,
                results_dir=results_dir,
                out_dir=out_dir,
                commit_sha="deadbeef1234",
                skip_kover=True,
                min_tests=0,
            )

            self.assertEqual(payload["correlation_mode"], "method_level")
            # Real 1:1 per-method counts (no 4x class-level inflation!)
            self.assertEqual(payload["tst_results"]["TST-NFR-001"]["passing_cases_count"], 1)
            self.assertEqual(
                payload["tst_results"]["TST-NFR-001"]["passing_methods"],
                ["com.example.MeasuredNfrBenchmarkTest#testNfr001"],
            )
            self.assertEqual(payload["tst_results"]["TST-NFR-002"]["passing_cases_count"], 1)
            # Skipped method reports SKIPPED (0 passing, 1 skipped)
            self.assertEqual(payload["tst_results"]["TST-NFR-003"]["status"], "SKIPPED")
            self.assertEqual(payload["tst_results"]["TST-NFR-003"]["passing_cases_count"], 0)
            self.assertEqual(payload["tst_results"]["TST-NFR-003"]["skipped_cases_count"], 1)
            # Comment-only tag rejected
            self.assertNotIn("TST-NFR-099", payload["tst_results"])
            # Doc-lint contract test accepted for TST-PRO-*, rejected for SW TST-TRK-*
            self.assertEqual(payload["tst_results"]["TST-PRO-120"]["passing_cases_count"], 1)
            self.assertNotIn("TST-TRK-999", payload["tst_results"])
            # Archived JSON carries exact passed_methods for clean-worktree verification
            self.assertIn("testNfr001", payload["passed_methods"]["com.example.MeasuredNfrBenchmarkTest"])
            self.assertIn("testNfr003Skipped", payload["skipped_methods"]["com.example.MeasuredNfrBenchmarkTest"])

            # Verify clean-worktree reload from archived baseline JSON works end-to-end
            archived = load_archived_baseline_test_results(repo_root=tmp_root, baseline_json_path=json_path)
            self.assertIsNotNone(archived)
            self.assertTrue(archived["has_method_granularity"])
            links = extract_method_level_tst_links(repo_root=tmp_root)
            ok_1, _ = has_verified_test_evidence("TST-NFR-001", repo_root=tmp_root, test_results=archived, method_links=links)
            ok_3, _ = has_verified_test_evidence("TST-NFR-003", repo_root=tmp_root, test_results=archived, method_links=links)
            ok_99, _ = has_verified_test_evidence("TST-NFR-099", repo_root=tmp_root, test_results=archived, method_links=links)
            self.assertTrue(ok_1)
            self.assertFalse(ok_3, "Skipped method in archived baseline must not verify TST-NFR-003")
            self.assertFalse(ok_99, "Comment-only TST-NFR-099 must not verify")

    @tst("TST-PRO-148.2")
    def test_generate_test_evidence_ingests_python_results_json_and_verifies_c01_ac2(self):
        """ATT-10106 / Q49-04: Python testcases from python_junit_summary.json correlate @tst methods into weekly baselines & satisfy C-01 AC 2."""
        try:
            from tools.generate_test_evidence import main as gte_main
            from tools.verify_requirement_governance import verify_verified_test_evidence
        except ImportError:
            from generate_test_evidence import main as gte_main  # type: ignore
            from verify_requirement_governance import verify_verified_test_evidence  # type: ignore

        with tempfile.TemporaryDirectory() as tmp_root:
            tst_dir = os.path.join(tmp_root, "docs", "tests")
            tools_dir = os.path.join(tmp_root, "tools")
            results_dir = os.path.join(tmp_root, "app", "build", "test-results", "testDebugUnitTest")
            out_dir = os.path.join(tmp_root, "docs", "engineering", "test_evidence")
            os.makedirs(tst_dir, exist_ok=True)
            os.makedirs(tools_dir, exist_ok=True)
            os.makedirs(results_dir, exist_ok=True)

            with open(os.path.join(tst_dir, "tst_pro.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### TST-PRO-099: Method-Level Gate [Verified]\n- **Requirement(s)**: `REQ-PRO-099`\n\n"
                    "### TST-PRO-147: Flake Register [Verified]\n- **Requirement(s)**: `REQ-PRO-147`\n"
                )
            with open(os.path.join(tools_dir, "test_sample_pro.py"), "w", encoding="utf-8") as f:
                f.write(
                    "import unittest\n"
                    "from verify_requirement_governance import tst\n"
                    "class SampleProTest(unittest.TestCase):\n"
                    '    @tst("TST-PRO-099")\n'
                    "    def test_gate_method(self):\n"
                    "        pass\n"
                    '    @tst("TST-PRO-147")\n'
                    "    def test_flake_method(self):\n"
                    "        pass\n"
                )
            with open(os.path.join(results_dir, "TEST-com.example.AndroidDummyTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.AndroidDummyTest" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                    '<testcase classname="com.example.AndroidDummyTest" name="testAndroid" time="0.1"/></testsuite>'
                )

            py_json = os.path.join(tmp_root, "python_junit_summary.json")
            with open(py_json, "w", encoding="utf-8") as f:
                json.dump({
                    "schema_version": "1.0.0",
                    "totals": {"suites": 1, "tests": 2, "passed": 2, "failures": 0, "errors": 0, "skipped": 0, "time_seconds": 0.05},
                    "testcases": [
                        {
                            "test_id": "tools/test_sample_pro.py::SampleProTest.test_gate_method",
                            "source_file": "tools/test_sample_pro.py",
                            "classname": "test_sample_pro.SampleProTest",
                            "name": "test_gate_method",
                            "status": "PASS",
                            "duration_s": 0.02,
                            "message": "",
                        },
                        {
                            "test_id": "tools/test_sample_pro.py::SampleProTest.test_flake_method",
                            "source_file": "tools/test_sample_pro.py",
                            "classname": "test_sample_pro.SampleProTest",
                            "name": "test_flake_method",
                            "status": "PASS",
                            "duration_s": 0.03,
                            "message": "",
                        },
                    ],
                }, f)

            rc = gte_main([
                "--target", "weekly_2026_KW50",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--python-results-json", py_json,
                "--out-dir", out_dir,
                "--commit", "abcd12345678",
                "--no-kover",
                "--min-tests", "1",
            ])
            self.assertEqual(rc, 0)

            json_path = os.path.join(out_dir, "weekly_2026_KW50.json")
            with open(json_path, "r", encoding="utf-8") as f:
                payload = json.load(f)
            self.assertEqual(payload["unit_tests"]["total"], 3)
            self.assertEqual(payload["python_tests"]["total"], 2)
            self.assertEqual(payload["tst_results"]["TST-PRO-099"]["status"], "PASS")
            self.assertEqual(payload["tst_results"]["TST-PRO-147"]["status"], "PASS")
            self.assertIn("test_gate_method", payload["passed_methods"]["test_sample_pro.SampleProTest"])

            # Verify C-01 AC 2 passes with 2 passing in baseline & 0 pending
            ok, diag = verify_verified_test_evidence(
                repo_root=tmp_root,
                baseline_json_path=json_path,
                diff_text="",
            )
            self.assertTrue(ok, diag)
            self.assertTrue(any("2 passing in baseline, 0 pending baseline rerun" in d for d in diag), diag)

            # Negative: if test_flake_method was omitted from Python results while SampleProTest ran, C-01 AC 2 catches it
            with open(py_json, "w", encoding="utf-8") as f:
                json.dump({
                    "schema_version": "1.0.0",
                    "totals": {"suites": 1, "tests": 1, "passed": 1, "failures": 0, "errors": 0, "skipped": 0, "time_seconds": 0.02},
                    "testcases": [
                        {
                            "test_id": "tools/test_sample_pro.py::SampleProTest.test_gate_method",
                            "source_file": "tools/test_sample_pro.py",
                            "classname": "test_sample_pro.SampleProTest",
                            "name": "test_gate_method",
                            "status": "PASS",
                            "duration_s": 0.02,
                            "message": "",
                        },
                    ],
                }, f)
            _, json_path_partial, _ = generate_test_evidence(
                target_id="weekly_2026_KW50_partial",
                target_type="generic",
                repo_root=tmp_root,
                results_dir=results_dir,
                python_results_json_path=py_json,
                out_dir=out_dir,
                commit_sha="abcd12345678",
                skip_kover=True,
                min_tests=1,
            )
            ok_part, diag_part = verify_verified_test_evidence(
                repo_root=tmp_root,
                baseline_json_path=json_path_partial,
                diff_text="",
            )
            self.assertFalse(ok_part)
            self.assertTrue(any("TST-PRO-147" in d and "0 passing baseline testcases" in d for d in diag_part), diag_part)

    def _init_git_repo_with_sample_suite(self, tmp_root: str) -> tuple:
        """Initializes a clean committed git repo with minimal JUnit/Kover/TST fixtures for weekly baseline tests."""
        def _git(*args):
            subprocess.run(["git", *args], cwd=tmp_root, check=True, capture_output=True, text=True)

        _git("init", "-b", "develop")
        _git("config", "user.email", "test@example.com")
        _git("config", "user.name", "Test User")

        with open(os.path.join(tmp_root, ".gitignore"), "w", encoding="utf-8") as f:
            f.write("app/build/\n.gradle/\n")
        tst_dir = os.path.join(tmp_root, "docs", "tests")
        test_pkg = os.path.join(tmp_root, "app", "src", "test", "java", "com", "example")
        os.makedirs(tst_dir, exist_ok=True)
        os.makedirs(test_pkg, exist_ok=True)
        with open(os.path.join(tst_dir, "tst_pro.md"), "w", encoding="utf-8") as f:
            f.write("### TST-PRO-900: Sample Verified Spec [Verified]\n- **Requirement(s)**: `REQ-PRO-900`\n")
        with open(os.path.join(test_pkg, "SampleBaselineTest.kt"), "w", encoding="utf-8") as f:
            f.write(
                "package com.example\n"
                "class SampleBaselineTest {\n"
                '    @Test @Tst("TST-PRO-900") fun testBaselinePass() {}\n'
                "}\n"
            )
        _git("add", ".")
        _git("commit", "-m", "ATT-10124: initial committed baseline")
        head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp_root, text=True).strip()

        results_dir = os.path.join(tmp_root, "app", "build", "test-results", "testDebugUnitTest")
        os.makedirs(results_dir, exist_ok=True)
        with open(os.path.join(results_dir, "TEST-com.example.SampleBaselineTest.xml"), "w", encoding="utf-8") as f:
            f.write(
                '<testsuite name="com.example.SampleBaselineTest" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                '<testcase classname="com.example.SampleBaselineTest" name="testBaselinePass" time="0.1"/></testsuite>'
            )
        out_dir = os.path.join(tmp_root, "docs", "engineering", "test_evidence")
        return head_sha, results_dir, out_dir

    @tst("TST-PRO-153.1")
    def test_weekly_dirty_tree_rejection_allow_dirty_override_and_commit_binding(self):
        """ATT-10124 / C49-03: Refuse dirty tree on weekly_* unless --allow-dirty-non-baseline; bind HEAD + reachability on clean commit."""
        try:
            from tools.generate_test_evidence import main as gte_main
        except ImportError:
            from generate_test_evidence import main as gte_main  # type: ignore

        with tempfile.TemporaryDirectory() as tmp_root:
            head_sha, results_dir, out_dir = self._init_git_repo_with_sample_suite(tmp_root)

            # 1. Dirty tracked modification + untracked file -> weekly_* must refuse
            untracked = os.path.join(tmp_root, "uncommitted_fix.txt")
            with open(untracked, "w", encoding="utf-8") as f:
                f.write("uncommitted lint fix\n")

            with self.assertRaises(ValueError) as ctx:
                generate_test_evidence(
                    target_id="weekly_2026_KW50",
                    target_type="generic",
                    repo_root=tmp_root,
                    results_dir=results_dir,
                    out_dir=out_dir,
                    skip_kover=True,
                    min_tests=1,
                )
            self.assertIn("dirty working tree", str(ctx.exception))

            rc_dirty = gte_main([
                "--target", "weekly_2026_KW50",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
            ])
            self.assertEqual(rc_dirty, 1)
            self.assertFalse(os.path.exists(os.path.join(out_dir, "weekly_2026_KW50.json")))

            # 2. Explicit --allow-dirty-non-baseline succeeds and marks non_baseline_dirty_tree=true
            rc_override = gte_main([
                "--target", "weekly_2026_KW50_dirty",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
                "--allow-dirty-non-baseline",
            ])
            self.assertEqual(rc_override, 0)
            with open(os.path.join(out_dir, "weekly_2026_KW50_dirty.json"), "r", encoding="utf-8") as f:
                dirty_payload = json.load(f)
            self.assertTrue(dirty_payload["non_baseline_dirty_tree"])
            self.assertFalse(dirty_payload["commit_metadata"]["clean_tree"])
            self.assertTrue(dirty_payload["commit_metadata"]["non_baseline_dirty_tree"])
            with open(os.path.join(out_dir, "weekly_2026_KW50_dirty.md"), "r", encoding="utf-8") as f:
                self.assertIn("NON-BASELINE (DIRTY WORKING TREE OVERRIDE", f.read())

            # Clean up dirty/non-baseline files before clean-tree baseline generation
            os.remove(untracked)
            for fn in os.listdir(out_dir):
                os.remove(os.path.join(out_dir, fn))

            # 3. Stale --commit different from HEAD is rejected on clean weekly_* baseline
            with self.assertRaises(ValueError) as stale_ctx:
                generate_test_evidence(
                    target_id="weekly_2026_KW50",
                    target_type="generic",
                    repo_root=tmp_root,
                    results_dir=results_dir,
                    out_dir=out_dir,
                    commit_sha="0000000000000000",
                    skip_kover=True,
                    min_tests=1,
                )
            self.assertIn("stale/mismatched commit", str(stale_ctx.exception))

            # 4. Clean tree binds exact git rev-parse HEAD & branch/reachability metadata
            rc_clean = gte_main([
                "--target", "weekly_2026_KW50",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
            ])
            self.assertEqual(rc_clean, 0)
            with open(os.path.join(out_dir, "weekly_2026_KW50.json"), "r", encoding="utf-8") as f:
                clean_payload = json.load(f)
            self.assertEqual(clean_payload["commit"], head_sha)
            self.assertNotIn("non_baseline_dirty_tree", clean_payload)
            meta = clean_payload["commit_metadata"]
            self.assertEqual(meta["head_commit"], head_sha)
            self.assertEqual(meta["branch"], "develop")
            self.assertFalse(meta["is_detached"])
            self.assertIn("develop", meta["reachable_branches"])
            self.assertTrue(meta["is_reachable_on_branch"])
            self.assertTrue(meta["clean_tree"])

    @tst("TST-PRO-153.1")
    def test_weekly_rerun_provenance_and_sha256_manifest_verification(self):
        """ATT-10124 / C49-03: Persist first-run failures & rerun provenance, write verified SHA-256 manifest, and exclude *.manifest.json from baseline discovery."""
        try:
            from tools.generate_test_evidence import (
                main as gte_main,
                verify_weekly_evidence_manifest,
            )
            from tools.verify_requirement_governance import load_archived_baseline_test_results
        except ImportError:
            from generate_test_evidence import (  # type: ignore
                main as gte_main,
                verify_weekly_evidence_manifest,
            )
            from verify_requirement_governance import load_archived_baseline_test_results  # type: ignore

        with tempfile.TemporaryDirectory() as tmp_root:
            head_sha, results_dir, out_dir = self._init_git_repo_with_sample_suite(tmp_root)

            rc = gte_main([
                "--target", "weekly_2026_KW50",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
                "--first-run-failures", "2",
                "--targeted-rerun-suites", "SampleBaselineTest,OtherFlakyTest",
                "--rerun-note", "Initial full run hit 2 failures; targeted rerun passed after fix commit.",
            ])
            self.assertEqual(rc, 0)

            json_path = os.path.join(out_dir, "weekly_2026_KW50.json")
            md_path = os.path.join(out_dir, "weekly_2026_KW50.md")
            manifest_path = os.path.join(out_dir, "weekly_2026_KW50.manifest.json")
            self.assertTrue(os.path.isfile(json_path))
            self.assertTrue(os.path.isfile(md_path))
            self.assertTrue(os.path.isfile(manifest_path))

            with open(json_path, "r", encoding="utf-8") as f:
                payload = json.load(f)
            prov = payload["rerun_provenance"]
            self.assertTrue(prov["had_first_run_failures"])
            self.assertEqual(prov["first_run_failures"], 2)
            self.assertEqual(prov["targeted_rerun_suites"], ["SampleBaselineTest", "OtherFlakyTest"])
            self.assertIn("targeted rerun passed", prov["rerun_note"])
            self.assertEqual(payload["manifest_file"], "weekly_2026_KW50.manifest.json")

            with open(md_path, "r", encoding="utf-8") as f:
                md_text = f.read()
            self.assertIn("first-run had 2 failure(s) before targeted re-run", md_text)
            self.assertIn("- **First-Run Failures (Pre-Rerun)**: 2", md_text)
            self.assertIn("`SampleBaselineTest`, `OtherFlakyTest`", md_text)
            self.assertIn("Initial full run hit 2 failures", md_text)

            with open(manifest_path, "r", encoding="utf-8") as mf:
                manifest = json.load(mf)
            self.assertEqual(manifest["commit_sha"], head_sha)
            self.assertEqual(manifest["timestamp_utc"], payload["timestamp"])
            with open(json_path, "rb") as jf:
                expected_json_sha = hashlib.sha256(jf.read()).hexdigest()
            with open(md_path, "rb") as mf_bin:
                expected_md_sha = hashlib.sha256(mf_bin.read()).hexdigest()
            self.assertEqual(manifest["files"]["weekly_2026_KW50.json"], expected_json_sha)
            self.assertEqual(manifest["files"]["weekly_2026_KW50.md"], expected_md_sha)

            ok_manifest, msg_manifest = verify_weekly_evidence_manifest(manifest_path)
            self.assertTrue(ok_manifest, msg_manifest)

            # Downstream loader must ignore weekly_2026_KW50.manifest.json and load weekly_2026_KW50.json
            loaded = load_archived_baseline_test_results(repo_root=tmp_root)
            self.assertIsNotNone(loaded)
            self.assertTrue(loaded["has_method_granularity"])
            self.assertEqual(loaded["summary"]["total"], 1)

            # Tampering with weekly_2026_KW50.json must fail manifest verification
            with open(json_path, "a", encoding="utf-8") as f:
                f.write(" ")
            ok_tampered, err_tampered = verify_weekly_evidence_manifest(manifest_path)
            self.assertFalse(ok_tampered)
            self.assertTrue(any("SHA-256 mismatch" in e for e in err_tampered), err_tampered)

    @tst("TST-PRO-153.2")
    def test_kw48_retro_annotated_invalid_worker_oom_while_preserving_raw_numbers(self):
        """ATT-10124 / C49-12: KW48 report displays explicit INVALID (worker OOM — ATT-9890) banner/fields while keeping raw metrics intact."""
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        kw48_md_path = os.path.join(repo_root, "docs", "engineering", "test_evidence", "weekly_2026_KW48.md")
        kw48_json_path = os.path.join(repo_root, "docs", "engineering", "test_evidence", "weekly_2026_KW48.json")

        self.assertTrue(os.path.isfile(kw48_md_path))
        self.assertTrue(os.path.isfile(kw48_json_path))

        with open(kw48_md_path, "r", encoding="utf-8") as f:
            md_text = f.read()
        self.assertIn("INVALID (worker OOM — ATT-9890)", md_text)
        self.assertNotIn("- **Status**: Measured", md_text)
        self.assertIn("`40.2%`", md_text)
        self.assertIn("`29.13%`", md_text)
        self.assertIn("8,806", md_text)
        self.assertIn("88.05%", md_text)
        self.assertIn("12.93%", md_text)
        self.assertIn("30.51%", md_text)

        with open(kw48_json_path, "r", encoding="utf-8") as f:
            data = json.load(f)
        self.assertEqual(data["validity_status"], "INVALID (worker OOM — ATT-9890)")
        self.assertIn("OutOfMemoryError", data["invalid_reason"])
        self.assertEqual(data["coverage"]["status"], "INVALID (worker OOM — ATT-9890)")
        self.assertEqual(data["coverage"]["validity_status"], "INVALID (worker OOM — ATT-9890)")
        self.assertIn("OutOfMemoryError", data["coverage"]["invalid_reason"])
        # Original raw numbers preserved untouched
        self.assertEqual(data["unit_tests"]["total"], 8806)
        self.assertEqual(data["coverage"]["global"]["line_percent"], 40.2)
        self.assertEqual(data["coverage"]["global"]["branch_percent"], 29.13)
        self.assertEqual(data["coverage"]["critical_packages"]["tracking"]["line_percent"], 88.05)
        self.assertEqual(data["coverage"]["critical_packages"]["filters"]["line_percent"], 12.93)
        self.assertEqual(data["coverage"]["critical_packages"]["sensors"]["line_percent"], 30.51)

    @tst("TST-PRO-153.1")
    def test_pass_reconciled_verdict_and_single_full_green_run_override(self):
        """ATT-10512 / C50-08: first_run_failures > 0 emits PASS (reconciled) unless --single-full-green-run passes."""
        try:
            from tools.generate_test_evidence import (
                OVERALL_RESULT_PASS,
                OVERALL_RESULT_PASS_RECONCILED,
                main as gte_main,
            )
        except ImportError:
            from generate_test_evidence import (  # type: ignore
                OVERALL_RESULT_PASS,
                OVERALL_RESULT_PASS_RECONCILED,
                main as gte_main,
            )

        with tempfile.TemporaryDirectory() as tmp_root:
            _, results_dir, out_dir = self._init_git_repo_with_sample_suite(tmp_root)

            # 1. first_run_failures > 0 without single-full-green-run -> PASS (reconciled)
            rc = gte_main([
                "--target", "weekly_2026_KW51",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
                "--first-run-failures", "4",
                "--targeted-rerun-suites", "SampleBaselineTest",
            ])
            self.assertEqual(rc, 0)
            with open(os.path.join(out_dir, "weekly_2026_KW51.json"), "r", encoding="utf-8") as f:
                rec_payload = json.load(f)
            with open(os.path.join(out_dir, "weekly_2026_KW51.md"), "r", encoding="utf-8") as f:
                rec_md = f.read()
            with open(os.path.join(out_dir, "weekly_2026_KW51.manifest.json"), "r", encoding="utf-8") as f:
                rec_man = json.load(f)
            self.assertEqual(rec_payload["overall_result"], OVERALL_RESULT_PASS_RECONCILED)
            self.assertEqual(rec_man["overall_result"], OVERALL_RESULT_PASS_RECONCILED)
            self.assertIn("**Overall Test Result**: **PASS (reconciled)**", rec_md)

            # Commit weekly_2026_KW51 so the git working tree is clean for --single-full-green-run
            subprocess.run(["git", "add", "docs/engineering/test_evidence"], cwd=tmp_root, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-10512: commit reconciled KW51"], cwd=tmp_root, check=True, capture_output=True)

            # 2. --single-full-green-run rejects targeted-rerun-suites, feature/* branch, and dirty/non-git trees
            with self.assertRaises(ValueError) as ctx_rerun:
                generate_test_evidence(
                    target_id="weekly_2026_KW51_bad",
                    target_type="generic",
                    repo_root=tmp_root,
                    results_dir=results_dir,
                    out_dir=out_dir,
                    skip_kover=True,
                    min_tests=1,
                    first_run_failures=4,
                    targeted_rerun_suites=["SampleBaselineTest"],
                    single_full_green_run=True,
                )
            self.assertIn("--targeted-rerun-suites", str(ctx_rerun.exception))

            rc_bad_rerun = gte_main([
                "--target", "weekly_2026_KW51_bad_rerun",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
                "--first-run-failures", "4",
                "--targeted-rerun-suites", "SampleBaselineTest",
                "--single-full-green-run",
            ])
            self.assertEqual(rc_bad_rerun, 1)

            # Reject on feature/* branch (unintegrated SHA)
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9999"], cwd=tmp_root, check=True, capture_output=True)
            with open(os.path.join(tmp_root, "feat_only.txt"), "w", encoding="utf-8") as f:
                f.write("feat only\n")
            subprocess.run(["git", "add", "feat_only.txt"], cwd=tmp_root, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-9999: feature commit"], cwd=tmp_root, check=True, capture_output=True)
            rc_bad_feat = gte_main([
                "--target", "weekly_2026_KW51_bad_feat",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
                "--first-run-failures", "4",
                "--single-full-green-run",
            ])
            self.assertEqual(rc_bad_feat, 1)
            subprocess.run(["git", "checkout", "develop"], cwd=tmp_root, check=True, capture_output=True)

            # Reject outside git repo (clean_tree is None, no integrated SHA)
            with tempfile.TemporaryDirectory() as non_git:
                rc_non_git = gte_main([
                    "--target", "weekly_2026_KW51_nongit",
                    "--repo-root", non_git,
                    "--test-results-dir", results_dir,
                    "--out-dir", os.path.join(non_git, "ev"),
                    "--commit", "abcd1234",
                    "--no-kover",
                    "--min-tests", "1",
                    "--single-full-green-run",
                ])
                self.assertEqual(rc_non_git, 1)

            # 3. --single-full-green-run on clean develop branch without --targeted-rerun-suites -> PASS
            rc_green = gte_main([
                "--target", "weekly_2026_KW51_green",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
                "--first-run-failures", "4",
                "--single-full-green-run",
            ])
            self.assertEqual(rc_green, 0)
            with open(os.path.join(out_dir, "weekly_2026_KW51_green.json"), "r", encoding="utf-8") as f:
                green_payload = json.load(f)
            with open(os.path.join(out_dir, "weekly_2026_KW51_green.md"), "r", encoding="utf-8") as f:
                green_md = f.read()
            self.assertEqual(green_payload["overall_result"], OVERALL_RESULT_PASS)
            self.assertTrue(green_payload["rerun_provenance"]["single_full_green_run"])
            self.assertIn("**Overall Test Result**: **PASS**", green_md)

    @tst("TST-PRO-153.1")
    def test_weekly_drift_since_baseline_reports_main_and_test_changes(self):
        """ATT-10512 / C50-01 AC 3: Weekly evidence computes app/src/main and app/src/test drift since prior baseline."""
        try:
            from tools.generate_test_evidence import main as gte_main
        except ImportError:
            from generate_test_evidence import main as gte_main  # type: ignore

        with tempfile.TemporaryDirectory() as tmp_root:
            base_sha, results_dir, out_dir = self._init_git_repo_with_sample_suite(tmp_root)

            # Generate prior KW50 baseline on base_sha and commit it cleanly
            self.assertEqual(gte_main([
                "--target", "weekly_2026_KW50",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
            ]), 0)
            subprocess.run(["git", "add", "docs/engineering/test_evidence"], cwd=tmp_root, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-10512: archive KW50 baseline"], cwd=tmp_root, check=True, capture_output=True)

            # Land 2 app/src/main files, 1 app/src/test file, and 1 docs/ file before KW51
            main_dir = os.path.join(tmp_root, "app", "src", "main", "java", "com", "example")
            test_dir = os.path.join(tmp_root, "app", "src", "test", "java", "com", "example")
            os.makedirs(main_dir, exist_ok=True)
            for fname in ("Alpha.kt", "Beta.kt"):
                with open(os.path.join(main_dir, fname), "w", encoding="utf-8") as f:
                    f.write(f"package com.example\nclass {fname[:-3]}\n")
            with open(os.path.join(test_dir, "AlphaTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example\nclass AlphaTest\n")
            with open(os.path.join(tmp_root, "docs", "notes.md"), "w", encoding="utf-8") as f:
                f.write("ignored in main/test drift\n")
            subprocess.run(["git", "add", "."], cwd=tmp_root, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-10512: code changes after KW50"], cwd=tmp_root, check=True, capture_output=True)

            self.assertEqual(gte_main([
                "--target", "weekly_2026_KW51",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
            ]), 0)
            with open(os.path.join(out_dir, "weekly_2026_KW51.json"), "r", encoding="utf-8") as f:
                kw51 = json.load(f)
            with open(os.path.join(out_dir, "weekly_2026_KW51.md"), "r", encoding="utf-8") as f:
                kw51_md = f.read()

            drift = kw51["drift_since_baseline"]
            self.assertTrue(drift["available"])
            self.assertEqual(drift["baseline_target"], "weekly_2026_KW50")
            self.assertEqual(drift["baseline_commit"], base_sha)
            self.assertEqual(drift["app_src_main_changed_count"], 2)
            self.assertEqual(drift["app_src_test_changed_count"], 1)
            self.assertIn("app/src/main/java/com/example/Alpha.kt", drift["app_src_main_changed"])
            self.assertIn("app/src/test/java/com/example/AlphaTest.kt", drift["app_src_test_changed"])
            self.assertIn("Drift Since Baseline", kw51_md)
            self.assertIn("`2` `app/src/main` file(s), `1` `app/src/test` file(s) changed", kw51_md)

    def test_att_10562_cli_merge_safety_fast_exit_and_force_override(self):
        """ATT-10562 / TST-PRO-162.5: generate_test_evidence CLI fast-exits 0 on merge-safety unless --force is passed."""
        import contextlib
        import io
        from unittest.mock import patch
        try:
            from tools.generate_test_evidence import main as gte_main
        except ImportError:
            from generate_test_evidence import main as gte_main

        with tempfile.TemporaryDirectory() as tmp_root:
            results_dir = os.path.join(tmp_root, "app", "build", "test-results")
            out_dir = os.path.join(tmp_root, "out")
            os.makedirs(results_dir, exist_ok=True)
            with open(os.path.join(results_dir, "TEST-One.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="One" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                        '<testcase name="t1" classname="One" time="0.1"/></testsuite>')

            mock_bm = unittest.mock.MagicMock()
            mock_bm.check_tier2_mode.return_value = {
                "mode": "merge-safety",
                "mode_label": "Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)",
                "reason": "within_24h_of_daily_tier2",
            }
            mock_bm.format_merge_safety_fast_exit_message.side_effect = (
                lambda s, r: f"FAST-EXIT {s}: Proceed directly to baseline_manager.py --tier2-mode auto"
            )

            buf = io.StringIO()
            with patch("tools.generate_test_evidence._load_sibling_baseline_manager", return_value=mock_bm), \
                 contextlib.redirect_stdout(buf):
                rc_skip = gte_main([
                    "--sprint", "2026-12-14_01_Früh",
                    "--repo-root", tmp_root,
                    "--test-results-dir", results_dir,
                    "--out-dir", out_dir,
                    "--commit", "deadbeef",
                    "--no-kover",
                    "--min-tests", "1",
                ])
            self.assertEqual(rc_skip, 0)
            self.assertIn("baseline_manager.py --tier2-mode auto", buf.getvalue())
            self.assertFalse(os.path.exists(os.path.join(out_dir, "sprint_2026-12-14_01_Früh.json")))
            mock_bm.check_tier2_mode.assert_called_once()

            # --force bypasses merge-safety guard and generates files
            with patch("tools.generate_test_evidence._load_sibling_baseline_manager", return_value=mock_bm):
                rc_force = gte_main([
                    "--sprint", "2026-12-14_01_Früh",
                    "--repo-root", tmp_root,
                    "--test-results-dir", results_dir,
                    "--out-dir", out_dir,
                    "--commit", "deadbeef",
                    "--no-kover",
                    "--min-tests", "1",
                    "--force",
                ])
            self.assertEqual(rc_force, 0)
            self.assertTrue(os.path.isfile(os.path.join(out_dir, "sprint_2026-12-14_01_Früh.json")))

    def test_c51_10_weekly_first_run_failures_logged_to_custom_flake_register_idempotently(self):
        """ATT-10799 / C51-10: Weekly first-run failures log to flake_register.jsonl with detection_mode='weekly_first_run' idempotently."""
        try:
            from tools.generate_test_evidence import main as gte_main
        except ImportError:
            from generate_test_evidence import main as gte_main  # type: ignore

        with tempfile.TemporaryDirectory() as tmp_root, tempfile.TemporaryDirectory() as ext_dir:
            _, results_dir, out_dir = self._init_git_repo_with_sample_suite(tmp_root)
            # Add a second passing test in results_dir (simulating targeted rerun after initial failure)
            elev_dir = os.path.join(tmp_root, "app", "src", "test", "java", "com", "atrainingtracker", "ui", "map")
            os.makedirs(elev_dir, exist_ok=True)
            with open(os.path.join(results_dir, "TEST-com.atrainingtracker.ui.map.ElevationSmoothingMathTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.atrainingtracker.ui.map.ElevationSmoothingMathTest" tests="1" failures="0" errors="0" skipped="0" time="0.03">'
                    '<testcase classname="com.atrainingtracker.ui.map.ElevationSmoothingMathTest" name="testHighDensityBenchmark_10000Points" time="0.03"/></testsuite>'
                )

            # Prior snapshot dir where ElevationSmoothingMathTest failed in the initial full run
            first_run_dir = os.path.join(ext_dir, "first_run_snapshot")
            os.makedirs(first_run_dir, exist_ok=True)
            with open(os.path.join(first_run_dir, "TEST-com.atrainingtracker.ui.map.ElevationSmoothingMathTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.atrainingtracker.ui.map.ElevationSmoothingMathTest" tests="1" failures="1" errors="0" skipped="0" time="0.06">'
                    '<testcase classname="com.atrainingtracker.ui.map.ElevationSmoothingMathTest" name="testHighDensityBenchmark_10000Points" time="0.06">'
                    '<failure message="56ms > 50ms">budget exceeded</failure></testcase></testsuite>'
                )

            custom_reg = os.path.join(ext_dir, "custom_metrics", "flake_register.jsonl")
            out_dir_ext = os.path.join(ext_dir, "test_evidence")

            rc1 = gte_main([
                "--target", "weekly_2026_KW51",
                "--repo-root", tmp_root,
                "--merge-results-dir", first_run_dir,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
                "--first-run-failures", "2",
                "--targeted-rerun-suites", "ElevationSmoothingMathTest",
                "--first-run-failed-tests", "com.example.SampleBaselineTest#testBaselinePass,Gradle :app:testDebugUnitTest batch 1/2 exited non-zero",
                "--flake-register", custom_reg,
                "--ticket", "ATT-10755",
            ])
            self.assertEqual(rc1, 0)
            self.assertTrue(os.path.isfile(custom_reg))

            with open(custom_reg, "r", encoding="utf-8") as f:
                rows = [json.loads(line) for line in f if line.strip()]
            self.assertEqual(len(rows), 2)
            by_tid = {r["test_id"]: r for r in rows}
            self.assertIn("com.atrainingtracker.ui.map.ElevationSmoothingMathTest.testHighDensityBenchmark_10000Points", by_tid)
            self.assertIn("com.example.SampleBaselineTest.testBaselinePass", by_tid)
            for row in rows:
                self.assertEqual(row["detection_mode"], "weekly_first_run")
                self.assertEqual(row["iso_week"], "2026-KW51")
                self.assertEqual(row["ticket_key"], "ATT-10755")
                self.assertEqual(row["transition"], "FULL_RUN_FAIL->TARGETED_PASS")
                self.assertEqual(row["root_cause_status"], "open")
                self.assertTrue(row["test_class"])
                self.assertTrue(row["test_method"])

            # Re-run on the same commit/week with a different timestamp -> strictly idempotent (no duplicate rows)
            _, _, payload2 = generate_test_evidence(
                target_id="weekly_2026_KW51",
                target_type="generic",
                repo_root=tmp_root,
                merge_results_dirs=[first_run_dir],
                results_dir=results_dir,
                out_dir=os.path.join(ext_dir, "out_rerun"),
                timestamp="2026-12-21T00:00:00+00:00",
                skip_kover=True,
                min_tests=1,
                first_run_failures=2,
                targeted_rerun_suites=["ElevationSmoothingMathTest"],
                first_run_failed_tests=["com.example.SampleBaselineTest.testBaselinePass"],
                flake_register_path=custom_reg,
                ticket_key="ATT-10755",
                allow_dirty_non_baseline=True,
            )
            with open(custom_reg, "r", encoding="utf-8") as f:
                rows_after = [json.loads(line) for line in f if line.strip()]
            self.assertEqual(len(rows_after), 2)
            self.assertEqual(payload2["rerun_provenance"]["weekly_flake_register_appended"], 0)

            # Non-weekly sprint target must not write weekly_first_run entries
            sprint_reg = os.path.join(ext_dir, "custom_metrics", "sprint_flake.jsonl")
            generate_test_evidence(
                target_id="sprint_2026-12-21_01_Früh",
                target_type="sprint",
                repo_root=tmp_root,
                results_dir=results_dir,
                out_dir=out_dir,
                skip_kover=True,
                min_tests=1,
                first_run_failed_tests=["com.example.SampleBaselineTest.testBaselinePass"],
                flake_register_path=sprint_reg,
            )
            self.assertFalse(os.path.exists(sprint_reg))

    def test_c51_13_prior_baseline_drift_uses_integrated_commit_and_renders_evidence_as_of(self):
        """ATT-10799 / C51-13: Prior weekly drift resolves via integrated_commit (fallback to commit only if absent) and weekly MD includes Evidence As-Of."""
        try:
            from tools.generate_test_evidence import _find_prior_weekly_baseline
        except ImportError:
            from generate_test_evidence import _find_prior_weekly_baseline  # type: ignore

        with tempfile.TemporaryDirectory() as tmp_root:
            base_sha, results_dir, out_dir = self._init_git_repo_with_sample_suite(tmp_root)
            os.makedirs(out_dir, exist_ok=True)

            # Create an orphaned pre-squash commit on a side branch and delete the branch
            subprocess.run(["git", "checkout", "-b", "feature/ATT-10438"], cwd=tmp_root, check=True, capture_output=True)
            with open(os.path.join(tmp_root, "orphan.txt"), "w", encoding="utf-8") as f:
                f.write("orphan\n")
            subprocess.run(["git", "add", "orphan.txt"], cwd=tmp_root, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-10438: pre-squash"], cwd=tmp_root, check=True, capture_output=True)
            orphan_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp_root, text=True).strip()
            subprocess.run(["git", "checkout", "develop"], cwd=tmp_root, check=True, capture_output=True)
            subprocess.run(["git", "branch", "-D", "feature/ATT-10438"], cwd=tmp_root, check=True, capture_output=True)

            # Case 1: integrated_commit present alongside orphaned commit -> resolves integrated_commit
            kw50_json = os.path.join(out_dir, "weekly_2026_KW50.json")
            with open(kw50_json, "w", encoding="utf-8") as f:
                json.dump({
                    "target": "weekly_2026_KW50",
                    "commit": orphan_sha,
                    "integrated_commit": base_sha,
                }, f)

            resolved = _find_prior_weekly_baseline(out_dir, "weekly_2026_KW51", repo_root=tmp_root)
            self.assertEqual(resolved, ("weekly_2026_KW50", base_sha))

            # Add 1 app/src/main file on develop and generate weekly_2026_KW51
            main_dir = os.path.join(tmp_root, "app", "src", "main", "java", "com", "example")
            os.makedirs(main_dir, exist_ok=True)
            with open(os.path.join(main_dir, "NewFeature.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example\nclass NewFeature\n")
            subprocess.run(["git", "add", "."], cwd=tmp_root, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-10799: land NewFeature"], cwd=tmp_root, check=True, capture_output=True)
            kw51_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp_root, text=True).strip()

            md_path, json_path, payload = generate_test_evidence(
                target_id="weekly_2026_KW51",
                target_type="generic",
                repo_root=tmp_root,
                results_dir=results_dir,
                out_dir=out_dir,
                timestamp="2026-12-25T12:00:00+00:00",
                skip_kover=True,
                min_tests=1,
            )
            self.assertEqual(payload["drift_since_baseline"]["baseline_commit"], base_sha)
            self.assertTrue(payload["drift_since_baseline"]["available"])
            self.assertEqual(payload["drift_since_baseline"]["app_src_main_changed_count"], 1)
            with open(md_path, "r", encoding="utf-8") as f:
                md_text = f.read()
            self.assertIn(f"- **Evidence As-Of**: `2026-12-25T12:00:00+00:00` @ `{kw51_sha}`", md_text)

            # Case 2: integrated_commit absent/empty -> falls back to commit (or git landing commit if commit is orphaned)
            with open(kw50_json, "w", encoding="utf-8") as f:
                json.dump({
                    "target": "weekly_2026_KW50",
                    "commit": base_sha,
                    "integrated_commit": "",
                }, f)
            resolved_fallback = _find_prior_weekly_baseline(out_dir, "weekly_2026_KW51", repo_root=tmp_root)
            self.assertEqual(resolved_fallback, ("weekly_2026_KW50", base_sha))

    def test_c51_09_weekly_evidence_clarifies_android_vs_python_vs_combined_totals(self):
        """ATT-10799 / C51-09: Weekly JSON and Markdown unambiguously separate Android-only, Python-only, and combined totals."""
        with tempfile.TemporaryDirectory() as tmp_root, tempfile.TemporaryDirectory() as ext_dir:
            _, results_dir, out_dir = self._init_git_repo_with_sample_suite(tmp_root)
            with open(os.path.join(results_dir, "TEST-com.example.ExtraTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.ExtraTest" tests="2" failures="0" errors="0" skipped="0" time="0.2">'
                    '<testcase classname="com.example.ExtraTest" name="t1" time="0.1"/>'
                    '<testcase classname="com.example.ExtraTest" name="t2" time="0.1"/></testsuite>'
                )
            py_json = os.path.join(ext_dir, "python_junit_summary.json")
            with open(py_json, "w", encoding="utf-8") as f:
                json.dump({
                    "schema_version": "1.0.0",
                    "testcases": [
                        {"classname": "test_a.A", "name": "test_one", "status": "PASS", "duration_s": 0.01},
                        {"classname": "test_a.A", "name": "test_two", "status": "PASS", "duration_s": 0.01},
                    ],
                }, f)

            md_path, json_path, payload = generate_test_evidence(
                target_id="weekly_2026_KW51",
                target_type="generic",
                repo_root=tmp_root,
                results_dir=results_dir,
                python_results_json_path=py_json,
                out_dir=out_dir,
                skip_kover=True,
                min_tests=1,
            )
            self.assertEqual(payload["unit_tests"]["total"], 5)
            self.assertEqual(payload["android_tests"]["total"], 3)
            self.assertEqual(payload["python_tests"]["total"], 2)
            self.assertEqual(payload["test_totals_breakdown"]["android"]["total"], 3)
            self.assertEqual(payload["test_totals_breakdown"]["python"]["total"], 2)
            self.assertEqual(payload["test_totals_breakdown"]["combined"]["total"], 5)
            self.assertTrue(payload["test_totals_breakdown"]["unit_tests_is_combined"])

            with open(md_path, "r", encoding="utf-8") as f:
                md_text = f.read()
            self.assertIn("- **Combined Total Tests Executed (Android + Python)**: 5 (3 Android + 2 Python)", md_text)
            self.assertIn("- **Android-Only Unit Tests**: 3/3 passed", md_text)
            self.assertIn("- **Python Tooling Tests Included**: 2/2 passed", md_text)

    def test_q50_10_lint_status_errors_seconds_xml_parsing_and_tier2_failure_gate(self):
        """ATT-10508 (Q50-10): Record lint_status/lint_errors/lint_seconds in .md/.json, parse lint-results-*.xml, and fail on non-baseline errors unless --allow-failure."""
        try:
            from tools.generate_test_evidence import (
                main as gte_main,
                parse_lint_results_xml,
                resolve_lint_evidence,
            )
        except ImportError:
            from generate_test_evidence import (  # type: ignore
                main as gte_main,
                parse_lint_results_xml,
                resolve_lint_evidence,
            )

        with tempfile.TemporaryDirectory() as tmp_root:
            _, results_dir, out_dir = self._init_git_repo_with_sample_suite(tmp_root)

            # 1. Backwards-compatible default when no lint flags and no lint XML exist -> NOT_RUN
            _, json_default, payload_default = generate_test_evidence(
                target_id="sprint_2026-12-26_02_Spät",
                target_type="sprint",
                repo_root=tmp_root,
                results_dir=results_dir,
                out_dir=out_dir,
                skip_kover=True,
                min_tests=1,
            )
            self.assertEqual(payload_default["lint_status"], "NOT_RUN")
            self.assertEqual(payload_default["lint_errors"], 0)
            self.assertIsNone(payload_default["lint_seconds"])
            md_default = open(json_default[:-5] + ".md", "r", encoding="utf-8").read()
            self.assertIn("- **lint_status**: `NOT_RUN`", md_default)
            self.assertIn("- **lint_errors**: `0`", md_default)
            self.assertIn("- **lint_seconds**: `N/A`", md_default)

            # 2. Auto-parse mirrored lint-results-playDebug.xml + lint-results-debug.xml (Warnings only -> PASS)
            reports_dir = os.path.join(tmp_root, "app", "build", "reports")
            os.makedirs(reports_dir, exist_ok=True)
            warn_xml = (
                '<?xml version="1.0" encoding="UTF-8"?>\n'
                '<issues format="6">\n'
                '  <issue id="ObsoleteSdkInt" severity="Warning" message="Old check">\n'
                '    <location file="src/main/java/com/example/Foo.kt" line="10"/>\n'
                '  </issue>\n'
                '</issues>\n'
            )
            play_xml = os.path.join(reports_dir, "lint-results-playDebug.xml")
            debug_xml = os.path.join(reports_dir, "lint-results-debug.xml")
            with open(play_xml, "w", encoding="utf-8") as f:
                f.write(warn_xml)
            with open(debug_xml, "w", encoding="utf-8") as f:
                f.write(warn_xml)

            rc_pass = gte_main([
                "--target", "weekly_2026_KW52",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--no-run-python-tests",
                "--min-tests", "1",
                "--allow-dirty-non-baseline",
                "--lint-seconds", "41.25",
            ])
            self.assertEqual(rc_pass, 0)
            kw_json = os.path.join(out_dir, "weekly_2026_KW52.json")
            kw_manifest = os.path.join(out_dir, "weekly_2026_KW52.manifest.json")
            kw_md = os.path.join(out_dir, "weekly_2026_KW52.md")
            with open(kw_json, "r", encoding="utf-8") as f:
                kw_data = json.load(f)
            with open(kw_manifest, "r", encoding="utf-8") as f:
                kw_man_data = json.load(f)
            with open(kw_md, "r", encoding="utf-8") as f:
                kw_md_text = f.read()
            self.assertEqual(kw_data["lint_status"], "PASS")
            self.assertEqual(kw_data["lint_errors"], 0)
            self.assertEqual(kw_data["lint_seconds"], 41.25)
            self.assertEqual(kw_data["lint"]["lint_warnings"], 1)  # deduplicated mirror
            self.assertEqual(kw_man_data["lint_status"], "PASS")
            self.assertEqual(kw_man_data["lint_errors"], 0)
            self.assertEqual(kw_man_data["lint_seconds"], 41.25)
            self.assertIn("- **lint_status**: `PASS`", kw_md_text)
            self.assertIn("- **lint_errors**: `0`", kw_md_text)
            self.assertIn("- **lint_seconds**: `41.25`", kw_md_text)

            # 3. Baseline exclusion: issue present in app/lint-baseline.xml is ignored; non-baseline Error/Fatal fails
            baseline_xml = os.path.join(tmp_root, "app", "lint-baseline.xml")
            with open(baseline_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="utf-8"?>\n'
                    '<issues format="6" type="baseline">\n'
                    '  <issue id="Recycle" message="Baselined leak">\n'
                    '    <location file="src/main/java/com/example/Old.java" line="42"/>\n'
                    '  </issue>\n'
                    '</issues>\n'
                )
            with open(play_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<issues format="6">\n'
                    '  <issue id="Recycle" severity="Error" message="Baselined leak">\n'
                    '    <location file="src/main/java/com/example/Old.java" line="42"/>\n'
                    '  </issue>\n'
                    '</issues>\n'
                )
            os.remove(debug_xml)
            parsed_baselined = parse_lint_results_xml([play_xml], repo_root=tmp_root)
            self.assertEqual(parsed_baselined["lint_errors"], 0)
            self.assertEqual(parsed_baselined["baselined_filtered"], 1)

            # Add non-baseline Error + Fatal
            with open(play_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<issues format="6">\n'
                    '  <issue id="Recycle" severity="Error" message="Baselined leak">\n'
                    '    <location file="src/main/java/com/example/Old.java" line="42"/>\n'
                    '  </issue>\n'
                    '  <issue id="NewApi" severity="Error" message="Requires API 34">\n'
                    '    <location file="src/main/java/com/example/New.kt" line="15"/>\n'
                    '  </issue>\n'
                    '  <issue id="FatalIssue" severity="Fatal" message="Manifest broken">\n'
                    '    <location file="src/main/AndroidManifest.xml" line="8"/>\n'
                    '  </issue>\n'
                    '</issues>\n'
                )
            res_fail = resolve_lint_evidence(repo_root=tmp_root, lint_seconds=12.5)
            self.assertEqual(res_fail["lint_status"], "FAIL")
            self.assertEqual(res_fail["lint_errors"], 2)
            self.assertEqual(len(res_fail["error_findings"]), 2)

            # Must fail Tier-2 non-zero without --allow-failure
            rc_fail = gte_main([
                "--sprint", "2026-12-26_02_Spät",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
                "--force",
                "--lint-seconds", "12.5",
            ])
            self.assertNotEqual(rc_fail, 0)

            # Succeeds when --allow-failure is passed, recording FAIL + error count + duration
            rc_override = gte_main([
                "--sprint", "2026-12-26_02_Spät",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
                "--force",
                "--lint-seconds", "12.5",
                "--allow-failure",
            ])
            self.assertEqual(rc_override, 0)
            with open(os.path.join(out_dir, "sprint_2026-12-26_02_Spät.json"), "r", encoding="utf-8") as f:
                ov_data = json.load(f)
            with open(os.path.join(out_dir, "sprint_2026-12-26_02_Spät.md"), "r", encoding="utf-8") as f:
                ov_md = f.read()
            self.assertEqual(ov_data["lint_status"], "FAIL")
            self.assertEqual(ov_data["lint_errors"], 2)
            self.assertEqual(ov_data["lint_seconds"], 12.5)
            self.assertEqual(ov_data["overall_result"], "FAIL")
            self.assertIn("- **lint_status**: `FAIL`", ov_md)
            self.assertIn("- **lint_errors**: `2`", ov_md)
            self.assertIn("- **lint_seconds**: `12.50`", ov_md)
            self.assertIn("New.kt:15 [NewApi/Error]", ov_md)

            # 4. Explicit SKIPPED does not pick up stale XML on disk when --lint-xml is absent
            res_skip = resolve_lint_evidence(repo_root=tmp_root, lint_status="SKIPPED", lint_seconds=0.0)
            self.assertEqual(res_skip["lint_status"], "SKIPPED")
            self.assertEqual(res_skip["lint_errors"], 0)
            self.assertEqual(res_skip["lint_seconds"], 0.0)

            # 5. Explicit --lint-status FAIL or --lint-errors > 0 without XML still fails unless --allow-failure
            rc_cli_err = gte_main([
                "--sprint", "2026-12-26_02_Spät",
                "--repo-root", tmp_root,
                "--test-results-dir", results_dir,
                "--out-dir", out_dir,
                "--no-kover",
                "--min-tests", "1",
                "--force",
                "--lint-status", "SKIPPED",
                "--lint-errors", "1",
            ])
            self.assertNotEqual(rc_cli_err, 0)

    def test_q50_10_bounce1_skipped_guard_stale_variant_xml_and_weekly_flake_fail_preservation(self):
        """ATT-10508 Bounce 1 (Findings 3 & 4): SKIPPED/NOT_RUN + lint_errors=0 skips stale XML, stale variant XMLs are excluded, and weekly flake re-derivation preserves FAIL."""
        try:
            from tools.generate_test_evidence import (
                discover_lint_xml_files,
                resolve_lint_evidence,
            )
        except ImportError:
            from generate_test_evidence import (  # type: ignore
                discover_lint_xml_files,
                resolve_lint_evidence,
            )

        with tempfile.TemporaryDirectory() as tmp_root, tempfile.TemporaryDirectory() as ext_dir:
            _, results_dir, out_dir = self._init_git_repo_with_sample_suite(tmp_root)
            reports_dir = os.path.join(tmp_root, "app", "build", "reports")
            os.makedirs(reports_dir, exist_ok=True)
            play_xml = os.path.join(reports_dir, "lint-results-playDebug.xml")
            debug_xml = os.path.join(reports_dir, "lint-results-debug.xml")
            os_xml = os.path.join(reports_dir, "lint-results-opensourceDebug.xml")

            # 1. Finding 3a: SKIPPED / NOT_RUN with lint_errors=0 must NOT auto-parse stale failing XML
            with open(play_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<issues format="6">\n'
                    '  <issue id="NewApi" severity="Error" message="Stale fail">\n'
                    '    <location file="src/main/java/com/example/Foo.kt" line="9"/>\n'
                    '  </issue>\n'
                    '</issues>\n'
                )
            for st in ("SKIPPED", "NOT_RUN"):
                res = resolve_lint_evidence(repo_root=tmp_root, lint_status=st, lint_errors=0, lint_seconds=0.0)
                self.assertEqual(res["lint_status"], st)
                self.assertEqual(res["lint_errors"], 0)
                self.assertEqual(res["xml_files"], [])

            # 2. Finding 3b: Fresh playDebug (0 errors) supersedes debug (1 error) even with different SHA,
            #    and stale >60s older opensourceDebug (1 error) is filtered out.
            with open(play_xml, "w", encoding="utf-8") as f:
                f.write('<?xml version="1.0" encoding="UTF-8"?>\n<issues format="6"></issues>\n')
            with open(debug_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<issues format="6"><issue id="OldErr" severity="Error" message="Old debug">'
                    '<location file="src/main/java/com/example/Old.kt" line="1"/></issue></issues>\n'
                )
            with open(os_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<issues format="6"><issue id="StaleOs" severity="Error" message="Stale opensource">'
                    '<location file="src/main/java/com/example/Os.kt" line="2"/></issue></issues>\n'
                )
            now_ts = os.path.getmtime(play_xml)
            os.utime(os_xml, (now_ts - 3600.0, now_ts - 3600.0))

            discovered = discover_lint_xml_files(tmp_root)
            self.assertEqual(discovered, [os.path.abspath(play_xml)])
            res_fresh = resolve_lint_evidence(repo_root=tmp_root)
            self.assertEqual(res_fresh["lint_status"], "PASS")
            self.assertEqual(res_fresh["lint_errors"], 0)

            # 3. Finding 4: Weekly flake_candidates re-derivation with --allow-failure & lint_status=FAIL keeps FAIL
            first_run_dir = os.path.join(ext_dir, "first_run")
            os.makedirs(first_run_dir, exist_ok=True)
            with open(os.path.join(first_run_dir, "TEST-com.example.SampleBaselineTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.SampleBaselineTest" tests="1" failures="1" errors="0" skipped="0" time="0.05">'
                    '<testcase classname="com.example.SampleBaselineTest" name="testBaselinePass" time="0.05">'
                    '<failure message="flake">transient</failure></testcase></testsuite>'
                )
            with open(play_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<issues format="6"><issue id="NewApi" severity="Error" message="Lint err">'
                    '<location file="src/main/java/com/example/Foo.kt" line="11"/></issue></issues>\n'
                )
            flake_reg = os.path.join(ext_dir, "flake_register.jsonl")
            md_p, json_p, payload = generate_test_evidence(
                target_id="weekly_2026_KW52",
                target_type="generic",
                repo_root=tmp_root,
                merge_results_dirs=[first_run_dir],
                results_dir=results_dir,
                out_dir=out_dir,
                skip_kover=True,
                min_tests=1,
                allow_failure=True,
                allow_dirty_non_baseline=True,
                flake_register_path=flake_reg,
                lint_seconds=9.5,
            )
            self.assertEqual(payload["lint_status"], "FAIL")
            self.assertEqual(payload["lint_errors"], 1)
            self.assertEqual(payload["overall_result"], "FAIL")
            with open(json_p[:-5] + ".manifest.json", "r", encoding="utf-8") as f:
                self.assertEqual(json.load(f)["overall_result"], "FAIL")
            with open(md_p, "r", encoding="utf-8") as f:
                self.assertIn("- **Overall Test Result**: **FAIL**", f.read())

    @tst("TST-PRO-192.3")
    def test_att_10407_discover_python_test_files_includes_device_testing(self):
        """ATT-10407 / TST-PRO-192.3: discover_python_test_files includes both tools/ and device_testing/ test suites."""
        from generate_test_evidence import discover_python_test_files
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        discovered = discover_python_test_files(repo_root)
        self.assertIn("tools/test_auto_gate.py", discovered)
        self.assertIn("device_testing/test_agent_emulator.py", discovered)
        self.assertIn("device_testing/test_replay_workout.py", discovered)

    @tst("TST-PRO-196.2")
    def test_att_11008_all_critical_subsystems_and_grouped_subpackages_match(self):
        """ATT-11008 / TST-PRO-196.2: All 11 CRITICAL_SUBSYSTEMS (incl. all 9 KW52 floors), subpackages, and <group>/<package> match cleanly."""
        xml = """<?xml version="1.0" encoding="UTF-8"?>
<report name="reportDebug">
    <counter type="LINE" missed="100" covered="900"/>
    <counter type="BRANCH" missed="200" covered="800"/>
    <group name=":app">
        <package name="com/atrainingtracker/trainingtracker/tracker">
            <counter type="LINE" missed="20" covered="80"/>
            <counter type="BRANCH" missed="30" covered="70"/>
        </package>
        <package name="com/atrainingtracker/trainingtracker/tracker/autopause">
            <counter type="LINE" missed="10" covered="90"/>
            <counter type="BRANCH" missed="20" covered="80"/>
        </package>
        <package name="com/atrainingtracker/banalservice/filters">
            <counter type="LINE" missed="15" covered="85"/>
            <counter type="BRANCH" missed="25" covered="75"/>
        </package>
        <package name="com/atrainingtracker/banalservice/devices">
            <counter type="LINE" missed="20" covered="80"/>
            <counter type="BRANCH" missed="30" covered="70"/>
        </package>
        <package name="com/atrainingtracker/banalservice/devices/bluetooth_le">
            <counter type="LINE" missed="10" covered="90"/>
            <counter type="BRANCH" missed="20" covered="80"/>
        </package>
        <package name="com/atrainingtracker/banalservice/sensor">
            <counter type="LINE" missed="20" covered="80"/>
            <counter type="BRANCH" missed="30" covered="70"/>
        </package>
        <package name="com/atrainingtracker/trainingtracker/physiology">
            <counter type="LINE" missed="15" covered="85"/>
            <counter type="BRANCH" missed="25" covered="75"/>
        </package>
        <package name="com/atrainingtracker/trainingtracker/geo">
            <counter type="LINE" missed="10" covered="90"/>
            <counter type="BRANCH" missed="20" covered="80"/>
        </package>
        <package name="com/atrainingtracker/trainingtracker/elevation">
            <counter type="LINE" missed="25" covered="75"/>
            <counter type="BRANCH" missed="35" covered="65"/>
        </package>
        <package name="com/atrainingtracker/trainingtracker/segments">
            <counter type="LINE" missed="20" covered="80"/>
            <counter type="BRANCH" missed="30" covered="70"/>
        </package>
        <package name="com/atrainingtracker/trainingtracker/climbs">
            <counter type="LINE" missed="15" covered="85"/>
            <counter type="BRANCH" missed="25" covered="75"/>
        </package>
        <package name="com/atrainingtracker/trainingtracker/ui/map">
            <counter type="LINE" missed="20" covered="80"/>
            <counter type="BRANCH" missed="35" covered="65"/>
        </package>
        <package name="com/atrainingtracker/trainingtracker/ui/map/offline">
            <counter type="LINE" missed="10" covered="90"/>
            <counter type="BRANCH" missed="25" covered="75"/>
        </package>
        <package name="com/atrainingtracker/trainingtracker/database">
            <counter type="LINE" missed="20" covered="80"/>
            <counter type="BRANCH" missed="30" covered="70"/>
        </package>
        <package name="com/atrainingtracker/trainingtracker/database/hrv">
            <counter type="LINE" missed="10" covered="90"/>
            <counter type="BRANCH" missed="20" covered="80"/>
        </package>
        <package name="com/atrainingtracker/trainingtracker/repositories">
            <counter type="LINE" missed="15" covered="85"/>
            <counter type="BRANCH" missed="25" covered="75"/>
        </package>
    </group>
</report>
"""
        with tempfile.TemporaryDirectory() as tmp_root:
            kover_path = os.path.join(tmp_root, "reportDebug.xml")
            with open(kover_path, "w", encoding="utf-8") as f:
                f.write(xml)
            res = parse_kover_xml_report(kover_path)
            self.assertTrue(res["measured"])
            self.assertEqual(res["critical_floors_status"], "PASS")
            self.assertTrue(res["critical_floors_passed"])
            self.assertEqual(res["failed_critical_subsystems"], [])
            self.assertEqual(res["unmatched_critical_subsystems"], [])
            crit = res["critical_packages"]
            expected_9_plus_2 = (
                "tracking", "filters", "sensors",
                "physiology", "geo", "elevation", "segments", "climbs", "ui_map",
                "database", "repositories",
            )
            for sub_id in expected_9_plus_2:
                self.assertIn(sub_id, crit)
                self.assertTrue(crit[sub_id]["matched"], f"Expected matched=True for {sub_id}")
                self.assertEqual(crit[sub_id]["status"], "PASS")
                self.assertEqual(crit[sub_id]["line_status"], "PASS")
                self.assertEqual(crit[sub_id]["branch_status"], "PASS")
            # Subpackage aggregations verified
            self.assertEqual(crit["tracking"]["line_percent"], 85.0)
            self.assertEqual(crit["ui_map"]["line_percent"], 85.0)
            self.assertEqual(crit["sensors"]["line_percent"], 83.33)
            self.assertEqual(crit["physiology"]["line_percent"], 85.0)
            self.assertEqual(crit["geo"]["line_percent"], 90.0)
            self.assertEqual(crit["elevation"]["line_percent"], 75.0)
            self.assertEqual(crit["segments"]["line_percent"], 80.0)
            self.assertEqual(crit["climbs"]["line_percent"], 85.0)

    @tst("TST-PRO-196.3")
    def test_att_11008_unmatched_critical_floor_fails_unless_documented_exemption(self):
        """ATT-11008 / TST-PRO-196.3: matched=false fails critical floor and overall_result unless explicitly exempted."""
        with tempfile.TemporaryDirectory() as tmp_root:
            _, results_dir, out_dir = self._init_git_repo_with_sample_suite(tmp_root)
            kover_path = os.path.join(tmp_root, "reportDebug.xml")
            # Build XML with all subsystems except 'ui_map' (unmatched)
            pkgs = [
                ("com/atrainingtracker/trainingtracker/tracker", 10, 90),
                ("com/atrainingtracker/banalservice/filters", 10, 90),
                ("com/atrainingtracker/banalservice/devices", 10, 90),
                ("com/atrainingtracker/banalservice/sensor", 10, 90),
                ("com/atrainingtracker/trainingtracker/physiology", 10, 90),
                ("com/atrainingtracker/trainingtracker/geo", 10, 90),
                ("com/atrainingtracker/trainingtracker/elevation", 10, 90),
                ("com/atrainingtracker/trainingtracker/segments", 10, 90),
                ("com/atrainingtracker/trainingtracker/climbs", 10, 90),
                ("com/atrainingtracker/trainingtracker/database", 10, 90),
                ("com/atrainingtracker/trainingtracker/repositories", 10, 90),
            ]
            pkg_xml = "\n".join(
                f'    <package name="{p}"><counter type="LINE" missed="{m}" covered="{c}"/>'
                f'<counter type="BRANCH" missed="{m}" covered="{c}"/></package>'
                for p, m, c in pkgs
            )
            with open(kover_path, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n<report name="reportDebug">\n'
                    '    <counter type="LINE" missed="10" covered="90"/>\n'
                    '    <counter type="BRANCH" missed="10" covered="90"/>\n'
                    f"{pkg_xml}\n</report>\n"
                )

            # 1. Unmatched without exemption -> FAIL
            res_fail = parse_kover_xml_report(kover_path)
            self.assertEqual(res_fail["critical_floors_status"], "FAIL")
            self.assertFalse(res_fail["critical_floors_passed"])
            self.assertEqual(res_fail["failed_critical_subsystems"], ["ui_map"])
            self.assertEqual(res_fail["unmatched_critical_subsystems"], ["ui_map"])
            ui_map = res_fail["critical_packages"]["ui_map"]
            self.assertFalse(ui_map["matched"])
            self.assertEqual(ui_map["status"], "FAIL")
            self.assertEqual(ui_map["line_status"], "FAIL")
            self.assertEqual(ui_map["branch_status"], "FAIL")
            self.assertIn("No matching package", ui_map["unmatched_reason"])

            # Blank exemption reason must still fail closed
            res_blank = parse_kover_xml_report(kover_path, exempt_subsystems={"ui_map": "   "})
            self.assertEqual(res_blank["critical_floors_status"], "FAIL")
            self.assertEqual(res_blank["critical_packages"]["ui_map"]["status"], "FAIL")

            # End-to-end evidence payload fails overall_result when unmatched floor fails
            md_fail, _, payload_fail = generate_test_evidence(
                target_id="weekly_2027_KW01_fail",
                target_type="generic",
                repo_root=tmp_root,
                results_dir=results_dir,
                kover_xml_path=kover_path,
                out_dir=out_dir,
                min_tests=1,
                allow_dirty_non_baseline=True,
                run_python_tests=False,
            )
            self.assertEqual(payload_fail["overall_result"], "FAIL")
            with open(md_fail, "r", encoding="utf-8") as f:
                md_text = f.read()
            self.assertIn("**Critical Coverage Floors**: **FAIL** (failed: `ui_map`)", md_text)
            self.assertIn("FAIL (unmatched)", md_text)

            # 2. Explicit documented exemption -> EXEMPT and overall PASS
            md_ex, _, payload_ex = generate_test_evidence(
                target_id="weekly_2027_KW01_exempt",
                target_type="generic",
                repo_root=tmp_root,
                results_dir=results_dir,
                kover_xml_path=kover_path,
                out_dir=out_dir,
                min_tests=1,
                allow_dirty_non_baseline=True,
                run_python_tests=False,
                exempt_subsystems={"ui_map": "Legacy Robolectric isolation (ATT-11008)"},
            )
            self.assertEqual(payload_ex["coverage"]["critical_floors_status"], "PASS")
            self.assertTrue(payload_ex["coverage"]["critical_floors_passed"])
            ex_entry = payload_ex["coverage"]["critical_packages"]["ui_map"]
            self.assertEqual(ex_entry["status"], "EXEMPT")
            self.assertEqual(ex_entry["line_status"], "EXEMPT")
            self.assertEqual(ex_entry["branch_status"], "EXEMPT")
            self.assertTrue(ex_entry["exempt"])
            self.assertEqual(payload_ex["overall_result"], "PASS")
            with open(md_ex, "r", encoding="utf-8") as f:
                self.assertIn("EXEMPT (Legacy Robolectric isolation (ATT-11008))", f.read())


if __name__ == "__main__":
    unittest.main()
