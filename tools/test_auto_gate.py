#!/usr/bin/env python3
"""
Unit tests for tools/auto_gate.py (ATT-9543 automated gates & ATT-9544 evidence bundles).
"""

import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import unittest
from unittest.mock import patch

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
TOOLS_DIR = os.path.join(REPO_ROOT, "tools")
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import auto_gate
import method_scorecard
from verify_requirement_governance import tst


class TestAutoGate(unittest.TestCase):
    def setUp(self):
        self._orig_junit_cache_dir = os.environ.get(auto_gate.JUNIT_CACHE_DIR_ENV)
        self._orig_junit_cache_max = os.environ.get(auto_gate.JUNIT_CACHE_MAX_ENTRIES_ENV)
        self._junit_cache_tmp = tempfile.TemporaryDirectory()
        os.environ[auto_gate.JUNIT_CACHE_DIR_ENV] = self._junit_cache_tmp.name

    def tearDown(self):
        if self._orig_junit_cache_dir is None:
            os.environ.pop(auto_gate.JUNIT_CACHE_DIR_ENV, None)
        else:
            os.environ[auto_gate.JUNIT_CACHE_DIR_ENV] = self._orig_junit_cache_dir
        if self._orig_junit_cache_max is None:
            os.environ.pop(auto_gate.JUNIT_CACHE_MAX_ENTRIES_ENV, None)
        else:
            os.environ[auto_gate.JUNIT_CACHE_MAX_ENTRIES_ENV] = self._orig_junit_cache_max
        self._junit_cache_tmp.cleanup()

    def test_select_dependent_tests_finds_direct_and_caller_tests(self):
        with tempfile.TemporaryDirectory() as tmp:
            main_dir = os.path.join(tmp, "app", "src", "main", "java", "com", "example")
            test_dir = os.path.join(tmp, "app", "src", "test", "java", "com", "example")
            tools_dir = os.path.join(tmp, "tools")
            os.makedirs(main_dir)
            os.makedirs(test_dir)
            os.makedirs(tools_dir)
            with open(os.path.join(main_dir, "FooEngine.kt"), "w") as f:
                f.write("class FooEngine\n")
            with open(os.path.join(test_dir, "FooEngineTest.kt"), "w") as f:
                f.write("class FooEngineTest\n")
            with open(os.path.join(test_dir, "CallerServiceTest.kt"), "w") as f:
                f.write("class CallerServiceTest { val x = FooEngine() }\n")
            with open(os.path.join(test_dir, "UnrelatedTest.kt"), "w") as f:
                f.write("class UnrelatedTest\n")
            with open(os.path.join(tools_dir, "bar.py"), "w") as f:
                f.write("x = 1\n")
            with open(os.path.join(tools_dir, "test_bar.py"), "w") as f:
                f.write("import unittest\n")

            sel = auto_gate.select_dependent_tests(
                ["app/src/main/java/com/example/FooEngine.kt", "tools/bar.py"],
                repo_root=tmp,
            )
            self.assertEqual(sel["android_tests"], ["com.example.CallerServiceTest", "com.example.FooEngineTest"])
            self.assertEqual(sel["python_tests"], ["tools/test_bar.py"])

    def test_failing_dependent_test_fails_gate_and_names_test(self):
        with tempfile.TemporaryDirectory() as tmp:
            xml_path = os.path.join(tmp, "TEST-com.example.FooTest.xml")
            with open(xml_path, "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.FooTest" tests="2" failures="1" errors="0">'
                    '<testcase classname="com.example.FooTest" name="passesOk"/>'
                    '<testcase classname="com.example.FooTest" name="failsOnBadInput"><failure message="boom"/></testcase>'
                    '</testsuite>'
                )
            parsed = auto_gate.parse_junit_xml_files([xml_path])
            self.assertEqual(parsed["total"], 2)
            self.assertEqual(parsed["failures"], 1)
            self.assertEqual(parsed["failing_tests"], ["com.example.FooTest.failsOnBadInput"])

            with patch("auto_gate.run_android_tests", return_value={
                "passed": False, "ran": 2, "failing_tests": ["com.example.FooTest.failsOnBadInput"],
                "xml_files": [xml_path], "details": "Failed Android test(s): com.example.FooTest.failsOnBadInput",
            }), patch("auto_gate.run_python_tests", return_value={
                "passed": True, "ran": 0, "failing_tests": [], "details": "No Python tests selected.",
            }):
                res = auto_gate.run_automated_gates(
                    ticket_key="ATT-9900",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/FooTest.kt"],
                )
            self.assertEqual(res["verdict"], "FAIL")
            self.assertIn("com.example.FooTest.failsOnBadInput", res["failing_tests"])
            md = auto_gate.render_gate_report_markdown(res)
            self.assertIn("com.example.FooTest.failsOnBadInput", md)

    def test_deliverable_placeholder_lint_catches_tbd_and_broken_link(self):
        with tempfile.TemporaryDirectory() as tmp:
            tdir = os.path.join(tmp, "docs", "engineering", "tickets")
            os.makedirs(tdir)
            doc = os.path.join(tdir, "ATT-9901.md")
            with open(doc, "w") as f:
                f.write("# ATT-9901\nTODO fill later [broken](missing_file.md)\n")
            ok, msgs = auto_gate.lint_ticket_deliverables("ATT-9901", "tier-b", repo_root=tmp)
            self.assertFalse(ok)
            self.assertTrue(any("TODO" in m for m in msgs))
            self.assertTrue(any("missing_file.md" in m for m in msgs))

    def test_tier_b_passing_auto_gate_advances_to_stage6_without_subtasks(self):
        result = {
            "ticket_key": "ATT-9902",
            "risk_tier": "tier-b",
            "commit_sha": "abcdef123456",
            "run_started_utc": "2026-11-21T20:40:00+00:00",
            "checks": [{"name": "dependent_unit_tests", "passed": True, "details": "5 passed"}],
            "verdict": "PASS",
            "failing_tests": [],
        }
        with patch("jira_util.add_comment") as mock_comment, \
             patch("jira_util.transition_issue") as mock_trans:
            advanced = auto_gate.advance_jira_after_auto_gate(result, role="agent1")
            self.assertTrue(advanced)
            mock_comment.assert_called_once()
            self.assertIn("[auto-gate:ATT-9902:abcdef12:PASS]", mock_comment.call_args[0][1])
            mock_trans.assert_called_once_with("ATT-9902", "final review (agent)", role="agent1", inject_context=False)

    def test_evidence_bundle_junit_sha_manifest_and_tamper_detection(self):
        """ATT-9544 / ATT-9896 AC 1 & AC 3: Evidence bundle emits compact junit_summary.json (no raw XMLs), generated_by provenance, and SHA-256 manifest."""
        import hashlib
        import verify_requirement_governance as vrg
        with tempfile.TemporaryDirectory() as tmp:
            xml_src = os.path.join(tmp, "TEST-com.example.DemoTest.xml")
            xml_body = (
                '<testsuite name="com.example.DemoTest" tests="2" failures="0" errors="0" skipped="1" time="0.42">'
                '<testcase classname="com.example.DemoTest" name="ok"/>'
                '<testcase classname="com.example.DemoTest" name="later"><skipped/></testcase>'
                '</testsuite>'
            )
            with open(xml_src, "w", encoding="utf-8") as f:
                f.write(xml_body)
            expected_xml_sha = hashlib.sha256(xml_body.encode("utf-8")).hexdigest()
            result = {
                "ticket_key": "ATT-9910",
                "risk_tier": "tier-b",
                "commit_sha": "deadbeef12345678",
                "run_started_utc": "2026-11-30T07:10:00+00:00",
                "ui_touching": False,
                "verdict": "PASS",
                "android_xml_files": [xml_src],
                "android_test_summary": {"passed": True, "ran": 2},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [{"name": "dependent_unit_tests", "passed": True, "details": "2 passed"}],
            }
            ok, bundle_rel, msgs = auto_gate.build_evidence_bundle(result, repo_root=tmp, ci_run_url="https://github.com/example/runs/42")
            self.assertTrue(ok, msgs)
            self.assertEqual(bundle_rel, os.path.join("docs", "engineering", "test_evidence", "tickets", "ATT-9910"))

            bundle_abs = os.path.join(tmp, bundle_rel)
            self.assertFalse(os.path.exists(os.path.join(bundle_abs, "junit")))
            js_path = os.path.join(bundle_abs, "junit_summary.json")
            self.assertTrue(os.path.isfile(js_path))
            with open(js_path, "r", encoding="utf-8") as jf:
                js = json.load(jf)
            self.assertEqual(js["totals"], {
                "suites": 1, "source_xml_count": 1, "tests": 2,
                "failures": 0, "errors": 0, "skipped": 1, "time_seconds": 0.42,
            })
            self.assertEqual(js["suites"][0]["name"], "com.example.DemoTest")
            self.assertEqual(js["suites"][0]["source_xml"], "TEST-com.example.DemoTest.xml")
            self.assertEqual(js["suites"][0]["source_xml_sha256"], expected_xml_sha)
            self.assertEqual(js["generated_by"]["tool"], "tools/auto_gate.py")

            v_ok, v_msgs = vrg.verify_ticket_evidence_bundle("ATT-9910", repo_root=tmp, require_provenance=True)
            self.assertTrue(v_ok, v_msgs)

            # Tampering with compact junit_summary.json must break SHA-256 verification
            with open(js_path, "a", encoding="utf-8") as f:
                f.write("\n")
            v_ok2, v_msgs2 = vrg.verify_ticket_evidence_bundle("ATT-9910", repo_root=tmp, require_provenance=True)
            self.assertFalse(v_ok2)
            self.assertTrue(any("SHA-256 mismatch" in m for m in v_msgs2))

    def test_evidence_bundle_requires_screenshot_for_ui_ticket(self):
        """ATT-9544 Criterion 2: UI ticket bundle fails if zero screenshots, passes when screenshot attached."""
        with tempfile.TemporaryDirectory() as tmp:
            result = {
                "ticket_key": "ATT-9911",
                "risk_tier": "tier-b",
                "commit_sha": "cafebabe9999",
                "run_started_utc": "2026-11-21T20:43:00+00:00",
                "ui_touching": True,
                "verdict": "PASS",
                "android_xml_files": [],
                "android_test_summary": {"passed": True, "ran": 0},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [],
            }
            ok_missing, _, msgs_missing = auto_gate.build_evidence_bundle(result, repo_root=tmp)
            self.assertFalse(ok_missing)
            self.assertTrue(any("screenshot" in m.lower() for m in msgs_missing))

            shot = os.path.join(tmp, "after.png")
            with open(shot, "wb") as f:
                f.write(b"\x89PNG\r\n\x1a\nfake")
            ok_present, bundle_rel, msgs_present = auto_gate.build_evidence_bundle(result, repo_root=tmp, screenshots=[shot])
            self.assertTrue(ok_present, msgs_present)
            self.assertTrue(os.path.isfile(os.path.join(tmp, bundle_rel, "screenshots", "after.png")))

    @tst("TST-PRO-129.2")
    def test_check_loc_budgets_detects_plan_overrun_and_monolith_breach(self):
        """ATT-9523 / ATT-10656: Two-tier LoC budgets (1,501..3,000 advisory, > 3,000 hard ceiling & plan cap)."""
        with tempfile.TemporaryDirectory() as tmp:
            main_dir = os.path.join(tmp, "app", "src", "main", "java", "com", "example")
            play_dir = os.path.join(tmp, "app", "src", "play", "java", "com", "example")
            contract_dir = os.path.join(
                tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build"
            )
            plan_dir = os.path.join(tmp, "docs", "engineering", "plans")
            os.makedirs(main_dir)
            os.makedirs(play_dir)
            os.makedirs(contract_dir)
            os.makedirs(plan_dir)

            with open(os.path.join(contract_dir, "ArchitectureConformanceContractTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "object Companion {\n"
                    "    const val ADVISORY_MONOLITH_LOC_THRESHOLD = 1500\n"
                    "    const val MAX_MONOLITH_LOC_THRESHOLD = 3000\n"
                    "    val MAX_MONOLITH_FILE_LOC_BASELINE: Map<String, Int> = mapOf(\n"
                    '        "com/example/LegacyBig.java" to 3200\n'
                    "    )\n"
                    "}\n"
                )

            # 1. File exceeds Stage 3 plan declared budget (300 > 260)
            coord = os.path.join(main_dir, "SampleCoordinator.kt")
            with open(coord, "w", encoding="utf-8") as f:
                f.write("class SampleCoordinator\n" * 300)

            plan = os.path.join(plan_dir, "ATT-9950_plan.md")
            with open(plan, "w", encoding="utf-8") as f:
                f.write(
                    "| File | Current LoC | Budget / Cap | Action |\n"
                    "| :--- | :---: | :---: | :--- |\n"
                    "| `SampleCoordinator.kt` | `0` | `<= 260` | New |\n"
                )

            ok_fail, msgs_fail = auto_gate.check_loc_budgets(
                "ATT-9950", "tier-a",
                ["app/src/main/java/com/example/SampleCoordinator.kt"],
                repo_root=tmp,
            )
            self.assertFalse(ok_fail)
            self.assertTrue(any("300 LoC > 260" in m for m in msgs_fail))

            # 2. File in 1,501..3,000 LoC advisory band PASSES while emitting ADVISORY / WARN
            advisory = os.path.join(main_dir, "CohesiveScreen.kt")
            with open(advisory, "w", encoding="utf-8") as f:
                f.write("class CohesiveScreen\n" * 1800)
            ok_adv, msg_adv = auto_gate.check_loc_budgets(
                "ATT-9951", "tier-b",
                ["app/src/main/java/com/example/CohesiveScreen.kt"],
                repo_root=tmp,
            )
            self.assertTrue(ok_adv, msg_adv)
            self.assertIn("ADVISORY / WARN", msg_adv)
            self.assertIn("1800 LoC", msg_adv)

            # 3. Net-new file > 3,000 LoC fails hard ceiling even without plan
            big = os.path.join(main_dir, "NewGodClass.kt")
            with open(big, "w", encoding="utf-8") as f:
                f.write("class NewGodClass\n" * 3001)
            ok_god, msgs_god = auto_gate.check_loc_budgets(
                "ATT-9952", "tier-c",
                ["app/src/main/java/com/example/NewGodClass.kt"],
                repo_root=tmp,
            )
            self.assertFalse(ok_god)
            self.assertTrue(any("3001 LoC > 3000" in m for m in msgs_god))

            # 4. Grandfathered > 3,000 LoC file passes at baseline and fails on upward growth
            legacy = os.path.join(main_dir, "LegacyBig.java")
            with open(legacy, "w", encoding="utf-8") as f:
                f.write("// line\n" * 3200)
            ok_leg, _ = auto_gate.check_loc_budgets(
                "ATT-9953", "tier-a",
                ["app/src/main/java/com/example/LegacyBig.java"],
                repo_root=tmp,
            )
            self.assertTrue(ok_leg)
            with open(legacy, "w", encoding="utf-8") as f:
                f.write("// line\n" * 3201)
            ok_leg_grow, msgs_leg_grow = auto_gate.check_loc_budgets(
                "ATT-9953", "tier-a",
                ["app/src/main/java/com/example/LegacyBig.java"],
                repo_root=tmp,
            )
            self.assertFalse(ok_leg_grow)
            self.assertTrue(any("3201 LoC > 3200" in m for m in msgs_leg_grow))

            # 5. Flavor-specific play/java file > 3,000 LoC fails with play/ prefix
            play_big = os.path.join(play_dir, "PlayOnly.kt")
            with open(play_big, "w", encoding="utf-8") as f:
                f.write("class PlayOnly\n" * 3001)
            ok_play, msgs_play = auto_gate.check_loc_budgets(
                "ATT-9954", "tier-c",
                ["app/src/play/java/com/example/PlayOnly.kt"],
                repo_root=tmp,
            )
            self.assertFalse(ok_play)
            self.assertTrue(any("play/com/example/PlayOnly.kt: 3001 LoC > 3000" in m for m in msgs_play))

    def test_select_dependent_tests_includes_architecture_contracts_on_arch_edit(self):
        with tempfile.TemporaryDirectory() as tmp:
            build_dir = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build")
            os.makedirs(build_dir)
            for name in (
                "ArchitectureConformanceContractTest.kt",
                "DetailedDesignParityContractTest.kt",
                "InterfaceSignatureDriftContractTest.kt",
                "AdrCompletenessContractTest.kt",
            ):
                with open(os.path.join(build_dir, name), "w", encoding="utf-8") as f:
                    f.write("class Test\n")
            sel = auto_gate.select_dependent_tests(["docs/architecture.md"], repo_root=tmp)
            self.assertIn("com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest", sel["android_tests"])
            self.assertIn("com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest", sel["android_tests"])

    @tst("TST-PRO-129.2")
    def test_load_monolith_loc_baseline_parses_kotlin_mapof_and_live_contract(self):
        """Regression test: _load_monolith_loc_config/_baseline parse Kotlin mapOf, fallback to (1500, 3000, {}), and match live contract."""
        with tempfile.TemporaryDirectory() as empty_tmp:
            adv_def, hard_def, base_def = auto_gate._load_monolith_loc_config(repo_root=empty_tmp)
            self.assertEqual((adv_def, hard_def, base_def), (1500, 3000, {}))
            thr_def, base_def2 = auto_gate._load_monolith_loc_baseline(repo_root=empty_tmp)
            self.assertEqual((thr_def, base_def2), (3000, {}))

        with tempfile.TemporaryDirectory() as tmp:
            contract_dir = os.path.join(
                tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build"
            )
            os.makedirs(contract_dir)
            with open(os.path.join(contract_dir, "ArchitectureConformanceContractTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "object Companion {\n"
                    "    const val ADVISORY_MONOLITH_LOC_THRESHOLD = 1500\n"
                    "    const val MAX_MONOLITH_LOC_THRESHOLD = 3000\n"
                    "    val MAX_MONOLITH_FILE_LOC_BASELINE: Map<String, Int> = mapOf(\n"
                    '        "com/example/Foo.kt" to 3400,\n'
                    '        "com/example/Bar.java" to 3150\n'
                    "    )\n"
                    "}\n"
                )
            adv, thr, baseline = auto_gate._load_monolith_loc_config(repo_root=tmp)
            self.assertEqual((adv, thr), (1500, 3000))
            self.assertEqual(baseline, {"com/example/Foo.kt": 3400, "com/example/Bar.java": 3150})

        live_adv, live_thr, live_baseline = auto_gate._load_monolith_loc_config()
        self.assertEqual((live_adv, live_thr), (1500, 3000))
        self.assertEqual(len(live_baseline), 1)
        self.assertNotIn(
            "com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepository.kt",
            live_baseline,
        )
        self.assertEqual(live_baseline["com/atrainingtracker/trainingtracker/tracker/TrackerService.java"], 3342)
        self.assertNotIn(
            "com/atrainingtracker/trainingtracker/database/WorkoutSummariesDatabaseManager.java",
            live_baseline,
        )

    def test_partition_test_batches_deterministic_and_validated(self):
        """ATT-9844: Deterministic chunking splits 120 suites with batch_size=45 into 45+45+30."""
        suites = [f"com.example.Suite{i:03d}Test" for i in range(120)]
        batches = auto_gate.partition_test_batches(suites, batch_size=45)
        self.assertEqual([len(b) for b in batches], [45, 45, 30])
        self.assertEqual([item for b in batches for item in b], suites)
        self.assertEqual(auto_gate.partition_test_batches([], batch_size=45), [])
        self.assertEqual([len(b) for b in auto_gate.partition_test_batches(suites[:90], batch_size=45)], [45, 45])
        with self.assertRaises(ValueError):
            auto_gate.partition_test_batches(suites, batch_size=0)
        with self.assertRaises(ValueError):
            auto_gate.partition_test_batches(suites, batch_size=-5)

    def test_run_android_tests_batches_120_suites_and_aggregates_evidence_bundle(self):
        """ATT-9844 AC-2: 120 suites run in 3 bounded calls (45+45+30) and aggregate into one SHA-256 bundle."""
        import verify_requirement_governance as vrg

        suites = [f"com.example.Suite{i:03d}Test" for i in range(120)]
        recorded_batches = []

        def fake_run_cmd(cmd, cwd, timeout=900):
            self.assertEqual(cmd[:3], ["./gradlew", ":app:testDebugUnitTest", "--rerun"])
            batch_tests = [cmd[idx + 1] for idx, tok in enumerate(cmd) if tok == "--tests"]
            recorded_batches.append(batch_tests)

            xml_dir = os.path.join(cwd, "app", "build", "test-results", "testDebugUnitTest")
            # Simulate real Gradle Test task behavior wiping previous test-results dir on each run
            if os.path.isdir(xml_dir):
                shutil.rmtree(xml_dir)
            os.makedirs(xml_dir, exist_ok=True)
            for tc in batch_tests:
                xml_file = os.path.join(xml_dir, f"TEST-{tc}.xml")
                with open(xml_file, "w", encoding="utf-8") as fh:
                    fh.write(
                        f'<testsuite name="{tc}" tests="1" failures="0" errors="0">'
                        f'<testcase classname="{tc}" name="passes"/>'
                        f"</testsuite>"
                    )
            return 0, "BUILD SUCCESSFUL", ""

        with tempfile.TemporaryDirectory() as tmp:
            with patch("auto_gate._run_cmd", side_effect=fake_run_cmd), \
                 patch("auto_gate.get_head_sha", return_value="abc123def456"):
                res = auto_gate.run_android_tests(suites, repo_root=tmp, batch_size=45)

            self.assertTrue(res["passed"], res)
            self.assertEqual([len(b) for b in recorded_batches], [45, 45, 30])
            self.assertEqual(res["batches_executed"], 3)
            self.assertEqual(res["batches_total"], 3)
            self.assertEqual(res["ran"], 120)
            self.assertEqual(len(res["xml_files"]), 120)

            gate_result = {
                "ticket_key": "ATT-9844",
                "risk_tier": "tier-c",
                "commit_sha": "abc123def456",
                "run_started_utc": "2026-11-28T15:00:00+00:00",
                "ui_touching": False,
                "verdict": "PASS",
                "android_xml_files": res["xml_files"],
                "android_test_summary": {k: v for k, v in res.items() if k != "xml_files"},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [{"name": "dependent_unit_tests", "passed": True, "details": res["details"]}],
            }
            ok, bundle_rel, msgs = auto_gate.build_evidence_bundle(gate_result, repo_root=tmp)
            self.assertTrue(ok, msgs)

            self.assertFalse(os.path.exists(os.path.join(tmp, bundle_rel, "junit")))
            js_path = os.path.join(tmp, bundle_rel, "junit_summary.json")
            self.assertTrue(os.path.isfile(js_path))
            with open(js_path, "r", encoding="utf-8") as jf:
                js = json.load(jf)
            self.assertEqual(js["totals"]["suites"], 120)
            self.assertEqual(js["totals"]["tests"], 120)
            self.assertEqual(len(js["suites"]), 120)
            v_ok, v_msgs = vrg.verify_ticket_evidence_bundle("ATT-9844", repo_root=tmp, require_provenance=True)
            self.assertTrue(v_ok, v_msgs)

    def test_run_android_tests_fails_immediately_on_first_failing_batch(self):
        """ATT-9844 AC-2: Failure in batch 2 stops execution before batch 3 and propagates failing test name."""
        suites = [f"com.example.Suite{i:03d}Test" for i in range(120)]
        calls = []

        def fake_fail_batch_2(cmd, cwd, timeout=900):
            batch_tests = [cmd[idx + 1] for idx, tok in enumerate(cmd) if tok == "--tests"]
            calls.append(len(batch_tests))
            batch_idx = len(calls)
            xml_dir = os.path.join(cwd, "app", "build", "test-results", "testDebugUnitTest")
            if os.path.isdir(xml_dir):
                shutil.rmtree(xml_dir)
            os.makedirs(xml_dir, exist_ok=True)
            for tc in batch_tests:
                with open(os.path.join(xml_dir, f"TEST-{tc}.xml"), "w", encoding="utf-8") as fh:
                    if batch_idx == 2 and tc == batch_tests[0]:
                        fh.write(
                            f'<testsuite name="{tc}" tests="1" failures="1" errors="0">'
                            f'<testcase classname="{tc}" name="failsInBatch2"><failure message="boom"/></testcase>'
                            f"</testsuite>"
                        )
                    else:
                        fh.write(
                            f'<testsuite name="{tc}" tests="1" failures="0" errors="0">'
                            f'<testcase classname="{tc}" name="passes"/>'
                            f"</testsuite>"
                        )
            return (1 if batch_idx == 2 else 0), "", ""

        with tempfile.TemporaryDirectory() as tmp:
            with patch("auto_gate._run_cmd", side_effect=fake_fail_batch_2):
                res = auto_gate.run_android_tests(suites, repo_root=tmp, batch_size=45)

        self.assertFalse(res["passed"])
        self.assertEqual(calls, [45, 45])
        self.assertEqual(res["batches_executed"], 2)
        self.assertEqual(res["batches_total"], 3)
        self.assertIn("com.example.Suite045Test.failsInBatch2", res["failing_tests"])
        self.assertIn("batch 2/3", res["details"])

        # Non-zero exit code without JUnit XMLs (e.g. compile failure in batch 1) also stops immediately
        compile_calls = []

        def fake_compile_error(cmd, cwd, timeout=900):
            compile_calls.append(cmd)
            return 1, "", "Compilation failed"

        with tempfile.TemporaryDirectory() as tmp:
            with patch("auto_gate._run_cmd", side_effect=fake_compile_error):
                res2 = auto_gate.run_android_tests(suites, repo_root=tmp, batch_size=45)

        self.assertFalse(res2["passed"])
        self.assertEqual(len(compile_calls), 1)
        self.assertEqual(res2["batches_executed"], 1)
        self.assertTrue(any("batch 1/3 exited non-zero" in m for m in res2["failing_tests"]))

    def test_reuse_junit_xmls_respects_freshness_and_skip_tests(self):
        """ATT-9844: --reuse-junit-xmls reuses fresh passing XMLs, rejects stale/failing XMLs, and guards --skip-tests."""
        with tempfile.TemporaryDirectory() as tmp:
            src_dir = os.path.join(tmp, "app", "src", "main", "java", "com", "example")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(src_dir)
            os.makedirs(xml_dir)

            src_file = os.path.join(src_dir, "Changed.kt")
            with open(src_file, "w", encoding="utf-8") as fh:
                fh.write("class Changed\n")

            fresh_tc = "com.example.FreshTest"
            stale_tc = "com.example.StaleTest"
            missing_tc = "com.example.MissingTest"

            stale_xml = os.path.join(xml_dir, f"TEST-{stale_tc}.xml")
            with open(stale_xml, "w", encoding="utf-8") as fh:
                fh.write(
                    f'<testsuite name="{stale_tc}" tests="1" failures="0">'
                    f'<testcase classname="{stale_tc}" name="ok"/></testsuite>'
                )
            # Make stale_xml strictly older than Changed.kt and fresh_xml strictly newer
            now = time.time()
            os.utime(stale_xml, (now - 100, now - 100))
            os.utime(src_file, (now - 50, now - 50))

            fresh_xml = os.path.join(xml_dir, f"TEST-{fresh_tc}.xml")
            with open(fresh_xml, "w", encoding="utf-8") as fh:
                fh.write(
                    f'<testsuite name="{fresh_tc}" tests="1" failures="0">'
                    f'<testcase classname="{fresh_tc}" name="ok"/></testsuite>'
                )
            os.utime(fresh_xml, (now, now))

            executed = []

            def fake_run_stale_and_missing(cmd, cwd, timeout=900):
                batch_tests = [cmd[idx + 1] for idx, tok in enumerate(cmd) if tok == "--tests"]
                executed.extend(batch_tests)
                if os.path.isdir(xml_dir):
                    shutil.rmtree(xml_dir)
                os.makedirs(xml_dir, exist_ok=True)
                for tc in batch_tests:
                    with open(os.path.join(xml_dir, f"TEST-{tc}.xml"), "w", encoding="utf-8") as fh:
                        fh.write(
                            f'<testsuite name="{tc}" tests="1" failures="0">'
                            f'<testcase classname="{tc}" name="ok"/></testsuite>'
                        )
                return 0, "", ""

            with patch("auto_gate._run_cmd", side_effect=fake_run_stale_and_missing):
                res = auto_gate.run_android_tests(
                    [fresh_tc, stale_tc, missing_tc],
                    repo_root=tmp,
                    batch_size=45,
                    reuse_junit_xmls=True,
                    changed_files=["app/src/main/java/com/example/Changed.kt"],
                )

            self.assertTrue(res["passed"], res)
            self.assertEqual(executed, [stale_tc, missing_tc])
            self.assertEqual(res["reused_xml_count"], 1)
            self.assertEqual(res["ran"], 3)
            self.assertEqual(len(res["xml_files"]), 3)

            # --skip-tests --reuse-junit-xmls passes when all selected XMLs are fresh & passing
            collected = auto_gate.collect_reused_junit_xmls(
                [stale_tc, missing_tc], repo_root=tmp, changed_files=["app/src/main/java/com/example/Changed.kt"]
            )
            self.assertTrue(collected["passed"], collected)
            self.assertEqual(collected["ran"], 2)

            # Missing XML under --skip-tests --reuse-junit-xmls must fail loudly
            collected_missing = auto_gate.collect_reused_junit_xmls(
                [stale_tc, "com.example.NeverRanTest"], repo_root=tmp
            )
            self.assertFalse(collected_missing["passed"])
            self.assertTrue(any("NeverRanTest" in m for m in collected_missing["failing_tests"]))

    def test_max_dependent_suites_guardrail(self):
        """ATT-9844: --max-dependent-suites fails loudly instead of silently dropping suites."""
        with tempfile.TemporaryDirectory() as tmp:
            test_dir = os.path.join(tmp, "app", "src", "test", "java", "com", "example")
            os.makedirs(test_dir)
            changed = []
            for idx in range(3):
                rel = f"app/src/test/java/com/example/S{idx}Test.kt"
                with open(os.path.join(tmp, rel), "w", encoding="utf-8") as fh:
                    fh.write("class T\n")
                changed.append(rel)

            with patch("auto_gate.run_android_tests") as mock_android:
                res = auto_gate.run_automated_gates(
                    ticket_key="ATT-9998",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=changed,
                    max_dependent_suites=2,
                )
            mock_android.assert_not_called()
            self.assertEqual(res["verdict"], "FAIL")
            self.assertTrue(any("exceeding --max-dependent-suites=2" in m for m in res["failing_tests"]))

    def test_cli_batch_size_and_flags_validation(self):
        """ATT-9844: CLI validates --batch-size/--max-dependent-suites and forwards flags."""
        with self.assertRaises(SystemExit) as cm:
            auto_gate.main(["--ticket", "ATT-9999", "--tier", "tier-c", "--batch-size", "0"])
        self.assertNotEqual(cm.exception.code, 0)

        with self.assertRaises(SystemExit) as cm2:
            auto_gate.main(["--ticket", "ATT-9999", "--tier", "tier-c", "--max-dependent-suites", "0"])
        self.assertNotEqual(cm2.exception.code, 0)

        fake_res = {
            "schema_version": "1.0.0",
            "ticket_key": "ATT-9999",
            "risk_tier": "tier-c",
            "commit_sha": "deadbeef1234",
            "run_started_utc": "2026-11-28T15:00:00+00:00",
            "ui_touching": False,
            "checks": [],
            "verdict": "PASS",
            "failing_tests": [],
        }
        with patch("auto_gate.run_automated_gates", return_value=fake_res) as mock_gates:
            rc = auto_gate.main([
                "--ticket", "ATT-9999",
                "--tier", "tier-c",
                "--batch-size", "25",
                "--reuse-junit-xmls",
                "--max-dependent-suites", "100",
            ])
        self.assertEqual(rc, 0)
        mock_gates.assert_called_once_with(
            ticket_key="ATT-9999",
            tier="tier-c",
            repo_root=auto_gate.REPO_ROOT,
            base_ref="develop",
            run_tests=True,
            batch_size=25,
            reuse_junit_xmls=True,
            max_dependent_suites=100,
        )

    def test_app_build_gradle_hardwires_256m_codecache_in_unit_tests(self):
        """ATT-9844 AC-1: app/build.gradle testOptions.unitTests.all hard-wires 256m CodeCache without dropping existing jvmArgs."""
        gradle_path = os.path.join(REPO_ROOT, "app", "build.gradle")
        with open(gradle_path, "r", encoding="utf-8") as fh:
            content = fh.read()
        m = re.search(r"unitTests\.all\s*\{([\s\S]*?)\n\s{8}\}", content)
        self.assertIsNotNone(m, "Could not locate unitTests.all block in app/build.gradle")
        block = m.group(1)
        for expected_flag in (
            "-XX:ReservedCodeCacheSize=256m",
            "-XX:+TieredCompilation",
            "-XX:TieredStopAtLevel=1",
            "-Dfile.encoding=UTF-8",
            'minHeapSize = "256m"',
            'maxHeapSize = "1536m"',
        ):
            self.assertIn(expected_flag, block)

    def test_app_build_gradle_scopes_kover_instrumentation_to_first_party_classes(self):
        """ATT-9890: app/build.gradle scopes Kover online instrumentation to com.atrainingtracker.* excluding tests."""
        gradle_path = os.path.join(REPO_ROOT, "app", "build.gradle")
        with open(gradle_path, "r", encoding="utf-8") as fh:
            content = fh.read()
        self.assertIn("includedClasses.add('com.atrainingtracker.*')", content)
        self.assertIn("excludedClasses.addAll(", content)
        self.assertIn("'*Test'", content)

    def test_run_android_tests_clears_stale_xml_before_batch_so_compile_error_surfaces(self):
        """ATT-9844 Stage 6 fix: Stale TEST-*.xml in xml_dir is cleared before batch execution."""
        suites = ["com.example.Suite000Test", "com.example.Suite001Test"]
        with tempfile.TemporaryDirectory() as tmp:
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(xml_dir)
            stale_main = os.path.join(xml_dir, "TEST-com.example.Suite000Test.xml")
            stale_inner = os.path.join(xml_dir, "TEST-com.example.Suite000Test$Nested.xml")
            stale_fail = os.path.join(xml_dir, "TEST-com.example.Suite001Test.xml")
            with open(stale_main, "w", encoding="utf-8") as fh:
                fh.write('<testsuite name="com.example.Suite000Test" tests="1" failures="0"><testcase classname="com.example.Suite000Test" name="oldPass"/></testsuite>')
            with open(stale_inner, "w", encoding="utf-8") as fh:
                fh.write('<testsuite name="com.example.Suite000Test$Nested" tests="1" failures="0"><testcase classname="com.example.Suite000Test$Nested" name="oldInner"/></testsuite>')
            with open(stale_fail, "w", encoding="utf-8") as fh:
                fh.write('<testsuite name="com.example.Suite001Test" tests="1" failures="1"><testcase classname="com.example.Suite001Test" name="oldFail"><failure message="stale"/></testcase></testsuite>')

            def fake_compile_failure(cmd, cwd, timeout=900):
                # Gradle aborts before running tests and does not touch xml_dir
                return 1, "", "e: Compilation error"

            with patch("auto_gate._run_cmd", side_effect=fake_compile_failure):
                res = auto_gate.run_android_tests(suites, repo_root=tmp, batch_size=45)

            self.assertFalse(os.path.exists(stale_main))
            self.assertFalse(os.path.exists(stale_inner))
            self.assertFalse(os.path.exists(stale_fail))
            self.assertFalse(res["passed"])
            self.assertEqual(res["ran"], 0)
            self.assertEqual(res["xml_files"], [])
            self.assertTrue(any("exited non-zero" in m for m in res["failing_tests"]), res["failing_tests"])
            self.assertFalse(any("oldFail" in m for m in res["failing_tests"]), res["failing_tests"])

    def test_reuse_junit_xmls_invalidated_by_version_catalog_and_test_resources(self):
        """ATT-9844 Stage 6 fix: Changes to gradle/libs.versions.toml or app/src/test/resources/*.json invalidate reused XMLs."""
        for rel_changed in (
            "gradle/libs.versions.toml",
            "app/src/test/resources/sample_workout.json",
        ):
            with tempfile.TemporaryDirectory() as tmp:
                changed_abs = os.path.join(tmp, rel_changed)
                os.makedirs(os.path.dirname(changed_abs), exist_ok=True)
                xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
                os.makedirs(xml_dir)

                tc = "com.example.ResourceDependentTest"
                xml_path = os.path.join(xml_dir, f"TEST-{tc}.xml")
                with open(xml_path, "w", encoding="utf-8") as fh:
                    fh.write(
                        f'<testsuite name="{tc}" tests="1" failures="0">'
                        f'<testcase classname="{tc}" name="ok"/></testsuite>'
                    )
                with open(changed_abs, "w", encoding="utf-8") as fh:
                    fh.write('{"v": 2}\n' if rel_changed.endswith(".json") else '[versions]\nkotlin = "2.1.0"\n')

                now = time.time()
                os.utime(xml_path, (now - 100, now - 100))
                os.utime(changed_abs, (now - 10, now - 10))

                executed = []

                def fake_rerun(cmd, cwd, timeout=900):
                    batch_tests = [cmd[idx + 1] for idx, tok in enumerate(cmd) if tok == "--tests"]
                    executed.extend(batch_tests)
                    for item in batch_tests:
                        with open(os.path.join(xml_dir, f"TEST-{item}.xml"), "w", encoding="utf-8") as fh:
                            fh.write(
                                f'<testsuite name="{item}" tests="1" failures="0">'
                                f'<testcase classname="{item}" name="ok"/></testsuite>'
                            )
                    return 0, "", ""

                with patch("auto_gate._run_cmd", side_effect=fake_rerun):
                    res = auto_gate.run_android_tests(
                        [tc],
                        repo_root=tmp,
                        batch_size=45,
                        reuse_junit_xmls=True,
                        changed_files=[rel_changed],
                    )

                self.assertTrue(res["passed"], res)
                self.assertEqual(executed, [tc], f"Expected {rel_changed} to invalidate reused XML")
                self.assertEqual(res["reused_xml_count"], 0)

    def test_detekt_fast_skips_when_zero_kotlin_files_modified(self):
        """ATT-9845 AC-2: Non-Kotlin diffs (Python/docs/XML/deleted .kt) skip Detekt with zero Gradle invocation."""
        with tempfile.TemporaryDirectory() as tmp:
            with patch("auto_gate._run_cmd") as mock_cmd:
                res = auto_gate.run_detekt_check(
                    [
                        "tools/auto_gate.py",
                        "docs/engineering/retros/sample.md",
                        "app/src/main/res/values/strings.xml",
                        "app/src/main/java/com/example/DeletedFile.kt",
                    ],
                    repo_root=tmp,
                )
            mock_cmd.assert_not_called()
            self.assertTrue(res["passed"])
            self.assertTrue(res["skipped"])
            self.assertEqual(res["details"], "Detekt skipped (0 modified .kt files).")

            with patch("auto_gate._run_cmd") as mock_cmd_gate, \
                 patch("auto_gate.run_python_tests", return_value={"passed": True, "ran": 0, "failing_tests": [], "details": "ok"}), \
                 patch("auto_gate.run_android_tests", return_value={"passed": True, "ran": 0, "failing_tests": [], "xml_files": [], "details": "ok"}):
                gate_res = auto_gate.run_automated_gates(
                    ticket_key="ATT-9845",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["tools/auto_gate.py"],
                )
            mock_cmd_gate.assert_not_called()
            self.assertEqual(gate_res["verdict"], "PASS")
            detekt_chk = next(c for c in gate_res["checks"] if c["name"] == "detekt_diff")
            self.assertTrue(detekt_chk["passed"])
            self.assertIn("0 modified .kt files", detekt_chk["details"])

    def test_detekt_passes_when_modified_main_and_test_kt_files_are_clean(self):
        """ATT-9845: Clean modified main + test .kt files pass even if unmodified files have pre-existing findings."""
        with tempfile.TemporaryDirectory() as tmp:
            main_kt = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "CleanMain.kt")
            test_kt = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "CleanMainTest.kt")
            os.makedirs(os.path.dirname(main_kt), exist_ok=True)
            os.makedirs(os.path.dirname(test_kt), exist_ok=True)
            with open(main_kt, "w", encoding="utf-8") as fh:
                fh.write("class CleanMain\n")
            with open(test_kt, "w", encoding="utf-8") as fh:
                fh.write("class CleanMainTest\n")

            def fake_detekt(cmd, cwd, timeout=900):
                self.assertEqual(
                    cmd,
                    [
                        "./gradlew",
                        ":app:detekt",
                        "--continue",
                        f"-Pkotlin.daemon.jvmargs={auto_gate.DEFAULT_KOTLIN_DAEMON_JVMARGS}",
                    ],
                )
                xml_path = os.path.join(cwd, "app", "build", "reports", "detekt", "detekt.xml")
                os.makedirs(os.path.dirname(xml_path), exist_ok=True)
                with open(xml_path, "w", encoding="utf-8") as xfh:
                    xfh.write(
                        '<?xml version="1.0" encoding="UTF-8"?>\n'
                        '<checkstyle version="4.3">\n'
                        f'<file name="{os.path.join(cwd, "app/src/main/java/com/example/LegacyDebt.kt")}">\n'
                        '  <error line="12" column="5" severity="warning" message="Pre-existing debt" source="detekt.LongMethod" />\n'
                        "</file>\n"
                        "</checkstyle>\n"
                    )
                # :app:detekt exits non-zero when maxIssues: 0 sees pre-existing debt in unmodified files
                return 1, "", "Analysis failed with 1 weighted issues."

            with patch("auto_gate._run_cmd", side_effect=fake_detekt):
                res = auto_gate.run_detekt_check(
                    [
                        "app/src/main/java/com/example/CleanMain.kt",
                        "app/src/test/java/com/example/CleanMainTest.kt",
                    ],
                    repo_root=tmp,
                )

            self.assertTrue(res["passed"], res)
            self.assertFalse(res["skipped"])
            self.assertEqual(res["findings"], [])
            self.assertEqual(res["ignored_unmodified_findings"], 1)
            self.assertIsNone(res["failure_kind"])
            self.assertFalse(res["infra_failure"])
            self.assertIn("0 findings across 2 modified .kt file(s)", res["details"])

    def test_detekt_fails_on_modified_main_or_test_kt_finding_with_exact_diagnostics(self):
        """ATT-9845 AC-1: Findings in modified main or test .kt fail auto_gate with file:line [RuleId] diagnostics."""
        for rel_target, rule_src, msg in (
            ("app/src/main/java/com/example/DirtyMain.kt", "detekt.MagicNumber", "This expression contains a magic number."),
            ("app/src/test/java/com/example/DirtyMainTest.kt", "detekt.MaxLineLength", "Line detected, which is longer than 120."),
        ):
            with tempfile.TemporaryDirectory() as tmp:
                full_target = os.path.join(tmp, rel_target)
                os.makedirs(os.path.dirname(full_target), exist_ok=True)
                with open(full_target, "w", encoding="utf-8") as fh:
                    fh.write("class Dirty\n")

                def fake_detekt_fail(cmd, cwd, timeout=900, _rel=rel_target, _src=rule_src, _msg=msg):
                    xml_path = os.path.join(cwd, "app", "build", "reports", "detekt", "detekt.xml")
                    os.makedirs(os.path.dirname(xml_path), exist_ok=True)
                    with open(xml_path, "w", encoding="utf-8") as xfh:
                        xfh.write(
                            '<?xml version="1.0" encoding="UTF-8"?>\n'
                            '<checkstyle version="4.3">\n'
                            f'<file name="{os.path.join(cwd, "app/src/main/java/com/example/Unmodified.kt")}">\n'
                            '  <error line="99" column="1" severity="warning" message="Ignore me" source="detekt.LongMethod" />\n'
                            "</file>\n"
                            f'<file name="{os.path.join(cwd, _rel)}">\n'
                            f'  <error line="42" column="9" severity="warning" message="{_msg}" source="{_src}" />\n'
                            "</file>\n"
                            "</checkstyle>\n"
                        )
                    return 1, "", "Analysis failed"

                with patch("auto_gate._run_cmd", side_effect=fake_detekt_fail), \
                     patch("auto_gate.run_python_tests", return_value={"passed": True, "ran": 0, "failing_tests": [], "details": "ok"}), \
                     patch("auto_gate.run_android_tests", return_value={"passed": True, "ran": 0, "failing_tests": [], "xml_files": [], "details": "ok"}):
                    gate_res = auto_gate.run_automated_gates(
                        ticket_key="ATT-9845",
                        tier="tier-c",
                        repo_root=tmp,
                        changed_files=[rel_target],
                    )

                self.assertEqual(gate_res["verdict"], "FAIL")
                expected_rule = rule_src.split(".", 1)[1]
                expected_diag = f"{rel_target}:42 [{expected_rule}] {msg}"
                self.assertEqual(gate_res["detekt_findings"], [expected_diag])
                self.assertFalse(gate_res["detekt_infra_failure"])
                self.assertEqual(gate_res["detekt_summary"]["failure_kind"], "CODE_VIOLATION")
                self.assertFalse(gate_res["detekt_summary"]["infra_failure"])
                md = auto_gate.render_gate_report_markdown(gate_res)
                self.assertIn(expected_diag, md)
                self.assertNotIn("Detekt Infra Failure", md)
                self.assertNotIn("Unmodified.kt:99", md)

    def test_detekt_clears_stale_xml_and_fails_on_gradle_error_without_report(self):
        """ATT-9845: Stale detekt.xml is deleted before Gradle runs so a failing build never passes on stale XML."""
        with tempfile.TemporaryDirectory() as tmp:
            kt_path = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "Broken.kt")
            xml_path = os.path.join(tmp, "app", "build", "reports", "detekt", "detekt.xml")
            os.makedirs(os.path.dirname(kt_path), exist_ok=True)
            os.makedirs(os.path.dirname(xml_path), exist_ok=True)
            with open(kt_path, "w", encoding="utf-8") as fh:
                fh.write("class Broken\n")
            # Pre-existing clean XML from an earlier run
            with open(xml_path, "w", encoding="utf-8") as xfh:
                xfh.write('<?xml version="1.0" encoding="UTF-8"?><checkstyle version="4.3"></checkstyle>')

            def fake_gradle_crash(cmd, cwd, timeout=900):
                # Gradle aborts on syntax/config error without generating detekt.xml
                return 1, "", "e: Syntax error in Broken.kt"

            with patch("auto_gate._run_cmd", side_effect=fake_gradle_crash):
                res = auto_gate.run_detekt_check(
                    ["app/src/main/java/com/example/Broken.kt"],
                    repo_root=tmp,
                )

            self.assertFalse(os.path.exists(xml_path))
            self.assertFalse(res["passed"])
            self.assertEqual(res["failure_kind"], "INFRA_FAILURE")
            self.assertTrue(res["infra_failure"])
            self.assertEqual(res["infra_reason"], "missing_detekt_xml")
            self.assertEqual(res["findings"], [])
            self.assertIn("INFRA_FAILURE", res["details"])
            self.assertIn("without producing app/build/reports/detekt/detekt.xml", res["details"])

    def test_detekt_passes_explicit_kotlin_daemon_jvmargs_override(self):
        """ATT-10793 AC-1: Detekt invocations pass -Pkotlin.daemon.jvmargs to override host ~/.gradle/gradle.properties."""
        with tempfile.TemporaryDirectory() as tmp:
            kt_path = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "Foo.kt")
            os.makedirs(os.path.dirname(kt_path), exist_ok=True)
            with open(kt_path, "w", encoding="utf-8") as fh:
                fh.write("class Foo\n")

            custom_jvmargs = "-Xmx8192m -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError"
            with open(os.path.join(tmp, "gradle.properties"), "w", encoding="utf-8") as fh:
                fh.write(f"# comment\nkotlin.daemon.jvmargs={custom_jvmargs}\n")

            seen_cmds = []

            def fake_detekt_ok(cmd, cwd, timeout=900):
                seen_cmds.append(cmd)
                xml_path = os.path.join(cwd, "app", "build", "reports", "detekt", "detekt.xml")
                os.makedirs(os.path.dirname(xml_path), exist_ok=True)
                with open(xml_path, "w", encoding="utf-8") as xfh:
                    xfh.write('<?xml version="1.0" encoding="UTF-8"?><checkstyle version="4.3"></checkstyle>')
                return 0, "", ""

            with patch("auto_gate._run_cmd", side_effect=fake_detekt_ok):
                res = auto_gate.run_detekt_check(["app/src/main/java/com/example/Foo.kt"], repo_root=tmp)
            self.assertTrue(res["passed"])
            self.assertEqual(
                seen_cmds[0],
                ["./gradlew", ":app:detekt", "--continue", f"-Pkotlin.daemon.jvmargs={custom_jvmargs}"],
            )

            # Without kotlin.daemon.jvmargs in repo gradle.properties, falls back to DEFAULT_KOTLIN_DAEMON_JVMARGS
            with open(os.path.join(tmp, "gradle.properties"), "w", encoding="utf-8") as fh:
                fh.write("org.gradle.parallel=true\n")
            with patch("auto_gate._run_cmd", side_effect=fake_detekt_ok):
                res_default = auto_gate.run_detekt_check(["app/src/main/java/com/example/Foo.kt"], repo_root=tmp)
            self.assertTrue(res_default["passed"])
            self.assertEqual(
                seen_cmds[1],
                [
                    "./gradlew",
                    ":app:detekt",
                    "--continue",
                    f"-Pkotlin.daemon.jvmargs={auto_gate.DEFAULT_KOTLIN_DAEMON_JVMARGS}",
                ],
            )

    def test_detekt_distinguishes_daemon_oom_and_crash_infra_failures_from_code_violations(self):
        """ATT-10793 AC-2: OOM, daemon crash, OSError, and missing detekt.xml surface INFRA_FAILURE without misreporting code findings."""
        cases = [
            (
                "oom_without_xml",
                False,
                (1, "Cmd: -Pkotlin.daemon.jvmargs=-Xmx6144m -XX:+ExitOnOutOfMemoryError", "java.lang.OutOfMemoryError: Java heap space"),
                "kotlin_daemon_oom",
            ),
            (
                "daemon_crash_without_xml",
                False,
                (1, "", "e: Could not connect to Kotlin compile daemon\nDaemon compilation failed"),
                "kotlin_daemon_crash",
            ),
            (
                "oom_with_empty_xml_and_unmodified_debt",
                True,
                (1, "", "Expiring Daemon because JVM heap space is exhausted"),
                "kotlin_daemon_oom",
            ),
        ]
        for label, write_xml, cmd_result, expected_reason in cases:
            with self.subTest(label=label):
                with tempfile.TemporaryDirectory() as tmp:
                    kt_rel = "app/src/main/java/com/example/Target.kt"
                    kt_path = os.path.join(tmp, kt_rel)
                    os.makedirs(os.path.dirname(kt_path), exist_ok=True)
                    with open(kt_path, "w", encoding="utf-8") as fh:
                        fh.write("class Target\n")

                    def fake_cmd(cmd, cwd, timeout=900, _write_xml=write_xml, _res=cmd_result):
                        if _write_xml:
                            xml_path = os.path.join(cwd, "app", "build", "reports", "detekt", "detekt.xml")
                            os.makedirs(os.path.dirname(xml_path), exist_ok=True)
                            with open(xml_path, "w", encoding="utf-8") as xfh:
                                xfh.write(
                                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                                    '<checkstyle version="4.3">\n'
                                    f'<file name="{os.path.join(cwd, "app/src/main/java/com/example/Unmodified.kt")}">\n'
                                    '  <error line="1" column="1" severity="warning" message="Debt" source="detekt.LongMethod" />\n'
                                    "</file>\n</checkstyle>\n"
                                )
                        return _res

                    with patch("auto_gate._run_cmd", side_effect=fake_cmd), \
                         patch("auto_gate.run_python_tests", return_value={"passed": True, "ran": 0, "failing_tests": [], "details": "ok"}), \
                         patch("auto_gate.run_android_tests", return_value={"passed": True, "ran": 0, "failing_tests": [], "xml_files": [], "details": "ok"}):
                        gate_res = auto_gate.run_automated_gates(
                            ticket_key="ATT-10793",
                            tier="tier-c",
                            repo_root=tmp,
                            changed_files=[kt_rel],
                        )

                    self.assertEqual(gate_res["verdict"], "FAIL")
                    self.assertEqual(gate_res["detekt_findings"], [])
                    self.assertTrue(gate_res["detekt_infra_failure"])
                    detekt_sum = gate_res["detekt_summary"]
                    self.assertEqual(detekt_sum["failure_kind"], "INFRA_FAILURE")
                    self.assertTrue(detekt_sum["infra_failure"])
                    self.assertEqual(detekt_sum["infra_reason"], expected_reason)

                    detekt_chk = next(c for c in gate_res["checks"] if c["name"] == "detekt_diff")
                    self.assertFalse(detekt_chk["passed"])
                    self.assertEqual(detekt_chk["failure_kind"], "INFRA_FAILURE")
                    self.assertTrue(detekt_chk["infra_failure"])
                    self.assertEqual(detekt_chk["infra_reason"], expected_reason)
                    self.assertIn(f"INFRA_FAILURE ({expected_reason})", detekt_chk["details"])

                    md = auto_gate.render_gate_report_markdown(gate_res)
                    self.assertIn(f"**Detekt Infra Failure (`{expected_reason}` — not a Detekt code violation)**", md)
                    self.assertNotIn("**Detekt Violation(s)**", md)

        # OSError invoking ./gradlew also surfaces INFRA_FAILURE
        with tempfile.TemporaryDirectory() as tmp:
            kt_rel = "app/src/main/java/com/example/Target.kt"
            kt_path = os.path.join(tmp, kt_rel)
            os.makedirs(os.path.dirname(kt_path), exist_ok=True)
            with open(kt_path, "w", encoding="utf-8") as fh:
                fh.write("class Target\n")
            with patch("auto_gate._run_cmd", side_effect=OSError("Permission denied")):
                res_os = auto_gate.run_detekt_check([kt_rel], repo_root=tmp)
            self.assertFalse(res_os["passed"])
            self.assertEqual(res_os["failure_kind"], "INFRA_FAILURE")
            self.assertTrue(res_os["infra_failure"])
            self.assertEqual(res_os["infra_reason"], "gradle_invocation_error")

        # Guard against false positives when Gradle logs -XX:+ExitOnOutOfMemoryError alongside real Detekt code findings
        with tempfile.TemporaryDirectory() as tmp:
            kt_rel = "app/src/main/java/com/example/Dirty.kt"
            kt_path = os.path.join(tmp, kt_rel)
            os.makedirs(os.path.dirname(kt_path), exist_ok=True)
            with open(kt_path, "w", encoding="utf-8") as fh:
                fh.write("class Dirty\n")

            def fake_code_violation(cmd, cwd, timeout=900):
                xml_path = os.path.join(cwd, "app", "build", "reports", "detekt", "detekt.xml")
                os.makedirs(os.path.dirname(xml_path), exist_ok=True)
                with open(xml_path, "w", encoding="utf-8") as xfh:
                    xfh.write(
                        '<?xml version="1.0" encoding="UTF-8"?>\n'
                        '<checkstyle version="4.3">\n'
                        f'<file name="{os.path.join(cwd, kt_rel)}">\n'
                        '  <error line="3" column="1" severity="warning" message="Magic number" source="detekt.MagicNumber" />\n'
                        "</file>\n</checkstyle>\n"
                    )
                return 1, "-Pkotlin.daemon.jvmargs=-Xmx6144m -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError", "Analysis failed with 1 weighted issues."

            with patch("auto_gate._run_cmd", side_effect=fake_code_violation):
                res_code = auto_gate.run_detekt_check([kt_rel], repo_root=tmp)
            self.assertFalse(res_code["passed"])
            self.assertEqual(res_code["failure_kind"], "CODE_VIOLATION")
            self.assertFalse(res_code["infra_failure"])
            self.assertIsNone(res_code["infra_reason"])
            self.assertEqual(res_code["findings"], [f"{kt_rel}:3 [MagicNumber] Magic number"])

    def test_detekt_cross_worktree_path_normalization(self):
        """ATT-9845: Paths from other worktrees, symlinks, or backslashes normalize to repo-relative app/src/.../*.kt."""
        with tempfile.TemporaryDirectory() as tmp:
            rel_main = "app/src/main/java/com/example/WorktreeFile.kt"
            rel_test = "app/src/test/java/com/example/WorktreeFileTest.kt"
            for rel in (rel_main, rel_test):
                full = os.path.join(tmp, rel)
                os.makedirs(os.path.dirname(full), exist_ok=True)
                with open(full, "w", encoding="utf-8") as fh:
                    fh.write("class W\n")

            xml_path = os.path.join(tmp, "detekt.xml")
            with open(xml_path, "w", encoding="utf-8") as xfh:
                xfh.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<checkstyle version="4.3">\n'
                    '<file name="/tmp/att_other_worktree/app/src/main/java/com/example/WorktreeFile.kt">\n'
                    '  <error line="7" column="3" severity="warning" message="Too long" source="detekt.LongMethod" />\n'
                    "</file>\n"
                    '<file name="C:\\repo\\app\\src\\test\\java\\com\\example\\WorktreeFileTest.kt">\n'
                    '  <error line="19" column="1" severity="warning" message="Line too long" source="detekt.MaxLineLength" />\n'
                    "</file>\n"
                    '<file name="/other/worktree/app/src/main/java/com/example/NotInDiff.kt">\n'
                    '  <error line="5" column="1" severity="warning" message="Ignored" source="detekt.MagicNumber" />\n'
                    "</file>\n"
                    "</checkstyle>\n"
                )

            parsed = auto_gate.parse_detekt_xml(xml_path, [rel_main, rel_test], repo_root=tmp)
            self.assertIsNone(parsed["parse_error"])
            self.assertEqual(
                parsed["findings"],
                [
                    f"{rel_main}:7 [LongMethod] Too long",
                    f"{rel_test}:19 [MaxLineLength] Line too long",
                ],
            )
            self.assertEqual(parsed["ignored_unmodified_findings"], 1)

    def test_cli_skip_detekt_flag_forwarded_and_nonzero_exit_on_detekt_fail(self):
        """ATT-9845: --skip-detekt forwards run_detekt=False and CLI exits 1 on Detekt violation printing file:line."""
        fake_pass = {
            "schema_version": "1.0.0",
            "ticket_key": "ATT-9845",
            "risk_tier": "tier-c",
            "commit_sha": "deadbeef1234",
            "run_started_utc": "2026-11-28T16:30:00+00:00",
            "ui_touching": False,
            "checks": [{"name": "detekt_diff", "passed": True, "details": "Skipped (--skip-detekt)."}],
            "verdict": "PASS",
            "failing_tests": [],
            "detekt_findings": [],
        }
        with patch("auto_gate.run_automated_gates", return_value=fake_pass) as mock_gates:
            rc = auto_gate.main(["--ticket", "ATT-9845", "--tier", "tier-c", "--skip-detekt"])
        self.assertEqual(rc, 0)
        mock_gates.assert_called_once_with(
            ticket_key="ATT-9845",
            tier="tier-c",
            repo_root=auto_gate.REPO_ROOT,
            base_ref="develop",
            run_tests=True,
            batch_size=auto_gate.DEFAULT_BATCH_SIZE,
            reuse_junit_xmls=False,
            max_dependent_suites=None,
            run_detekt=False,
        )

        fake_fail = {
            "schema_version": "1.0.0",
            "ticket_key": "ATT-9845",
            "risk_tier": "tier-c",
            "commit_sha": "deadbeef1234",
            "run_started_utc": "2026-11-28T16:30:00+00:00",
            "ui_touching": False,
            "checks": [{
                "name": "detekt_diff",
                "passed": False,
                "details": "Detekt found 1 violation(s) in 1 modified .kt file(s): app/src/test/java/com/example/FooTest.kt:14 [MaxLineLength] Line too long",
            }],
            "verdict": "FAIL",
            "failing_tests": [],
            "detekt_findings": ["app/src/test/java/com/example/FooTest.kt:14 [MaxLineLength] Line too long"],
        }
        with patch("auto_gate.run_automated_gates", return_value=fake_fail):
            rc_fail = auto_gate.main(["--ticket", "ATT-9845", "--tier", "tier-c"])
        self.assertEqual(rc_fail, 1)

    def test_write_bundle_skip_tests_blocked_when_prod_or_test_files_changed(self):
        """ATT-9896 AC 2: --write-bundle --skip-tests (without --reuse-junit-xmls) is hard-blocked on prod/test changes."""
        for changed_path in (
            "app/src/main/java/com/example/Foo.kt",
            "app/src/test/java/com/example/FooTest.kt",
            "app/src/androidTest/java/com/example/FooAndroidTest.kt",
            "tools/auto_gate.py",
        ):
            with tempfile.TemporaryDirectory() as tmp:
                res = auto_gate.run_automated_gates(
                    ticket_key="ATT-9896",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=[changed_path],
                    run_tests=False,
                    reuse_junit_xmls=False,
                    run_detekt=False,
                    write_bundle=True,
                )
                self.assertEqual(res["verdict"], "FAIL", f"Expected FAIL for {changed_path}")
                self.assertTrue(res["skip_tests_blocked"])
                self.assertTrue(any("BLOCKED: --write-bundle --skip-tests" in m for m in res["failing_tests"]))

                b_ok, bundle_rel, b_msgs = auto_gate.build_evidence_bundle(res, repo_root=tmp)
                self.assertFalse(b_ok)
                self.assertTrue(any("--skip-tests" in m for m in b_msgs))
                self.assertFalse(os.path.exists(os.path.join(tmp, bundle_rel, "manifest.json")))

        # CLI integration: --write-bundle --skip-tests exits non-zero without writing bundle or advancing Jira
        with tempfile.TemporaryDirectory() as tmp:
            with patch("auto_gate.REPO_ROOT", tmp), \
                 patch("auto_gate.discover_changed_files", return_value=["tools/auto_gate.py"]), \
                 patch("auto_gate.get_head_sha", return_value="deadbeef1234"), \
                 patch("auto_gate.advance_jira_after_auto_gate") as mock_adv:
                rc = auto_gate.main([
                    "--ticket", "ATT-9896", "--tier", "tier-c",
                    "--skip-tests", "--skip-detekt", "--write-bundle", "--advance-jira",
                ])
            self.assertEqual(rc, 1)
            mock_adv.assert_not_called()
            self.assertFalse(
                os.path.exists(os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-9896"))
            )

        # Docs-only change with --write-bundle --skip-tests is allowed
        with tempfile.TemporaryDirectory() as tmp:
            res_docs = auto_gate.run_automated_gates(
                ticket_key="ATT-9896",
                tier="tier-c",
                repo_root=tmp,
                changed_files=["docs/management/risk_register.md"],
                run_tests=False,
                reuse_junit_xmls=False,
                run_detekt=False,
                write_bundle=True,
            )
            self.assertEqual(res_docs["verdict"], "PASS")
            self.assertFalse(res_docs["skip_tests_blocked"])
            b_ok_docs, _, _ = auto_gate.build_evidence_bundle(res_docs, repo_root=tmp)
            self.assertTrue(b_ok_docs)

        # Lint-only dry run (--skip-tests WITHOUT --write-bundle) remains allowed
        with tempfile.TemporaryDirectory() as tmp:
            res_dry = auto_gate.run_automated_gates(
                ticket_key="ATT-9896",
                tier="tier-c",
                repo_root=tmp,
                changed_files=["app/src/main/java/com/example/Foo.kt"],
                run_tests=False,
                reuse_junit_xmls=False,
                run_detekt=False,
                write_bundle=False,
            )
            self.assertEqual(res_dry["verdict"], "PASS")
            self.assertFalse(res_dry["skip_tests_blocked"])

        # --write-bundle --skip-tests --reuse-junit-xmls with fresh XML passes and writes compact junit_summary.json
        with tempfile.TemporaryDirectory() as tmp:
            test_file = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "FreshReuseTest.kt")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(os.path.dirname(test_file), exist_ok=True)
            os.makedirs(xml_dir, exist_ok=True)
            with open(test_file, "w", encoding="utf-8") as tf:
                tf.write("class FreshReuseTest\n")
            xml_path = os.path.join(xml_dir, "TEST-com.example.FreshReuseTest.xml")
            with open(xml_path, "w", encoding="utf-8") as xf:
                xf.write(
                    '<testsuite name="com.example.FreshReuseTest" tests="1" failures="0" errors="0">'
                    '<testcase classname="com.example.FreshReuseTest" name="ok"/></testsuite>'
                )
            now = time.time()
            os.utime(test_file, (now - 30, now - 30))
            os.utime(xml_path, (now, now))
            with patch("auto_gate.run_detekt_check", return_value={"passed": True, "skipped": False, "modified_kt_files": [], "findings": [], "ignored_unmodified_findings": 0, "details": "Detekt clean."}):
                res_reuse = auto_gate.run_automated_gates(
                    ticket_key="ATT-9896",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/FreshReuseTest.kt"],
                    run_tests=False,
                    reuse_junit_xmls=True,
                    run_detekt=True,
                    write_bundle=True,
                )
            self.assertEqual(res_reuse["verdict"], "PASS", res_reuse)
            b_ok_reuse, bundle_rel, _ = auto_gate.build_evidence_bundle(res_reuse, repo_root=tmp)
            self.assertTrue(b_ok_reuse)
            self.assertFalse(os.path.exists(os.path.join(tmp, bundle_rel, "junit")))
            self.assertTrue(os.path.isfile(os.path.join(tmp, bundle_rel, "junit_summary.json")))
            with open(os.path.join(tmp, bundle_rel, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es = json.load(sf)
            self.assertIs(es["run_tests"], False)
            self.assertIs(es["reuse_junit_xmls"], True)
            self.assertIs(es["prod_or_test_changed"], True)
            self.assertIs(es["android_prod_or_test_changed"], True)
            self.assertIs(es["python_prod_or_test_changed"], False)

    def test_bounce1_reuse_junit_xmls_blocks_python_and_zero_xml_and_counts_malformed_xml_errors(self):
        """ATT-9896 Stage 6 Bounce 1: Block Python/0-XML bypass under --reuse-junit-xmls, emit provenance flags, and count malformed XML errors."""
        import verify_requirement_governance as vrg

        # 1. --write-bundle --skip-tests --reuse-junit-xmls MUST NOT bypass Python tests when tools/*.py changed
        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "tools"), exist_ok=True)
            with open(os.path.join(tmp, "tools", "auto_gate.py"), "w", encoding="utf-8") as f:
                f.write("# stub\n")
            with open(os.path.join(tmp, "tools", "test_auto_gate.py"), "w", encoding="utf-8") as f:
                f.write("import unittest\n")
            res_py = auto_gate.run_automated_gates(
                ticket_key="ATT-9896",
                tier="tier-b",
                repo_root=tmp,
                changed_files=["tools/auto_gate.py"],
                run_tests=False,
                reuse_junit_xmls=True,
                run_detekt=False,
                write_bundle=True,
            )
            self.assertEqual(res_py["verdict"], "FAIL")
            self.assertTrue(res_py["skip_tests_blocked"])
            self.assertTrue(any("cannot bypass Python tests" in m for m in res_py["failing_tests"]))
            b_ok_py, _, _ = auto_gate.build_evidence_bundle(res_py, repo_root=tmp)
            self.assertFalse(b_ok_py)

        # 2. --write-bundle --skip-tests --reuse-junit-xmls MUST NOT pass with 0 reused XMLs when Android prod/test changed
        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "app", "src", "main", "java", "com", "example"), exist_ok=True)
            with open(os.path.join(tmp, "app", "src", "main", "java", "com", "example", "BrandNew.kt"), "w", encoding="utf-8") as f:
                f.write("class BrandNew\n")
            with patch("auto_gate.run_detekt_check", return_value={"passed": True, "skipped": False, "modified_kt_files": [], "findings": [], "ignored_unmodified_findings": 0, "details": "Detekt clean."}):
                res_zero = auto_gate.run_automated_gates(
                    ticket_key="ATT-9896",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/main/java/com/example/BrandNew.kt"],
                    run_tests=False,
                    reuse_junit_xmls=True,
                    run_detekt=True,
                    write_bundle=True,
                )
            self.assertEqual(res_zero["verdict"], "FAIL")
            self.assertTrue(res_zero["skip_tests_blocked"])
            self.assertTrue(any("reused 0 Android JUnit XMLs" in m for m in res_zero["failing_tests"]))
            b_ok_zero, _, _ = auto_gate.build_evidence_bundle(res_zero, repo_root=tmp)
            self.assertFalse(b_ok_zero)

        # 3. Malformed JUnit XML parse error must propagate into junit_summary.json totals.errors & suites
        with tempfile.TemporaryDirectory() as tmp:
            bad_xml = os.path.join(tmp, "TEST-com.example.CorruptTest.xml")
            with open(bad_xml, "w", encoding="utf-8") as bf:
                bf.write("<testsuite name='broken'><testcase")
            summary = auto_gate.summarize_junit_xml_files([bad_xml])
            self.assertEqual(summary["totals"]["suites"], 1)
            self.assertEqual(summary["totals"]["source_xml_count"], 1)
            self.assertEqual(summary["totals"]["tests"], 0)
            self.assertEqual(summary["totals"]["errors"], 1)
            self.assertEqual(len(summary["suites"]), 1)
            self.assertEqual(summary["suites"][0]["errors"], 1)
            self.assertIn("parse_error", summary["suites"][0])

            gate_res = {
                "ticket_key": "ATT-9896",
                "risk_tier": "tier-b",
                "commit_sha": "deadbeef1234",
                "run_started_utc": "2026-11-30T07:45:00+00:00",
                "ui_touching": False,
                "run_tests": True,
                "reuse_junit_xmls": False,
                "prod_or_test_changed": True,
                "verdict": "FAIL",
                "android_xml_files": [bad_xml],
                "android_test_summary": {"passed": False, "ran": 0},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [],
            }
            b_ok, bundle_rel, b_msgs = auto_gate.build_evidence_bundle(gate_res, repo_root=tmp)
            self.assertTrue(b_ok, b_msgs)
            v_ok, v_msgs = vrg.verify_ticket_evidence_bundle("ATT-9896", repo_root=tmp, require_provenance=True)
            self.assertTrue(v_ok, v_msgs)

    @tst("TST-PRO-147.1")
    def test_same_commit_fail_to_pass_logs_flake_register_idempotently_and_keeps_pass(self):
        """ATT-10107 / Q49-06: Same-commit FAIL->PASS for Android & Python logs to flake_register.jsonl without failing PASS."""
        with tempfile.TemporaryDirectory() as tmp:
            xml_fail = os.path.join(tmp, "TEST-com.example.FlakyTest.xml")
            with open(xml_fail, "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.FlakyTest" tests="1" failures="1" errors="0">'
                    '<testcase classname="com.example.FlakyTest" name="flakyCase"><failure message="boom"/></testcase>'
                    '</testsuite>'
                )
            xml_pass = os.path.join(tmp, "TEST-com.example.FlakyTest.pass.xml")
            with open(xml_pass, "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.FlakyTest" tests="1" failures="0" errors="0">'
                    '<testcase classname="com.example.FlakyTest" name="flakyCase"/></testsuite>'
                )

            with patch("auto_gate.get_head_sha", return_value="abc123456789"), \
                 patch("auto_gate.run_android_tests", side_effect=[
                     {"passed": False, "ran": 1, "failing_tests": ["com.example.FlakyTest.flakyCase"], "xml_files": [xml_fail], "prior_failing_xml_tests": [], "details": "Failed"},
                     {"passed": True, "ran": 1, "failing_tests": [], "xml_files": [xml_pass], "prior_failing_xml_tests": [], "details": "1 passed"},
                     {"passed": True, "ran": 1, "failing_tests": [], "xml_files": [xml_pass], "prior_failing_xml_tests": [], "details": "1 passed"},
                 ]), \
                 patch("auto_gate.run_python_tests", side_effect=[
                     {"passed": False, "ran": 1, "failing_tests": ["tools/test_demo.py::test_py_flake"], "details": "Failed"},
                     {"passed": True, "ran": 1, "failing_tests": [], "details": "1 passed"},
                     {"passed": True, "ran": 1, "failing_tests": [], "details": "1 passed"},
                 ]):
                r_fail = auto_gate.run_automated_gates(
                    ticket_key="ATT-10107",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/FlakyTest.kt", "tools/test_demo.py"],
                    run_detekt=False,
                )
                self.assertEqual(r_fail["verdict"], "FAIL")

                # Second run on same commit passes -> logs both Android and Python flakes, keeps PASS
                r_pass1 = auto_gate.run_automated_gates(
                    ticket_key="ATT-10107",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/FlakyTest.kt", "tools/test_demo.py"],
                    run_detekt=False,
                )
                self.assertEqual(r_pass1["verdict"], "PASS")
                self.assertEqual(len(r_pass1["flake_events"]), 2)
                md = auto_gate.render_gate_report_markdown(r_pass1)
                self.assertIn("Flake Notice", md)
                self.assertIn("com.example.FlakyTest.flakyCase", md)

                # Third run (repeated PASS) must NOT duplicate entries
                r_pass2 = auto_gate.run_automated_gates(
                    ticket_key="ATT-10107",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/FlakyTest.kt", "tools/test_demo.py"],
                    run_detekt=False,
                )
                self.assertEqual(r_pass2["verdict"], "PASS")
                self.assertEqual(r_pass2["flake_events"], [])

            reg_path = os.path.join(tmp, auto_gate.FLAKE_REGISTER_REL_PATH)
            self.assertTrue(os.path.isfile(reg_path))
            with open(reg_path, "r", encoding="utf-8") as rf:
                rows = [json.loads(line) for line in rf if line.strip()]
            self.assertEqual(len(rows), 2)
            self.assertEqual({r["domain"] for r in rows}, {"android", "python"})
            self.assertTrue(all(r["commit_sha"] == "abc123456789" and r["transition"] == "SAME_COMMIT_FAIL->PASS" for r in rows))

            # Different commit SHA after a FAIL does NOT log a same-commit flake
            with patch("auto_gate.get_head_sha", return_value="def999999999"), \
                 patch("auto_gate.run_android_tests", return_value={
                     "passed": True, "ran": 1, "failing_tests": [], "xml_files": [xml_pass], "prior_failing_xml_tests": [], "details": "1 passed",
                 }), \
                 patch("auto_gate.run_python_tests", return_value={
                     "passed": True, "ran": 1, "failing_tests": [], "details": "1 passed",
                 }):
                r_other = auto_gate.run_automated_gates(
                    ticket_key="ATT-10107",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/FlakyTest.kt"],
                    run_detekt=False,
                )
            self.assertEqual(r_other["flake_events"], [])

    @tst("TST-PRO-147.1")
    def test_overridden_prior_failing_junit_xml_logged_on_rerun_pass_and_stale_ignored(self):
        """ATT-10107 / Q49-06: Prior-run failing XML overridden on rerun logs XML_FAIL_OVERRIDDEN->PASS; pre-edit stale XML is ignored."""
        with tempfile.TemporaryDirectory() as tmp:
            test_file = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "XmlFlakeTest.kt")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(os.path.dirname(test_file), exist_ok=True)
            os.makedirs(xml_dir, exist_ok=True)
            with open(test_file, "w", encoding="utf-8") as tf:
                tf.write("class XmlFlakeTest\n")
            xml_path = os.path.join(xml_dir, "TEST-com.example.XmlFlakeTest.xml")
            with open(xml_path, "w", encoding="utf-8") as xf:
                xf.write(
                    '<testsuite name="com.example.XmlFlakeTest" tests="1" failures="1" errors="0">'
                    '<testcase classname="com.example.XmlFlakeTest" name="intermittentCase"><failure message="race"/></testcase>'
                    '</testsuite>'
                )
            now = time.time()
            # 1. Stale failing XML older than test_file mtime must be ignored
            os.utime(test_file, (now - 10, now - 10))
            os.utime(xml_path, (now - 30, now - 30))
            stale_found = auto_gate._inspect_prior_failing_xmls(
                ["com.example.XmlFlakeTest"],
                repo_root=tmp,
                changed_files=["app/src/test/java/com/example/XmlFlakeTest.kt"],
            )
            self.assertEqual(stale_found, [])

            # 2. Fresh failing XML newer than test_file mtime overridden by passing Gradle rerun logs flake
            os.utime(xml_path, (now, now))
            def fake_gradlew_pass(cmd, cwd, timeout=900):
                with open(xml_path, "w", encoding="utf-8") as pf:
                    pf.write(
                        '<testsuite name="com.example.XmlFlakeTest" tests="1" failures="0" errors="0">'
                        '<testcase classname="com.example.XmlFlakeTest" name="intermittentCase"/></testsuite>'
                    )
                return 0, "BUILD SUCCESSFUL", ""

            with patch("auto_gate.get_head_sha", return_value="beef12345678"), \
                 patch("auto_gate._run_cmd", side_effect=fake_gradlew_pass):
                res = auto_gate.run_automated_gates(
                    ticket_key="ATT-10107",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/XmlFlakeTest.kt"],
                    run_detekt=False,
                )
            self.assertEqual(res["verdict"], "PASS")
            self.assertEqual(len(res["flake_events"]), 1)
            ev = res["flake_events"][0]
            self.assertEqual(ev["test_id"], "com.example.XmlFlakeTest.intermittentCase")
            self.assertEqual(ev["transition"], "XML_FAIL_OVERRIDDEN->PASS")
            self.assertEqual(ev["detection_mode"], "overridden_failing_xml")

    @tst("TST-PRO-147.1")
    def test_same_commit_fail_to_pass_android_does_not_double_log_xml_and_history(self):
        """ATT-10107: Run 1 FAIL (writing history + JUnit XML) followed by Run 2 PASS logs exactly 1 flake row."""
        with tempfile.TemporaryDirectory() as tmp:
            test_file = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "E2EFlakeTest.kt")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(os.path.dirname(test_file), exist_ok=True)
            os.makedirs(xml_dir, exist_ok=True)
            with open(test_file, "w", encoding="utf-8") as tf:
                tf.write("class E2EFlakeTest\n")
            old_ts = time.time() - 60
            os.utime(test_file, (old_ts, old_ts))
            xml_path = os.path.join(xml_dir, "TEST-com.example.E2EFlakeTest.xml")

            call_idx = {"n": 0}

            def fake_gradlew(cmd, cwd, timeout=900):
                call_idx["n"] += 1
                if call_idx["n"] == 1:
                    with open(xml_path, "w", encoding="utf-8") as xf:
                        xf.write(
                            '<testsuite name="com.example.E2EFlakeTest" tests="1" failures="1" errors="0">'
                            '<testcase classname="com.example.E2EFlakeTest" name="intermittentCase">'
                            '<failure message="race"/></testcase></testsuite>'
                        )
                    return 1, "", "1 test failed"
                with open(xml_path, "w", encoding="utf-8") as xf:
                    xf.write(
                        '<testsuite name="com.example.E2EFlakeTest" tests="1" failures="0" errors="0">'
                        '<testcase classname="com.example.E2EFlakeTest" name="intermittentCase"/></testsuite>'
                    )
                return 0, "BUILD SUCCESSFUL", ""

            with patch("auto_gate.get_head_sha", return_value="cafe12345678"), \
                 patch("auto_gate._run_cmd", side_effect=fake_gradlew):
                r_fail = auto_gate.run_automated_gates(
                    ticket_key="ATT-10107",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/E2EFlakeTest.kt"],
                    run_detekt=False,
                )
                self.assertEqual(r_fail["verdict"], "FAIL")

                r_pass = auto_gate.run_automated_gates(
                    ticket_key="ATT-10107",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/E2EFlakeTest.kt"],
                    run_detekt=False,
                )

            self.assertEqual(r_pass["verdict"], "PASS")
            self.assertEqual(len(r_pass["flake_events"]), 1)
            self.assertEqual(r_pass["flake_events"][0]["test_id"], "com.example.E2EFlakeTest.intermittentCase")
            self.assertEqual(r_pass["flake_events"][0]["detection_mode"], "prior_gate_run")

            reg_path = os.path.join(tmp, auto_gate.FLAKE_REGISTER_REL_PATH)
            with open(reg_path, "r", encoding="utf-8") as rf:
                rows = [json.loads(line) for line in rf if line.strip()]
            self.assertEqual(len(rows), 1)
            summary = method_scorecard.summarize_flake_register(reg_path)
            self.assertEqual(summary["repeat_offenders_count"], 0)

    @tst("TST-PRO-147.1")
    def test_android_flake_extraction_prefers_nested_xml_fresh_xml_and_gradle_console_before_fallback(self):
        """ATT-10515 / G50-05: Extract JUnit test_class/test_method from nested/fresh XMLs and Gradle console output before batch fallback."""
        # 1. Direct Gradle console extraction + simple-name resolution + _split_test_id handling
        console = (
            "> Task :app:testDebugUnitTest FAILED\n"
            "SimpleFlakyTest > raceMethod[0] FAILED\n"
            "com.example.OuterTest$Inner > innerFail FAILED\n"
            "1) legacyMethod(com.example.LegacyJUnit4Test)\n"
        )
        extracted = auto_gate._extract_gradle_console_failing_tests(
            console, batch_classes=["com.example.SimpleFlakyTest", "com.example.OuterTest"]
        )
        self.assertEqual(
            extracted,
            [
                "com.example.SimpleFlakyTest.raceMethod[0]",
                "com.example.OuterTest$Inner.innerFail",
                "com.example.LegacyJUnit4Test.legacyMethod",
            ],
        )
        self.assertEqual(
            auto_gate._split_test_id("com.example.SimpleFlakyTest.raceMethod(1.5)[0]", domain="android"),
            ("com.example.SimpleFlakyTest", "raceMethod(1.5)[0]"),
        )
        self.assertEqual(
            auto_gate._split_test_id("Gradle :app:testDebugUnitTest batch 1/2 exited non-zero (rc=1)", domain="android"),
            (None, None),
        )

        # 2. Nested ($-suffixed) XML + fresh unmatched failing XML extraction on FAIL -> PASS
        with tempfile.TemporaryDirectory() as tmp:
            test_file = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "OuterSuiteTest.kt")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(os.path.dirname(test_file), exist_ok=True)
            os.makedirs(xml_dir, exist_ok=True)
            with open(test_file, "w", encoding="utf-8") as tf:
                tf.write("class OuterSuiteTest\n")
            nested_xml = os.path.join(xml_dir, "TEST-com.example.OuterSuiteTest$Nested.xml")
            fresh_other_xml = os.path.join(xml_dir, "TEST-com.example.AuxiliaryWorkerTest.xml")

            call_idx = {"n": 0}

            def fake_gradlew_nested(cmd, cwd, timeout=900):
                call_idx["n"] += 1
                if call_idx["n"] == 1:
                    with open(nested_xml, "w", encoding="utf-8") as xf:
                        xf.write(
                            '<testsuite name="com.example.OuterSuiteTest$Nested" tests="1" failures="1" errors="0">'
                            '<testcase classname="com.example.OuterSuiteTest$Nested" name="nestedFlake">'
                            '<failure message="timing"/></testcase></testsuite>'
                        )
                    with open(fresh_other_xml, "w", encoding="utf-8") as xf:
                        xf.write(
                            '<testsuite name="com.example.AuxiliaryWorkerTest" tests="1" failures="0" errors="1">'
                            '<testcase classname="com.example.AuxiliaryWorkerTest" name="auxCrash">'
                            '<error message="boom"/></testcase></testsuite>'
                        )
                    return 1, "", ""
                for p in (nested_xml, fresh_other_xml):
                    with open(p, "w", encoding="utf-8") as xf:
                        xf.write('<testsuite name="clean" tests="1" failures="0" errors="0"><testcase classname="clean" name="ok"/></testsuite>')
                return 0, "BUILD SUCCESSFUL", ""

            with patch("auto_gate.get_head_sha", return_value="112233445566"), \
                 patch("auto_gate._run_cmd", side_effect=fake_gradlew_nested):
                r_fail = auto_gate.run_automated_gates(
                    ticket_key="ATT-10515",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/OuterSuiteTest.kt"],
                    run_detekt=False,
                )
                self.assertEqual(r_fail["verdict"], "FAIL")
                self.assertIn("com.example.OuterSuiteTest$Nested.nestedFlake", r_fail["failing_tests"])
                self.assertIn("com.example.AuxiliaryWorkerTest.auxCrash", r_fail["failing_tests"])

                r_pass = auto_gate.run_automated_gates(
                    ticket_key="ATT-10515",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/OuterSuiteTest.kt"],
                    run_detekt=False,
                )
                self.assertEqual(r_pass["verdict"], "PASS")
                classes = {ev["test_class"] for ev in r_pass["flake_events"]}
                self.assertEqual(classes, {"com.example.OuterSuiteTest$Nested", "com.example.AuxiliaryWorkerTest"})

        # 3. Gradle stdout/stderr extraction when XML is absent, plus fallback when neither XML nor stdout has test names
        with tempfile.TemporaryDirectory() as tmp:
            test_file = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "ConsoleFlakeTest.kt")
            os.makedirs(os.path.dirname(test_file), exist_ok=True)
            with open(test_file, "w", encoding="utf-8") as tf:
                tf.write("class ConsoleFlakeTest\n")

            seq = {"n": 0}

            def fake_gradlew_console(cmd, cwd, timeout=900):
                seq["n"] += 1
                if seq["n"] == 1:
                    return 1, "ConsoleFlakeTest > flakyTick FAILED\n", ""
                if seq["n"] == 2:
                    return 0, "BUILD SUCCESSFUL", ""
                if seq["n"] == 3:
                    return 1, "Execution failed for task ':app:testDebugUnitTest'.\n", "Worker killed"
                return 0, "BUILD SUCCESSFUL", ""

            with patch("auto_gate.get_head_sha", return_value="aabbccddeeff"), \
                 patch("auto_gate._run_cmd", side_effect=fake_gradlew_console):
                r_c_fail = auto_gate.run_automated_gates(
                    ticket_key="ATT-10515",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/ConsoleFlakeTest.kt"],
                    run_detekt=False,
                )
                self.assertEqual(r_c_fail["failing_tests"], ["com.example.ConsoleFlakeTest.flakyTick"])
                r_c_pass = auto_gate.run_automated_gates(
                    ticket_key="ATT-10515",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/ConsoleFlakeTest.kt"],
                    run_detekt=False,
                )
                self.assertEqual(len(r_c_pass["flake_events"]), 1)
                self.assertEqual(r_c_pass["flake_events"][0]["test_class"], "com.example.ConsoleFlakeTest")
                self.assertEqual(r_c_pass["flake_events"][0]["test_method"], "flakyTick")

            with patch("auto_gate.get_head_sha", return_value="ffeeddccbbaa"), \
                 patch("auto_gate._run_cmd", side_effect=fake_gradlew_console):
                r_fb_fail = auto_gate.run_automated_gates(
                    ticket_key="ATT-10515",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/ConsoleFlakeTest.kt"],
                    run_detekt=False,
                )
                self.assertTrue(r_fb_fail["failing_tests"][0].startswith("Gradle :app:testDebugUnitTest batch"))
                r_fb_pass = auto_gate.run_automated_gates(
                    ticket_key="ATT-10515",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/ConsoleFlakeTest.kt"],
                    run_detekt=False,
                )
                # ATT-10561: generic Gradle batch wrapper banner without a concrete test case is filtered out
                self.assertEqual(r_fb_pass["flake_events"], [])

    @tst("TST-PRO-147.1")
    def test_non_test_wrapper_and_missing_class_diagnostics_excluded_from_flake_register(self):
        """ATT-10561: Filter Gradle/gate/missing-class wrapper messages out of flake_register.jsonl while recording real tests."""
        # 1. Helper classification across authentic JUnit/unittest IDs and non-test wrapper/diagnostic strings
        self.assertTrue(auto_gate.is_authentic_flake_test_id("com.example.FlakyTest.flakyCase", domain="android"))
        self.assertTrue(auto_gate.is_authentic_flake_test_id("FlakyTest#flakyCase", domain="android"))
        self.assertTrue(auto_gate.is_authentic_flake_test_id("com.example.OuterTest$Inner.nested[0]", domain="android"))
        self.assertTrue(auto_gate.is_authentic_flake_test_id("com.example.MyTest.given x when y", domain="android"))
        self.assertTrue(auto_gate.is_authentic_flake_test_id("tools/test_demo.py::TestDemo.test_one", domain="python"))
        self.assertTrue(auto_gate.is_authentic_flake_test_id("tools.test_demo.TestDemo.test_one", domain="python"))

        non_test_android = [
            "Gradle :app:testDebugUnitTest batch 1/2 exited non-zero (rc=1; check compilation/test logs)",
            "Missing diff-added/modified runnable test class(es) in junit_summary.json: com.example.FooTest, com.example.BarTest",
            "Diff-added/modified runnable test class(es) recorded 0 executed tests in junit_summary.json: com.example.FooTest",
            "junit_summary.json missing valid suites list for diff-modified test class(es): com.example.FooTest",
            "TEST-com.example.BrokenTest.xml (XML parse error: syntax error)",
            "BLOCKED: --write-bundle --skip-tests without --reuse-junit-xmls is prohibited",
            "Selected 50 Android test suite(s), exceeding --max-dependent-suites=10.",
            "Explicit --android-test-results-dir has no JUnit XML files: /tmp/xml",
            "connectedDebugAndroidTest XML files contained 0 testcases.",
            "com.example.ClassOnlyWithoutMethod",
        ]
        for msg in non_test_android:
            self.assertFalse(auto_gate.is_authentic_flake_test_id(msg, domain="android"), msg)

        non_test_python = [
            "tools/test_demo.py (exit rc=1)",
            "tools/test_demo.py (runner failed without structured JSON, rc=1)",
            "tools/test_demo.py::module_load",
            "BLOCKED: --advance-jira --skip-tests without --reuse-junit-xmls is prohibited",
        ]
        for msg in non_test_python:
            self.assertFalse(auto_gate.is_authentic_flake_test_id(msg, domain="python"), msg)

        # 2. Direct append_flake_register_entries also drops wrapper/missing-class entries
        with tempfile.TemporaryDirectory() as tmp:
            appended = auto_gate.append_flake_register_entries([
                {
                    "ticket_key": "ATT-10561", "commit_sha": "abc123", "domain": "android",
                    "test_id": "Gradle :app:testDebugUnitTest batch 1/1 exited non-zero (rc=1; check compilation/test logs)",
                    "failed_at_utc": "2026-12-14T10:00:00+00:00",
                },
                {
                    "ticket_key": "ATT-10561", "commit_sha": "abc123", "domain": "android",
                    "test_id": "Missing diff-added/modified runnable test class(es) in junit_summary.json: com.example.FooTest",
                    "failed_at_utc": "2026-12-14T10:00:00+00:00",
                },
                {
                    "ticket_key": "ATT-10561", "commit_sha": "abc123", "domain": "android",
                    "test_id": "com.example.FlakyTest#flakyCase",
                    "failed_at_utc": "2026-12-14T10:00:00+00:00",
                },
            ], repo_root=tmp)
            self.assertEqual([e["test_id"] for e in appended], ["com.example.FlakyTest#flakyCase"])

        # 3. End-to-end SAME_COMMIT_FAIL->PASS: mixed wrapper + missing-class + real Android & Python failures
        with tempfile.TemporaryDirectory() as tmp:
            with patch("auto_gate.get_head_sha", return_value="deadbeef10561"), \
                 patch("auto_gate.run_android_tests", side_effect=[
                     {
                         "passed": False,
                         "ran": 1,
                         "failing_tests": [
                             "Gradle :app:testDebugUnitTest batch 1/2 exited non-zero (rc=1; check compilation/test logs)",
                             "Missing diff-added/modified runnable test class(es) in junit_summary.json: com.example.FooTest",
                             "com.example.RealFlakyTest.flakyCase",
                         ],
                         "xml_files": [],
                         "prior_failing_xml_tests": [],
                         "details": "Failed",
                     },
                     {
                         "passed": True,
                         "ran": 1,
                         "failing_tests": [],
                         "xml_files": [],
                         "prior_failing_xml_tests": [],
                         "details": "1 passed",
                     },
                 ]), \
                 patch("auto_gate.run_python_tests", side_effect=[
                     {
                         "passed": False,
                         "ran": 1,
                         "failing_tests": [
                             "tools/test_broken.py (runner failed without structured JSON, rc=1)",
                             "tools/test_real.py::RealPyTest.test_flaky",
                         ],
                         "details": "Failed",
                     },
                     {
                         "passed": True,
                         "ran": 1,
                         "failing_tests": [],
                         "details": "1 passed",
                     },
                 ]):
                r_fail = auto_gate.run_automated_gates(
                    ticket_key="ATT-10561",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/RealFlakyTest.kt", "tools/test_real.py"],
                    run_detekt=False,
                )
                self.assertEqual(r_fail["verdict"], "FAIL")

                r_pass = auto_gate.run_automated_gates(
                    ticket_key="ATT-10561",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/RealFlakyTest.kt", "tools/test_real.py"],
                    run_detekt=False,
                )
                self.assertEqual(r_pass["verdict"], "PASS")
                logged_ids = {ev["test_id"] for ev in r_pass["flake_events"]}
                self.assertEqual(
                    logged_ids,
                    {"com.example.RealFlakyTest.flakyCase", "tools/test_real.py::RealPyTest.test_flaky"},
                )
                reg_path = os.path.join(tmp, auto_gate.FLAKE_REGISTER_REL_PATH)
                with open(reg_path, "r", encoding="utf-8") as rf:
                    rows = [json.loads(line) for line in rf if line.strip()]
                self.assertEqual(len(rows), 2)
                self.assertTrue(all(r["test_class"] and r["test_method"] for r in rows))

    @tst("TST-PRO-148.1")
    def test_structured_python_unittest_runner_ignores_error_logs_and_emits_hashed_summary(self):
        """ATT-10106 / Q49-04: ERROR: logs on stdout/stderr do NOT create bogus failing tests; python_junit_summary.json is emitted and SHA-256 hashed."""
        import hashlib
        import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            tools_dir = os.path.join(tmp, "tools")
            os.makedirs(tools_dir, exist_ok=True)
            test_py = os.path.join(tools_dir, "test_sample_logs.py")
            with open(test_py, "w", encoding="utf-8") as f:
                f.write(
                    "import sys, unittest\n"
                    "class SampleLogTest(unittest.TestCase):\n"
                    "    def test_pass_with_error_logs(self):\n"
                    '        print("ERROR: Cannot do X")\n'
                    '        print("ERROR: Role missing ATT-9801", file=sys.stderr)\n'
                    "        self.assertTrue(True)\n"
                    "    def test_real_failure(self):\n"
                    '        print("ERROR: Transitioning bogus token", file=sys.stderr)\n'
                    "        self.assertEqual(1, 2)\n"
                    "    @unittest.skip('later')\n"
                    "    def test_skipped_case(self):\n"
                    "        pass\n"
                )

            py_res = auto_gate.run_python_tests(["tools/test_sample_logs.py"], repo_root=tmp)
            self.assertFalse(py_res["passed"])
            self.assertEqual(py_res["ran"], 3)
            self.assertEqual(py_res["passed_count"], 1)
            self.assertEqual(py_res["failures"], 1)
            self.assertEqual(py_res["skipped"], 1)
            self.assertEqual(py_res["failing_tests"], ["tools/test_sample_logs.py::SampleLogTest.test_real_failure"])
            for bogus in ("Cannot", "Role", "Transitioning"):
                self.assertNotIn(bogus, py_res["failing_tests"])

            by_name = {tc["name"]: tc for tc in py_res["testcases"]}
            self.assertEqual(by_name["test_pass_with_error_logs"]["status"], "PASS")
            self.assertEqual(by_name["test_pass_with_error_logs"]["classname"], "test_sample_logs.SampleLogTest")
            self.assertEqual(by_name["test_real_failure"]["status"], "FAIL")
            self.assertIn("1 != 2", by_name["test_real_failure"]["message"])
            self.assertEqual(by_name["test_skipped_case"]["status"], "SKIP")
            self.assertGreaterEqual(by_name["test_pass_with_error_logs"]["duration_s"], 0.0)

            # Passing suite emits python_junit_summary.json & SHA-256 hash in manifest.json
            with open(test_py, "w", encoding="utf-8") as f:
                f.write(
                    "import sys, unittest\n"
                    "class SampleLogTest(unittest.TestCase):\n"
                    "    def test_pass_with_error_logs(self):\n"
                    '        print("ERROR: benign log", file=sys.stderr)\n'
                    "        self.assertTrue(True)\n"
                )
            with patch("auto_gate.get_head_sha", return_value="1234567890abcdef"):
                gate_res = auto_gate.run_automated_gates(
                    ticket_key="ATT-10106",
                    tier="tier-b",
                    repo_root=tmp,
                    changed_files=["tools/test_sample_logs.py"],
                    run_detekt=False,
                    write_bundle=True,
                )
            # Deliverable lint fails because ATT-10106.md is not in tmp; create minimal deliverable & re-run
            tdir = os.path.join(tmp, "docs", "engineering", "tickets")
            os.makedirs(tdir, exist_ok=True)
            with open(os.path.join(tdir, "ATT-10106.md"), "w", encoding="utf-8") as df:
                df.write("# ATT-10106\nClean\n")
            with patch("auto_gate.get_head_sha", return_value="1234567890abcdef"):
                gate_res = auto_gate.run_automated_gates(
                    ticket_key="ATT-10106",
                    tier="tier-b",
                    repo_root=tmp,
                    changed_files=["tools/test_sample_logs.py"],
                    run_detekt=False,
                    write_bundle=True,
                )
            self.assertEqual(gate_res["verdict"], "PASS", gate_res)
            self.assertNotIn("testcases", gate_res["python_test_summary"])
            b_ok, bundle_rel, b_msgs = auto_gate.build_evidence_bundle(gate_res, repo_root=tmp)
            self.assertTrue(b_ok, b_msgs)

            bundle_dir = os.path.join(tmp, bundle_rel)
            py_json_path = os.path.join(bundle_dir, "python_junit_summary.json")
            manifest_path = os.path.join(bundle_dir, "manifest.json")
            self.assertTrue(os.path.isfile(py_json_path))
            with open(py_json_path, "rb") as pf:
                py_sha = hashlib.sha256(pf.read()).hexdigest()
            with open(manifest_path, "r", encoding="utf-8") as mf:
                manifest = json.load(mf)
            self.assertEqual(manifest["files"].get("python_junit_summary.json"), py_sha)

            v_ok, v_msgs = vrg.verify_ticket_evidence_bundle("ATT-10106", repo_root=tmp, require_provenance=True)
            self.assertTrue(v_ok, v_msgs)

    @tst("TST-PRO-135.7")
    def test_connected_android_test_junit_xml_ingestion_hashing_and_jvm_only_isolation(self):
        """ATT-10130 / C49-11: Ingests & SHA-256 hashes connectedDebugAndroidTest XMLs while leaving JVM-only bundles unchanged."""
        import hashlib
        import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            tdir = os.path.join(tmp, "docs", "engineering", "tickets")
            os.makedirs(tdir, exist_ok=True)
            with open(os.path.join(tdir, "ATT-10130.md"), "w", encoding="utf-8") as df:
                df.write("# ATT-10130\nClean\n")

            # 1. Normal JVM-only run with no connected XMLs: android_test_junit_summary.json NOT emitted
            with patch("auto_gate.get_head_sha", return_value="abcdef1234567890"):
                jvm_res = auto_gate.run_automated_gates(
                    ticket_key="ATT-10130",
                    tier="tier-b",
                    repo_root=tmp,
                    changed_files=["docs/engineering/tickets/ATT-10130.md"],
                    run_tests=False,
                    run_detekt=False,
                    write_bundle=True,
                )
            self.assertEqual(jvm_res["verdict"], "PASS", jvm_res)
            self.assertIsNone(jvm_res.get("connected_android_test_summary"))
            b_ok_jvm, b_rel_jvm, _ = auto_gate.build_evidence_bundle(jvm_res, repo_root=tmp)
            self.assertTrue(b_ok_jvm)
            self.assertFalse(os.path.exists(os.path.join(tmp, b_rel_jvm, "android_test_junit_summary.json")))

            # 2. Automatic discovery under app/build/outputs/androidTest-results/connected/**.xml
            conn_dir = os.path.join(
                tmp, "app", "build", "outputs", "androidTest-results", "connected", "debug", "Pixel_8_Android_15(AVD) - 15"
            )
            os.makedirs(conn_dir, exist_ok=True)
            xml_path = os.path.join(conn_dir, "TEST-MultiLocaleUiSweepAndroidTest.xml")
            xml_body = (
                '<testsuite name="com.atrainingtracker.trainingtracker.MultiLocaleUiSweepAndroidTest" '
                'tests="2" failures="0" errors="0" skipped="0" time="12.5">'
                '<testcase classname="com.atrainingtracker.trainingtracker.MultiLocaleUiSweepAndroidTest" name="sweep1" time="6.0"/>'
                '<testcase classname="com.atrainingtracker.trainingtracker.MultiLocaleUiSweepAndroidTest" name="sweep2" time="6.5"/>'
                "</testsuite>"
            )
            with open(xml_path, "w", encoding="utf-8") as xf:
                xf.write(xml_body)
            expected_xml_sha = hashlib.sha256(xml_body.encode("utf-8")).hexdigest()

            with patch("auto_gate.get_head_sha", return_value="abcdef1234567890"):
                conn_gate_res = auto_gate.run_automated_gates(
                    ticket_key="ATT-10130",
                    tier="tier-b",
                    repo_root=tmp,
                    changed_files=["docs/engineering/emulator_sweeps/2026-12-06_sweep.md"],
                    run_tests=False,
                    run_detekt=False,
                    write_bundle=True,
                )
            self.assertEqual(conn_gate_res["verdict"], "PASS", conn_gate_res)
            self.assertEqual(conn_gate_res["connected_android_test_summary"]["ran"], 2)
            b_ok, bundle_rel, b_msgs = auto_gate.build_evidence_bundle(conn_gate_res, repo_root=tmp)
            self.assertTrue(b_ok, b_msgs)

            bundle_dir = os.path.join(tmp, bundle_rel)
            conn_json_path = os.path.join(bundle_dir, "android_test_junit_summary.json")
            junit_json_path = os.path.join(bundle_dir, "junit_summary.json")
            self.assertTrue(os.path.isfile(conn_json_path))
            with open(conn_json_path, "r", encoding="utf-8") as cf:
                conn_json = json.load(cf)
            self.assertEqual(conn_json["totals"]["tests"], 2)
            self.assertEqual(conn_json["suites"][0]["source_xml_sha256"], expected_xml_sha)
            with open(junit_json_path, "r", encoding="utf-8") as jf:
                unified_json = json.load(jf)
            self.assertEqual(unified_json["totals"]["tests"], 2)
            self.assertEqual(unified_json["suites"][0]["source_xml_sha256"], expected_xml_sha)
            self.assertEqual(unified_json["suites"][0]["suite_kind"], "connectedDebugAndroidTest")

            v_ok, v_msgs = vrg.verify_ticket_evidence_bundle("ATT-10130", repo_root=tmp, require_provenance=True)
            self.assertTrue(v_ok, v_msgs)

            # 3. Failing connected test XML or missing explicit --android-test-results-dir must fail closed
            with open(xml_path, "w", encoding="utf-8") as xf:
                xf.write(
                    '<testsuite name="com.example.FailConnected" tests="1" failures="1" errors="0" time="1.0">'
                    '<testcase classname="com.example.FailConnected" name="broken"><failure message="ANR"/></testcase>'
                    "</testsuite>"
                )
            fail_res = auto_gate.run_automated_gates(
                ticket_key="ATT-10130",
                tier="tier-b",
                repo_root=tmp,
                changed_files=["docs/engineering/tickets/ATT-10130.md"],
                run_tests=False,
                run_detekt=False,
                android_test_results_dir=conn_dir,
            )
            self.assertEqual(fail_res["verdict"], "FAIL")
            self.assertIn("com.example.FailConnected.broken", fail_res["failing_tests"])

            missing_res = auto_gate.run_automated_gates(
                ticket_key="ATT-10130",
                tier="tier-b",
                repo_root=tmp,
                changed_files=["docs/engineering/tickets/ATT-10130.md"],
                run_tests=False,
                run_detekt=False,
                android_test_results_dir=os.path.join(tmp, "nonexistent_dir"),
            )
            self.assertEqual(missing_res["verdict"], "FAIL")

    @tst("TST-PRO-135.7")
    def test_connected_android_test_discovery_ignores_pre_head_stale_xmls(self):
        """ATT-10130 Bounce 1: Pre-HEAD connected XMLs left in build output never bleed into unrelated JVM-only ticket bundles."""
        import subprocess
        import time

        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(["git", "-C", tmp, "init", "-q"], check=True)
            subprocess.run(["git", "-C", tmp, "config", "user.email", "test@example.com"], check=True)
            subprocess.run(["git", "-C", tmp, "config", "user.name", "Test"], check=True)

            tdir = os.path.join(tmp, "docs", "engineering", "tickets")
            os.makedirs(tdir, exist_ok=True)
            ticket_doc = os.path.join(tdir, "ATT-10999.md")
            with open(ticket_doc, "w", encoding="utf-8") as df:
                df.write("# ATT-10999\nClean\n")
            subprocess.run(["git", "-C", tmp, "add", "."], check=True)
            subprocess.run(["git", "-C", tmp, "commit", "-q", "-m", "init"], check=True)
            subprocess.run(["git", "-C", tmp, "branch", "-M", "develop"], check=True)

            # Second commit moves HEAD timestamp ahead of base branch
            time.sleep(1.1)
            with open(ticket_doc, "a", encoding="utf-8") as df:
                df.write("Second commit\n")
            subprocess.run(["git", "-C", tmp, "add", "."], check=True)
            subprocess.run(["git", "-C", tmp, "commit", "-q", "-m", "ticket commit"], check=True)
            head_ts = auto_gate._get_head_commit_timestamp(repo_root=tmp)
            self.assertIsNotNone(head_ts)

            conn_dir = os.path.join(
                tmp, "app", "build", "outputs", "androidTest-results", "connected", "debug", "Pixel_8_Android_15(AVD) - 15"
            )
            os.makedirs(conn_dir, exist_ok=True)
            stale_xml = os.path.join(conn_dir, "TEST-PriorTicketSweep.xml")
            with open(stale_xml, "w", encoding="utf-8") as xf:
                xf.write(
                    '<testsuite name="com.example.PriorTicketSweep" tests="1" failures="1" errors="0" time="1.0">'
                    '<testcase classname="com.example.PriorTicketSweep" name="stale"><failure message="OLD"/></testcase>'
                    "</testsuite>"
                )
            # Timestamp older than HEAD (e.g., created during an earlier ticket in the same Schicht)
            os.utime(stale_xml, (head_ts - 120, head_ts - 120))

            res = auto_gate.run_automated_gates(
                ticket_key="ATT-10999",
                tier="tier-b",
                base_ref="develop",
                repo_root=tmp,
                changed_files=["docs/engineering/tickets/ATT-10999.md"],
                run_tests=False,
                run_detekt=False,
                write_bundle=True,
            )
            self.assertEqual(res["verdict"], "PASS", res)
            self.assertIsNone(res.get("connected_android_test_summary"))
            b_ok, b_rel, _ = auto_gate.build_evidence_bundle(res, repo_root=tmp)
            self.assertTrue(b_ok)
            self.assertFalse(os.path.exists(os.path.join(tmp, b_rel, "android_test_junit_summary.json")))

            # Fresh XML written at/after HEAD commit IS discovered; explicit dir always reads it
            os.utime(stale_xml, (head_ts + 5, head_ts + 5))
            disc_fresh = auto_gate.discover_connected_android_test_xmls(repo_root=tmp, base_ref="develop")
            self.assertEqual(disc_fresh["xml_files"], [stale_xml])

    def test_optimize_screenshot_png_downscales_caps_and_falls_back_cleanly(self):
        """ATT-10129 AC 1: Downscales >720px PNGs, caps <=250KB, warns if uncompressible, and falls back when Pillow is absent."""
        import builtins
        import random
        from PIL import Image
        import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            # 1. Create a large >720px (1080x1920) UI-like PNG > 250 KB with gradients & text-like blocks
            big_png = os.path.join(tmp, "ui_screen.png")
            img = Image.new("RGBA", (1080, 1920), (245, 247, 250, 255))
            px = img.load()
            for y in range(1920):
                for x in range(1080):
                    # Rich bands + fine grid pattern so raw uncompressed RGBA PNG > 250 KB
                    px[x, y] = (
                        (x * 3 + y) % 256,
                        (y * 5 + (x // 4)) % 256,
                        ((x ^ y) * 2) % 256,
                        255,
                    )
            img.save(big_png, format="PNG", compress_level=0)
            self.assertGreater(os.path.getsize(big_png), auto_gate.SCREENSHOT_MAX_BYTES)

            result = {
                "ticket_key": "ATT-10129",
                "risk_tier": "tier-c",
                "commit_sha": "deadbeef1234",
                "run_started_utc": "2026-12-06T12:00:00+00:00",
                "ui_touching": True,
                "verdict": "PASS",
                "android_xml_files": [],
                "android_test_summary": {"passed": True, "ran": 0},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [],
            }
            ok, bundle_rel, msgs = auto_gate.build_evidence_bundle(
                result, repo_root=tmp, screenshots=[big_png]
            )
            self.assertTrue(ok, msgs)
            out_png = os.path.join(tmp, bundle_rel, "screenshots", "ui_screen.png")
            self.assertTrue(os.path.isfile(out_png))
            self.assertLessEqual(os.path.getsize(out_png), auto_gate.SCREENSHOT_MAX_BYTES)
            with Image.open(out_png) as out_im:
                self.assertLessEqual(out_im.width, auto_gate.SCREENSHOT_MAX_WIDTH_PX)

            v_ok, v_msgs = vrg.verify_ticket_evidence_bundle("ATT-10129", repo_root=tmp, require_provenance=True)
            self.assertTrue(v_ok, v_msgs)

            # 2. Uncompressible random noise against tight cap emits warning without failing
            noise_src = os.path.join(tmp, "noise.png")
            noise_dst = os.path.join(tmp, "noise_out.png")
            rng = random.Random(42)
            noise_img = Image.new("RGB", (800, 800))
            noise_img.putdata([(rng.randrange(256), rng.randrange(256), rng.randrange(256)) for _ in range(800 * 800)])
            noise_img.save(noise_src, format="PNG")
            opt_warn = auto_gate.optimize_screenshot_png(noise_src, noise_dst, max_width=720, max_bytes=1024)
            self.assertTrue(os.path.isfile(noise_dst))
            self.assertTrue(any("WARNING:" in w and "cap" in w for w in opt_warn["warnings"]), opt_warn)

            # 3. Graceful copy fallback when Pillow is unavailable
            orig_import = builtins.__import__

            def fake_import(name, *args, **kwargs):
                if name == "PIL" or name.startswith("PIL."):
                    raise ImportError("Simulated missing Pillow")
                return orig_import(name, *args, **kwargs)

            fb_dst = os.path.join(tmp, "fallback.png")
            with patch("builtins.__import__", side_effect=fake_import):
                fb_res = auto_gate.optimize_screenshot_png(big_png, fb_dst)
            self.assertTrue(fb_res["fallback"])
            self.assertEqual(os.path.getsize(fb_dst), os.path.getsize(big_png))
            self.assertTrue(any("Pillow unavailable" in w for w in fb_res["warnings"]), fb_res)

    def test_compact_junit_summary_omits_zero_boilerplate_and_sets_overall_status(self):
        """ATT-10129 AC 2: Compact junit_summary.json omits zero failure/error/skipped keys and sets explicit overall_status on zero-test bundles."""
        import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            # 1. Zero-test doc/audit bundle gets explicit non-null overall_status ('SKIPPED' in junit_summary, 'PASS' in evidence_summary)
            doc_res = {
                "ticket_key": "ATT-10129",
                "risk_tier": "tier-c",
                "commit_sha": "abcdef123456",
                "run_started_utc": "2026-12-06T12:10:00+00:00",
                "ui_touching": False,
                "run_tests": False,
                "verdict": "PASS",
                "android_xml_files": [],
                "android_test_summary": {"passed": True, "ran": 0},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [],
            }
            ok_doc, rel_doc, msgs_doc = auto_gate.build_evidence_bundle(doc_res, repo_root=tmp)
            self.assertTrue(ok_doc, msgs_doc)
            js_doc_path = os.path.join(tmp, rel_doc, "junit_summary.json")
            with open(js_doc_path, "r", encoding="utf-8") as jf:
                raw_doc = jf.read()
            self.assertNotIn("\n", raw_doc)
            js_doc = json.loads(raw_doc)
            self.assertEqual(js_doc["overall_status"], "SKIPPED")
            with open(os.path.join(tmp, rel_doc, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es_doc = json.load(sf)
            self.assertEqual(es_doc["overall_status"], "PASS")
            v_ok_doc, v_msgs_doc = vrg.verify_ticket_evidence_bundle("ATT-10129", repo_root=tmp, require_provenance=True)
            self.assertTrue(v_ok_doc, v_msgs_doc)

            # 2. Multi-suite passing + failing XML emits single-line compact JSON, omits 0 boilerplate, preserves non-zero counts
            pass_xml = os.path.join(tmp, "TEST-com.example.PassTest.xml")
            fail_xml = os.path.join(tmp, "TEST-com.example.FailTest.xml")
            with open(pass_xml, "w", encoding="utf-8") as xf:
                xf.write(
                    '<testsuite name="com.example.PassTest" tests="2" failures="0" errors="0" skipped="0" time="0.12">'
                    '<testcase classname="com.example.PassTest" name="t1"/>'
                    '<testcase classname="com.example.PassTest" name="t2"/>'
                    "</testsuite>"
                )
            with open(fail_xml, "w", encoding="utf-8") as xf:
                xf.write(
                    '<testsuite name="com.example.FailTest" tests="2" failures="1" errors="0" skipped="1" time="0.34">'
                    '<testcase classname="com.example.FailTest" name="bad"><failure message="boom"/></testcase>'
                    '<testcase classname="com.example.FailTest" name="skip"><skipped/></testcase>'
                    "</testsuite>"
                )
            fail_res = {
                "ticket_key": "ATT-10131",
                "risk_tier": "tier-b",
                "commit_sha": "abcdef123456",
                "run_started_utc": "2026-12-06T12:15:00+00:00",
                "ui_touching": False,
                "verdict": "FAIL",
                "android_xml_files": [pass_xml, fail_xml],
                "android_test_summary": {"passed": False, "ran": 4},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [],
            }
            ok_fail, rel_fail, msgs_fail = auto_gate.build_evidence_bundle(fail_res, repo_root=tmp)
            self.assertTrue(ok_fail, msgs_fail)
            js_fail_path = os.path.join(tmp, rel_fail, "junit_summary.json")
            with open(js_fail_path, "r", encoding="utf-8") as jf:
                raw_fail = jf.read()
            self.assertNotIn("\n", raw_fail)
            js_fail = json.loads(raw_fail)
            self.assertEqual(js_fail["overall_status"], "FAIL")
            by_name = {s["name"]: s for s in js_fail["suites"]}
            self.assertNotIn("failures", by_name["com.example.PassTest"])
            self.assertNotIn("errors", by_name["com.example.PassTest"])
            self.assertNotIn("skipped", by_name["com.example.PassTest"])
            self.assertEqual(by_name["com.example.FailTest"]["failures"], 1)
            self.assertEqual(by_name["com.example.FailTest"]["skipped"], 1)
            self.assertNotIn("errors", by_name["com.example.FailTest"])
            v_ok_fail, v_msgs_fail = vrg.verify_ticket_evidence_bundle("ATT-10131", repo_root=tmp, require_provenance=True)
            self.assertTrue(v_ok_fail, v_msgs_fail)

    def test_migrate_legacy_xml_bundles_removes_raw_xmls_and_keeps_hashes_valid(self):
        """ATT-10129 AC 3: Legacy pre-ATT-9896 raw XMLs are summarized into legacy_junit_summary.json with zero broken manifest hashes."""
        import hashlib
        import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            bdir = os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-9001")
            jdir = os.path.join(bdir, "junit")
            os.makedirs(jdir, exist_ok=True)
            xml_rel = "junit/TEST-com.example.LegacyOneTest.xml"
            xml_bytes = (
                '<testsuite name="com.example.LegacyOneTest" tests="3" failures="0" errors="0" time="0.25">'
                '<testcase classname="com.example.LegacyOneTest" name="a"/>'
                '<testcase classname="com.example.LegacyOneTest" name="b"/>'
                '<testcase classname="com.example.LegacyOneTest" name="c"/>'
                "</testsuite>"
            ).encode("utf-8")
            with open(os.path.join(bdir, xml_rel), "wb") as xf:
                xf.write(xml_bytes)
            xml_sha = hashlib.sha256(xml_bytes).hexdigest()

            es = {
                "schema_version": "1.0.0",
                "ticket_key": "ATT-9001",
                "risk_tier": "tier-b",
                "commit_sha": "deadbeef1234",
                "run_started_utc": "2026-11-24T10:00:00+00:00",
                "verdict": "PASS",
                "ui_touching": False,
                "junit_xml_files": [xml_rel],
                "screenshots": [],
                "android_test_summary": {"passed": True, "ran": 3},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [],
            }
            es_bytes = json.dumps(es, indent=2, sort_keys=True).encode("utf-8")
            with open(os.path.join(bdir, "evidence_summary.json"), "wb") as sf:
                sf.write(es_bytes)
            man = {
                "schema_version": "1.0.0",
                "ticket_key": "ATT-9001",
                "commit_sha": "deadbeef1234",
                "run_started_utc": "2026-11-24T10:00:00+00:00",
                "files": {
                    "evidence_summary.json": hashlib.sha256(es_bytes).hexdigest(),
                    xml_rel: xml_sha,
                },
            }
            with open(os.path.join(bdir, "manifest.json"), "w", encoding="utf-8") as mf:
                json.dump(man, mf, indent=2, sort_keys=True)

            mig = auto_gate.migrate_legacy_xml_bundles(repo_root=tmp)
            self.assertEqual(mig["migrated_tickets"], 1)
            self.assertEqual(mig["removed_xmls"], 1)
            self.assertEqual(mig["errors"], [])
            self.assertFalse(os.path.exists(jdir))
            ljs_path = os.path.join(bdir, "legacy_junit_summary.json")
            self.assertTrue(os.path.isfile(ljs_path))
            with open(ljs_path, "r", encoding="utf-8") as lf:
                ljs = json.load(lf)
            self.assertEqual(ljs["overall_status"], "PASS")
            self.assertEqual(ljs["totals"]["tests"], 3)
            self.assertEqual(ljs["suites"][0]["source_xml_sha256"], xml_sha)
            with open(os.path.join(bdir, "manifest.json"), "r", encoding="utf-8") as mf:
                man_after = json.load(mf)
            self.assertNotIn(xml_rel, man_after["files"])
            self.assertIn("legacy_junit_summary.json", man_after["files"])

            v_ok, v_msgs = vrg.verify_ticket_evidence_bundle("ATT-9001", repo_root=tmp, require_provenance=False)
            self.assertTrue(v_ok, v_msgs)

    @tst("TST-PRO-149.1")
    def test_advance_jira_skip_tests_blocked_without_write_bundle(self):
        """ATT-10125 (C49-05): --skip-tests --advance-jira without --write-bundle is blocked on prod/test edits."""
        for changed_path in (
            "app/src/main/java/com/example/Foo.kt",
            "app/src/test/java/com/example/FooTest.kt",
            "tools/auto_gate.py",
        ):
            with tempfile.TemporaryDirectory() as tmp:
                res = auto_gate.run_automated_gates(
                    ticket_key="ATT-10125",
                    tier="tier-b",
                    repo_root=tmp,
                    changed_files=[changed_path],
                    run_tests=False,
                    reuse_junit_xmls=False,
                    run_detekt=False,
                    write_bundle=False,
                    advance_jira=True,
                )
                self.assertEqual(res["verdict"], "FAIL", f"Expected FAIL for {changed_path}")
                self.assertTrue(res["skip_tests_blocked"])
                self.assertTrue(any("BLOCKED: --advance-jira --skip-tests" in m for m in res["failing_tests"]))

        # CLI integration: --skip-tests --advance-jira (without --write-bundle) exits 1 and never advances Jira
        with tempfile.TemporaryDirectory() as tmp:
            with patch("auto_gate.REPO_ROOT", tmp), \
                 patch("auto_gate.discover_changed_files", return_value=["tools/auto_gate.py"]), \
                 patch("auto_gate.get_head_sha", return_value="deadbeef1234"), \
                 patch("auto_gate.advance_jira_after_auto_gate") as mock_adv:
                rc = auto_gate.main([
                    "--ticket", "ATT-10125", "--tier", "tier-c",
                    "--skip-tests", "--skip-detekt", "--advance-jira",
                ])
            self.assertEqual(rc, 1)
            mock_adv.assert_not_called()

        # --skip-tests --advance-jira --reuse-junit-xmls cannot bypass Python tests or 0 reused Android XMLs
        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "tools"), exist_ok=True)
            with open(os.path.join(tmp, "tools", "auto_gate.py"), "w", encoding="utf-8") as f:
                f.write("# stub\n")
            res_py = auto_gate.run_automated_gates(
                ticket_key="ATT-10125",
                tier="tier-b",
                repo_root=tmp,
                changed_files=["tools/auto_gate.py"],
                run_tests=False,
                reuse_junit_xmls=True,
                run_detekt=False,
                write_bundle=False,
                advance_jira=True,
            )
            self.assertEqual(res_py["verdict"], "FAIL")
            self.assertTrue(res_py["skip_tests_blocked"])
            self.assertTrue(any("cannot bypass Python tests" in m for m in res_py["failing_tests"]))

        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "app", "src", "main", "java", "com", "example"), exist_ok=True)
            with open(os.path.join(tmp, "app", "src", "main", "java", "com", "example", "Foo.kt"), "w", encoding="utf-8") as f:
                f.write("class Foo\n")
            res_zero = auto_gate.run_automated_gates(
                ticket_key="ATT-10125",
                tier="tier-c",
                repo_root=tmp,
                changed_files=["app/src/main/java/com/example/Foo.kt"],
                run_tests=False,
                reuse_junit_xmls=True,
                run_detekt=False,
                write_bundle=False,
                advance_jira=True,
            )
            self.assertEqual(res_zero["verdict"], "FAIL")
            self.assertTrue(res_zero["skip_tests_blocked"])
            self.assertTrue(any("reused 0 Android JUnit XMLs" in m for m in res_zero["failing_tests"]))

        # Docs-only change with --skip-tests --advance-jira remains allowed
        with tempfile.TemporaryDirectory() as tmp:
            res_docs = auto_gate.run_automated_gates(
                ticket_key="ATT-10125",
                tier="tier-c",
                repo_root=tmp,
                changed_files=["docs/management/risk_register.md"],
                run_tests=False,
                reuse_junit_xmls=False,
                run_detekt=False,
                write_bundle=False,
                advance_jira=True,
            )
            self.assertEqual(res_docs["verdict"], "PASS")
            self.assertFalse(res_docs["skip_tests_blocked"])

    @tst("TST-PRO-149.2")
    def test_jira_tier_crosscheck_rejects_downgrade_and_allows_match_or_escalation(self):
        """ATT-10125 (C49-05): Cross-check --tier against Jira customfield_10206 / labels on --advance-jira."""
        def _fake_issue(cf_val=None, labels=None):
            return {"fields": {"customfield_10206": cf_val, "labels": labels or []}}

        # 1. Tier A in customfield_10206 rejects CLI --tier tier-c and default --tier tier-b via main()
        for cli_tier in ("tier-c", "tier-b"):
            with tempfile.TemporaryDirectory() as tmp:
                with open(os.path.join(tmp, ".env.jira"), "w", encoding="utf-8") as ef:
                    ef.write("JIRA_URL=https://example.atlassian.net\n")
                with patch("auto_gate.REPO_ROOT", tmp), \
                     patch("auto_gate.discover_changed_files", return_value=["docs/notes.md"]), \
                     patch("auto_gate.get_head_sha", return_value="deadbeef1234"), \
                     patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                     patch("jira_util.jira_request", return_value=_fake_issue({"value": "Tier A (High Risk)"})), \
                     patch("auto_gate.advance_jira_after_auto_gate") as mock_adv:
                    rc = auto_gate.main([
                        "--ticket", "ATT-10125", "--tier", cli_tier,
                        "--skip-tests", "--skip-detekt", "--advance-jira",
                    ])
                self.assertEqual(rc, 1, f"Expected downgrade rejection for {cli_tier} vs tier-a")
                mock_adv.assert_not_called()

        # 2. Tier B in labels (customfield_10206=None) rejects CLI --tier tier-c
        with tempfile.TemporaryDirectory() as tmp:
            with open(os.path.join(tmp, ".env.jira"), "w", encoding="utf-8") as ef:
                ef.write("JIRA_URL=https://example.atlassian.net\n")
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.jira_request", return_value=_fake_issue(None, ["tier-b"])):
                res_lbl = auto_gate.run_automated_gates(
                    ticket_key="ATT-10125",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["docs/notes.md"],
                    run_tests=False,
                    run_detekt=False,
                    advance_jira=True,
                )
            self.assertEqual(res_lbl["verdict"], "FAIL")
            self.assertTrue(res_lbl["tier_mismatch_blocked"])
            self.assertEqual(res_lbl["jira_risk_tier"], "tier-b")
            self.assertFalse(auto_gate.advance_jira_after_auto_gate(res_lbl))

        # 3. Exact match (tier-b == tier-b) passes and calls advance_jira_after_auto_gate
        with tempfile.TemporaryDirectory() as tmp:
            with open(os.path.join(tmp, ".env.jira"), "w", encoding="utf-8") as ef:
                ef.write("JIRA_URL=https://example.atlassian.net\n")
            tdir = os.path.join(tmp, "docs", "engineering", "tickets")
            os.makedirs(tdir, exist_ok=True)
            with open(os.path.join(tdir, "ATT-10125.md"), "w", encoding="utf-8") as df:
                df.write("# ATT-10125\nClean\n")
            with patch("auto_gate.REPO_ROOT", tmp), \
                 patch("auto_gate.discover_changed_files", return_value=["docs/engineering/tickets/ATT-10125.md"]), \
                 patch("auto_gate.get_head_sha", return_value="deadbeef1234"), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.jira_request", return_value=_fake_issue({"value": "Tier B (Standard)"})), \
                 patch("auto_gate.advance_jira_after_auto_gate") as mock_adv:
                rc_ok = auto_gate.main([
                    "--ticket", "ATT-10125", "--tier", "tier-b",
                    "--skip-tests", "--skip-detekt", "--advance-jira",
                ])
            self.assertEqual(rc_ok, 0)
            mock_adv.assert_called_once()

        # 4. Upward escalation (CLI tier-b >= Jira tier-c) is allowed
        with tempfile.TemporaryDirectory() as tmp:
            res_esc = auto_gate.run_automated_gates(
                ticket_key="ATT-10125",
                tier="tier-b",
                repo_root=tmp,
                changed_files=["docs/notes.md"],
                run_tests=False,
                run_detekt=False,
                advance_jira=True,
                jira_tier="tier-c",
            )
            # Only deliverable_lint fails because docs/engineering/tickets/ATT-10125.md is absent; tier check passes
            tier_chk = next(c for c in res_esc["checks"] if c["name"] == "jira_tier_crosscheck")
            self.assertTrue(tier_chk["passed"])
            self.assertIn("upward escalation allowed", tier_chk["details"])
            self.assertFalse(res_esc["tier_mismatch_blocked"])

        # 5. Jira lookup failure when .env.jira exists fails closed
        with tempfile.TemporaryDirectory() as tmp:
            with open(os.path.join(tmp, ".env.jira"), "w", encoding="utf-8") as ef:
                ef.write("JIRA_URL=https://example.atlassian.net\n")
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.jira_request", side_effect=RuntimeError("timeout")):
                res_err = auto_gate.run_automated_gates(
                    ticket_key="ATT-10125",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["docs/notes.md"],
                    run_tests=False,
                    run_detekt=False,
                    advance_jira=True,
                )
            self.assertEqual(res_err["verdict"], "FAIL")
            self.assertTrue(res_err["tier_mismatch_blocked"])

    @tst("TST-PRO-149.4")
    def test_lint_ingress_and_static_analysis_baseline_ratchet_in_auto_gate(self):
        """ATT-10125 (C49-09): Baseline ratchet in auto_gate, diff-scoped Android Lint parser/runner, and Lean Tier-2 wiring."""
        # 1. Static analysis baseline ratchet check inside run_automated_gates
        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "app"), exist_ok=True)
            with open(os.path.join(tmp, "app", "detekt-baseline.xml"), "w", encoding="utf-8") as df:
                df.write("<SmellBaseline><CurrentIssues><ID>R1</ID></CurrentIssues></SmellBaseline>\n")
            with open(os.path.join(tmp, "app", "lint-baseline.xml"), "w", encoding="utf-8") as lf:
                lf.write('<?xml version="1.0" encoding="utf-8"?>\n<issues format="6"><issue id="Recycle" message="leak"/></issues>\n')
            res_recycle = auto_gate.run_automated_gates(
                ticket_key="ATT-10125",
                tier="tier-c",
                repo_root=tmp,
                changed_files=["docs/notes.md"],
                run_tests=False,
                run_detekt=False,
            )
            self.assertEqual(res_recycle["verdict"], "FAIL")
            base_chk = next(c for c in res_recycle["checks"] if c["name"] == "static_analysis_baselines")
            self.assertFalse(base_chk["passed"])
            self.assertIn("Recycle", base_chk["details"])

        # 2. Fast-skip lint when 0 Android source/resource/config files modified
        with tempfile.TemporaryDirectory() as tmp:
            lint_skip = auto_gate.run_lint_check(["tools/auto_gate.py", "docs/notes.md"], repo_root=tmp)
            self.assertTrue(lint_skip["passed"])
            self.assertTrue(lint_skip["skipped"])

        # 3. parse_lint_xml + run_lint_check catch Error/Fatal issues and normalize app-relative paths
        with tempfile.TemporaryDirectory() as tmp:
            src_file = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "Foo.kt")
            rep_dir = os.path.join(tmp, "app", "build", "reports")
            os.makedirs(os.path.dirname(src_file), exist_ok=True)
            os.makedirs(rep_dir, exist_ok=True)
            with open(src_file, "w", encoding="utf-8") as sf:
                sf.write("class Foo\n")
            xml_path = os.path.join(rep_dir, "lint-results-debug.xml")

            def _fake_lint_fail(cmd, cwd, timeout=900):
                with open(xml_path, "w", encoding="utf-8") as xf:
                    xf.write(
                        '<?xml version="1.0" encoding="UTF-8"?>\n'
                        '<issues format="6">\n'
                        '  <issue id="NewApi" severity="Error" message="Call requires API level 33">\n'
                        '    <location file="src/main/java/com/example/Foo.kt" line="12"/>\n'
                        '  </issue>\n'
                        '  <issue id="ObsoleteSdkInt" severity="Warning" message="Old check">\n'
                        '    <location file="src/main/java/com/example/Other.kt" line="5"/>\n'
                        '  </issue>\n'
                        '</issues>\n'
                    )
                return 1, "", "Lint found errors"

            with patch("auto_gate._run_cmd", side_effect=_fake_lint_fail):
                lint_fail = auto_gate.run_lint_check(["app/src/main/java/com/example/Foo.kt"], repo_root=tmp)
            self.assertFalse(lint_fail["passed"])
            self.assertEqual(len(lint_fail["findings"]), 1)
            self.assertIn("app/src/main/java/com/example/Foo.kt:12 [NewApi/Error]", lint_fail["findings"][0])

        # 4. --lint CLI flag forwards run_lint=True
        fake_pass = {
            "schema_version": "2.0.0",
            "ticket_key": "ATT-10125",
            "risk_tier": "tier-c",
            "commit_sha": "deadbeef1234",
            "run_started_utc": "2026-12-06T17:00:00+00:00",
            "ui_touching": False,
            "checks": [],
            "verdict": "PASS",
            "failing_tests": [],
        }
        with patch("auto_gate.run_automated_gates", return_value=fake_pass) as mock_gates:
            rc = auto_gate.main(["--ticket", "ATT-10125", "--tier", "tier-c", "--lint"])
        self.assertEqual(rc, 0)
        self.assertTrue(mock_gates.call_args.kwargs.get("run_lint"))

        # 5. Lean Tier-2 Schichtwechsel docs wire :app:lintDebug & check_static_analysis_baselines.py
        for rel_doc in (
            os.path.join(".agents", "rules", "aspice_governance.md"),
            os.path.join(".agents", "skills", "sprint-planner", "SKILL.md"),
            os.path.join(".agents", "skills", "schicht-orchestrator", "SKILL.md"),
            os.path.join(".agents", "skills", "stage5-verification", "SKILL.md"),
        ):
            with open(os.path.join(REPO_ROOT, rel_doc), "r", encoding="utf-8") as fh:
                doc_text = fh.read()
            self.assertIn(":app:lintDebug", doc_text, f"Missing :app:lintDebug in {rel_doc}")
            self.assertIn("check_static_analysis_baselines.py", doc_text, f"Missing baseline ratchet in {rel_doc}")

    @tst("TST-PRO-151.1")
    def test_tst_pro_151_1_dependency_selection_same_pkg_top_level_transitive_infra_and_python(self):
        """ATT-9518 (C-04): select_dependent_tests covers same-pkg refs without imports, top-level Kotlin symbols, 1-hop transitive callers, shared-infra/system/build/strings/SensorType escalations, and transitive Python AST reverse-deps."""
        with tempfile.TemporaryDirectory() as tmp:
            pkg_a_main = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "alpha")
            pkg_b_main = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "beta")
            pkg_a_test = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "alpha")
            pkg_b_test = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "beta")
            build_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build")
            integ_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "integration")
            loc_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "localization")
            res_de = os.path.join(tmp, "app", "src", "main", "res", "values-de")
            sys_docs = os.path.join(tmp, "docs", "system")
            tools_dir = os.path.join(tmp, "tools")
            hm_dir = os.path.join(tools_dir, "hoechstmass", "tools")
            for d in (pkg_a_main, pkg_b_main, pkg_a_test, pkg_b_test, build_test, integ_test, loc_test, res_de, sys_docs, tools_dir, hm_dir):
                os.makedirs(d, exist_ok=True)

            # 1. Top-level Kotlin declaration + same-package caller without explicit import + 1-hop main -> main -> test
            with open(os.path.join(pkg_a_main, "SafetyHelpers.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.alpha\nfun computeSafeZone(v: Int) = v\n")
            with open(os.path.join(pkg_a_main, "SamePkgFacade.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.alpha\nclass SamePkgFacade { fun run() = computeSafeZone(1) }\n")
            with open(os.path.join(pkg_b_main, "ImportedConsumer.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.beta\nimport com.example.alpha.computeSafeZone\nclass ImportedConsumer { val x = computeSafeZone(2) }\n")

            with open(os.path.join(pkg_a_test, "SamePkgCallerTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.alpha\nclass SamePkgCallerTest { val y = computeSafeZone(3) }\n")
            with open(os.path.join(pkg_a_test, "FacadeBehaviorTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.alpha\nclass FacadeBehaviorTest { val f = SamePkgFacade() }\n")
            with open(os.path.join(pkg_b_test, "ImportedConsumerBehaviorTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.beta\nclass ImportedConsumerBehaviorTest { val c = ImportedConsumer() }\n")
            with open(os.path.join(pkg_b_test, "UnrelatedBetaTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.beta\nclass UnrelatedBetaTest\n")

            sel_kt = auto_gate.select_dependent_tests(
                ["app/src/main/java/com/example/alpha/SafetyHelpers.kt"],
                repo_root=tmp,
            )
            self.assertEqual(
                sel_kt["android_tests"],
                [
                    "com.example.alpha.FacadeBehaviorTest",
                    "com.example.alpha.SamePkgCallerTest",
                    "com.example.beta.ImportedConsumerBehaviorTest",
                ],
            )

            # 2. Shared-infrastructure, system doc, build config, strings, SensorType escalations
            with open(os.path.join(pkg_a_main, "BaseDatabaseManager.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.alpha\nopen class BaseDatabaseManager\n")
            with open(os.path.join(pkg_a_main, "SensorType.java"), "w", encoding="utf-8") as f:
                f.write("package com.example.alpha;\npublic enum SensorType { HR }\n")
            with open(os.path.join(integ_test, "PersistenceSqliteIntegrationTest.kt"), "w", encoding="utf-8") as f:
                f.write("class PersistenceSqliteIntegrationTest\n")
            for bname in (
                "ArchitectureConformanceContractTest.kt",
                "DetailedDesignParityContractTest.kt",
                "InterfaceSignatureDriftContractTest.kt",
                "ExceptionHandlingHygieneTest.kt",
                "SystemArchitectureDesignContractTest.kt",
                "ManifestAndBuildConfigContractTest.kt",
                "ReleaseCiAndLintConfigContractTest.kt",
            ):
                with open(os.path.join(build_test, bname), "w", encoding="utf-8") as f:
                    f.write("class ContractTest\n")
            with open(os.path.join(loc_test, "TranslationParityTest.kt"), "w", encoding="utf-8") as f:
                f.write("class TranslationParityTest\n")
            with open(os.path.join(sys_docs, "system_architecture.md"), "w", encoding="utf-8") as f:
                f.write("# Sys Arch\n")
            with open(os.path.join(res_de, "strings.xml"), "w", encoding="utf-8") as f:
                f.write("<resources/>\n")
            with open(os.path.join(tmp, "app", "build.gradle"), "w", encoding="utf-8") as f:
                f.write("// gradle\n")

            # 3. Transitive Python reverse-dependency graph with hoechstmass isolation
            with open(os.path.join(tools_dir, "leaf_mod.py"), "w", encoding="utf-8") as f:
                f.write("VAL = 1\n")
            with open(os.path.join(tools_dir, "mid_mod.py"), "w", encoding="utf-8") as f:
                f.write("import leaf_mod\n")
            with open(os.path.join(tools_dir, "test_consumer.py"), "w", encoding="utf-8") as f:
                f.write("from mid_mod import *\n")
            with open(os.path.join(tools_dir, "test_verify_requirement_governance.py"), "w", encoding="utf-8") as f:
                f.write("import unittest\n")
            with open(os.path.join(tools_dir, "test_doc_and_system_contracts.py"), "w", encoding="utf-8") as f:
                f.write("import unittest\n")
            with open(os.path.join(hm_dir, "leaf_mod.py"), "w", encoding="utf-8") as f:
                f.write("VAL = 2\n")
            with open(os.path.join(hm_dir, "test_hoechstmass_tools.py"), "w", encoding="utf-8") as f:
                f.write("from tools.hoechstmass.tools.leaf_mod import VAL\n")

            sel_esc = auto_gate.select_dependent_tests(
                [
                    "app/src/main/java/com/example/alpha/BaseDatabaseManager.kt",
                    "app/src/main/java/com/example/alpha/SensorType.java",
                    "docs/system/system_architecture.md",
                    "app/build.gradle",
                    "app/src/main/res/values-de/strings.xml",
                    "tools/leaf_mod.py",
                ],
                repo_root=tmp,
            )
            self.assertIn("com.atrainingtracker.trainingtracker.integration.PersistenceSqliteIntegrationTest", sel_esc["android_tests"])
            self.assertIn("com.atrainingtracker.trainingtracker.build.SystemArchitectureDesignContractTest", sel_esc["android_tests"])
            self.assertIn("com.atrainingtracker.trainingtracker.build.ManifestAndBuildConfigContractTest", sel_esc["android_tests"])
            self.assertIn("com.atrainingtracker.trainingtracker.localization.TranslationParityTest", sel_esc["android_tests"])
            self.assertIn("tools/test_consumer.py", sel_esc["python_tests"])
            self.assertIn("tools/test_verify_requirement_governance.py", sel_esc["python_tests"])
            self.assertIn("tools/test_doc_and_system_contracts.py", sel_esc["python_tests"])
            self.assertNotIn("tools/hoechstmass/tools/test_hoechstmass_tools.py", sel_esc["python_tests"])

    @tst("TST-PRO-151.3")
    def test_tst_pro_151_3_ac3_gate_defect_yield_metrics_parity(self):
        """ATT-9518 (C-04 AC 3): Verify gate defect yield metrics (Gate 3 revision rate, Stage 6 bounce rate, process-escape count) remain intact."""
        import sprint_metrics

        subtask_obj = {
            "key": "ATT-9902",
            "fields": {
                "issuetype": {"name": "Sub-task", "subtask": True},
                "summary": "[Impl-Plan] ATT-9901",
                "status": {"name": "Erledigt"},
                "comment": {"comments": [
                    {"author": {"displayName": "agent2"}, "body": "GATE_VERDICT: REVISION\nAdd lock check"},
                    {"author": {"displayName": "agent2"}, "body": "GATE_VERDICT: PASS\nApproved"},
                ]},
            },
        }
        issues = [
            {
                "key": "ATT-9901",
                "fields": {
                    "issuetype": {"name": "Feature", "subtask": False},
                    "status": {"name": "Final Review (Human)"},
                    "labels": ["tier-a"],
                    "comment": {"comments": [
                        {"body": "[FINAL REVIEW (AGENT) — BOUNCE 1/5]\nFix edge case"},
                        {"body": "[FINAL REVIEW (AGENT) — PASS]\nLooks good"},
                    ]},
                    "subtasks": [subtask_obj],
                },
            },
            subtask_obj,
        ]
        with tempfile.TemporaryDirectory() as tmp:
            m = sprint_metrics.parse_sprint_gate_metrics(issues, {"id": 516, "name": "2026-12-07_01_Früh"}, repo_root=tmp)
        self.assertEqual(m["quality_gates"]["gates"]["gate_3"]["revisions"], 1)
        self.assertEqual(m["quality_gates"]["gates"]["gate_6"]["revisions"], 1)
        self.assertEqual(m["quality_gates"]["gates"]["gate_6"]["bounces"], 1)

        with tempfile.TemporaryDirectory() as tmp:
            pm_path = os.path.join(tmp, "process_metrics.jsonl")
            with open(pm_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({
                    "sprint_name": "2026-12-06_03_Nacht",
                    "closed_at": "2026-12-07T06:00:00Z",
                    "throughput": {"completed_tickets": 2, "completed_story_points": 5.0},
                    "quality_gates": {
                        "gates": {
                            "gate_3": {"total_subtasks": 2, "revisions": 1},
                            "gate_6": {"total_subtasks": 2, "revisions": 1, "bounces": 1},
                        },
                        "swiss_cheese": {"theoretical_cumulative_escape_prob": 0.1},
                    },
                }) + "\n")
            git_sample = method_scorecard.parse_git_numstat_output("COMMIT:aaaa\n10\t0\ttools/a.py\n")
            with patch("method_scorecard.collect_jira_metrics", return_value={
                "process_escape_bugs_count": 1,
                "process_escape_bug_keys": ["ATT-9999"],
                "field_escape_bugs_count": 0,
                "field_escape_bug_keys": [],
                "po_review_bug_followup_parent_keys": [],
                "po_review_bug_followup_bug_keys": [],
                "tiers": {t: {"tickets": 0, "story_points": 0.0} for t in ("tier-a", "tier-b", "tier-c", "unclassified")},
                "tier_cohort_breakdown": None,
                "tier_status_breakdown": None,
                "independent_stage6_rate": None,
                "stage_6_provenance": None,
            }), patch("method_scorecard.collect_git_metrics", return_value=git_sample):
                card = method_scorecard.compute_scorecard("2026-KW49", repo_root=tmp, process_metrics_path=pm_path)
        self.assertEqual(card["gates_1_to_5"]["revision_rate_percent"], 50.0)
        self.assertEqual(card["stage_6_cold_review"]["ticket_bounce_rate_percent"], 50.0)
        self.assertEqual(card["escapes"]["process_escape_bugs_count"], 1)

    @tst("TST-PRO-151.1")
    def test_tst_pro_151_1_hub_transitive_cap_prioritization_and_direct_preservation(self):
        """ATT-10319 AC-1/AC-2: Cap 1-hop transitive suites at 80 (same-pkg -> subpkg -> lexical FQCN) while preserving direct suites 100%."""
        with tempfile.TemporaryDirectory() as tmp:
            hub_main = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "hub")
            sub_main = os.path.join(hub_main, "sub")
            other_main = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "other")
            hub_test = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "hub")
            sub_test = os.path.join(hub_test, "sub")
            other_test = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "other")
            for d in (hub_main, sub_main, other_main, hub_test, sub_test, other_test):
                os.makedirs(d, exist_ok=True)

            with open(os.path.join(hub_main, "RoutesHub.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.hub\nclass RoutesHub { fun load() = 1 }\n")

            # 2 direct tests (stem + direct reference)
            with open(os.path.join(hub_test, "RoutesHubTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.hub\nclass RoutesHubTest\n")
            with open(os.path.join(other_test, "DirectRoutesCallerTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.other\nimport com.example.hub.RoutesHub\nclass DirectRoutesCallerTest { val r = RoutesHub() }\n")

            # 3 same-package 1-hop callers + tests
            for idx in range(3):
                cname = f"SamePkgCaller{idx:02d}"
                with open(os.path.join(hub_main, f"{cname}.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.hub\nclass {cname} {{ val r = RoutesHub() }}\n")
                with open(os.path.join(hub_test, f"{cname}BehaviorTest.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.hub\nclass {cname}BehaviorTest {{ val c = {cname}() }}\n")

            # 3 subpackage 1-hop callers + tests
            for idx in range(3):
                cname = f"SubPkgCaller{idx:02d}"
                with open(os.path.join(sub_main, f"{cname}.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.hub.sub\nimport com.example.hub.RoutesHub\nclass {cname} {{ val r = RoutesHub() }}\n")
                with open(os.path.join(sub_test, f"{cname}BehaviorTest.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.hub.sub\nclass {cname}BehaviorTest {{ val c = {cname}() }}\n")

            # 95 cross-package 1-hop callers + tests (total transitive = 101, total suites = 103)
            for idx in range(95):
                cname = f"OtherCaller{idx:03d}"
                with open(os.path.join(other_main, f"{cname}.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.other\nimport com.example.hub.RoutesHub\nclass {cname} {{ val r = RoutesHub() }}\n")
                with open(os.path.join(other_test, f"{cname}BehaviorTest.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.other\nclass {cname}BehaviorTest {{ val c = {cname}() }}\n")

            changed = ["app/src/main/java/com/example/hub/RoutesHub.kt"]
            sel = auto_gate.select_dependent_tests(changed, repo_root=tmp)
            self.assertEqual(len(sel["android_tests"]), 80)
            self.assertTrue(sel["transitive_suites_capped"])
            self.assertEqual(sel["max_android_suites"], 80)
            self.assertEqual(sel["direct_android_tests_count"], 2)
            self.assertEqual(sel["transitive_only_candidates_count"], 101)
            self.assertEqual(sel["deferred_transitive_suites_count"], 23)
            self.assertIn("com.example.hub.RoutesHubTest", sel["android_tests"])
            self.assertIn("com.example.other.DirectRoutesCallerTest", sel["android_tests"])
            for idx in range(3):
                self.assertIn(f"com.example.hub.SamePkgCaller{idx:02d}BehaviorTest", sel["android_tests"])
                self.assertIn(f"com.example.hub.sub.SubPkgCaller{idx:02d}BehaviorTest", sel["android_tests"])
            # Remaining 72 slots must be lexical OtherCaller000..071
            self.assertIn("com.example.other.OtherCaller071BehaviorTest", sel["android_tests"])
            self.assertNotIn("com.example.other.OtherCaller072BehaviorTest", sel["android_tests"])

            # Custom --max-android-suites=10 keeps 2 direct + 3 same-pkg + 3 subpkg + 2 lexical cross-pkg
            sel_10 = auto_gate.select_dependent_tests(changed, repo_root=tmp, max_android_suites=10)
            self.assertEqual(len(sel_10["android_tests"]), 10)
            self.assertTrue(sel_10["transitive_suites_capped"])
            self.assertEqual(sel_10["deferred_transitive_suites_count"], 93)
            self.assertIn("com.example.other.OtherCaller001BehaviorTest", sel_10["android_tests"])
            self.assertNotIn("com.example.other.OtherCaller002BehaviorTest", sel_10["android_tests"])

            # Unbounded via 0 or None
            for unb in (0, None):
                sel_unb = auto_gate.select_dependent_tests(changed, repo_root=tmp, max_android_suites=unb)
                self.assertEqual(len(sel_unb["android_tests"]), 103)
                self.assertFalse(sel_unb["transitive_suites_capped"])
                self.assertEqual(sel_unb["deferred_transitive_suites_count"], 0)
                self.assertIsNone(sel_unb["max_android_suites"])

            with self.assertRaises(ValueError):
                auto_gate.select_dependent_tests(changed, repo_root=tmp, max_android_suites=-1)

    @tst("TST-PRO-151.1")
    def test_tst_pro_151_1_direct_and_escalated_suites_never_truncated_above_cap(self):
        """ATT-10319 / ATT-10334 AC-1: Tier 0 suites (> 80 stem/modified/mandatory contract tests) are never truncated, while Tier 1 same-pkg direct callers are bounded at <= max(80, len(tier0))."""
        with tempfile.TemporaryDirectory() as tmp:
            main_dir = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "core")
            test_dir = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "core")
            build_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build")
            integ_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "integration")
            loc_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "localization")
            res_de = os.path.join(tmp, "app", "src", "main", "res", "values-de")
            for d in (main_dir, test_dir, build_test, integ_test, loc_test, res_de):
                os.makedirs(d, exist_ok=True)

            with open(os.path.join(main_dir, "CoreEngine.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.core\nclass CoreEngine\n")
            # 85 Tier 1 same-package direct callers (not <Stem>*Test) -> capped at 80
            for idx in range(85):
                with open(os.path.join(test_dir, f"DirectCore{idx:03d}Test.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.core\nclass DirectCore{idx:03d}Test {{ val e = CoreEngine() }}\n")
            # 10 1-hop transitive callers + tests
            for idx in range(10):
                cname = f"TransCore{idx:02d}"
                with open(os.path.join(main_dir, f"{cname}.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.core\nclass {cname} {{ val e = CoreEngine() }}\n")
                with open(os.path.join(test_dir, f"{cname}BehaviorTest.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.core\nclass {cname}BehaviorTest {{ val c = {cname}() }}\n")

            sel = auto_gate.select_dependent_tests(
                ["app/src/main/java/com/example/core/CoreEngine.kt"],
                repo_root=tmp,
            )
            self.assertEqual(len(sel["android_tests"]), 80)
            self.assertTrue(sel["suites_capped"])
            self.assertEqual(sel["tier0_count"], 0)
            self.assertEqual(sel["tier1_count"], 80)
            self.assertEqual(sel["tier2_selected_count"], 0)
            self.assertEqual(sel["deferred_direct_hub_suite_count"], 5)
            self.assertEqual(sel["deferred_transitive_suite_count"], 10)
            self.assertEqual(sel["direct_android_tests_count"], 80)
            self.assertEqual(sel["transitive_only_candidates_count"], 10)
            self.assertTrue(sel["transitive_suites_capped"])
            self.assertEqual(sel["deferred_transitive_suites_count"], 10)
            self.assertIn("com.example.core.DirectCore079Test", sel["android_tests"])
            self.assertNotIn("com.example.core.DirectCore080Test", sel["android_tests"])
            self.assertNotIn("com.example.core.TransCore00BehaviorTest", sel["android_tests"])

            # 85 Tier 0 same-package stem tests (CoreEngine*Test.kt) are NEVER truncated even when > 80
            for idx in range(85):
                with open(os.path.join(test_dir, f"CoreEngine{idx:03d}Test.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.core\nclass CoreEngine{idx:03d}Test\n")
            sel_t0 = auto_gate.select_dependent_tests(
                ["app/src/main/java/com/example/core/CoreEngine.kt"],
                repo_root=tmp,
            )
            self.assertEqual(len(sel_t0["android_tests"]), 85)
            self.assertEqual(sel_t0["tier0_count"], 85)
            self.assertEqual(sel_t0["tier1_count"], 0)
            self.assertEqual(sel_t0["tier2_selected_count"], 0)
            self.assertEqual(sel_t0["deferred_direct_hub_suite_count"], 85)
            self.assertEqual(sel_t0["deferred_transitive_suite_count"], 10)
            self.assertTrue(sel_t0["suites_capped"])
            self.assertIn("com.example.core.CoreEngine084Test", sel_t0["android_tests"])

            # Mandatory escalations (SHARED_INFRA contract/integration, SensorType, strings.xml, build.gradle) are Tier 0 and never truncated even at cap=1
            with open(os.path.join(main_dir, "TrainingApplication.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.core\nclass TrainingApplication\n")
            with open(os.path.join(main_dir, "SensorType.java"), "w", encoding="utf-8") as f:
                f.write("package com.example.core;\npublic enum SensorType { HR }\n")
            with open(os.path.join(res_de, "strings.xml"), "w", encoding="utf-8") as f:
                f.write("<resources/>\n")
            with open(os.path.join(tmp, "app", "build.gradle"), "w", encoding="utf-8") as f:
                f.write("// gradle\n")
            for bname in (
                "ArchitectureConformanceContractTest.kt",
                "DetailedDesignParityContractTest.kt",
                "InterfaceSignatureDriftContractTest.kt",
                "ExceptionHandlingHygieneTest.kt",
                "ManifestAndBuildConfigContractTest.kt",
                "ReleaseCiAndLintConfigContractTest.kt",
            ):
                with open(os.path.join(build_test, bname), "w", encoding="utf-8") as f:
                    f.write("class ContractTest\n")
            with open(os.path.join(integ_test, "SampleIntegrationTest.kt"), "w", encoding="utf-8") as f:
                f.write("class SampleIntegrationTest\n")
            with open(os.path.join(loc_test, "TranslationParityTest.kt"), "w", encoding="utf-8") as f:
                f.write("class TranslationParityTest\n")

            sel_esc = auto_gate.select_dependent_tests(
                [
                    "app/src/main/java/com/example/core/TrainingApplication.kt",
                    "app/src/main/java/com/example/core/SensorType.java",
                    "app/src/main/res/values-de/strings.xml",
                    "app/build.gradle",
                ],
                repo_root=tmp,
                max_android_suites=1,
            )
            self.assertIn("com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest", sel_esc["android_tests"])
            self.assertIn("com.atrainingtracker.trainingtracker.build.ManifestAndBuildConfigContractTest", sel_esc["android_tests"])
            self.assertIn("com.atrainingtracker.trainingtracker.integration.SampleIntegrationTest", sel_esc["android_tests"])
            self.assertIn("com.atrainingtracker.trainingtracker.localization.TranslationParityTest", sel_esc["android_tests"])
            self.assertFalse(sel_esc["transitive_suites_capped"])

    @tst("TST-PRO-151.1")
    def test_tst_pro_151_1_evidence_bundle_and_gate_report_record_cap_metadata(self):
        """ATT-10319 AC-2: evidence_summary.json, gate report markdown, and CLI flags record transitive cap telemetry."""
        with tempfile.TemporaryDirectory() as tmp:
            hub_main = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "hub")
            hub_test = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "hub")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(hub_main, exist_ok=True)
            os.makedirs(hub_test, exist_ok=True)
            os.makedirs(xml_dir, exist_ok=True)

            with open(os.path.join(hub_main, "HubRepo.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.hub\nclass HubRepo\n")
            with open(os.path.join(hub_test, "HubRepoTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.hub\nclass HubRepoTest\n")
            for idx in range(7):
                cname = f"HubConsumer{idx:02d}"
                with open(os.path.join(hub_main, f"{cname}.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.hub\nclass {cname} {{ val r = HubRepo() }}\n")
                with open(os.path.join(hub_test, f"{cname}BehaviorTest.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.hub\nclass {cname}BehaviorTest {{ val c = {cname}() }}\n")

            def fake_gradle(cmd, cwd, timeout=900):
                batch_tests = [cmd[i + 1] for i, tok in enumerate(cmd) if tok == "--tests"]
                for tc in batch_tests:
                    with open(os.path.join(xml_dir, f"TEST-{tc}.xml"), "w", encoding="utf-8") as xf:
                        xf.write(
                            f'<testsuite name="{tc}" tests="1" failures="0" errors="0">'
                            f'<testcase classname="{tc}" name="ok"/></testsuite>'
                        )
                return 0, "", ""

            with patch("auto_gate._run_cmd", side_effect=fake_gradle), patch("auto_gate.get_head_sha", return_value="abc123def456"), patch("auto_gate.run_detekt_check", return_value={"passed": True, "skipped": False, "modified_kt_files": [], "findings": [], "ignored_unmodified_findings": 0, "details": "Detekt clean."}):
                res = auto_gate.run_automated_gates(
                    ticket_key="ATT-10319",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/main/java/com/example/hub/HubRepo.kt"],
                    max_android_suites=4,
                    run_detekt=True,
                    write_bundle=True,
                )
            self.assertEqual(res["verdict"], "PASS", res)
            self.assertTrue(res["suites_capped"])
            self.assertEqual(res["tier0_count"], 1)
            self.assertEqual(res["tier1_count"], 0)
            self.assertEqual(res["tier2_selected_count"], 3)
            self.assertEqual(res["deferred_direct_hub_suite_count"], 0)
            self.assertEqual(res["deferred_transitive_suite_count"], 4)
            self.assertTrue(res["transitive_suites_capped"])
            self.assertEqual(res["deferred_transitive_suites_count"], 4)
            self.assertEqual(res["max_android_suites"], 4)
            self.assertEqual(res["direct_android_tests_count"], 1)
            self.assertEqual(res["transitive_only_candidates_count"], 7)

            b_ok, bundle_rel, _ = auto_gate.build_evidence_bundle(res, repo_root=tmp)
            self.assertTrue(b_ok)
            with open(os.path.join(tmp, bundle_rel, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es = json.load(sf)
            self.assertIs(es["suites_capped"], True)
            self.assertEqual(es["tier0_count"], 1)
            self.assertEqual(es["tier1_count"], 0)
            self.assertEqual(es["tier2_selected_count"], 3)
            self.assertEqual(es["deferred_direct_hub_suite_count"], 0)
            self.assertEqual(es["deferred_transitive_suite_count"], 4)
            self.assertIs(es["transitive_suites_capped"], True)
            self.assertEqual(es["deferred_transitive_suites_count"], 4)
            self.assertEqual(es["max_android_suites"], 4)
            self.assertEqual(es["direct_android_tests_count"], 1)
            self.assertEqual(es["transitive_only_candidates_count"], 7)

            md = auto_gate.render_gate_report_markdown(res, bundle_rel_dir=bundle_rel)
            self.assertIn("Transitive Hub Fan-Out Cap", md)
            self.assertIn("deferred", md)

        # CLI forwarding for --max-android-suites and --no-suite-cap + negative validation
        with self.assertRaises(SystemExit) as cm_neg:
            auto_gate.main(["--ticket", "ATT-10319", "--tier", "tier-c", "--max-android-suites", "-1"])
        self.assertNotEqual(cm_neg.exception.code, 0)

        fake_pass = {
            "schema_version": "2.0.0",
            "ticket_key": "ATT-10319",
            "risk_tier": "tier-c",
            "commit_sha": "deadbeef1234",
            "run_started_utc": "2026-12-08T07:00:00+00:00",
            "ui_touching": False,
            "checks": [],
            "verdict": "PASS",
            "failing_tests": [],
        }
        with patch("auto_gate.run_automated_gates", return_value=fake_pass) as mock_gates:
            rc = auto_gate.main(["--ticket", "ATT-10319", "--tier", "tier-c", "--max-android-suites", "25"])
        self.assertEqual(rc, 0)
        self.assertEqual(mock_gates.call_args.kwargs["max_android_suites"], 25)

        with patch("auto_gate.run_automated_gates", return_value=fake_pass) as mock_gates_unb:
            rc2 = auto_gate.main(["--ticket", "ATT-10319", "--tier", "tier-c", "--no-suite-cap"])
        self.assertEqual(rc2, 0)
        self.assertEqual(mock_gates_unb.call_args.kwargs["max_android_suites"], 0)

    @tst("TST-PRO-151.1")
    def test_tst_pro_151_1_tiered_hub_budget_db_and_shared_infra_prioritization(self):
        """ATT-10334 AC-1/AC-3: Tier 0 -> Tier 1 (same-pkg -> subpkg) -> Tier 2 (cross-pkg direct -> infra subtree -> 1-hop transitive) bounded at <= max(80, len(tier0)) with unbounded override."""
        with tempfile.TemporaryDirectory() as tmp:
            db_main = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "database")
            db_sub_main = os.path.join(db_main, "sub")
            other_main = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "other")
            db_test = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "database")
            db_sub_test = os.path.join(db_test, "sub")
            other_test = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "other")
            build_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build")
            integ_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "integration")
            for d in (db_main, db_sub_main, other_main, db_test, db_sub_test, other_test, build_test, integ_test):
                os.makedirs(d, exist_ok=True)

            # Modified DATABASE_INFRA / SHARED_INFRA hub + modified test file
            with open(os.path.join(db_main, "BaseDatabaseManager.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.database\nopen class BaseDatabaseManager\n")
            with open(os.path.join(other_test, "TouchedFeatureTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.other\nclass TouchedFeatureTest\n")

            # Tier 0 stem unit tests (same-pkg <Stem>*Test and *<Stem>*Test) + contract + integration
            with open(os.path.join(db_test, "BaseDatabaseManagerTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.database\nclass BaseDatabaseManagerTest\n")
            with open(os.path.join(db_test, "MyBaseDatabaseManagerExtraTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.database\nclass MyBaseDatabaseManagerExtraTest\n")
            with open(os.path.join(build_test, "ArchitectureConformanceContractTest.kt"), "w", encoding="utf-8") as f:
                f.write("class ArchitectureConformanceContractTest\n")
            with open(os.path.join(integ_test, "PersistenceSqliteIntegrationTest.kt"), "w", encoding="utf-8") as f:
                f.write("class PersistenceSqliteIntegrationTest\n")

            # Tier 1: 2 same-package direct callers + 2 subpackage direct callers
            for idx in range(2):
                with open(os.path.join(db_test, f"SamePkgCaller{idx}Test.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.database\nclass SamePkgCaller{idx}Test {{ val b = BaseDatabaseManager() }}\n")
                with open(os.path.join(db_sub_test, f"SubPkgCaller{idx}Test.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.database.sub\nimport com.example.database.BaseDatabaseManager\nclass SubPkgCaller{idx}Test {{ val b = BaseDatabaseManager() }}\n")

            # Tier 2 sub_tier 0: 40 cross-package direct callers
            for idx in range(40):
                with open(os.path.join(other_test, f"CrossDirect{idx:03d}Test.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.other\nimport com.example.database.BaseDatabaseManager\nclass CrossDirect{idx:03d}Test {{ val b = BaseDatabaseManager() }}\n")

            # Tier 2 sub_tier 1: 60 DATABASE_INFRA / SHARED_INFRA subtree escalation suites (without direct ref)
            for idx in range(60):
                with open(os.path.join(other_test, f"ExtraMigration{idx:03d}Test.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.other\nclass ExtraMigration{idx:03d}Test\n")

            changed = [
                "app/src/main/java/com/example/database/BaseDatabaseManager.kt",
                "app/src/test/java/com/example/other/TouchedFeatureTest.kt",
            ]
            # Total candidates = 5 Tier 0 + 4 Tier 1 + 40 Tier 2 cross-pkg + 60 Tier 2 infra = 109
            sel = auto_gate.select_dependent_tests(changed, repo_root=tmp)
            self.assertEqual(len(sel["android_tests"]), 80)
            self.assertTrue(sel["suites_capped"])
            self.assertFalse(sel["transitive_suites_capped"])
            self.assertEqual(sel["tier0_count"], 5)
            self.assertEqual(sel["tier1_count"], 4)
            self.assertEqual(sel["tier2_selected_count"], 71)
            self.assertEqual(sel["deferred_direct_hub_suite_count"], 29)
            self.assertEqual(sel["deferred_transitive_suite_count"], 0)
            self.assertEqual(
                sel["tier0_count"] + sel["tier1_count"] + sel["tier2_selected_count"],
                len(sel["android_tests"]),
            )
            # All Tier 0, Tier 1, and all 40 Tier 2 cross-pkg direct callers retained; top 31 lexical ExtraMigration000..030 retained
            self.assertIn("com.example.database.BaseDatabaseManagerTest", sel["android_tests"])
            self.assertIn("com.example.database.MyBaseDatabaseManagerExtraTest", sel["android_tests"])
            self.assertIn("com.example.other.TouchedFeatureTest", sel["android_tests"])
            self.assertIn("com.example.database.SamePkgCaller0Test", sel["android_tests"])
            self.assertIn("com.example.database.sub.SubPkgCaller1Test", sel["android_tests"])
            self.assertIn("com.example.other.CrossDirect039Test", sel["android_tests"])
            self.assertIn("com.example.other.ExtraMigration030Test", sel["android_tests"])
            self.assertNotIn("com.example.other.ExtraMigration031Test", sel["android_tests"])

            # Unbounded override retains 100% of all 109 suites
            sel_unb = auto_gate.select_dependent_tests(changed, repo_root=tmp, max_android_suites=0)
            self.assertEqual(len(sel_unb["android_tests"]), 109)
            self.assertFalse(sel_unb["suites_capped"])
            self.assertEqual(sel_unb["deferred_direct_hub_suite_count"], 0)
            self.assertIn("com.example.other.ExtraMigration059Test", sel_unb["android_tests"])

    @tst("TST-PRO-151.1")
    def test_tst_pro_151_1_tightened_stem_pat_excludes_cross_package_comment_and_fixture_mentions(self):
        """ATT-10334 AC-2: Cross-package tests with package headers mentioning changed stems only in comments/fixtures are excluded, while same-pkg and package-less synthetic tests still match."""
        with tempfile.TemporaryDirectory() as tmp:
            hub_main = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "hub")
            hub_test = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "hub")
            sub_test = os.path.join(hub_test, "sub")
            other_test = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "other")
            root_test = os.path.join(tmp, "app", "src", "test", "java")
            for d in (hub_main, hub_test, sub_test, other_test, root_test):
                os.makedirs(d, exist_ok=True)

            with open(os.path.join(hub_main, "SportTypeHub.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.hub\nclass SportTypeHub\n")
            with open(os.path.join(hub_test, "SamePkgUsageTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.hub\nclass SamePkgUsageTest { val x = SportTypeHub() }\n")
            with open(os.path.join(other_test, "CrossPkgCommentAndFixtureTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example.other\n"
                    "// Related to SportTypeHub migration\n"
                    'class CrossPkgCommentAndFixtureTest { val label = "SportTypeHub fixture" }\n'
                )
            with open(os.path.join(sub_test, "SubPkgCommentOnlyTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.hub.sub\n/* Mentions SportTypeHub without import */\nclass SubPkgCommentOnlyTest\n")
            with open(os.path.join(other_test, "CrossPkgImportedTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.other\nimport com.example.hub.SportTypeHub\nclass CrossPkgImportedTest { val x = SportTypeHub() }\n")
            with open(os.path.join(other_test, "SyntheticNoPkgHeaderTest.kt"), "w", encoding="utf-8") as f:
                f.write("class SyntheticNoPkgHeaderTest { val x = SportTypeHub() }\n")

            sel = auto_gate.select_dependent_tests(
                ["app/src/main/java/com/example/hub/SportTypeHub.kt"],
                repo_root=tmp,
            )
            self.assertIn("com.example.hub.SamePkgUsageTest", sel["android_tests"])
            self.assertIn("com.example.other.CrossPkgImportedTest", sel["android_tests"])
            self.assertIn("com.example.other.SyntheticNoPkgHeaderTest", sel["android_tests"])
            self.assertNotIn("com.example.other.CrossPkgCommentAndFixtureTest", sel["android_tests"])
            self.assertNotIn("com.example.hub.sub.SubPkgCommentOnlyTest", sel["android_tests"])
            self.assertEqual(sel["tier0_count"], 0)
            self.assertEqual(sel["tier1_count"], 1)
            self.assertEqual(sel["tier2_selected_count"], 2)

    @tst("TST-PRO-151.1")
    def test_tst_pro_151_1_direct_hub_cap_evidence_bundle_and_gate_report_when_zero_transitive(self):
        """ATT-10334 AC-3: evidence_summary.json and gate report record suites_capped, tier counts, and deferred_direct_hub_suite_count even when transitive deferred == 0."""
        with tempfile.TemporaryDirectory() as tmp:
            hub_main = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "hub")
            hub_test = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "hub")
            other_test = os.path.join(tmp, "app", "src", "test", "java", "com", "example", "other")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            ticket_dir = os.path.join(tmp, "docs", "engineering", "tickets")
            for d in (hub_main, hub_test, other_test, xml_dir, ticket_dir):
                os.makedirs(d, exist_ok=True)
            with open(os.path.join(ticket_dir, "ATT-10334.md"), "w", encoding="utf-8") as f:
                f.write("# ATT-10334\n\n## 5. Verification\n")

            with open(os.path.join(hub_main, "SportHub.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.hub\nclass SportHub\n")
            with open(os.path.join(hub_test, "SportHubTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.hub\nclass SportHubTest\n")
            with open(os.path.join(hub_test, "SamePkgHubCallerTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.hub\nclass SamePkgHubCallerTest { val h = SportHub() }\n")
            for idx in range(6):
                with open(os.path.join(other_test, f"CrossHub{idx:02d}Test.kt"), "w", encoding="utf-8") as f:
                    f.write(f"package com.example.other\nimport com.example.hub.SportHub\nclass CrossHub{idx:02d}Test {{ val h = SportHub() }}\n")

            def fake_gradle(cmd, cwd, timeout=900):
                batch_tests = [cmd[i + 1] for i, tok in enumerate(cmd) if tok == "--tests"]
                for tc in batch_tests:
                    with open(os.path.join(xml_dir, f"TEST-{tc}.xml"), "w", encoding="utf-8") as xf:
                        xf.write(
                            f'<testsuite name="{tc}" tests="1" failures="0" errors="0">'
                            f'<testcase classname="{tc}" name="ok"/></testsuite>'
                        )
                return 0, "", ""

            with patch("auto_gate._run_cmd", side_effect=fake_gradle), patch("auto_gate.get_head_sha", return_value="beefcafe1234"), patch("auto_gate.run_detekt_check", return_value={"passed": True, "skipped": False, "modified_kt_files": [], "findings": [], "ignored_unmodified_findings": 0, "details": "Detekt clean."}):
                res = auto_gate.run_automated_gates(
                    ticket_key="ATT-10334",
                    tier="tier-b",
                    repo_root=tmp,
                    changed_files=["app/src/main/java/com/example/hub/SportHub.kt"],
                    max_android_suites=4,
                    run_detekt=True,
                    write_bundle=True,
                )
            self.assertEqual(res["verdict"], "PASS", res)
            self.assertTrue(res["suites_capped"])
            self.assertFalse(res["transitive_suites_capped"])
            self.assertEqual(res["tier0_count"], 1)
            self.assertEqual(res["tier1_count"], 1)
            self.assertEqual(res["tier2_selected_count"], 2)
            self.assertEqual(res["deferred_direct_hub_suite_count"], 4)
            self.assertEqual(res["deferred_transitive_suite_count"], 0)

            b_ok, bundle_rel, _ = auto_gate.build_evidence_bundle(res, repo_root=tmp)
            self.assertTrue(b_ok)
            with open(os.path.join(tmp, bundle_rel, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es = json.load(sf)
            self.assertIs(es["suites_capped"], True)
            self.assertEqual(es["tier0_count"], 1)
            self.assertEqual(es["tier1_count"], 1)
            self.assertEqual(es["tier2_selected_count"], 2)
            self.assertEqual(es["deferred_direct_hub_suite_count"], 4)
            self.assertEqual(es["deferred_transitive_suite_count"], 0)

            md = auto_gate.render_gate_report_markdown(res, bundle_rel_dir=bundle_rel)
            self.assertIn("Tiered Hub Fan-Out Cap", md)
            self.assertIn("4` direct/hub suite(s)", md)

    @tst("TST-PRO-151.4")
    def test_tst_pro_151_4_reuse_junit_xmls_rejects_pre_head_commit_timestamp_and_prior_sha(self):
        """ATT-10319: --reuse-junit-xmls rejects XMLs predating HEAD commit timestamp, modified source mtime, or recorded commit SHA."""
        with tempfile.TemporaryDirectory() as tmp:
            src_dir = os.path.join(tmp, "app", "src", "main", "java", "com", "example")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(src_dir, exist_ok=True)
            os.makedirs(xml_dir, exist_ok=True)

            src_file = os.path.join(src_dir, "BounceTarget.kt")
            with open(src_file, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass BounceTarget { fun v() = 1 }\n")

            subprocess.run(["git", "-C", tmp, "init"], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "-C", tmp, "config", "user.email", "test@example.com"], check=True)
            subprocess.run(["git", "-C", tmp, "config", "user.name", "Tester"], check=True)
            subprocess.run(["git", "-C", tmp, "add", "."], check=True)
            subprocess.run(
                ["git", "-C", tmp, "commit", "-m", "ATT-10319: commit C1"],
                check=True,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
            sha_c1 = auto_gate.get_head_sha(repo_root=tmp)
            tc = "com.example.BounceTargetTest"

            executed = []

            def fake_run(cmd, cwd, timeout=900):
                batch_tests = [cmd[idx + 1] for idx, tok in enumerate(cmd) if tok == "--tests"]
                executed.extend(batch_tests)
                for item in batch_tests:
                    xp = os.path.join(xml_dir, f"TEST-{item}.xml")
                    with open(xp, "w", encoding="utf-8") as xf:
                        xf.write(
                            f'<testsuite name="{item}" tests="1" failures="0" errors="0">'
                            f'<testcase classname="{item}" name="ok"/></testsuite>'
                        )
                return 0, "", ""

            # 1. Run tests on C1 -> stamps sha_c1
            with patch("auto_gate._run_cmd", side_effect=fake_run):
                res1 = auto_gate.run_android_tests([tc], repo_root=tmp, batch_size=45)
            self.assertTrue(res1["passed"])
            self.assertEqual(executed, [tc])
            stamps = auto_gate._load_junit_freshness_stamps(repo_root=tmp)
            self.assertEqual(stamps[tc]["commit_sha"], sha_c1)

            # 2. Commit bounce fix C2 at a strictly newer timestamp while XML remains older
            xml_path = os.path.join(xml_dir, f"TEST-{tc}.xml")
            old_xml_mtime = os.path.getmtime(xml_path) - 200
            os.utime(xml_path, (old_xml_mtime, old_xml_mtime))
            # Update stamp xml_mtime to match old_xml_mtime (simulating C1 run at old_xml_mtime)
            stamps[tc]["xml_mtime"] = old_xml_mtime
            stamp_path = os.path.join(tmp, auto_gate.JUNIT_FRESHNESS_STAMP_REL_PATH)
            with open(stamp_path, "w", encoding="utf-8") as sf:
                json.dump({"schema_version": "1.0.0", "suites": stamps}, sf)

            with open(src_file, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass BounceTarget { fun v() = 2 }\n")
            subprocess.run(["git", "-C", tmp, "add", "."], check=True)
            subprocess.run(
                ["git", "-C", tmp, "commit", "-m", "ATT-10319: bounce commit C2"],
                check=True,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
            sha_c2 = auto_gate.get_head_sha(repo_root=tmp)
            self.assertNotEqual(sha_c1, sha_c2)

            # Even with changed_files=None, predating HEAD commit timestamp must fail collect_reused_junit_xmls
            col_stale_ts = auto_gate.collect_reused_junit_xmls([tc], repo_root=tmp)
            self.assertFalse(col_stale_ts["passed"])
            self.assertEqual(col_stale_ts["reused_xml_count"], 0)
            self.assertIn("predates HEAD commit timestamp", col_stale_ts["stale_reasons"].get(tc, ""))

            # 3. Same-second tie: even if xml_mtime == commit_ts (clock tie), prior commit_sha stamp rejects stale C1 XML
            commit_ts = auto_gate._get_head_commit_timestamp(repo_root=tmp)
            os.utime(xml_path, (commit_ts, commit_ts))
            stamps[tc]["xml_mtime"] = commit_ts
            with open(stamp_path, "w", encoding="utf-8") as sf:
                json.dump({"schema_version": "1.0.0", "suites": stamps}, sf)

            col_stale_sha = auto_gate.collect_reused_junit_xmls([tc], repo_root=tmp)
            self.assertFalse(col_stale_sha["passed"])
            self.assertIn("recorded for prior commit", col_stale_sha["stale_reasons"].get(tc, ""))

            # run_android_tests(reuse_junit_xmls=True) falls back cleanly to Gradle execution & updates stamp to C2
            executed.clear()
            with patch("auto_gate._run_cmd", side_effect=fake_run):
                res2 = auto_gate.run_android_tests([tc], repo_root=tmp, batch_size=45, reuse_junit_xmls=True)
            self.assertTrue(res2["passed"])
            self.assertEqual(executed, [tc])
            self.assertEqual(res2["reused_xml_count"], 0)
            self.assertEqual(res2["stale_xml_rejected_count"], 1)
            self.assertEqual(auto_gate._load_junit_freshness_stamps(repo_root=tmp)[tc]["commit_sha"], sha_c2)

            # 4. Now that XML was freshly generated after C2, reuse succeeds without running Gradle
            executed.clear()
            fresh_ts = max(time.time(), commit_ts + 5)
            os.utime(xml_path, (fresh_ts, fresh_ts))
            with patch("auto_gate._run_cmd", side_effect=fake_run):
                res3 = auto_gate.run_android_tests([tc], repo_root=tmp, batch_size=45, reuse_junit_xmls=True)
            self.assertTrue(res3["passed"])
            self.assertEqual(executed, [])
            self.assertEqual(res3["reused_xml_count"], 1)

            # 5. Uncommitted edit on C2 newer than fresh_ts invalidates XML again
            with open(src_file, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass BounceTarget { fun v() = 3 }\n")
            edit_ts = fresh_ts + 5
            os.utime(src_file, (edit_ts, edit_ts))
            col_dirty = auto_gate.collect_reused_junit_xmls(
                [tc], repo_root=tmp, changed_files=["app/src/main/java/com/example/BounceTarget.kt"]
            )
            self.assertFalse(col_dirty["passed"])
            self.assertIn("predates modified source/test file mtime", col_dirty["stale_reasons"].get(tc, ""))

    @tst("TST-PRO-157.1")
    def test_tst_pro_157_1_per_ticket_sha_batch_cache_atomic_write_and_cli_overrides(self):
        """ATT-10405 AC-1: Passing batch JUnit XMLs persist atomically to <cache>/<KEY>/<SHORT_SHA>/ while failing batches are excluded."""
        with tempfile.TemporaryDirectory() as tmp, tempfile.TemporaryDirectory() as custom_cache:
            src_dir = os.path.join(tmp, "app", "src", "main", "java", "com", "example")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(src_dir, exist_ok=True)
            os.makedirs(xml_dir, exist_ok=True)
            with open(os.path.join(src_dir, "CacheTarget.kt"), "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass CacheTarget\n")

            subprocess.run(["git", "-C", tmp, "init"], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "-C", tmp, "config", "user.email", "test@example.com"], check=True)
            subprocess.run(["git", "-C", tmp, "config", "user.name", "Tester"], check=True)
            subprocess.run(["git", "-C", tmp, "add", "."], check=True)
            subprocess.run(
                ["git", "-C", tmp, "commit", "-m", "ATT-10405: initial"],
                check=True,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
            head_sha = auto_gate.get_head_sha(repo_root=tmp)
            short_sha = head_sha[:12]

            suites = ["com.example.Batch1ATest", "com.example.Batch1BTest", "com.example.Batch2FailTest"]

            def fake_batch_run(cmd, cwd, timeout=900):
                batch_tests = [cmd[idx + 1] for idx, tok in enumerate(cmd) if tok == "--tests"]
                for tc in batch_tests:
                    xp = os.path.join(xml_dir, f"TEST-{tc}.xml")
                    is_fail = tc == "com.example.Batch2FailTest"
                    fail_tag = '<failure message="flake"/>' if is_fail else ""
                    with open(xp, "w", encoding="utf-8") as xf:
                        xf.write(
                            f'<testsuite name="{tc}" tests="1" failures="{1 if is_fail else 0}" errors="0">'
                            f'<testcase classname="{tc}" name="run">{fail_tag}</testcase></testsuite>'
                        )
                return (1 if "com.example.Batch2FailTest" in batch_tests else 0), "", ""

            with patch("auto_gate._run_cmd", side_effect=fake_batch_run):
                res = auto_gate.run_android_tests(
                    suites,
                    repo_root=tmp,
                    batch_size=2,
                    ticket_key="ATT-10405",
                    junit_cache_dir=custom_cache,
                )

            self.assertFalse(res["passed"])
            self.assertEqual(res["batches_executed"], 2)
            entry_dir = os.path.join(custom_cache, "ATT-10405", short_sha)
            self.assertTrue(os.path.isdir(entry_dir))
            self.assertTrue(os.path.isfile(os.path.join(entry_dir, "TEST-com.example.Batch1ATest.xml")))
            self.assertTrue(os.path.isfile(os.path.join(entry_dir, "TEST-com.example.Batch1BTest.xml")))
            self.assertFalse(os.path.exists(os.path.join(entry_dir, "TEST-com.example.Batch2FailTest.xml")))
            self.assertFalse(any(name.endswith(".tmp") for name in os.listdir(entry_dir)))

            with open(os.path.join(entry_dir, auto_gate.JUNIT_CACHE_META_FILENAME), "r", encoding="utf-8") as mf:
                meta = json.load(mf)
            self.assertEqual(meta["ticket_key"], "ATT-10405")
            self.assertEqual(meta["commit_sha"], head_sha)
            self.assertEqual(meta["short_sha"], short_sha)
            self.assertEqual(sorted(meta["suites"].keys()), ["com.example.Batch1ATest", "com.example.Batch1BTest"])
            self.assertIn("xml_sha256", meta["suites"]["com.example.Batch1ATest"])

            # Non-git temp dir or missing ticket_key skips external cache cleanly without errors
            with tempfile.TemporaryDirectory() as nongit, tempfile.TemporaryDirectory() as unused_cache:
                with patch("auto_gate._run_cmd", return_value=(0, "", "")):
                    res_ng = auto_gate.run_android_tests(
                        [], repo_root=nongit, ticket_key="ATT-10405", junit_cache_dir=unused_cache
                    )
                self.assertTrue(res_ng["passed"])
                self.assertEqual(os.listdir(unused_cache), [])

            # CLI validation and forwarding for --junit-cache-dir and --junit-cache-max-entries
            with self.assertRaises(SystemExit) as cm_bad_max:
                auto_gate.main(["--ticket", "ATT-10405", "--tier", "tier-b", "--junit-cache-max-entries", "0"])
            self.assertNotEqual(cm_bad_max.exception.code, 0)

            fake_pass = {
                "schema_version": "2.0.0",
                "ticket_key": "ATT-10405",
                "risk_tier": "tier-b",
                "commit_sha": head_sha,
                "run_started_utc": "2026-12-10T07:00:00+00:00",
                "ui_touching": False,
                "checks": [],
                "verdict": "PASS",
                "failing_tests": [],
            }
            with patch("auto_gate.run_automated_gates", return_value=fake_pass) as mock_gates:
                rc = auto_gate.main([
                    "--ticket", "ATT-10405",
                    "--tier", "tier-b",
                    "--reuse-junit-xmls",
                    "--junit-cache-dir", custom_cache,
                    "--junit-cache-max-entries", "12",
                ])
            self.assertEqual(rc, 0)
            self.assertEqual(mock_gates.call_args.kwargs["junit_cache_dir"], custom_cache)
            self.assertEqual(mock_gates.call_args.kwargs["junit_cache_max_entries"], 12)

    @tst("TST-PRO-157.2")
    def test_tst_pro_157_2_cross_lane_overwrite_immunity_and_freshness_enforcement(self):
        """ATT-10405 AC-1/AC-2: Sibling lane overwriting shared test-results & checking out other commits never evicts cached Ticket A XMLs, while new SHA/dirty edits/tamper reject."""
        with tempfile.TemporaryDirectory() as tmp, tempfile.TemporaryDirectory() as cache_dir:
            main_dir = os.path.join(tmp, "app", "src", "main", "java", "com", "example")
            test_dir = os.path.join(tmp, "app", "src", "test", "java", "com", "example")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(main_dir, exist_ok=True)
            os.makedirs(test_dir, exist_ok=True)
            os.makedirs(xml_dir, exist_ok=True)

            prod_file = os.path.join(main_dir, "SharedService.kt")
            with open(prod_file, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass SharedService { fun v() = 0 }\n")
            for name in ("Batch1SharedTest", "Batch1OnlyATest", "Batch2FlakyTest"):
                with open(os.path.join(test_dir, f"{name}.kt"), "w", encoding="utf-8") as fh:
                    fh.write(f"package com.example\nclass {name} {{ val s = SharedService() }}\n")

            def git(*args):
                return subprocess.run(
                    ["git", "-C", tmp, *args],
                    check=True,
                    capture_output=True,
                    text=True,
                )

            git("init")
            git("config", "user.email", "test@example.com")
            git("config", "user.name", "Tester")
            git("add", ".")
            git("commit", "-m", "ATT-10000: base")
            base_sha = auto_gate.get_head_sha(repo_root=tmp)

            # Branch A (Ticket ATT-A)
            git("checkout", "-b", "feature/ATT-A", base_sha)
            with open(prod_file, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass SharedService { fun v() = 1 }\n")
            git("add", ".")
            git("commit", "-m", "ATT-A: ticket A change")
            sha_a = auto_gate.get_head_sha(repo_root=tmp)

            # Branch B (Ticket ATT-B) also touching SharedService.kt
            git("checkout", "-b", "feature/ATT-B", base_sha)
            with open(prod_file, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass SharedService { fun v() = 2 }\n")
            git("add", ".")
            git("commit", "-m", "ATT-B: ticket B change")
            sha_b = auto_gate.get_head_sha(repo_root=tmp)

            # 1. Ticket A runs Batch 1 (passes -> cached) and Batch 2 (flaky failure)
            git("checkout", "--detach", "--force", sha_a)
            executed_a1 = []
            flaky_fail_once = {"fail": True}

            def fake_gradle_a(cmd, cwd, timeout=900):
                batch_tests = [cmd[idx + 1] for idx, tok in enumerate(cmd) if tok == "--tests"]
                executed_a1.extend(batch_tests)
                for tc in batch_tests:
                    xp = os.path.join(xml_dir, f"TEST-{tc}.xml")
                    is_fail = (tc == "com.example.Batch2FlakyTest" and flaky_fail_once["fail"])
                    fail_tag = '<failure message="timing flake"/>' if is_fail else ""
                    test_count = 3 if tc == "com.example.Batch1SharedTest" else 1
                    cases = "".join(
                        f'<testcase classname="{tc}" name="t{i}">{fail_tag if i == 0 else ""}</testcase>'
                        for i in range(test_count)
                    )
                    with open(xp, "w", encoding="utf-8") as xf:
                        xf.write(
                            f'<testsuite name="{tc}" tests="{test_count}" failures="{1 if is_fail else 0}" errors="0">'
                            f'{cases}</testsuite>'
                        )
                return (1 if any(tc == "com.example.Batch2FlakyTest" and flaky_fail_once["fail"] for tc in batch_tests) else 0), "", ""

            suites_a = ["com.example.Batch1OnlyATest", "com.example.Batch1SharedTest", "com.example.Batch2FlakyTest"]
            with patch("auto_gate._run_cmd", side_effect=fake_gradle_a):
                res_a1 = auto_gate.run_android_tests(
                    suites_a, repo_root=tmp, batch_size=2, ticket_key="ATT-A", junit_cache_dir=cache_dir
                )
            self.assertFalse(res_a1["passed"])
            self.assertEqual(executed_a1, suites_a)
            # Backdate Ticket A's cached XMLs slightly? No, make sure sibling checkout touches prod_file strictly LATER!
            cached_a_dir = os.path.join(cache_dir, "ATT-A", sha_a[:12])
            self.assertTrue(os.path.isfile(os.path.join(cached_a_dir, "TEST-com.example.Batch1SharedTest.xml")))

            # 2. Sibling Ticket B runs on the same shared worktree, deleting/overwriting app/build/test-results/
            git("checkout", "--detach", "--force", sha_b)
            shutil.rmtree(xml_dir)
            os.makedirs(xml_dir, exist_ok=True)

            def fake_gradle_b(cmd, cwd, timeout=900):
                batch_tests = [cmd[idx + 1] for idx, tok in enumerate(cmd) if tok == "--tests"]
                for tc in batch_tests:
                    with open(os.path.join(xml_dir, f"TEST-{tc}.xml"), "w", encoding="utf-8") as xf:
                        # Different test count (99) to prove Ticket A does not read Ticket B's XML
                        xf.write(
                            f'<testsuite name="{tc}" tests="99" failures="0" errors="0">'
                            f'<testcase classname="{tc}" name="fromB"/></testsuite>'
                        )
                return 0, "", ""

            with patch("auto_gate._run_cmd", side_effect=fake_gradle_b):
                res_b = auto_gate.run_android_tests(
                    ["com.example.Batch1SharedTest"],
                    repo_root=tmp,
                    batch_size=2,
                    ticket_key="ATT-B",
                    junit_cache_dir=cache_dir,
                )
            self.assertTrue(res_b["passed"])

            # 3. Ticket A checks out SHA_A again (touching SharedService.kt mtime newer than Batch 1 XMLs) and retries with --reuse-junit-xmls
            time.sleep(0.02)
            git("checkout", "--detach", "--force", sha_a)
            # Explicitly advance SharedService.kt mtime past Batch 1 XMLs (simulating git checkout wall-clock advance)
            future_checkout_ts = time.time() + 2.0
            os.utime(prod_file, (future_checkout_ts, future_checkout_ts))
            flaky_fail_once["fail"] = False
            executed_a2 = []

            def fake_gradle_a_retry(cmd, cwd, timeout=900):
                batch_tests = [cmd[idx + 1] for idx, tok in enumerate(cmd) if tok == "--tests"]
                executed_a2.extend(batch_tests)
                return fake_gradle_a(cmd, cwd, timeout=timeout)

            with patch("auto_gate._run_cmd", side_effect=fake_gradle_a_retry):
                res_a2 = auto_gate.run_android_tests(
                    suites_a,
                    repo_root=tmp,
                    batch_size=2,
                    reuse_junit_xmls=True,
                    changed_files=["app/src/main/java/com/example/SharedService.kt"],
                    ticket_key="ATT-A",
                    junit_cache_dir=cache_dir,
                )
            self.assertTrue(res_a2["passed"], res_a2)
            self.assertEqual(executed_a2, ["com.example.Batch2FlakyTest"])
            self.assertEqual(res_a2["reused_xml_count"], 2)
            self.assertEqual(res_a2["cache_reused_xml_count"], 2)
            self.assertEqual(res_a2["ran"], 5)  # 1 (Batch1OnlyA) + 3 (Batch1Shared from A, not 99 from B!) + 1 (Batch2)

            # 4. Ticket B wipes app/build/test-results/ again; Ticket A runs --skip-tests --reuse-junit-xmls --write-bundle
            shutil.rmtree(xml_dir)
            os.makedirs(xml_dir, exist_ok=True)
            with patch("auto_gate.run_detekt_check", return_value={"passed": True, "skipped": False, "modified_kt_files": [], "findings": [], "ignored_unmodified_findings": 0, "details": "Detekt clean."}):
                gate_bundle = auto_gate.run_automated_gates(
                    ticket_key="ATT-A",
                    tier="tier-c",
                    repo_root=tmp,
                    base_ref=base_sha,
                    changed_files=["app/src/main/java/com/example/SharedService.kt"],
                    run_tests=False,
                    reuse_junit_xmls=True,
                    run_detekt=True,
                    write_bundle=True,
                    junit_cache_dir=cache_dir,
                )
            self.assertEqual(gate_bundle["verdict"], "PASS", gate_bundle)
            self.assertEqual(gate_bundle["android_test_summary"]["cache_reused_xml_count"], 3)
            self.assertEqual(gate_bundle["android_test_summary"]["ran"], 5)
            b_ok, b_rel, _ = auto_gate.build_evidence_bundle(gate_bundle, repo_root=tmp)
            self.assertTrue(b_ok)
            with open(os.path.join(tmp, b_rel, "junit_summary.json"), "r", encoding="utf-8") as jf:
                jsum = json.load(jf)
            self.assertEqual(jsum["totals"]["tests"], 5)
            self.assertEqual(jsum["totals"]["suites"], 3)

            # 5. Tampering cached XML SHA-256 rejects cache hit
            tamper_xml = os.path.join(cached_a_dir, "TEST-com.example.Batch1OnlyATest.xml")
            with open(tamper_xml, "a", encoding="utf-8") as tf:
                tf.write("<!-- tampered -->")
            col_tamper = auto_gate.collect_reused_junit_xmls(
                suites_a, repo_root=tmp, ticket_key="ATT-A", junit_cache_dir=cache_dir
            )
            self.assertFalse(col_tamper["passed"])
            self.assertIn("SHA-256 mismatch", col_tamper["stale_reasons"].get("com.example.Batch1OnlyATest", ""))

            # Restore valid Batch1OnlyATest by running fresh, then test dirty uncommitted edit & commit advance
            with patch("auto_gate._run_cmd", side_effect=fake_gradle_a):
                auto_gate.run_android_tests(
                    ["com.example.Batch1OnlyATest"], repo_root=tmp, ticket_key="ATT-A", junit_cache_dir=cache_dir
                )

            # Uncommitted edit newer than cached XML rejects cache
            with open(prod_file, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass SharedService { fun v() = 99 }\n")
            dirty_ts = time.time() + 10.0
            os.utime(prod_file, (dirty_ts, dirty_ts))
            col_dirty = auto_gate.collect_reused_junit_xmls(
                suites_a, repo_root=tmp, ticket_key="ATT-A", junit_cache_dir=cache_dir
            )
            self.assertFalse(col_dirty["passed"])
            self.assertIn("predates modified source/test file mtime", col_dirty["stale_reasons"].get("com.example.Batch1SharedTest", ""))

            # Commit advance to SHA_C rejects SHA_A cache
            git("add", ".")
            git("commit", "-m", "ATT-A: advance to SHA_C")
            sha_c = auto_gate.get_head_sha(repo_root=tmp)
            self.assertNotEqual(sha_a, sha_c)
            col_new_sha = auto_gate.collect_reused_junit_xmls(
                suites_a, repo_root=tmp, ticket_key="ATT-A", junit_cache_dir=cache_dir
            )
            self.assertFalse(col_new_sha["passed"])
            self.assertEqual(col_new_sha["cache_reused_xml_count"], 0)

    @tst("TST-PRO-157.3")
    def test_tst_pro_157_3_bounded_lru_cache_pruning(self):
        """ATT-10405 AC-3: Cache bounds retained <KEY>/<SHORT_SHA>/ directories by LRU recency and removes empty <KEY>/ parents."""
        with tempfile.TemporaryDirectory() as tmp, tempfile.TemporaryDirectory() as cache_dir:
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(xml_dir, exist_ok=True)
            src_file = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "Lru.kt")
            os.makedirs(os.path.dirname(src_file), exist_ok=True)
            with open(src_file, "w", encoding="utf-8") as fh:
                fh.write("class Lru\n")

            subprocess.run(["git", "-C", tmp, "init"], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "-C", tmp, "config", "user.email", "test@example.com"], check=True)
            subprocess.run(["git", "-C", tmp, "config", "user.name", "Tester"], check=True)
            subprocess.run(["git", "-C", tmp, "add", "."], check=True)
            subprocess.run(
                ["git", "-C", tmp, "commit", "-m", "ATT-10405: lru"],
                check=True,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
            sha = auto_gate.get_head_sha(repo_root=tmp)
            short_sha = sha[:12]

            tc = "com.example.LruTest"
            xml_path = os.path.join(xml_dir, f"TEST-{tc}.xml")
            with open(xml_path, "w", encoding="utf-8") as xf:
                xf.write(f'<testsuite name="{tc}" tests="1" failures="0"><testcase classname="{tc}" name="ok"/></testsuite>')
            fresh_ts = time.time() + 5.0
            os.utime(xml_path, (fresh_ts, fresh_ts))

            # Persist 3 entries: ATT-1 (oldest), ATT-2, ATT-3 (newest) with max=3
            os.environ[auto_gate.JUNIT_CACHE_MAX_ENTRIES_ENV] = "3"
            base_t = time.time() - 300.0
            for idx, key in enumerate(("ATT-1", "ATT-2", "ATT-3")):
                auto_gate._persist_batch_junit_xmls([tc], xml_dir, key, sha, junit_cache_dir=cache_dir)
                edir = os.path.join(cache_dir, key, short_sha)
                t = base_t + idx * 50.0
                os.utime(os.path.join(edir, auto_gate.JUNIT_CACHE_META_FILENAME), (t, t))
                os.utime(edir, (t, t))

            # Reuse ATT-1 so ATT-1 becomes most recently used while ATT-2 becomes the oldest LRU entry
            reusable, missing, _ = auto_gate._find_reusable_junit_xmls(
                [tc], repo_root=tmp, ticket_key="ATT-1", junit_cache_dir=cache_dir
            )
            self.assertIn(tc, reusable)
            self.assertEqual(missing, [])

            # Persist ATT-4 with max=3 -> ATT-2 must be pruned (along with empty ATT-2/ dir); ATT-1, ATT-3, ATT-4 stay
            auto_gate._persist_batch_junit_xmls([tc], xml_dir, "ATT-4", sha, junit_cache_dir=cache_dir)
            self.assertFalse(os.path.exists(os.path.join(cache_dir, "ATT-2")))
            self.assertTrue(os.path.isdir(os.path.join(cache_dir, "ATT-1", short_sha)))
            self.assertTrue(os.path.isdir(os.path.join(cache_dir, "ATT-3", short_sha)))
            self.assertTrue(os.path.isdir(os.path.join(cache_dir, "ATT-4", short_sha)))

            os.environ[auto_gate.JUNIT_CACHE_MAX_ENTRIES_ENV] = "0"
            with self.assertRaises(ValueError):
                auto_gate._resolve_junit_cache_max_entries()

    @tst("TST-PRO-157.2")
    def test_tst_pro_157_2_rejects_missing_sha256_and_unsafe_xml_filenames_in_cache_meta(self):
        """ATT-10405 Stage 6 Bounce 1: Cache metadata missing/empty/malformed xml_sha256 or unsafe xml_file (.., ., /) is strictly rejected."""
        with tempfile.TemporaryDirectory() as tmp, tempfile.TemporaryDirectory() as cache_dir:
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(xml_dir, exist_ok=True)
            src_file = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "MetaGuard.kt")
            os.makedirs(os.path.dirname(src_file), exist_ok=True)
            with open(src_file, "w", encoding="utf-8") as fh:
                fh.write("class MetaGuard\n")

            subprocess.run(["git", "-C", tmp, "init"], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "-C", tmp, "config", "user.email", "test@example.com"], check=True)
            subprocess.run(["git", "-C", tmp, "config", "user.name", "Tester"], check=True)
            subprocess.run(["git", "-C", tmp, "add", "."], check=True)
            subprocess.run(
                ["git", "-C", tmp, "commit", "-m", "ATT-10405: meta guard"],
                check=True,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
            sha = auto_gate.get_head_sha(repo_root=tmp)
            tc = "com.example.MetaGuardTest"
            xml_path = os.path.join(xml_dir, f"TEST-{tc}.xml")
            with open(xml_path, "w", encoding="utf-8") as xf:
                xf.write(f'<testsuite name="{tc}" tests="1" failures="0"><testcase classname="{tc}" name="ok"/></testsuite>')
            os.utime(xml_path, (time.time() + 5.0, time.time() + 5.0))

            entry_dir = auto_gate._persist_batch_junit_xmls([tc], xml_dir, "ATT-10405", sha, junit_cache_dir=cache_dir)
            self.assertIsNotNone(entry_dir)
            meta_path = os.path.join(entry_dir, auto_gate.JUNIT_CACHE_META_FILENAME)
            shutil.rmtree(xml_dir)
            os.makedirs(xml_dir, exist_ok=True)

            with open(meta_path, "r", encoding="utf-8") as mf:
                orig_meta = json.load(mf)

            # 1. Missing, empty, and malformed xml_sha256 must all reject
            for bad_sha in ("__MISSING__", "", None, "deadbeef"):
                mutated = json.loads(json.dumps(orig_meta))
                if bad_sha == "__MISSING__":
                    mutated["suites"][tc].pop("xml_sha256", None)
                else:
                    mutated["suites"][tc]["xml_sha256"] = bad_sha
                with open(meta_path, "w", encoding="utf-8") as mf:
                    json.dump(mutated, mf)
                col = auto_gate.collect_reused_junit_xmls(
                    [tc], repo_root=tmp, ticket_key="ATT-10405", junit_cache_dir=cache_dir
                )
                self.assertFalse(col["passed"])
                self.assertEqual(col["cache_reused_xml_count"], 0)
                self.assertIn("missing or invalid cached JUnit XML SHA-256", col["stale_reasons"].get(tc, ""))

            # 2. Path traversal / separator filenames must reject
            for bad_name in ("..", ".", "../evil.xml", "sub/TEST-x.xml", "sub\\TEST-x.xml", ""):
                mutated = json.loads(json.dumps(orig_meta))
                mutated["suites"][tc]["xml_file"] = bad_name
                with open(meta_path, "w", encoding="utf-8") as mf:
                    json.dump(mutated, mf)
                col = auto_gate.collect_reused_junit_xmls(
                    [tc], repo_root=tmp, ticket_key="ATT-10405", junit_cache_dir=cache_dir
                )
                self.assertFalse(col["passed"])
                self.assertEqual(col["cache_reused_xml_count"], 0)
                self.assertIn("invalid cached JUnit XML filename", col["stale_reasons"].get(tc, ""))

    @tst("TST-PRO-157.3")
    def test_tst_pro_157_3_concurrent_cache_flock_serialization_and_prune_race_resilience(self):
        """ATT-10405 Stage 6 Bounce 1: Concurrent cross-process cache writes/pruning serialize cleanly via .cache.lock and tolerate vanished directories."""
        with tempfile.TemporaryDirectory() as tmp, tempfile.TemporaryDirectory() as cache_dir:
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(xml_dir, exist_ok=True)
            src_file = os.path.join(tmp, "app", "src", "main", "java", "com", "example", "RaceSafe.kt")
            os.makedirs(os.path.dirname(src_file), exist_ok=True)
            with open(src_file, "w", encoding="utf-8") as fh:
                fh.write("class RaceSafe\n")

            subprocess.run(["git", "-C", tmp, "init"], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "-C", tmp, "config", "user.email", "test@example.com"], check=True)
            subprocess.run(["git", "-C", tmp, "config", "user.name", "Tester"], check=True)
            subprocess.run(["git", "-C", tmp, "add", "."], check=True)
            subprocess.run(
                ["git", "-C", tmp, "commit", "-m", "ATT-10405: race safe"],
                check=True,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
            sha = auto_gate.get_head_sha(repo_root=tmp)
            short_sha = sha[:12]

            suites = [f"com.example.WorkerSuite{i}Test" for i in range(6)]
            fresh_ts = time.time() + 5.0
            for tc in suites:
                xp = os.path.join(xml_dir, f"TEST-{tc}.xml")
                with open(xp, "w", encoding="utf-8") as xf:
                    xf.write(f'<testsuite name="{tc}" tests="1" failures="0"><testcase classname="{tc}" name="ok"/></testsuite>')
                os.utime(xp, (fresh_ts, fresh_ts))

            # Launch 6 concurrent OS processes persisting distinct suites into the SAME (ATT-10405, sha) entry
            # plus 4 competing ticket entries under max_entries=3
            worker_code = (
                "import sys; sys.path.insert(0, sys.argv[1]); import auto_gate; "
                "auto_gate._persist_batch_junit_xmls([sys.argv[2]], sys.argv[3], sys.argv[4], sys.argv[5], "
                "junit_cache_dir=sys.argv[6], junit_cache_max_entries=int(sys.argv[7]))"
            )
            procs = []
            for tc in suites:
                procs.append(subprocess.Popen(
                    [sys.executable, "-c", worker_code, TOOLS_DIR, tc, xml_dir, "ATT-10405", sha, cache_dir, "10"],
                    stdout=subprocess.PIPE,
                    stderr=subprocess.PIPE,
                    text=True,
                ))
            for p in procs:
                out, err = p.communicate(timeout=30)
                self.assertEqual(p.returncode, 0, f"Worker failed: {out} {err}")

            self.assertTrue(os.path.isfile(os.path.join(cache_dir, auto_gate.JUNIT_CACHE_LOCK_FILENAME)))
            meta = auto_gate._load_junit_cache_meta(os.path.join(cache_dir, "ATT-10405", short_sha))
            self.assertIsNotNone(meta)
            self.assertEqual(sorted(meta["suites"].keys()), sorted(suites))

            # Concurrent cross-ticket writes with max_entries=3 never over-prune or crash
            procs2 = []
            for k in ("ATT-C1", "ATT-C2", "ATT-C3", "ATT-C4", "ATT-C5"):
                procs2.append(subprocess.Popen(
                    [sys.executable, "-c", worker_code, TOOLS_DIR, suites[0], xml_dir, k, sha, cache_dir, "3"],
                    stdout=subprocess.PIPE,
                    stderr=subprocess.PIPE,
                    text=True,
                ))
            for p in procs2:
                out, err = p.communicate(timeout=30)
                self.assertEqual(p.returncode, 0, f"Prune worker failed: {out} {err}")

            remaining_entries = [
                os.path.join(cache_dir, kd, sd)
                for kd in os.listdir(cache_dir)
                if os.path.isdir(os.path.join(cache_dir, kd))
                for sd in os.listdir(os.path.join(cache_dir, kd))
                if os.path.isdir(os.path.join(cache_dir, kd, sd))
            ]
            self.assertEqual(len(remaining_entries), 3)

            # _prune_junit_cache tolerates FileNotFoundError if a key_dir vanishes mid-scan
            vanishing_dir = os.path.join(cache_dir, "ATT-VANISH")
            os.makedirs(os.path.join(vanishing_dir, short_sha), exist_ok=True)
            real_listdir = os.listdir

            def flaky_listdir(path):
                if os.path.abspath(path) == os.path.abspath(vanishing_dir):
                    raise FileNotFoundError(path)
                return real_listdir(path)

            with patch("auto_gate.os.listdir", side_effect=flaky_listdir):
                pruned = auto_gate._prune_junit_cache(cache_dir, max_entries=3)
            self.assertIsInstance(pruned, list)

            # _find_reusable_junit_xmls with stage_cache_dir preserves staged copy even if cache entry is later pruned
            stage_dir = os.path.join(tmp, "staged_copy")
            auto_gate._persist_batch_junit_xmls([suites[0]], xml_dir, "ATT-STAGE", sha, junit_cache_dir=cache_dir, junit_cache_max_entries=10)
            reusable, missing, _ = auto_gate._find_reusable_junit_xmls(
                [suites[0]], repo_root=tmp, ticket_key="ATT-STAGE", junit_cache_dir=cache_dir, stage_cache_dir=stage_dir
            )
            self.assertEqual(missing, [])
            shutil.rmtree(os.path.join(cache_dir, "ATT-STAGE"))
            self.assertTrue(os.path.isfile(reusable[suites[0]]))
            self.assertTrue(reusable[suites[0]].startswith(stage_dir))

    @tst("TST-PRO-157.2")
    def test_tst_pro_157_2_dirty_android_tree_skips_cache_persistence_while_non_android_dirty_persists(self):
        """ATT-10405 Stage 6 Bounce 2: Dirty Android build inputs must NOT poison <cache>/<KEY>/<SHA>/, whereas dirty docs/**/*.md still persists."""
        with tempfile.TemporaryDirectory() as tmp, tempfile.TemporaryDirectory() as cache_dir:
            src_dir = os.path.join(tmp, "app", "src", "main", "java", "com", "example")
            docs_dir = os.path.join(tmp, "docs", "engineering", "tickets")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(src_dir, exist_ok=True)
            os.makedirs(docs_dir, exist_ok=True)
            os.makedirs(xml_dir, exist_ok=True)

            src_file = os.path.join(src_dir, "CleanGuard.kt")
            with open(src_file, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass CleanGuard { fun v() = 1 }\n")

            def git(*args):
                return subprocess.run(["git", "-C", tmp, *args], check=True, capture_output=True, text=True)

            git("init")
            git("config", "user.email", "test@example.com")
            git("config", "user.name", "Tester")
            git("add", ".")
            git("commit", "-m", "ATT-10405: clean HEAD")
            head_sha = auto_gate.get_head_sha(repo_root=tmp)
            tc = "com.example.CleanGuardTest"

            def fake_run(cmd, cwd, timeout=900):
                xp = os.path.join(xml_dir, f"TEST-{tc}.xml")
                with open(xp, "w", encoding="utf-8") as xf:
                    xf.write(
                        f'<testsuite name="{tc}" tests="1" failures="0" errors="0">'
                        f'<testcase classname="{tc}" name="ok"/></testsuite>'
                    )
                return 0, "", ""

            # 1. Dirty Android build input -> local stamps update, but persistent cache is NOT written
            with open(src_file, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass CleanGuard { fun v() = 2 }\n")
            with patch("auto_gate._run_cmd", side_effect=fake_run):
                res_dirty = auto_gate.run_android_tests(
                    [tc], repo_root=tmp, ticket_key="ATT-10405", junit_cache_dir=cache_dir
                )
            self.assertTrue(res_dirty["passed"])
            self.assertFalse(os.path.exists(os.path.join(cache_dir, "ATT-10405", head_sha[:12])))
            self.assertEqual(auto_gate._load_junit_freshness_stamps(repo_root=tmp)[tc]["commit_sha"], head_sha)

            # Revert Android edit + delete local XMLs -> clean HEAD must NOT have dirty cache to reuse
            git("checkout", "--", "app/src/main/java/com/example/CleanGuard.kt")
            shutil.rmtree(xml_dir)
            os.makedirs(xml_dir, exist_ok=True)
            col_after_revert = auto_gate.collect_reused_junit_xmls(
                [tc], repo_root=tmp, ticket_key="ATT-10405", junit_cache_dir=cache_dir
            )
            self.assertFalse(col_after_revert["passed"])
            self.assertEqual(col_after_revert["cache_reused_xml_count"], 0)

            # 2. Dirty non-Android file (docs/**/*.md) -> persistent cache writes normally
            with open(os.path.join(docs_dir, "ATT-10405.md"), "w", encoding="utf-8") as df:
                df.write("# Draft notes\n")
            with patch("auto_gate._run_cmd", side_effect=fake_run):
                res_doc = auto_gate.run_android_tests(
                    [tc], repo_root=tmp, ticket_key="ATT-10405", junit_cache_dir=cache_dir
                )
            self.assertTrue(res_doc["passed"])
            self.assertTrue(
                os.path.isfile(os.path.join(cache_dir, "ATT-10405", head_sha[:12], f"TEST-{tc}.xml"))
            )

    @tst("TST-PRO-159.1")
    def test_tst_pro_159_1_fanout_defers_wall_clock_benchmarks_while_keeping_functional_tests(self):
        """ATT-10404 AC-1: Hub fan-out on BANALService.java / UnicycleOdometryEkf.kt defers MeasuredNfrBenchmarkTest and filters only testPerformanceBenchmark_* out of ExtendedRtsOdometrySmootherTest."""
        with tempfile.TemporaryDirectory() as tmp:
            banal_main = os.path.join(tmp, "app", "src", "main", "java", "com", "atrainingtracker", "banalservice")
            odo_main = os.path.join(banal_main, "odometry")
            odo_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "banalservice", "odometry")
            build_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            for d in (banal_main, odo_main, odo_test, build_test, xml_dir):
                os.makedirs(d, exist_ok=True)

            with open(os.path.join(banal_main, "BANALService.java"), "w", encoding="utf-8") as f:
                f.write("package com.atrainingtracker.banalservice;\npublic class BANALService {}\n")
            with open(os.path.join(odo_main, "UnicycleOdometryEkf.kt"), "w", encoding="utf-8") as f:
                f.write("package com.atrainingtracker.banalservice.odometry\nclass UnicycleOdometryEkf\n")
            with open(os.path.join(odo_test, "UnicycleOdometryEkfTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.atrainingtracker.banalservice.odometry\nimport org.junit.Test\nclass UnicycleOdometryEkfTest {\n  @Test fun testStep() {}\n}\n")
            with open(os.path.join(odo_test, "ExtendedRtsOdometrySmootherTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.atrainingtracker.banalservice.odometry\n"
                    "import org.junit.Test\n"
                    "class ExtendedRtsOdometrySmootherTest {\n"
                    "  private val ekf = UnicycleOdometryEkf()\n"
                    "  @Test\n"
                    "  fun testCurvedTunnelOutageReplay_eliminatesExitStepDiscontinuity() {}\n"
                    "  @Test(timeout = 3000)\n"
                    "  fun testPerformanceBenchmark_14400Samples_executesUnder100Ms() {}\n"
                    "  @Test\n"
                    '  @Tst("TST-FIL-070.3")\n'
                    "  fun testErtsStaleHeldWheelStopRejection() {}\n"
                    '  @Tst("TST-FIL-070.3") @Test fun testSingleLineMultiAnnotation() {}\n'
                    "}\n"
                )
            with open(os.path.join(build_test, "MeasuredNfrBenchmarkTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.atrainingtracker.trainingtracker.build\n"
                    "import com.atrainingtracker.banalservice.BANALService\n"
                    "import com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf\n"
                    "import org.junit.Test\n"
                    "class MeasuredNfrBenchmarkTest {\n"
                    "  private val s = BANALService()\n"
                    "  private val ekf = UnicycleOdometryEkf()\n"
                    "  @Test fun testNfr003_periodicTickLatency_measuredBelow50Ms() {}\n"
                    "}\n"
                )

            measured_fqcn = "com.atrainingtracker.trainingtracker.build.MeasuredNfrBenchmarkTest"
            erts_fqcn = "com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmootherTest"

            # 1. BANALService.java edit -> MeasuredNfrBenchmarkTest deferred out of fan-out;
            # ExtendedRtsOdometrySmootherTest (in banalservice.odometry subpackage) stays active with functional methods only
            sel_banal = auto_gate.select_dependent_tests(
                ["app/src/main/java/com/atrainingtracker/banalservice/BANALService.java"],
                repo_root=tmp,
            )
            self.assertNotIn(measured_fqcn, sel_banal["android_tests"])
            self.assertIn(measured_fqcn, sel_banal["deferred_suites"])
            self.assertIn(measured_fqcn, sel_banal["deferred_wall_clock_benchmarks"])
            self.assertIn(erts_fqcn, sel_banal["android_tests"])
            self.assertIn(
                f"{erts_fqcn}#testPerformanceBenchmark_14400Samples_executesUnder100Ms",
                sel_banal["deferred_wall_clock_benchmarks"],
            )
            self.assertEqual(sel_banal["deferred_wall_clock_benchmark_count"], 2)

            # 2. UnicycleOdometryEkf.kt edit -> MeasuredNfrBenchmarkTest deferred, ExtendedRtsOdometrySmootherTest active with functional methods only
            sel_ekf = auto_gate.select_dependent_tests(
                ["app/src/main/java/com/atrainingtracker/banalservice/odometry/UnicycleOdometryEkf.kt"],
                repo_root=tmp,
            )
            self.assertNotIn(measured_fqcn, sel_ekf["android_tests"])
            self.assertIn(measured_fqcn, sel_ekf["deferred_suites"])
            self.assertIn(erts_fqcn, sel_ekf["android_tests"])
            self.assertNotIn(erts_fqcn, sel_ekf["deferred_suites"])
            self.assertEqual(
                sel_ekf["deferred_wall_clock_benchmarks"],
                [
                    f"{erts_fqcn}#testPerformanceBenchmark_14400Samples_executesUnder100Ms",
                    measured_fqcn,
                ],
            )

            recorded_cmds = []

            def fake_gradle(cmd, cwd, timeout=900):
                recorded_cmds.append(list(cmd))
                for tc in sel_ekf["android_tests"]:
                    with open(os.path.join(xml_dir, f"TEST-{tc}.xml"), "w", encoding="utf-8") as xf:
                        xf.write(
                            f'<testsuite name="{tc}" tests="2" failures="0" errors="0">'
                            f'<testcase classname="{tc}" name="ok"/></testsuite>'
                        )
                return 0, "", ""

            with patch("auto_gate._run_cmd", side_effect=fake_gradle):
                and_res = auto_gate.run_android_tests(
                    sel_ekf["android_tests"],
                    repo_root=tmp,
                    deferred_benchmark_methods=sel_ekf["deferred_benchmark_methods_by_suite"],
                )
            self.assertTrue(and_res["passed"])
            self.assertEqual(len(recorded_cmds), 1)
            cmd = recorded_cmds[0]
            self.assertIn(f"{erts_fqcn}.testCurvedTunnelOutageReplay_eliminatesExitStepDiscontinuity", cmd)
            self.assertIn(f"{erts_fqcn}.testErtsStaleHeldWheelStopRejection", cmd)
            self.assertIn(f"{erts_fqcn}.testSingleLineMultiAnnotation", cmd)
            self.assertNotIn(f"{erts_fqcn}.testPerformanceBenchmark_14400Samples_executesUnder100Ms", cmd)
            self.assertNotIn(erts_fqcn, cmd)
            self.assertNotIn(measured_fqcn, cmd)

            # 3. Live REPO_ROOT verification on BANALService.java & UnicycleOdometryEkf.kt
            live_banal = auto_gate.select_dependent_tests(
                ["app/src/main/java/com/atrainingtracker/banalservice/BANALService.java"],
                repo_root=REPO_ROOT,
            )
            self.assertNotIn(measured_fqcn, live_banal["android_tests"])
            self.assertIn(measured_fqcn, live_banal["deferred_suites"])
            self.assertIn(measured_fqcn, live_banal["deferred_wall_clock_benchmarks"])

            live_ekf = auto_gate.select_dependent_tests(
                ["app/src/main/java/com/atrainingtracker/banalservice/odometry/UnicycleOdometryEkf.kt"],
                repo_root=REPO_ROOT,
            )
            self.assertNotIn(measured_fqcn, live_ekf["android_tests"])
            self.assertIn(measured_fqcn, live_ekf["deferred_suites"])
            self.assertIn(erts_fqcn, live_ekf["android_tests"])
            live_filters = auto_gate.resolve_gradle_test_filters(
                [erts_fqcn],
                deferred_benchmark_methods=live_ekf["deferred_benchmark_methods_by_suite"],
                repo_root=REPO_ROOT,
            )
            self.assertGreaterEqual(len(live_filters), 20)
            self.assertFalse(any("testPerformanceBenchmark" in flt for flt in live_filters))

    @tst("TST-PRO-159.2")
    def test_tst_pro_159_2_direct_edit_override_preserves_benchmark_execution(self):
        """ATT-10404 AC-2: Direct modifications to MeasuredNfrBenchmarkTest.kt or ExtendedRtsOdometrySmootherTest.kt are NEVER deferred."""
        measured_fqcn = "com.atrainingtracker.trainingtracker.build.MeasuredNfrBenchmarkTest"
        erts_fqcn = "com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmootherTest"

        sel_measured = auto_gate.select_dependent_tests(
            [
                "app/src/main/java/com/atrainingtracker/banalservice/BANALService.java",
                "app/src/test/java/com/atrainingtracker/trainingtracker/build/MeasuredNfrBenchmarkTest.kt",
            ],
            repo_root=REPO_ROOT,
        )
        self.assertIn(measured_fqcn, sel_measured["android_tests"])
        self.assertNotIn(measured_fqcn, sel_measured["deferred_suites"])
        self.assertNotIn(measured_fqcn, sel_measured["deferred_wall_clock_benchmarks"])

        sel_erts = auto_gate.select_dependent_tests(
            [
                "app/src/main/java/com/atrainingtracker/banalservice/odometry/UnicycleOdometryEkf.kt",
                "app/src/test/java/com/atrainingtracker/banalservice/odometry/ExtendedRtsOdometrySmootherTest.kt",
            ],
            repo_root=REPO_ROOT,
        )
        self.assertIn(erts_fqcn, sel_erts["android_tests"])
        self.assertNotIn(erts_fqcn, sel_erts["deferred_benchmark_methods_by_suite"])
        self.assertNotIn(
            f"{erts_fqcn}#testPerformanceBenchmark_14400Samples_executesUnder100Ms",
            sel_erts["deferred_wall_clock_benchmarks"],
        )
        # Unmodified MeasuredNfrBenchmarkTest is still deferred while directly-edited ExtendedRtsOdometrySmootherTest runs in full
        self.assertIn(measured_fqcn, sel_erts["deferred_wall_clock_benchmarks"])
        filters_erts = auto_gate.resolve_gradle_test_filters(
            [erts_fqcn],
            deferred_benchmark_methods=sel_erts["deferred_benchmark_methods_by_suite"],
            repo_root=REPO_ROOT,
        )
        self.assertEqual(filters_erts, [erts_fqcn])

        # Verify run_android_tests() invokes the full suite directly on direct-edit override
        with tempfile.TemporaryDirectory() as tmp:
            odo_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "banalservice", "odometry")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(odo_test, exist_ok=True)
            os.makedirs(xml_dir, exist_ok=True)
            with open(os.path.join(odo_test, "ExtendedRtsOdometrySmootherTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.atrainingtracker.banalservice.odometry\n"
                    "import org.junit.Test\n"
                    "class ExtendedRtsOdometrySmootherTest {\n"
                    "  @Test fun testFunctional() {}\n"
                    "  @Test fun testPerformanceBenchmark_14400Samples_executesUnder100Ms() {}\n"
                    "}\n"
                )
            sel_tmp_direct = auto_gate.select_dependent_tests(
                ["app/src/test/java/com/atrainingtracker/banalservice/odometry/ExtendedRtsOdometrySmootherTest.kt"],
                repo_root=tmp,
            )
            self.assertEqual(sel_tmp_direct["deferred_benchmark_methods_by_suite"], {})
            direct_cmds = []

            def fake_direct_gradle(cmd, cwd, timeout=900):
                direct_cmds.append(list(cmd))
                with open(os.path.join(xml_dir, f"TEST-{erts_fqcn}.xml"), "w", encoding="utf-8") as xf:
                    xf.write(
                        f'<testsuite name="{erts_fqcn}" tests="2" failures="0" errors="0">'
                        f'<testcase classname="{erts_fqcn}" name="testFunctional"/>'
                        f'<testcase classname="{erts_fqcn}" name="testPerformanceBenchmark_14400Samples_executesUnder100Ms"/>'
                        f"</testsuite>"
                    )
                return 0, "", ""

            with patch("auto_gate._run_cmd", side_effect=fake_direct_gradle):
                and_res = auto_gate.run_android_tests(
                    sel_tmp_direct["android_tests"],
                    repo_root=tmp,
                    deferred_benchmark_methods=sel_tmp_direct["deferred_benchmark_methods_by_suite"],
                )
            self.assertTrue(and_res["passed"])
            self.assertEqual(len(direct_cmds), 1)
            self.assertEqual(direct_cmds[0], ["./gradlew", ":app:testDebugUnitTest", "--rerun", "--tests", erts_fqcn])

    @tst("TST-PRO-159.2")
    def test_tst_pro_159_2_partial_cached_and_local_xml_rejected_when_benchmark_required(self):
        """ATT-10404 Stage 6 Bounce 1: Partial 26-test deferred XML in cache or local test-results is rejected when benchmark is required, and partial deferred runs never overwrite a complete cached XML."""
        with tempfile.TemporaryDirectory() as tmp, tempfile.TemporaryDirectory() as cache_dir:
            odo_main = os.path.join(tmp, "app", "src", "main", "java", "com", "atrainingtracker", "banalservice", "odometry")
            odo_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "banalservice", "odometry")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            ticket_dir = os.path.join(tmp, "docs", "engineering", "tickets")
            for d in (odo_main, odo_test, xml_dir, ticket_dir):
                os.makedirs(d, exist_ok=True)
            with open(os.path.join(ticket_dir, "ATT-10404.md"), "w", encoding="utf-8") as f:
                f.write("# ATT-10404\n\n## 5. Verification\n")
            with open(os.path.join(odo_main, "UnicycleOdometryEkf.kt"), "w", encoding="utf-8") as f:
                f.write("package com.atrainingtracker.banalservice.odometry\nclass UnicycleOdometryEkf\n")
            with open(os.path.join(odo_test, "ExtendedRtsOdometrySmootherTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.atrainingtracker.banalservice.odometry\n"
                    "import org.junit.Test\n"
                    "class ExtendedRtsOdometrySmootherTest {\n"
                    "  private val ekf = UnicycleOdometryEkf()\n"
                    "  @Test fun testFunctional() {}\n"
                    "  @Test fun testPerformanceBenchmark_14400Samples_executesUnder100Ms() {}\n"
                    "}\n"
                )

            def git(*args):
                return subprocess.run(["git", "-C", tmp, *args], check=True, capture_output=True, text=True)

            git("init")
            git("config", "user.email", "test@example.com")
            git("config", "user.name", "Tester")
            git("add", ".")
            git("commit", "-m", "ATT-10404: initial commit")
            head_sha = auto_gate.get_head_sha(repo_root=tmp)

            erts_fqcn = "com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmootherTest"
            bench_method = "testPerformanceBenchmark_14400Samples_executesUnder100Ms"
            gradle_cmds = []

            def fake_gradle(cmd, cwd, timeout=900):
                gradle_cmds.append(list(cmd))
                tests = [cmd[i + 1] for i, tok in enumerate(cmd) if tok == "--tests"]
                run_full = erts_fqcn in tests
                cases = (
                    f'<testcase classname="{erts_fqcn}" name="testFunctional"/>'
                    + (f'<testcase classname="{erts_fqcn}" name="{bench_method}"/>' if run_full else "")
                )
                count = 2 if run_full else 1
                with open(os.path.join(xml_dir, f"TEST-{erts_fqcn}.xml"), "w", encoding="utf-8") as xf:
                    xf.write(f'<testsuite name="{erts_fqcn}" tests="{count}" failures="0" errors="0">{cases}</testsuite>')
                return 0, "", ""

            # 1. Default deferred run writes & caches partial XML (functional only, missing bench_method)
            sel_def = auto_gate.select_dependent_tests(
                ["app/src/main/java/com/atrainingtracker/banalservice/odometry/UnicycleOdometryEkf.kt"],
                repo_root=tmp,
                defer_wall_clock_benchmarks=True,
            )
            with patch("auto_gate._run_cmd", side_effect=fake_gradle):
                r1 = auto_gate.run_android_tests(
                    sel_def["android_tests"],
                    repo_root=tmp,
                    ticket_key="ATT-10404",
                    junit_cache_dir=cache_dir,
                    deferred_benchmark_methods=sel_def["deferred_benchmark_methods_by_suite"],
                )
            self.assertTrue(r1["passed"])
            self.assertEqual(r1["ran"], 1)
            self.assertEqual(len(gradle_cmds), 1)
            cache_xml_path = os.path.join(cache_dir, "ATT-10404", head_sha[:12], f"TEST-{erts_fqcn}.xml")
            self.assertTrue(os.path.isfile(cache_xml_path))

            # 2a. --skip-tests --reuse-junit-xmls --include-wall-clock-benchmarks (collect_reused_junit_xmls & run_automated_gates) MUST reject partial XML
            col_full = auto_gate.collect_reused_junit_xmls(
                [erts_fqcn],
                repo_root=tmp,
                ticket_key="ATT-10404",
                junit_cache_dir=cache_dir,
                deferred_benchmark_methods=None,
            )
            self.assertFalse(col_full["passed"])
            self.assertEqual(col_full["reused_xml_count"], 0)
            self.assertIn("missing required wall-clock benchmark method(s)", col_full["stale_reasons"].get(erts_fqcn, ""))

            with patch("auto_gate._run_cmd", side_effect=fake_gradle):
                gate_skip_full = auto_gate.run_automated_gates(
                    ticket_key="ATT-10404",
                    tier="tier-b",
                    repo_root=tmp,
                    changed_files=["app/src/main/java/com/atrainingtracker/banalservice/odometry/UnicycleOdometryEkf.kt"],
                    run_tests=False,
                    reuse_junit_xmls=True,
                    run_detekt=False,
                    defer_wall_clock_benchmarks=False,
                    junit_cache_dir=cache_dir,
                )
            self.assertEqual(gate_skip_full["verdict"], "FAIL")

            # 2b. run_android_tests(..., reuse_junit_xmls=True) with defer_wall_clock_benchmarks=False MUST reject partial cached+local XML and run full suite via Gradle
            with patch("auto_gate._run_cmd", side_effect=fake_gradle):
                r2 = auto_gate.run_android_tests(
                    [erts_fqcn],
                    repo_root=tmp,
                    reuse_junit_xmls=True,
                    ticket_key="ATT-10404",
                    junit_cache_dir=cache_dir,
                    deferred_benchmark_methods=None,
                )
            self.assertTrue(r2["passed"])
            self.assertEqual(r2["batches_executed"], 1)
            self.assertEqual(r2["cache_reused_xml_count"], 0)
            self.assertEqual(r2["ran"], 2)
            self.assertIn("missing required wall-clock benchmark method(s)", r2["stale_reasons"].get(erts_fqcn, ""))
            self.assertEqual(gradle_cmds[-1], ["./gradlew", ":app:testDebugUnitTest", "--rerun", "--tests", erts_fqcn])

            # 3. Subsequent deferred run (without reuse) must NOT overwrite the complete 2-test cached XML with a partial 1-test XML
            with patch("auto_gate._run_cmd", side_effect=fake_gradle):
                r3 = auto_gate.run_android_tests(
                    [erts_fqcn],
                    repo_root=tmp,
                    reuse_junit_xmls=False,
                    ticket_key="ATT-10404",
                    junit_cache_dir=cache_dir,
                    deferred_benchmark_methods=sel_def["deferred_benchmark_methods_by_suite"],
                )
            self.assertTrue(r3["passed"])
            self.assertEqual(r3["ran"], 1)
            cached_parsed = auto_gate._parse_single_junit_xml(cache_xml_path)
            self.assertEqual(cached_parsed["total"], 2)
            self.assertIn(bench_method, cached_parsed["testcase_names"])

    @tst("TST-PRO-159.3")
    def test_tst_pro_159_3_transparent_evidence_bundle_gate_report_and_tier2_preservation(self):
        """ATT-10404 AC-3: evidence_summary.json & gate report record deferred_suites and deferred_wall_clock_benchmarks; --include-wall-clock-benchmarks & Tier-2/Weekly NFR suites remain intact."""
        with tempfile.TemporaryDirectory() as tmp:
            odo_main = os.path.join(tmp, "app", "src", "main", "java", "com", "atrainingtracker", "banalservice", "odometry")
            odo_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "banalservice", "odometry")
            build_test = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build")
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            ticket_dir = os.path.join(tmp, "docs", "engineering", "tickets")
            for d in (odo_main, odo_test, build_test, xml_dir, ticket_dir):
                os.makedirs(d, exist_ok=True)
            with open(os.path.join(ticket_dir, "ATT-10404.md"), "w", encoding="utf-8") as f:
                f.write("# ATT-10404\n\n## 5. Verification\n")
            with open(os.path.join(odo_main, "UnicycleOdometryEkf.kt"), "w", encoding="utf-8") as f:
                f.write("package com.atrainingtracker.banalservice.odometry\nclass UnicycleOdometryEkf\n")
            with open(os.path.join(odo_test, "ExtendedRtsOdometrySmootherTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.atrainingtracker.banalservice.odometry\n"
                    "import org.junit.Test\n"
                    "class ExtendedRtsOdometrySmootherTest {\n"
                    "  private val ekf = UnicycleOdometryEkf()\n"
                    "  @Test fun testFunctional() {}\n"
                    "  @Test fun testPerformanceBenchmark_14400Samples_executesUnder100Ms() {}\n"
                    "}\n"
                )
            with open(os.path.join(build_test, "MeasuredNfrBenchmarkTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.atrainingtracker.trainingtracker.build\n"
                    "import com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf\n"
                    "import org.junit.Test\n"
                    "class MeasuredNfrBenchmarkTest {\n"
                    "  private val ekf = UnicycleOdometryEkf()\n"
                    "  @Test fun testNfr003() {}\n"
                    "}\n"
                )

            measured_fqcn = "com.atrainingtracker.trainingtracker.build.MeasuredNfrBenchmarkTest"
            erts_fqcn = "com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmootherTest"

            def fake_gradle(cmd, cwd, timeout=900):
                for tc in (erts_fqcn, measured_fqcn):
                    with open(os.path.join(xml_dir, f"TEST-{tc}.xml"), "w", encoding="utf-8") as xf:
                        xf.write(
                            f'<testsuite name="{tc}" tests="1" failures="0" errors="0">'
                            f'<testcase classname="{tc}" name="ok"/></testsuite>'
                        )
                return 0, "", ""

            with patch("auto_gate._run_cmd", side_effect=fake_gradle), patch("auto_gate.get_head_sha", return_value="cafe1234beef"), patch("auto_gate.run_detekt_check", return_value={"passed": True, "skipped": False, "modified_kt_files": [], "findings": [], "ignored_unmodified_findings": 0, "details": "Detekt clean."}):
                res = auto_gate.run_automated_gates(
                    ticket_key="ATT-10404",
                    tier="tier-b",
                    repo_root=tmp,
                    changed_files=["app/src/main/java/com/atrainingtracker/banalservice/odometry/UnicycleOdometryEkf.kt"],
                    run_detekt=True,
                    write_bundle=True,
                )
            self.assertEqual(res["verdict"], "PASS", res)
            self.assertIn(measured_fqcn, res["deferred_suites"])
            self.assertEqual(res["deferred_wall_clock_benchmark_count"], 2)
            self.assertIn(measured_fqcn, res["deferred_wall_clock_benchmarks"])
            self.assertIn(
                f"{erts_fqcn}#testPerformanceBenchmark_14400Samples_executesUnder100Ms",
                res["deferred_wall_clock_benchmarks"],
            )

            b_ok, bundle_rel, _ = auto_gate.build_evidence_bundle(res, repo_root=tmp)
            self.assertTrue(b_ok)
            with open(os.path.join(tmp, bundle_rel, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es = json.load(sf)
            self.assertIn(measured_fqcn, es["deferred_suites"])
            self.assertEqual(es["deferred_wall_clock_benchmark_count"], 2)
            self.assertEqual(es["deferred_wall_clock_benchmarks"], res["deferred_wall_clock_benchmarks"])
            self.assertIs(es["defer_wall_clock_benchmarks"], True)

            md = auto_gate.render_gate_report_markdown(res, bundle_rel_dir=bundle_rel)
            self.assertIn("Wall-Clock NFR Benchmark Deferral (ATT-10404)", md)
            self.assertIn(measured_fqcn, md)
            self.assertIn("testPerformanceBenchmark_14400Samples_executesUnder100Ms", md)

            # Opt-out flag / parameter preserves full benchmark execution
            sel_full = auto_gate.select_dependent_tests(
                ["app/src/main/java/com/atrainingtracker/banalservice/odometry/UnicycleOdometryEkf.kt"],
                repo_root=tmp,
                defer_wall_clock_benchmarks=False,
            )
            self.assertIn(measured_fqcn, sel_full["android_tests"])
            self.assertEqual(sel_full["deferred_wall_clock_benchmarks"], [])

        # CLI --include-wall-clock-benchmarks forwarding
        fake_pass = {
            "schema_version": "2.0.0",
            "ticket_key": "ATT-10404",
            "risk_tier": "tier-b",
            "commit_sha": "deadbeef1234",
            "run_started_utc": "2026-12-10T11:00:00+00:00",
            "ui_touching": False,
            "checks": [],
            "verdict": "PASS",
            "failing_tests": [],
        }
        with patch("auto_gate.run_automated_gates", return_value=fake_pass) as mock_gates:
            rc = auto_gate.main(["--ticket", "ATT-10404", "--tier", "tier-b", "--include-wall-clock-benchmarks"])
        self.assertEqual(rc, 0)
        self.assertIs(mock_gates.call_args.kwargs["defer_wall_clock_benchmarks"], False)

        # Tier-2 & Weekly NFR benchmark files remain untouched with original assertions
        measured_path = os.path.join(
            REPO_ROOT, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build", "MeasuredNfrBenchmarkTest.kt"
        )
        erts_path = os.path.join(
            REPO_ROOT, "app", "src", "test", "java", "com", "atrainingtracker", "banalservice", "odometry", "ExtendedRtsOdometrySmootherTest.kt"
        )
        with open(measured_path, "r", encoding="utf-8") as mf:
            self.assertIn("testNfr003_periodicTickLatency_measuredBelow50Ms", mf.read())
        with open(erts_path, "r", encoding="utf-8") as ef:
            self.assertIn("testPerformanceBenchmark_14400Samples_executesUnder100Ms", ef.read())

    @tst("TST-PRO-161.2")
    def test_tst_pro_161_2_auto_gate_runs_requirement_quality_check_on_req_diffs(self):
        """ATT-9522 / REQ-PRO-161.2: auto_gate runs --check-req-quality when docs/requirements/ changes and blocks FAIL verdicts."""
        with tempfile.TemporaryDirectory() as tmp:
            tools_dir = os.path.join(tmp, "tools")
            tickets_dir = os.path.join(tmp, "docs", "engineering", "tickets")
            req_dir = os.path.join(tmp, "docs", "requirements")
            os.makedirs(tools_dir, exist_ok=True)
            os.makedirs(tickets_dir, exist_ok=True)
            os.makedirs(req_dir, exist_ok=True)
            # Create stub verify_requirement_governance.py so auto_gate sees it exists
            with open(os.path.join(tools_dir, "verify_requirement_governance.py"), "w", encoding="utf-8") as fh:
                fh.write("# stub\n")
            with open(os.path.join(tickets_dir, "ATT-9522.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "# ATT-9522\n## 1. Problem\nx\n## 2. Decision\nx\n## 3. REQ / TST Delta\nx\n"
                    "## 4. Implementation Plan\nx\n## 5. Verification & Evidence\nx\n"
                )

            invoked_cmds = []

            def fake_run_pass(cmd, cwd=None, timeout=120):
                invoked_cmds.append(list(cmd))
                if "--check-req-quality" in cmd:
                    return 0, "PASS: Requirement quality check (REQ-PRO-161 / Q1-Q5) passed for 1 new/modified requirement(s).\n", ""
                return 0, "PASS: Zero Git conflict markers detected.\n", ""

            with patch("auto_gate._run_cmd", side_effect=fake_run_pass):
                res_pass = auto_gate.run_automated_gates(
                    ticket_key="ATT-9522",
                    tier="tier-b",
                    base_ref="sprint/test_base",
                    repo_root=tmp,
                    changed_files=["docs/requirements/req_tracking_cockpit_part2.md", "docs/engineering/tickets/ATT-9522.md"],
                    run_tests=False,
                    jira_tier="tier-b",
                )
            self.assertEqual(res_pass["verdict"], "PASS", f"Expected PASS: {res_pass['checks']}")
            q_checks = [c for c in res_pass["checks"] if c["name"] == "requirement_quality"]
            self.assertEqual(len(q_checks), 1)
            self.assertTrue(q_checks[0]["passed"])
            self.assertTrue(
                any("--check-req-quality" in cmd and "--base-ref" in cmd and "sprint/test_base" in cmd for cmd in invoked_cmds)
            )

            # Failure in --check-req-quality blocks auto_gate PASS verdict
            def fake_run_fail(cmd, cwd=None, timeout=120):
                if "--check-req-quality" in cmd:
                    return 1, "", "ERROR (req_sample.md): Q2 [REQ-TRK-999]: Un-subdivided requirement bundles 3 'SHALL' clauses.\n"
                return 0, "PASS: Zero Git conflict markers detected.\n", ""

            with patch("auto_gate._run_cmd", side_effect=fake_run_fail):
                res_fail = auto_gate.run_automated_gates(
                    ticket_key="ATT-9522",
                    tier="tier-b",
                    base_ref="sprint/test_base",
                    repo_root=tmp,
                    changed_files=["docs/requirements/req_sample.md", "docs/engineering/tickets/ATT-9522.md"],
                    run_tests=False,
                    jira_tier="tier-b",
                )
            self.assertEqual(res_fail["verdict"], "FAIL")
            q_fail = [c for c in res_fail["checks"] if c["name"] == "requirement_quality"]
            self.assertEqual(len(q_fail), 1)
            self.assertFalse(q_fail[0]["passed"])
            self.assertIn("Q2 [REQ-TRK-999]", q_fail[0]["details"])

            # Non-requirement diffs do not invoke --check-req-quality
            invoked_cmds.clear()
            with patch("auto_gate._run_cmd", side_effect=fake_run_pass):
                res_no_req = auto_gate.run_automated_gates(
                    ticket_key="ATT-9522",
                    tier="tier-b",
                    base_ref="sprint/test_base",
                    repo_root=tmp,
                    changed_files=["docs/engineering/tickets/ATT-9522.md"],
                    run_tests=False,
                    jira_tier="tier-b",
                )
            self.assertEqual(res_no_req["verdict"], "PASS")
            self.assertFalse(any(c["name"] == "requirement_quality" for c in res_no_req["checks"]))
            self.assertFalse(any("--check-req-quality" in cmd for cmd in invoked_cmds))

    @tst("TST-PRO-153.3")
    def test_build_evidence_bundle_stamps_integrated_commit_on_sprint_or_develop_only(self):
        """ATT-10512: build_evidence_bundle stamps integrated_commit on sprint/* or develop, leaving it unset on feature/*."""
        import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.name", "Tester"], cwd=tmp, check=True)
            subprocess.run(["git", "config", "user.email", "tester@example.com"], cwd=tmp, check=True)
            with open(os.path.join(tmp, "README.md"), "w", encoding="utf-8") as f:
                f.write("init\n")
            subprocess.run(["git", "add", "README.md"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-10512: init"], cwd=tmp, check=True, capture_output=True)

            xml_src = os.path.join(tmp, "TEST-com.example.DemoTest.xml")
            with open(xml_src, "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.DemoTest" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                    '<testcase classname="com.example.DemoTest" name="ok"/></testsuite>'
                )

            # 1. On feature/ATT-10512 -> integrated_commit is omitted; commit_sha == feature HEAD
            subprocess.run(["git", "checkout", "-b", "feature/ATT-10512"], cwd=tmp, check=True, capture_output=True)
            with open(os.path.join(tmp, "feat.txt"), "w", encoding="utf-8") as f:
                f.write("feat\n")
            subprocess.run(["git", "add", "feat.txt"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-10512: feat commit"], cwd=tmp, check=True, capture_output=True)
            feat_sha = auto_gate.get_head_sha(tmp)

            res_feat = {
                "ticket_key": "ATT-10512",
                "risk_tier": "tier-b",
                "commit_sha": feat_sha,
                "run_started_utc": "2026-12-13T16:00:00+00:00",
                "ui_touching": False,
                "verdict": "PASS",
                "android_xml_files": [xml_src],
                "android_test_summary": {"passed": True, "ran": 1},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [],
            }
            ok_f, rel_f, msgs_f = auto_gate.build_evidence_bundle(res_feat, repo_root=tmp)
            self.assertTrue(ok_f, msgs_f)
            with open(os.path.join(tmp, rel_f, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es_f = json.load(sf)
            with open(os.path.join(tmp, rel_f, "manifest.json"), "r", encoding="utf-8") as mf:
                man_f = json.load(mf)
            self.assertNotIn("integrated_commit", es_f)
            self.assertNotIn("integrated_commit", man_f)
            v_ok_f, v_msgs_f = vrg.verify_ticket_evidence_bundle(
                "ATT-10512", repo_root=tmp, require_provenance=True, require_ancestry=True
            )
            self.assertTrue(v_ok_f, v_msgs_f)

            # 2. On sprint/2026-12-13_02_Spät -> integrated_commit == sprint HEAD
            subprocess.run(["git", "checkout", "-b", "sprint/2026-12-13_02_Spät", "develop"], cwd=tmp, check=True, capture_output=True)
            sprint_sha = auto_gate.get_head_sha(tmp)
            res_spr = {
                "ticket_key": "ATT-10513",
                "risk_tier": "tier-b",
                "commit_sha": sprint_sha,
                "run_started_utc": "2026-12-13T16:05:00+00:00",
                "ui_touching": False,
                "verdict": "PASS",
                "android_xml_files": [xml_src],
                "android_test_summary": {"passed": True, "ran": 1},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [],
            }
            ok_s, rel_s, msgs_s = auto_gate.build_evidence_bundle(res_spr, repo_root=tmp)
            self.assertTrue(ok_s, msgs_s)
            with open(os.path.join(tmp, rel_s, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es_s = json.load(sf)
            with open(os.path.join(tmp, rel_s, "manifest.json"), "r", encoding="utf-8") as mf:
                man_s = json.load(mf)
            self.assertEqual(es_s["integrated_commit"], sprint_sha)
            self.assertEqual(man_s["integrated_commit"], sprint_sha)
            v_ok_s, v_msgs_s = vrg.verify_ticket_evidence_bundle(
                "ATT-10513", repo_root=tmp, require_provenance=True, require_ancestry=True
            )
            self.assertTrue(v_ok_s, v_msgs_s)


class TestAutoGateDiffTestCompleteness(unittest.TestCase):
    """ATT-10504 (REQ-PRO-167 / TST-PRO-167): Diff-added/modified *Test*.kt completeness & multi-XML tests."""

    def setUp(self):
        self._orig_junit_cache_dir = os.environ.get(auto_gate.JUNIT_CACHE_DIR_ENV)
        self._orig_junit_cache_max = os.environ.get(auto_gate.JUNIT_CACHE_MAX_ENTRIES_ENV)
        self._junit_cache_tmp = tempfile.TemporaryDirectory()
        os.environ[auto_gate.JUNIT_CACHE_DIR_ENV] = self._junit_cache_tmp.name

    def tearDown(self):
        if self._orig_junit_cache_dir is None:
            os.environ.pop(auto_gate.JUNIT_CACHE_DIR_ENV, None)
        else:
            os.environ[auto_gate.JUNIT_CACHE_DIR_ENV] = self._orig_junit_cache_dir
        if self._orig_junit_cache_max is None:
            os.environ.pop(auto_gate.JUNIT_CACHE_MAX_ENTRIES_ENV, None)
        else:
            os.environ[auto_gate.JUNIT_CACHE_MAX_ENTRIES_ENV] = self._orig_junit_cache_max
        self._junit_cache_tmp.cleanup()

    @tst("TST-PRO-167.2")
    def test_diff_test_completeness_gate_and_bundle_enforced_in_auto_gate(self):
        """ATT-10504 / Q50-05: Missing or zero-executed diff-added/modified *Test*.kt suites FAIL both run_automated_gates and build_evidence_bundle."""
        with tempfile.TemporaryDirectory() as tmp:
            pkg_dir = os.path.join(tmp, "app", "src", "test", "java", "com", "example")
            os.makedirs(pkg_dir, exist_ok=True)
            primary_kt = os.path.join(pkg_dir, "PrimaryFeatureTest.kt")
            with open(primary_kt, "w", encoding="utf-8") as f:
                f.write(
                    "package com.example\n"
                    "import org.junit.Test\n"
                    "class PrimaryFeatureTest {\n"
                    "    @Test fun works() {}\n"
                    "}\n"
                )

            results_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(results_dir, exist_ok=True)

            # 1. Missing XML for diff-added runnable test class -> gate MUST fail even when Gradle returns 0
            with patch("auto_gate.get_head_sha", return_value="112233445566"), \
                 patch("auto_gate._run_cmd", return_value=(0, "BUILD SUCCESSFUL", "")):
                r_missing = auto_gate.run_automated_gates(
                    ticket_key="ATT-10504",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/PrimaryFeatureTest.kt"],
                    run_detekt=False,
                    run_lint=False,
                )
            self.assertEqual(r_missing["verdict"], "FAIL")
            self.assertIn("com.example.PrimaryFeatureTest", r_missing["required_diff_test_classes"])
            self.assertTrue(
                any(
                    "Missing diff-added/modified runnable test class(es) in junit_summary.json" in msg
                    and "PrimaryFeatureTest" in msg
                    for msg in r_missing["failing_tests"]
                ),
                r_missing,
            )

            # 2. Bundle refusal guard also rejects a forged/incomplete PASS result lacking PrimaryFeatureTest XML
            forged_pass_result = {
                "ticket_key": "ATT-10504",
                "risk_tier": "tier-c",
                "commit_sha": "112233445566",
                "verdict": "PASS",
                "run_started_utc": "2026-12-14T00:30:00+00:00",
                "ui_touching": False,
                "changed_files": ["app/src/test/java/com/example/PrimaryFeatureTest.kt"],
                "required_diff_test_classes": ["com.example.PrimaryFeatureTest"],
                "checks": [],
                "failing_tests": [],
                "android_xml_files": [],
            }
            b_ok_miss, _, b_msgs_miss = auto_gate.build_evidence_bundle(
                forged_pass_result, repo_root=tmp
            )
            self.assertFalse(b_ok_miss)
            self.assertTrue(
                any(
                    "Missing diff-added/modified runnable test class(es) in junit_summary.json" in m
                    for m in b_msgs_miss
                ),
                b_msgs_miss,
            )

            # 3. Present XML with 0 executed tests (all skipped via @Ignore) -> gate MUST fail
            xml_path = os.path.join(results_dir, "TEST-com.example.PrimaryFeatureTest.xml")
            xml_mode = {"content": (
                '<testsuite name="com.example.PrimaryFeatureTest" tests="2" skipped="2" failures="0" errors="0" time="0.01">\n'
                '  <testcase name="a" classname="com.example.PrimaryFeatureTest" time="0.0"><skipped/></testcase>\n'
                '  <testcase name="b" classname="com.example.PrimaryFeatureTest" time="0.0"><skipped/></testcase>\n'
                '</testsuite>\n'
            )}

            def fake_gradle_write_xml(cmd, cwd, timeout=1800):
                os.makedirs(results_dir, exist_ok=True)
                with open(xml_path, "w", encoding="utf-8") as xf:
                    xf.write(xml_mode["content"])
                return 0, "BUILD SUCCESSFUL", ""

            with patch("auto_gate.get_head_sha", return_value="112233445566"), \
                 patch("auto_gate._run_cmd", side_effect=fake_gradle_write_xml):
                r_zero = auto_gate.run_automated_gates(
                    ticket_key="ATT-10504",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/PrimaryFeatureTest.kt"],
                    run_detekt=False,
                    run_lint=False,
                )
            self.assertEqual(r_zero["verdict"], "FAIL")
            self.assertTrue(
                any(
                    "recorded 0 executed tests in junit_summary.json" in msg
                    and "PrimaryFeatureTest" in msg
                    for msg in r_zero["failing_tests"]
                ),
                r_zero,
            )

            # 4. Present XML with >= 1 executed test -> PASS and bundle writes cleanly
            xml_mode["content"] = (
                '<testsuite name="com.example.PrimaryFeatureTest" tests="2" skipped="1" failures="0" errors="0" time="0.05">\n'
                '  <testcase name="works" classname="com.example.PrimaryFeatureTest" time="0.05"/>\n'
                '  <testcase name="later" classname="com.example.PrimaryFeatureTest" time="0.0"><skipped/></testcase>\n'
                '</testsuite>\n'
            )
            with patch("auto_gate.get_head_sha", return_value="112233445566"), \
                 patch("auto_gate._run_cmd", side_effect=fake_gradle_write_xml):
                r_pass = auto_gate.run_automated_gates(
                    ticket_key="ATT-10504",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/test/java/com/example/PrimaryFeatureTest.kt"],
                    run_detekt=False,
                    run_lint=False,
                )
            self.assertEqual(r_pass["verdict"], "PASS", r_pass)
            b_ok_pass, b_rel_pass, b_msgs_pass = auto_gate.build_evidence_bundle(
                r_pass, repo_root=tmp
            )
            self.assertTrue(b_ok_pass, b_msgs_pass)
            with open(os.path.join(tmp, b_rel_pass, "junit_summary.json"), "r", encoding="utf-8") as jf:
                js = json.load(jf)
            suite_names = {s["name"] for s in js["suites"]}
            self.assertIn("com.example.PrimaryFeatureTest", suite_names)

    @tst("TST-PRO-167.2")
    def test_diff_test_exclusions_multiclass_nested_and_untracked_discovery(self):
        """ATT-10504: Verify androidTest/, abstract/helper exclusions, kotlin/ root, multi-class & @Nested XML collection, NFR benchmark deferral, and untracked discovery."""
        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(["git", "init", "-q"], cwd=tmp, check=True)
            subprocess.run(["git", "config", "user.email", "t@example.com"], cwd=tmp, check=True)
            subprocess.run(["git", "config", "user.name", "Tester"], cwd=tmp, check=True)

            unit_dir = os.path.join(tmp, "app", "src", "test", "kotlin", "com", "example", "multi")
            android_test_dir = os.path.join(tmp, "app", "src", "androidTest", "java", "com", "example")
            nfr_dir = os.path.join(tmp, "app", "src", "test", "java", "com", "atrainingtracker", "trainingtracker", "build")
            os.makedirs(unit_dir, exist_ok=True)
            os.makedirs(android_test_dir, exist_ok=True)
            os.makedirs(nfr_dir, exist_ok=True)

            # androidTest file (must be excluded from unit test requirement)
            with open(os.path.join(android_test_dir, "UiFlowAndroidTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example\nimport org.junit.Test\nclass UiFlowAndroidTest { @Test fun ui() {} }\n")

            # Helper-only file without @Test (must be excluded)
            with open(os.path.join(unit_dir, "MorningUiTestHelpers.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example.multi\nclass MorningUiTestHelpers { fun helper() = 1 }\n")

            # Abstract base class even with @Test (must be excluded)
            with open(os.path.join(unit_dir, "AbstractBaseTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example.multi\n"
                    "import org.junit.Test\n"
                    "abstract class AbstractBaseTest { @Test fun inheritedCase() {} }\n"
                )

            # Multi-class file + private helper + @Nested inner classes
            with open(os.path.join(unit_dir, "MultiAndNestedTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example.multi\n"
                    "import org.junit.Test\n"
                    "import org.junit.jupiter.api.Nested\n"
                    "class HelperOnlyInSameFile { fun support() = Unit }\n"
                    "abstract class AbstractInSameFile { @Test fun base() {} }\n"
                    "class TopAlphaTest {\n"
                    "    @Test fun alpha() {}\n"
                    "}\n"
                    "class OuterNestedTest {\n"
                    "    @Nested\n"
                    "    inner class SubA {\n"
                    "        @Test fun subATest() {}\n"
                    "    }\n"
                    "    @Nested\n"
                    "    inner class SubB {\n"
                    "        @Test fun subBTest() {}\n"
                    "    }\n"
                    "}\n"
                )

            # NFR wall-clock benchmark suite
            with open(os.path.join(nfr_dir, "MeasuredNfrBenchmarkTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.atrainingtracker.trainingtracker.build\n"
                    "import org.junit.Test\n"
                    "class MeasuredNfrBenchmarkTest { @Test fun bench() {} }\n"
                )

            # Untracked discovery check (discover_changed_files must surface untracked MultiAndNestedTest.kt)
            subprocess.run(["git", "add", "app/src/androidTest"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "base"], cwd=tmp, check=True)
            discovered = auto_gate.discover_changed_files(repo_root=tmp, base_ref="HEAD")
            self.assertIn("app/src/test/kotlin/com/example/multi/MultiAndNestedTest.kt", discovered)

            changed = [
                "app/src/androidTest/java/com/example/UiFlowAndroidTest.kt",
                "app/src/test/kotlin/com/example/multi/MorningUiTestHelpers.kt",
                "app/src/test/kotlin/com/example/multi/AbstractBaseTest.kt",
                "app/src/test/kotlin/com/example/multi/MultiAndNestedTest.kt",
            ]
            selected = auto_gate.select_dependent_tests(changed, repo_root=tmp)
            self.assertEqual(
                sorted(selected["android_tests"]),
                ["com.example.multi.OuterNestedTest", "com.example.multi.TopAlphaTest"],
            )
            self.assertEqual(
                sorted(selected["required_diff_test_classes"]),
                [
                    "com.example.multi.OuterNestedTest$SubA",
                    "com.example.multi.OuterNestedTest$SubB",
                    "com.example.multi.TopAlphaTest",
                ],
            )

            # Verify NFR deferral removes MeasuredNfrBenchmarkTest only when NOT directly modified
            sel_nfr_direct = auto_gate.select_dependent_tests(
                ["app/src/test/java/com/atrainingtracker/trainingtracker/build/MeasuredNfrBenchmarkTest.kt"],
                repo_root=tmp,
            )
            self.assertIn(
                "com.atrainingtracker.trainingtracker.build.MeasuredNfrBenchmarkTest",
                sel_nfr_direct["required_diff_test_classes"],
            )
            self.assertEqual(sel_nfr_direct["deferred_wall_clock_suites"], [])

            # Verify multi-XML collection preserves BOTH OuterNestedTest$SubA and OuterNestedTest$SubB without overwrite
            results_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            suites_to_emit = [
                "com.example.multi.TopAlphaTest",
                "com.example.multi.OuterNestedTest$SubA",
                "com.example.multi.OuterNestedTest$SubB",
            ]

            def fake_gradle_multi(cmd, cwd, timeout=1800):
                os.makedirs(results_dir, exist_ok=True)
                for suite_fqcn in suites_to_emit:
                    with open(os.path.join(results_dir, f"TEST-{suite_fqcn}.xml"), "w", encoding="utf-8") as xf:
                        xf.write(
                            f'<testsuite name="{suite_fqcn}" tests="1" skipped="0" failures="0" errors="0" time="0.02">\n'
                            f'  <testcase name="case1" classname="{suite_fqcn}" time="0.02"/>\n'
                            f'</testsuite>\n'
                        )
                return 0, "BUILD SUCCESSFUL", ""

            with patch("auto_gate.get_head_sha", return_value="998877665544"), \
                 patch("auto_gate._run_cmd", side_effect=fake_gradle_multi):
                r_multi = auto_gate.run_automated_gates(
                    ticket_key="ATT-10504",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=changed,
                    run_detekt=False,
                    run_lint=False,
                )
            self.assertEqual(r_multi["verdict"], "PASS", r_multi)
            self.assertEqual(len(r_multi["android_xml_files"]), 3, r_multi["android_xml_files"])

            # Removing SubB XML emission must fail completeness even when TopAlphaTest & SubA ran
            suites_to_emit.remove("com.example.multi.OuterNestedTest$SubB")
            with patch("auto_gate.get_head_sha", return_value="998877665544"), \
                 patch("auto_gate._run_cmd", side_effect=fake_gradle_multi):
                r_missing_sub = auto_gate.run_automated_gates(
                    ticket_key="ATT-10504",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=changed,
                    run_detekt=False,
                    run_lint=False,
                )
            self.assertEqual(r_missing_sub["verdict"], "FAIL")
            self.assertTrue(
                any("OuterNestedTest$SubB" in m for m in r_missing_sub["failing_tests"]),
                r_missing_sub,
            )

    @tst("TST-PRO-167.2")
    def test_deleted_test_file_excluded_from_selection_and_required_diff_tests(self):
        """ATT-10504 Stage 6 Bounce 1/5: Deleted *Test*.kt files must NOT be added to tier0_tests or required_diff_test_classes."""
        with tempfile.TemporaryDirectory() as tmp:
            pkg_dir = os.path.join(tmp, "app", "src", "test", "java", "com", "example")
            os.makedirs(pkg_dir, exist_ok=True)
            with open(os.path.join(pkg_dir, "KeptSuiteTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example\nimport org.junit.Test\nclass KeptSuiteTest { @Test fun ok() {} }\n")

            sel = auto_gate.select_dependent_tests(
                [
                    "app/src/test/java/com/example/DeletedLegacyTest.kt",
                    "app/src/test/java/com/example/KeptSuiteTest.kt",
                ],
                repo_root=tmp,
            )
            self.assertEqual(sel["android_tests"], ["com.example.KeptSuiteTest"])
            self.assertEqual(sel["required_diff_test_classes"], ["com.example.KeptSuiteTest"])
            self.assertNotIn("com.example.DeletedLegacyTest", sel["android_tests"])
            self.assertNotIn("com.example.DeletedLegacyTest", sel["required_diff_test_classes"])

    @tst("TST-PRO-168.3")
    def test_tst_pro_168_3_flavor_sources_lint_report_and_play_junit_reuse(self):
        """TST-PRO-168.3 / ATT-10385: auto_gate detects app/src/{play,opensource}/ changes, resolves lint-results-playDebug.xml, and reuses testPlayDebugUnitTest JUnit XMLs."""
        with tempfile.TemporaryDirectory() as tmp:
            os_manifest = os.path.join(tmp, "app", "src", "opensource", "AndroidManifest.xml")
            play_kt = os.path.join(tmp, "app", "src", "play", "java", "com", "example", "PlayHelper.kt")
            play_ui = os.path.join(tmp, "app", "src", "opensource", "java", "com", "example", "ui", "OpenSourceScreen.kt")
            for p in (os_manifest, play_kt, play_ui):
                os.makedirs(os.path.dirname(p), exist_ok=True)
                with open(p, "w", encoding="utf-8") as f:
                    f.write("class Stub\n")

            self.assertTrue(auto_gate.has_android_prod_or_test_changes(["app/src/opensource/AndroidManifest.xml"], repo_root=tmp))
            self.assertTrue(auto_gate.has_android_prod_or_test_changes(["app/src/play/java/com/example/PlayHelper.kt"], repo_root=tmp))
            self.assertTrue(auto_gate.is_ui_touching(["app/src/opensource/java/com/example/ui/OpenSourceScreen.kt"]))
            self.assertEqual(
                auto_gate.discover_modified_kotlin_files(["app/src/play/java/com/example/PlayHelper.kt"], repo_root=tmp),
                ["app/src/play/java/com/example/PlayHelper.kt"],
            )
            self.assertEqual(
                auto_gate.discover_modified_lint_files(["app/src/opensource/AndroidManifest.xml"], repo_root=tmp),
                ["app/src/opensource/AndroidManifest.xml"],
            )

            # run_lint_check resolves lint-results-playDebug.xml cleanly
            rep_dir = os.path.join(tmp, "app", "build", "reports")
            os.makedirs(rep_dir, exist_ok=True)
            play_lint_xml = os.path.join(rep_dir, "lint-results-playDebug.xml")

            def _fake_play_lint(cmd, cwd, timeout=900):
                with open(play_lint_xml, "w", encoding="utf-8") as xf:
                    xf.write(
                        '<?xml version="1.0" encoding="UTF-8"?>\n'
                        '<issues format="6">\n'
                        '  <issue id="NewApi" severity="Error" message="Play flavor lint error">\n'
                        '    <location file="src/play/java/com/example/PlayHelper.kt" line="1"/>\n'
                        '  </issue>\n'
                        '</issues>\n'
                    )
                return 1, "", "Lint failed"

            with patch("auto_gate._run_cmd", side_effect=_fake_play_lint):
                lint_res = auto_gate.run_lint_check(["app/src/play/java/com/example/PlayHelper.kt"], repo_root=tmp)
            self.assertFalse(lint_res["passed"])
            self.assertIn("NewApi/Error", lint_res["findings"][0])

            # _find_reusable_junit_xmls & _inspect_prior_failing_xmls support testPlayDebugUnitTest/
            play_junit_dir = os.path.join(tmp, "app", "build", "test-results", "testPlayDebugUnitTest")
            os.makedirs(play_junit_dir, exist_ok=True)
            play_xml = os.path.join(play_junit_dir, "TEST-com.example.PlaySuiteTest.xml")
            with open(play_xml, "w", encoding="utf-8") as xf:
                xf.write('<testsuite name="com.example.PlaySuiteTest" tests="2" failures="0" errors="0" skipped="0"><testcase name="a"/><testcase name="b"/></testsuite>\n')

            with patch("auto_gate.get_head_sha", return_value="UNKNOWN"):
                reusable, missing, _ = auto_gate._find_reusable_junit_xmls(
                    ["com.example.PlaySuiteTest"], repo_root=tmp, changed_files=[]
                )
            self.assertEqual(missing, [])
            self.assertEqual(reusable["com.example.PlaySuiteTest"], play_xml)

            with open(play_xml, "w", encoding="utf-8") as xf:
                xf.write('<testsuite name="com.example.PlaySuiteTest" tests="1" failures="1" errors="0" skipped="0"><testcase classname="com.example.PlaySuiteTest" name="a"><failure message="boom"/></testcase></testsuite>\n')
            with patch("auto_gate.get_head_sha", return_value="UNKNOWN"):
                prior_fails = auto_gate._inspect_prior_failing_xmls(["com.example.PlaySuiteTest"], repo_root=tmp, changed_files=[])
            self.assertTrue(any("PlaySuiteTest" in item["test_id"] for item in prior_fails))

    def test_att_10517_png_size_cap_walkthrough_and_sweep_dirs_and_inplace_optimize(self):
        """ATT-10517 AC1: Extend <=250KB PNG cap guard to walkthroughs/img and emulator_sweeps/img + in-place optimize."""
        from PIL import Image

        with tempfile.TemporaryDirectory() as tmp:
            wt_dir = os.path.join(tmp, "docs", "engineering", "walkthroughs", "img")
            sw_dir = os.path.join(tmp, "docs", "engineering", "emulator_sweeps", "img", "2026-12-15")
            os.makedirs(wt_dir, exist_ok=True)
            os.makedirs(sw_dir, exist_ok=True)

            def _make_big_png(dest):
                im = Image.new("RGBA", (1080, 1440))
                px = im.load()
                for y in range(1440):
                    for x in range(1080):
                        px[x, y] = ((x * 3 + y) % 256, (y * 5 + x // 4) % 256, ((x ^ y) * 2) % 256, 255)
                im.save(dest, format="PNG", compress_level=0)

            wt_png = os.path.join(wt_dir, "ATT-10517_sample.png")
            sw_png = os.path.join(sw_dir, "Pixel_8_Android_15_en.png")
            _make_big_png(wt_png)
            _make_big_png(sw_png)
            self.assertGreater(os.path.getsize(wt_png), auto_gate.SCREENSHOT_MAX_BYTES)
            self.assertGreater(os.path.getsize(sw_png), auto_gate.SCREENSHOT_MAX_BYTES)

            rel_wt = "docs/engineering/walkthroughs/img/ATT-10517_sample.png"
            rel_sw = "docs/engineering/emulator_sweeps/img/2026-12-15/Pixel_8_Android_15_en.png"
            ok_fail, detail_fail = auto_gate.check_png_size_caps([rel_wt, rel_sw], repo_root=tmp)
            self.assertFalse(ok_fail)
            self.assertIn(rel_wt, detail_fail)
            self.assertIn(rel_sw, detail_fail)

            # In-place ticket walkthrough PNG compression & direct in-place optimization
            wt_res = auto_gate.optimize_ticket_walkthrough_pngs("ATT-10517", repo_root=tmp)
            self.assertEqual(len(wt_res), 1)
            self.assertLessEqual(os.path.getsize(wt_png), auto_gate.SCREENSHOT_MAX_BYTES)
            sw_res = auto_gate.optimize_screenshot_png(sw_png, sw_png)
            self.assertTrue(sw_res["optimized"])
            self.assertLessEqual(os.path.getsize(sw_png), auto_gate.SCREENSHOT_MAX_BYTES)

            ok_pass, detail_pass = auto_gate.check_png_size_caps([rel_wt, rel_sw], repo_root=tmp)
            self.assertTrue(ok_pass, detail_pass)

    def test_att_10748_gradle96_hash_shortened_junit_xml_lifecycle_and_malformed_safety(self):
        """ATT-10748: Gradle 9.6 hash-shortened TEST-*.xml (outer & $Nested) are cleared, inspected, collected, persisted, and reused safely."""
        long_tc = (
            "com.atrainingtracker.banalservice.devices.bluetooth_le.polar."
            "PolarVeritySenseOfflineControllerTest"
        )
        shortened_outer = (
            "TEST-co-06HO6OFKJBC3E.atrainingtracker.banalservice.devices.bluetooth_le.polar."
            "PolarVeritySenseOfflineControllerTest.xml"
        )
        shortened_nested = (
            "TEST-co-99AB00XYZ1234.atrainingtracker.banalservice.devices.bluetooth_le.polar."
            "PolarVeritySenseOfflineControllerTest$Nested.xml"
        )
        other_tc = "com.example.UnrelatedSuiteTest"
        other_xml_name = "TEST-com.example.UnrelatedSuiteTest.xml"
        malformed_name = "TEST-co-CORRUPT000001.xml"

        with tempfile.TemporaryDirectory() as tmp, tempfile.TemporaryDirectory() as cache_dir:
            src_file = os.path.join(
                tmp,
                "app",
                "src",
                "test",
                "java",
                "com",
                "atrainingtracker",
                "banalservice",
                "devices",
                "bluetooth_le",
                "polar",
                "PolarVeritySenseOfflineControllerTest.kt",
            )
            os.makedirs(os.path.dirname(src_file), exist_ok=True)
            with open(src_file, "w", encoding="utf-8") as fh:
                fh.write("class PolarVeritySenseOfflineControllerTest\n")

            subprocess.run(["git", "-C", tmp, "init"], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "-C", tmp, "config", "user.email", "test@example.com"], check=True)
            subprocess.run(["git", "-C", tmp, "config", "user.name", "Tester"], check=True)
            subprocess.run(["git", "-C", tmp, "add", "."], check=True)
            subprocess.run(
                ["git", "-C", tmp, "commit", "-m", "ATT-10748: long FQN test"],
                check=True,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
            head_sha = auto_gate.get_head_sha(repo_root=tmp)

            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testPlayDebugUnitTest")
            os.makedirs(xml_dir, exist_ok=True)
            outer_path = os.path.join(xml_dir, shortened_outer)
            nested_path = os.path.join(xml_dir, shortened_nested)
            other_path = os.path.join(xml_dir, other_xml_name)
            malformed_path = os.path.join(xml_dir, malformed_name)

            # 1. _read_junit_testsuite_name fast-path + wrapped/malformed/non-testsuite handling
            with open(outer_path, "w", encoding="utf-8") as xf:
                xf.write(
                    f'<?xml version="1.0" encoding="UTF-8"?>\n'
                    f'<testsuite name="{long_tc}" tests="2" failures="1" errors="0" skipped="0">'
                    f'<testcase classname="{long_tc}" name="fails"><failure message="prior"/></testcase>'
                    f'<testcase classname="{long_tc}" name="passes"/>'
                    f"</testsuite>\n"
                )
            with open(nested_path, "w", encoding="utf-8") as xf:
                xf.write(
                    f'<testsuites><testsuite name="{long_tc}$Nested" tests="1" failures="0" errors="1" skipped="0">'
                    f'<testcase classname="{long_tc}$Nested" name="err"><error message="nestedErr"/></testcase>'
                    f"</testsuite></testsuites>\n"
                )
            with open(other_path, "w", encoding="utf-8") as xf:
                xf.write(
                    f'<testsuite name="{other_tc}" tests="1" failures="1" errors="0">'
                    f'<testcase classname="{other_tc}" name="otherFail"><failure message="ignore"/></testcase>'
                    f"</testsuite>\n"
                )
            with open(malformed_path, "w", encoding="utf-8") as xf:
                xf.write("<<<not valid xml at all>>>")

            future_ts = time.time() + 10.0
            for p in (outer_path, nested_path, other_path, malformed_path):
                os.utime(p, (future_ts, future_ts))

            self.assertEqual(auto_gate._read_junit_testsuite_name(outer_path), long_tc)
            self.assertEqual(auto_gate._read_junit_testsuite_name(nested_path), f"{long_tc}$Nested")
            self.assertIsNone(auto_gate._read_junit_testsuite_name(malformed_path))
            self.assertIsNone(auto_gate._read_junit_testsuite_name(os.path.join(tmp, "does_not_exist.xml")))

            # 2. _inspect_prior_failing_xmls resolves both outer & $Nested hash-shortened XMLs, ignoring unrelated/malformed
            prior_fails = auto_gate._inspect_prior_failing_xmls([long_tc], repo_root=tmp, changed_files=[])
            prior_ids = {item["test_id"] for item in prior_fails}
            self.assertEqual(prior_ids, {f"{long_tc}.fails", f"{long_tc}$Nested.err"})

            # 3. _clear_batch_junit_xmls deletes hash-shortened outer & $Nested XMLs, preserving unrelated & malformed
            auto_gate._clear_batch_junit_xmls(xml_dir, [long_tc])
            self.assertFalse(os.path.exists(outer_path))
            self.assertFalse(os.path.exists(nested_path))
            self.assertTrue(os.path.exists(other_path))
            self.assertTrue(os.path.exists(malformed_path))

            # 4. _collect_batch_junit_xmls collects hash-shortened outer & $Nested with correct tc_owner
            # Re-seed unrelated passing XML + malformed XML before batch snapshot
            with open(other_path, "w", encoding="utf-8") as xf:
                xf.write(f'<testsuite name="{other_tc}" tests="1" failures="0" errors="0"><testcase classname="{other_tc}" name="ok"/></testsuite>\n')
            pre_mtimes = auto_gate._snapshot_junit_xml_mtimes(xml_dir)

            with open(outer_path, "w", encoding="utf-8") as xf:
                xf.write(
                    f'<testsuite name="{long_tc}" tests="2" failures="0" errors="0" skipped="0">'
                    f'<testcase classname="{long_tc}" name="t1"/>'
                    f'<testcase classname="{long_tc}" name="t2"/>'
                    f"</testsuite>\n"
                )
            with open(nested_path, "w", encoding="utf-8") as xf:
                xf.write(
                    f'<testsuite name="{long_tc}$Nested" tests="1" failures="0" errors="0" skipped="0">'
                    f'<testcase classname="{long_tc}$Nested" name="t3"/>'
                    f"</testsuite>\n"
                )
            post_ts = time.time() + 15.0
            os.utime(outer_path, (post_ts, post_ts))
            os.utime(nested_path, (post_ts, post_ts))

            stage_dir = os.path.join(tmp, "stage_batch_1")
            staged_by_tc = {}
            collected = auto_gate._collect_batch_junit_xmls(
                xml_dir=xml_dir,
                batch=[long_tc],
                batch_stage_dir=stage_dir,
                staged_xml_by_tc=staged_by_tc,
                pre_xml_mtimes=pre_mtimes,
            )
            self.assertEqual(len(collected), 2)
            self.assertEqual(
                sorted(os.path.basename(p) for p in staged_by_tc.get(long_tc, [])),
                sorted([shortened_outer, shortened_nested]),
            )

            # 5. _record_junit_freshness_stamps, _find_reusable_junit_xmls (local), & _persist_batch_junit_xmls (cache)
            auto_gate._record_junit_freshness_stamps([long_tc], xml_dir, head_sha, repo_root=tmp)
            stamps = auto_gate._load_junit_freshness_stamps(repo_root=tmp)
            self.assertIn(long_tc, stamps)

            reusable_local, missing_local, _ = auto_gate._find_reusable_junit_xmls(
                [long_tc], repo_root=tmp, changed_files=[]
            )
            self.assertEqual(missing_local, [])
            self.assertEqual(reusable_local[long_tc], outer_path)

            entry_dir = auto_gate._persist_batch_junit_xmls(
                [long_tc],
                xml_dir=xml_dir,
                ticket_key="ATT-10748",
                commit_sha=head_sha,
                junit_cache_dir=cache_dir,
            )
            self.assertIsNotNone(entry_dir)
            self.assertTrue(os.path.isfile(os.path.join(entry_dir, shortened_outer)))

            # Remove local XMLs to prove cache reuse works via persisted xml_file metadata
            os.remove(outer_path)
            os.remove(nested_path)
            cache_hits = []
            reusable_cached, missing_cached, _ = auto_gate._find_reusable_junit_xmls(
                [long_tc],
                repo_root=tmp,
                changed_files=[],
                ticket_key="ATT-10748",
                junit_cache_dir=cache_dir,
                cache_hits_out=cache_hits,
            )
            self.assertEqual(missing_cached, [])
            self.assertEqual(cache_hits, [long_tc])
            self.assertTrue(os.path.isfile(reusable_cached[long_tc]))

            # 6. End-to-end run_android_tests with Gradle 9.6 hash-shortened XMLs in testDebugUnitTest
            debug_xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(debug_xml_dir, exist_ok=True)
            stale_debug_outer = os.path.join(debug_xml_dir, shortened_outer)
            with open(stale_debug_outer, "w", encoding="utf-8") as xf:
                xf.write(
                    f'<testsuite name="{long_tc}" tests="1" failures="1">'
                    f'<testcase classname="{long_tc}" name="oldFail"><failure message="stale"/></testcase></testsuite>'
                )

            def _fake_gradle_shortened(cmd, cwd, timeout=900):
                with open(os.path.join(debug_xml_dir, shortened_outer), "w", encoding="utf-8") as xf:
                    xf.write(
                        f'<testsuite name="{long_tc}" tests="2" failures="0" errors="0" skipped="0">'
                        f'<testcase classname="{long_tc}" name="a"/>'
                        f'<testcase classname="{long_tc}" name="b"/>'
                        f"</testsuite>\n"
                    )
                with open(os.path.join(debug_xml_dir, shortened_nested), "w", encoding="utf-8") as xf:
                    xf.write(
                        f'<testsuite name="{long_tc}$Nested" tests="1" failures="0" errors="0" skipped="0">'
                        f'<testcase classname="{long_tc}$Nested" name="c"/>'
                        f"</testsuite>\n"
                    )
                return 0, "BUILD SUCCESSFUL", ""

            with tempfile.TemporaryDirectory() as e2e_cache, patch("auto_gate._run_cmd", side_effect=_fake_gradle_shortened):
                res = auto_gate.run_android_tests(
                    [long_tc],
                    repo_root=tmp,
                    batch_size=10,
                    reuse_junit_xmls=False,
                    ticket_key="ATT-10748",
                    junit_cache_dir=e2e_cache,
                )
                self.assertTrue(res["passed"], res)
                self.assertEqual(res["ran"], 3)
                self.assertEqual(len(res["xml_files"]), 2)
                self.assertEqual(len(res["prior_failing_xml_tests"]), 1)

    # @tst("TST-BLD-004.4")
    def test_flavor_partitioned_test_discovery_and_dual_task_execution(self):
        """TST-BLD-004.4 / ATT-10819: auto_gate discovers testPlay/testOpensource and routes testOpensource to :app:testOpensourceDebugUnitTest."""
        self.assertIn("app/src/testPlay/", auto_gate.DETEKT_SOURCE_PREFIXES)
        self.assertIn("app/src/testOpensource/", auto_gate.DETEKT_SOURCE_PREFIXES)
        self.assertTrue(
            auto_gate.has_android_prod_or_test_changes(
                ["app/src/testOpensource/java/com/example/OsOnlyTest.kt"]
            )
        )
        self.assertEqual(
            auto_gate._path_to_fqcn("app/src/testPlay/java/com/example/PlayOnlyTest.kt"),
            "com.example.PlayOnlyTest",
        )
        self.assertEqual(
            auto_gate._path_to_fqcn("app/src/testOpensource/java/com/example/OsOnlyTest.kt"),
            "com.example.OsOnlyTest",
        )

        with tempfile.TemporaryDirectory() as tmp:
            play_test = os.path.join(tmp, "app/src/testPlay/java/com/example/PlayOnlyTest.kt")
            os_test = os.path.join(tmp, "app/src/testOpensource/java/com/example/OsOnlyTest.kt")
            os.makedirs(os.path.dirname(play_test), exist_ok=True)
            os.makedirs(os.path.dirname(os_test), exist_ok=True)
            with open(play_test, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nimport org.junit.Test\nclass PlayOnlyTest { @Test fun a() {} }\n")
            with open(os_test, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nimport org.junit.Test\nclass OsOnlyTest { @Test fun b() {} }\n")

            self.assertFalse(auto_gate._is_opensource_only_test("com.example.PlayOnlyTest", tmp))
            self.assertTrue(auto_gate._is_opensource_only_test("com.example.OsOnlyTest", tmp))

            found = set()
            self.assertTrue(auto_gate._add_android_test_if_exists("com.example.PlayOnlyTest", tmp, found))
            self.assertTrue(auto_gate._add_android_test_if_exists("com.example.OsOnlyTest", tmp, found))
            self.assertEqual(found, {"com.example.PlayOnlyTest", "com.example.OsOnlyTest"})

            selected = auto_gate.select_dependent_tests(
                [
                    "app/src/testPlay/java/com/example/PlayOnlyTest.kt",
                    "app/src/testOpensource/java/com/example/OsOnlyTest.kt",
                ],
                repo_root=tmp,
            )
            self.assertIn("com.example.PlayOnlyTest", selected["android_tests"])
            self.assertIn("com.example.OsOnlyTest", selected["android_tests"])

            invoked_tasks = []
            play_xml_dir = os.path.join(tmp, "app/build/test-results/testDebugUnitTest")
            os_xml_dir = os.path.join(tmp, "app/build/test-results/testOpensourceDebugUnitTest")
            os.makedirs(play_xml_dir, exist_ok=True)
            os.makedirs(os_xml_dir, exist_ok=True)

            def _fake_dual_gradle(cmd, cwd, timeout=1800):
                task = cmd[1]
                invoked_tasks.append((task, list(cmd)))
                if task == ":app:testDebugUnitTest":
                    with open(os.path.join(play_xml_dir, "TEST-com.example.PlayOnlyTest.xml"), "w", encoding="utf-8") as xf:
                        xf.write('<testsuite name="com.example.PlayOnlyTest" tests="1" failures="0" errors="0" skipped="0"><testcase classname="com.example.PlayOnlyTest" name="a"/></testsuite>\n')
                elif task == ":app:testOpensourceDebugUnitTest":
                    with open(os.path.join(os_xml_dir, "TEST-com.example.OsOnlyTest.xml"), "w", encoding="utf-8") as xf:
                        xf.write('<testsuite name="com.example.OsOnlyTest" tests="1" failures="0" errors="0" skipped="0"><testcase classname="com.example.OsOnlyTest" name="b"/></testsuite>\n')
                return 0, "BUILD SUCCESSFUL", ""

            with tempfile.TemporaryDirectory() as cache_dir, patch("auto_gate._run_cmd", side_effect=_fake_dual_gradle):
                res = auto_gate.run_android_tests(
                    ["com.example.PlayOnlyTest", "com.example.OsOnlyTest"],
                    repo_root=tmp,
                    batch_size=10,
                    reuse_junit_xmls=False,
                    ticket_key="ATT-10819",
                    junit_cache_dir=cache_dir,
                )
            self.assertTrue(res["passed"], res)
            self.assertEqual(res["ran"], 2)
            self.assertEqual(len(res["xml_files"]), 2)
            self.assertEqual([t for t, _ in invoked_tasks], [":app:testDebugUnitTest", ":app:testOpensourceDebugUnitTest"])


    def test_evidence_bundle_and_advance_jira_record_actor_agentapi_provenance(self):
        """ATT-10510 / Q50-12: build_evidence_bundle and advance_jira_after_auto_gate record actor agentapi provenance."""
        with tempfile.TemporaryDirectory() as tmp:
            res = {
                "ticket_key": "ATT-10510",
                "risk_tier": "tier-c",
                "commit_sha": "abcdef123456",
                "run_started_utc": "2026-12-21T15:40:00+00:00",
                "ui_touching": False,
                "run_tests": False,
                "verdict": "PASS",
                "android_xml_files": [],
                "android_test_summary": {"passed": True, "ran": 0},
                "python_test_summary": {"passed": True, "ran": 1},
                "checks": [{"name": "dependent_unit_tests", "passed": True, "details": "1 passed"}],
            }
            fake_meta = {
                "conv_id": "conv-author-c",
                "plan_model": "MODEL_PLACEHOLDER_M530",
                "requested_model": None,
                "model": "gemini-4-flash",
                "vendor": "google",
            }
            with patch("jira_util.resolve_actor_agentapi_metadata", return_value=fake_meta):
                ok_b, rel_b, msgs_b = auto_gate.build_evidence_bundle(res, repo_root=tmp)
                self.assertTrue(ok_b, msgs_b)
                with open(os.path.join(tmp, rel_b, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                    es = json.load(sf)
                self.assertEqual(es.get("author_model"), "gemini-4-flash")
                self.assertEqual(es.get("author_vendor"), "google")
                self.assertEqual(es.get("author_plan_model"), "MODEL_PLACEHOLDER_M530")
                self.assertEqual(es.get("author_conv_id"), "conv-author-c")

                with patch("jira_util.add_comment") as mock_comment, \
                     patch("jira_util.transition_issue") as mock_trans:
                    adv = auto_gate.advance_jira_after_auto_gate(res, bundle_rel_dir=rel_b, role="agent1")
                    self.assertTrue(adv)
                    posted = mock_comment.call_args[0][1]
                    self.assertIn("[ACTOR-PROVENANCE role=agent1 model=gemini-4-flash vendor=google conv_id=conv-author-c plan_model=MODEL_PLACEHOLDER_M530]", posted)
                    mock_trans.assert_called_once()

    def test_att10797_corpus_slow_suite_selection_and_batch_isolation(self):
        """ATT-10797 / ATT-11087: Default odometry edits run fast synthetic replay and defer slow corpus; include_slow_corpus=True selects both; partition_test_batches isolates slow corpus."""
        fast_fqcn = "com.atrainingtracker.banalservice.replay.OfflineTelemetryReplayHarnessTest"
        slow_fqcn = "com.atrainingtracker.banalservice.replay.OfflineTelemetryCorpusSlowReplayTest"

        # 1. Editing only OfflineTelemetryReplayHarnessTest.kt must NOT pull in OfflineTelemetryCorpusSlowReplayTest
        sel_fast = auto_gate.select_dependent_tests(
            ["app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryReplayHarnessTest.kt"]
        )
        self.assertIn(fast_fqcn, sel_fast["android_tests"])
        self.assertNotIn(slow_fqcn, sel_fast["android_tests"])

        # 2. Editing odometry/replay prod files runs fast harness & defers slow corpus by default; include_slow_corpus=True includes both
        for prod_path in (
            "app/src/main/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifier.kt",
            "app/src/main/java/com/atrainingtracker/banalservice/devices/raw/PhoneRawTelemetryReader.kt",
        ):
            sel_prod = auto_gate.select_dependent_tests([prod_path], max_android_suites=0)
            self.assertIn(fast_fqcn, sel_prod["android_tests"], prod_path)
            self.assertNotIn(slow_fqcn, sel_prod["android_tests"], prod_path)
            self.assertIn(slow_fqcn, sel_prod["deferred_slow_corpus_suites"], prod_path)
            sel_opt = auto_gate.select_dependent_tests([prod_path], max_android_suites=0, include_slow_corpus=True)
            self.assertIn(fast_fqcn, sel_opt["android_tests"], prod_path)
            self.assertIn(slow_fqcn, sel_opt["android_tests"], prod_path)

        # 3. partition_test_batches isolates OfflineTelemetryCorpusSlowReplayTest into its own dedicated batch
        batches = auto_gate.partition_test_batches(
            ["com.example.AlphaTest", slow_fqcn, "com.example.BetaTest"],
            batch_size=10,
        )
        self.assertEqual(
            batches,
            [["com.example.AlphaTest", "com.example.BetaTest"], [slow_fqcn]],
        )


class TestAtt10278AutoGateHardening(unittest.TestCase):
    """ATT-10278 (G-02 / TST-PRO-180.2): Worktree .env.jira* fallback, --write-bundle tier check, and --skip-detekt .kt block."""

    @tst("TST-PRO-180.2")
    def test_resolve_jira_risk_tier_finds_primary_repo_env_from_linked_worktree(self):
        with tempfile.TemporaryDirectory() as tmp:
            primary = os.path.join(tmp, "primary")
            wt = os.path.join(tmp, "wt")
            os.makedirs(primary)
            subprocess.run(["git", "init", "-b", "main"], cwd=primary, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.email", "t@e.com"], cwd=primary, check=True)
            subprocess.run(["git", "config", "user.name", "T"], cwd=primary, check=True)
            with open(os.path.join(primary, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("x\n")
            subprocess.run(["git", "add", "."], cwd=primary, check=True)
            subprocess.run(["git", "commit", "-m", "init"], cwd=primary, check=True, capture_output=True)
            with open(os.path.join(primary, ".env.jira"), "w", encoding="utf-8") as fh:
                fh.write("JIRA_URL=https://worktree.atlassian.net\nJIRA_AGENT1_USER=a1\nJIRA_AGENT1_TOKEN=t1\n")
            subprocess.run(["git", "worktree", "add", "-b", "wt-br", wt], cwd=primary, check=True, capture_output=True)
            try:
                fake_issue = {"fields": {"labels": ["tier-a"], "customfield_10206": {"value": "Tier A (High Risk)"}}}
                with patch("jira_util.jira_request", return_value=fake_issue) as mock_req:
                    tier, src, note = auto_gate.resolve_jira_risk_tier("ATT-10278", repo_root=wt, role="agent1")
                self.assertEqual(tier, "tier-a")
                self.assertEqual(src, "customfield_10206")
                self.assertIsNone(note)
                self.assertTrue(mock_req.called)
            finally:
                subprocess.run(["git", "worktree", "remove", "--force", wt], cwd=primary, check=False, capture_output=True)

    @tst("TST-PRO-180.2")
    def test_write_bundle_enforces_jira_tier_check_and_blocks_skip_detekt_on_kt_files(self):
        with tempfile.TemporaryDirectory() as tmp:
            # 1. --write-bundle without --advance-jira still runs check_tier_against_jira and blocks downgrade
            with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-a", "customfield_10206", None)):
                res_tier = auto_gate.run_automated_gates(
                    ticket_key="ATT-10278",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["docs/engineering/plans/ATT-10278_plan.md"],
                    run_tests=False,
                    run_detekt=False,
                    write_bundle=True,
                    advance_jira=False,
                )
            self.assertEqual(res_tier["verdict"], "FAIL")
            self.assertTrue(res_tier["tier_mismatch_blocked"])
            self.assertTrue(any(c["name"] == "jira_tier_crosscheck" and not c["passed"] for c in res_tier["checks"]))

            # 2. --write-bundle + --skip-detekt fails closed when .kt files changed
            with patch("auto_gate.resolve_jira_risk_tier", return_value=(None, None, "offline")):
                res_det = auto_gate.run_automated_gates(
                    ticket_key="ATT-10278",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["app/src/main/java/com/example/Foo.kt"],
                    run_tests=False,
                    reuse_junit_xmls=False,
                    run_detekt=False,
                    write_bundle=True,
                )
            self.assertEqual(res_det["verdict"], "FAIL")
            det_chk = next(c for c in res_det["checks"] if c["name"] == "detekt_diff")
            self.assertFalse(det_chk["passed"])
            self.assertEqual(det_chk.get("failure_kind"), "skip_detekt_blocked")
            self.assertIn("--skip-detekt is prohibited", det_chk["details"])


class TestAtt10509ControlPlaneAutoClassification(unittest.TestCase):
    """ATT-10509 (Q50-11 / TST-PRO-185): Auto-classify control-plane diffs as tier-a for Stage 6."""

    @tst("TST-PRO-185.1")
    def test_exact_control_plane_paths_escalate_and_non_control_plane_stay_unchanged(self):
        for cp_path in (
            "tools/auto_gate.py",
            "tools/po_weekly_session.py",
            "tools/verify_requirement_governance.py",
            ".agents/rules/aspice_governance.md",
        ):
            cp = auto_gate.detect_control_plane_touches([cp_path], repo_root=REPO_ROOT)
            self.assertTrue(cp["matched"], cp_path)
            self.assertEqual(cp["paths"], [cp_path])
            with tempfile.TemporaryDirectory() as tmp:
                with patch("auto_gate.run_python_tests", return_value={"passed": True, "ran": 1, "failing_tests": [], "details": "ok"}), \
                     patch("auto_gate.run_android_tests", return_value={"passed": True, "ran": 0, "failing_tests": [], "xml_files": [], "details": "ok"}):
                    res = auto_gate.run_automated_gates(
                        ticket_key="ATT-10509",
                        tier="tier-c",
                        repo_root=tmp,
                        changed_files=[cp_path],
                    )
                self.assertEqual(res["verdict"], "PASS", res)
                self.assertEqual(res["risk_tier"], "tier-a")
                self.assertEqual(res["original_risk_tier"], "tier-c")
                self.assertTrue(res["auto_escalated_to_tier_a"])
                self.assertTrue(res["control_plane_touched"])
                self.assertEqual(res["control_plane_matches"], [cp_path])
                esc_chk = next(c for c in res["checks"] if c["name"] == "control_plane_tier_escalation")
                self.assertTrue(esc_chk["passed"])
                self.assertIn("Auto-escalated 'tier-c' -> 'tier-a'", esc_chk["details"])

        # Non-control-plane paths must NOT auto-escalate
        for safe_path in ("docs/notes.md", "tools/sprint_metrics.py", "tools/method_scorecard.py"):
            cp_non = auto_gate.detect_control_plane_touches([safe_path], repo_root=REPO_ROOT)
            self.assertFalse(cp_non["matched"], safe_path)
            with tempfile.TemporaryDirectory() as tmp:
                with patch("auto_gate.run_python_tests", return_value={"passed": True, "ran": 1, "failing_tests": [], "details": "ok"}), \
                     patch("auto_gate.run_android_tests", return_value={"passed": True, "ran": 0, "failing_tests": [], "xml_files": [], "details": "ok"}):
                    res_non = auto_gate.run_automated_gates(
                        ticket_key="ATT-10999",
                        tier="tier-c",
                        repo_root=tmp,
                        changed_files=[safe_path],
                    )
                self.assertEqual(res_non["verdict"], "PASS")
                self.assertEqual(res_non["risk_tier"], "tier-c")
                self.assertFalse(res_non["auto_escalated_to_tier_a"])
                self.assertFalse(res_non["control_plane_touched"])
                self.assertFalse(any(c["name"] == "control_plane_tier_escalation" for c in res_non["checks"]))

    @tst("TST-PRO-185.2")
    def test_jira_util_verdict_hunk_matching_avoids_unrelated_false_positives(self):
        # Verify live repo AST spans cover gate_verdict and final_review_verdict
        live_spans = {name for _, _, name in auto_gate._jira_util_ast_verdict_spans(os.path.join(REPO_ROOT, "tools", "jira_util.py"))}
        self.assertTrue({"gate_verdict", "final_review_verdict", "parse_final_review_verdict_cli_args"}.issubset(live_spans))

        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "tools"), exist_ok=True)
            ju_path = os.path.join(tmp, "tools", "jira_util.py")
            base_src = (
                "def set_story_points(key, pts):\n"
                "    return (key, pts)\n\n"
                "def gate_verdict(subtask_key, verdict_arg):\n"
                "    return (subtask_key, verdict_arg)\n\n"
                "def final_review_verdict(parent_key, verdict_arg):\n"
                "    return (parent_key, verdict_arg)\n\n"
                "def main(cmd):\n"
                "    if cmd == 'gate-verdict':\n"
                "        return gate_verdict('ATT-1', 'PASS')\n"
                "    if cmd == 'final-review-verdict':\n"
                "        return final_review_verdict('ATT-1', 'PASS')\n"
                "    return None\n"
            )
            with open(ju_path, "w", encoding="utf-8") as fh:
                fh.write(base_src)
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.email", "t@e.com"], cwd=tmp, check=True)
            subprocess.run(["git", "config", "user.name", "T"], cwd=tmp, check=True)
            subprocess.run(["git", "add", "."], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "init"], cwd=tmp, check=True, capture_output=True)

            # 1. Unrelated edit in set_story_points must NOT escalate
            with open(ju_path, "w", encoding="utf-8") as fh:
                fh.write(base_src.replace("return (key, pts)", "return (key, float(pts))"))
            cp_unrel = auto_gate.detect_control_plane_touches(["tools/jira_util.py"], repo_root=tmp, base_ref="develop")
            self.assertFalse(cp_unrel["matched"], cp_unrel)

            # 2. Edit inside gate_verdict MUST escalate
            with open(ju_path, "w", encoding="utf-8") as fh:
                fh.write(base_src.replace("return (subtask_key, verdict_arg)", "return (subtask_key, verdict_arg.upper())"))
            cp_gv = auto_gate.detect_control_plane_touches(["tools/jira_util.py"], repo_root=tmp, base_ref="develop")
            self.assertTrue(cp_gv["matched"])
            self.assertIn("gate_verdict", cp_gv["jira_verdict_matches"])

            # 3. Edit inside final_review_verdict MUST escalate
            with open(ju_path, "w", encoding="utf-8") as fh:
                fh.write(base_src.replace("return (parent_key, verdict_arg)", "return (parent_key, verdict_arg.upper())"))
            cp_frv = auto_gate.detect_control_plane_touches(["tools/jira_util.py"], repo_root=tmp, base_ref="develop")
            self.assertTrue(cp_frv["matched"])
            self.assertIn("final_review_verdict", cp_frv["jira_verdict_matches"])

            # 4. Edit to CLI dispatch for final-review-verdict in main() MUST escalate
            with open(ju_path, "w", encoding="utf-8") as fh:
                fh.write(base_src.replace("if cmd == 'final-review-verdict':", "if cmd in ('final-review-verdict', 'final_review_verdict'):"))
            cp_cli = auto_gate.detect_control_plane_touches(["tools/jira_util.py"], repo_root=tmp, base_ref="develop")
            self.assertTrue(cp_cli["matched"])

            # 5. Pure deletion hunk inside gate_verdict via explicit jira_util_diff_text MUST escalate
            del_diff = "@@ -5,1 +4,0 @@ def gate_verdict(subtask_key, verdict_arg):\n-    old_guard()\n"
            cp_del = auto_gate.detect_control_plane_touches(
                ["tools/jira_util.py"], repo_root=tmp, jira_util_diff_text=del_diff
            )
            self.assertTrue(cp_del["matched"])
            self.assertIn("gate_verdict", cp_del["jira_verdict_matches"])

    @tst("TST-PRO-185.3")
    def test_auto_escalated_tier_c_writes_tier_a_bundle_escalates_jira_and_advances_stage6(self):
        import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "tools"), exist_ok=True)
            with open(os.path.join(tmp, "tools", "auto_gate.py"), "w", encoding="utf-8") as fh:
                fh.write("# control-plane\n")
            with open(os.path.join(tmp, "tools", "test_auto_gate.py"), "w", encoding="utf-8") as fh:
                fh.write("import unittest\n")

            with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-c", "customfield_10206", None)), \
                 patch("auto_gate.run_python_tests", return_value={"passed": True, "ran": 2, "failing_tests": [], "details": "2 passed"}), \
                 patch("auto_gate.run_android_tests", return_value={"passed": True, "ran": 0, "failing_tests": [], "xml_files": [], "details": "none"}), \
                 patch("auto_gate.get_head_sha", return_value="abc123def456"):
                res = auto_gate.run_automated_gates(
                    ticket_key="ATT-10509",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["tools/auto_gate.py"],
                    write_bundle=True,
                    advance_jira=True,
                )

            self.assertEqual(res["verdict"], "PASS", res)
            self.assertEqual(res["risk_tier"], "tier-a")
            self.assertEqual(res["original_risk_tier"], "tier-c")
            self.assertTrue(res["auto_escalated_to_tier_a"])
            self.assertFalse(res["tier_mismatch_blocked"])

            b_ok, bundle_rel, b_msgs = auto_gate.build_evidence_bundle(res, repo_root=tmp)
            self.assertTrue(b_ok, b_msgs)
            with open(os.path.join(tmp, bundle_rel, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                summary = json.load(sf)
            self.assertEqual(summary["risk_tier"], "tier-a")
            self.assertEqual(summary["original_risk_tier"], "tier-c")
            self.assertTrue(summary["auto_escalated_to_tier_a"])
            self.assertEqual(summary["control_plane_matches"], ["tools/auto_gate.py"])

            # Verify offline commit classifier treats bundle as tier-a
            self.assertEqual(
                vrg._classify_commit_ticket_tier_offline(tmp, "ATT-10509: Control-plane escalation"),
                "tier-a",
            )

            # Verify Jira advancement escalates risk tier to tier-a AND advances to Final Review (Agent)
            with patch("jira_util.set_risk_tier") as mock_set_tier, \
                 patch("jira_util.add_comment") as mock_comment, \
                 patch("jira_util.transition_issue") as mock_trans:
                advanced = auto_gate.advance_jira_after_auto_gate(
                    res, bundle_rel_dir=bundle_rel, role="agent1", repo_root=tmp
                )
            self.assertTrue(advanced)
            mock_set_tier.assert_called_once()
            self.assertEqual(mock_set_tier.call_args[0], ("ATT-10509", "tier-a"))
            self.assertEqual(mock_set_tier.call_args.kwargs["role"], "agent1")
            mock_comment.assert_called_once()
            self.assertIn("ATT-10509 (tier-a)", mock_comment.call_args[0][1])
            mock_trans.assert_called_once_with("ATT-10509", "final review (agent)", role="agent1", inject_context=False)

            # Re-running with --tier tier-c when Jira is ALREADY tier-a WITHOUT a tier_changes.jsonl
            # auto-escalation record MUST fail downgrade check (Finding 1 fail-open bypass prevention).
            with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-a", "customfield_10206", None)), \
                 patch("auto_gate.run_python_tests", return_value={"passed": True, "ran": 2, "failing_tests": [], "details": "2 passed"}), \
                 patch("auto_gate.run_android_tests", return_value={"passed": True, "ran": 0, "failing_tests": [], "xml_files": [], "details": "none"}):
                res_no_log = auto_gate.run_automated_gates(
                    ticket_key="ATT-10509",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["tools/auto_gate.py"],
                    write_bundle=True,
                    advance_jira=True,
                )
            self.assertEqual(res_no_log["verdict"], "FAIL")
            self.assertTrue(res_no_log["tier_mismatch_blocked"])
            self.assertFalse(res_no_log["auto_escalated_to_tier_a"])
            self.assertEqual(res_no_log["original_risk_tier"], "tier-a")

            # WITH an authentic ATT-10509 escalation record in tier_changes.jsonl, re-running with
            # --tier tier-c or --tier tier-a succeeds idempotently and skips duplicate set_risk_tier.
            metrics_dir = os.path.join(tmp, "docs", "engineering", "metrics")
            os.makedirs(metrics_dir, exist_ok=True)
            with open(os.path.join(metrics_dir, "tier_changes.jsonl"), "w", encoding="utf-8") as lf:
                lf.write(json.dumps({
                    "action": "escalate",
                    "actor_role": "agent1",
                    "issue_key": "ATT-10509",
                    "previous_tier": "tier-c",
                    "new_tier": "tier-a",
                    "reason": "ATT-10509 auto-classification: diff touches control-plane path (tools/auto_gate.py)",
                }) + "\n")

            for rerun_cli_tier in ("tier-c", "tier-a"):
                with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-a", "customfield_10206", None)), \
                     patch("auto_gate.run_python_tests", return_value={"passed": True, "ran": 2, "failing_tests": [], "details": "2 passed"}), \
                     patch("auto_gate.run_android_tests", return_value={"passed": True, "ran": 0, "failing_tests": [], "xml_files": [], "details": "none"}):
                    res_rerun = auto_gate.run_automated_gates(
                        ticket_key="ATT-10509",
                        tier=rerun_cli_tier,
                        repo_root=tmp,
                        changed_files=["tools/auto_gate.py"],
                        write_bundle=True,
                        advance_jira=True,
                    )
                self.assertEqual(res_rerun["verdict"], "PASS", (rerun_cli_tier, res_rerun))
                self.assertEqual(res_rerun["risk_tier"], "tier-a")
                self.assertEqual(res_rerun["original_risk_tier"], "tier-c")
                self.assertTrue(res_rerun["auto_escalated_to_tier_a"])
                self.assertFalse(res_rerun["tier_mismatch_blocked"])
                with patch("jira_util.set_risk_tier") as mock_set_tier2, \
                     patch("jira_util.add_comment"), \
                     patch("jira_util.transition_issue") as mock_trans2:
                    self.assertTrue(auto_gate.advance_jira_after_auto_gate(res_rerun, role="agent1", repo_root=tmp))
                mock_set_tier2.assert_not_called()
                mock_trans2.assert_called_once()

    @tst("TST-PRO-185.3")
    def test_finding1_fail_open_governance_bypass_blocked_for_originally_tier_a_and_tier_b(self):
        py_ok = {"passed": True, "ran": 1, "failing_tests": [], "details": "ok"}
        and_ok = {"passed": True, "ran": 0, "failing_tests": [], "xml_files": [], "details": "ok"}

        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "tools"), exist_ok=True)
            with open(os.path.join(tmp, "tools", "auto_gate.py"), "w", encoding="utf-8") as fh:
                fh.write("# cp\n")

            # 1. Originally tier-a ticket passing --tier tier-c or default --tier tier-b MUST be blocked
            for cli_tier in ("tier-c", "tier-b"):
                with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-a", "customfield_10206", None)), \
                     patch("auto_gate.run_python_tests", return_value=py_ok), \
                     patch("auto_gate.run_android_tests", return_value=and_ok):
                    res = auto_gate.run_automated_gates(
                        ticket_key="ATT-19001",
                        tier=cli_tier,
                        repo_root=tmp,
                        changed_files=["tools/auto_gate.py"],
                        write_bundle=True,
                        advance_jira=True,
                    )
                self.assertEqual(res["verdict"], "FAIL", cli_tier)
                self.assertTrue(res["tier_mismatch_blocked"], cli_tier)
                self.assertFalse(res["auto_escalated_to_tier_a"], cli_tier)
                self.assertEqual(res["original_risk_tier"], "tier-a", cli_tier)
                with patch("jira_util.set_risk_tier") as m_st, \
                     patch("jira_util.add_comment") as m_cm, \
                     patch("jira_util.transition_issue") as m_tr:
                    self.assertFalse(auto_gate.advance_jira_after_auto_gate(res, role="agent1", repo_root=tmp))
                m_st.assert_not_called()
                m_cm.assert_not_called()
                m_tr.assert_not_called()

            # 2. Manual (non-ATT-10509) escalation tier-b -> tier-a must NOT unlock tier-b/tier-c bypass
            metrics_dir = os.path.join(tmp, "docs", "engineering", "metrics")
            os.makedirs(metrics_dir, exist_ok=True)
            with open(os.path.join(metrics_dir, "tier_changes.jsonl"), "w", encoding="utf-8") as lf:
                lf.write(json.dumps({
                    "action": "escalate",
                    "issue_key": "ATT-19002",
                    "previous_tier": "tier-b",
                    "new_tier": "tier-a",
                    "reason": "Scope expanded to SQLite schema migration",
                }) + "\n")
            with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-a", "customfield_10206", None)), \
                 patch("auto_gate.run_python_tests", return_value=py_ok), \
                 patch("auto_gate.run_android_tests", return_value=and_ok):
                res_manual = auto_gate.run_automated_gates(
                    ticket_key="ATT-19002",
                    tier="tier-b",
                    repo_root=tmp,
                    changed_files=["tools/auto_gate.py"],
                    write_bundle=True,
                )
            self.assertEqual(res_manual["verdict"], "FAIL")
            self.assertTrue(res_manual["tier_mismatch_blocked"])
            self.assertFalse(res_manual["auto_escalated_to_tier_a"])

            # 3. Originally tier-b ticket passing --tier tier-c MUST be blocked and never forge tier-c
            with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-b", "customfield_10206", None)), \
                 patch("auto_gate.run_python_tests", return_value=py_ok), \
                 patch("auto_gate.run_android_tests", return_value=and_ok):
                res_b_down = auto_gate.run_automated_gates(
                    ticket_key="ATT-19003",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["tools/auto_gate.py"],
                    write_bundle=True,
                )
            self.assertEqual(res_b_down["verdict"], "FAIL")
            self.assertTrue(res_b_down["tier_mismatch_blocked"])
            self.assertFalse(res_b_down["auto_escalated_to_tier_a"])
            self.assertEqual(res_b_down["original_risk_tier"], "tier-b")

            # 4. Legitimate tier-b -> tier-a auto-escalation MUST still enforce docs/engineering/tickets/<KEY>.md
            with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-b", "customfield_10206", None)), \
                 patch("auto_gate.run_python_tests", return_value=py_ok), \
                 patch("auto_gate.run_android_tests", return_value=and_ok):
                res_b_missing_doc = auto_gate.run_automated_gates(
                    ticket_key="ATT-19004",
                    tier="tier-b",
                    repo_root=tmp,
                    changed_files=["tools/auto_gate.py"],
                    write_bundle=True,
                )
            self.assertEqual(res_b_missing_doc["verdict"], "FAIL")
            deliv_chk = next(c for c in res_b_missing_doc["checks"] if c["name"] == "deliverable_lint")
            self.assertFalse(deliv_chk["passed"])
            self.assertIn("Missing Tier B combined deliverable", deliv_chk["details"])

            tickets_dir = os.path.join(tmp, "docs", "engineering", "tickets")
            os.makedirs(tickets_dir, exist_ok=True)
            with open(os.path.join(tickets_dir, "ATT-19004.md"), "w", encoding="utf-8") as df:
                df.write("# ATT-19004\nCombined Tier B deliverable.\n")
            with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-b", "customfield_10206", None)), \
                 patch("auto_gate.run_python_tests", return_value=py_ok), \
                 patch("auto_gate.run_android_tests", return_value=and_ok):
                res_b_ok = auto_gate.run_automated_gates(
                    ticket_key="ATT-19004",
                    tier="tier-b",
                    repo_root=tmp,
                    changed_files=["tools/auto_gate.py"],
                    write_bundle=True,
                )
            self.assertEqual(res_b_ok["verdict"], "PASS", res_b_ok)
            self.assertEqual(res_b_ok["risk_tier"], "tier-a")
            self.assertEqual(res_b_ok["original_risk_tier"], "tier-b")
            self.assertTrue(res_b_ok["auto_escalated_to_tier_a"])

            # 5. Previously auto-escalated tier-b -> tier-a ticket still blocks --tier tier-c downgrade
            with open(os.path.join(metrics_dir, "tier_changes.jsonl"), "a", encoding="utf-8") as lf:
                lf.write(json.dumps({
                    "action": "escalate",
                    "issue_key": "ATT-19004",
                    "previous_tier": "tier-b",
                    "new_tier": "tier-a",
                    "reason": "ATT-10509 auto-classification: control-plane",
                }) + "\n")
            with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-a", "customfield_10206", None)), \
                 patch("auto_gate.run_python_tests", return_value=py_ok), \
                 patch("auto_gate.run_android_tests", return_value=and_ok):
                res_b_rerun_c = auto_gate.run_automated_gates(
                    ticket_key="ATT-19004",
                    tier="tier-c",
                    repo_root=tmp,
                    changed_files=["tools/auto_gate.py"],
                    write_bundle=True,
                )
            self.assertEqual(res_b_rerun_c["verdict"], "FAIL")
            self.assertTrue(res_b_rerun_c["tier_mismatch_blocked"])
            self.assertEqual(res_b_rerun_c["original_risk_tier"], "tier-b")

    @tst("TST-PRO-185.2")
    def test_finding2_all_jira_util_verdict_helpers_and_constants_detected(self):
        # Non-existent cmd_* names must be removed
        self.assertNotIn("cmd_gate_verdict", auto_gate.CONTROL_PLANE_JIRA_VERDICT_FUNCTIONS)
        self.assertNotIn("cmd_final_review_verdict", auto_gate.CONTROL_PLANE_JIRA_VERDICT_FUNCTIONS)

        live_ju = os.path.join(REPO_ROOT, "tools", "jira_util.py")
        spans = auto_gate._jira_util_ast_verdict_spans(live_ju)
        span_by_name = {name: (lo, hi) for lo, hi, name in spans}

        required_symbols = (
            "_require_agent2_role",
            "verify_stage6_pass_verdict",
            "extract_stage6_probe_ids",
            "normalize_stage6_quota_probe",
            "_normalize_probe_id",
            "parse_stage6_provenance_fields",
            "parse_stage6_provenance_from_comments",
            "get_stage6_provenance",
            "validate_clean_review_text",
            "append_post_hoc_rereview_queue_row",
            "_die_stage6",
            "ALLOWED_STAGE6_VENDORS",
            "ALLOWED_STAGE6_FALLBACK_REASONS",
            "CANONICAL_STAGE6_MODELS",
            "KNOWN_PLAN_MODEL_METADATA",
            "KNOWN_STAGE6_PLAN_MODEL_VENDORS",
            "MAX_STAGE6_BOUNCES",
            "STAGE6_OUTAGE_PROBE_STALL_MINUTES",
            "STAGE6_OUTAGE_STALL_THRESHOLD_SECONDS",
            "STAGE6_CIRCUIT_BREAKER_WINDOW_MINUTES",
            "FINAL_REVIEW_PASS_TAG",
            "FINAL_REVIEW_BOUNCE_RE",
            "FINAL_REVIEW_ESCALATED_TAG",
            "infer_vendor_for_model",
            "_verify_bug_stage5_fix_evidence",
            "_resolve_bounce_stage_ids",
            "_resolve_auto_gate_repo_root",
        )
        for sym in required_symbols:
            self.assertIn(sym, span_by_name, f"Missing AST span for {sym}")
            lo, hi = span_by_name[sym]
            # Edit strictly inside body / middle line of multi-line dict (no symbol name on diff line)
            target_line = lo + ((hi - lo) // 2)
            fake_diff = f"@@ -{target_line},1 +{target_line},1 @@\n-    old_val = 1\n+    new_val = 2\n"
            cp = auto_gate.detect_control_plane_touches(
                ["tools/jira_util.py"], repo_root=REPO_ROOT, jira_util_diff_text=fake_diff
            )
            self.assertTrue(cp["matched"], f"Failed to detect edit inside {sym} at line {target_line}")
            self.assertIn(sym, cp["jira_verdict_matches"])

        # Token normalization must strip leading 'def ' prefix cleanly (no 'def <name>' duplicates)
        def_diff = "@@ -1,1 +1,1 @@\n+def _resolve_auto_escalated_origin_tier(ticket_key):\n"
        cp_def = auto_gate.detect_control_plane_touches(
            ["tools/jira_util.py"], repo_root=REPO_ROOT, jira_util_diff_text=def_diff
        )
        self.assertTrue(cp_def["matched"])
        self.assertEqual(cp_def["jira_verdict_matches"], ["_resolve_auto_escalated_origin_tier"])
        self.assertFalse(any(m.startswith("def ") for m in cp_def["jira_verdict_matches"]))

    @tst("TST-PRO-185.3")
    def test_bounce2_cli_tier_a_on_jira_tier_b_or_c_still_escalates_jira_and_enforces_tier_b_deliverable(self):
        py_ok = {"passed": True, "ran": 1, "failing_tests": [], "details": "ok"}
        and_ok = {"passed": True, "ran": 0, "failing_tests": [], "xml_files": [], "details": "ok"}

        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "tools"), exist_ok=True)
            with open(os.path.join(tmp, "tools", "auto_gate.py"), "w", encoding="utf-8") as fh:
                fh.write("# cp\n")

            # 1. Jira=tier-b + CLI --tier tier-a WITHOUT docs/engineering/tickets/<KEY>.md MUST FAIL deliverable_lint
            with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-b", "customfield_10206", None)), \
                 patch("auto_gate.run_python_tests", return_value=py_ok), \
                 patch("auto_gate.run_android_tests", return_value=and_ok):
                res_b_missing = auto_gate.run_automated_gates(
                    ticket_key="ATT-19101",
                    tier="tier-a",
                    repo_root=tmp,
                    changed_files=["tools/auto_gate.py"],
                    write_bundle=True,
                    advance_jira=True,
                )
            self.assertEqual(res_b_missing["verdict"], "FAIL", res_b_missing)
            self.assertTrue(res_b_missing["auto_escalated_to_tier_a"])
            self.assertEqual(res_b_missing["original_risk_tier"], "tier-b")
            self.assertEqual(res_b_missing["jira_risk_tier"], "tier-b")
            deliv_chk = next(c for c in res_b_missing["checks"] if c["name"] == "deliverable_lint")
            self.assertFalse(deliv_chk["passed"])
            self.assertIn("Missing Tier B combined deliverable", deliv_chk["details"])

            # 2. Jira=tier-b + CLI --tier tier-a WITH docs/engineering/tickets/<KEY>.md PASSES and calls set_risk_tier("tier-a")
            tickets_dir = os.path.join(tmp, "docs", "engineering", "tickets")
            os.makedirs(tickets_dir, exist_ok=True)
            with open(os.path.join(tickets_dir, "ATT-19101.md"), "w", encoding="utf-8") as df:
                df.write("# ATT-19101\nCombined Tier B deliverable.\n")
            with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-b", "customfield_10206", None)), \
                 patch("auto_gate.run_python_tests", return_value=py_ok), \
                 patch("auto_gate.run_android_tests", return_value=and_ok):
                res_b_ok = auto_gate.run_automated_gates(
                    ticket_key="ATT-19101",
                    tier="tier-a",
                    repo_root=tmp,
                    changed_files=["tools/auto_gate.py"],
                    write_bundle=True,
                    advance_jira=True,
                )
            self.assertEqual(res_b_ok["verdict"], "PASS", res_b_ok)
            self.assertTrue(res_b_ok["auto_escalated_to_tier_a"])
            self.assertEqual(res_b_ok["original_risk_tier"], "tier-b")
            with patch("jira_util.set_risk_tier") as m_st, \
                 patch("jira_util.add_comment"), \
                 patch("jira_util.transition_issue") as m_tr:
                self.assertTrue(auto_gate.advance_jira_after_auto_gate(res_b_ok, role="agent1", repo_root=tmp))
            m_st.assert_called_once()
            self.assertEqual(m_st.call_args[0], ("ATT-19101", "tier-a"))
            m_tr.assert_called_once_with("ATT-19101", "final review (agent)", role="agent1", inject_context=False)

            # 3. Jira=tier-c + CLI --tier tier-a PASSES with original_risk_tier='tier-c' and calls set_risk_tier("tier-a")
            with patch("auto_gate.resolve_jira_risk_tier", return_value=("tier-c", "customfield_10206", None)), \
                 patch("auto_gate.run_python_tests", return_value=py_ok), \
                 patch("auto_gate.run_android_tests", return_value=and_ok):
                res_c_ok = auto_gate.run_automated_gates(
                    ticket_key="ATT-19102",
                    tier="tier-a",
                    repo_root=tmp,
                    changed_files=["tools/auto_gate.py"],
                    write_bundle=True,
                    advance_jira=True,
                )
            self.assertEqual(res_c_ok["verdict"], "PASS", res_c_ok)
            self.assertTrue(res_c_ok["auto_escalated_to_tier_a"])
            self.assertEqual(res_c_ok["original_risk_tier"], "tier-c")
            with patch("jira_util.set_risk_tier") as m_st2, \
                 patch("jira_util.add_comment"), \
                 patch("jira_util.transition_issue") as m_tr2:
                self.assertTrue(auto_gate.advance_jira_after_auto_gate(res_c_ok, role="agent1", repo_root=tmp))
            m_st2.assert_called_once()
            self.assertEqual(m_st2.call_args[0], ("ATT-19102", "tier-a"))
            m_tr2.assert_called_once_with("ATT-19102", "final review (agent)", role="agent1", inject_context=False)

    @tst("TST-PRO-185.2")
    def test_finding3_shifted_line_numbers_inside_nested_verdict_helper(self):
        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "tools"), exist_ok=True)
            ju_path = os.path.join(tmp, "tools", "jira_util.py")
            base_src = (
                "def helper_above():\n"
                "    return 1\n\n"
                "def final_review_verdict(parent_key, verdict_arg):\n"
                "    def _maybe_queue_same_vendor_fallback():\n"
                "        return 'queued'\n"
                "    return _maybe_queue_same_vendor_fallback()\n"
            )
            with open(ju_path, "w", encoding="utf-8") as fh:
                fh.write(base_src)
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.email", "t@e.com"], cwd=tmp, check=True)
            subprocess.run(["git", "config", "user.name", "T"], cwd=tmp, check=True)
            subprocess.run(["git", "add", "."], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "init"], cwd=tmp, check=True, capture_output=True)
            subprocess.run(["git", "checkout", "-b", "feature/ATT-19099"], cwd=tmp, check=True, capture_output=True)

            # Commit an edit inside nested helper _maybe_queue_same_vendor_fallback
            committed_src = base_src.replace("return 'queued'", "return 'skipped'")
            with open(ju_path, "w", encoding="utf-8") as fh:
                fh.write(committed_src)
            subprocess.run(["git", "add", "."], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-19099: edit nested verdict helper"], cwd=tmp, check=True, capture_output=True)

            # Now insert 30 uncommitted lines ABOVE final_review_verdict in the working tree
            filler = "".join(f"PAD_{i} = {i}\n" for i in range(30))
            with open(ju_path, "w", encoding="utf-8") as fh:
                fh.write(filler + committed_src)

            cp = auto_gate.detect_control_plane_touches(["tools/jira_util.py"], repo_root=tmp, base_ref="develop")
            self.assertTrue(cp["matched"], cp)
            self.assertIn("final_review_verdict", cp["jira_verdict_matches"])

    @tst("TST-PRO-185.1")
    def test_finding4_strip_leading_rel_prefix_mixed_slashes_and_dotfiles(self):
        self.assertEqual(auto_gate._strip_leading_rel_prefix("/./tools/auto_gate.py"), "tools/auto_gate.py")
        self.assertEqual(auto_gate._strip_leading_rel_prefix("///././tools/auto_gate.py"), "tools/auto_gate.py")
        self.assertEqual(auto_gate._strip_leading_rel_prefix("\\.\\tools\\auto_gate.py"), "tools/auto_gate.py")
        self.assertEqual(
            auto_gate._strip_leading_rel_prefix(".agents/rules/aspice_governance.md"),
            ".agents/rules/aspice_governance.md",
        )
        self.assertEqual(
            auto_gate._strip_leading_rel_prefix("/./.agents/rules/aspice_governance.md"),
            ".agents/rules/aspice_governance.md",
        )
        cp = auto_gate.detect_control_plane_touches(
            ["/./tools/auto_gate.py", "/./.agents/rules/aspice_governance.md"],
            repo_root=REPO_ROOT,
        )
        self.assertTrue(cp["matched"])
        self.assertEqual(cp["paths"], [".agents/rules/aspice_governance.md", "tools/auto_gate.py"])


class TestAtt10656SemicolonPackingGuard(unittest.TestCase):
    """ATT-10656 / TST-PRO-129.5: Lexical anti-semicolon-packing guard, git-diff scoping, and run_automated_gates wiring."""

    @tst("TST-PRO-129.5")
    def test_scan_semicolon_packed_lines_lexical_edge_cases_and_kotlin_templates(self):
        """ATT-10656: Lexical scanner catches packed code golf and avoids false positives incl. Kotlin ${...} templates."""
        kt_bad = (
            "val a = 1; val b = 2\n"
            "var flag: Boolean = false; private set\n"
            'val packed = "${a(); b()}"\n'
        )
        self.assertEqual([ln for ln, _ in auto_gate.scan_semicolon_packed_lines(kt_bad, is_kotlin=True)], [1, 2, 3])

        kt_good = (
            "// val a = 1; val b = 2\n"
            "/* outer /* inner; nested; */ still; comment */\n"
            'val mime = "text/csv; charset=utf-8"\n'
            'val tag = "$tagKey:${parts.joinToString(";")}"\n'
            'val quoteCount = "${s.count { it == \'"\' }}"\n'
            'val raw = """\n'
            "    line1; line2\n"
            '    ${parts.joinToString(";")}\n'
            '""""\n'
            'val escaped = "a\\"; b"\n'
            "val ch = ';'\n"
            "enum class Mode {\n"
            "    A, B;\n"
            "    fun label() = name\n"
            "}\n"
        )
        self.assertEqual(auto_gate.scan_semicolon_packed_lines(kt_good, is_kotlin=True), [])

        java_bad = (
            "int a = 1; int b = 2;\n"
            "try { work(); } catch (Exception e) {}\n"
            "if (ok) runA(); else runB();\n"
            "for (Runnable r = () -> { a(); b(); }; ok; step()) {}\n"
        )
        self.assertEqual([ln for ln, _ in auto_gate.scan_semicolon_packed_lines(java_bad, is_kotlin=False)], [1, 2, 3, 4])

        java_good = (
            "// int a = 1; int b = 2;\n"
            "/* a = 1; b = 2; */\n"
            "public int getValue() { return value; }\n"
            "void loop(int n) {\n"
            "    for (int i = 0; i < n; i++) {\n"
            "        step(i);\n"
            "    }\n"
            "    for (\n"
            "        int j = 0;\n"
            "        j < n;\n"
            "        j++\n"
            "    ) {\n"
            "        step(j);\n"
            "    }\n"
            "    try (AutoCloseable a = openA(); AutoCloseable b = openB()) {\n"
            "        use(a, b);\n"
            "    }\n"
            '    String s = "a; b";\n'
            "    char c = ';';\n"
            "}\n"
        )
        self.assertEqual(auto_gate.scan_semicolon_packed_lines(java_good, is_kotlin=False), [])

    @tst("TST-PRO-129.5")
    def test_check_semicolon_packing_git_diff_scoping_staged_unstaged_untracked_renamed(self):
        """ATT-10656: Working-tree merge-base diff scoping + fail-closed untracked/net-new/renamed handling."""
        with tempfile.TemporaryDirectory() as tmp:
            def git(*args):
                proc = subprocess.run(["git", "-C", tmp, *args], capture_output=True, text=True, check=False)
                self.assertEqual(proc.returncode, 0, f"git {args} failed: {proc.stderr}")
                return proc.stdout

            git("init")
            git("config", "user.email", "test@example.com")
            git("config", "user.name", "Test User")

            pkg = os.path.join(tmp, "app", "src", "main", "java", "com", "example")
            os.makedirs(pkg)
            existing_rel = "app/src/main/java/com/example/Existing.kt"
            existing_path = os.path.join(tmp, existing_rel)
            with open(existing_path, "w", encoding="utf-8") as fh:
                fh.write("val legacy1 = 1; val legacy2 = 2\nval clean = 3\n")
            rename_old_rel = "app/src/main/java/com/example/OldName.kt"
            rename_old_path = os.path.join(tmp, rename_old_rel)
            with open(rename_old_path, "w", encoding="utf-8") as fh:
                fh.write("val oldLegacy1 = 1; val oldLegacy2 = 2\nval keep1 = 1\nval keep2 = 2\nval keep3 = 3\n")
            git("add", ".")
            git("commit", "-m", "base")
            git("branch", "base-ref")

            # 1. Existing file: clean unstaged edit ignores untouched legacy line 1
            with open(existing_path, "a", encoding="utf-8") as fh:
                fh.write("val addedClean = 4\n")
            ok_clean, _ = auto_gate.check_semicolon_packing([existing_rel], base_ref="base-ref", repo_root=tmp)
            self.assertTrue(ok_clean)

            # 2. Existing file: unstaged semicolon-packed edit fails on line 4
            with open(existing_path, "a", encoding="utf-8") as fh:
                fh.write("val bad1 = 5; val bad2 = 6\n")
            ok_unstaged, viol_unstaged = auto_gate.check_semicolon_packing([existing_rel], base_ref="base-ref", repo_root=tmp)
            self.assertFalse(ok_unstaged)
            self.assertTrue(any(":4:" in v for v in viol_unstaged), viol_unstaged)
            self.assertFalse(any(":1:" in v for v in viol_unstaged), viol_unstaged)

            # 3. Existing file: staged semicolon-packed edit still fails
            git("add", existing_rel)
            ok_staged, viol_staged = auto_gate.check_semicolon_packing([existing_rel], base_ref="base-ref", repo_root=tmp)
            self.assertFalse(ok_staged)
            self.assertTrue(any(":4:" in v for v in viol_staged), viol_staged)

            # 4. Untracked net-new file (NOT git-added) fails closed (never fails open!)
            untracked_rel = "app/src/main/java/com/example/UntrackedNew.kt"
            with open(os.path.join(tmp, untracked_rel), "w", encoding="utf-8") as fh:
                fh.write("val u1 = 1; val u2 = 2\n")
            ok_untracked, viol_untracked = auto_gate.check_semicolon_packing(
                [untracked_rel], base_ref="base-ref", repo_root=tmp
            )
            self.assertFalse(ok_untracked)
            self.assertTrue(any("UntrackedNew.kt:1:" in v for v in viol_untracked), viol_untracked)

            # 5. Staged net-new file also fails closed
            git("add", untracked_rel)
            ok_staged_new, viol_staged_new = auto_gate.check_semicolon_packing(
                [untracked_rel], base_ref="base-ref", repo_root=tmp
            )
            self.assertFalse(ok_staged_new)
            self.assertTrue(any("UntrackedNew.kt:1:" in v for v in viol_staged_new), viol_staged_new)

            # 6. Renamed file (-M): untouched legacy line 1 passes; newly added packed line fails
            rename_new_rel = "app/src/main/java/com/example/NewName.kt"
            git("mv", rename_old_rel, rename_new_rel)
            rename_new_path = os.path.join(tmp, rename_new_rel)
            with open(rename_new_path, "a", encoding="utf-8") as fh:
                fh.write("val cleanAfterRename = 4\n")
            ok_ren_clean, viol_ren_clean = auto_gate.check_semicolon_packing(
                [rename_new_rel], base_ref="base-ref", repo_root=tmp
            )
            self.assertTrue(ok_ren_clean, viol_ren_clean)
            with open(rename_new_path, "a", encoding="utf-8") as fh:
                fh.write("val badAfterRename1 = 5; val badAfterRename2 = 6\n")
            ok_ren_bad, viol_ren_bad = auto_gate.check_semicolon_packing(
                [rename_new_rel], base_ref="base-ref", repo_root=tmp
            )
            self.assertFalse(ok_ren_bad)
            self.assertTrue(any("NewName.kt:6:" in v for v in viol_ren_bad), viol_ren_bad)

    @tst("TST-PRO-129.5")
    def test_run_gate_wires_semicolon_packing_check_and_fails_on_violation(self):
        """ATT-10656: run_automated_gates() executes semicolon_packing check and blocks overall PASS on violation."""
        with tempfile.TemporaryDirectory() as tmp:
            pkg = os.path.join(tmp, "app", "src", "main", "java", "com", "example")
            os.makedirs(pkg)
            bad_rel = "app/src/main/java/com/example/Packed.kt"
            with open(os.path.join(tmp, bad_rel), "w", encoding="utf-8") as fh:
                fh.write("val a = 1; val b = 2\n")
            res = auto_gate.run_automated_gates(
                "ATT-9991",
                tier="tier-c",
                repo_root=tmp,
                base_ref=None,
                changed_files=[bad_rel],
                run_tests=False,
                run_detekt=False,
                jira_tier="tier-c",
            )
            semi_checks = [c for c in res["checks"] if c["name"] == "semicolon_packing"]
            self.assertEqual(len(semi_checks), 1)
            self.assertFalse(semi_checks[0]["passed"])
            self.assertEqual(res["verdict"], "FAIL")


class TestAtt10282ControlPlaneAndDiscoveryHardening(unittest.TestCase):
    """ATT-10282 / TST-PRO-188.1, .2, .5: Control-plane parity, 2-hop reverse-dep selection, Hoechstmass discovery, and portable paths."""

    @tst("TST-PRO-188.1")
    def test_extracted_control_plane_modules_escalate_and_select_tests(self):
        import ast
        import glob

        # AST-based parity: EVERY tools/_jira/*.py file defining any CONTROL_PLANE_JIRA_VERDICT_FUNCTIONS
        # or CONTROL_PLANE_JIRA_VERDICT_CONSTANTS (including reservations, issues_and_releases, weekly_reviews)
        # MUST trigger tier-a control-plane escalation.
        verdict_syms = set(auto_gate.CONTROL_PLANE_JIRA_VERDICT_FUNCTIONS) | set(
            auto_gate.CONTROL_PLANE_JIRA_VERDICT_CONSTANTS
        )
        verdict_defining_files = set()
        for abs_fp in sorted(glob.glob(os.path.join(REPO_ROOT, "tools", "_jira", "*.py"))):
            rel = os.path.relpath(abs_fp, REPO_ROOT).replace(os.sep, "/")
            with open(abs_fp, "r", encoding="utf-8") as fh:
                tree = ast.parse(fh.read(), filename=rel)
            for node in tree.body:
                if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)) and node.name in verdict_syms:
                    verdict_defining_files.add(rel)
                elif isinstance(node, ast.Assign):
                    for tgt in node.targets:
                        if isinstance(tgt, ast.Name) and tgt.id in verdict_syms:
                            verdict_defining_files.add(rel)

        for expected_rel in (
            "tools/_jira/reservations.py",
            "tools/_jira/issues_and_releases.py",
            "tools/_jira/weekly_reviews.py",
            "tools/_jira/stage_gates.py",
        ):
            self.assertIn(expected_rel, verdict_defining_files, f"Expected verdict symbol in {expected_rel}")

        for rel in sorted(verdict_defining_files) + [
            "tools/_jira/stage_transitions.py",
            "tools/_jira/qa_audit.py",
            "tools/_jira/cli.py",
            "tools/_jira/diagnostics.py",
            "tools/_governance/diagnostics.py",
            "tools/_governance/tst_evidence_verify.py",
        ]:
            cp = auto_gate.detect_control_plane_touches([rel], repo_root=REPO_ROOT)
            self.assertTrue(cp["matched"], f"Expected control-plane escalation for {rel}: {cp}")

        jira_sel = auto_gate.select_dependent_tests(["tools/_jira/diagnostics.py"], repo_root=REPO_ROOT)
        self.assertIn("tools/test_jira_util.py", jira_sel["python_tests"])
        self.assertIn("tools/test_jira_accounts.py", jira_sel["python_tests"])

        gov_sel = auto_gate.select_dependent_tests(["tools/_governance/diagnostics.py"], repo_root=REPO_ROOT)
        self.assertIn("tools/test_verify_requirement_governance.py", gov_sel["python_tests"])

    @tst("TST-PRO-188.2")
    def test_hoechstmass_any_path_selects_all_hoechstmass_tests(self):
        expected = {
            "tools/hoechstmass/tools/test_hoechstmass_tools.py",
            "tools/hoechstmass/tools/test_review_tool.py",
            "tools/hoechstmass/tools/test_sprint_metrics.py",
        }
        for changed in (
            "tools/hoechstmass/hoechstmass_config.json",
            "tools/hoechstmass/docs/project_protocol.md",
            "tools/hoechstmass/tools/locked_build_merge.py",
        ):
            sel = auto_gate.select_dependent_tests([changed], repo_root=REPO_ROOT)
            self.assertTrue(
                expected.issubset(set(sel["python_tests"])),
                f"Expected all Hoechstmass test suites for {changed}, got {sel['python_tests']}",
            )

    @tst("TST-PRO-188.5")
    def test_no_hardcoded_developer_home_path_in_test_auto_gate(self):
        with open(os.path.abspath(__file__), encoding="utf-8") as fh:
            src = fh.read()
        self.assertNotIn("/home/" + "rainer/", src)

    def test_banalservice_core_auto_escalates_tier_a_and_excludes_ui(self):
        core = auto_gate.detect_control_plane_touches([
            "app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/CscRevolutionTracker.kt",
        ])
        self.assertTrue(core["matched"])
        self.assertTrue(any("banalservice core -> tier-a" in r for r in core["reasons"]))

        ui_only = auto_gate.detect_control_plane_touches([
            "app/src/main/java/com/atrainingtracker/banalservice/ui/devices/editdevice/EditDeviceScreen.kt",
            "app/src/main/java/com/atrainingtracker/banalservice/helpers/UIHelper.java",
        ])
        self.assertFalse(ui_only["matched"])

        replay_sel = auto_gate.select_dependent_tests([
            "app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/BTLEBikeDevice.java",
        ], repo_root=REPO_ROOT)
        self.assertIn(
            "com.atrainingtracker.banalservice.replay.OfflineTelemetryReplayHarnessTest",
            replay_sel["android_tests"],
        )

    @tst("TST-PRO-192.3")
    def test_att_10407_device_testing_python_change_and_reverse_dep_discovery(self):
        """ATT-10407 / TST-PRO-192.3: auto_gate detects device_testing/*.py changes and selects dependent tests."""
        self.assertTrue(auto_gate.has_python_changes(["device_testing/agent_emulator.py"], repo_root=REPO_ROOT))
        sel_emu = auto_gate.select_dependent_tests(["device_testing/agent_emulator.py"], repo_root=REPO_ROOT)
        self.assertIn("device_testing/test_agent_emulator.py", sel_emu["python_tests"])
        sel_hr = auto_gate.select_dependent_tests(["device_testing/ble_hr_simulator.py"], repo_root=REPO_ROOT)
        self.assertIn("device_testing/test_ble_hr_simulator.py", sel_hr["python_tests"])
        self.assertIn("device_testing/test_replay_workout.py", sel_hr["python_tests"])


class TestATT11028IsolatedHeavySuiteTimeoutFloor(unittest.TestCase):
    """ATT-11028 / TST-PRO-193.2: ISOLATED_HEAVY_SUITES 2400s timeout floor, env override, TimeoutExpired->124, and --cmd-timeout CLI."""

    SLOW_FQCN = "com.atrainingtracker.banalservice.replay.OfflineTelemetryCorpusSlowReplayTest"

    @tst("TST-PRO-193.2")
    def test_resolve_android_batch_timeout_floor_and_env_override(self):
        import io
        regular = ["com.example.AlphaTest", "com.example.BetaTest"]
        heavy = [self.SLOW_FQCN]

        self.assertEqual(auto_gate.DEFAULT_ANDROID_BATCH_TIMEOUT_SEC, 1800)
        self.assertEqual(auto_gate.ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_SEC, 2400)

        # Default timeouts: 1800s regular vs 2400s isolated heavy suite
        self.assertEqual(auto_gate.resolve_android_batch_timeout(regular, env={}), 1800)
        self.assertEqual(auto_gate.resolve_android_batch_timeout(heavy, env={}), 2400)

        # Lower --cmd-timeout (1500s) stays 1500s on regular batches but raises to 2400s on heavy batch
        self.assertEqual(auto_gate.resolve_android_batch_timeout(regular, cmd_timeout=1500, env={}), 1500)
        self.assertEqual(auto_gate.resolve_android_batch_timeout(heavy, cmd_timeout=1500, env={}), 2400)

        # Higher --cmd-timeout (3600s) is preserved for both
        self.assertEqual(auto_gate.resolve_android_batch_timeout(regular, cmd_timeout=3600, env={}), 3600)
        self.assertEqual(auto_gate.resolve_android_batch_timeout(heavy, cmd_timeout=3600, env={}), 3600)

        # Positive env override raises floor; malformed/non-positive env falls back safely to 2400s
        env_key = auto_gate.ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_ENV
        self.assertEqual(auto_gate.resolve_android_batch_timeout(heavy, cmd_timeout=1500, env={env_key: "3000"}), 3000)
        self.assertEqual(auto_gate.resolve_android_batch_timeout(regular, cmd_timeout=1500, env={env_key: "3000"}), 1500)
        for bad_val in ("not-a-number", "0", "-50", "inf", "nan"):
            with patch("sys.stderr", io.StringIO()) as err_buf:
                self.assertEqual(auto_gate.resolve_android_batch_timeout(heavy, env={env_key: bad_val}), 2400)
            self.assertIn("WARNING", err_buf.getvalue())

        # Validation rejects cmd_timeout < 1
        with self.assertRaises(ValueError):
            auto_gate.resolve_android_batch_timeout(regular, cmd_timeout=0, env={})

    @tst("TST-PRO-193.2")
    def test_run_android_tests_applies_batch_timeouts_handles_timeout_expired_and_validates_args(self):
        import io
        # Empty test_classes early return includes batch_timeouts_sec=[] and validates cmd_timeout < 1
        empty_res = auto_gate.run_android_tests([], repo_root=REPO_ROOT)
        self.assertEqual(empty_res.get("batch_timeouts_sec"), [])
        with self.assertRaises(ValueError):
            auto_gate.run_android_tests([], repo_root=REPO_ROOT, cmd_timeout=0)
        with self.assertRaises(ValueError):
            auto_gate.run_automated_gates("ATT-11028", cmd_timeout=0)

        with tempfile.TemporaryDirectory() as tmp:
            xml_dir = os.path.join(tmp, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(xml_dir, exist_ok=True)
            seen_timeouts = []

            def fake_run_pass(cmd, cwd, timeout=900):
                seen_timeouts.append(timeout)
                # Emit passing JUnit XML for every --tests filter in cmd
                for idx, tok in enumerate(cmd):
                    if tok == "--tests" and idx + 1 < len(cmd):
                        tc = cmd[idx + 1]
                        with open(os.path.join(xml_dir, f"TEST-{tc}.xml"), "w", encoding="utf-8") as fh:
                            fh.write(f'<testsuite name="{tc}" tests="1" failures="0" errors="0" skipped="0"><testcase classname="{tc}" name="ok" time="0.1"/></testsuite>')
                return 0, "", ""

            with patch.dict(os.environ, {}, clear=False), \
                 patch.object(auto_gate, "_run_cmd", side_effect=fake_run_pass):
                os.environ.pop(auto_gate.ISOLATED_HEAVY_SUITE_MIN_TIMEOUT_ENV, None)
                res = auto_gate.run_android_tests(
                    ["com.example.AlphaTest", self.SLOW_FQCN],
                    repo_root=tmp,
                    cmd_timeout=1500,
                )
            self.assertTrue(res["passed"])
            self.assertEqual(seen_timeouts, [1500, 2400])
            self.assertEqual(res["batch_timeouts_sec"], [1500, 2400])

            # subprocess.TimeoutExpired converts cleanly to rc=124 structured failure
            def fake_run_timeout(cmd, cwd, timeout=900):
                raise subprocess.TimeoutExpired(cmd=cmd, timeout=timeout)

            with patch.object(auto_gate, "_run_cmd", side_effect=fake_run_timeout):
                t_res = auto_gate.run_android_tests([self.SLOW_FQCN], repo_root=tmp, cmd_timeout=1500)
            self.assertFalse(t_res["passed"])
            self.assertEqual(t_res["batch_timeouts_sec"], [2400])
            self.assertTrue(any("timed out after 2400s (rc=124)" in msg for msg in t_res["failing_tests"]))

        # CLI --cmd-timeout parsing threads to run_automated_gates and rejects <= 0
        with patch.object(auto_gate, "run_automated_gates", return_value={"verdict": "PASS", "checks": [], "ticket_key": "ATT-11028", "risk_tier": "tier-a", "commit_sha": "abc"}) as mock_gate, \
             patch("sys.stdout", io.StringIO()):
            rc = auto_gate.main(["--ticket", "ATT-11028", "--tier", "tier-a", "--cmd-timeout", "1500", "--json"])
        self.assertEqual(rc, 0)
        self.assertEqual(mock_gate.call_args.kwargs.get("cmd_timeout"), 1500)
        with patch("sys.stderr", io.StringIO()):
            with self.assertRaises(SystemExit) as cm_cli:
                auto_gate.main(["--ticket", "ATT-11028", "--cmd-timeout", "0"])
        self.assertEqual(cm_cli.exception.code, 2)


class TestATT11087SlowCorpusAndTransitiveUiCap(unittest.TestCase):
    """ATT-11087 / TST-PRO-194.1, .3, .4: Slow-corpus deferral, non-UI transitive UI Robolectric cap, and compile parity fallback."""

    FAST_FQCN = "com.atrainingtracker.banalservice.replay.OfflineTelemetryReplayHarnessTest"
    SLOW_FQCN = "com.atrainingtracker.banalservice.replay.OfflineTelemetryCorpusSlowReplayTest"

    @tst("TST-PRO-194.1")
    def test_slow_corpus_deferral_direct_import_guard_opt_in_and_direct_edit(self):
        import io
        # Directly imported prod class (PhoneRawTelemetryReader) still defers slow corpus by default
        prod = "app/src/main/java/com/atrainingtracker/banalservice/devices/raw/PhoneRawTelemetryReader.kt"
        sel_def = auto_gate.select_dependent_tests([prod], repo_root=REPO_ROOT, max_android_suites=0)
        self.assertIn(self.FAST_FQCN, sel_def["android_tests"])
        self.assertNotIn(self.SLOW_FQCN, sel_def["android_tests"])
        self.assertEqual(sel_def["deferred_slow_corpus_suites"], [self.SLOW_FQCN])
        self.assertIn(self.SLOW_FQCN, sel_def["deferred_suites"])

        # Direct edit to OfflineTelemetryCorpusSlowReplayTest.kt runs unconditionally
        slow_rel = "app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryCorpusSlowReplayTest.kt"
        sel_dir = auto_gate.select_dependent_tests([slow_rel], repo_root=REPO_ROOT)
        self.assertIn(self.SLOW_FQCN, sel_dir["android_tests"])
        self.assertEqual(sel_dir["deferred_slow_corpus_suites"], [])

        # CLI --include-slow-corpus & --full-transitive-ui thread cleanly to run_automated_gates
        with patch.object(auto_gate, "run_automated_gates", return_value={"verdict": "PASS", "checks": [], "ticket_key": "ATT-11087", "risk_tier": "tier-a", "commit_sha": "abc"}) as mock_gate, \
             patch("sys.stdout", io.StringIO()):
            rc = auto_gate.main(["--ticket", "ATT-11087", "--tier", "tier-a", "--include-slow-corpus", "--full-transitive-ui", "--json"])
        self.assertEqual(rc, 0)
        self.assertTrue(mock_gate.call_args.kwargs.get("include_slow_corpus"))
        self.assertTrue(mock_gate.call_args.kwargs.get("full_transitive_ui"))

    @tst("TST-PRO-194.3")
    def test_non_ui_transitive_ui_robolectric_cap_and_non_ui_dir_ui_guards(self):
        # Non-/ui/ UI prod & test paths are NOT treated as pure non-UI while is_ui_touching() stays unchanged
        for path in (
            "app/src/main/java/com/atrainingtracker/trainingtracker/activities/MainActivity.kt",
            "app/src/main/java/com/atrainingtracker/trainingtracker/fragments/TrackFragment.kt",
            "app/src/main/java/com/atrainingtracker/trainingtracker/views/ZoneGaugeView.java",
            "app/src/main/java/com/atrainingtracker/trainingtracker/dialogs/ConfirmDialog.java",
            "app/src/main/java/com/atrainingtracker/banalservice/helpers/UIHelper.java",
            "app/src/main/res/values-de/strings.xml",
            "app/src/main/res/menu/main_menu.xml",
            "app/src/test/java/com/atrainingtracker/trainingtracker/activities/MainActivityTest.kt",
        ):
            self.assertTrue(auto_gate.has_ui_prod_or_test_changes([path]), path)
        self.assertFalse(auto_gate.is_ui_touching(["app/src/main/res/values-de/strings.xml"]))
        self.assertFalse(auto_gate.has_ui_prod_or_test_changes(["app/src/main/java/com/atrainingtracker/trainingtracker/repositories/WorkoutRepository.kt"]))

        with tempfile.TemporaryDirectory() as tmp:
            def _write(rel, content):
                full = os.path.join(tmp, rel)
                os.makedirs(os.path.dirname(full), exist_ok=True)
                with open(full, "w", encoding="utf-8") as fh:
                    fh.write(content)

            _write("app/src/main/java/com/demo/repositories/FooRepository.kt", "package com.demo.repositories\nclass FooRepository\n")
            _write("app/src/main/java/com/demo/ui/FooViewModel.kt", "package com.demo.ui\nimport com.demo.repositories.FooRepository\nclass FooViewModel(val r: FooRepository)\n")
            _write("app/src/test/java/com/demo/repositories/FooRepositoryTest.kt", "package com.demo.repositories\nimport org.junit.Test\nclass FooRepositoryTest { @Test fun ok() {} }\n")
            _write("app/src/test/java/com/demo/ui/FooViewModelTest.kt", "package com.demo.ui\nimport org.junit.Test\nclass FooViewModelTest { val vm: FooViewModel? = null; @Test fun ok() {} }\n")
            _write("app/src/test/java/com/demo/ui/FooScreenTest.kt", "package com.demo.ui\nimport org.junit.Test\nimport org.junit.runner.RunWith\nimport org.robolectric.RobolectricTestRunner\n@RunWith(RobolectricTestRunner::class)\nclass FooScreenTest { val vm: FooViewModel? = null; @Test fun ok() {} }\n")
            _write("app/src/test/java/com/demo/ui/DirectRepoUiRoboTest.kt", "package com.demo.ui\nimport com.demo.repositories.FooRepository\nimport org.junit.Test\nimport org.junit.runner.RunWith\nimport org.robolectric.RobolectricTestRunner\n@RunWith(RobolectricTestRunner::class)\nclass DirectRepoUiRoboTest { val r: FooRepository? = null; @Test fun ok() {} }\n")

            repo_rel = "app/src/main/java/com/demo/repositories/FooRepository.kt"
            sel_def = auto_gate.select_dependent_tests([repo_rel], repo_root=tmp)
            self.assertIn("com.demo.repositories.FooRepositoryTest", sel_def["android_tests"])
            self.assertIn("com.demo.ui.FooViewModelTest", sel_def["android_tests"])
            self.assertIn("com.demo.ui.DirectRepoUiRoboTest", sel_def["android_tests"])
            self.assertNotIn("com.demo.ui.FooScreenTest", sel_def["android_tests"])
            self.assertEqual(sel_def["deferred_transitive_ui_robolectric_suites"], ["com.demo.ui.FooScreenTest"])
            self.assertEqual(sel_def["deferred_transitive_ui_robolectric_count"], 1)

            # --full-transitive-ui retains transitive UI Robolectric suite
            sel_full = auto_gate.select_dependent_tests([repo_rel], repo_root=tmp, full_transitive_ui=True)
            self.assertIn("com.demo.ui.FooScreenTest", sel_full["android_tests"])
            self.assertEqual(sel_full["deferred_transitive_ui_robolectric_count"], 0)

            # Touching an Activity or res/values/ file alongside repo_rel disables pure non-UI deferral
            for ui_trigger in ("app/src/main/java/com/demo/activities/MainActivity.kt", "app/src/main/res/values/strings.xml"):
                sel_ui = auto_gate.select_dependent_tests([repo_rel, ui_trigger], repo_root=tmp)
                self.assertIn("com.demo.ui.FooScreenTest", sel_ui["android_tests"], ui_trigger)

    @tst("TST-PRO-194.4")
    def test_compile_parity_fallback_pre_early_return_and_telemetry(self):
        with tempfile.TemporaryDirectory() as tmp:
            seen_cmds = []
            with patch.object(auto_gate, "_run_cmd", side_effect=lambda cmd, cwd, timeout=900: (seen_cmds.append(cmd) or (0, "", ""))):
                res_ok = auto_gate.run_android_tests([], repo_root=tmp, require_unit_test_compile_parity=True)
            self.assertTrue(res_ok["passed"] and res_ok["unit_test_compile_parity_ran"])
            self.assertEqual(seen_cmds, [["./gradlew", ":app:compilePlayDebugUnitTestKotlin"]])

            with patch.object(auto_gate, "_run_cmd", return_value=(1, "", "compile error")):
                res_fail = auto_gate.run_android_tests([], repo_root=tmp, require_unit_test_compile_parity=True)
            self.assertFalse(res_fail["passed"])
            self.assertTrue(any(":app:compilePlayDebugUnitTestKotlin failed (rc=1)" in m for m in res_fail["failing_tests"]))

            with patch.object(auto_gate, "_run_cmd", side_effect=subprocess.TimeoutExpired(cmd=["./gradlew"], timeout=60)):
                res_to = auto_gate.run_android_tests([], repo_root=tmp, cmd_timeout=60, require_unit_test_compile_parity=True)
            self.assertFalse(res_to["passed"])
            self.assertTrue(any("timed out after 60s (rc=124)" in m for m in res_to["failing_tests"]))

            def _emit_xml(xml_dir, fqcn):
                os.makedirs(xml_dir, exist_ok=True)
                with open(os.path.join(xml_dir, f"TEST-{fqcn}.xml"), "w", encoding="utf-8") as fh:
                    fh.write(f'<testsuite name="{fqcn}" tests="1" failures="0" errors="0" skipped="0"><testcase classname="{fqcn}" name="ok" time="0.1"/></testsuite>')

            # Normal Play batch skips redundant extra compile command
            play_cmds, play_xml = [], os.path.join(tmp, "app/build/test-results/testDebugUnitTest")
            with patch.object(auto_gate, "_run_cmd", side_effect=lambda cmd, cwd, timeout=900: (play_cmds.append(cmd), _emit_xml(play_xml, "com.example.AlphaTest"), (0, "", ""))[2]):
                res_play = auto_gate.run_android_tests(["com.example.AlphaTest"], repo_root=tmp, require_unit_test_compile_parity=True)
            self.assertTrue(res_play["passed"] and not res_play["unit_test_compile_parity_ran"])
            self.assertEqual(len(play_cmds), 1)

            # Opensource-only pending test still triggers :app:compilePlayDebugUnitTestKotlin fallback
            os_test = os.path.join(tmp, "app/src/testOpensource/java/com/example/OsOnlyTest.kt")
            os.makedirs(os.path.dirname(os_test), exist_ok=True)
            with open(os_test, "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass OsOnlyTest\n")
            os_cmds, os_xml = [], os.path.join(tmp, "app/build/test-results/testOpensourceDebugUnitTest")
            def fake_os(cmd, cwd, timeout=900):
                os_cmds.append(cmd)
                if ":app:testOpensourceDebugUnitTest" in cmd:
                    _emit_xml(os_xml, "com.example.OsOnlyTest")
                return 0, "", ""
            with patch.object(auto_gate, "_run_cmd", side_effect=fake_os):
                res_os = auto_gate.run_android_tests(["com.example.OsOnlyTest"], repo_root=tmp, require_unit_test_compile_parity=True)
            self.assertTrue(res_os["passed"] and res_os["unit_test_compile_parity_ran"])
            self.assertIn(["./gradlew", ":app:compilePlayDebugUnitTestKotlin"], os_cmds)

            md = auto_gate.render_gate_report_markdown({
                "ticket_key": "ATT-11087", "risk_tier": "tier-a", "verdict": "PASS",
                "commit_sha": "abcdef123456", "run_started_utc": "2026-12-31T18:00:00Z", "checks": [],
                "deferred_slow_corpus_suites": [self.SLOW_FQCN], "deferred_transitive_ui_robolectric_count": 12,
            })
            self.assertIn("Slow-Corpus Replay Deferral (ATT-11087)", md)
            self.assertIn("Non-UI Transitive UI Robolectric Cap (ATT-11087)", md)


if __name__ == "__main__":
    unittest.main()
