#!/usr/bin/env python3
"""
test_verify_requirement_governance.py

Automated unit test suite verifying Chesterton's Fence requirement archaeology governance
tooling (tools/verify_requirement_governance.py) per REQ-PRO-022 and TST-PRO-015.

Scenarios tested:
  1. Valid Full Archaeology: Modifying an existing requirement with all 4 mandatory fields passes (exit code 0).
  2. Missing / Blank Field: Missing or empty fields fail with exit code 1 and schema diagnostics.
  3. Net-New Requirement Invariance: Novel requirements added without base presence bypass archaeology cleanly.
  4. Diff Hunk Parsing: Accurately distinguishes modified vs added vs deleted requirement rows.
  5. Standard Library Footprint Invariant: Zero external pip dependencies; imports only standard library.
"""

import contextlib
import datetime
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

import tools.verify_requirement_governance as vrg
from tools.verify_requirement_governance import (
    tst,
    ALLOWED_ENGINEERING_ENTRIES,
    LEGACY_DUPLICATE_IDS,
    LEGACY_DANGLING_TST_REFS,
    LEGACY_DANGLING_REQ_REFS,
    find_dangling_references,
    main as governance_cli_main,
    verify_dangling_references,
    find_duplicate_heading_ids,
    parse_diff_requirements,
    parse_iso_week,
    parse_work_product_header,
    recalculate_master_index_tables,
    resolve_weekly_base_ref,
    tst,
    validate_archaeology_section,
    verify_architecture_and_system_specs,
    verify_composable_islands,
    verify_engineering_directory_structure,
    verify_living_doc_directory_layout,
    verify_gate_records,
    verify_governance,
    verify_master_table_parity,
    verify_post_hoc_rereview_queue_completeness,
    verify_qa_audits,
    verify_repository_encapsulation,
    verify_retro_write_allowlist,
    verify_sprint_metrics,
    verify_independent_reviews,
    verify_sensor_type_javadocs,
    verify_unique_ids,
    validate_impact_analysis_section,
    verify_stage1_impact_analysis,
    calculate_traceability_coverage,
    extract_test_code_tags,
    format_coverage_markdown,
    format_coverage_json,
    verify_coverage_thresholds,
    verify_tests_field_format,
    CoverageCategoryResult,
    TraceabilityCoverageReport,
    LEGACY_UNGROUNDED_VERIFIED_REQS,
    LEGACY_UNBACKED_VERIFIED_TSTS,
    triage_unbacked_verified_tsts,
    extract_living_test_ids,
    find_ungrounded_verified_requirements,
    verify_requirement_evidence_status,
    verify_system_software_traceability,
    SWE_DERIVED_PREFIXES,
    SWE_DERIVED_PREFIX_RATIONALES,
    SYSTEM_REFINED_PREFIXES,
    ALLOWED_PRIORITIES,
    ALLOWED_TYPES,
    ALLOWED_VERIFICATION_METHODS,
    find_missing_requirement_attributes,
    verify_requirement_attributes,
    find_traceability_orphans,
    load_traceability_baseline,
    verify_traceability_orphans,
    TraceabilityOrphansResult,
    parse_junit_xml_results,
    correlate_test_results_to_tsts,
    verify_verified_test_evidence,
    has_verified_test_evidence,
    verify_test_evidence,
    LEGACY_UNBACKED_VERIFIED_TSTS,
    find_code_traceability_orphans,
    verify_code_traceability_orphans,
    verify_shard_header_counts,
    verify_shard_sizes,
    verify_req_descriptions,
    calculate_req_field_coverage,
    format_req_field_coverage,
    discover_governed_work_products,
    parse_work_product_header,
    parse_last_approved_baseline,
    parse_working_tip_state,
    bump_work_product_header_on_edit,
    verify_work_product_headers,
    verify_conflict_markers,
    verify_commit_hygiene,
)


# Linked test specs: TST-PRO-085, TST-PRO-086
class TestRequirementGovernance(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls._synth_repo_tmp = tempfile.TemporaryDirectory()
        root = cls._synth_repo_tmp.name
        os.makedirs(os.path.join(root, "docs", "requirements"), exist_ok=True)
        os.makedirs(os.path.join(root, "docs", "tests"), exist_ok=True)
        os.makedirs(os.path.join(root, "docs", "system"), exist_ok=True)
        os.makedirs(os.path.join(root, "docs", "engineering", "test_evidence"), exist_ok=True)
        os.makedirs(os.path.join(root, "app", "src", "main", "java", "com", "example", "ui"), exist_ok=True)
        os.makedirs(os.path.join(root, "app", "src", "main", "java", "com", "example", "data"), exist_ok=True)
        _wp_hdr = (
            "**Document ID**: `DOC-SYNTH-001`  \n"
            "**Version**: 1.0.0  \n"
            "**Status**: Reviewed  \n"
            "**Approver**: Pending PO Sign-Off  \n\n"
        )
        _wp_ch = "\n## Change History\n| Version | Date | Author | Ticket | Summary |\n| :--- | :--- | :--- | :--- | :--- |\n| `1.0.0` | 2026-12-01 | Test | `ATT-100` | Init |\n"
        with open(os.path.join(root, "docs", "engineering", "test_evidence", "README.md"), "w", encoding="utf-8") as f:
            f.write("# Test Evidence\n")
        with open(os.path.join(root, "docs", "architecture.md"), "w", encoding="utf-8") as f:
            f.write("# Architecture\n\n" + _wp_hdr + "## System Components\n- SampleScreen\n- SampleRepository\n" + _wp_ch)
        with open(os.path.join(root, "docs", "system", "sysreq_core.md"), "w", encoding="utf-8") as f:
            f.write("# System Requirements\n\n" + _wp_hdr + "### SYSREQ-TRK-001: Core Telemetry\n" + _wp_ch)
        with open(os.path.join(root, "docs", "system", "system_architecture.md"), "w", encoding="utf-8") as f:
            f.write("# System Architecture\n\n" + _wp_hdr + "Allocates `SYSREQ-TRK-001` to Core.\n" + _wp_ch)
        with open(os.path.join(root, "docs", "requirements", "req_sample.md"), "w", encoding="utf-8") as f:
            f.write(
                "# Sample Requirements\n\n"
                "**Document ID**: `DOC-REQ-SAMPLE`  \n"
                "**Version**: 1.0.0  \n"
                "**Status**: Reviewed  \n"
                "**Approver**: Pending PO Sign-Off  \n\n"
                "**Total Requirements**: 1\n\n"
                "### REQ-TRK-001: Sample Telemetry (`ATT-100`) [Planned]\n"
                "- **Priority**: High\n"
                "- **Type**: Functional\n"
                "- **Verification Method**: Unit\n"
                "- **System Requirement(s)**: `SYSREQ-TRK-001`\n"
                "- **Tests**: `TST-TRK-001`\n"
                "- **Description**: The tracker SHALL sample telemetry deterministically.\n"
                + _wp_ch
            )
        with open(os.path.join(root, "docs", "tests", "tst_sample.md"), "w", encoding="utf-8") as f:
            f.write(
                "# Sample Tests\n\n"
                "**Document ID**: `DOC-TST-SAMPLE`  \n"
                "**Version**: 1.0.0  \n"
                "**Status**: Reviewed  \n"
                "**Approver**: Pending PO Sign-Off  \n\n"
                "**Total Tests**: 1\n\n"
                "### TST-TRK-001: Sample Telemetry Test (`ATT-100`) [Planned]\n"
                "- **Requirement(s)**: `REQ-TRK-001`\n"
                "- **Given-When-Then**: Given a sample, when recorded, then persisted.\n\n"
                "## Change History\n| Version | Date | Author | Ticket | Summary |\n| :--- | :--- | :--- | :--- | :--- |\n| `1.0.0` | 2026-12-01 | Test | `ATT-100` | Init |\n"
            )
        with open(os.path.join(root, "docs", "requirements.md"), "w", encoding="utf-8") as f:
            f.write(
                "# Master Requirements\n\n"
                "**Document ID**: `DOC-REQ-IDX`  \n"
                "**Version**: 1.0.0  \n"
                "**Status**: Reviewed  \n"
                "**Approver**: Pending PO Sign-Off  \n\n"
                "This master index links to the 1 domain-sharded requirement file under `docs/requirements/`.\n\n"
                "| Domain Shard | Prefixes | Total | Verified | Implemented | Planned / Open |\n"
                "| :--- | :--- | :---: | :---: | :---: | :---: |\n"
                "| [Sample](requirements/req_sample.md) | `TRK` | 1 | 0 | 0 | 1 |\n"
                "| **Total** | | **1** | **0** | **0** | **1** |\n\n"
                "**Total Living Requirements**: 1 across 1 domain shards.\n\n"
                "## Change History\n| Version | Date | Author | Ticket | Summary |\n| :--- | :--- | :--- | :--- | :--- |\n| `1.0.0` | 2026-12-01 | Test | `ATT-100` | Init |\n"
            )
        with open(os.path.join(root, "docs", "tests.md"), "w", encoding="utf-8") as f:
            f.write(
                "# Master Tests\n\n"
                "**Document ID**: `DOC-TST-IDX`  \n"
                "**Version**: 1.0.0  \n"
                "**Status**: Reviewed  \n"
                "**Approver**: Pending PO Sign-Off  \n\n"
                "This master index links to the 1 domain-sharded test file under `docs/tests/`.\n\n"
                "| Domain Shard | Prefixes | Total | Verified | Implemented | Planned / Open |\n"
                "| :--- | :--- | :---: | :---: | :---: | :---: |\n"
                "| [Sample](tests/tst_sample.md) | `TRK` | 1 | 0 | 0 | 1 |\n"
                "| **Total** | | **1** | **0** | **0** | **1** |\n\n"
                "**Total Living Tests**: 1 across 1 domain shards.\n\n"
                "## Change History\n| Version | Date | Author | Ticket | Summary |\n| :--- | :--- | :--- | :--- | :--- |\n| `1.0.0` | 2026-12-01 | Test | `ATT-100` | Init |\n"
            )
        with open(os.path.join(root, "app", "src", "main", "java", "com", "example", "ui", "SampleScreen.kt"), "w", encoding="utf-8") as f:
            f.write("package com.example.ui\n@Composable\nfun SampleScreen() {}\n")
        with open(os.path.join(root, "app", "src", "main", "java", "com", "example", "data", "SampleRepository.kt"), "w", encoding="utf-8") as f:
            f.write("package com.example.data\nclass SampleRepository\n")
        cls._synth_repo_dir = root

    @classmethod
    def tearDownClass(cls):
        cls._synth_repo_tmp.cleanup()

    def setUp(self):
        self.valid_archaeology_markdown = """
## Stage 2: Test Specification & Requirements

### Requirement Archaeology & Chesterton's Fence Audit
* `Original Requirement ID & Target`: REQ-TRK-002 (Location Foreground Service Resilience)
* `Historical Origin & Commit Trace`: Commit 8a2f1b0 (ATT-622), fix for Android 14 SecurityException.
* `Root Reason for Existing Formulation`: In Android 14 (API 34), promoting to location foreground service from background without while-in-use permission throws SecurityException. The requirement mandated fallback to stopSelf() with data preservation.
* `Preservation of Core Invariants`: Safe to modify now because new foreground service delegate guarantees while-in-use context before promotion; START_STICKY and SQLite data preservation remain 100% intact.

### 1. Synchronized Requirement Specification
| **REQ-TRK-002** | Refined Location FGS | ... |
"""

        self.valid_archaeology_jira = """
h2. Stage 2: Test Specification & Requirements

h3. Requirement Archaeology & Chesterton's Fence Audit
* *Original Requirement ID & Target*: REQ-TRK-002 (Location Foreground Service Resilience)
* *Historical Origin & Commit Trace*: Commit 8a2f1b0 (ATT-622), fix for Android 14 SecurityException.
* *Root Reason for Existing Formulation*: In Android 14 (API 34), promoting to location foreground service from background without while-in-use permission throws SecurityException.
* *Preservation of Core Invariants*: Safe to modify now because new delegate guarantees while-in-use context before promotion; START_STICKY and SQLite data preservation remain intact.

h3. 1. Synchronized Requirement Specification
"""

        self.missing_field_markdown = """
### Requirement Archaeology & Chesterton's Fence Audit
* `Original Requirement ID & Target`: REQ-TRK-002
* `Historical Origin & Commit Trace`: Commit 8a2f1b0
* `Root Reason for Existing Formulation`: SecurityException on Android 14.
"""

        self.empty_field_markdown = """
### Requirement Archaeology & Chesterton's Fence Audit
* `Original Requirement ID & Target`: REQ-TRK-002
* `Historical Origin & Commit Trace`: None
* `Root Reason for Existing Formulation`: TODO
* `Preservation of Core Invariants`: 
"""

    def test_scenario_1_valid_full_archaeology(self):
        """Scenario 1: Valid deliverable with all 4 mandatory fields passes validation."""
        valid_md, errors_md = validate_archaeology_section(self.valid_archaeology_markdown)
        self.assertTrue(valid_md, f"Expected markdown archaeology to pass, errors: {errors_md}")
        self.assertEqual(len(errors_md), 0)

        valid_jira, errors_jira = validate_archaeology_section(self.valid_archaeology_jira)
        self.assertTrue(valid_jira, f"Expected Jira archaeology to pass, errors: {errors_jira}")
        self.assertEqual(len(errors_jira), 0)

    def test_scenario_2_missing_or_empty_mandatory_field(self):
        """Scenario 2: Missing or placeholder fields fail validation with descriptive diagnostics."""
        # Missing Preservation of Core Invariants
        valid_missing, errors_missing = validate_archaeology_section(self.missing_field_markdown)
        self.assertFalse(valid_missing)
        self.assertTrue(any("Preservation of Core Invariants" in e for e in errors_missing))

        # Empty and placeholder values
        valid_empty, errors_empty = validate_archaeology_section(self.empty_field_markdown)
        self.assertFalse(valid_empty)
        self.assertTrue(len(errors_empty) >= 2)

    def test_scenario_3_net_new_requirement_invariance(self):
        """Scenario 3: Net-new requirements bypass archaeology checks cleanly."""
        diff_net_new = """
diff --git a/docs/requirements.md b/docs/requirements.md
index 1234567..89abcdef 100644
--- a/docs/requirements.md
+++ b/docs/requirements.md
@@ -400,6 +400,7 @@
+| **REQ-PRO-999** | **Novel Autonomous Pipeline.** | Brand new requirement that did not exist before. |
"""
        modified, added, deleted = parse_diff_requirements(diff_net_new)
        self.assertEqual(len(modified), 0)
        self.assertEqual(added, {"REQ-PRO-999"})
        self.assertEqual(len(deleted), 0)

        success, diagnostics = verify_governance(
            deliverable_text="Net new requirement without archaeology",
            diff_text=diff_net_new,
            repo_root=self._synth_repo_dir,
        )
        self.assertTrue(success)
        self.assertTrue(any("Net-new requirement" in d for d in diagnostics))

    def test_scenario_4_diff_hunk_detection_modified_vs_added(self):
        """Scenario 4: Accurately identifies modified requirement rows when lines are altered."""
        diff_modified = """
diff --git a/docs/requirements.md b/docs/requirements.md
index 1234567..89abcdef 100644
--- a/docs/requirements.md
+++ b/docs/requirements.md
@@ -210,3 +210,3 @@
-| **REQ-UI-061** | **Unified Deletion UI.** | Old phrasing. |
+| **REQ-UI-061** | **Unified Deletion UI.** | New refined phrasing with modified constraints. |
"""
        modified, added, deleted = parse_diff_requirements(diff_modified)
        self.assertEqual(modified, {"REQ-UI-061"})
        self.assertEqual(len(added), 0)
        self.assertEqual(len(deleted), 0)

        # Fails when deliverable lacks archaeology
        success_fail, diag_fail = verify_governance(
            deliverable_text="Some deliverable lacking archaeology",
            diff_text=diff_modified,
            repo_root=self._synth_repo_dir,
        )
        self.assertFalse(success_fail)
        self.assertTrue(any("Modified/Altered existing requirement" in d for d in diag_fail))

        # Passes when deliverable contains valid archaeology
        success_pass, diag_pass = verify_governance(
            deliverable_text=self.valid_archaeology_markdown,
            diff_text=diff_modified,
            repo_root=self._synth_repo_dir,
        )
        self.assertTrue(success_pass)

    def test_scenario_5_standard_library_footprint_invariant(self):
        """Scenario 5: Verify tools/verify_requirement_governance.py and tools/_governance/*.py use only standard library + internal _governance."""
        import ast
        import glob

        tools_dir = os.path.dirname(__file__)
        targets = [os.path.join(tools_dir, "verify_requirement_governance.py")] + sorted(
            glob.glob(os.path.join(tools_dir, "_governance", "*.py"))
        )
        self.assertGreater(len(targets), 1, "Expected modularized tools/_governance/*.py files")

        # Allowed standard library modules + internal _governance package
        std_lib_modules = {
            "ast", "bisect", "contextlib", "csv", "datetime", "hashlib",
            "logging", "os", "sys", "re", "subprocess", "argparse",
            "unittest", "json", "math", "xml", "zipfile", "_governance",
        }
        for script_path in targets:
            with open(script_path, "r", encoding="utf-8") as f:
                tree = ast.parse(f.read(), filename=script_path)

            imported_modules = set()
            for node in ast.walk(tree):
                if isinstance(node, ast.Import):
                    for alias in node.names:
                        imported_modules.add(alias.name.split(".")[0])
                elif isinstance(node, ast.ImportFrom):
                    if node.module:
                        imported_modules.add(node.module.split(".")[0])

            for mod in imported_modules:
                self.assertIn(
                    mod,
                    std_lib_modules,
                    f"Prohibited third-party or non-standard module '{mod}' imported in {script_path}",
                )

    def test_scenario_6_multiline_markdown_heading_diff(self):
        """Scenario 6: Accurately identifies net-new and modified requirements in multi-line heading format."""
        diff_net_new_multiline = """
diff --git a/docs/requirements/req_process_stability.md b/docs/requirements/req_process_stability.md
new file mode 100644
--- /dev/null
+++ b/docs/requirements/req_process_stability.md
@@ -0,0 +1,5 @@
+### REQ-PRO-028: Living Documentation Sharding [Planned]
+- **Tests**: `TST-PRO-021`
+- **REQ-PRO-028.1**: Shard living specs into 7 domain files...
+"""
        modified, added, deleted = parse_diff_requirements(diff_net_new_multiline)
        self.assertEqual(len(modified), 0)
        self.assertIn("REQ-PRO-028", added)

        diff_modified_multiline = """
diff --git a/docs/requirements/req_tracking_cockpit.md b/docs/requirements/req_tracking_cockpit.md
--- a/docs/requirements/req_tracking_cockpit.md
+++ b/docs/requirements/req_tracking_cockpit.md
@@ -40,4 +40,4 @@
 ### REQ-TRK-001: Sensor Processing Pipeline [Verified]
 - **Tests**: `TST-TRK-001`
-- **REQ-TRK-001.1**: Old filter configuration.
+- **REQ-TRK-001.1**: New refined filter configuration with adaptive weights.
 """
        modified, added, deleted = parse_diff_requirements(diff_modified_multiline)
        self.assertIn("REQ-TRK-001", modified)

    def test_scenario_7_auto_verify_living_docs_multiline_shards(self):
        """Scenario 7: Verify auto_verify_living_docs_on_stage5 flips Planned to Verified in sharded files."""
        import tempfile
        from tools.jira_util import auto_verify_living_docs_on_stage5

        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            tools_dir = os.path.join(tmpdir, "tools")
            os.makedirs(req_dir, exist_ok=True)
            os.makedirs(tst_dir, exist_ok=True)
            os.makedirs(tools_dir, exist_ok=True)

            with open(os.path.join(tools_dir, "test_sharding.py"), "w", encoding="utf-8") as f:
                f.write("@tst('TST-PRO-021')\ndef test_sharding_behavior():\n    pass\n")

            results_dir = os.path.join(tmpdir, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(results_dir, exist_ok=True)
            with open(os.path.join(results_dir, "TEST-ShardingTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="test_sharding" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                    '<testcase classname="test_sharding" name="test_sharding_behavior" time="0.1"/>'
                    "</testsuite>"
                )

            shard_file = os.path.join(req_dir, "req_process_stability.md")
            with open(shard_file, "w", encoding="utf-8") as f:
                f.write(
                    "### REQ-PRO-028: Living Documentation Sharding [Planned (ATT-4594)]\n"
                    "- **Tests**: `TST-PRO-021`\n"
                    "- **Status**: Planned (ATT-4594)\n"
                )

            count = auto_verify_living_docs_on_stage5("ATT-4594", repo_root=tmpdir)
            self.assertGreaterEqual(count, 1)

            with open(shard_file, "r", encoding="utf-8") as f:
                content = f.read()
            self.assertIn("### REQ-PRO-028: Living Documentation Sharding [Verified]", content)
            self.assertIn("- **Status**: Verified", content)

    def test_scenario_8_composable_islands_detection(self):
        """Scenario 8: Deterministic Composable island detection (Rule 81 / REQ-PRO-041.5)."""
        import tempfile

        with tempfile.TemporaryDirectory() as tmpdir:
            main_dir = os.path.join(tmpdir, "app", "src", "main", "java", "com", "test")
            os.makedirs(main_dir, exist_ok=True)

            # File with caller
            caller_file = os.path.join(main_dir, "MainActivity.kt")
            with open(caller_file, "w", encoding="utf-8") as f:
                f.write(
                    "package com.test\n"
                    "fun setContent() {\n"
                    "    MountedComponent()\n"
                    "}\n"
                )

            # 1. Unmounted island composable fails
            diff_unmounted = """
diff --git a/app/src/main/java/com/test/UnmountedComponent.kt b/app/src/main/java/com/test/UnmountedComponent.kt
new file mode 100644
--- /dev/null
+++ b/app/src/main/java/com/test/UnmountedComponent.kt
@@ -0,0 +1,8 @@
+package com.test
+import androidx.compose.runtime.Composable
+@Composable
+fun UnmountedComponent() {
+}
+"""
            ok, diag = verify_composable_islands(diff_text=diff_unmounted, repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("UnmountedComponent" in d for d in diag))

            # 2. Mounted composable with production caller passes
            diff_mounted = """
diff --git a/app/src/main/java/com/test/MountedComponent.kt b/app/src/main/java/com/test/MountedComponent.kt
new file mode 100644
--- /dev/null
+++ b/app/src/main/java/com/test/MountedComponent.kt
@@ -0,0 +1,8 @@
+package com.test
+import androidx.compose.runtime.Composable
+@Composable
+fun MountedComponent() {
+}
+"""
            ok_m, diag_m = verify_composable_islands(diff_text=diff_mounted, repo_root=tmpdir)
            self.assertTrue(ok_m, f"Expected mounted composable to pass, diag: {diag_m}")

            # 3. Preview and private composables are ignored and pass cleanly
            diff_ignored = """
diff --git a/app/src/main/java/com/test/PreviewComponent.kt b/app/src/main/java/com/test/PreviewComponent.kt
new file mode 100644
--- /dev/null
+++ b/app/src/main/java/com/test/PreviewComponent.kt
@@ -0,0 +1,12 @@
+package com.test
+import androidx.compose.ui.tooling.preview.Preview
+@Preview
+@Composable
+fun PreviewComponent() {
+}
+@Composable
+private fun PrivateHelper() {
+}
+"""
            ok_i, diag_i = verify_composable_islands(diff_text=diff_ignored, repo_root=tmpdir)
            self.assertTrue(ok_i)

            # 4. Allowlisted theme composables pass
            diff_theme = """
diff --git a/app/src/main/java/com/test/Theme.kt b/app/src/main/java/com/test/Theme.kt
new file mode 100644
--- /dev/null
+++ b/app/src/main/java/com/test/Theme.kt
@@ -0,0 +1,6 @@
+package com.test
+@Composable
+fun ATrainingTrackerTheme() {
+}
+"""
            ok_t, diag_t = verify_composable_islands(diff_text=diff_theme, repo_root=tmpdir)
            self.assertTrue(ok_t)

    def test_scenario_9_repository_encapsulation_guard(self):
        """Scenario 9: Repository encapsulation guard rejects SQLite/DatabaseManager leaks (Rule 81 / REQ-PRO-041.5)."""
        # Leaky public DatabaseManager property
        diff_leaky_prop = """
diff --git a/app/src/main/java/com/test/WorkoutRepository.kt b/app/src/main/java/com/test/WorkoutRepository.kt
--- a/app/src/main/java/com/test/WorkoutRepository.kt
+++ b/app/src/main/java/com/test/WorkoutRepository.kt
@@ -10,3 +10,4 @@
+    val dbManager: WorkoutDatabaseManager = WorkoutDatabaseManager.getInstance(context)
"""
        ok_p, diag_p = verify_repository_encapsulation(diff_text=diff_leaky_prop)
        self.assertFalse(ok_p)
        self.assertTrue(any("WorkoutDatabaseManager" in d or "Repository encapsulation violation" in d for d in diag_p))

        # Leaky public getter method returning DatabaseManager or Cursor
        diff_leaky_getter = """
diff --git a/app/src/main/java/com/test/EquipmentRepository.kt b/app/src/main/java/com/test/EquipmentRepository.kt
--- a/app/src/main/java/com/test/EquipmentRepository.kt
+++ b/app/src/main/java/com/test/EquipmentRepository.kt
@@ -10,3 +10,4 @@
+    fun getDatabaseManager(): EquipmentDatabaseManager = dbManager
+    fun queryRawCursor(): Cursor? = null
"""
        ok_g, diag_g = verify_repository_encapsulation(diff_text=diff_leaky_getter)
        self.assertFalse(ok_g)
        self.assertTrue(len(diag_g) >= 2)

        # Private database helper and domain model returns pass cleanly
        diff_clean_repo = """
diff --git a/app/src/main/java/com/test/SafeRepository.kt b/app/src/main/java/com/test/SafeRepository.kt
--- a/app/src/main/java/com/test/SafeRepository.kt
+++ b/app/src/main/java/com/test/SafeRepository.kt
@@ -10,3 +10,4 @@
+    private val dbHelper: EquipmentDbHelper = EquipmentDbHelper.getInstance(context)
+    fun getEquipment(id: Long): String? = null
"""
        ok_c, diag_c = verify_repository_encapsulation(diff_text=diff_clean_repo)
        self.assertTrue(ok_c)

    def test_scenario_10_architecture_and_system_specs_grounding(self):
        """Scenario 10: Architecture & system spec code-grounding and SYSREQ parity (Rule 81 / REQ-PRO-041.5)."""
        import tempfile

        with tempfile.TemporaryDirectory() as tmpdir:
            arch_dir = os.path.join(tmpdir, "docs", "architecture")
            sys_dir = os.path.join(tmpdir, "docs", "system")
            app_dir = os.path.join(tmpdir, "app", "src", "main", "java")
            os.makedirs(arch_dir, exist_ok=True)
            os.makedirs(sys_dir, exist_ok=True)
            os.makedirs(app_dir, exist_ok=True)

            # Existing source file
            with open(os.path.join(app_dir, "RealClass.kt"), "w", encoding="utf-8") as f:
                f.write("class RealClass\n")

            # Ungrounded symbol in diff
            diff_ungrounded = """
diff --git a/docs/architecture/spec.md b/docs/architecture/spec.md
new file mode 100644
--- /dev/null
+++ b/docs/architecture/spec.md
@@ -0,0 +1,3 @@
+# Spec
+See `FakeNonExistentClass.kt` for details.
+"""
            ok_u, diag_u = verify_architecture_and_system_specs(diff_text=diff_ungrounded, repo_root=tmpdir)
            self.assertFalse(ok_u)
            self.assertTrue(any("FakeNonExistentClass.kt" in d for d in diag_u))

            # Grounded authentic symbol passes
            diff_grounded = """
diff --git a/docs/architecture/spec.md b/docs/architecture/spec.md
new file mode 100644
--- /dev/null
+++ b/docs/architecture/spec.md
@@ -0,0 +1,3 @@
+# Spec
+See `RealClass.kt` for details.
+"""
            ok_g, diag_g = verify_architecture_and_system_specs(diff_text=diff_grounded, repo_root=tmpdir)
            self.assertTrue(ok_g)

            # SYSREQ allocation mismatch: declared in sysreq_test.md but missing from system_architecture.md
            with open(os.path.join(sys_dir, "sysreq_test.md"), "w", encoding="utf-8") as f:
                f.write("### SYSREQ-TEST-001: Test Requirement\n")
            with open(os.path.join(sys_dir, "system_architecture.md"), "w", encoding="utf-8") as f:
                f.write("# Architecture\nAllocated: SYSREQ-OTHER-001\n")

            diff_sysreq = """
diff --git a/docs/system/sysreq_test.md b/docs/system/sysreq_test.md
new file mode 100644
--- /dev/null
+++ b/docs/system/sysreq_test.md
@@ -0,0 +1,2 @@
+### SYSREQ-TEST-001: Test
+"""
            ok_s, diag_s = verify_architecture_and_system_specs(diff_text=diff_sysreq, repo_root=tmpdir)
            self.assertFalse(ok_s)
            self.assertTrue(any("SYSREQ allocation mismatch" in d or "SYSREQ declaration mismatch" in d for d in diag_s))

    def test_scenario_11_verify_governance_full_integration(self):
        """Scenario 11: verify_governance integrates all 3 tripwires with deterministic exit codes."""
        diff_clean = """
diff --git a/docs/requirements/req_process_stability.md b/docs/requirements/req_process_stability.md
--- a/docs/requirements/req_process_stability.md
+++ b/docs/requirements/req_process_stability.md
@@ -10,3 +10,3 @@
-### REQ-PRO-041: Parallel Sprint [Verified]
+### REQ-PRO-041: Parallel Sprint Execution Protocol [Verified]
"""
        success, diag = verify_governance(
            deliverable_text=self.valid_archaeology_markdown,
            diff_text=diff_clean,
            repo_root=self._synth_repo_dir,
        )
        self.assertTrue(success)
        self.assertTrue(any("Composable islands detected" in d for d in diag))
        self.assertTrue(any("Repository encapsulation verified" in d for d in diag))
        self.assertTrue(any("Architecture & system specification" in d for d in diag))

    def test_scenario_12_master_table_preamble_and_shard_count_parity(self):
        """Scenario 12: verify_master_table_parity asserts preamble and summary shard counts (ATT-6140)."""
        with tempfile.TemporaryDirectory() as tmpdir:
            docs_req = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(docs_req, exist_ok=True)
            # Create a single shard
            with open(os.path.join(docs_req, "req_test.md"), "w", encoding="utf-8") as f:
                f.write("### REQ-TST-001: Sample [Verified]\n")

            # Mismatched preamble (claims 7 domain-sharded, but filesystem has 1 shard)
            master_content_mismatch = (
                "# Living Requirements\n\n"
                "This master index links to the 7 domain-sharded requirement files under `docs/requirements/`.\n\n"
                "| Domain Shard | Prefixes | Total | Verified | Planned / Open |\n"
                "| :--- | :--- | :---: | :---: | :---: |\n"
                "| [Test](requirements/req_test.md) | `TST` | 1 | 1 | 0 |\n\n"
                "**Total Living Requirements**: 1 across 7 domain shards.\n"
            )
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write(master_content_mismatch)

            ok, errs = verify_master_table_parity(repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("Preamble shard count mismatch" in e for e in errs))
            self.assertTrue(any("Summary shard count mismatch" in e for e in errs))

            # Recalculate should synchronize both preamble and summary counts to actual 1 shard
            recalculate_master_index_tables(repo_root=tmpdir)
            ok_after, errs_after = verify_master_table_parity(repo_root=tmpdir)
            self.assertTrue(ok_after, f"Expected parity after recalculate, got errors: {errs_after}")

            with open(os.path.join(tmpdir, "docs", "requirements.md"), "r", encoding="utf-8") as f:
                updated_text = f.read()
            self.assertIn("links to the 1 domain-sharded requirement files", updated_text)
            self.assertIn("across 1 domain shards.", updated_text)

    def test_scenario_13_canonical_engineering_directory_allows_gates(self):
        """Scenario 13: ALLOWED_ENGINEERING_ENTRIES registers 'gates', 'qa_audits', 'reviews', 'code_reviews', and 'aspice_audits' (TST-PRO-059.3, TST-PRO-061.4, TST-PRO-062.3, TST-PRO-095.1, TST-PRO-096.1)."""
        self.assertIn("gates", ALLOWED_ENGINEERING_ENTRIES)
        self.assertIn("qa_audits", ALLOWED_ENGINEERING_ENTRIES)
        self.assertIn("reviews", ALLOWED_ENGINEERING_ENTRIES)
        self.assertIn("code_reviews", ALLOWED_ENGINEERING_ENTRIES)
        self.assertIn("aspice_audits", ALLOWED_ENGINEERING_ENTRIES)
        with tempfile.TemporaryDirectory() as tmpdir:
            eng_dir = os.path.join(tmpdir, "docs", "engineering")
            os.makedirs(os.path.join(eng_dir, "gates"), exist_ok=True)
            os.makedirs(os.path.join(eng_dir, "analysis"), exist_ok=True)
            os.makedirs(os.path.join(eng_dir, "reviews"), exist_ok=True)
            os.makedirs(os.path.join(eng_dir, "code_reviews"), exist_ok=True)
            os.makedirs(os.path.join(eng_dir, "aspice_audits"), exist_ok=True)
            ok, errors = verify_engineering_directory_structure(eng_dir=eng_dir)
            self.assertTrue(ok, f"Expected gates, reviews, code_reviews, and aspice_audits to be allowed, got errors: {errors}")

            # Non-canonical entry should fail
            os.makedirs(os.path.join(eng_dir, "invalid_dir"), exist_ok=True)
            ok_bad, errors_bad = verify_engineering_directory_structure(eng_dir=eng_dir)
            self.assertFalse(ok_bad)
            self.assertTrue(any("invalid_dir" in e for e in errors_bad))

    def test_scenario_weekly_dual_vendor_code_reviews_registration(self):
        """TST-PRO-095.1: Assert 'code_reviews' is canonical in ALLOWED_ENGINEERING_ENTRIES."""
        self.assertIn("code_reviews", ALLOWED_ENGINEERING_ENTRIES)
        with tempfile.TemporaryDirectory() as tmpdir:
            eng_dir = os.path.join(tmpdir, "docs", "engineering")
            os.makedirs(os.path.join(eng_dir, "code_reviews"), exist_ok=True)
            ok, errors = verify_engineering_directory_structure(eng_dir=eng_dir)
            self.assertTrue(ok, f"Expected code_reviews to be allowed, got errors: {errors}")

    def test_scenario_weekly_dual_vendor_aspice_audits_registration(self):
        """TST-PRO-096.1: Assert 'aspice_audits' is canonical in ALLOWED_ENGINEERING_ENTRIES."""
        self.assertIn("aspice_audits", ALLOWED_ENGINEERING_ENTRIES)
        with tempfile.TemporaryDirectory() as tmpdir:
            eng_dir = os.path.join(tmpdir, "docs", "engineering")
            os.makedirs(os.path.join(eng_dir, "aspice_audits"), exist_ok=True)
            ok, errors = verify_engineering_directory_structure(eng_dir=eng_dir)
            self.assertTrue(ok, f"Expected aspice_audits to be allowed, got errors: {errors}")

    def test_scenario_14_verify_gate_records_validation(self):
        """Scenario 14: verify_gate_records validates export presence and failure modes (TST-PRO-059.2)."""
        with tempfile.TemporaryDirectory() as tmpdir:
            # 1. Missing gates directory
            ok, errs = verify_gate_records(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("does not exist" in e for e in errs))

            gates_dir = os.path.join(tmpdir, "docs", "engineering", "gates")
            os.makedirs(gates_dir, exist_ok=True)

            # 2. Missing sprint file
            ok, errs = verify_gate_records(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("Missing sprint quality gate export file" in e for e in errs))

            # 3. Empty sprint file
            target_file = os.path.join(gates_dir, "sprint_2026-46.3.md")
            with open(target_file, "w", encoding="utf-8") as f:
                f.write("   \n")
            ok, errs = verify_gate_records(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("empty" in e for e in errs))

            # 4. Valid sprint file with gate records
            valid_content = (
                "# Sprint Quality Gate Records: sprint/2026-46.3\n\n"
                "| Parent Ticket | Subtask Key | Gate | Stage | Verdict | Role | Actor | Timestamp |\n"
                "| ATT-6149 | ATT-7247 | Gate 1 | Analysis | PASS | agent2 | Agent 2 | 2026-11-12 |\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(valid_content)

            ok, msgs = verify_gate_records(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertTrue(ok, f"Expected valid gate records, got: {msgs}")
            self.assertTrue(any("PASS" in m for m in msgs))

            # 5. Wildcard validation without sprint name
            ok_any, msgs_any = verify_gate_records(sprint_name=None, repo_root=tmpdir)
            self.assertTrue(ok_any)
            self.assertTrue(any("Verified 1 sprint quality gate export record" in m for m in msgs_any))

    def test_scenario_15_verify_sprint_metrics_validation(self):
        """Scenario 15: verify_sprint_metrics validates JSONL schema and positive story points (TST-PRO-060.2)."""
        import json

        with tempfile.TemporaryDirectory() as tmpdir:
            metrics_dir = os.path.join(tmpdir, "docs", "engineering", "metrics")
            os.makedirs(metrics_dir, exist_ok=True)
            metrics_file = os.path.join(metrics_dir, "process_metrics.jsonl")

            # 1. Missing metrics file
            ok, errs = verify_sprint_metrics(sprint_name="2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("does not exist" in e for e in errs))

            # 2. Empty metrics file
            with open(metrics_file, "w", encoding="utf-8") as f:
                f.write("   \n")
            ok, errs = verify_sprint_metrics(sprint_name="2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("empty" in e for e in errs))

            # 3. Malformed JSON
            with open(metrics_file, "w", encoding="utf-8") as f:
                f.write("not valid json\n")
            ok, errs = verify_sprint_metrics(sprint_name="2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("Malformed JSON" in e for e in errs))

            # 4. Missing required schema fields
            with open(metrics_file, "w", encoding="utf-8") as f:
                f.write(json.dumps({"sprint_id": 1, "sprint_name": "test"}) + "\n")
            ok, errs = verify_sprint_metrics(sprint_name="test", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("missing required schema fields" in e for e in errs))

            # 5. Sprint with 0 story points
            zero_sp_record = {
                "sprint_id": 100,
                "sprint_name": "2026-40.1",
                "recorded_at": "2026-11-12T00:00:00Z",
                "throughput": {
                    "total_tickets": 5,
                    "completed_tickets": 5,
                    "total_story_points": 0.0,
                    "completed_story_points": 0.0,
                },
                "quality_gates": {"overall_ftpr_percent": 100.0},
            }
            with open(metrics_file, "w", encoding="utf-8") as f:
                f.write(json.dumps(zero_sp_record) + "\n")
            ok, errs = verify_sprint_metrics(sprint_name="2026-40.1", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("invalid story points" in e for e in errs))

            # 6. Missing requested sprint
            ok, errs = verify_sprint_metrics(sprint_name="nonexistent", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("Missing sprint metrics record" in e for e in errs))

            # 7. Valid sprint record with >0 story points
            valid_record = {
                "sprint_id": 440,
                "sprint_name": "2026-46.3",
                "recorded_at": "2026-11-12T04:00:00Z",
                "throughput": {
                    "total_tickets": 10,
                    "completed_tickets": 10,
                    "total_story_points": 25.0,
                    "completed_story_points": 25.0,
                },
                "quality_gates": {"overall_ftpr_percent": 95.0},
            }
            with open(metrics_file, "a", encoding="utf-8") as f:
                f.write(json.dumps(valid_record) + "\n")

            ok, msgs = verify_sprint_metrics(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertTrue(ok, f"Expected pass, got: {msgs}")
            self.assertTrue(any("PASS" in m for m in msgs))

            # 8. Wildcard verification (latest entry is valid_record)
            ok_any, msgs_any = verify_sprint_metrics(sprint_name=None, repo_root=tmpdir)
            self.assertTrue(ok_any, f"Expected pass, got: {msgs_any}")
            self.assertTrue(any("Verified 2 sprint metrics record(s)" in m for m in msgs_any))

            # 9. Record with valid problem_trends schema passes
            valid_pt_record = {
                "sprint_id": 441,
                "sprint_name": "2026-47.1",
                "throughput": {"total_story_points": 15.0, "completed_story_points": 15.0},
                "quality_gates": {},
                "problem_trends": {
                    "total_bugs": 2,
                    "open_bugs": 0,
                    "closed_bugs": 2,
                    "resolution_rate_percent": 100.0,
                    "by_severity": {"Critical": 1, "Major": 1, "Minor": 0, "Cosmetic": 0},
                },
            }
            with open(metrics_file, "a", encoding="utf-8") as f:
                f.write(json.dumps(valid_pt_record) + "\n")
            ok_valid_pt, msgs_valid_pt = verify_sprint_metrics(sprint_name="2026-47.1", repo_root=tmpdir)
            self.assertTrue(ok_valid_pt, f"Expected valid problem_trends to pass, got: {msgs_valid_pt}")

            # 10. Record with malformed problem_trends schema fails (REQ-PRO-063.6)
            bad_pt_record = {
                "sprint_id": 442,
                "sprint_name": "2026-47.2",
                "throughput": {"total_story_points": 10.0, "completed_story_points": 10.0},
                "quality_gates": {},
                "problem_trends": {"total_bugs": 1},  # missing open_bugs, closed_bugs, by_severity
            }
            with open(metrics_file, "a", encoding="utf-8") as f:
                f.write(json.dumps(bad_pt_record) + "\n")
            ok_bad_pt, errs_bad_pt = verify_sprint_metrics(sprint_name="2026-47.2", repo_root=tmpdir)
            self.assertFalse(ok_bad_pt)
            self.assertTrue(any("problem_trends fields" in e for e in errs_bad_pt))

    def test_scenario_16_verify_qa_audits_validation(self):
        """Scenario 16: verify_qa_audits validates report presence, verdicts, and >= 2 sampled tickets (TST-PRO-061.2)."""
        with tempfile.TemporaryDirectory() as tmpdir:
            # 1. Missing qa_audits directory
            ok, errs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("does not exist" in e for e in errs))

            qa_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(qa_dir, exist_ok=True)

            # 2. Missing sprint report
            ok, errs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("Missing sprint QA process-compliance audit file" in e for e in errs))

            # 3. Empty report
            target_file = os.path.join(qa_dir, "sprint_2026-46.3.md")
            with open(target_file, "w", encoding="utf-8") as f:
                f.write("   \n")
            ok, errs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("empty" in e for e in errs))

            # 4. Report without recognized compliance verdicts
            with open(target_file, "w", encoding="utf-8") as f:
                f.write("# QA Report\nRandom notes without verdict.\n")
            ok, errs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("no recognized compliance verdicts" in e for e in errs))

            # 5. Report with only 1 sampled ticket (< 2)
            single_sample_content = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-46.3\n\n"
                "**Overall Process Verdict**: **COMPLIANT**\n\n"
                "| Ticket | Summary | Compliance Verdict |\n"
                "| ATT-6150 | Metrics Persistence | COMPLIANT |\n\n"
                "### Ticket: ATT-6150\n"
                "* **Process Verdict**: **COMPLIANT**\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(single_sample_content)
            ok, errs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("minimum >= 2 required" in e for e in errs))

            # 6. Valid report with >= 2 sampled tickets
            valid_content = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-46.3\n\n"
                "**Auditor Role**: `qa`\n\n"
                "**Overall Process Verdict**: **COMPLIANT**\n\n"
                "| Ticket | Summary | Compliance Verdict |\n"
                "| ATT-6149 | Gate Records Export | COMPLIANT |\n"
                "| ATT-6150 | Metrics Persistence | COMPLIANT |\n\n"
                "### Ticket: ATT-6149 - Gate Records Export\n"
                "* **Process Verdict**: **COMPLIANT**\n\n"
                "### Ticket: ATT-6150 - Metrics Persistence\n"
                "* **Process Verdict**: **COMPLIANT**\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(valid_content)

            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertTrue(ok, f"Expected pass, got: {msgs}")
            self.assertTrue(any("PASS" in m for m in msgs))

            # 7. Wildcard verification without sprint name
            ok_any, msgs_any = verify_qa_audits(sprint_name=None, repo_root=tmpdir)
            self.assertTrue(ok_any, f"Expected pass, got: {msgs_any}")
            self.assertTrue(any("Verified 1 sprint QA process-compliance audit record" in m for m in msgs_any))

    def test_scenario_17_verify_reviews_validation(self):
        """Scenario 17: verify_independent_reviews validates presence, schema, and metadata fields (TST-PRO-062.2)."""
        with tempfile.TemporaryDirectory() as tmpdir:
            # 1. Missing reviews directory
            ok, errs = verify_independent_reviews(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("does not exist" in e for e in errs))

            reviews_dir = os.path.join(tmpdir, "docs", "engineering", "reviews")
            os.makedirs(reviews_dir, exist_ok=True)

            # 2. Missing sprint review record
            ok, errs = verify_independent_reviews(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("Missing independent review record" in e for e in errs))

            # 3. Empty review file
            target_file = os.path.join(reviews_dir, "sprint_2026-46.3.md")
            with open(target_file, "w", encoding="utf-8") as f:
                f.write("   \n")
            ok, errs = verify_independent_reviews(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("empty" in e for e in errs))

            # 4. Review file missing required metadata fields (e.g., missing Verdict)
            incomplete_content = (
                "# Independent Review: sprint/2026-46.3\n\n"
                "* **Reviewer**: Human Process Owner\n"
                "* **Date**: 2026-11-12 04:00:00\n"
                "* **Scope**: Ceremony 2 Sprint Review\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(incomplete_content)
            ok, errs = verify_independent_reviews(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("missing required metadata field: Verdict" in e for e in errs))

            # 5. Valid sprint review record with all metadata fields
            valid_content = (
                "# Independent Review: sprint/2026-46.3\n\n"
                "## Metadata\n"
                "* **Reviewer**: Human Process Owner\n"
                "* **Review Type**: Human Sprint Review (Ceremony 2)\n"
                "* **Vendor**: Human\n"
                "* **Model**: Human Process Owner\n"
                "* **Version**: N/A\n"
                "* **Date**: 2026-11-12 04:00:00\n"
                "* **Scope**: Ceremony 2 Sprint Review\n"
                "* **Verdict**: **PASS**\n\n"
                "## Findings\n"
                "All sprint deliverables reviewed and accepted.\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(valid_content)

            ok, msgs = verify_independent_reviews(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertTrue(ok, f"Expected pass, got: {msgs}")
            self.assertTrue(any("PASS" in m for m in msgs))

            # 6. Valid SKIPPED, NOT PERFORMED, and PARTIAL verdicts
            for alt_verdict in ("SKIPPED", "NOT PERFORMED", "PARTIAL"):
                alt_content = valid_content.replace("**Verdict**: **PASS**", f"**Verdict**: **{alt_verdict}**")
                with open(target_file, "w", encoding="utf-8") as f:
                    f.write(alt_content)
                ok_alt, msgs_alt = verify_independent_reviews(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
                self.assertTrue(ok_alt, f"Expected pass for verdict {alt_verdict}, got: {msgs_alt}")

            # 7. Wildcard verification without sprint name
            ok_any, msgs_any = verify_independent_reviews(sprint_name=None, repo_root=tmpdir)
            self.assertTrue(ok_any, f"Expected pass, got: {msgs_any}")
            self.assertTrue(any("Verified 1 independent review record(s)" in m for m in msgs_any))

            # 8. Layer 4 Human Sprint Review record with named human reviewer passes
            layer4_file = os.path.join(reviews_dir, "sprint_2026-46.4.md")
            with open(layer4_file, "w", encoding="utf-8") as f:
                f.write(
                    valid_content
                    .replace("Human Process Owner", "Rainer Blind")
                    .replace("Human Sprint Review (Ceremony 2)", "Human Sprint Review (Layer 4)")
                )
            ok_l4, msgs_l4 = verify_independent_reviews(sprint_name="2026-46.4", repo_root=tmpdir)
            self.assertTrue(ok_l4, f"Expected Layer 4 pass, got: {msgs_l4}")

    def test_scenario_18_impact_analysis_section_validation(self):
        """TST-PRO-064.1: Verify validate_impact_analysis_section validation across valid, missing, and placeholder cases."""
        # 1. Valid Impact Analysis section with all 4 dimensions
        valid_text = """
# Stage 1 Analysis: ATT-6157

## 5. Change-Request Impact Analysis (SUP.10)
* **Affected Requirements**: Net-new REQ-PRO-064
* **Affected Architecture Elements**: tools/jira_util.py, tools/verify_requirement_governance.py
* **Verification Impact & Test Surface**: TST-PRO-064 and governance unit test suites
* **Risk Assessment & Invariants**: Low risk. Affects developer governance tooling only.
"""
        ok, errors = validate_impact_analysis_section(valid_text)
        self.assertTrue(ok, f"Expected valid impact analysis to pass, got: {errors}")
        self.assertEqual(len(errors), 0)

        # 2. Missing section header
        missing_header_text = """
# Stage 1 Analysis: ATT-6157
* **Affected Requirements**: Net-new REQ-PRO-064
* **Affected Architecture Elements**: tools/jira_util.py
"""
        ok_hdr, errs_hdr = validate_impact_analysis_section(missing_header_text)
        self.assertFalse(ok_hdr)
        self.assertTrue(any("Missing mandatory section header" in e for e in errs_hdr))

        # 3. Missing one mandatory dimension (e.g. Risk Assessment)
        missing_dim_text = """
## Change Impact Analysis
* **Affected Requirements**: Net-new REQ-PRO-064
* **Affected Architecture Elements**: tools/jira_util.py
* **Affected Tests**: TST-PRO-064
"""
        ok_dim, errs_dim = validate_impact_analysis_section(missing_dim_text)
        self.assertFalse(ok_dim)
        self.assertTrue(any("Risk Assessment" in e for e in errs_dim))

        # 4. Placeholder content in dimensions
        placeholder_text = """
## Change-Request Impact Analysis
* **Affected Requirements**: TODO
* **Affected Architecture Elements**: TBD
* **Verification Impact & Test Surface**: None
* **Risk Assessment & Invariants**: N/A
"""
        ok_ph, errs_ph = validate_impact_analysis_section(placeholder_text)
        self.assertFalse(ok_ph)
        self.assertTrue(len(errs_ph) >= 4)
        self.assertTrue(all("placeholder content" in e for e in errs_ph))

    def test_scenario_19_verify_stage1_impact_analysis_file_and_cli(self):
        """TST-PRO-064.2: Verify verify_stage1_impact_analysis and CLI --check-impact."""
        with tempfile.TemporaryDirectory() as tmpdir:
            analysis_dir = os.path.join(tmpdir, "docs", "engineering", "analysis")
            os.makedirs(analysis_dir, exist_ok=True)

            # 1. Non-existent file
            ok, errs = verify_stage1_impact_analysis(analysis_file="missing.md", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("not found" in e for e in errs))

            # 2. Invalid analysis file
            bad_file = os.path.join(analysis_dir, "ATT-9999_analysis.md")
            with open(bad_file, "w", encoding="utf-8") as f:
                f.write("# Incomplete Analysis\nNo impact section here.\n")
            ok_bad, errs_bad = verify_stage1_impact_analysis(analysis_file=bad_file, repo_root=tmpdir)
            self.assertFalse(ok_bad)
            self.assertTrue(any("failed validation" in e for e in errs_bad))

            # 3. Valid analysis file
            good_file = os.path.join(analysis_dir, "ATT-6157_analysis.md")
            with open(good_file, "w", encoding="utf-8") as f:
                f.write("""# Stage 1 Analysis: ATT-6157
## Change Impact Analysis
* **Affected Requirements**: REQ-PRO-064
* **Affected Architecture Elements**: tools/jira_util.py
* **Verification Impact & Test Surface**: TST-PRO-064
* **Risk Assessment & Invariants**: Low risk developer tooling
""")
            ok_good, msgs_good = verify_stage1_impact_analysis(analysis_file=good_file, repo_root=tmpdir)
            self.assertTrue(ok_good, f"Expected pass, got: {msgs_good}")
            self.assertTrue(any("PASS:" in m for m in msgs_good))

            # 4. Auto-discovery without explicit file
            ok_auto, msgs_auto = verify_stage1_impact_analysis(analysis_file=None, repo_root=tmpdir)
            self.assertTrue(ok_auto, f"Expected auto-discovery pass, got: {msgs_auto}")

    def test_scenario_20_duplicate_heading_detection_and_reporting(self):
        """TST-PRO-066.1: Verify duplicate heading detection and detailed file/line reporting."""
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir, exist_ok=True)
            os.makedirs(tst_dir, exist_ok=True)

            # Create synthetic shard files with duplicates
            req_file_1 = os.path.join(req_dir, "req_shard1.md")
            with open(req_file_1, "w", encoding="utf-8") as f:
                f.write("# Requirements 1\n\n### REQ-SYN-001: First Heading [Verified]\nBody 1\n\n### REQ-SYN-002: Second Heading [Planned]\nBody 2\n")

            req_file_2 = os.path.join(req_dir, "req_shard2.md")
            with open(req_file_2, "w", encoding="utf-8") as f:
                f.write("# Requirements 2\n\n### REQ-SYN-001: Duplicate First Heading [Planned]\nBody 3\n")

            tst_file_1 = os.path.join(tst_dir, "tst_shard1.md")
            with open(tst_file_1, "w", encoding="utf-8") as f:
                f.write("# Tests 1\n\n### TST-SYN-001: Test One [Verified]\nLine 4\n\n### TST-SYN-001: Test Duplicate [Planned]\nLine 6\n")

            dups = find_duplicate_heading_ids(repo_root=tmpdir)
            self.assertIn("REQ-SYN-001", dups)
            self.assertIn("TST-SYN-001", dups)
            self.assertNotIn("REQ-SYN-002", dups)

            # Check occurrences
            req_locs = dups["REQ-SYN-001"]
            self.assertEqual(len(req_locs), 2)
            self.assertEqual(req_locs[0], ("docs/requirements/req_shard1.md", 3))
            self.assertEqual(req_locs[1], ("docs/requirements/req_shard2.md", 3))

            tst_locs = dups["TST-SYN-001"]
            self.assertEqual(len(tst_locs), 2)
            self.assertEqual(tst_locs[0], ("docs/tests/tst_shard1.md", 3))
            self.assertEqual(tst_locs[1], ("docs/tests/tst_shard1.md", 6))

            # verify_unique_ids without allowlist fails and reports exact locations
            ok, diag = verify_unique_ids(repo_root=tmpdir, legacy_allowlist=frozenset())
            self.assertFalse(ok)
            diag_str = "\n".join(diag)
            self.assertIn("REQ-SYN-001", diag_str)
            self.assertIn("docs/requirements/req_shard1.md:3", diag_str)
            self.assertIn("docs/requirements/req_shard2.md:3", diag_str)
            self.assertIn("TST-SYN-001", diag_str)
            self.assertIn("docs/tests/tst_shard1.md:3", diag_str)
            self.assertIn("docs/tests/tst_shard1.md:6", diag_str)

    def test_scenario_21_legacy_baseline_tolerance_and_new_duplicate_rejection(self):
        """TST-PRO-066.2: Verify legacy baseline tolerance and immediate rejection of novel duplicates."""
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(req_dir, exist_ok=True)

            allowlist = frozenset({"REQ-LEGACY-001"})

            # Only legacy duplicate present
            shard_path = os.path.join(req_dir, "req_test.md")
            with open(shard_path, "w", encoding="utf-8") as f:
                f.write("### REQ-LEGACY-001: Item 1\nline 2\n### REQ-LEGACY-001: Item 2\nline 4\n")

            ok_leg, diag_leg = verify_unique_ids(repo_root=tmpdir, legacy_allowlist=allowlist)
            self.assertTrue(ok_leg, f"Expected legacy duplicate to be tolerated, got: {diag_leg}")
            self.assertTrue(any("WARNING (Legacy duplicate)" in m for m in diag_leg))
            self.assertTrue(any("tolerated pending ATT-6123" in m for m in diag_leg))

            # Add a novel duplicate outside allowlist
            with open(shard_path, "a", encoding="utf-8") as f:
                f.write("### REQ-NOVEL-001: Item 3\nline 6\n### REQ-NOVEL-001: Item 4\nline 8\n")

            ok_nov, diag_nov = verify_unique_ids(repo_root=tmpdir, legacy_allowlist=allowlist)
            self.assertFalse(ok_nov, f"Expected novel duplicate to fail, got: {diag_nov}")
            self.assertTrue(any("outside legacy allowlist: REQ-NOVEL-001" in m for m in diag_nov))
            self.assertTrue(any("ERROR (Duplicate ID): REQ-NOVEL-001" in m for m in diag_nov))

    def test_scenario_22_strict_enforcement_flag(self):
        """TST-PRO-066.3: Verify fail_on_duplicates=True rejects even legacy duplicates."""
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(req_dir, exist_ok=True)

            allowlist = frozenset({"REQ-LEGACY-001"})
            shard_path = os.path.join(req_dir, "req_test.md")
            with open(shard_path, "w", encoding="utf-8") as f:
                f.write("### REQ-LEGACY-001: Item 1\nline 2\n### REQ-LEGACY-001: Item 2\nline 4\n")

            # With fail_on_duplicates=True, even allowlisted duplicate fails
            ok_strict, diag_strict = verify_unique_ids(
                repo_root=tmpdir,
                fail_on_duplicates=True,
                legacy_allowlist=allowlist,
            )
            self.assertFalse(ok_strict)
            self.assertTrue(any("ERROR: Duplicate REQ/TST IDs detected" in m for m in diag_strict))
            self.assertTrue(any("ERROR (Duplicate ID): REQ-LEGACY-001" in m for m in diag_strict))

    def test_scenario_23_live_repository_unique_ids_parity(self):
        """TST-PRO-066.4: Verify live repository living docs pass cleanly with zero duplicates (ATT-6123)."""
        # Standard mode: passes cleanly with zero duplicates
        ok, diag = verify_unique_ids()
        self.assertTrue(ok, f"Expected live repository to pass in standard mode, got: {diag}")
        self.assertTrue(any("All REQ and TST heading IDs are unique" in m for m in diag))

        # Strict mode (--enforce-unique): passes cleanly with zero duplicates
        ok_strict, diag_strict = verify_unique_ids(fail_on_duplicates=True)
        self.assertTrue(ok_strict, f"Expected live repository to pass strict mode, got: {diag_strict}")
        self.assertTrue(any("All REQ and TST heading IDs are unique" in m for m in diag_strict))

        dups = find_duplicate_heading_ids()
        self.assertEqual(len(dups), 0)
        self.assertEqual(set(dups.keys()), set())
        self.assertEqual(LEGACY_DUPLICATE_IDS, frozenset())

    def test_scenario_24_verify_engineering_directory_structure_test_evidence(self):
        """TST-PRO-067.3 / TST-PRO-067.4 / TST-PRO-100.2: Verify verify_engineering_directory_structure enforces test_evidence and rejects retired test_results symlink."""
        self.assertIn("test_evidence", ALLOWED_ENGINEERING_ENTRIES)
        self.assertNotIn("test_results", ALLOWED_ENGINEERING_ENTRIES)
        with tempfile.TemporaryDirectory() as tmpdir:
            eng_dir = os.path.join(tmpdir, "docs", "engineering")
            os.makedirs(eng_dir, exist_ok=True)
            for entry in ["analysis", "test_specs", "plans", "walkthroughs", "retros", "test_evidence"]:
                os.makedirs(os.path.join(eng_dir, entry), exist_ok=True)

            # 1. Obsolete test_results symlink fails
            bad_results = os.path.join(eng_dir, "test_results")
            os.symlink("/some/target", bad_results)
            ok_bad, errs_bad = verify_engineering_directory_structure(eng_dir=eng_dir)
            self.assertFalse(ok_bad)
            self.assertTrue(any("obsolete and retired" in e for e in errs_bad))
            os.unlink(bad_results)

            # 2. Canonical test_evidence directory passes
            ok_good, errs_good = verify_engineering_directory_structure(eng_dir=eng_dir)
            self.assertTrue(ok_good, f"Expected pass, got: {errs_good}")

    def test_scenario_25_workflow_yaml_syntax_validity(self):
        """TST-PRO-067.5: Assert workflow YAML syntax validity using yaml.safe_load."""
        import yaml
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        workflows = [
            os.path.join(repo_root, ".github", "workflows", "android-branch-build.yml"),
            os.path.join(repo_root, ".github", "workflows", "android-release.yml"),
        ]
        for wf in workflows:
            self.assertTrue(os.path.exists(wf), f"Workflow file must exist: {wf}")
            with open(wf, "r", encoding="utf-8") as f:
                data = yaml.safe_load(f)
            self.assertIsInstance(data, dict, f"Parsed YAML must be a dict: {wf}")
            self.assertIn("jobs", data, f"Workflow must contain jobs: {wf}")

    @tst("TST-PRO-173.1")
    def test_scenario_att_10840_release_workflow_flavor_artifact_globs_and_fail_fast(self):
        """TST-PRO-173.1 / ATT-10840: android-release.yml verifies, uploads, and attaches flavor-qualified Play & opensource globs."""
        import yaml
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        wf_path = os.path.join(repo_root, ".github", "workflows", "android-release.yml")
        with open(wf_path, "r", encoding="utf-8") as fh:
            raw = fh.read()
        data = yaml.safe_load(raw)
        steps = data["jobs"]["build-release"]["steps"]
        by_name = {s.get("name"): s for s in steps if isinstance(s, dict) and s.get("name")}

        play_verify = by_name.get("Verify play release APK and AAB", {}).get("run", "")
        self.assertIn("app/build/outputs/apk/play/release/*.apk", play_verify)
        self.assertIn("app/build/outputs/bundle/playRelease/*.aab", play_verify)
        self.assertIn("exit 1", play_verify)

        os_verify = by_name.get("Verify opensource release APK and generate SHA-256 checksum", {}).get("run", "")
        self.assertIn("app/build/outputs/apk/opensource/release/*.apk", os_verify)
        self.assertIn("sha256sum", os_verify)
        self.assertIn("exit 1", os_verify)

        upload_step = by_name.get("Upload release artifacts", {})
        upload_paths = [p.strip() for p in upload_step.get("with", {}).get("path", "").splitlines() if p.strip()]
        for expected in (
            "app/build/outputs/apk/play/release/*.apk",
            "app/build/outputs/apk/opensource/release/*.apk",
            "app/build/outputs/apk/opensource/release/*.apk.sha256",
            "app/build/outputs/bundle/playRelease/*.aab",
        ):
            self.assertIn(expected, upload_paths)
        for stale in (
            "app/build/outputs/apk/release/*.apk",
            "app/build/outputs/bundle/release/*.aab",
        ):
            self.assertNotIn(stale, upload_paths)

        gh_step = by_name.get("Attach artifacts to GitHub Release", {})
        gh_files = [p.strip() for p in gh_step.get("with", {}).get("files", "").splitlines() if p.strip()]
        for expected in (
            "app/build/outputs/apk/play/release/*.apk",
            "app/build/outputs/apk/opensource/release/*.apk",
            "app/build/outputs/apk/opensource/release/*.apk.sha256",
            "app/build/outputs/bundle/playRelease/*.aab",
            "build-evidence/junit-test-results-*",
        ):
            self.assertIn(expected, gh_files)
        for stale in (
            "app/build/outputs/apk/release/*.apk",
            "app/build/outputs/bundle/release/*.aab",
        ):
            self.assertNotIn(stale, gh_files)

    def test_scenario_26_dangling_tst_detection_in_requirements(self):
        """TST-PRO-070.1: Assert detection of dangling TST citations in requirement entries."""
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir, exist_ok=True)
            os.makedirs(tst_dir, exist_ok=True)

            # Valid test shard
            with open(os.path.join(tst_dir, "tst_sample.md"), "w", encoding="utf-8") as f:
                f.write("# Tests\n\n### TST-VALID-001: Valid Test [Verified]\n- **Requirement(s)**: `REQ-VALID-001`\n")

            # REQ shard citing both existing TST-VALID-001 and non-existent TST-GHOST-999
            with open(os.path.join(req_dir, "req_sample.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Requirements\n\n"
                    "### REQ-VALID-001: Sample Requirement [Verified]\n"
                    "- **Tests**: `TST-VALID-001`, `TST-GHOST-999`\n"
                    "- **Rationale**: Testing dangling ref detection.\n"
                )

            dangling = find_dangling_references(repo_root=tmpdir)
            self.assertEqual(len(dangling.dangling_tsts), 1)
            self.assertEqual(len(dangling.dangling_reqs), 0)

            ref = dangling.dangling_tsts[0]
            self.assertEqual(ref.source_id, "REQ-VALID-001")
            self.assertEqual(ref.target_id, "TST-GHOST-999")
            self.assertIn("req_sample.md", ref.source_file)
            self.assertEqual(ref.line_no, 4)

    def test_scenario_27_dangling_req_detection_in_tests(self):
        """TST-PRO-070.2: Assert detection of dangling REQ citations in test entries."""
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir, exist_ok=True)
            os.makedirs(tst_dir, exist_ok=True)

            # Valid requirement shard
            with open(os.path.join(req_dir, "req_sample.md"), "w", encoding="utf-8") as f:
                f.write("# Requirements\n\n### REQ-VALID-001: Valid Requirement [Verified]\n- **Tests**: `TST-VALID-001`\n")

            # TST shard citing both existing REQ-VALID-001 and non-existent REQ-PHANTOM-888
            with open(os.path.join(tst_dir, "tst_sample.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Tests\n\n"
                    "### TST-VALID-001: Valid Test [Verified]\n"
                    "- **Requirement(s)**: `REQ-VALID-001`, `REQ-PHANTOM-888`\n"
                    "- **Component**: `TestComponent`\n"
                )

            dangling = find_dangling_references(repo_root=tmpdir)
            self.assertEqual(len(dangling.dangling_tsts), 0)
            self.assertEqual(len(dangling.dangling_reqs), 1)

            ref = dangling.dangling_reqs[0]
            self.assertEqual(ref.source_id, "TST-VALID-001")
            self.assertEqual(ref.target_id, "REQ-PHANTOM-888")
            self.assertIn("tst_sample.md", ref.source_file)
            self.assertEqual(ref.line_no, 4)

    def test_scenario_28_legacy_dangling_tolerance_and_new_reference_rejection(self):
        """TST-PRO-070.3: Assert legacy allowlist warnings vs new dangling reference rejection."""
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir, exist_ok=True)
            os.makedirs(tst_dir, exist_ok=True)

            with open(os.path.join(req_dir, "req_sample.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Requirements\n\n"
                    "### REQ-A-001: Requirement A [Verified]\n"
                    "- **Tests**: `TST-LEGACY-001`\n"
                )
            with open(os.path.join(tst_dir, "tst_sample.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Tests\n\n"
                    "### TST-B-001: Test B [Verified]\n"
                    "- **Requirement(s)**: `REQ-LEGACY-002`\n"
                )

            # Tolerated via custom allowlist
            ok, diag = verify_dangling_references(
                repo_root=tmpdir,
                legacy_tst_allowlist=frozenset({"TST-LEGACY-001"}),
                legacy_req_allowlist=frozenset({"REQ-LEGACY-002"}),
            )
            self.assertTrue(ok)
            self.assertTrue(any("Zero new dangling" in m for m in diag))
            self.assertTrue(any("WARNING (Legacy dangling reference)" in m for m in diag))

            # Adding a novel dangling reference fails
            with open(os.path.join(req_dir, "req_sample.md"), "a", encoding="utf-8") as f:
                f.write(
                    "\n### REQ-A-002: Requirement Novel [Planned]\n"
                    "- **Tests**: `TST-NOVEL-999`\n"
                )

            ok_fail, diag_fail = verify_dangling_references(
                repo_root=tmpdir,
                legacy_tst_allowlist=frozenset({"TST-LEGACY-001"}),
                legacy_req_allowlist=frozenset({"REQ-LEGACY-002"}),
            )
            self.assertFalse(ok_fail)
            self.assertTrue(any("ERROR (Dangling reference)" in m and "TST-NOVEL-999" in m for m in diag_fail))

    def test_scenario_29_strict_enforce_links_flag(self):
        """TST-PRO-070.4: Assert strict failure under --enforce-links / fail_on_dangling=True."""
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir, exist_ok=True)
            os.makedirs(tst_dir, exist_ok=True)

            with open(os.path.join(req_dir, "req_sample.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Requirements\n\n"
                    "### REQ-A-001: Requirement A [Verified]\n"
                    "- **Tests**: `TST-LEGACY-001`\n"
                )
            with open(os.path.join(tst_dir, "tst_sample.md"), "w", encoding="utf-8") as f:
                f.write("# Tests\n\n### TST-B-001: Test B [Verified]\n- **Requirement(s)**: `REQ-A-001`\n")

            # Strict mode fails even if in legacy allowlist
            ok, diag = verify_dangling_references(
                repo_root=tmpdir,
                fail_on_dangling=True,
                legacy_tst_allowlist=frozenset({"TST-LEGACY-001"}),
            )
            self.assertFalse(ok)
            self.assertTrue(any("strict enforcement active" in m for m in diag))
            self.assertTrue(any("ERROR (Dangling reference)" in m and "TST-LEGACY-001" in m for m in diag))

    def test_scenario_30_repository_dangling_references_baseline_pass(self):
        """TST-PRO-070.5: Verify live repository living docs pass with zero novel dangling refs."""
        # Standard mode: passes cleanly with 0 novel dangling references
        ok, diag = verify_dangling_references()
        self.assertTrue(ok, f"Expected live repository to pass in standard mode, got: {diag}")
        self.assertTrue(any("All cited REQ and TST references resolve to authentic headings" in m or "Zero new dangling" in m for m in diag))

        # Check exact counts of legacy dangling references
        dangling = find_dangling_references()
        self.assertEqual(len(dangling.dangling_tsts), 0)
        self.assertEqual(len(dangling.dangling_reqs), 0)

        tst_targets = set(r.target_id for r in dangling.dangling_tsts)
        req_targets = set(r.target_id for r in dangling.dangling_reqs)
        self.assertEqual(tst_targets, LEGACY_DANGLING_TST_REFS)
        self.assertEqual(req_targets, LEGACY_DANGLING_REQ_REFS)

        # Strict mode: passes cleanly because all legacy dangling references have been resolved across all domains!
        ok_strict, diag_strict = verify_dangling_references(fail_on_dangling=True)
        self.assertTrue(ok_strict, f"Expected strict mode to pass with 0 dangling refs, got: {diag_strict}")
        self.assertTrue(any("All cited REQ and TST references resolve to authentic headings" in m for m in diag_strict))

    def test_scenario_31_coverage_category_1_reqs_without_tst(self):
        """TST-PRO-071.1: Verify Category 1 calculates REQs citing no TST in Tests field."""
        synthetic_reqs = {
            "req_shard.md": (
                "### REQ-A-001: Has TST [Verified]\n"
                "- **Tests**: `TST-A-001`\n\n"
                "### REQ-A-002: Has None [Verified]\n"
                "- **Tests**: None\n\n"
                "### REQ-A-003: Empty Tests [Verified]\n"
                "- **Tests**: \n\n"
                "### REQ-A-004: Missing Tests Field [Verified]\n"
                "- **Rationale**: No tests specified yet.\n"
            )
        }
        synthetic_tsts = {
            "tst_shard.md": "### TST-A-001: Valid test [Verified]\n- **Requirements**: `REQ-A-001`\n"
        }
        report = calculate_traceability_coverage(
            req_shards=synthetic_reqs,
            tst_shards=synthetic_tsts,
            test_sources={},
        )
        cat1 = report.cat1
        self.assertEqual(cat1.total_count, 4)
        self.assertEqual(cat1.covered_count, 1)
        self.assertEqual(cat1.gap_count, 3)
        self.assertEqual(cat1.gap_items, ["REQ-A-002", "REQ-A-003", "REQ-A-004"])
        self.assertAlmostEqual(cat1.percentage, 25.0, places=2)

    def test_scenario_32_coverage_category_2_tsts_without_code(self):
        """TST-PRO-071.2: Verify Category 2 identifies TST headings lacking test code tags and handles sub-tags."""
        synthetic_reqs = {
            "req_shard.md": (
                "### REQ-B-001: Req [Verified]\n"
                "- **Tests**: `TST-B-001`, `TST-B-002`, `TST-B-003`\n"
            )
        }
        synthetic_tsts = {
            "tst_shard.md": (
                "### TST-B-001: Has Direct Code [Verified]\n- **Requirements**: `REQ-B-001`\n\n"
                "### TST-B-002: Has Sub-Test Method Code [Verified]\n- **Requirements**: `REQ-B-001`\n\n"
                "### TST-B-003: Has No Test Code [Verified]\n- **Requirements**: `REQ-B-001`\n"
            )
        }
        synthetic_code = {
            "test_sample.kt": (
                "@Tst(\"TST-B-001\")\n"
                "fun testDirectTag() {}\n"
                "fun `some test for TST-B-002_1 method`() {}\n"
            )
        }
        report = calculate_traceability_coverage(
            req_shards=synthetic_reqs,
            tst_shards=synthetic_tsts,
            test_sources=synthetic_code,
        )
        cat2 = report.cat2
        self.assertEqual(cat2.total_count, 3)
        self.assertEqual(cat2.covered_count, 2)
        self.assertEqual(cat2.gap_count, 1)
        self.assertEqual(cat2.gap_items, ["TST-B-003"])
        self.assertAlmostEqual(cat2.percentage, 66.67, places=1)

    def test_scenario_33_coverage_category_3_code_tags_without_spec(self):
        """TST-PRO-071.3: Verify Category 3 flags test code tags whose base TST ID lacks a heading in living docs."""
        synthetic_reqs = {"req.md": "### REQ-C-001: Req [Verified]\n- **Tests**: `TST-C-001`\n"}
        synthetic_tsts = {"tst.md": "### TST-C-001: Valid TST [Verified]\n- **Requirements**: `REQ-C-001`\n"}
        synthetic_code = {
            "test_orphans.kt": (
                "@Tst(\"TST-C-001\")\n"
                "fun testValidSpec() {}\n"
                "@Tst(\"TST-UNKNOWN-999\")\n"
                "fun testUnknownSpec() {}\n"
                "fun `test method with TST-ORPHAN-042_3`() {}\n"
            )
        }
        report = calculate_traceability_coverage(
            req_shards=synthetic_reqs,
            tst_shards=synthetic_tsts,
            test_sources=synthetic_code,
        )
        cat3 = report.cat3
        self.assertEqual(cat3.total_count, 3) # TST-C-001, TST-UNKNOWN-999, TST-ORPHAN-042
        self.assertEqual(cat3.covered_count, 1) # TST-C-001
        self.assertEqual(cat3.gap_count, 2)
        self.assertEqual(cat3.gap_items, ["TST-ORPHAN-042", "TST-UNKNOWN-999"])
        self.assertAlmostEqual(cat3.percentage, 33.33, places=1)

    def test_scenario_34_coverage_category_4_tsts_not_cited_back(self):
        """TST-PRO-071.4: Verify Category 4 identifies TSTs whose cited REQs do not cite the TST back."""
        synthetic_reqs = {
            "req.md": (
                "### REQ-D-001: Cites TST-D-001 [Verified]\n"
                "- **Tests**: `TST-D-001`\n\n"
                "### REQ-D-002: Does Not Cite TST-D-002 [Verified]\n"
                "- **Tests**: None\n"
            )
        }
        synthetic_tsts = {
            "tst.md": (
                "### TST-D-001: Bidirectional Match [Verified]\n"
                "- **Requirements**: `REQ-D-001`\n\n"
                "### TST-D-002: One-way Citation (REQ-D-002 does not cite back) [Verified]\n"
                "- **Requirements**: `REQ-D-002`\n\n"
                "### TST-D-003: Cites No REQ [Verified]\n"
                "- **Requirements**: None\n"
            )
        }
        report = calculate_traceability_coverage(
            req_shards=synthetic_reqs,
            tst_shards=synthetic_tsts,
            test_sources={},
        )
        cat4 = report.cat4
        self.assertEqual(cat4.total_count, 3)
        self.assertEqual(cat4.covered_count, 1) # TST-D-001
        self.assertEqual(cat4.gap_count, 2)
        self.assertEqual(cat4.gap_items, ["TST-D-002", "TST-D-003"])
        self.assertIn("TST-D-002", cat4.details)
        self.assertEqual(cat4.details["TST-D-002"], ["REQ-D-002"])
        self.assertAlmostEqual(cat4.percentage, 33.33, places=1)

    def test_scenario_35_coverage_report_formatting_markdown_and_json(self):
        """TST-PRO-071.5: Verify format_coverage_markdown and format_coverage_json outputs."""
        synthetic_reqs = {"req.md": "### REQ-E-001: Req [Verified]\n- **Tests**: `TST-E-001`\n"}
        synthetic_tsts = {"tst.md": "### TST-E-001: Tst [Verified]\n- **Requirements**: `REQ-E-001`\n"}
        synthetic_code = {"test.kt": '@Tst("TST-E-001")\nfun testE001() {}\n'}

        report = calculate_traceability_coverage(
            req_shards=synthetic_reqs,
            tst_shards=synthetic_tsts,
            test_sources=synthetic_code,
        )

        md = format_coverage_markdown(report)
        self.assertIn("# ASPICE Traceability & Verification Coverage Report", md)
        self.assertIn("Category 1", md)
        self.assertIn("Category 2", md)
        self.assertIn("Category 3", md)
        self.assertIn("Category 4", md)
        self.assertIn("100.00%", md)

        js = format_coverage_json(report)
        import json
        data = json.loads(js)
        self.assertIn("category_1_reqs_without_tst", data)
        self.assertIn("category_2_tsts_without_code", data)
        self.assertIn("category_3_code_tags_without_spec", data)
        self.assertIn("category_4_tsts_not_cited_back", data)
        self.assertIn("summary", data)
        self.assertEqual(data["summary"]["total_reqs"], 1)
        self.assertEqual(data["summary"]["req_tst_coverage_pct"], 100.0)

    def test_scenario_36_coverage_threshold_ratchets_pass_and_fail(self):
        """TST-PRO-071.6: Verify configurable threshold ratchets pass and fail as expected."""
        synthetic_reqs = {
            "req.md": (
                "### REQ-F-001: Req 1 [Verified]\n- **Tests**: `TST-F-001`\n\n"
                "### REQ-F-002: Req 2 [Verified]\n- **Tests**: None\n"
            )
        }
        synthetic_tsts = {
            "tst.md": "### TST-F-001: Tst 1 [Verified]\n- **Requirements**: `REQ-F-001`\n"
        }
        synthetic_code = {"test.kt": '@Tst("TST-F-001")\nfun testF001() {}\n@Tst("TST-ORPHAN-001")\nfun testOrphan() {}\n'}

        report = calculate_traceability_coverage(
            req_shards=synthetic_reqs,
            tst_shards=synthetic_tsts,
            test_sources=synthetic_code,
        )
        # REQ-TST coverage is 1 / 2 = 50.0%
        # Code tags without spec is 1 (TST-ORPHAN-001)

        # Pass when min_req_tst_coverage is <= 50.0%
        ok_pass, diag_pass = verify_coverage_thresholds(report, min_req_tst_coverage=50.0, max_code_without_spec=1)
        self.assertTrue(ok_pass)
        self.assertTrue(any("meets threshold 50.00%" in m for m in diag_pass))

        # Fail when min_req_tst_coverage is 60.0%
        ok_fail_cov, diag_fail_cov = verify_coverage_thresholds(report, min_req_tst_coverage=60.0)
        self.assertFalse(ok_fail_cov)
        self.assertTrue(any("below threshold 60.00%" in m for m in diag_fail_cov))

        # Fail when max_code_without_spec is 0
        ok_fail_spec, diag_fail_spec = verify_coverage_thresholds(report, max_code_without_spec=0)
        self.assertFalse(ok_fail_spec)
        self.assertTrue(any("exceeds maximum allowed 0" in m for m in diag_fail_spec))

    def test_scenario_37_repository_coverage_integration(self):
        """TST-PRO-071: Verify coverage calculation on authentic live repository."""
        report = calculate_traceability_coverage()
        self.assertGreater(report.cat1.total_count, 1000)
        self.assertGreater(report.cat2.total_count, 1000)
        # ATT-9515: authentic method-level coverage (no comment-only / KDoc inflation)
        self.assertGreater(report.cat3.total_count, 250)
        self.assertGreater(report.cat4.total_count, 1000)

        # Verify ratcheted sanity thresholds on live repo (method-level real coverage floor)
        ok, diag = verify_coverage_thresholds(
            report,
            min_req_tst_coverage=40.0,
            min_tst_code_coverage=15.0,
            max_code_without_spec=25,
            min_bidirectional_coverage=35.0,
        )
        self.assertTrue(ok, f"Expected repository coverage sanity thresholds to pass, got: {diag}")

    def test_scenario_38_master_table_parity_and_sync_4_columns(self):
        """TST-PRO-073.3: Verify 4-column master table parity and recalculation (Total | Verified | Implemented | Planned)."""
        with tempfile.TemporaryDirectory() as tmpdir:
            docs_req = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(docs_req, exist_ok=True)
            with open(os.path.join(docs_req, "req_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### REQ-T-001: Verified Item [Verified]\n"
                    "- **Tests**: `TST-T-001`\n\n"
                    "### REQ-T-002: Implemented Item [Implemented]\n"
                    "- **Tests**: None\n\n"
                    "### REQ-T-003: Planned Item [Planned]\n"
                    "- **Tests**: None\n"
                )

            # Master table with 4 columns
            master_4col = (
                "# Living Requirements\n\n"
                "This master index links to the 1 domain-sharded requirement files under `docs/requirements/`.\n\n"
                "| Domain Shard | Scope | Prefixes | Total | Verified | Implemented | Planned / Open |\n"
                "| :--- | :--- | :--- | :---: | :---: | :---: | :---: |\n"
                "| [Test](requirements/req_test.md) | Scope | `T` | 3 | 1 | 1 | 1 |\n\n"
                "**Total Living Requirements**: 3 across 1 domain shards.\n"
            )
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write(master_4col)

            ok, errs = verify_master_table_parity(repo_root=tmpdir)
            self.assertTrue(ok, f"Expected 4-column parity to pass, got: {errs}")

            # Now modify master table to have mismatched Implemented count
            mismatched_master = master_4col.replace("| 3 | 1 | 1 | 1 |", "| 3 | 2 | 0 | 1 |")
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write(mismatched_master)

            ok_fail, errs_fail = verify_master_table_parity(repo_root=tmpdir)
            self.assertFalse(ok_fail)
            self.assertTrue(any("Count mismatch for req_test.md" in e for e in errs_fail))

            # Recalculate should restore 4-column parity
            recalculate_master_index_tables(repo_root=tmpdir)
            ok_recalc, errs_recalc = verify_master_table_parity(repo_root=tmpdir)
            self.assertTrue(ok_recalc, f"Expected parity after recalculate, got: {errs_recalc}")

    def test_scenario_39_evidence_status_rule(self):
        """TST-PRO-073.4: Verify requirement evidence status rule ([Verified] requires existing TST)."""
        req_shards = {
            "docs/requirements/req_test.md": (
                "### REQ-E-001: Valid Verified [Verified]\n"
                "- **Tests**: `TST-E-001`\n\n"
                "### REQ-E-002: Invalid Verified [Verified]\n"
                "- **Tests**: None\n\n"
                "### REQ-E-003: Valid Implemented [Implemented]\n"
                "- **Tests**: None\n\n"
                "### REQ-E-004: Valid Planned [Planned]\n"
                "- **Tests**: None\n\n"
                "### REQ-E-005: Verified With Nonexistent Test [Verified]\n"
                "- **Tests**: `TST-NONEXISTENT-999`\n"
            )
        }
        tst_shards = {
            "docs/tests/tst_test.md": (
                "### TST-E-001: Authentic Test [Verified]\n"
                "- **Requirement(s)**: `REQ-E-001`\n"
            )
        }

        # Full check without allowlist should flag REQ-E-002 and REQ-E-005
        ok_fail, diag_fail = verify_requirement_evidence_status(
            fail_on_unverified=True,
            req_shards=req_shards,
            tst_shards=tst_shards,
            legacy_allowlist=set(),
        )
        self.assertFalse(ok_fail)
        self.assertTrue(any("REQ-E-002" in d and "missing_or_empty_tests" in d for d in diag_fail))
        self.assertTrue(any("REQ-E-005" in d and "non_existent_tests" in d for d in diag_fail))

        # Check with REQ-E-002 and REQ-E-005 in legacy allowlist (when fail_on_unverified=False)
        ok_warn, diag_warn = verify_requirement_evidence_status(
            fail_on_unverified=False,
            req_shards=req_shards,
            tst_shards=tst_shards,
            legacy_allowlist={"REQ-E-002", "REQ-E-005"},
        )
        self.assertTrue(ok_warn)
        self.assertTrue(any("Legacy ungrounded requirement" in d for d in diag_warn))

        # Only clean REQs
        clean_reqs = {
            "docs/requirements/req_clean.md": (
                "### REQ-C-001: Verified [Verified]\n"
                "- **Tests**: `TST-E-001`\n\n"
                "### REQ-C-002: Implemented [Implemented]\n"
                "- **Tests**: None\n\n"
                "### REQ-C-003: Planned [Planned]\n"
                "- **Tests**: None\n"
            )
        }
        ok_clean, diag_clean = verify_requirement_evidence_status(
            fail_on_unverified=True,
            req_shards=clean_reqs,
            tst_shards=tst_shards,
            legacy_allowlist=set(),
        )
        self.assertTrue(ok_clean, f"Expected clean evidence verification to pass, got: {diag_clean}")

    def test_scenario_40_sysreq_citation_integrity_and_dangling_detection(self):
        """TST-PRO-076.1: Verify SYSREQ citation integrity and dangling SYSREQ reference detection."""
        with tempfile.TemporaryDirectory() as tmpdir:
            sys_dir = os.path.join(tmpdir, "docs", "system")
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(sys_dir)
            os.makedirs(req_dir)

            # Valid system requirements specification
            with open(os.path.join(sys_dir, "sysreq_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# System Requirements Test\n\n"
                    "### SYSREQ-TRK-001: Telemetry Acquisition\n"
                    "- Statement: The system SHALL acquire telemetry.\n\n"
                    "## 4. Traceability Matrix\n"
                    "| `SYSREQ-TRK-001` | Telemetry | `REQ-TRK-001` | Test |\n"
                )

            # REQ citing dangling SYSREQ
            with open(os.path.join(req_dir, "req_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Living Requirements Test\n\n"
                    "### REQ-TRK-001: Sensor Driver [Verified]\n"
                    "- **System Requirement**: `SYSREQ-TRK-001`\n"
                    "- **Tests**: `TST-TRK-001`\n\n"
                    "### REQ-TRK-002: Invalid Reference [Verified]\n"
                    "- **System Requirement**: `SYSREQ-NONEXISTENT-999`\n"
                    "- **Tests**: `TST-TRK-001`\n"
                )

            ok_fail, diag_fail, report_fail = verify_system_software_traceability(
                repo_root=tmpdir,
                fail_on_dangling_sysreq=True,
            )
            self.assertFalse(ok_fail)
            self.assertTrue(any("SYSREQ-NONEXISTENT-999" in d for d in diag_fail))

            # Fix dangling citation
            with open(os.path.join(req_dir, "req_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Living Requirements Test\n\n"
                    "### REQ-TRK-001: Sensor Driver [Verified]\n"
                    "- **System Requirement**: `SYSREQ-TRK-001`\n"
                    "- **Tests**: `TST-TRK-001`\n\n"
                    "### REQ-TRK-002: Clean Second Req [Verified]\n"
                    "- **System Requirement**: `SYSREQ-TRK-001`\n"
                    "- **Tests**: `TST-TRK-001`\n"
                )

            ok_pass, diag_pass, report_pass = verify_system_software_traceability(
                repo_root=tmpdir,
                fail_on_dangling_sysreq=True,
            )
            self.assertTrue(ok_pass, f"Expected clean pass, got: {diag_pass}")
            self.assertEqual(len(report_pass["dangling_sysreq_citations"]), 0)

    def test_scenario_41_sysreq_coverage_by_software_requirements(self):
        """TST-PRO-076.2: Verify coverage calculation of SYSREQs by SWE requirements."""
        with tempfile.TemporaryDirectory() as tmpdir:
            sys_dir = os.path.join(tmpdir, "docs", "system")
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(sys_dir)
            os.makedirs(req_dir)

            # Two declared system requirements
            with open(os.path.join(sys_dir, "sysreq_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# System Requirements Test\n\n"
                    "### SYSREQ-TRK-001: Telemetry Acquisition\n"
                    "- Statement: Telemetry acquisition.\n\n"
                    "### SYSREQ-TRK-002: Data Export\n"
                    "- Statement: Data export.\n\n"
                    "## 4. Traceability Matrix\n"
                    "| `SYSREQ-TRK-001` | Telemetry | `REQ-TRK-001` | Test |\n"
                )

            # Only SYSREQ-TRK-001 is covered; SYSREQ-TRK-002 is uncovered
            with open(os.path.join(req_dir, "req_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Living Requirements Test\n\n"
                    "### REQ-TRK-001: Sensor Driver [Verified]\n"
                    "- **System Requirement**: `SYSREQ-TRK-001`\n"
                    "- **Tests**: `TST-TRK-001`\n"
                )

            ok_gap, diag_gap, report_gap = verify_system_software_traceability(
                repo_root=tmpdir,
                fail_on_missing_coverage=True,
            )
            self.assertFalse(ok_gap)
            self.assertIn("SYSREQ-TRK-002", report_gap["uncovered_sysreqs"])
            self.assertEqual(report_gap["coverage_pct"], 50.0)

            # Now add coverage for SYSREQ-TRK-002
            with open(os.path.join(req_dir, "req_test.md"), "a", encoding="utf-8") as f:
                f.write(
                    "\n### REQ-TRK-002: Export Engine [Verified]\n"
                    "- **System Requirement**: `SYSREQ-TRK-002`\n"
                    "- **Tests**: `TST-TRK-001`\n"
                )

            ok_full, diag_full, report_full = verify_system_software_traceability(
                repo_root=tmpdir,
                fail_on_missing_coverage=True,
            )
            self.assertTrue(ok_full, f"Expected 100% coverage pass, got: {diag_full}")
            self.assertEqual(report_full["coverage_pct"], 100.0)
            self.assertEqual(len(report_full["uncovered_sysreqs"]), 0)

    def test_scenario_42_prefix_tailoring_rules_and_swe_derived_classification(self):
        """TST-PRO-076.3: Verify domain and prefix tailoring rules for software-derived requirements."""
        # Assert canonical UI and process prefixes belong to SWE_DERIVED_PREFIXES
        self.assertIn("UI", SWE_DERIVED_PREFIXES)
        self.assertIn("UNT", SWE_DERIVED_PREFIXES)
        self.assertIn("PRO", SWE_DERIVED_PREFIXES)
        self.assertIn("PER", SWE_DERIVED_PREFIXES)
        self.assertIn("SET", SWE_DERIVED_PREFIXES)
        self.assertIn("REV", SWE_DERIVED_PREFIXES)
        self.assertIn("STP", SWE_DERIVED_PREFIXES)

        # Assert telemetry and data exchange prefixes belong to SYSTEM_REFINED_PREFIXES
        self.assertIn("TRK", SYSTEM_REFINED_PREFIXES)
        self.assertIn("CON", SYSTEM_REFINED_PREFIXES)
        self.assertIn("FIL", SYSTEM_REFINED_PREFIXES)
        self.assertIn("DAT", SYSTEM_REFINED_PREFIXES)
        self.assertIn("EXP", SYSTEM_REFINED_PREFIXES)

    def test_scenario_43_live_repository_sys_traceability_integration(self):
        """TST-PRO-076.4: Verify system-to-software requirement traceability across live repository."""
        ok, diag, report = verify_system_software_traceability()
        self.assertTrue(ok, f"Expected live repository traceability to pass, got: {diag}")
        self.assertEqual(report["coverage_pct"], 100.0)
        self.assertEqual(report["covered_count"], 21)
        self.assertEqual(report["sysreq_count"], 21)
        self.assertEqual(len(report["dangling_sysreq_citations"]), 0)
        self.assertEqual(len(report["uncovered_sysreqs"]), 0)

    def test_scenario_44_requirement_attributes_validation(self):
        """TST-PRO-077.1: Verify attribute presence and domain validation for Priority, Type, and Verification Method."""
        valid_content = """### REQ-VAL-001: Valid Requirement [Verified]
- **Tests**: `TST-VAL-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `ValidComponent.kt`
"""
        missing_pri = """### REQ-VAL-002: Missing Priority [Planned]
- **Tests**: `TST-VAL-002`
- **Type**: Non-Functional
- **Verification Method**: Integration
"""
        missing_type = """### REQ-VAL-003: Missing Type [Planned]
- **Tests**: `TST-VAL-003`
- **Priority**: Critical
- **Verification Method**: Formal Analysis
"""
        missing_vm = """### REQ-VAL-004: Missing Verification Method [Planned]
- **Tests**: `TST-VAL-004`
- **Priority**: Low
- **Type**: Functional
"""
        invalid_values = """### REQ-VAL-005: Invalid Attribute Values [Planned]
- **Tests**: `TST-VAL-005`
- **Priority**: SuperHigh
- **Type**: UnknownType
- **Verification Method**: HandWaving
"""

        # 1. Valid requirement passes
        shards_valid = {"docs/requirements/req_valid.md": valid_content}
        defective_valid = find_missing_requirement_attributes(req_shards=shards_valid)
        self.assertEqual(len(defective_valid), 0)

        # 2. Missing Priority detected
        shards_mis_pri = {"docs/requirements/req_test.md": missing_pri}
        defective_pri = find_missing_requirement_attributes(req_shards=shards_mis_pri)
        self.assertEqual(len(defective_pri), 1)
        self.assertEqual(defective_pri[0]["req_id"], "REQ-VAL-002")
        self.assertIn("Priority", defective_pri[0]["missing"])

        # 3. Missing Type detected
        shards_mis_type = {"docs/requirements/req_test.md": missing_type}
        defective_type = find_missing_requirement_attributes(req_shards=shards_mis_type)
        self.assertEqual(len(defective_type), 1)
        self.assertEqual(defective_type[0]["req_id"], "REQ-VAL-003")
        self.assertIn("Type", defective_type[0]["missing"])

        # 4. Missing Verification Method detected
        shards_mis_vm = {"docs/requirements/req_test.md": missing_vm}
        defective_vm = find_missing_requirement_attributes(req_shards=shards_mis_vm)
        self.assertEqual(len(defective_vm), 1)
        self.assertEqual(defective_vm[0]["req_id"], "REQ-VAL-004")
        self.assertIn("Verification Method", defective_vm[0]["missing"])

        # 5. Invalid values detected
        shards_invalid = {"docs/requirements/req_test.md": invalid_values}
        defective_inv = find_missing_requirement_attributes(req_shards=shards_invalid)
        self.assertEqual(len(defective_inv), 1)
        self.assertEqual(defective_inv[0]["req_id"], "REQ-VAL-005")
        self.assertEqual(len(defective_inv[0]["invalid"]), 3)

    def test_scenario_45_diff_attribute_enforcement_and_legacy_tolerance(self):
        """TST-PRO-077.2: Verify diff enforcement fails on new REQs without attributes, while legacy REQs pass with warning."""
        shard_content = """### REQ-LEG-001: Legacy Item [Verified]
- **Tests**: `TST-LEG-001`
- **Implementation**: `Legacy.kt`

### REQ-NEW-001: New Item [Planned]
- **Tests**: `TST-NEW-001`
- **Implementation**: `New.kt`
"""
        shards = {"docs/requirements/req_test.md": shard_content}

        # Diff adds REQ-NEW-001 without attributes
        diff_text = """diff --git a/docs/requirements/req_test.md b/docs/requirements/req_test.md
+### REQ-NEW-001: New Item [Planned]
+- **Tests**: `TST-NEW-001`
+- **Implementation**: `New.kt`
"""
        ok, diag = verify_requirement_attributes(
            req_shards=shards,
            diff_text=diff_text,
            enforce_attributes=False,
        )
        self.assertFalse(ok)
        self.assertTrue(any("REQ-NEW-001" in msg and "ERROR" in msg for msg in diag))

        # Now give REQ-NEW-001 valid attributes in shard
        shard_content_fixed = """### REQ-LEG-001: Legacy Item [Verified]
- **Tests**: `TST-LEG-001`
- **Implementation**: `Legacy.kt`

### REQ-NEW-001: New Item [Planned]
- **Tests**: `TST-NEW-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `New.kt`
"""
        shards_fixed = {"docs/requirements/req_test.md": shard_content_fixed}
        ok_fixed, diag_fixed = verify_requirement_attributes(
            req_shards=shards_fixed,
            diff_text=diff_text,
            enforce_attributes=False,
        )
        self.assertTrue(ok_fixed, f"Expected pass with legacy tolerance, got: {diag_fixed}")
        self.assertTrue(any("WARNING" in msg and "REQ-LEG-001" in msg for msg in diag_fixed))
        self.assertTrue(any("1 legacy requirements tolerated" in msg for msg in diag_fixed))

    def test_scenario_46_strict_attribute_enforcement_flag(self):
        """TST-PRO-077.3: Verify --enforce-attributes fails if ANY legacy requirement lacks attributes."""
        shard_content = """### REQ-LEG-001: Legacy Item [Verified]
- **Tests**: `TST-LEG-001`
- **Implementation**: `Legacy.kt`
"""
        shards = {"docs/requirements/req_test.md": shard_content}

        # Default mode (not enforced, no diff) -> passes with warning
        ok_def, diag_def = verify_requirement_attributes(
            req_shards=shards,
            diff_text="",
            enforce_attributes=False,
        )
        self.assertTrue(ok_def)
        self.assertTrue(any("WARNING" in msg for msg in diag_def))

        # Strict mode (--enforce-attributes) -> fails
        ok_strict, diag_strict = verify_requirement_attributes(
            req_shards=shards,
            diff_text="",
            enforce_attributes=True,
        )
        self.assertFalse(ok_strict)
        self.assertTrue(any("ERROR" in msg and "REQ-LEG-001" in msg for msg in diag_strict))

    def test_scenario_47_req_pro_077_living_doc_attribute_presence(self):
        """TST-PRO-077.4: Verify REQ-PRO-077 defines Priority, Type, and Verification Method in living documentation."""
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        req_dir = os.path.join(repo_root, "docs", "requirements")
        ps_files = sorted(
            fn for fn in os.listdir(req_dir)
            if fn == "req_process_stability.md" or (fn.startswith("req_process_stability_part") and fn.endswith(".md"))
        )
        self.assertTrue(len(ps_files) > 0, "Expected req_process_stability*.md shard(s)")

        shards = {}
        for fn in ps_files:
            with open(os.path.join(req_dir, fn), "r", encoding="utf-8") as f:
                shards[f"docs/requirements/{fn}"] = f.readlines()
        defective = find_missing_requirement_attributes(req_shards=shards)

        # Filter defective items to check if REQ-PRO-077 is among them
        defective_pro_077 = [d for d in defective if d["req_id"] == "REQ-PRO-077"]
        self.assertEqual(
            len(defective_pro_077),
            0,
            f"REQ-PRO-077 must have valid attributes, but was flagged: {defective_pro_077}",
        )






    def test_scenario_44_verify_tests_field_format_valid_entries(self):
        """TST-PRO-075.1: Assert valid single/multiple TST IDs and recognized placeholders pass."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            req_dir = os.path.join(tmp_dir, "docs", "requirements")
            os.makedirs(req_dir)
            valid_content = """# Domain Shard
### REQ-TST-001: Test Valid Single [Verified]
- **Tests**: `TST-CON-001`
- **Implementation**: `ClassA.kt`

### REQ-TST-002: Test Valid Multiple [Verified]
- **Tests**: `TST-CON-001`, `TST-CON-002`, `TST-MAN-005`
- **Implementation**: `ClassB.kt`

### REQ-TST-003: Test Valid Placeholder None [Verified]
- **Tests**: None
- **Implementation**: `ClassC.kt`

### REQ-TST-004: Test Valid Placeholder Planned [Planned]
- **Tests**: `Planned`
- **Implementation**: `ClassD.kt`

### REQ-TST-005: Test Valid Placeholder Manual inspection [Verified]
- **Tests**: Manual inspection
- **Implementation**: `ClassE.kt`
"""
            with open(os.path.join(req_dir, "req_test.md"), "w", encoding="utf-8") as f:
                f.write(valid_content)

            ok, diag = verify_tests_field_format(repo_root=tmp_dir)
            self.assertTrue(ok, f"Expected valid Tests fields to pass, got: {diag}")
            self.assertTrue(any("PASS: All Tests fields" in d for d in diag))

    def test_scenario_45_verify_tests_field_format_rejects_corrupted_and_source_files(self):
        """TST-PRO-075.2 & TST-PRO-075.3: Assert rejection of unclosed backticks, dangling code, source files, and trailing tickets."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            req_dir = os.path.join(tmp_dir, "docs", "requirements")
            os.makedirs(req_dir)
            invalid_content = """# Domain Shard
### REQ-BAD-001: Unclosed backtick [Verified]
- **Tests**: `TST-CON-001
- **Implementation**: `ClassA.kt`

### REQ-BAD-002: Dangling code fragment [Verified]
- **Tests**: code == 201` check that inadvertently classified
- **Implementation**: `ClassB.kt`

### REQ-BAD-003: Source code files in Tests [Verified]
- **Tests**: `PeriodsViewModel.kt`, `PeriodMapScreen.kt`
- **Implementation**: `ClassC.kt`

### REQ-BAD-004: Trailing tickets annotation [Verified]
- **Tests**: `TST-CON-001` | **Tickets**: `ATT-1234`
- **Implementation**: `ClassD.kt`
"""
            with open(os.path.join(req_dir, "req_bad.md"), "w", encoding="utf-8") as f:
                f.write(invalid_content)

            ok, diag = verify_tests_field_format(repo_root=tmp_dir)
            self.assertFalse(ok, "Expected invalid Tests fields to fail")
            diag_text = "\n".join(diag)
            self.assertIn("REQ-BAD-001", diag_text)
            self.assertIn("unclosed backtick", diag_text)
            self.assertIn("REQ-BAD-002", diag_text)
            self.assertIn("invalid Tests field format", diag_text)
            self.assertIn("REQ-BAD-003", diag_text)
            self.assertIn("source code file in Tests field", diag_text)
            self.assertIn("REQ-BAD-004", diag_text)

    def test_scenario_46_verify_tests_field_format_live_repo(self):
        """TST-PRO-075.4: Assert all living requirement shards in repository pass Tests format verification."""
        ok, diag = verify_tests_field_format()
        self.assertTrue(ok, f"Expected live repository requirement shards to pass Tests format rule, got: {diag}")

    def test_scenario_47_bidirectional_traceability_clean_pass_with_baseline(self):
        """TST-PRO-087.1 (Criterion 1): Valid bidirectional traceability with baselined orphans passes cleanly."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            req_dir = os.path.join(tmp_dir, "docs", "requirements")
            tst_dir = os.path.join(tmp_dir, "docs", "tests")
            tools_dir = os.path.join(tmp_dir, "tools")
            os.makedirs(req_dir)
            os.makedirs(tst_dir)
            os.makedirs(tools_dir)

            with open(os.path.join(req_dir, "req_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Shard\n"
                    "### REQ-DOM-001: First Requirement [Verified]\n- **Tests**: `TST-DOM-001`\n\n"
                    "### REQ-DOM-002: Baselined Legacy Requirement [Verified]\n- **Tests**: `Planned`\n"
                )

            with open(os.path.join(tst_dir, "tst_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Test Shard\n"
                    "### TST-DOM-001: First Test [Verified]\n- **Verifies**: `REQ-DOM-001`\n"
                )

            baseline_data = {
                "metadata": {"total_baseline_orphans": 1},
                "orphan_requirements": ["REQ-DOM-002"],
            }
            baseline_path = os.path.join(tools_dir, "traceability_baseline.json")
            with open(baseline_path, "w", encoding="utf-8") as f:
                json.dump(baseline_data, f)

            ok, diag, report = verify_traceability_orphans(
                repo_root=tmp_dir,
                baseline_path=baseline_path,
                fail_on_orphans=True,
            )
            self.assertTrue(ok, f"Expected clean pass, got: {diag}")
            self.assertEqual(report["orphan_count"], 1)
            self.assertEqual(report["unbaselined_orphans"], [])
            self.assertEqual(report["stale_orphans"], [])

    def test_scenario_48_criterion_1_unbaselined_orphan_rejection(self):
        """TST-PRO-087.1 (Criterion 1): Requirements without verifying test outside baseline are rejected."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            req_dir = os.path.join(tmp_dir, "docs", "requirements")
            tst_dir = os.path.join(tmp_dir, "docs", "tests")
            tools_dir = os.path.join(tmp_dir, "tools")
            os.makedirs(req_dir)
            os.makedirs(tst_dir)
            os.makedirs(tools_dir)

            with open(os.path.join(req_dir, "req_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Shard\n"
                    "### REQ-DOM-001: Verified Requirement [Verified]\n- **Tests**: `TST-DOM-001`\n\n"
                    "### REQ-DOM-003: Unbaselined Orphan [Verified]\n- **Tests**: `Planned`\n"
                )

            with open(os.path.join(tst_dir, "tst_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Test Shard\n"
                    "### TST-DOM-001: First Test [Verified]\n- **Verifies**: `REQ-DOM-001`\n"
                )

            baseline_path = os.path.join(tools_dir, "traceability_baseline.json")
            with open(baseline_path, "w", encoding="utf-8") as f:
                json.dump({"orphan_requirements": []}, f)

            ok, diag, report = verify_traceability_orphans(
                repo_root=tmp_dir,
                baseline_path=baseline_path,
                fail_on_orphans=True,
            )
            self.assertFalse(ok, "Expected failure on unbaselined orphan")
            diag_text = "\n".join(diag)
            self.assertIn("REQ-DOM-003", diag_text)
            self.assertIn("Criterion 1", diag_text)
            self.assertEqual(report["unbaselined_orphans"], ["REQ-DOM-003"])

    def test_scenario_49_criterion_2_dangling_target_requirement_rejection(self):
        """TST-PRO-087.1 (Criterion 2): Tests referencing non-existent requirements are rejected."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            req_dir = os.path.join(tmp_dir, "docs", "requirements")
            tst_dir = os.path.join(tmp_dir, "docs", "tests")
            tools_dir = os.path.join(tmp_dir, "tools")
            os.makedirs(req_dir)
            os.makedirs(tst_dir)
            os.makedirs(tools_dir)

            with open(os.path.join(req_dir, "req_test.md"), "w", encoding="utf-8") as f:
                f.write("# Shard\n### REQ-DOM-001: Real Requirement [Verified]\n- **Tests**: `TST-DOM-001`\n")

            with open(os.path.join(tst_dir, "tst_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Test Shard\n"
                    "### TST-DOM-001: Valid Test [Verified]\n- **Verifies**: `REQ-DOM-001`\n\n"
                    "### TST-DOM-002: Broken Test [Verified]\n- **Verifies**: `REQ-NONEXISTENT-999`\n"
                )

            baseline_path = os.path.join(tools_dir, "traceability_baseline.json")
            with open(baseline_path, "w", encoding="utf-8") as f:
                json.dump({"orphan_requirements": []}, f)

            ok, diag, report = verify_traceability_orphans(
                repo_root=tmp_dir,
                baseline_path=baseline_path,
                fail_on_orphans=True,
            )
            self.assertFalse(ok, "Expected failure on dangling requirement target")
            diag_text = "\n".join(diag)
            self.assertIn("REQ-NONEXISTENT-999", diag_text)
            self.assertIn("Criterion 2", diag_text)

    def test_scenario_50_criterion_3_ratchet_monotonicity_and_inflation_rejection(self):
        """TST-PRO-087.1 (Criterion 3): Ratchet rejects baseline inflation when orphan count grows."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            req_dir = os.path.join(tmp_dir, "docs", "requirements")
            tst_dir = os.path.join(tmp_dir, "docs", "tests")
            tools_dir = os.path.join(tmp_dir, "tools")
            os.makedirs(req_dir)
            os.makedirs(tst_dir)
            os.makedirs(tools_dir)

            with open(os.path.join(req_dir, "req_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Shard\n"
                    "### REQ-DOM-001: Req 1 [Verified]\n- **Tests**: `Planned`\n\n"
                    "### REQ-DOM-002: Req 2 [Verified]\n- **Tests**: `Planned`\n"
                )

            with open(os.path.join(tst_dir, "tst_test.md"), "w", encoding="utf-8") as f:
                f.write("# Empty Test Shard\n")

            # Baseline has only 1 orphan, but 2 exist in docs -> inflation
            baseline_path = os.path.join(tools_dir, "traceability_baseline.json")
            with open(baseline_path, "w", encoding="utf-8") as f:
                json.dump({"orphan_requirements": ["REQ-DOM-001"]}, f)

            ok, diag, report = verify_traceability_orphans(
                repo_root=tmp_dir,
                baseline_path=baseline_path,
                fail_on_orphans=True,
            )
            self.assertFalse(ok, "Expected failure when orphan count exceeds baseline count")
            diag_text = "\n".join(diag)
            self.assertIn("Criterion 3 Ratchet", diag_text)

    def test_scenario_51_criterion_3_stale_baseline_rejection_forces_shrink(self):
        """TST-PRO-087.1 (Criterion 3): Resolving an orphan forces baseline shrinking (stale baseline rejected)."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            req_dir = os.path.join(tmp_dir, "docs", "requirements")
            tst_dir = os.path.join(tmp_dir, "docs", "tests")
            tools_dir = os.path.join(tmp_dir, "tools")
            os.makedirs(req_dir)
            os.makedirs(tst_dir)
            os.makedirs(tools_dir)

            with open(os.path.join(req_dir, "req_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Shard\n"
                    "### REQ-DOM-001: Resolved Requirement [Verified]\n- **Tests**: `TST-DOM-001`\n"
                )

            with open(os.path.join(tst_dir, "tst_test.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Test Shard\n"
                    "### TST-DOM-001: Verifying Test [Verified]\n- **Verifies**: `REQ-DOM-001`\n"
                )

            # Baseline still lists REQ-DOM-001 even though it was resolved
            baseline_path = os.path.join(tools_dir, "traceability_baseline.json")
            with open(baseline_path, "w", encoding="utf-8") as f:
                json.dump({"orphan_requirements": ["REQ-DOM-001"]}, f)

            ok, diag, report = verify_traceability_orphans(
                repo_root=tmp_dir,
                baseline_path=baseline_path,
                fail_on_orphans=True,
            )
            self.assertFalse(ok, "Expected failure when baseline contains resolved requirement")
            diag_text = "\n".join(diag)
            self.assertIn("resolved requirement(s): REQ-DOM-001", diag_text)
            self.assertEqual(report["stale_orphans"], ["REQ-DOM-001"])

    def test_scenario_52_verifies_field_syntax_variants_compatibility(self):
        """TST-PRO-087.1: Validates parser compatibility across Verifies, Requirement(s), and Target Requirement."""
        req_shards = {
            "req_demo.md": (
                "### REQ-DEMO-001: Item 1 [Verified]\n- **Tests**: `TST-DEMO-001`\n\n"
                "### REQ-DEMO-002: Item 2 [Verified]\n- **Tests**: `TST-DEMO-002`\n\n"
                "### REQ-DEMO-003: Item 3 [Verified]\n- **Tests**: `TST-DEMO-003`\n"
            )
        }
        tst_shards = {
            "tst_demo.md": (
                "### TST-DEMO-001: Test 1 [Verified]\n- **Verifies**: `REQ-DEMO-001`\n\n"
                "### TST-DEMO-002: Test 2 [Verified]\n- **Requirement(s)**: `REQ-DEMO-002`\n\n"
                "### TST-DEMO-003: Test 3 [Verified]\n- **Target Requirement**: `REQ-DEMO-003`\n"
            )
        }
        res = find_traceability_orphans(req_shards=req_shards, tst_shards=tst_shards)
        self.assertEqual(len(res.orphan_reqs), 0)
        self.assertEqual(len(res.dangling_req_cites), 0)
        self.assertEqual(len(res.tsts_without_reqs), 0)

    def test_scenario_53_live_repository_traceability_orphans_governance(self):
        """TST-PRO-087.1 / TST-PRO-087.3: Assert live repository passes bidirectional traceability with baseline."""
        ok, diag, report = verify_traceability_orphans()
        self.assertTrue(ok, f"Expected live repository to pass traceability governance, got: {diag}")
        self.assertEqual(report["unbaselined_orphans"], [])
        self.assertEqual(report["stale_orphans"], [])
        self.assertEqual(report["orphan_count"], 0)
        self.assertEqual(report["baseline_count"], 0)

    def test_scenario_54_verify_qa_audits_enforces_auditor_independence(self):
        """TST-PRO-091.4: verify_qa_audits enforces auditor role independence (qa/agent2 vs coordinator/agent1)."""
        with tempfile.TemporaryDirectory() as tmpdir:
            audits_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(audits_dir, exist_ok=True)
            target_file = os.path.join(audits_dir, "sprint_2026-46.3.md")

            content_template = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-46.3\n\n"
                "**Auditor Role**: `{role}`\n\n"
                "**Overall Process Verdict**: **COMPLIANT**\n\n"
                "| ATT-6149 | Gate Records Export | COMPLIANT |\n"
                "| ATT-6150 | Metrics Persistence | COMPLIANT |\n\n"
                "### Ticket: ATT-6149\n* **Process Verdict**: **COMPLIANT**\n\n"
                "### Ticket: ATT-6150\n* **Process Verdict**: **COMPLIANT**\n"
            )

            # coordinator role rejected
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(content_template.format(role="coordinator"))
            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("lacks ASPICE SUP.1 independence" in m for m in msgs))

            # agent1 role rejected
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(content_template.format(role="agent1"))
            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("lacks ASPICE SUP.1 independence" in m for m in msgs))

            # qa role accepted
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(content_template.format(role="qa"))
            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertTrue(ok, f"Expected pass for qa role, got: {msgs}")

            # agent2 role accepted
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(content_template.format(role="agent2"))
            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertTrue(ok, f"Expected pass for agent2 role, got: {msgs}")

    def test_scenario_55_verify_qa_audits_enforces_dynamic_sample_size(self):
        """TST-PRO-091.2: verify_qa_audits enforces dynamic sample size >= max(2, ceil(0.10 * N))."""
        with tempfile.TemporaryDirectory() as tmpdir:
            audits_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(audits_dir, exist_ok=True)
            target_file = os.path.join(audits_dir, "sprint_2026-46.3.md")

            # 25 total tickets requires ceil(25 * 0.10) = 3 samples. 2 sampled tickets should fail.
            content_insufficient = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-46.3\n\n"
                "**Auditor Role**: `qa`\n\n"
                "**Sample Size**: 2 / 25 tickets (8.0%)\n\n"
                "**Overall Process Verdict**: **COMPLIANT**\n\n"
                "| ATT-6149 | Gate Records Export | COMPLIANT |\n"
                "| ATT-6150 | Metrics Persistence | COMPLIANT |\n\n"
                "### Ticket: ATT-6149\n* **Process Verdict**: **COMPLIANT**\n\n"
                "### Ticket: ATT-6150\n* **Process Verdict**: **COMPLIANT**\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(content_insufficient)
            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("below required >= 10% dynamic threshold" in m for m in msgs))

            # 3 sampled tickets out of 25 tickets passes (>= 3)
            content_sufficient = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-46.3\n\n"
                "**Auditor Role**: `qa`\n\n"
                "**Sample Size**: 3 / 25 tickets (12.0%)\n\n"
                "**Overall Process Verdict**: **COMPLIANT**\n\n"
                "| ATT-6149 | Gate Records Export | COMPLIANT |\n"
                "| ATT-6150 | Metrics Persistence | COMPLIANT |\n"
                "| ATT-6151 | Notification Service | COMPLIANT |\n\n"
                "### Ticket: ATT-6149\n* **Process Verdict**: **COMPLIANT**\n\n"
                "### Ticket: ATT-6150\n* **Process Verdict**: **COMPLIANT**\n\n"
                "### Ticket: ATT-6151\n* **Process Verdict**: **COMPLIANT**\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(content_sufficient)
            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertTrue(ok, f"Expected pass for sufficient sample size, got: {msgs}")

    def test_scenario_56_verify_qa_audits_requires_corrective_action_links(self):
        """TST-PRO-091.3: verify_qa_audits requires Section 4 with Jira ticket links [ATT-XXXX] for NON-COMPLIANT audits."""
        with tempfile.TemporaryDirectory() as tmpdir:
            audits_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(audits_dir, exist_ok=True)
            target_file = os.path.join(audits_dir, "sprint_2026-46.3.md")

            # Missing Section 4 on NON-COMPLIANT verdict
            content_no_sec4 = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-46.3\n\n"
                "**Auditor Role**: `qa`\n\n"
                "**Overall Process Verdict**: **NON-COMPLIANT**\n\n"
                "| ATT-6149 | Gate Records Export | NON-COMPLIANT |\n"
                "| ATT-6150 | Metrics Persistence | COMPLIANT |\n\n"
                "### Ticket: ATT-6149\n* **Process Verdict**: **NON-COMPLIANT**\n\n"
                "### Ticket: ATT-6150\n* **Process Verdict**: **COMPLIANT**\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(content_no_sec4)
            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("missing Section 4" in m for m in msgs))

            # Section 4 present but lacking Jira ticket links
            content_sec4_no_links = content_no_sec4 + (
                "\n## 4. Non-Compliance Tracking & Remediation\n"
                "Some issues were found but no ticket was filed yet.\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(content_sec4_no_links)
            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("lacks required Jira corrective action ticket links" in m for m in msgs))

            # Section 4 with valid Jira ticket link passes
            content_sec4_with_links = content_no_sec4 + (
                "\n## 4. Non-Compliance Tracking & Remediation\n"
                "- Ticket: [ATT-7025](https://jira.example.com/browse/ATT-7025) - Fix gate verification\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(content_sec4_with_links)
            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-46.3", repo_root=tmpdir)
            self.assertTrue(ok, f"Expected pass when corrective action ticket link is present, got: {msgs}")

    def test_scenario_57_req_pro_094_strict_attribute_enforcement_default(self):
        """TST-PRO-094: Verify strict attribute enforcement is enabled by default without flags."""
        shard_content = """### REQ-LEG-001: Legacy Item [Verified]
- **Tests**: `TST-LEG-001`
- **Implementation**: `Legacy.kt`
"""
        shards = {"docs/requirements/req_test.md": shard_content}

        # Default mode (no enforce_attributes argument specified) -> MUST fail strictly under REQ-PRO-094
        ok_def, diag_def = verify_requirement_attributes(
            req_shards=shards,
            diff_text="",
        )
        self.assertFalse(ok_def, "Default verification must fail when attributes are missing")
        self.assertTrue(any("ERROR" in msg and "REQ-LEG-001" in msg for msg in diag_def))
        self.assertTrue(any("lacks required attributes" in msg for msg in diag_def))

        # Explicitly opt-out via enforce_attributes=False -> passes with warning
        ok_lenient, diag_lenient = verify_requirement_attributes(
            req_shards=shards,
            diff_text="",
            enforce_attributes=False,
        )
        self.assertTrue(ok_lenient)
        self.assertTrue(any("WARNING" in msg and "REQ-LEG-001" in msg for msg in diag_lenient))

        # Fully compliant requirement -> passes strictly with PASS message
        compliant_shard = """### REQ-LEG-001: Legacy Item [Verified]
- **Tests**: `TST-LEG-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `Legacy.kt`
"""
        ok_comp, diag_comp = verify_requirement_attributes(
            req_shards={"docs/requirements/req_test.md": compliant_shard},
            diff_text="",
        )
        self.assertTrue(ok_comp)
        self.assertTrue(any("PASS: 100% of living requirements define valid Priority, Type, and Verification Method attributes" in msg for msg in diag_comp))

    def test_scenario_58_tst_pro_099_1_junit_xml_parsing_and_mapping(self):
        """TST-PRO-099.1: Verify parsing JUnit XML results and mapping testcases to TST-XXX IDs."""
        with tempfile.TemporaryDirectory() as tmpdir:
            xml_path = os.path.join(tmpdir, "TEST-com.atrainingtracker.ExampleTest.xml")
            with open(xml_path, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<testsuite name="com.atrainingtracker.ExampleTest" tests="3" failures="0" errors="0" skipped="1" time="0.35">\n'
                    '  <testcase classname="com.atrainingtracker.ExampleTest" name="testFoo_TST_PRO_099" time="0.10"/>\n'
                    '  <testcase classname="com.atrainingtracker.ExampleTest" name="testBar_TST_PRO_005" time="0.15"/>\n'
                    '  <testcase classname="com.atrainingtracker.ExampleTest" name="testSkipped" time="0.10">\n'
                    '    <skipped message="temporarily skipped"/>\n'
                    '  </testcase>\n'
                    '</testsuite>\n'
                )

            res = parse_junit_xml_results(results_dir=tmpdir)
            self.assertEqual(res["summary"]["total"], 3)
            self.assertEqual(res["summary"]["passed"], 2)
            self.assertEqual(res["summary"]["skipped"], 1)
            self.assertEqual(res["summary"]["failures"], 0)
            self.assertEqual(res["summary"]["errors"], 0)
            self.assertIn("TST-PRO-099", res["by_tst"])
            self.assertEqual(res["by_tst"]["TST-PRO-099"]["status"], "PASS")
            self.assertEqual(len(res["by_tst"]["TST-PRO-099"]["passing_cases"]), 1)
            self.assertIn("TST-PRO-005", res["by_tst"])

    def test_scenario_59_tst_pro_099_2_failing_evidence_rejection(self):
        """TST-PRO-099.2: Verify verify_verified_test_evidence rejects [Verified] when testcase fails (Criterion 1)."""
        with tempfile.TemporaryDirectory() as tmpdir:
            xml_path = os.path.join(tmpdir, "TEST-com.atrainingtracker.FailureTest.xml")
            with open(xml_path, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<testsuite name="com.atrainingtracker.FailureTest" tests="1" failures="1" errors="0" time="0.05">\n'
                    '  <testcase classname="com.atrainingtracker.FailureTest" name="testBroken_TST_PRO_099" time="0.05">\n'
                    '    <failure message="AssertionError: expected true but got false">Stack trace details</failure>\n'
                    '  </testcase>\n'
                    '</testsuite>\n'
                )

            synthetic_tsts = {
                "docs/tests/tst_test.md": (
                    "### TST-PRO-099: Test Result-Driven Verification [Verified]\n"
                    "- **Requirement(s)**: `REQ-PRO-099`\n"
                )
            }
            ok, diag = verify_verified_test_evidence(
                repo_root=tmpdir,
                results_dir=tmpdir,
                tst_shards=synthetic_tsts,
            )
            self.assertFalse(ok, "Failing test result must cause verification to fail (Criterion 1)")
            self.assertTrue(any("ERROR" in msg and "TST-PRO-099" in msg and "AssertionError" in msg for msg in diag))

    def test_scenario_60_tst_pro_099_3_unbacked_tst_ratchet_baseline(self):
        """TST-PRO-099.3: Verify novel unbacked TST fails while legacy ratchet baseline items pass (Criterion 2 & 3)."""
        # 1. Legacy unbacked item in synthetic baseline passes with warning
        legacy_shard = {
            "docs/tests/tst_legacy.md": (
                "### TST-BUG-001: Legacy Bug Test [Verified]\n"
                "- **Requirement(s)**: `REQ-BUG-001`\n"
            )
        }
        empty_results = {"testcases": [], "summary": {}, "by_tst": {}}
        ok_leg, diag_leg = verify_verified_test_evidence(
            repo_root=self._synth_repo_dir,
            test_results=empty_results,
            code_tags={},
            baseline_allowlist=frozenset({"TST-BUG-001"}),
            tst_shards=legacy_shard,
        )
        self.assertTrue(ok_leg, "Legacy unbacked item in baseline must pass")
        self.assertTrue(any("WARNING (Legacy unbacked TST)" in msg and "TST-BUG-001" in msg for msg in diag_leg))

        # 2. Novel unbacked item outside baseline fails with ERROR
        novel_shard = {
            "docs/tests/tst_novel.md": (
                "### TST-NOVEL-999: Novel Test Without Code [Verified]\n"
                "- **Requirement(s)**: `REQ-NOVEL-999`\n"
            )
        }
        ok_nov, diag_nov = verify_verified_test_evidence(
            repo_root=self._synth_repo_dir,
            test_results=empty_results,
            code_tags={},
            baseline_allowlist=frozenset({"TST-BUG-001"}),
            tst_shards=novel_shard,
        )
        self.assertFalse(ok_nov, "Novel unbacked item outside baseline must fail (Criterion 2)")
        self.assertTrue(any("ERROR" in msg and "TST-NOVEL-999" in msg and "outside ratchet baseline" in msg for msg in diag_nov))

    def test_scenario_61_tst_pro_099_clean_worktree_safety(self):
        """TST-PRO-099: Verify clean worktree safety when test-results directory does not exist (REQ-PRO-099.5)."""
        clean_shard = {
            "docs/tests/tst_clean.md": (
                "### TST-PRO-099: Clean Worktree Spec [Verified]\n"
                "- **Requirement(s)**: `REQ-PRO-099`\n"
            )
        }
        with tempfile.TemporaryDirectory() as tmpdir:
            tools_dir = os.path.join(tmpdir, "tools")
            os.makedirs(tools_dir, exist_ok=True)
            with open(os.path.join(tools_dir, "test_clean_stub.py"), "w", encoding="utf-8") as f:
                f.write(
                    "import unittest\n"
                    "class CleanStub(unittest.TestCase):\n"
                    "    @tst('TST-PRO-099')\n"
                    "    def test_clean_worktree(self):\n"
                    "        pass\n"
                )
            ok, diag = verify_verified_test_evidence(
                repo_root=tmpdir,
                results_dir="/path/that/does/not/exist/in/clean/worktree",
                tst_shards=clean_shard,
            )
            self.assertTrue(ok, f"Clean worktree without build outputs must not crash or fail unexpectedly: {diag}")

    def test_scenario_62_tst_pro_100_verify_test_evidence(self):
        """TST-PRO-100.2: Verify verify_test_evidence validates test evidence records and rejects failures (REQ-PRO-100.4)."""
        with tempfile.TemporaryDirectory() as tmpdir:
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)

            # 1. Clean initialized directory with README.md passes
            with open(os.path.join(ev_dir, "README.md"), "w", encoding="utf-8") as f:
                f.write("# Test Evidence\n")
            ok_clean, diag_clean = verify_test_evidence(repo_root=tmpdir)
            self.assertTrue(ok_clean, f"Clean initialized directory must pass: {diag_clean}")
            self.assertTrue(any("README.md verified" in m for m in diag_clean))

            # 2. Passing sprint evidence record passes
            passing_data = {
                "target": "sprint_2026-46.8",
                "type": "sprint",
                "commit": "abc1234",
                "timestamp": "2026-11-16T00:00:00Z",
                "unit_tests": {"total": 10, "passed": 10, "failures": 0, "errors": 0},
            }
            with open(os.path.join(ev_dir, "sprint_2026-46.8.json"), "w", encoding="utf-8") as f:
                json.dump(passing_data, f)

            ok_pass, diag_pass = verify_test_evidence(repo_root=tmpdir)
            self.assertTrue(ok_pass, f"Passing evidence record must pass: {diag_pass}")

            # Specific target query passes
            ok_spec, diag_spec = verify_test_evidence(target_id="sprint_2026-46.8", repo_root=tmpdir)
            self.assertTrue(ok_spec)

            # Missing specific target query fails
            ok_miss, diag_miss = verify_test_evidence(target_id="sprint_9999-99.9", repo_root=tmpdir)
            self.assertFalse(ok_miss)
            self.assertTrue(any("Missing test evidence record" in m for m in diag_miss))

            # 3. Failing evidence record triggers error
            failing_data = {
                "target": "sprint_2026-46.9",
                "type": "sprint",
                "commit": "def5678",
                "timestamp": "2026-11-16T01:00:00Z",
                "unit_tests": {"total": 10, "passed": 8, "failures": 2, "errors": 0},
            }
            with open(os.path.join(ev_dir, "sprint_2026-46.9.json"), "w", encoding="utf-8") as f:
                json.dump(failing_data, f)

            ok_fail, diag_fail = verify_test_evidence(repo_root=tmpdir)
            self.assertFalse(ok_fail)
            self.assertTrue(any("reports 2 failure(s)" in m for m in diag_fail))

    def test_scenario_63_tst_pro_101_1_triage_unbacked_classification_and_csv(self):
        """TST-PRO-101.1: Verify deterministic triage classification and CSV export compatibility."""
        with tempfile.TemporaryDirectory() as tmpdir:
            tst_shards = {
                "docs/tests/tst_sample.md": (
                    "### TST-DOM-001: Sample Unit [Verified]\n"
                    "- **Requirement(s)**: `REQ-DOM-001`\n"
                    "- **Component**: `SampleWidgetTest.kt`\n"
                    "### TST-DOM-002: Manual Tap [Verified]\n"
                    "- **Requirement(s)**: `REQ-DOM-002`\n"
                    "- **Test Description**: 1. Tap button on device.\n"
                    "### TST-DOM-003: [SUPERSEDED by TST-DOM-001] Old [Verified]\n"
                    "- **Requirement(s)**: `REQ-DOM-003`\n"
                    "### TST-DOM-004: Missing Unit [Verified]\n"
                    "- **Requirement(s)**: `REQ-DOM-004`\n"
                    "- **Test Description**: Assert calculation invariant.\n"
                )
            }
            req_shards = {
                "docs/requirements/req_sample.md": (
                    "### REQ-DOM-001: Unit Req [Verified]\n"
                    "- **Verification Method**: Unit\n"
                    "### REQ-DOM-002: Manual Req [Verified]\n"
                    "- **Verification Method**: On-Device Manual\n"
                    "### REQ-DOM-004: Missing Req [Verified]\n"
                    "- **Verification Method**: Unit\n"
                )
            }
            test_sources = {
                "app/src/test/SampleWidgetTest.kt": "class SampleWidgetTest {}",
            }
            csv_path = os.path.join(tmpdir, "docs", "engineering", "test_evidence", "triage.csv")
            report, diag = triage_unbacked_verified_tsts(
                repo_root=tmpdir,
                out_csv=csv_path,
                tst_shards=tst_shards,
                req_shards=req_shards,
                test_sources=test_sources,
                code_tags={},
                baseline_allowlist=frozenset({"TST-DOM-001", "TST-DOM-999"}),
            )
            self.assertEqual(report["total_unbacked_verified_tsts"], 4)
            self.assertEqual(report["by_category"]["unit-test-backed"], 1)
            self.assertEqual(report["by_category"]["UI/manual-only"], 1)
            self.assertEqual(report["by_category"]["obsolete/duplicate"], 1)
            self.assertEqual(report["by_category"]["missing test code"], 1)
            self.assertEqual(report["stale_baseline_ids"], ["TST-DOM-999"])
            self.assertTrue(os.path.isfile(csv_path))

    def test_scenario_64_tst_pro_101_2_3_4_live_repo_ratchet_zero(self):
        """TST-PRO-101.2, TST-PRO-101.3, TST-PRO-101.4 (re-baselined ATT-9515): Verify live repo passes shrinking method-level ratchet honestly."""
        from tools.verify_requirement_governance import load_verified_tst_ratchet_baseline

        self.assertEqual(len(LEGACY_UNBACKED_VERIFIED_TSTS), 0, "Legacy in-code ratchet constant remains 0")
        ok, diag = verify_verified_test_evidence(results_dir="/nonexistent/clean_worktree")
        self.assertTrue(ok, f"Live repository --check-verified-evidence must pass cleanly: {diag}")
        joined = "\n".join(diag)
        self.assertIn("ATT-9515 re-baseline", joined)
        self.assertIn("legacy comment-only in shrinking ratchet", joined)
        ratchet = load_verified_tst_ratchet_baseline()
        self.assertTrue(ratchet["exists"], "tools/verified_tst_ratchet_baseline.json must exist")
        ratchet_ids = ratchet["legacy_comment_only"] | ratchet["doc_lint_only_excluded"]
        report, _ = triage_unbacked_verified_tsts()
        unbacked_ids = {e["tst_id"] for e in report.get("entries", [])}
        self.assertLessEqual(report["total_unbacked_verified_tsts"], len(ratchet_ids))
        self.assertTrue(
            unbacked_ids.issubset(ratchet_ids),
            f"Found unbacked [Verified] TSTs outside shrinking ratchet: {sorted(unbacked_ids - ratchet_ids)[:10]}",
        )

    def test_scenario_65_tst_pro_101_5_hoechstmass_mirror_parity(self):
        """TST-PRO-101.5: Verify Hoechstmass mirror exposes parameterized triage_unbacked_verified_tsts."""
        from tools.hoechstmass.tools.verify_requirement_governance import triage_unbacked_verified_tsts as hm_triage
        self.assertTrue(callable(hm_triage))

    def test_scenario_66_tst_pro_102_1_sysreq_boundary_no_false_positive(self):
        """TST-PRO-102.1: SYSREQ-DEX-001 must NOT false-match as REQ-DEX-001 in traceability or test index."""
        from tools.verify_requirement_governance import _collect_test_file_index

        with tempfile.TemporaryDirectory() as tmpdir:
            sys_dir = os.path.join(tmpdir, "docs", "system")
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(sys_dir)
            os.makedirs(req_dir)

            with open(os.path.join(sys_dir, "sysreq_data.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### SYSREQ-DEX-001: Export\n"
                    "| `SYSREQ-DEX-001` | Export | No standalone SWE REQ here |\n"
                )
            with open(os.path.join(req_dir, "req_data.md"), "w", encoding="utf-8") as f:
                f.write("### REQ-DAT-001: Data Storage [Verified]\n- **Tests**: `TST-DAT-001`\n")

            ok, _, report = verify_system_software_traceability(
                repo_root=tmpdir,
                fail_on_missing_coverage=False,
            )
            self.assertTrue(ok)
            self.assertEqual(report["sys_to_swe_map"]["SYSREQ-DEX-001"], [])
            self.assertEqual(report["covered_count"], 0)
            self.assertEqual(report["swe_refinement_covered_count"], 0)

            _, req_in_tests = _collect_test_file_index(
                tmpdir,
                test_sources={"app/src/test/SysOnlyTest.kt": "// Verifies SYSREQ-DEX-001 and REQ-DAT-001"},
            )
            self.assertNotIn("REQ-DEX-001", req_in_tests)
            self.assertIn("REQ-DAT-001", req_in_tests)

    def test_scenario_67_tst_pro_102_2_derived_prefix_exclusion(self):
        """TST-PRO-102.2: Process/derived REQs (REQ-PRO-*) must be excluded from sys_to_swe refinements."""
        with tempfile.TemporaryDirectory() as tmpdir:
            sys_dir = os.path.join(tmpdir, "docs", "system")
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(sys_dir)
            os.makedirs(req_dir)

            with open(os.path.join(sys_dir, "sysreq_trk.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### SYSREQ-TRK-001: Tracking\n"
                    "| `SYSREQ-TRK-001` | Tracking | `REQ-PRO-054`, `REQ-TRK-001` |\n"
                )
            with open(os.path.join(req_dir, "req_pro.md"), "w", encoding="utf-8") as f:
                f.write("### REQ-PRO-054: Governance [Verified]\n- References `SYSREQ-TRK-001`\n")
            with open(os.path.join(req_dir, "req_trk.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### REQ-TRK-001: Live Tracking [Verified]\n- References `SYSREQ-TRK-001`\n"
                    "### REQ-TRK-002: Unlinked Tracking [Verified]\n"
                )

            ok, _, report = verify_system_software_traceability(repo_root=tmpdir)
            self.assertTrue(ok)
            self.assertEqual(report["sys_to_swe_map"]["SYSREQ-TRK-001"], ["REQ-TRK-001"])
            self.assertNotIn("REQ-PRO-054", report["swe_to_sys_map"])
            self.assertEqual(report["swe_refinement_total_count"], 2)
            self.assertEqual(report["swe_refinement_covered_count"], 1)
            self.assertEqual(report["swe_refinement_coverage_pct"], 50.0)

    def test_scenario_68_tst_pro_102_3_bidirectional_sys_coverage_live_repo(self):
        """TST-PRO-102.3: Live repository reports authentic bidirectional SYS/SWE coverage without bogus IDs (REQ-PRO-102.3)."""
        ok, diag, report = verify_system_software_traceability()
        self.assertTrue(ok, f"Expected live --verify-sys-trace pass, got: {diag}")
        self.assertEqual(report["covered_count"], report["sysreq_count"])
        self.assertEqual(report["sysreq_count"], 21)
        all_mapped_reqs = {r for reqs in report["sys_to_swe_map"].values() for r in reqs}
        self.assertFalse(any(r.startswith("REQ-DEX-") for r in all_mapped_reqs))
        self.assertFalse(any(r.startswith("REQ-PRO-") for r in all_mapped_reqs))
        self.assertGreaterEqual(report["swe_refinement_total_count"], 362)
        self.assertGreaterEqual(report["swe_refinement_covered_count"], 346)
        # ATT-9521 (C-07): Bulk map-styling & auto-naming links were semantically pruned from SYSREQ-TRK-004
        # into explicit Derived (SW-only) rationales while preserving 100% reverse classification.
        self.assertGreaterEqual(report["swe_refinement_coverage_pct"], 85.0)
        self.assertEqual(report["reverse_classified_pct"], 100.0)
        self.assertEqual(report["forward_reverse_mismatches"], 0)

    def test_scenario_69_tst_pro_103_1_system_requirement_attribute_and_derived_parser(self):
        """TST-PRO-103.1: Parse System Requirement(s) (SYSREQ-* & Derived (SW-only)) and enforce unclassified rejection."""
        with tempfile.TemporaryDirectory() as tmpdir:
            sys_dir = os.path.join(tmpdir, "docs", "system")
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(sys_dir)
            os.makedirs(req_dir)

            with open(os.path.join(sys_dir, "sysreq_trk.md"), "w", encoding="utf-8") as f:
                f.write("### SYSREQ-TRK-001: Sensors\n")
            with open(os.path.join(req_dir, "req_trk.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### REQ-TRK-001: Linked [Verified]\n"
                    "- **System Requirement(s)**: `SYSREQ-TRK-001`\n\n"
                    "### REQ-WEA-001: Pebble Derived [Implemented]\n"
                    "- **System Requirement(s)**: Derived (SW-only) — Companion watch software\n\n"
                    "### REQ-TRK-002: Missing Classification [Verified]\n"
                )

            ok_fail, diag_fail, rep_fail = verify_system_software_traceability(
                repo_root=tmpdir,
                fail_on_unclassified_swe=True,
            )
            self.assertFalse(ok_fail)
            self.assertEqual(rep_fail["unclassified_swe_refinement_reqs"], ["REQ-TRK-002"])
            self.assertIn("REQ-WEA-001", rep_fail["swe_derived_sw_only_map"])
            self.assertTrue(any("REQ-TRK-002" in d for d in diag_fail))

            with open(os.path.join(req_dir, "req_trk.md"), "a", encoding="utf-8") as f:
                f.write("- **System Requirement(s)**: `SYSREQ-TRK-001`\n")

            ok_pass, _, rep_pass = verify_system_software_traceability(
                repo_root=tmpdir,
                fail_on_unclassified_swe=True,
            )
            self.assertTrue(ok_pass)
            self.assertEqual(rep_pass["reverse_classified_count"], 3)
            self.assertEqual(rep_pass["reverse_classified_pct"], 100.0)
            self.assertEqual(rep_pass["unclassified_swe_refinement_reqs"], [])

    def test_scenario_70_tst_pro_103_2_live_reverse_sys_trace_100pct(self):
        """TST-PRO-103.2: Live repository achieves 100% System-Refinement classification with 0 unclassified REQs (REQ-PRO-103.2)."""
        ok, diag, report = verify_system_software_traceability(fail_on_unclassified_swe=True)
        self.assertTrue(ok, f"Expected live --check-reverse-sys-trace pass, got: {diag}")
        self.assertEqual(report["unclassified_swe_refinement_reqs"], [])
        self.assertEqual(report["reverse_classified_count"], report["swe_refinement_total_count"])
        self.assertEqual(
            report["swe_refinement_covered_count"] + report["swe_derived_sw_only_count"],
            report["swe_refinement_total_count"],
        )
        self.assertGreaterEqual(report["swe_refinement_total_count"], 362)
        self.assertEqual(report["reverse_classified_pct"], 100.0)

    def test_scenario_71_tst_pro_103_3_rad_clm_prefix_classification(self):
        """TST-PRO-103.3: Assert RAD and CLM belong to SYSTEM_REFINED_PREFIXES and REQ-PRO-* stays excluded."""
        self.assertIn("RAD", SYSTEM_REFINED_PREFIXES)
        self.assertIn("CLM", SYSTEM_REFINED_PREFIXES)
        self.assertIn("PRO", SWE_DERIVED_PREFIXES)
        self.assertNotIn("PRO", SYSTEM_REFINED_PREFIXES)

    def test_scenario_72_tst_pro_104_1_code_to_shard_orphan_detection(self):
        # TST-PRO-104.1: Code-to-Shard Orphan Detection & Exclusion Test
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            src_dir = os.path.join(tmpdir, "app", "src", "main", "java")
            os.makedirs(req_dir)
            os.makedirs(tst_dir)
            os.makedirs(src_dir)

            with open(os.path.join(req_dir, "req_core.md"), "w", encoding="utf-8") as f:
                f.write("### REQ-COR-001: Authentic Core [Implemented]\n- **Tests**: `TST-COR-001`\n- **Description**: Core.\n")
            with open(os.path.join(tst_dir, "tst_core.md"), "w", encoding="utf-8") as f:
                f.write("### TST-COR-001: Authentic Core Test [Implemented]\n- **Requirement(s)**: `REQ-COR-001`\n")

            with open(os.path.join(src_dir, "Component.kt"), "w", encoding="utf-8") as f:
                f.write("// Traceability: REQ-COR-001.1, TST-COR-001.2, REQ-SIM-001\nclass Component\n")

            orph_reqs, orph_tsts, count = find_code_traceability_orphans(repo_root=tmpdir, search_dirs=["app/src/main"])
            self.assertEqual(len(orph_reqs), 0)
            self.assertEqual(len(orph_tsts), 0)
            self.assertEqual(count, 1)

            ok, diag, rep = verify_code_traceability_orphans(repo_root=tmpdir, search_dirs=["app/src/main"])
            self.assertTrue(ok)
            self.assertEqual(rep["orphan_req_count"], 0)

            with open(os.path.join(src_dir, "Orphan.kt"), "w", encoding="utf-8") as f:
                f.write("// REQ-ORP-999 and TST-ORP-999\nclass Orphan\n")

            ok_fail, diag_fail, rep_fail = verify_code_traceability_orphans(repo_root=tmpdir, search_dirs=["app/src/main"])
            self.assertFalse(ok_fail)
            self.assertIn("REQ-ORP-999", rep_fail["orphan_reqs"])
            self.assertIn("TST-ORP-999", rep_fail["orphan_tsts"])

    def test_scenario_73_tst_pro_104_2_shard_header_count_sync_and_validation(self):
        # TST-PRO-104.2: Living Doc Shard Header Synchronization & Audit Test
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir)
            os.makedirs(tst_dir)

            with open(os.path.join(req_dir, "req_sample.md"), "w", encoding="utf-8") as f:
                f.write("# Living Requirements\n**Total Requirements**: 1\n\n### REQ-SMP-001: S1\n### REQ-SMP-002: S2\n")
            with open(os.path.join(tst_dir, "tst_sample.md"), "w", encoding="utf-8") as f:
                f.write("# Living Tests\n**Total Tests**: 5\n\n### TST-SMP-001: T1\n")

            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write("# Index\n| [Sample](requirements/req_sample.md) | D | `SMP` | 1 | 0 | 0 | 1 |\n**Total Living Requirements**: 1 across 1 domain shards.\n")
            with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as f:
                f.write("# Index\n| [Sample](tests/tst_sample.md) | D | `SMP` | 5 | 0 | 0 | 5 |\n**Total Living Tests**: 5 across 1 domain shards.\n")

            ok_fail, diag_fail = verify_shard_header_counts(repo_root=tmpdir)
            self.assertFalse(ok_fail)
            self.assertTrue(any("header count" in d for d in diag_fail))

            recalculate_master_index_tables(repo_root=tmpdir)

            ok_pass, diag_pass = verify_shard_header_counts(repo_root=tmpdir)
            self.assertTrue(ok_pass, f"Expected header pass after recalc, got: {diag_pass}")

            with open(os.path.join(req_dir, "req_sample.md"), "r", encoding="utf-8") as f:
                self.assertIn("**Total Requirements**: 2", f.read())
            with open(os.path.join(tst_dir, "tst_sample.md"), "r", encoding="utf-8") as f:
                self.assertIn("**Total Tests**: 1", f.read())

    def test_scenario_74_tst_pro_104_3_req_description_ratchet_and_coverage(self):
        # TST-PRO-104.3: Description Field Ratchet & Field Coverage Reporting Test
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(req_dir)

            with open(os.path.join(req_dir, "req_dom.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### REQ-LEG-001: Legacy REQ [Verified]\n"
                    "- **Rationale**: Legacy.\n\n"
                    "### REQ-NEW-001: New REQ without Description [Planned]\n"
                    "- **Rationale**: New.\n\n"
                    "### REQ-NEW-002: New REQ with Description [Planned]\n"
                    "- **Rationale**: New.\n"
                    "- **Description**: Non-empty contract description.\n"
                    "- **Implementation**: `Target.kt`\n"
                    "- **Acceptance Criteria**: Given X When Y Then Z.\n"
                )

            baseline = frozenset({"REQ-LEG-001"})

            ok_fail, diag_fail, rep_fail = verify_req_descriptions(
                repo_root=tmpdir,
                baseline=baseline,
                fail_on_missing=True,
            )
            self.assertFalse(ok_fail)
            self.assertEqual(rep_fail["unbaselined_missing"], ["REQ-NEW-001"])

            with open(os.path.join(req_dir, "req_dom.md"), "r", encoding="utf-8") as f:
                fixed_content = f.read().replace("### REQ-NEW-001: New REQ without Description [Planned]\n- **Rationale**: New.", "### REQ-NEW-001: New REQ with Description [Planned]\n- **Description**: Fixed desc.\n- **Rationale**: New.")
            with open(os.path.join(req_dir, "req_dom.md"), "w", encoding="utf-8") as f:
                f.write(fixed_content)

            ok_pass, _, rep_pass = verify_req_descriptions(
                repo_root=tmpdir,
                baseline=baseline,
                fail_on_missing=True,
            )
            self.assertTrue(ok_pass)
            self.assertEqual(rep_pass["unbaselined_missing"], [])

            cov = calculate_req_field_coverage(repo_root=tmpdir)
            self.assertEqual(cov["total_reqs"], 3)
            self.assertEqual(cov["description_count"], 2)
            formatted = format_req_field_coverage(cov)
            self.assertIn("Description Coverage:", formatted)

    def test_scenario_75_tst_pro_104_4_live_repo_governance_parity(self):
        # TST-PRO-104.4: Restored Requirement Governance & Evidence Cross-Check Test
        h_ok, h_diag = verify_shard_header_counts()
        self.assertTrue(h_ok, f"Shard headers failed on live repo: {h_diag}")

        d_ok, d_diag, _ = verify_req_descriptions(fail_on_missing=True)
        self.assertTrue(d_ok, f"Req descriptions failed on live repo: {d_diag}")

        c_ok, c_diag, _ = verify_code_traceability_orphans(fail_on_orphans=True)
        self.assertTrue(c_ok, f"Code orphans failed on live repo: {c_diag}")

    def test_scenario_76_tst_pro_091_12_verifier_rejects_self_referential_corrective_actions(self):
        # TST-PRO-091.12: Self-Reference Rejection in Verifier Test (REQ-PRO-091.3 / ATT-8153)
        with tempfile.TemporaryDirectory() as tmpdir:
            audits_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(audits_dir, exist_ok=True)

            target_file = os.path.join(audits_dir, "sprint_2026-11-16_03_nacht.md")
            content_self_referential = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-11-16_03_Nacht\n\n"
                "**Auditor Role**: `qa`\n\n"
                "**Overall Process Verdict**: **NON-COMPLIANT**\n\n"
                "| Metric | Value |\n| :--- | :--- |\n| **Sample Size** | 2 / 10 |\n\n"
                "| Ticket | Summary | Verdict |\n| :--- | :--- | :---: |\n"
                "| ATT-9901 | Test 1 | FAIL |\n"
                "| ATT-9902 | Test 2 | PASS |\n\n"
                "## 4. Non-Compliance Tracking & Remediation\n\n"
                "* **ATT-9901**: Process deviation in Role Separation; Corrective Action Ticket: [ATT-9901](https://example.com/ATT-9901)\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(content_self_referential)

            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-11-16_03_Nacht", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("self-referential corrective action ticket" in m for m in msgs))

            content_distinct = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-11-16_03_Nacht\n\n"
                "**Auditor Role**: `qa`\n\n"
                "**Overall Process Verdict**: **NON-COMPLIANT**\n\n"
                "| Metric | Value |\n| :--- | :--- |\n| **Sample Size** | 2 / 10 |\n\n"
                "| Ticket | Summary | Verdict |\n| :--- | :--- | :---: |\n"
                "| ATT-9901 | Test 1 | FAIL |\n"
                "| ATT-9902 | Test 2 | PASS |\n\n"
                "## 4. Non-Compliance Tracking & Remediation\n\n"
                "* **ATT-9901**: Process deviation in Role Separation; Corrective Action Ticket: [ATT-9999](https://example.com/ATT-9999)\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(content_distinct)

            ok2, msgs2 = verify_qa_audits(sprint_name="sprint/2026-11-16_03_Nacht", repo_root=tmpdir)
            self.assertTrue(ok2, f"Expected pass with distinct corrective action ticket, got: {msgs2}")

            gf_file = os.path.join(audits_dir, "sprint_2026-46.6.md")
            with open(gf_file, "w", encoding="utf-8") as f:
                f.write(content_self_referential.replace("2026-11-16_03_Nacht", "2026-46.6"))
            ok3, msgs3 = verify_qa_audits(sprint_name="sprint/2026-46.6", repo_root=tmpdir)
            self.assertTrue(ok3, f"Expected grandfathered pass for legacy 2026-46.6 audit, got: {msgs3}")

    def test_scenario_77_tst_pro_117_1_retro_write_allowlist_and_exemptions(self):
        # TST-PRO-117.1: Autonomous Retro Write-Allowlist & Protected Path Guard (REQ-PRO-117 / ATT-8584)
        allowed_files = [
            "docs/engineering/retros/Sprint_Review_and_Retro_ATT-8655.md",
            "docs/engineering/gates/sprint_2026-11-17_02_spaet.md",
            "docs/engineering/qa_audits/sprint_2026-11-17_02_spaet.md",
            "docs/engineering/reviews/sprint_2026-11-17_02_spaet.md",
            "docs/engineering/test_evidence/sprint_2026-11-17_02_Spät.json",
            "docs/engineering/test_evidence/sprint_2026-11-17_02_Spät.md",
            "docs/engineering/metrics/process_metrics.jsonl",
            "docs/management/risk_register.md",
        ]
        ok, msgs = verify_retro_write_allowlist(
            changed_files=allowed_files,
            commit_message="chore(ceremony2): sprint 2026-11-17_02_Spät closure (ATT-8655)",
        )
        self.assertTrue(ok, f"Allowlisted ceremony2 files should pass: {msgs}")

        protected_cases = [
            ".agents/rules/aspice_governance.md",
            ".agents/skills/sprint-planner/SKILL.md",
            "docs/coding_standards.md",
            "docs/design_guidelines.md",
            "docs/project_governance.md",
            "docs/project_protocol.md",
            "docs/engineering/rule_history_archive.md",
            "tools/verify_requirement_governance.py",
        ]
        for protected_path in protected_cases:
            bad_ok, bad_msgs = verify_retro_write_allowlist(
                changed_files=allowed_files + [protected_path],
                commit_message="chore(ceremony2): sprint 2026-11-17_02_Spät closure (ATT-8655)",
            )
            self.assertFalse(bad_ok, f"Protected path {protected_path} must be rejected in ceremony2")
            self.assertTrue(any("PROHIBITED protected" in m and protected_path in m for m in bad_msgs), bad_msgs)

        non_allow_ok, non_allow_msgs = verify_retro_write_allowlist(
            changed_files=["app/src/main/java/Foo.kt"],
            commit_message="chore(ceremony2): sprint 2026-11-17_02_Spät closure (ATT-8655)",
        )
        self.assertFalse(non_allow_ok)
        self.assertTrue(any("non-allowlisted" in m for m in non_allow_msgs), non_allow_msgs)

        # Dedicated ticket commit (non-ceremony2) and Interactive-PO trailer are exempted
        ticket_ok, ticket_msgs = verify_retro_write_allowlist(
            changed_files=[".agents/rules/aspice_governance.md", "tools/verify_requirement_governance.py"],
            commit_message="ATT-8584: Restrict files editable during autonomous Schicht Retro",
        )
        self.assertTrue(ticket_ok, f"Dedicated ticket commit must be exempted: {ticket_msgs}")

        po_ok, po_msgs = verify_retro_write_allowlist(
            changed_files=[".agents/rules/aspice_governance.md", "docs/coding_standards.md"],
            commit_message="chore(ceremony2): interactive PO hardening\n\nInteractive-PO: Rainer Blind",
        )
        self.assertTrue(po_ok, f"Interactive-PO commit must be exempted: {po_msgs}")

        # Pre-cutoff historical commit (8aa881df) on live repo passes without false positives
        hist_ok, hist_msgs = verify_retro_write_allowlist(commit_ref="8aa881df")
        self.assertTrue(hist_ok, f"Historical pre-cutoff commit 8aa881df must pass: {hist_msgs}")

        # Real git repo test with post-cutoff (> 1794925800) UTF-8 umlaut filenames & protected-path violation
        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(os.environ)
            git_env["GIT_AUTHOR_DATE"] = "2026-11-17T22:00:00+01:00"
            git_env["GIT_COMMITTER_DATE"] = "2026-11-17T22:00:00+01:00"
            subprocess.check_call(["git", "init"], cwd=tmpdir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.check_call(["git", "config", "user.name", "Test Agent"], cwd=tmpdir)
            subprocess.check_call(["git", "config", "user.email", "test@atrainingtracker.local"], cwd=tmpdir)

            umlaut_allowed = [
                "docs/engineering/gates/sprint_2026-11-17_02_spät.md",
                "docs/engineering/qa_audits/sprint_2026-11-17_02_spät.md",
                "docs/engineering/reviews/sprint_2026-11-17_02_spät.md",
                "docs/engineering/test_evidence/sprint_2026-11-17_02_Spät.json",
                "docs/engineering/retros/Sprint_Review_and_Retro_ATT-8655.md",
                "docs/engineering/metrics/process_metrics.jsonl",
                "docs/management/risk_register.md",
            ]
            for rel in umlaut_allowed:
                full_p = os.path.join(tmpdir, rel)
                os.makedirs(os.path.dirname(full_p), exist_ok=True)
                with open(full_p, "w", encoding="utf-8") as f:
                    f.write("test\n")

            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "chore(ceremony2): sprint 2026-11-17_02_Spät closure (ATT-8655)"],
                cwd=tmpdir,
                env=git_env,
                stdout=subprocess.DEVNULL,
            )
            umlaut_ok, umlaut_msgs = verify_retro_write_allowlist(commit_ref="HEAD", repo_root=tmpdir)
            self.assertTrue(umlaut_ok, f"Post-cutoff umlaut ceremony2 commit must pass with core.quotePath=false: {umlaut_msgs}")

            prot_file = os.path.join(tmpdir, ".agents", "rules", "aspice_governance.md")
            os.makedirs(os.path.dirname(prot_file), exist_ok=True)
            with open(prot_file, "w", encoding="utf-8") as f:
                f.write("unauthorized\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "chore(ceremony2): unauthorized rule edit (ATT-8655)"],
                cwd=tmpdir,
                env=git_env,
                stdout=subprocess.DEVNULL,
            )
            prot_ok, prot_msgs = verify_retro_write_allowlist(commit_ref="HEAD", repo_root=tmpdir)
            self.assertFalse(prot_ok, "Post-cutoff ceremony2 protected-path edit must fail")
            self.assertTrue(any("PROHIBITED protected" in m and ".agents/rules/aspice_governance.md" in m for m in prot_msgs), prot_msgs)

    def test_scenario_78_tst_pro_118_5_verifier_rejects_synthetic_att_ca_links(self):
        """TST-PRO-118.5: verify_qa_audits rejects synthetic ATT-CA-* placeholders on post-cutoff audits (REQ-PRO-118.5)."""
        with tempfile.TemporaryDirectory() as tmpdir:
            audits_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(audits_dir, exist_ok=True)

            post_file = os.path.join(audits_dir, "sprint_2026-11-17_02_spät.md")
            synthetic_content = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-11-17_02_Spät\n\n"
                "**Auditor Role**: `agent2`\n\n"
                "**Overall Process Verdict**: **NON-COMPLIANT**\n\n"
                "| Metric | Value |\n| :--- | :--- |\n| **Sample Size** | 2 / 10 |\n\n"
                "| Ticket | Summary | Verdict |\n| :--- | :--- | :---: |\n"
                "| ATT-9901 | Test 1 | FAIL |\n"
                "| ATT-9902 | Test 2 | PASS |\n\n"
                "## 4. Non-Compliance Tracking & Remediation\n\n"
                "* **ATT-9901**: Process deviation in 4-Augen Role Separation; Corrective Action Ticket: [ATT-CA-4-Augen-Role-Separation](https://example.com/ATT-CA-4-Augen-Role-Separation)\n"
            )
            with open(post_file, "w", encoding="utf-8") as f:
                f.write(synthetic_content)

            ok, msgs = verify_qa_audits(sprint_name="sprint/2026-11-17_02_Spät", repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("synthetic placeholder corrective action link(s)" in m for m in msgs), msgs)

            real_content = synthetic_content.replace(
                "[ATT-CA-4-Augen-Role-Separation](https://example.com/ATT-CA-4-Augen-Role-Separation)",
                "[ATT-9999](https://atrainingtracker.atlassian.net/browse/ATT-9999)",
            )
            with open(post_file, "w", encoding="utf-8") as f:
                f.write(real_content)

            ok_real, msgs_real = verify_qa_audits(sprint_name="sprint/2026-11-17_02_Spät", repo_root=tmpdir)
            self.assertTrue(ok_real, f"Expected pass with real ATT-9999 link, got: {msgs_real}")

            gf_file = os.path.join(audits_dir, "sprint_2026-11-17_01_früh.md")
            with open(gf_file, "w", encoding="utf-8") as f:
                f.write(synthetic_content.replace("2026-11-17_02_Spät", "2026-11-17_01_Früh"))
            ok_gf, msgs_gf = verify_qa_audits(sprint_name="sprint/2026-11-17_01_Früh", repo_root=tmpdir)
            self.assertTrue(ok_gf, f"Expected pre-fix closed audit 2026-11-17_01_Früh to remain grandfathered, got: {msgs_gf}")

    def test_scenario_79_tst_pro_119_4_ceremony2_allowlist_permits_baseline_manifest(self):
        """TST-PRO-119.4: verify_retro_write_allowlist accepts docs/releases/<baseline>/manifest.md in chore(ceremony2) (REQ-PRO-119.3)."""
        ok, msgs = verify_retro_write_allowlist(
            changed_files=[
                "docs/releases/sprint_2026-11-17_02_Spät/manifest.md",
                "docs/engineering/retros/Sprint_Review_and_Retro_ATT-8655.md",
            ],
            commit_message="chore(ceremony2): close sprint and record baseline manifest",
        )
        self.assertTrue(ok, f"Expected baseline manifest to be allowlisted in ceremony2, got: {msgs}")

        bad_ok, bad_msgs = verify_retro_write_allowlist(
            changed_files=[
                "docs/releases/sprint_2026-11-17_02_Spät/manifest.md",
                "tools/baseline_manager.py",
            ],
            commit_message="chore(ceremony2): unauthorized tool edit",
        )
        self.assertFalse(bad_ok, f"Protected tool path must still fail in ceremony2, got: {bad_msgs}")

    def test_scenario_79b_att_9898_reject_product_edits_under_ceremony_ticket_keys(self):
        """ATT-9898 / REQ-PRO-117 / TST-PRO-117.1: Reject app/src/** edits under Review & Retro ceremony keys even without chore(ceremony2)."""
        # 1. Direct evaluation catches ceremony ticket ATT-9889 modifying app/src/** without chore(ceremony2)
        bad_test_ok, bad_test_msgs = verify_retro_write_allowlist(
            changed_files=["app/src/test/java/com/atrainingtracker/trainingtracker/TrainingApplicationLapTest.kt"],
            commit_message="ATT-9889: fix duplicate getApplicationContext() overload in TrainingApplicationLapTest",
        )
        self.assertFalse(bad_test_ok, f"app/src/** edit under ATT-9889 must be rejected: {bad_test_msgs}")
        self.assertTrue(any("ATT-9889" in m and "app/src/**" in m for m in bad_test_msgs), bad_test_msgs)

        bad_main_ok, bad_main_msgs = verify_retro_write_allowlist(
            changed_files=["app/src/main/java/com/atrainingtracker/Foo.kt"],
            commit_message="fix(ATT-9946): unreviewed hotfix",
            ceremony_ticket_keys={"ATT-9946"},
        )
        self.assertFalse(bad_main_ok, f"app/src/main/** edit under ceremony key ATT-9946 must be rejected: {bad_main_msgs}")
        self.assertTrue(any("ATT-9946" in m and "app/src/**" in m for m in bad_main_msgs), bad_main_msgs)

        # 2. Dedicated product ticket mentioning a ceremony key in trailing text/body must NOT false-positive
        prod_ok, prod_msgs = verify_retro_write_allowlist(
            changed_files=["app/src/main/java/com/atrainingtracker/Foo.kt"],
            commit_message="ATT-9898: enforce guard after ATT-9889\n\nFollow-up from ATT-9889.",
            ceremony_ticket_keys={"ATT-9889"},
        )
        self.assertTrue(prod_ok, f"Product ticket commit must pass: {prod_msgs}")

        # 3. Historical pre-cutoff incident commit dbb6400e remains grandfathered on live repo
        hist_ok, hist_msgs = verify_retro_write_allowlist(commit_ref="dbb6400e")
        self.assertTrue(hist_ok, f"Historical pre-ATT-9898 commit dbb6400e must remain grandfathered: {hist_msgs}")

        # 4. Real git repository tests across all 3 offline ceremony-key discovery signals (post-cutoff)
        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(
                os.environ,
                GIT_AUTHOR_DATE="2026-11-30T07:00:00+01:00",
                GIT_COMMITTER_DATE="2026-11-30T07:00:00+01:00",
            )
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.check_call(["git", "config", "user.name", "Test Agent"], cwd=tmpdir)
            subprocess.check_call(["git", "config", "user.email", "test@atrainingtracker.local"], cwd=tmpdir)

            # Base commit on develop: Sprint_Review_and_Retro_ATT-9991.md + risk_register.md referencing ATT-9992
            retros_dir = os.path.join(tmpdir, "docs", "engineering", "retros")
            os.makedirs(retros_dir, exist_ok=True)
            with open(os.path.join(retros_dir, "Sprint_Review_and_Retro_ATT-9991.md"), "w", encoding="utf-8") as f:
                f.write("# Sprint Review & Retro ATT-9991\n")
            mgt_dir = os.path.join(tmpdir, "docs", "management")
            os.makedirs(mgt_dir, exist_ok=True)
            with open(os.path.join(mgt_dir, "risk_register.md"), "w", encoding="utf-8") as f:
                f.write(
                    "| 2026-11-30 | 2026-11-30_01_Früh | Sprint Coordinator (`ATT-9992`) | Ceremony 1 |\n"
                    "| 2026-11-30 | 2026-11-30_01_Früh | Sprint Coordinator (`ATT-9994`) | Ceremony 1 |\n"
                )
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(["git", "commit", "-m", "ATT-9992: Ceremony 1 Risk Review for Schicht 2026-11-30_01_Früh"], cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL)

            # Signal C: Ceremony 1 commit mentioning ATT-9993 touching risk_register.md -> must PASS
            with open(os.path.join(mgt_dir, "risk_register.md"), "a", encoding="utf-8") as f:
                f.write("| 2026-11-30 | 2026-11-30_02_Spät | Sprint Coordinator (`ATT-9993`) | Ceremony 1 |\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(["git", "commit", "-m", "chore(ceremony1): ATT-9993 record Ceremony 1 Risk Review"], cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL)
            c1_ok, c1_msgs = verify_retro_write_allowlist(base_ref="develop", repo_root=tmpdir)
            self.assertTrue(c1_ok, f"Ceremony 1 risk_register.md commit should pass: {c1_msgs}")

            # Violation via Signal A (retro file ATT-9991) without chore(ceremony2)
            src_test = os.path.join(tmpdir, "app", "src", "test", "java", "LapTest.kt")
            os.makedirs(os.path.dirname(src_test), exist_ok=True)
            with open(src_test, "w", encoding="utf-8") as f:
                f.write("class LapTest\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(["git", "commit", "-m", "ATT-9991: fix duplicate override in LapTest"], cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL)
            v1_ok, v1_msgs = verify_retro_write_allowlist(commit_ref="HEAD", repo_root=tmpdir)
            self.assertFalse(v1_ok, f"Expected ATT-9991 app/src/test edit to fail: {v1_msgs}")
            self.assertTrue(any("ATT-9991" in m and "app/src/**" in m for m in v1_msgs), v1_msgs)

            # Violation via Signal B (risk_register.md-only ATT-9994) without chore(ceremony2)
            src_risk = os.path.join(tmpdir, "app", "src", "test", "java", "RiskPatchTest.kt")
            with open(src_risk, "w", encoding="utf-8") as f:
                f.write("class RiskPatchTest\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(["git", "commit", "-m", "ATT-9994: patch test under risk-register retro key"], cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL)
            v2_ok, v2_msgs = verify_retro_write_allowlist(commit_ref="HEAD", repo_root=tmpdir)
            self.assertFalse(v2_ok, f"Expected ATT-9994 app/src/test edit to fail: {v2_msgs}")
            self.assertTrue(any("ATT-9994" in m and "app/src/**" in m for m in v2_msgs), v2_msgs)

            # Violation via Signal C (commit subject ATT-9993) without chore(ceremony2)
            src_main = os.path.join(tmpdir, "app", "src", "main", "java", "Prod.kt")
            os.makedirs(os.path.dirname(src_main), exist_ok=True)
            with open(src_main, "w", encoding="utf-8") as f:
                f.write("class Prod\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(["git", "commit", "-m", "ATT-9993: quick product patch"], cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL)
            v3_ok, v3_msgs = verify_retro_write_allowlist(commit_ref="HEAD", repo_root=tmpdir)
            self.assertFalse(v3_ok, f"Expected ATT-9993 app/src/main edit to fail: {v3_msgs}")
            self.assertTrue(any("ATT-9993" in m and "app/src/**" in m for m in v3_msgs), v3_msgs)

    def test_scenario_79c_att_10117_exclude_non_retro_baseline_req_revert_from_ceremony_keys(self):
        """ATT-10117: Exclude chore(baseline) REQ/TST revert & versionCode bump commits while keeping genuine ceremony commits protected."""
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(
                os.environ,
                GIT_AUTHOR_NAME="Test Agent",
                GIT_AUTHOR_EMAIL="test@atrainingtracker.local",
                GIT_COMMITTER_NAME="Test Agent",
                GIT_COMMITTER_EMAIL="test@atrainingtracker.local",
                GIT_AUTHOR_DATE="2026-12-09T21:40:00+01:00",
                GIT_COMMITTER_DATE="2026-12-09T21:40:00+01:00",
            )
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(req_dir, exist_ok=True)
            req_file = os.path.join(req_dir, "req_sample.md")

            # Non-retro chore(baseline) REQ-revert commits (must NOT classify ATT-10029 / ATT-10351 / ATT-10400 as ceremony tickets)
            with open(req_file, "w", encoding="utf-8") as f:
                f.write("reverted REQ-REV-026\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "chore(baseline): ATT-10029 revert REQ-REV-026 and TST-REV-026 for ATT-9866 follow-up bug"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )

            with open(req_file, "w", encoding="utf-8") as f:
                f.write("reverted REQ-PER-038\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "chore(baseline): revert REQ-PER-038/TST-PER-046 to [Implemented] on PO follow-up bug ATT-10351"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )

            with open(os.path.join(tmpdir, "version.txt"), "w", encoding="utf-8") as f:
                f.write("275\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "chore(baseline): bump versionCode to 275 for beta/2026-KW50 (ATT-10400)"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )

            with open(req_file, "w", encoding="utf-8") as f:
                f.write("reverted via revert-verified-reqs\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "chore(baseline): ATT-10405 revert-verified-reqs for PO rejection"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )

            # Genuine ceremony commits (MUST remain classified as ceremony tickets via commit subject)
            rel_dir = os.path.join(tmpdir, "docs", "releases", "sprint_2026-12-09_03_Nacht")
            os.makedirs(rel_dir, exist_ok=True)
            with open(os.path.join(rel_dir, "manifest.md"), "w", encoding="utf-8") as f:
                f.write("# Manifest\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "chore(baseline): ATT-10392 record manifest for sprint/2026-12-09_03_Nacht"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )

            rel_dir2 = os.path.join(tmpdir, "docs", "releases", "sprint_2026-12-07_02_Spaet")
            os.makedirs(rel_dir2, exist_ok=True)
            with open(os.path.join(rel_dir2, "manifest.md"), "w", encoding="utf-8") as f:
                f.write("# Manifest 2\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "chore(baseline): record manifest for sprint/2026-12-07_02_Spät (ATT-10290)"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )

            metrics_dir = os.path.join(tmpdir, "docs", "engineering", "metrics")
            os.makedirs(metrics_dir, exist_ok=True)
            with open(os.path.join(metrics_dir, "process_metrics.jsonl"), "w", encoding="utf-8") as f:
                f.write("{}\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "chore(ceremony2): ATT-10346 record Schicht retro, metrics and risk register"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )

            ceremony_keys = vrg._collect_retro_ceremony_ticket_keys(repo_root=tmpdir)
            for non_ceremony_key in ("ATT-10029", "ATT-9866", "ATT-10351", "ATT-10400", "ATT-10405"):
                self.assertNotIn(non_ceremony_key, ceremony_keys, f"{non_ceremony_key} must not be classified as ceremony key")
            for ceremony_key in ("ATT-10392", "ATT-10290", "ATT-10346"):
                self.assertIn(ceremony_key, ceremony_keys, f"{ceremony_key} must remain classified as ceremony key")

            # Product app/src/** commits under ATT-10029 and ATT-10351 must PASS
            src_dir = os.path.join(tmpdir, "app", "src", "main", "java")
            os.makedirs(src_dir, exist_ok=True)
            with open(os.path.join(src_dir, "BugFix1.kt"), "w", encoding="utf-8") as f:
                f.write("class BugFix1\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "ATT-10029: Fix scrolling bug"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )
            ok_10029, msgs_10029 = verify_retro_write_allowlist(commit_ref="HEAD", repo_root=tmpdir)
            self.assertTrue(ok_10029, f"ATT-10029 product commit must pass: {msgs_10029}")

            with open(os.path.join(src_dir, "BugFix2.kt"), "w", encoding="utf-8") as f:
                f.write("class BugFix2\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "ATT-10351: Evaluate HrvDurabilityCard on raw telemetry"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )
            ok_10351, msgs_10351 = verify_retro_write_allowlist(commit_ref="HEAD", repo_root=tmpdir)
            self.assertTrue(ok_10351, f"ATT-10351 product commit must pass: {msgs_10351}")

            # Genuine ceremony key ATT-10392 modifying app/src/** without chore(ceremony2) must still FAIL
            with open(os.path.join(src_dir, "SneakyCeremony.kt"), "w", encoding="utf-8") as f:
                f.write("class SneakyCeremony\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "ATT-10392: sneak product change"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )
            bad_ceremony_ok, bad_ceremony_msgs = verify_retro_write_allowlist(commit_ref="HEAD", repo_root=tmpdir)
            self.assertFalse(bad_ceremony_ok, f"Genuine ceremony key ATT-10392 editing app/src/** must fail: {bad_ceremony_msgs}")
            self.assertTrue(any("ATT-10392" in m and "app/src/**" in m for m in bad_ceremony_msgs), bad_ceremony_msgs)

    def test_scenario_79d_att_10521_exclude_ceremony_tier_classification_product_keys(self):
        """ATT-10521: Do not misclassify product ticket keys in chore(ceremony1/2) tier_changes.jsonl or risk_register.md notes as ceremony keys."""
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(
                os.environ,
                GIT_AUTHOR_NAME="Test Agent",
                GIT_AUTHOR_EMAIL="test@atrainingtracker.local",
                GIT_COMMITTER_NAME="Test Agent",
                GIT_COMMITTER_EMAIL="test@atrainingtracker.local",
                GIT_AUTHOR_DATE="2026-12-13T10:00:00+01:00",
                GIT_COMMITTER_DATE="2026-12-13T10:00:00+01:00",
            )
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            metrics_dir = os.path.join(tmpdir, "docs", "engineering", "metrics")
            os.makedirs(metrics_dir, exist_ok=True)
            tier_log = os.path.join(metrics_dir, "tier_changes.jsonl")

            ceremony_subjects = [
                "chore(ceremony1): record ATT-8977..ATT-10447 tier classifications in tier_changes.jsonl (ATT-10494)",
                "chore(ceremony1): record ATT-10496..ATT-10498 tier classifications in tier_changes.jsonl (ATT-10494)",
                "chore(ceremony1): record ATT-10487 tier classification in tier_changes.jsonl (ATT-10494)",
                "chore(ceremony1): record queued ticket ATT-10473 tier-b classification in tier_changes.jsonl (ATT-10466)",
                "chore(ceremony2): log risk tier classifications for ATT-10477..ATT-10486 (ATT-10476)",
                "chore(ceremony1): record risk_register.md note for ATT-10499 without trailing key",
                "chore(ceremony1): ATT-10523 record ATT-10501 escalation note in tier_changes.jsonl",
            ]
            for idx, subj in enumerate(ceremony_subjects):
                with open(tier_log, "a", encoding="utf-8") as f:
                    f.write(json.dumps({"seq": idx, "subject": subj}) + "\n")
                subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
                subprocess.check_call(["git", "commit", "-m", subj], cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL)

            ceremony_keys = vrg._collect_retro_ceremony_ticket_keys(repo_root=tmpdir)
            for prod_key in (
                "ATT-8977",
                "ATT-10447",
                "ATT-10496",
                "ATT-10498",
                "ATT-10487",
                "ATT-10473",
                "ATT-10477",
                "ATT-10486",
                "ATT-10499",
                "ATT-10501",
            ):
                self.assertNotIn(prod_key, ceremony_keys, f"{prod_key} must not be classified as ceremony key")
            for ceremony_key in ("ATT-10494", "ATT-10466", "ATT-10476", "ATT-10523"):
                self.assertIn(ceremony_key, ceremony_keys, f"{ceremony_key} must remain classified as ceremony key")

            # Subsequent product commits under ATT-8977 and ATT-10447 modifying app/src/** must PASS
            src_dir = os.path.join(tmpdir, "app", "src", "main", "java")
            os.makedirs(src_dir, exist_ok=True)
            for prod_key, fname in (("ATT-8977", "FeatureA.kt"), ("ATT-10447", "FeatureB.kt")):
                with open(os.path.join(src_dir, fname), "w", encoding="utf-8") as f:
                    f.write(f"class {fname[:-3]}\n")
                subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
                subprocess.check_call(
                    ["git", "commit", "-m", f"{prod_key}: implement product ticket"],
                    cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
                )
                ok, msgs = verify_retro_write_allowlist(commit_ref="HEAD", repo_root=tmpdir)
                self.assertTrue(ok, f"{prod_key} product commit must pass: {msgs}")

            # Genuine ceremony key ATT-10494 modifying app/src/** without chore(ceremony2) must still FAIL
            with open(os.path.join(src_dir, "UnauthorizedCeremonyEdit.kt"), "w", encoding="utf-8") as f:
                f.write("class UnauthorizedCeremonyEdit\n")
            subprocess.check_call(["git", "add", "--all"], cwd=tmpdir)
            subprocess.check_call(
                ["git", "commit", "-m", "ATT-10494: unauthorized product edit under ceremony key"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )
            bad_ok, bad_msgs = verify_retro_write_allowlist(commit_ref="HEAD", repo_root=tmpdir)
            self.assertFalse(bad_ok, f"Genuine ceremony key ATT-10494 editing app/src/** must fail: {bad_msgs}")
            self.assertTrue(any("ATT-10494" in m and "app/src/**" in m for m in bad_msgs), bad_msgs)

    def test_scenario_80_tst_pro_120_1_work_product_header_validation(self):
        """TST-PRO-120.1: verify_work_product_headers validates DOC-* header fields and rejects unapproved Approved claims."""
        with tempfile.TemporaryDirectory() as tmpdir:
            mgt_dir = os.path.join(tmpdir, "docs", "management")
            os.makedirs(mgt_dir, exist_ok=True)
            cm_path = os.path.join(mgt_dir, "cm_plan.md")

            valid_doc = (
                "# Configuration Management Plan\n\n"
                "**Document ID**: `DOC-MGT-CM`  \n"
                "**Version**: 1.0.0  \n"
                "**Status**: Reviewed  \n"
                "**Approver**: Pending PO Sign-Off  \n\n"
                "## 1. Purpose\nBody content.\n\n"
                "## Change History\n\n"
                "| Version | Date | Author | Ticket | Summary of Changes |\n"
                "| :--- | :--- | :--- | :--- | :--- |\n"
                "| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Initial baseline. |\n"
            )
            with open(cm_path, "w", encoding="utf-8") as f:
                f.write(valid_doc)

            ok, msgs = verify_work_product_headers(repo_root=tmpdir, check_diff=False)
            self.assertTrue(ok, f"Valid Reviewed doc should pass: {msgs}")

            # Missing header fields fails
            with open(cm_path, "w", encoding="utf-8") as f:
                f.write("# CM Plan\n\nNo metadata header.\n")
            ok_miss, msgs_miss = verify_work_product_headers(repo_root=tmpdir, check_diff=False)
            self.assertFalse(ok_miss)
            self.assertTrue(any("missing required work-product header metadata" in m for m in msgs_miss), msgs_miss)

            # Status: Approved with non-human / Pending Approver fails
            self_approved = valid_doc.replace("**Status**: Reviewed", "**Status**: Approved")
            with open(cm_path, "w", encoding="utf-8") as f:
                f.write(self_approved)
            ok_app, msgs_app = verify_work_product_headers(repo_root=tmpdir, check_diff=False)
            self.assertFalse(ok_app)
            self.assertTrue(any("non-human/pending Approver" in m for m in msgs_app), msgs_app)

    def test_scenario_81_tst_pro_120_2_human_only_approval_and_version_bump(self):
        """TST-PRO-120.2: verify_work_product_headers enforces version bump and human-only Approved on git diff (Rule 5)."""
        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(os.environ)
            git_env.update({
                "GIT_AUTHOR_NAME": "Test Runner",
                "GIT_AUTHOR_EMAIL": "runner@example.com",
                "GIT_COMMITTER_NAME": "Test Runner",
                "GIT_COMMITTER_EMAIL": "runner@example.com",
            })
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            mgt_dir = os.path.join(tmpdir, "docs", "management")
            os.makedirs(mgt_dir, exist_ok=True)
            cm_path = os.path.join(mgt_dir, "cm_plan.md")

            def write_doc(version, status, approver, body="Initial body."):
                content = (
                    "# CM Plan\n\n"
                    "**Document ID**: `DOC-MGT-CM`  \n"
                    f"**Version**: {version}  \n"
                    f"**Status**: {status}  \n"
                    f"**Approver**: {approver}  \n\n"
                    f"## 1. Scope\n{body}\n\n"
                    "## Change History\n\n"
                    "| Version | Date | Author | Ticket | Summary of Changes |\n"
                    "| :--- | :--- | :--- | :--- | :--- |\n"
                    f"| `{version}` | 2026-11-17 | Test | `ATT-8164` | Update. |\n"
                )
                with open(cm_path, "w", encoding="utf-8") as f:
                    f.write(content)

            write_doc("1.0.0", "Approved", "Rainer Blind", "Baseline v1.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "chore: initial baseline\n\nHuman-Approved: Rainer Blind"],
                cwd=tmpdir,
                env=git_env,
                check=True,
                stdout=subprocess.DEVNULL,
            )
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9999"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            # (a) Body changed without version bump -> FAIL
            write_doc("1.0.0", "Reviewed", "Pending PO Sign-Off", "Modified body without bump.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "docs: edit without bump"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_nobump, msgs_nobump = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_nobump)
            self.assertTrue(any("without monotonic Version bump" in m for m in msgs_nobump), msgs_nobump)

            # (b) Version bumped, but kept Status: Approved without Human-Approved trailer -> FAIL
            write_doc("1.1.0", "Approved", "Rainer Blind", "Modified body retaining Approved without human trailer.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "docs: agent bump keeping Approved"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_agent_app, msgs_agent_app = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_agent_app)
            self.assertTrue(any("without human sign-off" in m for m in msgs_agent_app), msgs_agent_app)

            # (c) Agent resets Approved -> Reviewed with version bump -> PASS
            write_doc("1.2.0", "Reviewed", "Pending PO Sign-Off", "Modified body cleanly reset to Reviewed.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "docs: bump and reset to Reviewed"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_reset, msgs_reset = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertTrue(ok_reset, f"Resetting Approved -> Reviewed with version bump should pass: {msgs_reset}")

            # (d) Human grants Approved with Human-Approved trailer + human Approver -> PASS
            write_doc("1.3.0", "Approved", "Rainer Blind", "Modified body cleanly reset to Reviewed.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "docs: PO approval\n\nHuman-Approved: Rainer Blind"],
                cwd=tmpdir,
                env=git_env,
                check=True,
                stdout=subprocess.DEVNULL,
            )
            ok_human, msgs_human = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertTrue(ok_human, f"Human-Approved commit should pass: {msgs_human}")

            # (e) Unapproved commit exempt if pre-cutoff
            subprocess.run(["git", "checkout", "-b", "feature/pre-cutoff", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            write_doc("1.0.0", "Approved", "Rainer Blind", "Pre-cutoff historical edit.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            old_env = dict(git_env)
            old_env["GIT_COMMITTER_DATE"] = "2026-01-01T00:00:00Z"
            old_env["GIT_AUTHOR_DATE"] = "2026-01-01T00:00:00Z"
            subprocess.run(["git", "commit", "-m", "docs: historical edit"], cwd=tmpdir, env=old_env, check=True, stdout=subprocess.DEVNULL)
            ok_pre, msgs_pre = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=1790000000)
            self.assertTrue(ok_pre, f"Pre-cutoff historical commit should be exempted: {msgs_pre}")

    def test_scenario_82_auto_verify_living_docs_and_rollover_sprint_base_ref(self):
        """TST-PRO-120.2: auto_verify_living_docs_on_stage5 bumps governed shard/index versions and _resolve_git_base_ref picks newest sprint ancestor."""
        from tools.jira_util import auto_verify_living_docs_on_stage5
        from tools.verify_requirement_governance import _resolve_git_base_ref

        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(os.environ)
            git_env.update({
                "GIT_AUTHOR_NAME": "Test Runner",
                "GIT_AUTHOR_EMAIL": "runner@example.com",
                "GIT_COMMITTER_NAME": "Test Runner",
                "GIT_COMMITTER_EMAIL": "runner@example.com",
            })
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            os.makedirs(os.path.join(tmpdir, "docs", "requirements"), exist_ok=True)
            os.makedirs(os.path.join(tmpdir, "docs", "tests"), exist_ok=True)
            os.makedirs(os.path.join(tmpdir, "app", "src", "test", "java"), exist_ok=True)
            os.makedirs(os.path.join(tmpdir, "app", "build", "test-results", "testDebugUnitTest"), exist_ok=True)

            req_shard = (
                "# Living Requirements: Process\n\n"
                "**Document ID**: `DOC-REQ-PRO`  \n"
                "**Version**: 1.0.0  \n"
                "**Status**: Reviewed  \n"
                "**Approver**: Pending PO Sign-Off  \n"
                "**Total Requirements**: 1\n\n"
                "### REQ-DOM-999: Sample (ATT-9999) [Implemented]\n"
                "- **Tests**: `TST-DOM-999`\n\n"
                "## Change History\n\n"
                "| Version | Date | Author | Ticket | Summary of Changes |\n"
                "| :--- | :--- | :--- | :--- | :--- |\n"
                "| `1.0.0` | 2026-11-17 | Test | `ATT-8164` | Init. |\n"
            )
            tst_shard = (
                "# Living Test Specification: Process\n\n"
                "**Document ID**: `DOC-TST-PRO`  \n"
                "**Version**: 1.0.0  \n"
                "**Status**: Reviewed  \n"
                "**Approver**: Pending PO Sign-Off  \n"
                "**Total Tests**: 1\n\n"
                "### TST-DOM-999: Sample (ATT-9999) [Implemented]\n"
                "- **Requirement(s)**: `REQ-DOM-999`\n\n"
                "## Change History\n\n"
                "| Version | Date | Author | Ticket | Summary of Changes |\n"
                "| :--- | :--- | :--- | :--- | :--- |\n"
                "| `1.0.0` | 2026-11-17 | Test | `ATT-8164` | Init. |\n"
            )
            req_master = (
                "# Living Requirements Index\n\n"
                "**Document ID**: `DOC-REQ-INDEX`  \n"
                "**Version**: 1.0.0  \n"
                "**Status**: Reviewed  \n"
                "**Approver**: Pending PO Sign-Off  \n\n"
                "This master index links to the 1 domain-sharded requirement files under `docs/requirements/`.\n\n"
                "| Domain Shard | Prefixes | Total | Verified | Implemented | Planned / Open |\n"
                "| :--- | :--- | :---: | :---: | :---: | :---: |\n"
                "| [Process](requirements/req_process_stability.md) | `PRO` | 1 | 0 | 1 | 0 |\n\n"
                "**Total Living Requirements**: 1 across 1 domain shards.\n\n"
                "## Change History\n\n"
                "| Version | Date | Author | Ticket | Summary of Changes |\n"
                "| :--- | :--- | :--- | :--- | :--- |\n"
                "| `1.0.0` | 2026-11-17 | Test | `ATT-8164` | Init. |\n"
            )
            tst_master = (
                "# Living Tests Index\n\n"
                "**Document ID**: `DOC-TST-INDEX`  \n"
                "**Version**: 1.0.0  \n"
                "**Status**: Reviewed  \n"
                "**Approver**: Pending PO Sign-Off  \n\n"
                "This master index links to the 1 domain-sharded test specification files under `docs/tests/`.\n\n"
                "| Domain Shard | Prefixes | Total | Verified | Implemented | Planned / Open |\n"
                "| :--- | :--- | :---: | :---: | :---: | :---: |\n"
                "| [Process](tests/tst_process_stability.md) | `PRO` | 1 | 0 | 1 | 0 |\n\n"
                "**Total Living Tests**: 1 across 1 domain shards.\n\n"
                "## Change History\n\n"
                "| Version | Date | Author | Ticket | Summary of Changes |\n"
                "| :--- | :--- | :--- | :--- | :--- |\n"
                "| `1.0.0` | 2026-11-17 | Test | `ATT-8164` | Init. |\n"
            )
            with open(os.path.join(tmpdir, "docs", "requirements", "req_process_stability.md"), "w", encoding="utf-8") as f:
                f.write(req_shard)
            with open(os.path.join(tmpdir, "docs", "tests", "tst_process_stability.md"), "w", encoding="utf-8") as f:
                f.write(tst_shard)
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write(req_master)
            with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as f:
                f.write(tst_master)
            with open(os.path.join(tmpdir, "app", "src", "test", "java", "SampleContractTest.kt"), "w", encoding="utf-8") as f:
                f.write("// Traces to: TST-DOM-999\nclass SampleContractTest { fun testSample_TST_DOM_999() {} }\n")
            with open(os.path.join(tmpdir, "app", "build", "test-results", "testDebugUnitTest", "TEST-SampleContractTest.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="SampleContractTest" tests="1" failures="0" errors="0" skipped="0"><testcase name="testSample_TST_DOM_999" classname="SampleContractTest"/></testsuite>\n')

            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            old_env = dict(git_env)
            old_env["GIT_COMMITTER_DATE"] = "2026-11-17T10:00:00Z"
            old_env["GIT_AUTHOR_DATE"] = "2026-11-17T10:00:00Z"
            subprocess.run(["git", "commit", "-m", "chore: baseline"], cwd=tmpdir, env=old_env, check=True, stdout=subprocess.DEVNULL)

            # Create older sprint branch (alphabetically smaller and larger tests) and newer sprint branch
            subprocess.run(["git", "checkout", "-b", "sprint/2026-11-16_03_Nacht"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "--allow-empty", "-m", "chore: old sprint"], cwd=tmpdir, env=old_env, check=True, stdout=subprocess.DEVNULL)
            old_sprint_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir).decode().strip()

            subprocess.run(["git", "checkout", "-b", "sprint/2026-11-17_02_Spät"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            new_env = dict(git_env)
            new_env["GIT_COMMITTER_DATE"] = "2026-11-17T15:00:00Z"
            new_env["GIT_AUTHOR_DATE"] = "2026-11-17T15:00:00Z"
            subprocess.run(["git", "commit", "--allow-empty", "-m", "chore: newest sprint"], cwd=tmpdir, env=new_env, check=True, stdout=subprocess.DEVNULL)
            newest_sprint_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir).decode().strip()

            subprocess.run(["git", "checkout", "-b", "feature/ATT-9999"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            resolved = _resolve_git_base_ref("develop", cwd=tmpdir)
            self.assertEqual(resolved, newest_sprint_sha)
            self.assertNotEqual(resolved, old_sprint_sha)

            updated = auto_verify_living_docs_on_stage5("ATT-9999", repo_root=tmpdir)
            self.assertGreaterEqual(updated, 2)

            ok_hdr, hdr_msgs = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertTrue(ok_hdr, f"auto_verify_living_docs_on_stage5 must bump shard/index versions cleanly: {hdr_msgs}")
            for rel_check in (
                "docs/requirements/req_process_stability.md",
                "docs/tests/tst_process_stability.md",
                "docs/requirements.md",
                "docs/tests.md",
            ):
                with open(os.path.join(tmpdir, rel_check), "r", encoding="utf-8") as f:
                    hdr = parse_work_product_header(f.read())
                self.assertEqual(hdr["version"], "1.0.1", f"Expected patched version 1.0.1 on {rel_check}, got {hdr}")

    def test_scenario_83_tst_pro_120_ignores_untracked_and_gitignored_drafts(self):
        """TST-PRO-120.2: discover_governed_work_products and verify_work_product_headers ignore untracked/gitignored drafts in Git repos."""
        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(os.environ)
            git_env.update({
                "GIT_AUTHOR_NAME": "Test Runner",
                "GIT_AUTHOR_EMAIL": "runner@example.com",
                "GIT_COMMITTER_NAME": "Test Runner",
                "GIT_COMMITTER_EMAIL": "runner@example.com",
            })
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            mgt_dir = os.path.join(tmpdir, "docs", "management")
            os.makedirs(mgt_dir, exist_ok=True)

            with open(os.path.join(tmpdir, ".gitignore"), "w", encoding="utf-8") as f:
                f.write("docs/management/schichtbetrieb.md\n")

            valid_cm = (
                "# CM Plan\n\n"
                "**Document ID**: `DOC-MGT-CM`  \n"
                "**Version**: 1.0.0  \n"
                "**Status**: Reviewed  \n"
                "**Approver**: Pending PO Sign-Off  \n\n"
                "## 1. Scope\nBody.\n\n"
                "## Change History\n\n"
                "| Version | Date | Author | Ticket | Summary of Changes |\n"
                "| :--- | :--- | :--- | :--- | :--- |\n"
                "| `1.0.0` | 2026-11-17 | Test | `ATT-8164` | Baseline. |\n"
            )
            with open(os.path.join(mgt_dir, "cm_plan.md"), "w", encoding="utf-8") as f:
                f.write(valid_cm)
            subprocess.run(["git", "add", ".gitignore", "docs/management/cm_plan.md"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore: baseline"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            # Create gitignored draft and untracked draft without headers
            with open(os.path.join(mgt_dir, "schichtbetrieb.md"), "w", encoding="utf-8") as f:
                f.write("# PO Draft\n\nUnformatted personal draft.\n")
            with open(os.path.join(mgt_dir, "local_notes.md"), "w", encoding="utf-8") as f:
                f.write("# Untracked Notes\n\nNot tracked in Git.\n")

            discovered = discover_governed_work_products(repo_root=tmpdir)
            self.assertEqual(discovered, ["docs/management/cm_plan.md"])
            ok, msgs = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertTrue(ok, f"Untracked/gitignored drafts must not fail header verification: {msgs}")


class TestConflictMarkersAndCommitHygiene(unittest.TestCase):
    """TST-PRO-121.3: Offline conflict-marker, commit-key hygiene, and .githooks enforcement."""

    def test_tst_pro_121_3_conflict_markers_detected_and_clean_repo_passes(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(os.environ, GIT_AUTHOR_NAME="T", GIT_AUTHOR_EMAIL="t@e.com", GIT_COMMITTER_NAME="T", GIT_COMMITTER_EMAIL="t@e.com")
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            clean_fp = os.path.join(tmpdir, "clean.md")
            with open(clean_fp, "w", encoding="utf-8") as f:
                f.write("# Clean\nNormal content.\n")
            subprocess.run(["git", "add", "clean.md"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "docs(ATT-8165): clean file"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            ok, msgs = verify_conflict_markers(repo_root=tmpdir)
            self.assertTrue(ok, f"Clean repo must pass: {msgs}")

            # Introduce conflict markers via programmatic concatenation (no literal conflict marker lines in test source)
            bad_fp = os.path.join(tmpdir, "broken.txt")
            marker_blob = ("<" * 7) + " HEAD\nfoo\n" + ("=" * 7) + "\nbar\n" + (">" * 7) + " feature\n"
            with open(bad_fp, "w", encoding="utf-8") as f:
                f.write(marker_blob)
            subprocess.run(["git", "add", "broken.txt"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            ok_bad, errs_bad = verify_conflict_markers(repo_root=tmpdir)
            self.assertFalse(ok_bad)
            self.assertTrue(any("broken.txt" in e for e in errs_bad))

    def test_tst_pro_121_3_commit_hygiene_enforces_att_key_post_cutoff_and_exempts_historical(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(os.environ, GIT_AUTHOR_NAME="T", GIT_AUTHOR_EMAIL="t@e.com", GIT_COMMITTER_NAME="T", GIT_COMMITTER_EMAIL="t@e.com")
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            # 1. Pre-cutoff historical commit without ATT key -> exempted cleanly
            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as f:
                f.write("v1\n")
            subprocess.run(["git", "add", "a.txt"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            old_env = dict(git_env, GIT_AUTHOR_DATE="1794685976 +0000", GIT_COMMITTER_DATE="1794685976 +0000")
            subprocess.run(["git", "commit", "-m", "fix(tier2): historical fix"], cwd=tmpdir, env=old_env, check=True, stdout=subprocess.DEVNULL)

            ok_hist, msgs_hist = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertTrue(ok_hist, f"Pre-cutoff commit should be exempted: {msgs_hist}")

            # 2. Post-cutoff commit without ATT key -> fails
            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as f:
                f.write("v2\n")
            subprocess.run(["git", "add", "a.txt"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            new_env = dict(git_env, GIT_AUTHOR_DATE="1796000000 +0000", GIT_COMMITTER_DATE="1796000000 +0000")
            subprocess.run(["git", "commit", "-m", "hotfix(settings): missing ticket key"], cwd=tmpdir, env=new_env, check=True, stdout=subprocess.DEVNULL)

            ok_bad, errs_bad = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertFalse(ok_bad)
            self.assertTrue(any("ATT-" in e for e in errs_bad))

            # 3. Reset back and commit WITH ATT-8165 -> passes
            subprocess.run(["git", "reset", "--hard", "HEAD~1"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as f:
                f.write("v3\n")
            subprocess.run(["git", "add", "a.txt"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "fix(ATT-8165): tracked fix"], cwd=tmpdir, env=new_env, check=True, stdout=subprocess.DEVNULL)

            ok_good, msgs_good = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertTrue(ok_good, f"Post-cutoff commit with ATT-8165 should pass: {msgs_good}")

    def test_tst_pro_121_3_githooks_scripts_enforce_att_key_and_conflict_markers(self):
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        commit_msg_hook = os.path.join(repo_root, ".githooks", "commit-msg")
        pre_commit_hook = os.path.join(repo_root, ".githooks", "pre-commit")
        self.assertTrue(os.path.isfile(commit_msg_hook))
        self.assertTrue(os.path.isfile(pre_commit_hook))

        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(os.environ, GIT_AUTHOR_NAME="T", GIT_AUTHOR_EMAIL="t@e.com", GIT_COMMITTER_NAME="T", GIT_COMMITTER_EMAIL="t@e.com")
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            msg_bad = os.path.join(tmpdir, "MSG_BAD")
            with open(msg_bad, "w", encoding="utf-8") as f:
                f.write("hotfix: missing key\n")
            res_bad = subprocess.run([commit_msg_hook, msg_bad], cwd=tmpdir, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
            self.assertNotEqual(res_bad.returncode, 0)

            msg_good = os.path.join(tmpdir, "MSG_GOOD")
            with open(msg_good, "w", encoding="utf-8") as f:
                f.write("fix(ATT-8165): tracked fix\n")
            res_good = subprocess.run([commit_msg_hook, msg_good], cwd=tmpdir, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
            self.assertEqual(res_good.returncode, 0)

            # pre-commit rejects staged conflict markers and accepts clean files
            staged_bad = os.path.join(tmpdir, "staged.txt")
            with open(staged_bad, "w", encoding="utf-8") as f:
                f.write(("<" * 7) + " HEAD\nconflict\n" + ("=" * 7) + "\nother\n" + (">" * 7) + " b\n")
            subprocess.run(["git", "add", "staged.txt"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            res_pre_bad = subprocess.run([pre_commit_hook], cwd=tmpdir, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
            self.assertNotEqual(res_pre_bad.returncode, 0)

            with open(staged_bad, "w", encoding="utf-8") as f:
                f.write("clean resolved content\n")
            subprocess.run(["git", "add", "staged.txt"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            res_pre_good = subprocess.run([pre_commit_hook], cwd=tmpdir, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
            self.assertEqual(res_pre_good.returncode, 0)

    def test_tst_pro_121_3_combined_check_flags_execute_all_checks_without_short_circuit(self):
        """TST-PRO-121.3: Combined --check-* CLI flags run all requested checks and exit 0 iff all pass."""
        def _run_cli(args):
            out_buf = io.StringIO()
            err_buf = io.StringIO()
            with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
                with self.assertRaises(SystemExit) as cm:
                    governance_cli_main(args)
            return cm.exception.code, out_buf.getvalue(), err_buf.getvalue()

        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(
                os.environ,
                GIT_AUTHOR_NAME="T",
                GIT_AUTHOR_EMAIL="t@e.com",
                GIT_COMMITTER_NAME="T",
                GIT_COMMITTER_EMAIL="t@e.com",
            )
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            # Valid governed doc header + clean commit with ATT-8165 + clean file
            mgt_dir = os.path.join(tmpdir, "docs", "management")
            os.makedirs(mgt_dir, exist_ok=True)
            with open(os.path.join(mgt_dir, "cm_plan.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Configuration Management Plan\n\n"
                    "**Document ID**: `DOC-MGT-001`\n"
                    "**Version**: `1.0.0`\n"
                    "**Status**: `Draft`\n"
                    "**Owner**: Rainer Blind\n"
                    "**Approver**: Pending Human Review\n\n"
                    "## Change History\n"
                    "| Version | Date | Author | Ticket | Summary |\n"
                    "| :--- | :--- | :--- | :--- | :--- |\n"
                    "| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8165`) | `ATT-8165` | Initial |\n"
                )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            post_env = dict(git_env, GIT_AUTHOR_DATE="1796000000 +0000", GIT_COMMITTER_DATE="1796000000 +0000")
            subprocess.run(["git", "commit", "-m", "docs(ATT-8165): baseline"], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)

            # 1. All 3 combined checks pass -> exit 0 and all 3 PASS lines printed
            code, out, err = _run_cli([
                "--repo-root", tmpdir,
                "--base-ref", "develop",
                "--check-doc-headers",
                "--check-commit-hygiene",
                "--check-conflict-markers",
            ])
            self.assertEqual(code, 0, f"Expected exit 0, got stderr={err}")
            self.assertIn("Work-product headers", out)
            self.assertIn("Commit hygiene verified", out)
            self.assertIn("Zero Git conflict markers detected", out)

            # 2. First two pass, later --check-conflict-markers fails -> must NOT skip 3rd check
            broken_fp = os.path.join(tmpdir, "broken.txt")
            with open(broken_fp, "w", encoding="utf-8") as f:
                f.write(("<" * 7) + " HEAD\nleft\n" + ("=" * 7) + "\nright\n" + (">" * 7) + " branch\n")
            subprocess.run(["git", "add", "broken.txt"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "fix(ATT-8165): add file"], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)

            code_fail3, out_fail3, err_fail3 = _run_cli([
                "--repo-root", tmpdir,
                "--base-ref", "develop",
                "--check-doc-headers",
                "--check-commit-hygiene",
                "--check-conflict-markers",
            ])
            self.assertEqual(code_fail3, 1)
            self.assertIn("Work-product headers", out_fail3)
            self.assertIn("Commit hygiene verified", out_fail3)
            self.assertIn("Unresolved Git conflict marker", err_fail3)

            # 3. Both middle (--check-commit-hygiene) AND last (--check-conflict-markers) fail -> both errors reported
            subprocess.run(["git", "commit", "--amend", "-m", "missing ticket key"], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)
            code_both, out_both, err_both = _run_cli([
                "--repo-root", tmpdir,
                "--base-ref", "develop",
                "--check-doc-headers",
                "--check-commit-hygiene",
                "--check-conflict-markers",
            ])
            self.assertEqual(code_both, 1)
            self.assertIn("Work-product headers", out_both)
            self.assertIn("lacks a mandatory Jira ticket key", err_both)
            self.assertIn("Unresolved Git conflict marker", err_both)

            # 4. Combined --check-doc-headers --check-qa-audits --check-impact also aggregates later failures
            analysis_dir = os.path.join(tmpdir, "docs", "engineering", "analysis")
            os.makedirs(analysis_dir, exist_ok=True)
            with open(os.path.join(analysis_dir, "ATT-8165_analysis.md"), "w", encoding="utf-8") as f:
                f.write("# Incomplete analysis\n")
            code_other, out_other, err_other = _run_cli([
                "--repo-root", tmpdir,
                "--base-ref", "develop",
                "--check-doc-headers",
                "--check-qa-audits",
                "--check-impact",
            ])
            self.assertEqual(code_other, 1)
            self.assertIn("Work-product headers", out_other)
            self.assertIn("failed validation", err_other)


class TestSensorTypeJavadocVerification(unittest.TestCase):
    """TST-PRO-126.3: Offline unit tests for verify_sensor_type_javadocs() (REQ-PRO-126.2, REQ-PRO-126.4)."""

    def _write_fixture(self, tmpdir, java_source, sensor_units_md=None):
        java_fp = os.path.join(
            tmpdir,
            "app", "src", "main", "java", "com", "atrainingtracker", "banalservice", "sensor", "SensorType.java",
        )
        os.makedirs(os.path.dirname(java_fp), exist_ok=True)
        with open(java_fp, "w", encoding="utf-8") as f:
            f.write(java_source)
        if sensor_units_md is not None:
            doc_fp = os.path.join(tmpdir, "docs", "architecture", "sensor_units.md")
            os.makedirs(os.path.dirname(doc_fp), exist_ok=True)
            with open(doc_fp, "w", encoding="utf-8") as f:
                f.write(sensor_units_md)

    def test_valid_constants_and_doc_parity_pass(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            self._write_fixture(
                tmpdir,
                """package com.atrainingtracker.banalservice.sensor;
public enum SensorType {
    /**
     * Horizontal speed.
     * Internal unit: {@code m/s} ({@code DOUBLE}).
     */
    SPEED_mps(SensorCategory.SPEED_PACE_AND_DISTANCE, 1, 2, 3, SensorValueType.DOUBLE, null, true, "m/s"),
    // SPEED_mps_gps(1, 2, 3, SensorValueType.DOUBLE, null),
    /**
     * Instantaneous heart rate.
     * Internal unit: {@code bpm} ({@code INTEGER}).
     */
    HR(SensorCategory.HEART_RATE_AND_ENERGY, 1, 2, 3, SensorValueType.INTEGER, null, true, "bpm");
}
""",
                """| SensorType | Category | SubCategory | Internal Unit | ValueType | Range & Sentinels | UI Formatter & Display Unit | Export Units |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `SPEED_mps` | `SPEED_PACE_AND_DISTANCE` | `null` | `m/s` | `DOUBLE` | `>= 0` | `SpeedFormatter` | `m/s` |
| `HR` | `HEART_RATE_AND_ENERGY` | `null` | `bpm` | `INTEGER` | `[1, 299]` | `IntegerFormatter` | `bpm` |
""",
            )
            ok, diag = verify_sensor_type_javadocs(repo_root=tmpdir, require_file=True)
            self.assertTrue(ok, f"Expected pass, got: {diag}")
            self.assertIn("2 SensorType constant(s)", "\n".join(diag))

    def test_missing_javadoc_fails(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            self._write_fixture(
                tmpdir,
                """public enum SensorType {
    // Only a line comment, no Javadoc block
    HR(SensorCategory.HEART_RATE_AND_ENERGY, 1, 2, 3, SensorValueType.INTEGER, null, true, "bpm");
}
""",
            )
            ok, diag = verify_sensor_type_javadocs(repo_root=tmpdir, require_file=True)
            self.assertFalse(ok)
            self.assertIn("SensorType.HR must have a preceding /** ... */ Javadoc block", "\n".join(diag))

    def test_missing_internal_unit_tag_or_mismatch_fails(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            self._write_fixture(
                tmpdir,
                """public enum SensorType {
    /**
     * Heart rate without internal unit tag.
     */
    HR(SensorCategory.HEART_RATE_AND_ENERGY, 1, 2, 3, SensorValueType.INTEGER, null, true, "bpm"),
    /**
     * Speed with wrong unit in Javadoc.
     * Internal unit: {@code km/h}.
     */
    SPEED_mps(SensorCategory.SPEED_PACE_AND_DISTANCE, 1, 2, 3, SensorValueType.DOUBLE, null, true, "m/s");
}
""",
            )
            ok, diag = verify_sensor_type_javadocs(repo_root=tmpdir, require_file=True)
            self.assertFalse(ok)
            joined = "\n".join(diag)
            self.assertIn("SensorType.HR Javadoc must document 'Internal unit:'", joined)
            self.assertIn("SensorType.SPEED_mps Javadoc must document 'Internal unit:'", joined)

    def test_live_cli_check_sensor_javadocs_passes(self):
        buf_out = io.StringIO()
        buf_err = io.StringIO()
        with contextlib.redirect_stdout(buf_out), contextlib.redirect_stderr(buf_err):
            with self.assertRaises(SystemExit) as cm:
                governance_cli_main(["--check-sensor-javadocs"])
        self.assertEqual(cm.exception.code, 0, f"stderr={buf_err.getvalue()}")
        self.assertRegex(buf_out.getvalue(), r"\b(6[7-9]|[7-9]\d|\d{3,}) SensorType constant\(s\)")


class TestSymmetricTraceabilityAndScannerAudit(unittest.TestCase):
    """TST-PRO-127.1, TST-PRO-127.2, TST-PRO-127.4: Symmetric REQ<->TST parity, tag scanner & --check-size."""

    def test_symmetric_edge_parity_rejects_asymmetric_req_to_tst_and_tst_to_req(self):
        """TST-PRO-127.1: Asymmetric REQ->TST and TST->REQ links outside baseline fail deterministically."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            req_dir = os.path.join(tmp_dir, "docs", "requirements")
            tst_dir = os.path.join(tmp_dir, "docs", "tests")
            tools_dir = os.path.join(tmp_dir, "tools")
            os.makedirs(req_dir)
            os.makedirs(tst_dir)
            os.makedirs(tools_dir)

            with open(os.path.join(req_dir, "req_dom.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Shard\n"
                    "### REQ-DOM-001: Req One [Verified]\n- **Tests**: `TST-DOM-001`, `TST-DOM-002`\n\n"
                    "### REQ-DOM-002: Req Two [Verified]\n- **Tests**: `TST-DOM-002`\n\n"
                    "### REQ-DOM-003: Baselined Legacy [Verified]\n- **Tests**: `TST-DOM-001`\n"
                )
            with open(os.path.join(tst_dir, "tst_dom.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Test Shard\n"
                    "### TST-DOM-001: Test One [Verified]\n- **Verifies**: `REQ-DOM-001`\n\n"
                    "### TST-DOM-002: Test Two [Verified]\n- **Verifies**: `REQ-DOM-002`\n\n"
                    "### TST-DOM-003: Test Three [Verified]\n- **Verifies**: `REQ-DOM-001`\n"
                )
            baseline_path = os.path.join(tools_dir, "traceability_baseline.json")
            with open(baseline_path, "w", encoding="utf-8") as f:
                json.dump({"orphan_requirements": ["REQ-DOM-003"]}, f)

            ok, diag, report = verify_traceability_orphans(
                repo_root=tmp_dir,
                baseline_path=baseline_path,
                fail_on_orphans=True,
            )
            self.assertFalse(ok)
            self.assertEqual(report["asymmetric_req_to_tst"], [("REQ-DOM-001", "TST-DOM-002")])
            self.assertEqual(report["asymmetric_tst_to_req"], [("TST-DOM-003", "REQ-DOM-001")])
            joined = "\n".join(diag)
            self.assertIn("Criterion 4 Symmetric REQ->TST", joined)
            self.assertIn("Criterion 4 Symmetric TST->REQ", joined)

    def test_extract_test_code_tags_scans_android_test_and_tools_test_py(self):
        """TST-PRO-127.2: extract_test_code_tags discovers tags across app/src/{test,androidTest} and tools/test_*.py."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            unit_dir = os.path.join(tmp_dir, "app", "src", "test", "java")
            inst_dir = os.path.join(tmp_dir, "app", "src", "androidTest", "java")
            tools_dir = os.path.join(tmp_dir, "tools")
            os.makedirs(unit_dir)
            os.makedirs(inst_dir)
            os.makedirs(tools_dir)

            with open(os.path.join(unit_dir, "UnitSampleTest.kt"), "w", encoding="utf-8") as f:
                f.write('@Tst("TST-TRK-001")\nfun testTracking() {}\n// Ignored comment TST-TRK-999\n')
            with open(os.path.join(inst_dir, "SmokeAndroidTest.kt"), "w", encoding="utf-8") as f:
                f.write('@Tst("TST-UI-101.1")\nfun testSmokeUi() {}\n')
            with open(os.path.join(tools_dir, "test_sample_tool.py"), "w", encoding="utf-8") as f:
                f.write('@tst("TST-TOOL-001", "TST-UI-999")\ndef test_tool_behavior():\n    pass\n# TST-TOOL-888\n')

            tags = extract_test_code_tags(repo_root=tmp_dir)
            self.assertIn("TST-TRK-001", tags)
            self.assertNotIn("TST-TRK-999", tags)
            self.assertIn("TST-UI-101", tags)
            self.assertIn("TST-TOOL-001", tags)
            self.assertNotIn("TST-TOOL-888", tags)
            self.assertNotIn("TST-UI-999", tags)

    def test_cli_check_size_and_live_symmetric_coverage(self):
        """TST-PRO-127.1 / TST-PRO-127.4: Live repo passes --check-size and achieves 0 Cat-4 gaps."""
        ok_size, diag_size = verify_shard_sizes(max_lines=4000)
        self.assertTrue(ok_size, f"Expected all live shards <= 4000 lines: {diag_size}")

        buf_out = io.StringIO()
        buf_err = io.StringIO()
        with contextlib.redirect_stdout(buf_out), contextlib.redirect_stderr(buf_err):
            with self.assertRaises(SystemExit) as cm:
                governance_cli_main(["--check-size"])
        self.assertEqual(cm.exception.code, 0, f"stderr={buf_err.getvalue()}")
        self.assertIn("within line limits", buf_out.getvalue())

        cov = calculate_traceability_coverage()
        self.assertEqual(cov.cat4.gap_count, 0, f"Expected 0 Cat-4 gaps, got: {cov.cat4.details}")


class TestLivingDocDirectoryLayout(unittest.TestCase):
    """TST-PRO-129.3: Fail-closed directory layout enforcement for docs/requirements/ and docs/tests/."""

    def test_valid_req_and_tst_shards_pass(self):
        """TST-PRO-129.3: Canonical req_*.md and tst_*.md files pass directory layout check."""
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir)
            os.makedirs(tst_dir)
            with open(os.path.join(req_dir, "req_process_stability_part1.md"), "w", encoding="utf-8") as f:
                f.write("# Reqs\n")
            with open(os.path.join(tst_dir, "tst_process_stability_part1.md"), "w", encoding="utf-8") as f:
                f.write("# Tests\n")

            ok, diag = verify_living_doc_directory_layout(repo_root=tmpdir)
            self.assertTrue(ok, f"Expected valid layout to pass: {diag}")

    def test_misplaced_scrum_plan_in_requirements_fails_closed(self):
        """TST-PRO-129.3: Reject non-req_*.md files (e.g. SCRUM-*_plan.md) in docs/requirements/."""
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir)
            os.makedirs(tst_dir)
            with open(os.path.join(req_dir, "req_process_stability_part1.md"), "w", encoding="utf-8") as f:
                f.write("# Reqs\n")
            with open(os.path.join(req_dir, "SCRUM-123_plan.md"), "w", encoding="utf-8") as f:
                f.write("# Misplaced plan\n")

            ok, diag = verify_living_doc_directory_layout(repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("SCRUM-123_plan.md" in d and "req_*.md" in d for d in diag), diag)

    def test_misplaced_non_tst_file_in_tests_fails_closed(self):
        """TST-PRO-129.3: Reject non-tst_*.md files and stray subdirs in docs/tests/."""
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir)
            os.makedirs(os.path.join(tst_dir, "stray_subdir"))
            with open(os.path.join(tst_dir, "notes.md"), "w", encoding="utf-8") as f:
                f.write("# Stray\n")

            ok, diag = verify_living_doc_directory_layout(repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(any("notes.md" in d and "tst_*.md" in d for d in diag), diag)
            self.assertTrue(any("stray_subdir" in d and "tst_*.md" in d for d in diag), diag)

    def test_live_repository_living_doc_layout_clean(self):
        """TST-PRO-129.3: Live repository docs/requirements/ and docs/tests/ pass layout enforcement."""
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        ok, diag = verify_living_doc_directory_layout(repo_root=repo_root)
        self.assertTrue(ok, f"Live repository layout failed: {diag}")


class TestGrandfatheredSysreqsRemoved(unittest.TestCase):
    """TST-PRO-131.4: Verify GRANDFATHERED_SYSREQS is removed and obsolete SYSREQ-PER/ACQ/ENV-* fail closed."""

    def test_obsolete_grandfathered_sysreqs_rejected_as_dangling(self):
        """TST-PRO-131.4: Obsolete SYSREQ-PER-001/SYSREQ-ACQ-001/SYSREQ-ENV-001 fail closed."""
        import tools.verify_requirement_governance as vrg

        self.assertFalse(hasattr(vrg, "GRANDFATHERED_SYSREQS"))

        with tempfile.TemporaryDirectory() as tmpdir:
            sys_dir = os.path.join(tmpdir, "docs", "system")
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(sys_dir)
            os.makedirs(req_dir)

            with open(os.path.join(sys_dir, "sysreq_live_tracking.md"), "w", encoding="utf-8") as f:
                f.write("### SYSREQ-TRK-001: Sensors\n")
            with open(os.path.join(sys_dir, "system_architecture.md"), "w", encoding="utf-8") as f:
                f.write("Allocated: SYSREQ-TRK-001, SYSREQ-PER-001\n")
            with open(os.path.join(req_dir, "req_tracking_cockpit_part1.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### REQ-TRK-001: Sensors [Verified]\n"
                    "- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-ACQ-001`, `SYSREQ-ENV-001`\n"
                )

            ok_trace, diag_trace, _ = verify_system_software_traceability(repo_root=tmpdir)
            self.assertFalse(ok_trace)
            joined_trace = "\n".join(diag_trace)
            self.assertIn("SYSREQ-PER-001", joined_trace)
            self.assertIn("SYSREQ-ACQ-001", joined_trace)
            self.assertIn("SYSREQ-ENV-001", joined_trace)

            ok_arch, diag_arch = vrg.verify_architecture_and_system_specs(
                repo_root=tmpdir,
                diff_text="+++ b/docs/system/system_architecture.md\n+Allocated: SYSREQ-TRK-001, SYSREQ-PER-001\n",
            )
            self.assertFalse(ok_arch)
            self.assertTrue(any("SYSREQ-PER-001" in d for d in diag_arch), diag_arch)

    def test_scenario_88_tst_pro_134_5_qa_audit_verifier_zero_and_single_merged(self):
        """TST-PRO-134.5: verify_qa_audits accepts valid 0-merged N/A and 1/1 merged reports while rejecting under-sampled N>=2."""
        with tempfile.TemporaryDirectory() as tmpdir:
            audits_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(audits_dir, exist_ok=True)
            target_file = os.path.join(audits_dir, "sprint_2026-11-19_03_nacht.md")

            zero_merged_report = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-11-19_03_Nacht (ID: 464)\n\n"
                "**Auditor Role**: `agent2`\n"
                "**Sampled Tickets**: N/A (0 merged tickets in sprint)\n"
                "**Overall Process Verdict**: **COMPLIANT**\n\n"
                "| **Sample Size** | 0 / 0 merged tickets (N/A (0 merged tickets in sprint)) |\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(zero_merged_report)
            ok_zero, msgs_zero = verify_qa_audits(sprint_name="sprint/2026-11-19_03_Nacht", repo_root=tmpdir)
            self.assertTrue(ok_zero, msgs_zero)

            single_merged_report = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-11-19_03_Nacht (ID: 464)\n\n"
                "**Auditor Role**: `agent2`\n"
                "**Sampled Tickets**: ATT-9721\n"
                "**Overall Process Verdict**: **COMPLIANT**\n\n"
                "| **Sample Size** | 1 / 1 merged ticket (all merged tickets audited) |\n\n"
                "| ATT-9721 | Only merged | PASS | PASS | PASS | PASS | PASS | PASS | COMPLIANT |\n\n"
                "### Ticket: ATT-9721 - Only merged\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(single_merged_report)
            ok_one, msgs_one = verify_qa_audits(sprint_name="sprint/2026-11-19_03_Nacht", repo_root=tmpdir)
            self.assertTrue(ok_one, msgs_one)

            undersampled_report = (
                "# Sprint QA Process-Compliance Audit: Sprint 2026-11-19_03_Nacht (ID: 464)\n\n"
                "**Auditor Role**: `agent2`\n"
                "**Overall Process Verdict**: **COMPLIANT**\n\n"
                "| **Sample Size** | 2 / 25 tickets |\n\n"
                "### Ticket: ATT-9721\n### Ticket: ATT-9722\n"
            )
            with open(target_file, "w", encoding="utf-8") as f:
                f.write(undersampled_report)
            ok_bad, _ = verify_qa_audits(sprint_name="sprint/2026-11-19_03_Nacht", repo_root=tmpdir)
            self.assertFalse(ok_bad)

    def test_scenario_89_tst_pro_135_3_emulator_sweeps_allowed_in_engineering_layout(self):
        """TST-PRO-135.3: ALLOWED_ENGINEERING_ENTRIES permits emulator_sweeps and cm_plan registers it."""
        self.assertIn("emulator_sweeps", ALLOWED_ENGINEERING_ENTRIES)
        with tempfile.TemporaryDirectory() as tmpdir:
            eng_dir = os.path.join(tmpdir, "docs", "engineering")
            os.makedirs(os.path.join(eng_dir, "emulator_sweeps"), exist_ok=True)
            ok, errs = verify_engineering_directory_structure(eng_dir=eng_dir)
            self.assertTrue(ok, f"Expected emulator_sweeps to pass engineering dir check: {errs}")

        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        with open(os.path.join(repo_root, "docs", "management", "cm_plan.md"), encoding="utf-8") as f:
            cm_plan = f.read()
        self.assertIn("emulator_sweeps/", cm_plan)


class TestTwoFieldGovernanceHeaderModel(unittest.TestCase):
    """ATT-9901: Two-field governance header model (Last-Approved-Baseline + Working-Tip-State)."""

    def _init_git_repo(self, tmpdir):
        git_env = dict(os.environ)
        git_env.update({
            "GIT_AUTHOR_NAME": "Test Runner",
            "GIT_AUTHOR_EMAIL": "runner@example.com",
            "GIT_COMMITTER_NAME": "Test Runner",
            "GIT_COMMITTER_EMAIL": "runner@example.com",
        })
        subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
        return git_env

    def _write_po_sessions(self, tmpdir, records):
        rev_dir = os.path.join(tmpdir, "docs", "engineering", "reviews")
        os.makedirs(rev_dir, exist_ok=True)
        path = os.path.join(rev_dir, "po_sessions.jsonl")
        with open(path, "w", encoding="utf-8") as fh:
            for rec in records:
                fh.write(json.dumps(rec, sort_keys=True) + "\n")
        return path

    def test_bump_preserves_approved_with_anchored_baseline_and_resets_legacy(self):
        """bump_work_product_header_on_edit preserves Status: Approved when Last-Approved-Baseline is anchored, and resets legacy Approved."""
        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = self._init_git_repo(tmpdir)
            with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("seed\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: seed"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            base_full = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            base_short = base_full[:8]
            trailer = f"Human-Approved: Rainer Blind (PO) 2026-11-22 baseline={base_full}"
            self._write_po_sessions(tmpdir, [{
                "iso_week": "2026-KW47",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": base_full,
                "minutes": 10.0,
                "human_approved_trailer": trailer,
            }])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-9901: KW47 PO\n\n{trailer}"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            two_field_doc = (
                "# Coding Standards\n\n"
                "**Document ID**: `DOC-STD-CODING`  \n"
                "**Version**: 1.0.2  \n"
                "**Status**: Approved  \n"
                "**Approver**: Rainer Blind (PO)  \n"
                f"**Last-Approved-Baseline**: 2026-KW47 @ {base_short}  \n"
                "**Working-Tip-State**: Clean  \n\n"
                "## 1. Scope\nBody.\n"
            )
            bumped = bump_work_product_header_on_edit(two_field_doc, "docs/coding_standards.md", repo_root=tmpdir)
            hdr = parse_work_product_header(bumped)
            self.assertEqual(hdr["version"], "1.0.3")
            self.assertEqual(hdr["status"], "Approved")
            self.assertEqual(hdr["approver"], "Rainer Blind (PO)")
            self.assertEqual(hdr["last_approved_baseline"], f"2026-KW47 @ {base_short}")
            self.assertEqual(hdr["working_tip_state"], f"Reviewed (delta since {base_short})")

            # Pipe-separated header format also preserves Approved and pipe layout
            pipe_doc = (
                "# CM Plan\n\n"
                "**Document ID**: `DOC-MGT-CM`  \n"
                "**Version**: 1.2.2  \n"
                "**Status**: Approved | **Approver**: Rainer Blind (PO) | **Date**: 2026-11-20  \n"
                f"**Last-Approved-Baseline**: 2026-KW47 @ {base_short}  \n"
                "**Working-Tip-State**: Clean  \n\n"
                "## 1. Scope\nBody.\n"
            )
            bumped_pipe = bump_work_product_header_on_edit(pipe_doc, "docs/management/cm_plan.md", repo_root=tmpdir)
            hdr_pipe = parse_work_product_header(bumped_pipe)
            self.assertEqual(hdr_pipe["status"], "Approved")
            self.assertEqual(hdr_pipe["approver"], "Rainer Blind (PO)")
            self.assertEqual(hdr_pipe["working_tip_state"], f"Reviewed (delta since {base_short})")

            # Legacy single-field Approved doc without Last-Approved-Baseline resets to Reviewed
            legacy_doc = (
                "# ADR-001\n\n"
                "- **Document ID**: `DOC-ARC-ADR001`\n"
                "- **Version**: 1.2.0\n"
                "- **Status**: Approved\n"
                "- **Approver**: Rainer Blind (PO)\n\n"
                "## 1. Context\nBody.\n"
            )
            bumped_legacy = bump_work_product_header_on_edit(legacy_doc, "docs/architecture/adr_001.md", repo_root=tmpdir)
            hdr_legacy = parse_work_product_header(bumped_legacy)
            self.assertEqual(hdr_legacy["version"], "1.2.1")
            self.assertEqual(hdr_legacy["status"], "Reviewed")
            self.assertEqual(hdr_legacy["approver"], "Pending PO Sign-Off")

    def test_valid_anchored_working_tip_edits_and_forgery_rejections(self):
        """AC 1 & AC 2: Allows working-tip edits with delta Working-Tip-State while rejecting all forgery vectors."""
        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = self._init_git_repo(tmpdir)
            os.makedirs(os.path.join(tmpdir, "docs"), exist_ok=True)
            doc_path = os.path.join(tmpdir, "docs", "coding_standards.md")

            def write_doc(version, status, approver, baseline_line, tip_line, body="Baseline body."):
                extra = ""
                if baseline_line is not None:
                    extra += f"**Last-Approved-Baseline**: {baseline_line}  \n"
                if tip_line is not None:
                    extra += f"**Working-Tip-State**: {tip_line}  \n"
                content = (
                    "# Coding Standards\n\n"
                    "**Document ID**: `DOC-STD-CODING`  \n"
                    f"**Version**: {version}  \n"
                    f"**Status**: {status}  \n"
                    f"**Approver**: {approver}  \n"
                    f"{extra}\n"
                    f"## 1. Principles\n{body}\n\n"
                    "## Change History\n\n"
                    "| Version | Date | Author | Ticket | Summary |\n"
                    "| :--- | :--- | :--- | :--- | :--- |\n"
                    f"| `{version}` | 2026-11-29 | Test | `ATT-9901` | Entry. |\n"
                )
                with open(doc_path, "w", encoding="utf-8") as fh:
                    fh.write(content)

            # Seed commits for real KW47 and KW48 baselines
            with open(os.path.join(tmpdir, "seed.txt"), "w", encoding="utf-8") as fh:
                fh.write("kw47\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: seed kw47"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            kw47_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            kw47_short = kw47_sha[:8]
            kw47_trailer = f"Human-Approved: Rainer Blind (PO) 2026-11-22 baseline={kw47_sha}"
            kw47_rec = {
                "iso_week": "2026-KW47",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": kw47_sha,
                "minutes": 10.0,
                "human_approved_trailer": kw47_trailer,
            }
            self._write_po_sessions(tmpdir, [kw47_rec])
            write_doc("1.0.0", "Approved", "Rainer Blind (PO)", f"2026-KW47 @ {kw47_short}", "Clean")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", f"chore: KW47 PO baseline\n\n{kw47_trailer}"],
                cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL,
            )

            kw48_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            kw48_short = kw48_sha[:8]
            kw48_trailer = f"Human-Approved: Rainer Blind (PO) 2026-11-29 baseline={kw48_sha}"
            kw48_rec = {
                "iso_week": "2026-KW48",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": kw48_sha,
                "minutes": 35.0,
                "human_approved_trailer": kw48_trailer,
            }
            sessions_path = self._write_po_sessions(tmpdir, [kw47_rec, kw48_rec])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", f"chore: KW48 PO baseline\n\n{kw48_trailer}"],
                cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL,
            )

            # 1. Valid agent working-tip edit preserving Status: Approved + Last-Approved-Baseline + delta Working-Tip-State -> PASS
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9901-valid"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            write_doc("1.0.1", "Approved", "Rainer Blind (PO)", f"2026-KW47 @ {kw47_short}", f"Reviewed (delta since {kw47_short})", body="Agent added rule.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: routine doc update"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_valid, msgs_valid = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertTrue(ok_valid, f"Expected valid baseline-anchored working-tip edit to PASS: {msgs_valid}")

            # 2. Agent attempts to reset delta back to Clean without Human-Approved trailer -> FAIL
            write_doc("1.0.2", "Approved", "Rainer Blind (PO)", f"2026-KW47 @ {kw47_short}", "Clean", body="Agent added rule.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: forge clean state"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_clean_forge, msgs_clean_forge = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_clean_forge)
            self.assertTrue(any("Working-Tip-State" in m for m in msgs_clean_forge), msgs_clean_forge)

            # 3. Agent edits body without updating Working-Tip-State from Clean -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9901-stale-clean", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            write_doc("1.0.1", "Approved", "Rainer Blind (PO)", f"2026-KW47 @ {kw47_short}", "Clean", body="Modified body keeping Clean.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: forgot Working-Tip-State"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_stale, msgs_stale = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_stale)
            self.assertTrue(any("without updating Working-Tip-State" in m for m in msgs_stale), msgs_stale)

            # 4. Agent modifies Last-Approved-Baseline to KW48 without Human-Approved trailer -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9901-mod-base", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            write_doc("1.0.1", "Approved", "Rainer Blind (PO)", f"2026-KW48 @ {kw48_short}", "Clean", body="Baseline body.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: agent forges newer baseline"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_mod, msgs_mod = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_mod)
            self.assertTrue(any("adds or modifies Last-Approved-Baseline without human sign-off" in m for m in msgs_mod), msgs_mod)

            # 5. Unanchored Last-Approved-Baseline fails even with check_diff=False -> FAIL
            write_doc("1.0.1", "Approved", "Rainer Blind (PO)", "2026-KW99 @ deadbeef", "Clean", body="Baseline body.")
            ok_unanchored, msgs_unanchored = verify_work_product_headers(repo_root=tmpdir, check_diff=False)
            self.assertFalse(ok_unanchored)
            self.assertTrue(any("not anchored" in m for m in msgs_unanchored), msgs_unanchored)
            subprocess.run(["git", "checkout", "--", "docs/coding_standards.md"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            # 6. Agent forges APPROVED row in po_sessions.jsonl without Human-Approved trailer -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9901-forge-jsonl", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            forged_rec = {
                "iso_week": "2026-KW49",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": "1111222233334444",
                "minutes": 30.0,
                "human_approved_trailer": "Human-Approved: Rainer Blind (PO) 2026-12-06 baseline=11112222",
            }
            with open(sessions_path, "a", encoding="utf-8") as fh:
                fh.write(json.dumps(forged_rec, sort_keys=True) + "\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: forge po_sessions.jsonl"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_jsonl, msgs_jsonl = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_jsonl)
            self.assertTrue(any("po_sessions.jsonl" in m and "APPROVED" in m for m in msgs_jsonl), msgs_jsonl)

            # 7. Agent adds Last-Approved-Baseline to a previously unbaselined Reviewed doc without Human-Approved trailer -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9901-add-base", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            dg_path = os.path.join(tmpdir, "docs", "design_guidelines.md")
            with open(dg_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "# Design Guidelines\n\n"
                    "**Document ID**: `DOC-STD-DESIGN`  \n"
                    "**Version**: 1.0.0  \n"
                    "**Status**: Approved  \n"
                    "**Approver**: Rainer Blind (PO)  \n"
                    f"**Last-Approved-Baseline**: 2026-KW48 @ {kw48_short}  \n"
                    "**Working-Tip-State**: Clean  \n\n"
                    "## 1. Guidelines\nAgent adds baseline to new/unbaselined doc.\n\n"
                    "## Change History\n\n"
                    "| Version | Date | Author | Ticket | Summary |\n"
                    "| :--- | :--- | :--- | :--- | :--- |\n"
                    "| `1.0.0` | 2026-11-29 | Test | `ATT-9901` | Entry. |\n"
                )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: agent adds baseline"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_add, msgs_add = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_add)
            self.assertTrue(any("adds or modifies Last-Approved-Baseline without human sign-off" in m for m in msgs_add), msgs_add)

            # 8. Authentic Human-Approved commit updating Last-Approved-Baseline & resetting Clean -> PASS
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9901-human-reapprove", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            write_doc("1.1.0", "Approved", "Rainer Blind (PO)", f"2026-KW48 @ {kw48_short}", "Clean", body="Human approved KW48 update.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "ATT-9901: PO KW48 sign-off\n\nHuman-Approved: Rainer Blind (PO)"],
                cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL,
            )
            ok_human, msgs_human = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertTrue(ok_human, f"Expected Human-Approved baseline update to PASS: {msgs_human}")

    def test_rejects_deleting_working_tip_state_and_activating_zero_minute_session(self):
        """AC 2 Bounce 1 regression guards: deleting Working-Tip-State or activating minutes=0 APPROVED row without Human-Approved fails."""
        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = self._init_git_repo(tmpdir)
            os.makedirs(os.path.join(tmpdir, "docs"), exist_ok=True)
            doc_path = os.path.join(tmpdir, "docs", "coding_standards.md")

            with open(os.path.join(tmpdir, "seed.txt"), "w", encoding="utf-8") as fh:
                fh.write("seed\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: seed"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            kw47_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            kw47_short = kw47_sha[:8]
            kw47_trailer = f"Human-Approved: Rainer Blind (PO) 2026-11-22 baseline={kw47_sha}"

            kw47_rec = {
                "iso_week": "2026-KW47",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": kw47_sha,
                "minutes": 10.0,
                "human_approved_trailer": kw47_trailer,
            }
            inactive_rec = {
                "iso_week": "2026-KW48",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": kw47_sha,
                "minutes": 0,
                "human_approved_trailer": f"Human-Approved: Rainer Blind (PO) 2026-11-29 baseline={kw47_sha}",
            }
            self._write_po_sessions(tmpdir, [kw47_rec, inactive_rec])

            def write_doc(version, tip_line, body="Baseline body."):
                tip_part = f"**Working-Tip-State**: {tip_line}  \n" if tip_line is not None else ""
                with open(doc_path, "w", encoding="utf-8") as fh:
                    fh.write(
                        "# Coding Standards\n\n"
                        "**Document ID**: `DOC-STD-CODING`  \n"
                        f"**Version**: {version}  \n"
                        "**Status**: Approved  \n"
                        "**Approver**: Rainer Blind (PO)  \n"
                        f"**Last-Approved-Baseline**: 2026-KW47 @ {kw47_short}  \n"
                        f"{tip_part}\n"
                        f"## 1. Principles\n{body}\n\n"
                        "## Change History\n\n"
                        "| Version | Date | Author | Ticket | Summary |\n"
                        "| :--- | :--- | :--- | :--- | :--- |\n"
                        f"| `{version}` | 2026-11-29 | Test | `ATT-9901` | Entry. |\n"
                    )

            write_doc("1.0.1", f"Reviewed (delta since {kw47_short})")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-9901: delta baseline\n\n{kw47_trailer}"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            # 1. Agent deletes Working-Tip-State from a delta-marked Approved doc without Human-Approved trailer -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9901-del-tip"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            write_doc("1.0.2", None)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: delete Working-Tip-State"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_del, msgs_del = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_del)
            self.assertTrue(any("Working-Tip-State" in m for m in msgs_del), msgs_del)

            # 2. Agent activates an unauthentic minutes=0 APPROVED row to minutes=30.0 without Human-Approved trailer -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9901-activate-row", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            activated_rec = dict(inactive_rec, minutes=30.0)
            self._write_po_sessions(tmpdir, [kw47_rec, activated_rec])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: activate zero-minute APPROVED row"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_act, msgs_act = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_act)
            self.assertTrue(any("po_sessions.jsonl" in m and "APPROVED" in m for m in msgs_act), msgs_act)

    def test_live_repo_backwards_compatible_across_all_governed_docs(self):
        """AC 1: All existing governed documents in the live repository remain 100% compatible."""
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        docs = discover_governed_work_products(repo_root=repo_root)
        self.assertGreaterEqual(len(docs), 69)
        ok, msgs = verify_work_product_headers(repo_root=repo_root, check_diff=False)
        self.assertTrue(ok, f"Live repository governed docs failed compatibility check: {msgs}")
        self.assertEqual(parse_last_approved_baseline("2026-KW47 @ 15917fac"), ("2026-KW47", "15917fac"))
        self.assertEqual(parse_working_tip_state("Reviewed (delta since 15917fac)"), ("Reviewed", "15917fac"))
        self.assertEqual(parse_working_tip_state("Clean"), ("Clean", None))


class TestEvidenceBundleProvenanceAndExistence(unittest.TestCase):
    """ATT-9896 AC 3: Compact + legacy evidence bundle validation, provenance, JUnit cross-check & post-cutoff existence gate."""

    def _write_legacy_bundle(self, repo_root, ticket_key, ran_count=2, xml_cases=2, with_provenance=False):
        import hashlib
        bundle_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence", "tickets", ticket_key)
        junit_dir = os.path.join(bundle_dir, "junit")
        os.makedirs(junit_dir, exist_ok=True)
        xml_rel = "junit/TEST-com.example.LegacyTest.xml"
        cases_xml = "".join(
            f'<testcase classname="com.example.LegacyTest" name="t{i}"/>' for i in range(xml_cases)
        )
        xml_bytes = (
            f'<testsuite name="com.example.LegacyTest" tests="{xml_cases}" failures="0" errors="0">{cases_xml}</testsuite>'
        ).encode("utf-8")
        with open(os.path.join(bundle_dir, xml_rel), "wb") as f:
            f.write(xml_bytes)

        summary = {
            "schema_version": "1.0.0",
            "ticket_key": ticket_key,
            "risk_tier": "tier-b",
            "commit_sha": "deadbeef1234",
            "run_started_utc": "2026-11-30T06:00:00+00:00",
            "verdict": "PASS",
            "ui_touching": False,
            "junit_xml_files": [xml_rel],
            "screenshots": [],
            "android_test_summary": {"passed": True, "ran": ran_count},
            "python_test_summary": {"passed": True, "ran": 0},
            "checks": [],
        }
        if with_provenance:
            summary["generated_by"] = {
                "tool": "tools/auto_gate.py",
                "version": "2.0.0",
                "script_sha256": "a" * 64,
            }
        summary_bytes = json.dumps(summary, indent=2, sort_keys=True).encode("utf-8")
        with open(os.path.join(bundle_dir, "evidence_summary.json"), "wb") as f:
            f.write(summary_bytes)

        manifest = {
            "schema_version": "1.0.0",
            "ticket_key": ticket_key,
            "commit_sha": "deadbeef1234",
            "run_started_utc": "2026-11-30T06:00:00+00:00",
            "files": {
                "evidence_summary.json": hashlib.sha256(summary_bytes).hexdigest(),
                xml_rel: hashlib.sha256(xml_bytes).hexdigest(),
            },
        }
        if with_provenance:
            manifest["generated_by"] = summary["generated_by"]
        with open(os.path.join(bundle_dir, "manifest.json"), "w", encoding="utf-8") as f:
            json.dump(manifest, f, indent=2, sort_keys=True)

    def _write_compact_bundle(self, repo_root, ticket_key, tests_count=2):
        from tools import auto_gate
        with tempfile.TemporaryDirectory() as src_tmp:
            xml_src = os.path.join(src_tmp, "TEST-com.example.CompactTest.xml")
            cases_xml = "".join(
                f'<testcase classname="com.example.CompactTest" name="t{i}"/>' for i in range(tests_count)
            )
            with open(xml_src, "w", encoding="utf-8") as xf:
                xf.write(
                    f'<testsuite name="com.example.CompactTest" tests="{tests_count}" failures="0" errors="0" time="0.1">{cases_xml}</testsuite>'
                )
            res = {
                "ticket_key": ticket_key,
                "risk_tier": "tier-b",
                "commit_sha": "cafebabe1234",
                "run_started_utc": "2026-11-30T07:20:00+00:00",
                "ui_touching": False,
                "verdict": "PASS",
                "android_xml_files": [xml_src],
                "android_test_summary": {"passed": True, "ran": tests_count},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [],
            }
            ok, _, msgs = auto_gate.build_evidence_bundle(res, repo_root=repo_root)
            self.assertTrue(ok, msgs)

    def test_verify_ticket_evidence_bundle_dual_format_provenance_and_cross_check(self):
        """ATT-9896 AC 3: Validates compact junit_summary.json and legacy junit/*.xml bundles, provenance, and JUnit totals."""
        import hashlib
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            # 1. Legacy bundle (like ATT-9817) passes when require_provenance=False
            self._write_legacy_bundle(tmp, "ATT-9817", ran_count=2, xml_cases=2)
            ok_leg, msgs_leg = vrg.verify_ticket_evidence_bundle("ATT-9817", repo_root=tmp, require_provenance=False)
            self.assertTrue(ok_leg, msgs_leg)

            # Same legacy bundle fails strict post-cutoff provenance check
            ok_strict, msgs_strict = vrg.verify_ticket_evidence_bundle("ATT-9817", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_strict)
            self.assertTrue(any("junit_summary.json" in m for m in msgs_strict), msgs_strict)

            # Concurrent in-flight legacy tickets (ATT-9894, ATT-9895) pass even under require_provenance=True
            self._write_legacy_bundle(tmp, "ATT-9894", ran_count=3, xml_cases=3)
            ok_inf, msgs_inf = vrg.verify_ticket_evidence_bundle("ATT-9894", repo_root=tmp, require_provenance=True)
            self.assertTrue(ok_inf, msgs_inf)

            # Legacy bundle with XML vs ran mismatch fails
            self._write_legacy_bundle(tmp, "ATT-9899", ran_count=5, xml_cases=2)
            ok_mis, msgs_mis = vrg.verify_ticket_evidence_bundle("ATT-9899", repo_root=tmp, require_provenance=False)
            self.assertFalse(ok_mis)
            self.assertTrue(any("Legacy JUnit XML total mismatch" in m for m in msgs_mis), msgs_mis)

            # 2. Compact bundle passes require_provenance=True
            self._write_compact_bundle(tmp, "ATT-9896", tests_count=3)
            ok_cmp, msgs_cmp = vrg.verify_ticket_evidence_bundle("ATT-9896", repo_root=tmp, require_provenance=True)
            self.assertTrue(ok_cmp, msgs_cmp)

            # Adding a raw XML into compact bundle is rejected
            bundle_dir = os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-9896")
            os.makedirs(os.path.join(bundle_dir, "junit"), exist_ok=True)
            with open(os.path.join(bundle_dir, "junit", "TEST-Bloat.xml"), "w", encoding="utf-8") as xf:
                xf.write("<testsuite/>")
            ok_bloat, msgs_bloat = vrg.verify_ticket_evidence_bundle("ATT-9896", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_bloat)
            self.assertTrue(any("must not contain raw junit/*.xml" in m for m in msgs_bloat), msgs_bloat)

            # JUnit total cross-check mismatch (even if re-hashed!) is rejected
            self._write_compact_bundle(tmp, "ATT-9912", tests_count=2)
            b2 = os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-9912")
            with open(os.path.join(b2, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es = json.load(sf)
            es["android_test_summary"]["ran"] = 99
            es_bytes = json.dumps(es, indent=2, sort_keys=True).encode("utf-8")
            with open(os.path.join(b2, "evidence_summary.json"), "wb") as sf:
                sf.write(es_bytes)
            with open(os.path.join(b2, "manifest.json"), "r", encoding="utf-8") as mf:
                man = json.load(mf)
            man["files"]["evidence_summary.json"] = hashlib.sha256(es_bytes).hexdigest()
            with open(os.path.join(b2, "manifest.json"), "w", encoding="utf-8") as mf:
                json.dump(man, mf, indent=2, sort_keys=True)
            ok_ran, msgs_ran = vrg.verify_ticket_evidence_bundle("ATT-9912", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_ran)
            self.assertTrue(any("JUnit total mismatch" in m for m in msgs_ran), msgs_ran)

            # Forged generated_by tool name (even if re-hashed!) is rejected
            self._write_compact_bundle(tmp, "ATT-9913", tests_count=1)
            b3 = os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-9913")
            with open(os.path.join(b3, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es3 = json.load(sf)
            es3["generated_by"]["tool"] = "hand-composed"
            es3_bytes = json.dumps(es3, indent=2, sort_keys=True).encode("utf-8")
            with open(os.path.join(b3, "evidence_summary.json"), "wb") as sf:
                sf.write(es3_bytes)
            with open(os.path.join(b3, "manifest.json"), "r", encoding="utf-8") as mf:
                man3 = json.load(mf)
            man3["files"]["evidence_summary.json"] = hashlib.sha256(es3_bytes).hexdigest()
            with open(os.path.join(b3, "manifest.json"), "w", encoding="utf-8") as mf:
                json.dump(man3, mf, indent=2, sort_keys=True)
            ok_prov, msgs_prov = vrg.verify_ticket_evidence_bundle("ATT-9913", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_prov)
            self.assertTrue(any("generated_by.tool must be 'tools/auto_gate.py'" in m for m in msgs_prov), msgs_prov)

    def test_post_cutoff_ticket_evidence_existence_and_retro_allowlist(self):
        """ATT-9896 AC 3: Post-cutoff sprint commits require valid provenance bundles while grandfathering pre-cutoff & ATT-9894/9895."""
        from tools import verify_requirement_governance as vrg

        ok_tier_log, msgs_tier_log = vrg.verify_retro_write_allowlist(
            changed_files=["docs/engineering/metrics/tier_changes.jsonl"],
            commit_message="chore(ceremony2): sprint 2026-11-30_01_Früh closure (ATT-9999)",
        )
        self.assertTrue(ok_tier_log, msgs_tier_log)

        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(os.environ)
            git_env.update({
                "GIT_AUTHOR_NAME": "Test Runner",
                "GIT_AUTHOR_EMAIL": "runner@example.com",
                "GIT_COMMITTER_NAME": "Test Runner",
                "GIT_COMMITTER_EMAIL": "runner@example.com",
            })
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            # Base commit on develop (pre-cutoff)
            pre_env = dict(git_env, GIT_AUTHOR_DATE="1796010000 +0100", GIT_COMMITTER_DATE="1796010000 +0100")
            with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as f:
                f.write("base\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=pre_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9829: pre-cutoff without bundle"], cwd=tmpdir, env=pre_env, check=True, stdout=subprocess.DEVNULL)

            subprocess.run(["git", "checkout", "-b", "sprint/test"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            # 1. Pre-cutoff commit without bundle + ceremony2 commit + concurrent ATT-9894 legacy bundle + ATT-9896 compact bundle -> PASS
            post_env = dict(git_env, GIT_AUTHOR_DATE="1796020000 +0100", GIT_COMMITTER_DATE="1796020000 +0100")
            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as f:
                f.write("pre\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=pre_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9828: pre-cutoff on sprint"], cwd=tmpdir, env=pre_env, check=True, stdout=subprocess.DEVNULL)

            with open(os.path.join(tmpdir, "c.txt"), "w", encoding="utf-8") as f:
                f.write("ceremony\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(ceremony2): sprint close (ATT-9998)"], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)

            self._write_legacy_bundle(tmpdir, "ATT-9894", ran_count=2, xml_cases=2)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9894: concurrent legacy xml bundle"], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)

            self._write_compact_bundle(tmpdir, "ATT-9896", tests_count=2)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9896: compact bundle"], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)

            ok_all, msgs_all = vrg.verify_post_cutoff_ticket_evidence_bundles(
                repo_root=tmpdir, base_ref="develop", cutoff_ts=1796018800
            )
            self.assertTrue(ok_all, msgs_all)

            # 2. Post-cutoff commit missing evidence bundle -> FAIL
            with open(os.path.join(tmpdir, "missing.txt"), "w", encoding="utf-8") as f:
                f.write("no bundle\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9955: missing bundle"], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)
            ok_miss, msgs_miss = vrg.verify_post_cutoff_ticket_evidence_bundles(
                repo_root=tmpdir, base_ref="develop", cutoff_ts=1796018800
            )
            self.assertFalse(ok_miss)
            self.assertTrue(any("ATT-9955" in m and "manifest missing" in m for m in msgs_miss), msgs_miss)

    def test_chore_metrics_exemption_preserves_product_missing_bundle_detection(self):
        """ATT-10104 (Q49-03): chore(metrics) commits are exempted from bundle checks without weakening product commit enforcement."""
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(os.environ)
            git_env.update({
                "GIT_AUTHOR_NAME": "Test Runner",
                "GIT_AUTHOR_EMAIL": "runner@example.com",
                "GIT_COMMITTER_NAME": "Test Runner",
                "GIT_COMMITTER_EMAIL": "runner@example.com",
            })
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            pre_env = dict(git_env, GIT_AUTHOR_DATE="1796010000 +0100", GIT_COMMITTER_DATE="1796010000 +0100")
            post_env = dict(git_env, GIT_AUTHOR_DATE="1796020000 +0100", GIT_COMMITTER_DATE="1796020000 +0100")

            with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as f:
                f.write("base\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=pre_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9829: baseline"], cwd=tmpdir, env=pre_env, check=True, stdout=subprocess.DEVNULL)

            subprocess.run(["git", "checkout", "-b", "sprint/test-metrics"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            metrics_dir = os.path.join(tmpdir, "docs", "engineering", "metrics")
            os.makedirs(metrics_dir, exist_ok=True)
            tier_log = os.path.join(metrics_dir, "tier_changes.jsonl")

            # 1. Multiple chore(metrics) commit variants referencing unbundled backlog keys -> PASS
            metrics_commits = [
                "chore(metrics): record ATT-10050 risk tier classification (ATT-10086)",
                "chore(metrics): record ATT-10088/ATT-10089/ATT-10094 risk tier classifications (ATT-10086)",
                "chore(metrics): ATT-10066 record PO ticket risk-tier assignments in tier_changes.jsonl",
                "ATT-10086: chore(metrics): record ATT-10084 risk tier classification",
            ]
            for idx, subj in enumerate(metrics_commits):
                with open(tier_log, "a", encoding="utf-8") as f:
                    f.write(json.dumps({"seq": idx, "subject": subj}) + "\n")
                subprocess.run(["git", "add", "."], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)
                subprocess.run(["git", "commit", "-m", subj], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)

            ok_metrics, msgs_metrics = vrg.verify_post_cutoff_ticket_evidence_bundles(
                repo_root=tmpdir, base_ref="develop", cutoff_ts=1796018800
            )
            self.assertTrue(ok_metrics, msgs_metrics)

            # Ensure chore(metrics) never pollutes _collect_retro_ceremony_ticket_keys with product keys
            ceremony_keys = vrg._collect_retro_ceremony_ticket_keys(repo_root=tmpdir)
            for prod_key in ("ATT-10050", "ATT-10088", "ATT-10089", "ATT-10094", "ATT-10066", "ATT-10084"):
                self.assertNotIn(prod_key, ceremony_keys)

            # 2. Product commits mentioning chore(metrics) without an evidence bundle -> FAIL
            for idx, subj in enumerate([
                "ATT-9956: exempt chore(metrics) commits in verifier",
                "fix(ATT-9957): handle chore(metrics) edge case",
            ]):
                with open(os.path.join(tmpdir, f"prod_{idx}.txt"), "w", encoding="utf-8") as f:
                    f.write("product change\n")
                subprocess.run(["git", "add", "."], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)
                subprocess.run(["git", "commit", "-m", subj], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)

            ok_prod, msgs_prod = vrg.verify_post_cutoff_ticket_evidence_bundles(
                repo_root=tmpdir, base_ref="develop", cutoff_ts=1796018800
            )
            self.assertFalse(ok_prod)
            self.assertTrue(any("ATT-9956" in m and "manifest missing" in m for m in msgs_prod), msgs_prod)
            self.assertTrue(any("ATT-9957" in m and "manifest missing" in m for m in msgs_prod), msgs_prod)

            # 3. Spoofed chore(metrics) modifying app/src/ without an evidence bundle -> FAIL
            src_dir = os.path.join(tmpdir, "app", "src", "main")
            os.makedirs(src_dir, exist_ok=True)
            with open(os.path.join(src_dir, "Sneaky.kt"), "w", encoding="utf-8") as f:
                f.write("class Sneaky\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "chore(metrics): ATT-9958 sneak production code change"],
                cwd=tmpdir, env=post_env, check=True, stdout=subprocess.DEVNULL,
            )
            ok_spoof, msgs_spoof = vrg.verify_post_cutoff_ticket_evidence_bundles(
                repo_root=tmpdir, base_ref="develop", cutoff_ts=1796018800
            )
            self.assertFalse(ok_spoof)
            self.assertTrue(any("ATT-9958" in m and "manifest missing" in m for m in msgs_spoof), msgs_spoof)

    def test_bounce1_verify_bundle_rejects_skip_tests_pass_and_accepts_valid_flags(self):
        """ATT-9896 Stage 6 Bounce 1: verify_ticket_evidence_bundle enforces run_tests/reuse_junit_xmls/prod_or_test_changed flags."""
        import hashlib
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            # 1. Valid compact bundle produced by build_evidence_bundle includes run_tests/reuse_junit_xmls/prod_or_test_changed
            self._write_compact_bundle(tmp, "ATT-9920", tests_count=2)
            b_dir = os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-9920")
            with open(os.path.join(b_dir, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es = json.load(sf)
            self.assertIn("run_tests", es)
            self.assertIn("reuse_junit_xmls", es)
            self.assertIn("prod_or_test_changed", es)
            ok_valid, msgs_valid = vrg.verify_ticket_evidence_bundle("ATT-9920", repo_root=tmp, require_provenance=True)
            self.assertTrue(ok_valid, msgs_valid)

            def _resave_summary(mutator):
                with open(os.path.join(b_dir, "evidence_summary.json"), "r", encoding="utf-8") as f:
                    data = json.load(f)
                mutator(data)
                raw = json.dumps(data, indent=2, sort_keys=True).encode("utf-8")
                with open(os.path.join(b_dir, "evidence_summary.json"), "wb") as f:
                    f.write(raw)
                with open(os.path.join(b_dir, "manifest.json"), "r", encoding="utf-8") as mf:
                    man = json.load(mf)
                man["files"]["evidence_summary.json"] = hashlib.sha256(raw).hexdigest()
                with open(os.path.join(b_dir, "manifest.json"), "w", encoding="utf-8") as mf:
                    json.dump(man, mf, indent=2, sort_keys=True)

            # 2. Reject verdict=PASS with run_tests=False, reuse_junit_xmls=False, prod_or_test_changed=True
            _resave_summary(lambda d: d.update({"run_tests": False, "reuse_junit_xmls": False, "prod_or_test_changed": True}))
            ok_skip, msgs_skip = vrg.verify_ticket_evidence_bundle("ATT-9920", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_skip)
            self.assertTrue(any("--skip-tests on prod/test changes" in m for m in msgs_skip), msgs_skip)

            # 3. Reject verdict=PASS with run_tests=False, reuse_junit_xmls=True, python_prod_or_test_changed=True
            _resave_summary(lambda d: d.update({
                "run_tests": False, "reuse_junit_xmls": True, "prod_or_test_changed": True,
                "python_prod_or_test_changed": True, "android_prod_or_test_changed": False,
            }))
            ok_py, msgs_py = vrg.verify_ticket_evidence_bundle("ATT-9920", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_py)
            self.assertTrue(any("despite Python changes" in m for m in msgs_py), msgs_py)

            # 4. Reject verdict=PASS with run_tests=False, reuse_junit_xmls=True, android_prod_or_test_changed=True, reused_xml_count=0
            _resave_summary(lambda d: (
                d.update({
                    "run_tests": False, "reuse_junit_xmls": True, "prod_or_test_changed": True,
                    "python_prod_or_test_changed": False, "android_prod_or_test_changed": True,
                }),
                d["android_test_summary"].update({"reused_xml_count": 0}),
            ))
            ok_zero, msgs_zero = vrg.verify_ticket_evidence_bundle("ATT-9920", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_zero)
            self.assertTrue(any("0 reused XMLs" in m for m in msgs_zero), msgs_zero)

            # 5. Accept verdict=PASS with run_tests=False, reuse_junit_xmls=True, android_prod_or_test_changed=True, reused_xml_count=1
            _resave_summary(lambda d: d["android_test_summary"].update({"reused_xml_count": 1}))
            ok_reused, msgs_reused = vrg.verify_ticket_evidence_bundle("ATT-9920", repo_root=tmp, require_provenance=True)
            self.assertTrue(ok_reused, msgs_reused)

    def test_scenario_84_att_9524_v5_roadmap_burnup_png_retro_allowlisted(self):
        """ATT-9524: docs/management/v5_0_0_roadmap_burnup.png is allowlisted in RETRO_ALLOWLIST_PATTERNS while arbitrary PNGs remain rejected."""
        from tools import verify_requirement_governance as vrg

        self.assertTrue(vrg._is_retro_allowlisted_path("docs/management/v5_0_0_roadmap_burnup.png"))
        self.assertFalse(vrg._is_retro_allowlisted_path("docs/management/other_chart.png"))
        ok, msgs = vrg.verify_retro_write_allowlist(
            changed_files=[
                "docs/management/v5_0_0_roadmap_burnup.png",
                "docs/management/risk_register.md",
                "docs/engineering/metrics/method_scorecard.jsonl",
            ],
            commit_message="chore(ceremony2): sprint 2026-11-30_01_Früh closure (ATT-9946)",
        )
        self.assertTrue(ok, msgs)

    @tst("TST-PRO-147.3")
    def test_scenario_att_10107_flake_register_retro_allowlisted_and_seeded_schema(self):
        """ATT-10107: docs/engineering/metrics/flake_register.jsonl is allowlisted in RETRO_ALLOWLIST_PATTERNS and live seed parses cleanly."""
        from tools import verify_requirement_governance as vrg

        self.assertTrue(vrg._is_retro_allowlisted_path("docs/engineering/metrics/flake_register.jsonl"))
        ok, msgs = vrg.verify_retro_write_allowlist(
            changed_files=["docs/engineering/metrics/flake_register.jsonl"],
            commit_message="chore(ceremony2): sprint 2026-12-05_03_Nacht closure (ATT-10107)",
        )
        self.assertTrue(ok, msgs)
        reg_path = os.path.join(os.path.dirname(os.path.dirname(__file__)), "docs", "engineering", "metrics", "flake_register.jsonl")
        self.assertTrue(os.path.isfile(reg_path))
        with open(reg_path, "r", encoding="utf-8") as fh:
            rows = [json.loads(line) for line in fh if line.strip()]
        self.assertGreaterEqual(len(rows), 7)
        test_ids = {r["test_id"] for r in rows}
        self.assertTrue(any("WorkoutCropExtremaRecomputerTest" in t for t in test_ids))
        self.assertTrue(any("TrackerServiceErtsFinalizationTest" in t for t in test_ids))
        self.assertTrue(any("ElevationSmoothingMathTest.testHighDensityBenchmark_10000Points" in t for t in test_ids))
        self.assertTrue(any("ControlTrackingViewModelTest" in t for t in test_ids))

    def test_scenario_att_10108_rule_2_7_allowlist_exact_parity(self):
        """ATT-10108 (Q49-07): Rule 2.7 & sprint-planner allowlist prose maintain exact 1:1 parity with RETRO_ALLOWLIST_PATTERNS."""
        from tools import verify_requirement_governance as vrg

        repo_root = os.path.dirname(os.path.dirname(__file__))
        with open(os.path.join(repo_root, ".agents", "rules", "aspice_governance.md"), "r", encoding="utf-8") as fh:
            gov_text = fh.read()
        with open(os.path.join(repo_root, ".agents", "skills", "sprint-planner", "SKILL.md"), "r", encoding="utf-8") as fh:
            planner_text = fh.read()

        m_rule = re.search(
            r"\*\*Rule 2\.7\b.*?writes are \*\*strictly restricted\*\* to evidence and log paths:(.*?)Modifying protected governance/standard/tooling paths \(([^)]+)\)",
            gov_text,
            re.DOTALL,
        )
        self.assertIsNotNone(m_rule, "Could not locate Rule 2.7 allowlist & protected spans in aspice_governance.md")

        m_planner = re.search(
            r"\*\*Allowed Evidence & Log Paths ONLY \(`chore\(ceremony2\)`\)\*\*:\s*([^\n]+)",
            planner_text,
        )
        self.assertIsNotNone(m_planner, "Could not locate Allowed Evidence & Log Paths ONLY line in sprint-planner/SKILL.md")

        def _assert_allowlist_bijection(span_text, source_label):
            documented = [tok for tok in re.findall(r"`([^`]+)`", span_text) if "/" in tok]
            self.assertEqual(
                len(documented),
                len(set(documented)),
                f"{source_label} contains duplicate allowlist entries: {documented}",
            )
            self.assertEqual(
                len(documented),
                len(vrg.RETRO_ALLOWLIST_PATTERNS),
                f"{source_label} count ({len(documented)}) != RETRO_ALLOWLIST_PATTERNS count ({len(vrg.RETRO_ALLOWLIST_PATTERNS)}): {documented}",
            )
            matched_indices = set()
            for glob_entry in documented:
                sample = glob_entry.replace("*", "SAMPLE")
                hits = [idx for idx, pat in enumerate(vrg.RETRO_ALLOWLIST_PATTERNS) if pat.match(sample)]
                self.assertEqual(
                    len(hits),
                    1,
                    f"{source_label} entry '{glob_entry}' (sample '{sample}') expected 1 regex match in RETRO_ALLOWLIST_PATTERNS, got {hits}",
                )
                matched_indices.add(hits[0])
            self.assertEqual(
                matched_indices,
                set(range(len(vrg.RETRO_ALLOWLIST_PATTERNS))),
                f"{source_label} missed RETRO_ALLOWLIST_PATTERNS indices: {set(range(len(vrg.RETRO_ALLOWLIST_PATTERNS))) - matched_indices}",
            )

        _assert_allowlist_bijection(m_rule.group(1), "aspice_governance.md Rule 2.7")
        _assert_allowlist_bijection(m_planner.group(1), "sprint-planner/SKILL.md")

        protected_tokens = [tok for tok in re.findall(r"`([^`]+)`", m_rule.group(2)) if "/" in tok]
        expected_protected = {p + "**" for p in vrg.RETRO_PROTECTED_PREFIXES} | set(vrg.RETRO_PROTECTED_EXACT)
        self.assertEqual(set(protected_tokens), expected_protected)

    @tst("TST-PRO-148.1")
    def test_verify_ticket_evidence_bundle_validates_python_junit_summary(self):
        """ATT-10106 / Q49-04: verify_ticket_evidence_bundle validates python_junit_summary.json SHA-256, totals, and ran cross-check."""
        import hashlib
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            self._write_compact_bundle(tmp, "ATT-10106", tests_count=0)
            bdir = os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-10106")
            with open(os.path.join(bdir, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es = json.load(sf)
            py_obj = {
                "schema_version": "1.0.0",
                "ticket_key": "ATT-10106",
                "commit_sha": es["commit_sha"],
                "run_started_utc": es["run_started_utc"],
                "generated_by": es["generated_by"],
                "totals": {"suites": 1, "tests": 2, "passed": 2, "failures": 0, "errors": 0, "skipped": 0, "time_seconds": 0.1},
                "suites": [{"source_file": "tools/test_demo.py", "tests": 2, "passed": 2, "failures": 0, "errors": 0, "skipped": 0, "time_seconds": 0.1}],
                "testcases": [
                    {"test_id": "tools/test_demo.py::DemoTest.test_a", "source_file": "tools/test_demo.py", "classname": "test_demo.DemoTest", "name": "test_a", "status": "PASS", "duration_s": 0.05, "message": ""},
                    {"test_id": "tools/test_demo.py::DemoTest.test_b", "source_file": "tools/test_demo.py", "classname": "test_demo.DemoTest", "name": "test_b", "status": "PASS", "duration_s": 0.05, "message": ""},
                ],
            }
            py_bytes = json.dumps(py_obj, indent=2, sort_keys=True).encode("utf-8")
            with open(os.path.join(bdir, "python_junit_summary.json"), "wb") as pf:
                pf.write(py_bytes)
            es["python_junit_summary_file"] = "python_junit_summary.json"
            es["python_test_summary"] = {"passed": True, "ran": 2}
            es["python_totals"] = py_obj["totals"]
            es_bytes = json.dumps(es, indent=2, sort_keys=True).encode("utf-8")
            with open(os.path.join(bdir, "evidence_summary.json"), "wb") as sf:
                sf.write(es_bytes)
            with open(os.path.join(bdir, "manifest.json"), "r", encoding="utf-8") as mf:
                man = json.load(mf)
            man["files"]["evidence_summary.json"] = hashlib.sha256(es_bytes).hexdigest()
            man["files"]["python_junit_summary.json"] = hashlib.sha256(py_bytes).hexdigest()
            with open(os.path.join(bdir, "manifest.json"), "w", encoding="utf-8") as mf:
                json.dump(man, mf, indent=2, sort_keys=True)

            ok, msgs = vrg.verify_ticket_evidence_bundle("ATT-10106", repo_root=tmp, require_provenance=True)
            self.assertTrue(ok, msgs)

            # Tampering python_junit_summary.json fails SHA-256 verification
            with open(os.path.join(bdir, "python_junit_summary.json"), "a", encoding="utf-8") as pf:
                pf.write("\n")
            ok_tamper, msgs_tamper = vrg.verify_ticket_evidence_bundle("ATT-10106", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_tamper)
            self.assertTrue(any("SHA-256 mismatch" in m for m in msgs_tamper), msgs_tamper)

    @tst("TST-PRO-135.7")
    def test_verify_ticket_evidence_bundle_validates_android_test_junit_summary_and_unified_totals(self):
        """ATT-10130 / C49-11: Validates android_test_junit_summary.json SHA-256 and unified junit_summary.json cross-check."""
        import hashlib
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            self._write_compact_bundle(tmp, "ATT-10130", tests_count=0)
            bdir = os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-10130")
            with open(os.path.join(bdir, "evidence_summary.json"), "r", encoding="utf-8") as sf:
                es = json.load(sf)
            with open(os.path.join(bdir, "junit_summary.json"), "r", encoding="utf-8") as jf:
                js = json.load(jf)

            xml_sha = "a" * 64
            conn_suites = [
                {
                    "name": "com.atrainingtracker.trainingtracker.MultiLocaleUiSweepAndroidTest",
                    "source_xml": "TEST-MultiLocaleUiSweepAndroidTest.xml",
                    "source_xml_sha256": xml_sha,
                    "suite_kind": "connectedDebugAndroidTest",
                    "tests": 3,
                    "failures": 0,
                    "errors": 0,
                    "skipped": 0,
                    "time": 4.2,
                }
            ]
            conn_totals = {
                "suites": 1,
                "source_xml_count": 1,
                "tests": 3,
                "failures": 0,
                "errors": 0,
                "skipped": 0,
                "time_seconds": 4.2,
            }
            conn_obj = {
                "schema_version": "1.0.0",
                "ticket_key": "ATT-10130",
                "commit_sha": es["commit_sha"],
                "run_started_utc": es["run_started_utc"],
                "generated_by": es["generated_by"],
                "totals": conn_totals,
                "suites": conn_suites,
            }
            conn_bytes = json.dumps(conn_obj, indent=2, sort_keys=True).encode("utf-8")
            with open(os.path.join(bdir, "android_test_junit_summary.json"), "wb") as af:
                af.write(conn_bytes)

            js["suites"] = conn_suites
            js["totals"] = conn_totals
            js["android_test_junit_summary_file"] = "android_test_junit_summary.json"
            js["connected_totals"] = conn_totals
            js_bytes = json.dumps(js, indent=2, sort_keys=True).encode("utf-8")
            with open(os.path.join(bdir, "junit_summary.json"), "wb") as jf:
                jf.write(js_bytes)

            es["junit_totals"] = conn_totals
            es["android_test_junit_summary_file"] = "android_test_junit_summary.json"
            es["connected_junit_totals"] = conn_totals
            es["connected_android_test_summary"] = {"passed": True, "ran": 3}
            es_bytes = json.dumps(es, indent=2, sort_keys=True).encode("utf-8")
            with open(os.path.join(bdir, "evidence_summary.json"), "wb") as sf:
                sf.write(es_bytes)

            with open(os.path.join(bdir, "manifest.json"), "r", encoding="utf-8") as mf:
                man = json.load(mf)
            man["files"]["evidence_summary.json"] = hashlib.sha256(es_bytes).hexdigest()
            man["files"]["junit_summary.json"] = hashlib.sha256(js_bytes).hexdigest()
            man["files"]["android_test_junit_summary.json"] = hashlib.sha256(conn_bytes).hexdigest()
            with open(os.path.join(bdir, "manifest.json"), "w", encoding="utf-8") as mf:
                json.dump(man, mf, indent=2, sort_keys=True)

            ok, msgs = vrg.verify_ticket_evidence_bundle("ATT-10130", repo_root=tmp, require_provenance=True)
            self.assertTrue(ok, msgs)

            # Tampering android_test_junit_summary.json must fail SHA-256 verification
            with open(os.path.join(bdir, "android_test_junit_summary.json"), "a", encoding="utf-8") as af:
                af.write("\n")
            ok_tamper, msgs_tamper = vrg.verify_ticket_evidence_bundle("ATT-10130", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_tamper)
            self.assertTrue(any("SHA-256 mismatch" in m for m in msgs_tamper), msgs_tamper)

            # Deleting android_test_junit_summary.json while keeping connected_android_test_summary must still fail
            os.remove(os.path.join(bdir, "android_test_junit_summary.json"))
            man["files"].pop("android_test_junit_summary.json", None)
            es.pop("android_test_junit_summary_file", None)
            es_bytes2 = json.dumps(es, indent=2, sort_keys=True).encode("utf-8")
            with open(os.path.join(bdir, "evidence_summary.json"), "wb") as sf:
                sf.write(es_bytes2)
            man["files"]["evidence_summary.json"] = hashlib.sha256(es_bytes2).hexdigest()
            with open(os.path.join(bdir, "manifest.json"), "w", encoding="utf-8") as mf:
                json.dump(man, mf, indent=2, sort_keys=True)
            ok_missing_conn, msgs_missing_conn = vrg.verify_ticket_evidence_bundle("ATT-10130", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_missing_conn)
            self.assertTrue(any("android_test_junit_summary.json missing" in m for m in msgs_missing_conn), msgs_missing_conn)

    def test_verify_ticket_evidence_bundle_validates_migrated_legacy_and_rejects_null_overall_status(self):
        """ATT-10129: Validates legacy_junit_summary.json migration and rejects null overall_status or leftover raw XMLs."""
        import hashlib
        from tools import auto_gate
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            # 1. Reject null overall_status in compact junit_summary.json when field is present
            self._write_compact_bundle(tmp, "ATT-10129", tests_count=0)
            bdir = os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-10129")
            js_path = os.path.join(bdir, "junit_summary.json")
            with open(js_path, "r", encoding="utf-8") as jf:
                js = json.load(jf)
            js["overall_status"] = None
            js_bytes = json.dumps(js, separators=(",", ":"), sort_keys=True).encode("utf-8")
            with open(js_path, "wb") as jf:
                jf.write(js_bytes)
            man_path = os.path.join(bdir, "manifest.json")
            with open(man_path, "r", encoding="utf-8") as mf:
                man = json.load(mf)
            man["files"]["junit_summary.json"] = hashlib.sha256(js_bytes).hexdigest()
            with open(man_path, "w", encoding="utf-8") as mf:
                json.dump(man, mf, indent=2, sort_keys=True)
            ok_null, msgs_null = vrg.verify_ticket_evidence_bundle("ATT-10129", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_null)
            self.assertTrue(any("overall_status" in m for m in msgs_null), msgs_null)

            # 2. Migrated legacy bundle passes verification and rejects leftover raw XMLs
            self._write_legacy_bundle(tmp, "ATT-9002", ran_count=2, xml_cases=2)
            mig = auto_gate.migrate_legacy_xml_bundles(repo_root=tmp)
            self.assertEqual(mig["migrated_tickets"], 1)
            ok_mig, msgs_mig = vrg.verify_ticket_evidence_bundle("ATT-9002", repo_root=tmp, require_provenance=False)
            self.assertTrue(ok_mig, msgs_mig)

            leg_dir = os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-9002")
            os.makedirs(os.path.join(leg_dir, "junit"), exist_ok=True)
            with open(os.path.join(leg_dir, "junit", "TEST-Leftover.xml"), "w", encoding="utf-8") as xf:
                xf.write("<testsuite/>")
            ok_left, msgs_left = vrg.verify_ticket_evidence_bundle("ATT-9002", repo_root=tmp, require_provenance=False)
            self.assertFalse(ok_left)
            self.assertTrue(any("must not contain raw junit/*.xml" in m for m in msgs_left), msgs_left)


    def test_scenario_85_att_9517_weekly_qa_sample_and_post_cutoff_role_guard(self):
        """ATT-9517: verify_qa_audits validates weekly_qa_*.md provenance and rejects post-2026-11-30 agent2 sprint audits."""
        with tempfile.TemporaryDirectory() as tmpdir:
            audits_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(audits_dir, exist_ok=True)

            # 1. Valid weekly QA sample report passes
            weekly_path = os.path.join(audits_dir, "weekly_qa_2026_KW48.md")
            with open(weekly_path, "w", encoding="utf-8") as f:
                f.write(
                    "# Weekly Second-Vendor QA Sample — 2026-KW48\n\n"
                    "| Field | Value |\n|---|---|\n"
                    "| **Vendor** | Anthropic |\n"
                    "| **Model** | `claude-sonnet-5-5-high` |\n"
                    "| **Attestation** | `planModel == MODEL_PLACEHOLDER_M405` |\n"
                    "| **Date** | 2026-11-29 |\n"
                    "| **Week** | 2026-KW48 |\n\n"
                    "Sampled `ATT-9817` (PASS) and `ATT-9819` (FINDING).\n"
                )
            ok_w, msgs_w = verify_qa_audits(sprint_name=None, repo_root=tmpdir)
            self.assertTrue(ok_w, msgs_w)

            # 2. Weekly QA sample missing Vendor/Model fails
            with open(weekly_path, "w", encoding="utf-8") as f:
                f.write("# Weekly QA Sample\nDate: 2026-11-29\n2026-KW48\nATT-9817 ATT-9819 PASS\n")
            ok_w_bad, msgs_w_bad = verify_qa_audits(sprint_name=None, repo_root=tmpdir)
            self.assertFalse(ok_w_bad)
            self.assertTrue(any("Vendor and Model" in m for m in msgs_w_bad), msgs_w_bad)

            # Restore valid weekly file
            with open(weekly_path, "w", encoding="utf-8") as f:
                f.write(
                    "# Weekly Second-Vendor QA Sample — 2026-KW48\n\n"
                    "**Vendor**: Anthropic\n**Model**: claude-sonnet-5-5-high\n"
                    "planModel verified\n2026-11-29 2026-KW48 ATT-9817 ATT-9819 PASS\n"
                )

            # 3. Post-2026-11-30 sprint audit using agent2 or hard-coded independence claim is rejected
            new_sprint = os.path.join(audits_dir, "sprint_2026-11-30_01_früh.md")
            with open(new_sprint, "w", encoding="utf-8") as f:
                f.write(
                    "# Sprint QA Process-Compliance Audit\n"
                    "**Auditor Role**: `agent2`\n"
                    "**Overall Process Verdict**: **COMPLIANT**\n"
                    "| ATT-9517 | QA | COMPLIANT |\n| ATT-9524 | Plan | COMPLIANT |\n"
                    "### Ticket: ATT-9517\n* **Process Verdict**: **COMPLIANT**\n"
                    "### Ticket: ATT-9524\n* **Process Verdict**: **COMPLIANT**\n"
                )
            ok_a2, msgs_a2 = verify_qa_audits(sprint_name="sprint/2026-11-30_01_Früh", repo_root=tmpdir)
            self.assertFalse(ok_a2)
            self.assertTrue(any("prohibited post-ATT-9517" in m for m in msgs_a2), msgs_a2)

            # 4. Post-2026-11-30 sprint audit using qa + hard-coded independence text is rejected
            with open(new_sprint, "w", encoding="utf-8") as f:
                f.write(
                    "# Sprint QA Process-Compliance Audit\n"
                    "**Auditor Role**: `qa` (Quality Assurance Auditor, independent of Coordinator/Implementer)\n"
                    "**Overall Process Verdict**: **COMPLIANT**\n"
                    "| ATT-9517 | QA | COMPLIANT |\n| ATT-9524 | Plan | COMPLIANT |\n"
                    "### Ticket: ATT-9517\n* **Process Verdict**: **COMPLIANT**\n"
                    "### Ticket: ATT-9524\n* **Process Verdict**: **COMPLIANT**\n"
                )
            ok_hc, msgs_hc = verify_qa_audits(sprint_name="sprint/2026-11-30_01_Früh", repo_root=tmpdir)
            self.assertFalse(ok_hc)
            self.assertTrue(any("hard-coded 'independent of Coordinator/Implementer'" in m for m in msgs_hc), msgs_hc)

            # 5. Post-2026-11-30 sprint audit omitting Auditor Role or using '**Auditor**: agent2' fails closed
            for bad_hdr in ("**Overall Process Verdict**: **COMPLIANT**\n", "**Auditor**: `agent2`\n**Overall Process Verdict**: **COMPLIANT**\n"):
                with open(new_sprint, "w", encoding="utf-8") as f:
                    f.write(
                        "# Sprint QA Process-Compliance Audit\n"
                        + bad_hdr
                        + "| ATT-9517 | QA | COMPLIANT |\n| ATT-9524 | Plan | COMPLIANT |\n"
                        "### Ticket: ATT-9517\n* **Process Verdict**: **COMPLIANT**\n"
                        "### Ticket: ATT-9524\n* **Process Verdict**: **COMPLIANT**\n"
                    )
                ok_miss, msgs_miss = verify_qa_audits(sprint_name="sprint/2026-11-30_01_Früh", repo_root=tmpdir)
                self.assertFalse(ok_miss, bad_hdr)
                self.assertTrue(any("missing required '**Auditor Role**: `qa`' header" in m for m in msgs_miss), msgs_miss)

            # 6. Post-2026-11-30 sprint audit using qa + controlled provenance passes
            with open(new_sprint, "w", encoding="utf-8") as f:
                f.write(
                    "# Sprint QA Process-Compliance Audit\n"
                    "**Auditor Role**: `qa`\n"
                    "**Account Provisioning**: Provisional fallback credential\n"
                    "**Overall Process Verdict**: **COMPLIANT**\n"
                    "| ATT-9517 | QA | COMPLIANT |\n| ATT-9524 | Plan | COMPLIANT |\n"
                    "### Ticket: ATT-9517\n* **Process Verdict**: **COMPLIANT**\n"
                    "### Ticket: ATT-9524\n* **Process Verdict**: **COMPLIANT**\n"
                )
            ok_qa, msgs_qa = verify_qa_audits(sprint_name=None, repo_root=tmpdir)
            self.assertTrue(ok_qa, msgs_qa)

    def test_scenario_86_att_10437_verify_qa_audits_exempts_post_hoc_rereview_queue(self):
        """ATT-10437: verify_qa_audits exempts post_hoc_claude_rereview_queue.md and non-audit files while strictly auditing sprint_*.md and weekly_qa_*.md."""
        with tempfile.TemporaryDirectory() as tmpdir:
            audits_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(audits_dir, exist_ok=True)

            queue_path = os.path.join(audits_dir, "post_hoc_claude_rereview_queue.md")
            with open(queue_path, "w", encoding="utf-8") as f:
                f.write("# Post-Hoc Anthropic Claude Stage 6 Re-Review Queue\n\n| ATT-9939 | PENDING |\n")

            # 1. Fail closed when only auxiliary ledger exists (zero sprint_*.md / weekly_qa_*.md)
            ok_only_q, errs_only_q = verify_qa_audits(sprint_name=None, repo_root=tmpdir)
            self.assertFalse(ok_only_q)
            self.assertTrue(any("No sprint QA process-compliance audit files" in m for m in errs_only_q), errs_only_q)

            # 2. Valid sprint_*.md + weekly_qa_*.md pass alongside post_hoc_claude_rereview_queue.md and auxiliary *.md
            sprint_path = os.path.join(audits_dir, "sprint_2026-12-10_02_spät.md")
            with open(sprint_path, "w", encoding="utf-8") as f:
                f.write(
                    "# Sprint QA Process-Compliance Audit\n"
                    "**Auditor Role**: `qa`\n"
                    "**Overall Process Verdict**: **COMPLIANT**\n"
                    "| ATT-10359 | Sensor | COMPLIANT |\n| ATT-10105 | Stage 6 | COMPLIANT |\n"
                    "### Ticket: ATT-10359\n* **Process Verdict**: **COMPLIANT**\n"
                    "### Ticket: ATT-10105\n* **Process Verdict**: **COMPLIANT**\n"
                )
            weekly_path = os.path.join(audits_dir, "weekly_qa_2026_KW49.md")
            with open(weekly_path, "w", encoding="utf-8") as f:
                f.write(
                    "# Weekly Second-Vendor QA Sample — 2026-KW49\n\n"
                    "**Vendor**: Anthropic\n**Model**: claude-opus-5-5-high\n"
                    "planModel verified\n2026-12-05 2026-KW49 ATT-9939 ATT-9515 PASS\n"
                )
            aux_path = os.path.join(audits_dir, "notes.md")
            with open(aux_path, "w", encoding="utf-8") as f:
                f.write("# Auxiliary QA Notes\nNot a sprint compliance report.\n")

            ok_mix, msgs_mix = verify_qa_audits(sprint_name=None, repo_root=tmpdir)
            self.assertTrue(ok_mix, msgs_mix)
            self.assertTrue(any("Verified 2 sprint QA process-compliance audit record(s)" in m for m in msgs_mix), msgs_mix)

            # 3. Malformed sprint_*.md is still strictly rejected even when auxiliary files exist
            bad_sprint = os.path.join(audits_dir, "sprint_2026-12-11_01_früh.md")
            with open(bad_sprint, "w", encoding="utf-8") as f:
                f.write("# Malformed sprint audit without verdict\n")
            ok_bad, errs_bad = verify_qa_audits(sprint_name=None, repo_root=tmpdir)
            self.assertFalse(ok_bad)
            self.assertTrue(any("no recognized compliance verdicts" in m for m in errs_bad), errs_bad)

        # 4. Live repository check passes with post_hoc_claude_rereview_queue.md present
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        ok_live, msgs_live = verify_qa_audits(sprint_name=None, repo_root=repo_root)
        self.assertTrue(ok_live, msgs_live)


class TestMethodLevelTstLinkageAndBaselineBinding(unittest.TestCase):
    """ATT-9515 / Finding C-01: Method-level TST linkage, doc-lint exclusion, and passing baseline binding."""

    def test_kotlin_and_java_tst_annotation_and_method_name_linkage_accepted(self):
        """AC 1 & AC 5: @Tst(...) annotations and canonical method names link strictly to their method."""
        from tools.verify_requirement_governance import (
            extract_method_level_tst_details,
            extract_method_level_tst_links,
            tst,
        )

        # Verify Python @tst decorator preserves runtime metadata
        @tst("TST-PRO-099", "TST-PRO-100")
        def _sample():
            return 42

        self.assertEqual(_sample(), 42)
        self.assertEqual(_sample.__tst_ids__, ("TST-PRO-099", "TST-PRO-100"))

        sources = {
            "app/src/test/java/com/example/SampleTrackerTest.kt": (
                "package com.example\n"
                "import org.junit.Test\n"
                "import com.atrainingtracker.trainingtracker.testing.Tst\n"
                "class SampleTrackerTest {\n"
                '    private val rawStr = """name="foo""""\n'
                "    @Test\n"
                '    @Tst("TST-TRK-001")\n'
                "    fun testSingleAnnotation() {}\n"
                "    @Tst(\"TST-TRK-002\", \"TST-TRK-003.1\")\n"
                "    @Test\n"
                "    fun testMultiAnnotation() {}\n"
                "    @Tst(\n"
                '        ids = ["TST-TRK-004"]\n'
                "    )\n"
                "    @Test\n"
                "    internal suspend fun testNamedIdsArg() {}\n"
                "    @Test\n"
                "    fun testMethodNameMulti_TST_TRK_005_TST_TRK_006() {}\n"
                "    @Test\n"
                "    fun `backtick verifies TST-TRK-007 edge case`() {}\n"
                "}\n"
            ),
            "app/src/test/java/com/example/JavaSampleTest.java": (
                "package com.example;\n"
                "public class JavaSampleTest {\n"
                '    @Tst(ids = {"TST-DAT-010"})\n'
                "    @Test\n"
                "    public void testJavaAnnotated() {}\n"
                "    @Test\n"
                "    public void testJavaNamed_TST_DAT_011() {}\n"
                "}\n"
            ),
        }

        links = extract_method_level_tst_links(test_sources=sources)
        self.assertEqual(
            links[("app/src/test/java/com/example/SampleTrackerTest.kt", "com.example.SampleTrackerTest", "testSingleAnnotation")],
            {"TST-TRK-001"},
        )
        self.assertEqual(
            links[("app/src/test/java/com/example/SampleTrackerTest.kt", "com.example.SampleTrackerTest", "testMultiAnnotation")],
            {"TST-TRK-002", "TST-TRK-003"},
        )
        self.assertEqual(
            links[("app/src/test/java/com/example/SampleTrackerTest.kt", "com.example.SampleTrackerTest", "testNamedIdsArg")],
            {"TST-TRK-004"},
        )
        self.assertEqual(
            links[("app/src/test/java/com/example/SampleTrackerTest.kt", "com.example.SampleTrackerTest", "testMethodNameMulti_TST_TRK_005_TST_TRK_006")],
            {"TST-TRK-005", "TST-TRK-006"},
        )
        self.assertEqual(
            links[("app/src/test/java/com/example/SampleTrackerTest.kt", "com.example.SampleTrackerTest", "backtick verifies TST-TRK-007 edge case")],
            {"TST-TRK-007"},
        )
        self.assertEqual(
            links[("app/src/test/java/com/example/JavaSampleTest.java", "com.example.JavaSampleTest", "testJavaAnnotated")],
            {"TST-DAT-010"},
        )
        self.assertEqual(
            links[("app/src/test/java/com/example/JavaSampleTest.java", "com.example.JavaSampleTest", "testJavaNamed_TST_DAT_011")],
            {"TST-DAT-011"},
        )

        details = extract_method_level_tst_details(test_sources=sources)
        self.assertEqual(details["by_tst"]["TST-TRK-001"][0]["link_kind"], "annotation")
        self.assertEqual(details["by_tst"]["TST-TRK-005"][0]["link_kind"], "method_name")

    def test_python_tst_decorator_and_method_name_linkage_accepted(self):
        """AC 1 & AC 5: Python @tst(...) decorator and def test_*_tst_* method names pass."""
        from tools.verify_requirement_governance import extract_method_level_tst_links

        sources = {
            "tools/test_custom_sim.py": (
                "import unittest\n"
                "from tools.verify_requirement_governance import tst\n"
                "class CustomSimTest(unittest.TestCase):\n"
                '    @tst("TST-SIM-001", "TST-PRO-201.1")\n'
                "    def test_radar_packet(self):\n"
                "        pass\n"
                "    def test_watchdog_tst_sim_002(self):\n"
                "        pass\n"
            )
        }
        links = extract_method_level_tst_links(test_sources=sources)
        self.assertEqual(
            links[("tools/test_custom_sim.py", "test_custom_sim.CustomSimTest", "test_radar_packet")],
            {"TST-SIM-001", "TST-PRO-201"},
        )
        self.assertEqual(
            links[("tools/test_custom_sim.py", "test_custom_sim.CustomSimTest", "test_watchdog_tst_sim_002")],
            {"TST-SIM-002"},
        )

    def test_comment_only_kdoc_linked_specs_and_class_level_tags_strictly_rejected(self):
        """AC 1 & AC 5: Comments, KDoc, '// Linked test specs:', class-level @Tst, and body strings are REJECTED."""
        from tools.verify_requirement_governance import (
            extract_method_level_tst_links,
            extract_test_code_tags,
        )

        sources = {
            "app/src/test/java/com/example/CommentOnlyTest.kt": (
                "package com.example\n"
                "// Linked test specs: TST-TRK-901, TST-TRK-902\n"
                "/**\n"
                " * Class KDoc referencing TST-TRK-903\n"
                " */\n"
                '@Tst("TST-TRK-904")\n'
                "class CommentOnlyTest {\n"
                "    /**\n"
                "     * TST-TRK-905: Method KDoc comment only\n"
                "     */\n"
                "    // @Tst(\"TST-TRK-906\")\n"
                "    /* @Tst(\"TST-TRK-907\") */\n"
                "    @Test\n"
                "    fun testWithoutRealLink() {\n"
                '        val fixture = "TST-TRK-908"\n'
                "    }\n"
                "}\n"
            ),
            "tools/test_comment_only.py": (
                '"""Module docstring mentioning TST-PRO-901"""\n'
                "# Linked test specs: TST-PRO-902\n"
                "import unittest\n"
                "class CommentOnlyPyTest(unittest.TestCase):\n"
                '    """Class docstring mentioning TST-PRO-903"""\n'
                "    # @tst('TST-PRO-904')\n"
                "    def test_no_real_link(self):\n"
                '        """Method docstring mentioning TST-PRO-905"""\n'
                '        x = "TST-PRO-906"\n'
            ),
        }

        links = extract_method_level_tst_links(test_sources=sources)
        self.assertEqual(links, {}, f"Expected 0 method-level links from comment-only sources, got: {links}")
        tags = extract_test_code_tags(test_sources=sources)
        self.assertEqual(tags, {}, f"extract_test_code_tags must reject comment-only tags, got: {tags}")

    def test_doc_lint_contract_tests_allowed_for_pro_but_rejected_for_sw_tsts(self):
        """AC 3 & AC 5: Doc-lint contract tests verify TST-PRO-* only and are rejected for SW TST-*."""
        from tools.verify_requirement_governance import (
            extract_method_level_tst_details,
            is_doc_lint_contract_test,
        )

        self.assertTrue(is_doc_lint_contract_test("AspiceSweAuditContractTest.kt"))
        self.assertTrue(is_doc_lint_contract_test("SystemArchitectureDesignContractTest.kt"))
        self.assertTrue(is_doc_lint_contract_test("SystemVerificationContractTest.kt"))
        self.assertTrue(is_doc_lint_contract_test("ThemeColorCentralizationAuditTest.kt"))
        self.assertTrue(is_doc_lint_contract_test("DeadCodeEliminationContractTest.kt"))
        self.assertFalse(is_doc_lint_contract_test("MeasuredNfrBenchmarkTest.kt"))
        self.assertFalse(is_doc_lint_contract_test("TrackerServiceTest.kt"))

        sources = {
            "app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemArchitectureDesignContractTest.kt": (
                "package com.atrainingtracker.trainingtracker.build\n"
                "class SystemArchitectureDesignContractTest {\n"
                '    @Test @Tst("TST-PRO-120") fun testProcessSpec() {}\n'
                '    @Test @Tst("TST-TRK-001") fun testBehavioralSwSpecShouldBeRejected() {}\n'
                "}\n"
            ),
            "app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt": (
                "package com.atrainingtracker.trainingtracker.build\n"
                "class AspiceSweAuditContractTest {\n"
                '    @Test @Tst("TST-PRO-101") fun testAspiceProcess() {}\n'
                '    @Test @Tst("TST-UI-108") fun testUiBehaviorExcluded() {}\n'
                "}\n"
            ),
        }

        details = extract_method_level_tst_details(test_sources=sources, exclude_doc_lint_for_sw=True)
        self.assertIn("TST-PRO-120", details["by_tst"])
        self.assertIn("TST-PRO-101", details["by_tst"])
        self.assertNotIn("TST-TRK-001", details["by_tst"])
        self.assertNotIn("TST-UI-108", details["by_tst"])
        self.assertIn("TST-TRK-001", details["doc_lint_excluded"])
        self.assertIn("TST-UI-108", details["doc_lint_excluded"])

        # Passing JUnit XML for doc-lint contract test must STILL NOT verify behavioral SW TST-TRK-001
        results = {
            "testcases": [
                {
                    "source": "TEST-SystemArchitectureDesignContractTest.xml",
                    "classname": "com.atrainingtracker.trainingtracker.build.SystemArchitectureDesignContractTest",
                    "name": "testProcessSpec",
                    "time": 0.01,
                    "status": "PASS",
                    "message": "",
                    "tst_ids": [],
                },
                {
                    "source": "TEST-SystemArchitectureDesignContractTest.xml",
                    "classname": "com.atrainingtracker.trainingtracker.build.SystemArchitectureDesignContractTest",
                    "name": "testBehavioralSwSpecShouldBeRejected",
                    "time": 0.01,
                    "status": "PASS",
                    "message": "",
                    "tst_ids": [],
                },
            ],
            "summary": {"total": 2, "passed": 2, "failures": 0, "errors": 0, "skipped": 0, "time": 0.02},
            "by_tst": {},
        }
        ok_pro, _ = has_verified_test_evidence(
            "TST-PRO-120",
            test_results=results,
            method_links=details["by_method"],
        )
        ok_sw, reason_sw = has_verified_test_evidence(
            "TST-TRK-001",
            test_results=results,
            method_links=details["by_method"],
        )
        self.assertTrue(ok_pro, "Doc-lint test must be accepted for TST-PRO-*")
        self.assertFalse(ok_sw, f"Doc-lint test must be rejected for behavioral SW TST-TRK-001: {reason_sw}")

    def test_correlate_test_results_strictly_per_method_eliminates_class_inflation(self):
        """AC 4 & AC 5: Per-method correlation reports exact 1:1 NFR and 4-of-17 INT-009 counts (no class inflation)."""
        from tools.verify_requirement_governance import extract_method_level_tst_links

        nfr_methods = "\n".join(
            f'    @Test @Tst("TST-NFR-{idx:03d}") fun testNfr{idx:03d}() {{}}'
            for idx in (1, 2, 3, 5, 7, 8, 9, 10, 11, 13, 14)
        )
        int_methods = "\n".join(
            [f'    @Test @Tst("TST-INT-009.{k}") fun testInt009Part{k}() {{}}' for k in range(1, 5)]
            + [f"    @Test fun testOtherUiFlow{k}() {{}}" for k in range(1, 14)]
        )
        sources = {
            "app/src/test/java/com/atrainingtracker/trainingtracker/build/MeasuredNfrBenchmarkTest.kt": (
                "package com.atrainingtracker.trainingtracker.build\n"
                "// Linked test specs: TST-NFR-099\n"
                "class MeasuredNfrBenchmarkTest {\n"
                + nfr_methods
                + "\n}\n"
            ),
            "app/src/test/java/com/atrainingtracker/trainingtracker/integration/UiPresentationIntegrationTest.kt": (
                "package com.atrainingtracker.trainingtracker.integration\n"
                "class UiPresentationIntegrationTest {\n"
                + int_methods
                + "\n}\n"
            ),
        }
        method_links = extract_method_level_tst_links(test_sources=sources)
        testcases = [
            {
                "source": "TEST-MeasuredNfrBenchmarkTest.xml",
                "classname": "com.atrainingtracker.trainingtracker.build.MeasuredNfrBenchmarkTest",
                "name": f"testNfr{idx:03d}",
                "time": 0.1,
                "status": "PASS",
                "message": "",
                "tst_ids": [],
            }
            for idx in (1, 2, 3, 5, 7, 8, 9, 10, 11, 13, 14)
        ] + [
            {
                "source": "TEST-UiPresentationIntegrationTest.xml",
                "classname": "com.atrainingtracker.trainingtracker.integration.UiPresentationIntegrationTest",
                "name": f"testInt009Part{k}",
                "time": 0.1,
                "status": "PASS",
                "message": "",
                "tst_ids": [],
            }
            for k in range(1, 5)
        ] + [
            {
                "source": "TEST-UiPresentationIntegrationTest.xml",
                "classname": "com.atrainingtracker.trainingtracker.integration.UiPresentationIntegrationTest",
                "name": f"testOtherUiFlow{k}",
                "time": 0.1,
                "status": "PASS",
                "message": "",
                "tst_ids": [],
            }
            for k in range(1, 14)
        ]
        results = {"testcases": testcases, "summary": {"total": len(testcases), "passed": len(testcases)}, "by_tst": {}}
        correlate_test_results_to_tsts(results, method_links=method_links)

        self.assertEqual(results["correlation_mode"], "method_level")
        for idx in (1, 2, 3, 5, 7, 8, 9, 10, 11, 13, 14):
            tid = f"TST-NFR-{idx:03d}"
            self.assertEqual(
                len(results["by_tst"][tid]["passing_cases"]),
                1,
                f"{tid} must report exactly 1 passing case (not inflated to 11)",
            )
        self.assertEqual(
            len(results["by_tst"]["TST-INT-009"]["passing_cases"]),
            4,
            "TST-INT-009 must report exactly 4 real passing cases (not inflated to 17)",
        )
        self.assertNotIn("TST-NFR-099", results["by_tst"])

    def test_has_verified_test_evidence_requires_passing_baseline_result(self):
        """AC 2 & AC 5: Failed, skipped, or unexecuted linked methods do NOT satisfy [Verified]."""
        method_links = {
            ("app/src/test/java/com/example/FooTest.kt", "com.example.FooTest", "testPass"): {"TST-TRK-101"},
            ("app/src/test/java/com/example/FooTest.kt", "com.example.FooTest", "testFail"): {"TST-TRK-102"},
            ("app/src/test/java/com/example/FooTest.kt", "com.example.FooTest", "testSkip"): {"TST-TRK-103"},
            ("app/src/test/java/com/example/FooTest.kt", "com.example.FooTest", "testMissing"): {"TST-TRK-104"},
        }
        results = {
            "testcases": [
                {"source": "x.xml", "classname": "com.example.FooTest", "name": "testPass", "time": 0.1, "status": "PASS", "message": "", "tst_ids": []},
                {"source": "x.xml", "classname": "com.example.FooTest", "name": "testFail", "time": 0.1, "status": "FAIL", "message": "boom", "tst_ids": []},
                {"source": "x.xml", "classname": "com.example.FooTest", "name": "testSkip", "time": 0.0, "status": "SKIPPED", "message": "ignored", "tst_ids": []},
            ],
            "summary": {"total": 3, "passed": 1, "failures": 1, "errors": 0, "skipped": 1, "time": 0.2},
            "by_tst": {},
        }
        ok_pass, _ = has_verified_test_evidence("TST-TRK-101", test_results=results, method_links=method_links)
        ok_fail, _ = has_verified_test_evidence("TST-TRK-102", test_results=results, method_links=method_links)
        ok_skip, reason_skip = has_verified_test_evidence("TST-TRK-103", test_results=results, method_links=method_links)
        ok_miss, reason_miss = has_verified_test_evidence("TST-TRK-104", test_results=results, method_links=method_links)

        self.assertTrue(ok_pass)
        self.assertFalse(ok_fail)
        self.assertFalse(ok_skip, f"SKIPPED method must not satisfy [Verified]: {reason_skip}")
        self.assertFalse(ok_miss, f"Unexecuted method must not satisfy [Verified]: {reason_miss}")

    def test_diff_modified_verified_tst_rejects_ratchet_bypass_post_att_9515(self):
        """AC 2: Modifying or adding a [Verified] TST in diff without method-level linkage hard-fails even if ratcheted."""
        synthetic_tsts = {
            "docs/tests/tst_demo.md": "### TST-TRK-777: Legacy Comment Only [Verified]\n- **Requirements**: `REQ-TRK-777`\n"
        }
        diff_text = (
            "diff --git a/docs/tests/tst_demo.md b/docs/tests/tst_demo.md\n"
            "+++ b/docs/tests/tst_demo.md\n"
            "@@ -1,2 +1,2 @@\n"
            "+### TST-TRK-777: Legacy Comment Only [Verified]\n"
        )
        with tempfile.TemporaryDirectory() as tmpdir:
            ok, diag = verify_verified_test_evidence(
                repo_root=tmpdir,
                test_results={"testcases": [], "summary": {}, "by_tst": {}},
                code_tags={},
                baseline_allowlist=frozenset({"TST-TRK-777"}),
                tst_shards=synthetic_tsts,
                diff_text=diff_text,
            )
        self.assertFalse(ok, f"Diff-modified [Verified] TST without method-level link must hard-fail: {diag}")
        self.assertTrue(any("ratchet exemption prohibited" in m for m in diag), diag)

    def test_live_measured_nfr_benchmark_has_11_distinct_method_links(self):
        """AC 4: Live MeasuredNfrBenchmarkTest.kt binds all 11 Group A NFRs 1:1 via @Tst(...)."""
        from tools.verify_requirement_governance import extract_method_level_tst_links

        nfr_path = os.path.join(
            os.path.dirname(__file__),
            "..",
            "app/src/test/java/com/atrainingtracker/trainingtracker/build/MeasuredNfrBenchmarkTest.kt",
        )
        with open(nfr_path, "r", encoding="utf-8") as fh:
            content = fh.read()
        links = extract_method_level_tst_links(
            test_sources={"app/src/test/java/com/atrainingtracker/trainingtracker/build/MeasuredNfrBenchmarkTest.kt": content}
        )
        self.assertEqual(len(links), 11, f"Expected 11 annotated NFR methods, got {len(links)}: {links}")
        all_ids = set()
        for tids in links.values():
            self.assertEqual(len(tids), 1, f"Each NFR benchmark method must map 1:1 to its TST, got {tids}")
            all_ids.update(tids)
        expected = {f"TST-NFR-{i:03d}" for i in (1, 2, 3, 5, 7, 8, 9, 10, 11, 13, 14)}
        self.assertEqual(all_ids, expected)

    def test_bounce1_fqn_tst_annotation_and_python_doc_lint_contract_exclusion(self):
        """ATT-9515 Bounce 1 (Defects 3 & 4): FQN @...Tst(...) works and test_doc_and_system_contracts.py is doc-lint."""
        from tools.verify_requirement_governance import (
            extract_method_level_tst_details,
            extract_method_level_tst_links,
            is_doc_lint_contract_test,
        )

        self.assertTrue(is_doc_lint_contract_test("tools/test_doc_and_system_contracts.py"))
        sources = {
            "app/src/test/java/com/example/FqnAnnotatedTest.kt": (
                "package com.example\n"
                "class FqnAnnotatedTest {\n"
                "    @org.junit.Test\n"
                '    @com.atrainingtracker.trainingtracker.testing.Tst("TST-TRK-555")\n'
                "    fun testFullyQualifiedAnnotation() {}\n"
                "}\n"
            ),
            "tools/test_doc_and_system_contracts.py": (
                "import unittest\n"
                "class DocContractsTest(unittest.TestCase):\n"
                '    @tst("TST-PRO-130")\n'
                "    def test_process_doc(self):\n"
                "        pass\n"
                '    @tst("TST-STR-001")\n'
                "    def test_sw_doc_must_be_excluded(self):\n"
                "        pass\n"
            ),
        }
        links = extract_method_level_tst_links(test_sources=sources)
        self.assertEqual(
            links[("app/src/test/java/com/example/FqnAnnotatedTest.kt", "com.example.FqnAnnotatedTest", "testFullyQualifiedAnnotation")],
            {"TST-TRK-555"},
        )
        details = extract_method_level_tst_details(test_sources=sources, exclude_doc_lint_for_sw=True)
        self.assertIn("TST-PRO-130", details["by_tst"])
        self.assertNotIn("TST-STR-001", details["by_tst"])
        self.assertIn("TST-STR-001", details["doc_lint_excluded"])

    def test_bounce1_cli_check_verified_evidence_rejects_missing_and_overlays_partial_xml(self):
        """ATT-9515 Bounce 1 (Defect 2): CLI --check-verified-evidence --test-results-dir rejects unexecuted method-linked TSTs and partial live XMLs overlay onto archived baseline."""
        with tempfile.TemporaryDirectory() as tmpdir:
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            test_pkg = os.path.join(tmpdir, "app", "src", "test", "java", "com", "example")
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            live_dir = os.path.join(tmpdir, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(tst_dir, exist_ok=True)
            os.makedirs(test_pkg, exist_ok=True)
            os.makedirs(ev_dir, exist_ok=True)
            os.makedirs(live_dir, exist_ok=True)

            with open(os.path.join(tst_dir, "tst_demo.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### TST-TRK-801: Executed Test [Verified]\n- **Requirements**: `REQ-TRK-801`\n\n"
                    "### TST-TRK-802: Unexecuted Method-Linked Test [Verified]\n- **Requirements**: `REQ-TRK-802`\n"
                )
            with open(os.path.join(test_pkg, "DemoSuiteTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example\n"
                    "class DemoSuiteTest {\n"
                    '    @Test @Tst("TST-TRK-801") fun testExecuted() {}\n'
                    '    @Test @Tst("TST-TRK-802") fun testNotExecutedInXml() {}\n'
                    "}\n"
                )
            # Live JUnit XML only runs testExecuted (missing testNotExecutedInXml)
            with open(os.path.join(live_dir, "TEST-com.example.DemoSuiteTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.DemoSuiteTest" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                    '<testcase classname="com.example.DemoSuiteTest" name="testExecuted" time="0.1"/>'
                    "</testsuite>"
                )

            # 1. Explicit CLI --check-verified-evidence --test-results-dir MUST reject TST-TRK-802 (missing from XML)
            buf_out = io.StringIO()
            buf_err = io.StringIO()
            with contextlib.redirect_stdout(buf_out), contextlib.redirect_stderr(buf_err):
                with self.assertRaises(SystemExit) as cm:
                    governance_cli_main([
                        "--repo-root", tmpdir,
                        "--check-verified-evidence",
                        "--test-results-dir", live_dir,
                    ])
            self.assertEqual(cm.exception.code, 1, f"Expected exit 1 for unexecuted TST-TRK-802; out={buf_out.getvalue()}")
            self.assertIn("TST-TRK-802", buf_err.getvalue())

            # 2. Overlay test: archived weekly JSON has testNotExecutedInXml passing, while live XML only ran testExecuted
            with open(os.path.join(ev_dir, "weekly_2026_KW49.json"), "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "target": "weekly_2026_KW49",
                        "commit": "abcdef123456",
                        "correlation_mode": "method_level",
                        "unit_tests": {"total": 2, "passed": 2, "failures": 0, "errors": 0, "skipped": 0},
                        "passed_methods": {
                            "com.example.DemoSuiteTest": ["testExecuted", "testNotExecutedInXml"]
                        },
                        "tst_results": {},
                    },
                    f,
                )
            ok_overlay, diag_overlay = verify_verified_test_evidence(repo_root=tmpdir)
            self.assertTrue(ok_overlay, f"Partial live XML must overlay onto archived baseline without erasing TST-TRK-802: {diag_overlay}")
            self.assertTrue(any("2/2 [100.0%] method-level linked [2 passing in baseline" in d for d in diag_overlay), diag_overlay)

            # 3. Live failure MUST override archived PASS for the same method
            with open(os.path.join(live_dir, "TEST-com.example.DemoSuiteTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.DemoSuiteTest" tests="1" failures="1" errors="0" skipped="0" time="0.1">'
                    '<testcase classname="com.example.DemoSuiteTest" name="testExecuted" time="0.1">'
                    '<failure message="Live regression">boom</failure>'
                    "</testcase>"
                    "</testsuite>"
                )
            ok_live_fail, diag_live_fail = verify_verified_test_evidence(repo_root=tmpdir)
            self.assertFalse(ok_live_fail, f"Live failure must override archived PASS: {diag_live_fail}")
            self.assertTrue(any("TST-TRK-801" in d and "Live regression" in d for d in diag_live_fail), diag_live_fail)

    def test_bounce2_post_kw49_new_android_class_passes_while_executed_class_and_same_commit_fail(self):
        """ATT-9515 Bounce 2 (Defect 1): Brand-new post-KW49 app/src/test class passes in clean worktree,
        while unexecuted @Tst in an executed class, same-commit baseline, or diff-modified with live XML STILL FAIL."""
        import subprocess

        with tempfile.TemporaryDirectory() as tmpdir:
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            test_pkg = os.path.join(tmpdir, "app", "src", "test", "java", "com", "example")
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            live_dir = os.path.join(tmpdir, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(tst_dir, exist_ok=True)
            os.makedirs(test_pkg, exist_ok=True)
            os.makedirs(ev_dir, exist_ok=True)

            # Initialize a real git repo in tmpdir so HEAD commit comparison is tested end-to-end
            subprocess.run(["git", "init", "-q"], cwd=tmpdir, check=True)
            subprocess.run(["git", "config", "user.email", "test@example.com"], cwd=tmpdir, check=True)
            subprocess.run(["git", "config", "user.name", "Test User"], cwd=tmpdir, check=True)

            with open(os.path.join(tst_dir, "tst_demo.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### TST-TRK-901: Existing KW49 Feature [Verified]\n- **Requirements**: `REQ-TRK-901`\n\n"
                    "### TST-TRK-999: Newly Merged Post-KW49 Feature [Verified]\n- **Requirements**: `REQ-TRK-999`\n"
                )
            with open(os.path.join(test_pkg, "ExistingTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example\n"
                    "class ExistingTest {\n"
                    '    @Test @Tst("TST-TRK-901") fun testOld() {}\n'
                    "}\n"
                )
            with open(os.path.join(test_pkg, "NewFeatureTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example\n"
                    "class NewFeatureTest {\n"
                    '    @Test @Tst("TST-TRK-999") fun testNewPostKw49() {}\n'
                    "}\n"
                )

            subprocess.run(["git", "add", "."], cwd=tmpdir, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "post-kw49 commit"], cwd=tmpdir, check=True)
            head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir).decode("utf-8").strip()

            kw49_path = os.path.join(ev_dir, "weekly_2026_KW49.json")
            with open(kw49_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "target": "weekly_2026_KW49",
                        "commit": "0000000aaaaaaa1111111",  # Earlier KW49 commit != HEAD
                        "correlation_mode": "method_level",
                        "unit_tests": {"total": 1, "passed": 1, "failures": 0, "errors": 0, "skipped": 0},
                        "passed_methods": {
                            "com.example.ExistingTest": ["testOld"],
                        },
                        "tst_results": {},
                    },
                    f,
                )

            # (a1) Unrelated ticket in clean worktree: NewFeatureTest is NOT in KW49 executed_classes -> PASS
            ok_new_cls, diag_new_cls = verify_verified_test_evidence(repo_root=tmpdir, diff_text="")
            self.assertTrue(
                ok_new_cls,
                f"Brand-new post-KW49 app/src/test class must not deadlock unrelated tickets: {diag_new_cls}",
            )
            self.assertTrue(any("1 passing in baseline, 1 pending baseline rerun" in d for d in diag_new_cls), diag_new_cls)

            # (a2) Same-commit baseline (baseline commit == HEAD): unexecuted NewFeatureTest MUST FAIL
            with open(kw49_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "target": "weekly_2026_KW49",
                        "commit": head_sha,
                        "correlation_mode": "method_level",
                        "unit_tests": {"total": 1, "passed": 1, "failures": 0, "errors": 0, "skipped": 0},
                        "passed_methods": {
                            "com.example.ExistingTest": ["testOld"],
                        },
                        "tst_results": {},
                    },
                    f,
                )
            ok_same_commit, diag_same_commit = verify_verified_test_evidence(repo_root=tmpdir, diff_text="")
            self.assertFalse(
                ok_same_commit,
                f"Same-commit KW49 baseline must strictly reject unexecuted TST-TRK-999: {diag_same_commit}",
            )
            self.assertTrue(any("TST-TRK-999" in d for d in diag_same_commit), diag_same_commit)

            # Restore older KW49 commit (!= HEAD) for (a3) & (a4)
            with open(kw49_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "target": "weekly_2026_KW49",
                        "commit": "0000000aaaaaaa1111111",
                        "correlation_mode": "method_level",
                        "unit_tests": {"total": 1, "passed": 1, "failures": 0, "errors": 0, "skipped": 0},
                        "passed_methods": {
                            "com.example.ExistingTest": ["testOld"],
                        },
                        "tst_results": {},
                    },
                    f,
                )

            # (a3) Diff-modified app/src/test TST with live Gradle XMLs present MUST FAIL if not executed
            os.makedirs(live_dir, exist_ok=True)
            with open(os.path.join(live_dir, "TEST-com.example.ExistingTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.ExistingTest" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                    '<testcase classname="com.example.ExistingTest" name="testOld" time="0.1"/>'
                    "</testsuite>"
                )
            diff_new_android = (
                "diff --git a/docs/tests/tst_demo.md b/docs/tests/tst_demo.md\n"
                "+++ b/docs/tests/tst_demo.md\n"
                "@@ -1,2 +1,4 @@\n"
                "+### TST-TRK-999: Newly Merged Post-KW49 Feature [Verified]\n"
            )
            ok_diff_live, diag_diff_live = verify_verified_test_evidence(
                repo_root=tmpdir,
                diff_text=diff_new_android,
            )
            self.assertFalse(
                ok_diff_live,
                f"Diff-modified app/src/test [Verified] TST must FAIL when live XMLs omit it: {diag_diff_live}",
            )
            self.assertTrue(any("TST-TRK-999" in d for d in diag_diff_live), diag_diff_live)
            os.remove(os.path.join(live_dir, "TEST-com.example.ExistingTest.xml"))

            # (a4) Unexecuted @Tst helper/method inside an ALREADY-EXECUTED KW49 class MUST FAIL
            with open(os.path.join(tst_dir, "tst_demo.md"), "a", encoding="utf-8") as f:
                f.write("\n### TST-TRK-998: Unexecuted Helper Inside Executed Class [Verified]\n- **Requirements**: `REQ-TRK-998`\n")
            with open(os.path.join(test_pkg, "ExistingTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example\n"
                    "class ExistingTest {\n"
                    '    @Test @Tst("TST-TRK-901") fun testOld() {}\n'
                    '    @Tst("TST-TRK-998") fun helperNotExecutedAsTest() {}\n'
                    "}\n"
                )
            ok_exec_cls, diag_exec_cls = verify_verified_test_evidence(repo_root=tmpdir, diff_text="")
            self.assertFalse(
                ok_exec_cls,
                f"Unexecuted @Tst inside an already-executed KW49 class MUST FAIL: {diag_exec_cls}",
            )
            self.assertTrue(any("TST-TRK-998" in d for d in diag_exec_cls), diag_exec_cls)

    def test_bounce2_python_and_android_test_verified_tsts_pass_in_warm_worktree_with_unrelated_gradle_xml(self):
        """ATT-9515 Bounce 2 (Defect 2a): Diff-modified Python @tst and androidTest @Tst [Verified] TSTs
        PASS in a warm worktree containing unrelated Android JUnit XMLs, while failing if explicitly failed/skipped or class-executed without method."""
        with tempfile.TemporaryDirectory() as tmpdir:
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            tools_dir = os.path.join(tmpdir, "tools")
            android_test_pkg = os.path.join(tmpdir, "app", "src", "androidTest", "java", "com", "example")
            live_dir = os.path.join(tmpdir, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(tst_dir, exist_ok=True)
            os.makedirs(tools_dir, exist_ok=True)
            os.makedirs(android_test_pkg, exist_ok=True)
            os.makedirs(live_dir, exist_ok=True)

            with open(os.path.join(tst_dir, "tst_process.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### TST-PRO-999: Python Tooling Gate [Verified]\n- **Requirements**: `REQ-PRO-999`\n\n"
                    "### TST-UI-999: Android Instrumented Sweep [Verified]\n- **Requirements**: `REQ-UI-999`\n"
                )
            with open(os.path.join(tools_dir, "test_custom_tool.py"), "w", encoding="utf-8") as f:
                f.write(
                    "import unittest\n"
                    "from tools.verify_requirement_governance import tst\n"
                    "class CustomToolTest(unittest.TestCase):\n"
                    '    @tst("TST-PRO-999")\n'
                    "    def test_custom_tool_gate(self):\n"
                    "        pass\n"
                )
            with open(os.path.join(android_test_pkg, "InstrumentedSweepTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example\n"
                    "class InstrumentedSweepTest {\n"
                    '    @Test @Tst("TST-UI-999") fun testSweepOnDevice() {}\n'
                    "}\n"
                )
            # Warm worktree already holds unrelated Gradle Android unit-test XMLs
            with open(os.path.join(live_dir, "TEST-com.example.UnrelatedAndroidTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.UnrelatedAndroidTest" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                    '<testcase classname="com.example.UnrelatedAndroidTest" name="testUnrelated" time="0.1"/>'
                    "</testsuite>"
                )

            diff_both = (
                "diff --git a/docs/tests/tst_process.md b/docs/tests/tst_process.md\n"
                "+++ b/docs/tests/tst_process.md\n"
                "@@ -0,0 +1,4 @@\n"
                "+### TST-PRO-999: Python Tooling Gate [Verified]\n"
                "+### TST-UI-999: Android Instrumented Sweep [Verified]\n"
            )
            ok_warm, diag_warm = verify_verified_test_evidence(repo_root=tmpdir, diff_text=diff_both)
            self.assertTrue(
                ok_warm,
                f"Python and androidTest [Verified] TSTs must PASS in warm worktree with unrelated Gradle XMLs: {diag_warm}",
            )

            # Counter-check 1: If XML executes that Python class WITHOUT test_custom_tool_gate, it MUST FAIL
            py_xml = os.path.join(live_dir, "TEST-test_custom_tool.CustomToolTest.xml")
            with open(py_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="test_custom_tool.CustomToolTest" tests="1" failures="0" errors="0" skipped="0" time="0.01">'
                    '<testcase classname="test_custom_tool.CustomToolTest" name="test_other_method" time="0.01"/>'
                    "</testsuite>"
                )
            ok_py_miss, diag_py_miss = verify_verified_test_evidence(repo_root=tmpdir, diff_text=diff_both)
            self.assertFalse(
                ok_py_miss,
                f"Executed Python class omitting linked method MUST FAIL: {diag_py_miss}",
            )
            self.assertTrue(any("TST-PRO-999" in d for d in diag_py_miss), diag_py_miss)

            # Counter-check 2: If XML reports FAIL on test_custom_tool_gate, it MUST FAIL
            with open(py_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="test_custom_tool.CustomToolTest" tests="1" failures="1" errors="0" skipped="0" time="0.01">'
                    '<testcase classname="test_custom_tool.CustomToolTest" name="test_custom_tool_gate" time="0.01">'
                    '<failure message="Python regression">assert False</failure>'
                    "</testcase>"
                    "</testsuite>"
                )
            ok_py_fail, diag_py_fail = verify_verified_test_evidence(repo_root=tmpdir, diff_text=diff_both)
            self.assertFalse(
                ok_py_fail,
                f"Failing Python testcase MUST FAIL: {diag_py_fail}",
            )
            self.assertTrue(any("TST-PRO-999" in d and "Python regression" in d for d in diag_py_fail), diag_py_fail)

    def test_bounce2_live_repo_passes_with_simulated_post_att9515_kw49_gradle_baseline(self):
        """ATT-9515 Bounce 2 (Defect 2b): Live repo verify_verified_test_evidence() PASSES cleanly with a
        simulated KW49 JSON containing 100% of app/src/test/ passed_methods (even at HEAD commit),
        confirming Python-only TST-PRO-100 and TST-PRO-119 do not false-fail."""
        from tools.verify_requirement_governance import (
            _get_git_head_commit,
            extract_method_level_tst_details,
            load_verified_tst_ratchet_baseline,
        )

        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        details = extract_method_level_tst_details(repo_root=repo_root, exclude_doc_lint_for_sw=True)
        ratchet = load_verified_tst_ratchet_baseline(repo_root=repo_root)

        # Sanity-check that TST-PRO-100 and TST-PRO-119 are Python-only and NOT hidden in pending_ratchet
        self.assertNotIn("TST-PRO-100", ratchet["method_linked_pending_weekly_rerun"])
        self.assertNotIn("TST-PRO-119", ratchet["method_linked_pending_weekly_rerun"])
        self.assertIn("TST-PRO-100", details["by_tst"])
        self.assertIn("TST-PRO-119", details["by_tst"])

        # Simulate KW49 passed_methods from 100% of app/src/test/ methods ONLY (no Python / androidTest)
        passed_methods = {}
        total_methods = 0
        for (fp, cls_name, m_name) in details["by_method"].keys():
            norm_fp = fp.replace("\\", "/")
            if norm_fp.startswith("app/src/test/"):
                passed_methods.setdefault(cls_name, set()).add(m_name)
        passed_methods_json = {}
        for cls_name, methods in sorted(passed_methods.items()):
            sorted_m = sorted(methods)
            passed_methods_json[cls_name] = sorted_m
            total_methods += len(sorted_m)

        head_sha = _get_git_head_commit(repo_root) or "deadbeef1234567"
        with tempfile.TemporaryDirectory() as tmpdir:
            kw49_path = os.path.join(tmpdir, "weekly_2026_KW49.json")
            with open(kw49_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "target": "weekly_2026_KW49",
                        "commit": head_sha,
                        "correlation_mode": "method_level",
                        "unit_tests": {
                            "total": total_methods,
                            "passed": total_methods,
                            "failures": 0,
                            "errors": 0,
                            "skipped": 0,
                        },
                        "passed_methods": passed_methods_json,
                        "tst_results": {},
                    },
                    f,
                )

            ok, diag = verify_verified_test_evidence(
                repo_root=repo_root,
                baseline_json_path=kw49_path,
                diff_text="",
            )
            self.assertTrue(
                ok,
                f"Live repo must PASS under simulated KW49 Gradle-only passed_methods (including TST-PRO-100/119): {diag}",
            )
            self.assertTrue(any("weekly_2026_KW49" in d and "0 novel violations" in d for d in diag), diag)

    def test_bounce3_post_kw49_new_method_in_existing_class_passes_while_unmodified_and_same_commit_fail(self):
        """ATT-9515 Bounce 3 (Finding 1): A new @Test @Tst method added to an already-existing app/src/test/
        class after KW49 passes on unrelated tickets (even with stale auto_gate_batches XMLs), while an
        unexecuted @Tst helper in an UNMODIFIED class, diff-modified with live XML, or same-commit baseline STILL FAILS."""
        import subprocess

        with tempfile.TemporaryDirectory() as tmpdir:
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            test_pkg = os.path.join(tmpdir, "app", "src", "test", "java", "com", "example")
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            stale_batch_dir = os.path.join(tmpdir, "app", "build", "test-results", "auto_gate_batches")
            os.makedirs(tst_dir, exist_ok=True)
            os.makedirs(test_pkg, exist_ok=True)
            os.makedirs(ev_dir, exist_ok=True)

            subprocess.run(["git", "init", "-q"], cwd=tmpdir, check=True)
            subprocess.run(["git", "config", "user.email", "test@example.com"], cwd=tmpdir, check=True)
            subprocess.run(["git", "config", "user.name", "Test User"], cwd=tmpdir, check=True)

            # Commit A: KW49 baseline commit with ExistingTest#testOld and UnmodifiedTest#testLegacy (+ helper)
            with open(os.path.join(tst_dir, "tst_demo.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### TST-TRK-901: Existing KW49 Method [Verified]\n- **Requirements**: `REQ-TRK-901`\n\n"
                    "### TST-TRK-902: Unmodified Legacy Method [Verified]\n- **Requirements**: `REQ-TRK-902`\n"
                )
            with open(os.path.join(test_pkg, "ExistingTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example\n"
                    "class ExistingTest {\n"
                    '    @Test @Tst("TST-TRK-901") fun testOld() {}\n'
                    "}\n"
                )
            with open(os.path.join(test_pkg, "UnmodifiedTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example\n"
                    "class UnmodifiedTest {\n"
                    '    @Test @Tst("TST-TRK-902") fun testLegacy() {}\n'
                    '    @Tst("TST-TRK-998") fun unexecutedHelperInUnmodifiedClass() {}\n'
                    "}\n"
                )
            subprocess.run(["git", "add", "."], cwd=tmpdir, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "commit A: KW49 baseline"], cwd=tmpdir, check=True)
            commit_a = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir).decode("utf-8").strip()

            kw49_path = os.path.join(ev_dir, "weekly_2026_KW49.json")
            with open(kw49_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "target": "weekly_2026_KW49",
                        "commit": commit_a,
                        "correlation_mode": "method_level",
                        "unit_tests": {"total": 2, "passed": 2, "failures": 0, "errors": 0, "skipped": 0},
                        "passed_methods": {
                            "com.example.ExistingTest": ["testOld"],
                            "com.example.UnmodifiedTest": ["testLegacy"],
                        },
                        "tst_results": {},
                    },
                    f,
                )

            # Commit B: Post-KW49 ticket adds @Test @Tst("TST-TRK-999") fun testMondayBugfix() to ExistingTest.kt
            with open(os.path.join(tst_dir, "tst_demo.md"), "a", encoding="utf-8") as f:
                f.write("\n### TST-TRK-999: Monday Bugfix In Existing Class [Verified]\n- **Requirements**: `REQ-TRK-999`\n")
            with open(os.path.join(test_pkg, "ExistingTest.kt"), "w", encoding="utf-8") as f:
                f.write(
                    "package com.example\n"
                    "class ExistingTest {\n"
                    '    @Test @Tst("TST-TRK-901") fun testOld() {}\n'
                    '    @Test @Tst("TST-TRK-999") fun testMondayBugfix() {}\n'
                    "}\n"
                )
            subprocess.run(["git", "add", "."], cwd=tmpdir, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "commit B: add testMondayBugfix to ExistingTest"], cwd=tmpdir, check=True)
            commit_b = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir).decode("utf-8").strip()

            # (a) Unrelated subsequent ticket (diff_text="") PASSES without deadlocking on TST-TRK-999,
            #     EVEN when stale --verify-warm auto_gate_batches XMLs for ExistingTest (old run) exist!
            os.makedirs(stale_batch_dir, exist_ok=True)
            with open(os.path.join(stale_batch_dir, "TEST-com.example.ExistingTest.xml"), "w", encoding="utf-8") as f:
                f.write(
                    '<testsuite name="com.example.ExistingTest" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                    '<testcase classname="com.example.ExistingTest" name="testOld" time="0.1"/>'
                    "</testsuite>"
                )
            ok_unrelated, diag_unrelated = verify_verified_test_evidence(repo_root=tmpdir, diff_text="")
            self.assertTrue(
                ok_unrelated,
                f"Post-KW49 new method in modified existing class must PASS on unrelated tickets: {diag_unrelated}",
            )
            self.assertTrue(any("2 passing in baseline, 1 pending baseline rerun" in d for d in diag_unrelated), diag_unrelated)

            # (c1) Same TST-TRK-999 STILL FAILS when is_modified_in_diff=True and live_xml_count > 0 omits testMondayBugfix
            diff_monday = (
                "diff --git a/docs/tests/tst_demo.md b/docs/tests/tst_demo.md\n"
                "+++ b/docs/tests/tst_demo.md\n"
                "@@ -1,4 +1,6 @@\n"
                "+### TST-TRK-999: Monday Bugfix In Existing Class [Verified]\n"
            )
            ok_diff_live, diag_diff_live = verify_verified_test_evidence(repo_root=tmpdir, diff_text=diff_monday)
            self.assertFalse(
                ok_diff_live,
                f"Diff-modified TST-TRK-999 MUST FAIL when live XML omits testMondayBugfix: {diag_diff_live}",
            )
            self.assertTrue(any("TST-TRK-999" in d for d in diag_diff_live), diag_diff_live)

            # (c2) Same TST-TRK-999 STILL FAILS when baseline_commit == HEAD (commit B)
            with open(kw49_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "target": "weekly_2026_KW49",
                        "commit": commit_b,
                        "correlation_mode": "method_level",
                        "unit_tests": {"total": 2, "passed": 2, "failures": 0, "errors": 0, "skipped": 0},
                        "passed_methods": {
                            "com.example.ExistingTest": ["testOld"],
                            "com.example.UnmodifiedTest": ["testLegacy"],
                        },
                        "tst_results": {},
                    },
                    f,
                )
            ok_same_head, diag_same_head = verify_verified_test_evidence(repo_root=tmpdir, diff_text="")
            self.assertFalse(
                ok_same_head,
                f"Same-commit baseline (HEAD == commit B) MUST strictly fail unexecuted TST-TRK-999: {diag_same_head}",
            )
            self.assertTrue(any("TST-TRK-999" in d for d in diag_same_head), diag_same_head)

            # Restore commit A baseline for (b)
            with open(kw49_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "target": "weekly_2026_KW49",
                        "commit": commit_a,
                        "correlation_mode": "method_level",
                        "unit_tests": {"total": 2, "passed": 2, "failures": 0, "errors": 0, "skipped": 0},
                        "passed_methods": {
                            "com.example.ExistingTest": ["testOld"],
                            "com.example.UnmodifiedTest": ["testLegacy"],
                        },
                        "tst_results": {},
                    },
                    f,
                )

            # (b) Unexecuted @Tst("TST-TRK-998") helper inside UnmodifiedTest.kt (unchanged since commit A) STILL FAILS
            with open(os.path.join(tst_dir, "tst_demo.md"), "a", encoding="utf-8") as f:
                f.write("\n### TST-TRK-998: Unexecuted Helper In Unmodified Class [Verified]\n- **Requirements**: `REQ-TRK-998`\n")
            ok_unmod, diag_unmod = verify_verified_test_evidence(repo_root=tmpdir, diff_text="")
            self.assertFalse(
                ok_unmod,
                f"Unexecuted @Tst helper in UNMODIFIED KW49 class MUST STILL FAIL: {diag_unmod}",
            )
            self.assertTrue(any("TST-TRK-998" in d for d in diag_unmod), diag_unmod)


class TestATT9516RevertAndDeviationSurfacing(unittest.TestCase):
    """ATT-9516 / TST-PRO-141.2 & TST-PRO-141.3: Spec revert + NOT PERFORMED deviation surfacing."""

    @tst("TST-PRO-141.2")
    def test_tst_pro_141_2_revert_verified_specs_for_ticket_and_sync_indexes(self):
        from tools.verify_requirement_governance import (
            find_specs_for_ticket,
            revert_verified_specs_for_ticket,
        )

        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir, exist_ok=True)
            os.makedirs(tst_dir, exist_ok=True)

            with open(os.path.join(req_dir, "req_demo.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Demo REQs\n\n**Document ID**: `DOC-REQ-DEMO`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "**Total Requirements**: 2\n\n---\n\n"
                    "### REQ-TRK-888: Target Feature (`ATT-8733`) [Verified]\n"
                    "- **Tests**: `TST-TRK-888`\n"
                    "- **Tickets**: `ATT-8733`\n\n"
                    "### REQ-TRK-889: Separate Feature (`ATT-8959`) [Verified]\n"
                    "- **Tests**: `TST-TRK-889`\n"
                    "- **Rationale**: Follow-up from Sprint Review of `ATT-8733` (`ATT-8959`).\n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )
            with open(os.path.join(tst_dir, "tst_demo.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Demo TSTs\n\n**Document ID**: `DOC-TST-DEMO`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "**Total Tests**: 2\n\n---\n\n"
                    "### TST-TRK-888: Target Feature Test [Verified]\n"
                    "- **Requirement(s)**: `REQ-TRK-888`\n"
                    "- **Tickets**: `ATT-8733`\n\n"
                    "### TST-TRK-889: Separate Feature Test (`ATT-8959`) [Verified]\n"
                    "- **Requirement(s)**: `REQ-TRK-889`\n"
                    "- **Jira**: `ATT-8959`\n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Master REQs\n\n**Document ID**: `DOC-REQ-INDEX`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "| Shard | Total | Verified | Implemented | Planned / Open |\n"
                    "| :--- | :---: | :---: | :---: | :---: |\n"
                    "| [Demo](requirements/req_demo.md) | 2 | 2 | 0 | 0 |\n\n"
                    "**Total Living Requirements**: 2 across 1 domain shards.\n\n## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )
            with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Master TSTs\n\n**Document ID**: `DOC-TST-INDEX`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "| Shard | Total | Verified | Implemented | Planned / Open |\n"
                    "| :--- | :---: | :---: | :---: | :---: |\n"
                    "| [Demo](tests/tst_demo.md) | 2 | 2 | 0 | 0 |\n\n"
                    "**Total Living Tests**: 2 across 1 domain shards.\n\n## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )

            found = find_specs_for_ticket("ATT-8733", repo_root=tmpdir)
            self.assertEqual([b["base_id"] for b in found["reqs"]], ["REQ-TRK-888"])
            self.assertEqual([b["base_id"] for b in found["tsts"]], ["TST-TRK-888"])

            res = revert_verified_specs_for_ticket("ATT-8733", defect_key="ATT-8958", reason="Legibility failed", repo_root=tmpdir)
            self.assertEqual(res["reverted_reqs"], ["REQ-TRK-888"])
            self.assertEqual(res["reverted_tsts"], ["TST-TRK-888"])

            with open(os.path.join(req_dir, "req_demo.md"), "r", encoding="utf-8") as f:
                req_text = f.read()
            self.assertIn("### REQ-TRK-888: Target Feature (`ATT-8733`) [Implemented] (Reverted: ATT-8958)", req_text)
            self.assertIn("### REQ-TRK-889: Separate Feature (`ATT-8959`) [Verified]", req_text)
            self.assertIn("**Version**: 1.0.1", req_text)

            with open(os.path.join(tmpdir, "docs", "requirements.md"), "r", encoding="utf-8") as f:
                self.assertIn("| 2 | 1 | 1 | 0 |", f.read())

    @tst("TST-PRO-141.3")
    def test_tst_pro_141_3_verify_independent_reviews_surfaces_not_performed_deviations(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            rev_dir = os.path.join(tmpdir, "docs", "engineering", "reviews")
            os.makedirs(rev_dir, exist_ok=True)
            with open(os.path.join(rev_dir, "po_sessions.jsonl"), "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW47", "status": "NOT_PERFORMED", "deviation": "PO session not performed"}) + "\n")
            with open(os.path.join(rev_dir, "sprint_2026-99.1.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Independent QA Review Record: Sprint 2026-99.1\n\n"
                    "* **Reviewer**: Autonomous coordinator (Deferred Layer 4)\n"
                    "* **Date**: 2026-11-30 15:00:00\n"
                    "* **Scope**: Ceremony 2 Sprint Review\n"
                    "* **Verdict**: **NOT PERFORMED**\n"
                )

            ok, msgs = verify_independent_reviews(sprint_name=None, repo_root=tmpdir)
            self.assertTrue(ok, msgs)
            self.assertTrue(any("OPEN DEVIATION (Weekly PO Session): 2026-KW47" in m for m in msgs), msgs)
            self.assertTrue(any("OPEN DEVIATION (Deferred Per-Schicht Reviews): 1 review record(s)" in m for m in msgs), msgs)

            ok_strict, msgs_strict = verify_independent_reviews(
                sprint_name=None, repo_root=tmpdir, fail_on_open_deviations=True
            )
            self.assertFalse(ok_strict, msgs_strict)

    @tst("TST-PRO-141.2")
    def test_tst_pro_141_2_verifies_key_reverse_link_and_repeated_revert_cleanliness(self):
        """TST-PRO-141.2 / ATT-9516: Broadened reqs_ref_re (- **Verifies**: / Target Requirement / Requirements Covered), reverse REQ->TST traversal, and non-stacking revert suffixes."""
        from tools.verify_requirement_governance import (
            find_specs_for_ticket,
            revert_verified_specs_for_ticket,
        )

        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir, exist_ok=True)
            os.makedirs(tst_dir, exist_ok=True)
            with open(os.path.join(req_dir, "req_demo.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Demo REQs\n\n**Document ID**: `DOC-REQ-DEMO`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "**Total Requirements**: 2\n\n---\n\n"
                    "### REQ-PRO-701: Reverse-Edge Target [Verified]\n"
                    "- **Tests**: `TST-PRO-701`\n\n"
                    "### REQ-PRO-702: Target Requirement Label [Verified]\n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )
            with open(os.path.join(tst_dir, "tst_demo.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Demo TSTs\n\n**Document ID**: `DOC-TST-DEMO`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "**Total Tests**: 2\n\n---\n\n"
                    "### TST-PRO-701: Verifies-Style Test (`ATT-8811`) [Verified]\n"
                    "- **Verifies**: `REQ-PRO-701`\n\n"
                    "### TST-PRO-702: Chained Test [Verified]\n"
                    "- **Target Requirement**: `REQ-PRO-702`\n"
                    "- **Tickets**: `ATT-8811`\n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Master REQs\n\n**Document ID**: `DOC-REQ-INDEX`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "| Shard | Total | Verified | Implemented | Planned / Open |\n"
                    "| :--- | :---: | :---: | :---: | :---: |\n"
                    "| [Demo](requirements/req_demo.md) | 2 | 2 | 0 | 0 |\n\n"
                    "**Total Living Requirements**: 2 across 1 domain shards.\n\n## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )
            with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Master TSTs\n\n**Document ID**: `DOC-TST-INDEX`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "| Shard | Total | Verified | Implemented | Planned / Open |\n"
                    "| :--- | :---: | :---: | :---: | :---: |\n"
                    "| [Demo](tests/tst_demo.md) | 2 | 2 | 0 | 0 |\n\n"
                    "**Total Living Tests**: 2 across 1 domain shards.\n\n## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )

            found = find_specs_for_ticket("ATT-8811", repo_root=tmpdir)
            self.assertEqual(sorted(b["base_id"] for b in found["reqs"]), ["REQ-PRO-701", "REQ-PRO-702"])
            self.assertEqual(sorted(b["base_id"] for b in found["tsts"]), ["TST-PRO-701", "TST-PRO-702"])

            res = revert_verified_specs_for_ticket("ATT-8811", defect_key="ATT-8812", reason="Bug found", repo_root=tmpdir)
            self.assertEqual(res["reverted_reqs"], ["REQ-PRO-701", "REQ-PRO-702"])
            self.assertEqual(res["reverted_tsts"], ["TST-PRO-701", "TST-PRO-702"])

            # Simulate re-marking [Verified] while a stale (Reverted: ...) remains on heading, then re-reverting
            req_file = os.path.join(req_dir, "req_demo.md")
            with open(req_file, "r", encoding="utf-8") as f:
                corrupted = f.read().replace(
                    "### REQ-PRO-701: Reverse-Edge Target [Implemented] (Reverted: ATT-8812)",
                    "### REQ-PRO-701: Reverse-Edge Target [Verified] (Reverted: ATT-8812)",
                )
            with open(req_file, "w", encoding="utf-8") as f:
                f.write(corrupted)
            revert_verified_specs_for_ticket("ATT-8811", defect_key="ATT-8899", reason="Second bug", repo_root=tmpdir)
            with open(req_file, "r", encoding="utf-8") as f:
                final_req_txt = f.read()
            line_701 = [l for l in final_req_txt.splitlines() if l.startswith("### REQ-PRO-701:")][0]
            self.assertEqual(line_701, "### REQ-PRO-701: Reverse-Edge Target [Implemented] (Reverted: ATT-8899)")
            self.assertEqual(line_701.count("(Reverted:"), 1)

            # Live repository probe for ATT-9517 (- **Verifies**: REQ-PRO-091, REQ-PRO-096)
            live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
            live_9517 = find_specs_for_ticket("ATT-9517", repo_root=live_root)
            live_req_ids = {b["base_id"] for b in live_9517["reqs"]}
            self.assertIn("REQ-PRO-091", live_req_ids)
            self.assertIn("REQ-PRO-096", live_req_ids)

    @tst("TST-PRO-144.3")
    def test_community_directory_registered_in_governance_and_management_docs(self):
        """TST-PRO-144.3 / REQ-PRO-145 / ATT-10061: ALLOWED_ENGINEERING_ENTRIES permits community and docs register it."""
        self.assertIn("community", ALLOWED_ENGINEERING_ENTRIES)
        with tempfile.TemporaryDirectory() as tmpdir:
            eng_dir = os.path.join(tmpdir, "docs", "engineering")
            os.makedirs(os.path.join(eng_dir, "community"), exist_ok=True)
            ok, errs = verify_engineering_directory_structure(eng_dir=eng_dir)
            self.assertTrue(ok, f"Expected community to pass engineering dir check: {errs}")

        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        for rel_path, expected_token in (
            (os.path.join("docs", "management", "cm_plan.md"), "community/"),
            (os.path.join("docs", "management", "qa_plan.md"), "docs/engineering/community/"),
            (os.path.join("docs", "management", "tooling_and_doc_inventory.md"), "community"),
            (os.path.join(".agents", "rules", "aspice_governance.md"), "docs/engineering/community/"),
        ):
            with open(os.path.join(repo_root, rel_path), encoding="utf-8") as f:
                content = f.read()
            self.assertIn(expected_token, content, f"Missing '{expected_token}' in {rel_path}")

    @tst("TST-PRO-148.3")
    def test_verified_tst_ratchet_burndown_counts_domains_and_milestones(self):
        """ATT-10106 / Q49-05: compute_verified_tst_ratchet_burndown reports accurate domain counts, milestones, and live repo progress."""
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            tst_dir = os.path.join(tmp, "docs", "tests")
            tools_dir = os.path.join(tmp, "tools")
            os.makedirs(tst_dir, exist_ok=True)
            os.makedirs(tools_dir, exist_ok=True)
            with open(os.path.join(tst_dir, "tst_demo.md"), "w", encoding="utf-8") as f:
                f.write(
                    "### TST-UI-001: Legacy UI 1 [Verified]\n- **Requirement(s)**: `REQ-UI-001`\n\n"
                    "### TST-PRO-001: Legacy PRO 1 [Verified]\n- **Requirement(s)**: `REQ-PRO-001`\n"
                )
            android_test_dir = os.path.join(tmp, "app", "src", "test", "java", "com", "example")
            os.makedirs(android_test_dir, exist_ok=True)
            with open(os.path.join(android_test_dir, "LegacyUiTest.kt"), "w", encoding="utf-8") as f:
                f.write("// Linked test specs: TST-UI-001\nclass LegacyUiTest {}\n")
            with open(os.path.join(tools_dir, "test_legacy_refs.py"), "w", encoding="utf-8") as f:
                f.write("# Linked test specs: TST-PRO-001\n")
            with open(os.path.join(tools_dir, "verified_tst_ratchet_baseline.json"), "w", encoding="utf-8") as f:
                json.dump({
                    "metadata": {
                        "ticket": "ATT-9515",
                        "initial_legacy_comment_only_count": 3,
                        "domain_breakdown": {
                            "UI": {"baseline_att9515": 2},
                            "PRO": {"baseline_att9515": 1},
                        },
                        "burn_down_milestones": [
                            {"id": "B1", "target_release": "5.0.0-beta.2026-12-13", "target_date": "2026-12-13", "domains": ["PRO"], "target_remaining_max": 2}
                        ],
                    },
                    "legacy_comment_only": ["TST-UI-001", "TST-PRO-001"],
                    "doc_lint_only_excluded": [],
                    "method_linked_pending_weekly_rerun": [],
                }, f)

            bd = vrg.compute_verified_tst_ratchet_burndown(repo_root=tmp)
            self.assertEqual(bd["initial_legacy_count"], 3)
            self.assertEqual(bd["ratchet_file_legacy_count"], 2)
            self.assertEqual(bd["live_legacy_count"], 2)
            self.assertEqual(bd["burned_down_since_initial"], 1)
            dom_map = {r["domain"]: r for r in bd["by_domain"]}
            self.assertEqual(dom_map["UI"]["live_remaining"], 1)
            self.assertEqual(dom_map["UI"]["burned_down"], 1)
            self.assertEqual(dom_map["PRO"]["live_remaining"], 1)
            md = vrg.format_verified_tst_ratchet_burndown_markdown(bd)
            self.assertIn("`PRO`", md)
            self.assertIn("5.0.0-beta.2026-12-13", md)

        # Live repository sanity check + qa_plan §8.4 presence
        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        live_bd = vrg.compute_verified_tst_ratchet_burndown(repo_root=live_root)
        self.assertEqual(live_bd["initial_legacy_count"], 1093)
        self.assertLessEqual(live_bd["live_legacy_count"], live_bd["ratchet_file_legacy_count"])
        self.assertGreaterEqual(live_bd["burned_down_since_initial"], 23)
        self.assertEqual(len(live_bd["milestones"]), 4)
        with open(os.path.join(live_root, "docs", "management", "qa_plan.md"), encoding="utf-8") as qf:
            qa_text = qf.read()
        self.assertIn("8.4 Legacy `[Verified]` TST Ratchet Burn-Down Plan", qa_text)

    @tst("TST-PRO-151.2")
    def test_tst_pro_151_2_rejects_ungated_and_chore_smuggled_fixups_and_preserves_legit_chores(self):
        """ATT-9518 (C-04 AC 2): Reject un-ticketed fix-ups & chore(...) code/test smuggling while keeping legitimate non-code chore commits green."""
        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(
                os.environ,
                GIT_AUTHOR_NAME="T",
                GIT_AUTHOR_EMAIL="t@e.com",
                GIT_COMMITTER_NAME="T",
                GIT_COMMITTER_EMAIL="t@e.com",
                GIT_AUTHOR_DATE="1800000000 +0000",
                GIT_COMMITTER_DATE="1800000000 +0000",
            )
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            # Base commit on develop
            rel_dir = os.path.join(tmpdir, "docs", "releases", "sprint_1")
            mgt_dir = os.path.join(tmpdir, "docs", "management")
            metrics_dir = os.path.join(tmpdir, "docs", "engineering", "metrics")
            test_dir = os.path.join(tmpdir, "app", "src", "test", "java", "com", "example")
            tools_dir = os.path.join(tmpdir, "tools")
            for d in (rel_dir, mgt_dir, metrics_dir, test_dir, tools_dir):
                os.makedirs(d, exist_ok=True)
            with open(os.path.join(rel_dir, "manifest.md"), "w", encoding="utf-8") as f:
                f.write("# Base\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9000: base"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            # Branch off develop like sprint/*
            subprocess.run(["git", "checkout", "-b", "sprint/2026-12-07_01_Früh"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            # 1. Legitimate non-code chore(baseline) without ATT key + chore(ceremony1) + chore(metrics) -> PASS
            with open(os.path.join(rel_dir, "manifest.md"), "a", encoding="utf-8") as f:
                f.write("Manifest row\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(baseline): record manifest for sprint_1"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            with open(os.path.join(mgt_dir, "risk_register.md"), "w", encoding="utf-8") as f:
                f.write("| risk |\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(ceremony1): record Ceremony 1 risk review (ATT-10245)"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            with open(os.path.join(metrics_dir, "tier_changes.jsonl"), "w", encoding="utf-8") as f:
                f.write("{}\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(metrics): record tier assignments for ATT-10252"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            ok_legit, msgs_legit = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertTrue(ok_legit, f"Legitimate non-code chores must pass: {msgs_legit}")

            # 2. chore(baseline) smuggling a test fix without ATT key -> FAIL
            test_file = os.path.join(test_dir, "FlakyTest.kt")
            with open(test_file, "w", encoding="utf-8") as f:
                f.write("class FlakyTest\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(baseline): patch flaky test"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            ok_smug1, errs_smug1 = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertFalse(ok_smug1)
            self.assertTrue(any("chore(...)" in e for e in errs_smug1), errs_smug1)

            # 3. chore(ceremony2) smuggling tools/ edit even WITH an ATT key -> FAIL
            subprocess.run(["git", "reset", "--hard", "HEAD~1"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            with open(os.path.join(tools_dir, "helper.py"), "w", encoding="utf-8") as f:
                f.write("x = 1\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(ceremony2): tier2 fixup (ATT-10209)"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            ok_smug2, errs_smug2 = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertFalse(ok_smug2)
            self.assertTrue(any("tools/helper.py" in e for e in errs_smug2), errs_smug2)

            # 4. chore(metrics) smuggling app/build.gradle -> FAIL
            subprocess.run(["git", "reset", "--hard", "HEAD~1"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            os.makedirs(os.path.join(tmpdir, "app"), exist_ok=True)
            with open(os.path.join(tmpdir, "app", "build.gradle"), "w", encoding="utf-8") as f:
                f.write("// edited\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(metrics): bump gradle (ATT-10209)"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)

            ok_smug3, errs_smug3 = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertFalse(ok_smug3)
            self.assertTrue(any("app/build.gradle" in e for e in errs_smug3), errs_smug3)

            # 5. Live sprint/2026-12-07_01_Früh baseline commits remain 100% green
            live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
            ok_live, msgs_live = verify_commit_hygiene(repo_root=live_root, base_ref="develop")
            self.assertTrue(ok_live, f"Live sprint branch commit hygiene must stay green: {msgs_live}")

    @tst("TST-PRO-152.1")
    def test_scenario_95_att_9521_stakeholder_traceability_and_fail_closed_guards(self):
        """TST-PRO-152.1: Verify STK <-> SYSREQ 100% bidirectional traceability and fail-closed guards (ATT-9521)."""
        # 1. Live repository must pass with 12/12 STK-* covered and 0 missing/dangling
        ok_live, diag_live, rep_live = verify_system_software_traceability(fail_on_unclassified_swe=True)
        self.assertTrue(ok_live, f"Expected live repo stakeholder/SYS traceability pass: {diag_live}")
        self.assertEqual(rep_live["stakeholder_count"], 12)
        self.assertEqual(rep_live["stakeholder_coverage_pct"], 100.0)
        self.assertEqual(rep_live["uncovered_stakeholder_reqs"], [])
        self.assertEqual(rep_live["sysreqs_missing_stakeholder"], [])
        self.assertEqual(rep_live["dangling_stakeholder_citations"], [])

        # 2. Synthetic negative cases fail closed: uncovered STK, missing STK on SYSREQ, dangling STK-999
        with tempfile.TemporaryDirectory() as tmpdir:
            sys_dir = os.path.join(tmpdir, "docs", "system")
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(sys_dir)
            os.makedirs(req_dir)
            with open(os.path.join(sys_dir, "stakeholder_requirements.md"), "w", encoding="utf-8") as fh:
                fh.write("# Stakeholder\n* **`STK-001`** — One\n* **`STK-002`** — Two\n")
            with open(os.path.join(sys_dir, "sysreq_test.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "### SYSREQ-TRK-001: First\n* **Stakeholder Requirement(s)**: `STK-001`, `STK-999`\n\n"
                    "### SYSREQ-TRK-002: Second\n* **Statement**: Missing stakeholder link.\n"
                )
            with open(os.path.join(req_dir, "req_test.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "### REQ-TRK-001: R1 [Verified]\n- **System Requirement(s)**: `SYSREQ-TRK-001`\n\n"
                    "### REQ-TRK-002: R2 [Verified]\n- **System Requirement(s)**: `SYSREQ-TRK-002`\n"
                )
            ok_bad, diag_bad, rep_bad = verify_system_software_traceability(repo_root=tmpdir)
            self.assertFalse(ok_bad)
            self.assertIn("STK-002", rep_bad["uncovered_stakeholder_reqs"])
            self.assertIn("SYSREQ-TRK-002", rep_bad["sysreqs_missing_stakeholder"])
            self.assertTrue(any("STK-999" in d for d in diag_bad), diag_bad)

    @tst("TST-PRO-152.3")
    def test_scenario_96_att_9521_pruned_exact_bidirectional_sys_swe_and_prefix_rationales(self):
        """TST-PRO-152.3: Verify pruned SYSREQ-TRK-004, exact forward==reverse parity, and explicit prefix rationales."""
        # 1. Live repository: SYSREQ-TRK-004 semantically pruned (<= 30 genuine GNSS REQs, zero map styling/REV)
        ok_live, diag_live, rep_live = verify_system_software_traceability(fail_on_unclassified_swe=True)
        self.assertTrue(ok_live, f"Expected live repo pass: {diag_live}")
        trk004_reqs = rep_live["sys_to_swe_map"]["SYSREQ-TRK-004"]
        self.assertLessEqual(len(trk004_reqs), 30, f"SYSREQ-TRK-004 must be pruned to genuine GNSS REQs: {len(trk004_reqs)}")
        self.assertNotIn("REQ-MAP-040", trk004_reqs)
        self.assertNotIn("REQ-MAP-021", trk004_reqs)
        self.assertNotIn("REQ-MAP-066", trk004_reqs)
        self.assertEqual(rep_live["forward_reverse_mismatches"], 0)
        self.assertEqual(rep_live["reverse_only_links"], [])
        self.assertEqual(rep_live["forward_only_links"], [])
        self.assertEqual(rep_live["undocumented_prefixes"], [])
        self.assertEqual(set(SWE_DERIVED_PREFIX_RATIONALES.keys()), set(SWE_DERIVED_PREFIXES))
        for pref, rat in SWE_DERIVED_PREFIX_RATIONALES.items():
            self.assertGreaterEqual(len(rat.strip()), 20, f"Prefix {pref} rationale too short")

        # 2. Synthetic negative cases: reverse-only orphan, forward-only ghost, and undocumented prefix fail closed
        with tempfile.TemporaryDirectory() as tmpdir:
            sys_dir = os.path.join(tmpdir, "docs", "system")
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(sys_dir)
            os.makedirs(req_dir)
            with open(os.path.join(sys_dir, "sysreq_test.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "### SYSREQ-TRK-001: Sensors\n\n"
                    "## 4. Traceability\n"
                    "| `SYSREQ-TRK-001` | Sensors | `REQ-TRK-001`, `REQ-TRK-003` | `SYS-INT-001` |\n"
                )
            with open(os.path.join(sys_dir, "system_software_traceability.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "## 2. Bidirectional\n"
                    "| `SYSREQ-TRK-001` | Sensors | `REQ-TRK-001`, `REQ-TRK-003` | `SYS-INT-001` |\n\n"
                    "## 3. Tailoring\n"
                    + " ".join(f"`{p}`" for p in sorted(SWE_DERIVED_PREFIXES))
                    + "\n\n## 4. Verification\n"
                )
            with open(os.path.join(req_dir, "req_test.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "### REQ-TRK-001: R1 [Verified]\n- **System Requirement(s)**: `SYSREQ-TRK-001`\n\n"
                    "### REQ-TRK-002: Reverse Orphan [Verified]\n- **System Requirement(s)**: `SYSREQ-TRK-001`\n\n"
                    "### REQ-ZZZ-001: Undocumented Prefix [Verified]\n- **Tests**: `TST-ZZZ-001`\n"
                )
            ok_bad, diag_bad, rep_bad = verify_system_software_traceability(repo_root=tmpdir)
            self.assertFalse(ok_bad)
            self.assertIn(("SYSREQ-TRK-001", "REQ-TRK-002"), rep_bad["reverse_only_links"])
            self.assertIn(("SYSREQ-TRK-001", "REQ-TRK-003"), rep_bad["forward_only_links"])
            self.assertTrue(any("ZZZ" in u for u in rep_bad["undocumented_prefixes"]), rep_bad["undocumented_prefixes"])

    def test_att_9525_commit_hygiene_enforces_trailers_rejects_shifted_and_respects_exemptions(self):
        """
        ATT-9525 (AC 3): verify_commit_hygiene enforces mandatory non-shifted agent trailers on
        post-cutoff integration commits, rejects shifted/synthetic trailers everywhere, respects
        Rule 1.4 ([PO-OVERRIDE: NO-TICKET]) & Rule 2.2 (chore(baseline)/metrics) exemptions,
        resolves origin/<base_ref> for CI checkouts, and passes on live sprint/2026-12-07_01_Früh.
        """
        with tempfile.TemporaryDirectory() as tmpdir:
            git_env = dict(
                os.environ,
                GIT_AUTHOR_NAME="Rainer Blind",
                GIT_AUTHOR_EMAIL="rainer.blind@gmail.com",
                GIT_COMMITTER_NAME="Rainer Blind",
                GIT_COMMITTER_EMAIL="rainer.blind@gmail.com",
                GIT_AUTHOR_DATE="1800000000 +0000",
                GIT_COMMITTER_DATE="1800000000 +0000",
            )
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("# Base\n")
            subprocess.run(["git", "add", "README.md"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                [
                    "git",
                    "commit",
                    "-m",
                    "ATT-9000: Base\n\nAgent-Role: agent1\nAgent-Model: gemini-4-neon-high\nReviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)",
                ],
                cwd=tmpdir,
                env=git_env,
                check=True,
                stdout=subprocess.DEVNULL,
            )
            # Simulate CI remote origin/develop and delete local develop ref after branching sprint/*
            base_sha = subprocess.check_output(["git", "rev-parse", "develop"], cwd=tmpdir, text=True).strip()
            subprocess.run(["git", "update-ref", "refs/remotes/origin/develop", base_sha], cwd=tmpdir, check=True)
            subprocess.run(["git", "checkout", "-b", "sprint/2026-12-07_01_Früh"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "branch", "-D", "develop"], cwd=tmpdir, check=True, stdout=subprocess.DEVNULL)

            # 1. Post-ATT-9525 commit missing mandatory trailers -> FAIL
            with open(os.path.join(tmpdir, "work.txt"), "w", encoding="utf-8") as fh:
                fh.write("v1\n")
            subprocess.run(["git", "add", "work.txt"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9525: Missing trailers"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_miss, errs_miss = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertFalse(ok_miss)
            self.assertTrue(any("missing mandatory agent trailer" in e for e in errs_miss), errs_miss)

            # 2. Shifted trailer (104a028f pattern) -> FAIL
            subprocess.run(
                [
                    "git",
                    "commit",
                    "--amend",
                    "-m",
                    "ATT-9525: Shifted trailers\n\nAgent-Role: ATT-9525\nAgent-Model: ['REQ-PRO-108']\nReviewed-by: ['TST-PRO-108']",
                ],
                cwd=tmpdir,
                env=git_env,
                check=True,
                stdout=subprocess.DEVNULL,
            )
            ok_shift, errs_shift = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertFalse(ok_shift)
            self.assertTrue(any("shifted" in e.lower() for e in errs_shift), errs_shift)

            # 3. Synthetic Human-Approved -> FAIL
            subprocess.run(
                [
                    "git",
                    "commit",
                    "--amend",
                    "-m",
                    "ATT-9525: Synthetic PO\n\nAgent-Role: agent1\nAgent-Model: gemini-4-neon-high\nReviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)\nHuman-Approved: agent1",
                ],
                cwd=tmpdir,
                env=git_env,
                check=True,
                stdout=subprocess.DEVNULL,
            )
            ok_synth, errs_synth = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertFalse(ok_synth)
            self.assertTrue(any("Human-Approved" in e for e in errs_synth), errs_synth)

            # 4. Valid trailers + Rule 1.4 [PO-OVERRIDE: NO-TICKET] + Rule 2.2 chore(baseline) -> PASS
            subprocess.run(
                [
                    "git",
                    "commit",
                    "--amend",
                    "-m",
                    "ATT-9525: Valid trailers\n\nAgent-Role: agent1\nAgent-Model: gemini-4-neon-high\nReviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)",
                ],
                cwd=tmpdir,
                env=git_env,
                check=True,
                stdout=subprocess.DEVNULL,
            )
            with open(os.path.join(tmpdir, "hotfix.txt"), "w", encoding="utf-8") as fh:
                fh.write("urgent po override\n")
            subprocess.run(["git", "add", "hotfix.txt"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "[PO-OVERRIDE: NO-TICKET] Urgent README fix per PO"],
                cwd=tmpdir,
                env=git_env,
                check=True,
                stdout=subprocess.DEVNULL,
            )
            rel_dir = os.path.join(tmpdir, "docs", "releases", "s1")
            os.makedirs(rel_dir, exist_ok=True)
            with open(os.path.join(rel_dir, "manifest.md"), "w", encoding="utf-8") as fh:
                fh.write("# Manifest\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "chore(baseline): record manifest for sprint_1"],
                cwd=tmpdir,
                env=git_env,
                check=True,
                stdout=subprocess.DEVNULL,
            )

            ok_pass, msgs_pass = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertTrue(ok_pass, f"Valid trailers + Rule 1.4/2.2 exemptions must pass: {msgs_pass}")

            # 5. Unmerged feature/* branch permits WIP commit without Reviewed-by yet, while still catching shifted trailers
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9999"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "wip.txt"), "w", encoding="utf-8") as fh:
                fh.write("wip\n")
            subprocess.run(["git", "add", "wip.txt"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9999: WIP on feature branch"], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL)
            ok_feat, msgs_feat = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertTrue(ok_feat, f"Feature branch WIP commit should pass before Stage 6 merge: {msgs_feat}")

            # 5b. Detached HEAD on unmerged feature/* (--verify-warm) returns True; detached HEAD on sprint/* or origin/develop returns False
            from tools.verify_requirement_governance import _is_unmerged_feature_branch
            feat_sha = subprocess.check_output(["git", "rev-parse", "feature/ATT-9999"], cwd=tmpdir, text=True).strip()
            sprint_sha = subprocess.check_output(["git", "rev-parse", "sprint/2026-12-07_01_Früh"], cwd=tmpdir, text=True).strip()

            subprocess.run(["git", "checkout", "--detach", feat_sha], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self.assertTrue(_is_unmerged_feature_branch(tmpdir))
            ok_det_feat, msgs_det_feat = verify_commit_hygiene(repo_root=tmpdir, base_ref="develop")
            self.assertTrue(ok_det_feat, f"Detached HEAD on unmerged feature/* (--verify-warm) must pass: {msgs_det_feat}")

            subprocess.run(["git", "checkout", "--detach", sprint_sha], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self.assertFalse(_is_unmerged_feature_branch(tmpdir))

            subprocess.run(["git", "checkout", "--detach", base_sha], cwd=tmpdir, env=git_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self.assertFalse(_is_unmerged_feature_branch(tmpdir))

        # 6. Live sprint/2026-12-07_01_Früh passes cleanly
        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        ok_live, msgs_live = verify_commit_hygiene(repo_root=live_root, base_ref="develop")
        self.assertTrue(ok_live, f"Live repository commit hygiene must pass: {msgs_live}")


class TestAtt10123GovernanceHardening(unittest.TestCase):
    """ATT-10123 (C49-01 / C49-02): REQ-PRO-154 / TST-PRO-154."""

    @staticmethod
    def _init_git_repo(tmpdir, commit_date="2026-12-06T12:00:00+01:00"):
        env = os.environ.copy()
        env["GIT_AUTHOR_NAME"] = "Test"
        env["GIT_AUTHOR_EMAIL"] = "test@example.com"
        env["GIT_COMMITTER_NAME"] = "Test"
        env["GIT_COMMITTER_EMAIL"] = "test@example.com"
        env["GIT_AUTHOR_DATE"] = commit_date
        env["GIT_COMMITTER_DATE"] = commit_date
        subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
        return env

    @tst("TST-PRO-154.1")
    def test_tst_pro_154_1_non_fail_fast_aggregation_governance_and_allowlist(self):
        """TST-PRO-154.1: verify_governance and verify_retro_write_allowlist collect all errors without short-circuiting."""
        with tempfile.TemporaryDirectory() as tmpdir:
            env = self._init_git_repo(tmpdir, "2026-12-06T12:00:00+01:00")
            # Initial baseline commit
            os.makedirs(os.path.join(tmpdir, "docs", "requirements"), exist_ok=True)
            os.makedirs(os.path.join(tmpdir, "docs", "tests"), exist_ok=True)
            req_path = os.path.join(tmpdir, "docs", "requirements", "req_sample.md")
            tst_path = os.path.join(tmpdir, "docs", "tests", "tst_sample.md")
            with open(req_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "# Req Sample\n\n**Document ID**: `DOC-REQ-SAMPLE`  \n**Version**: 1.0.0  \n"
                    "**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n**Total Requirements**: 1\n\n"
                    "### REQ-PRO-901: Sample [Planned]\n- **Tests**: `TST-PRO-901`\n- **Priority**: High\n"
                    "- **Type**: Functional\n- **Verification Method**: Unit\n- **Description**: Baseline.\n\n"
                    "## Change History\n\n| Version | Date | Author | Ticket | Summary |\n| :--- | :--- | :--- | :--- | :--- |\n"
                )
            with open(tst_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "# Tst Sample\n\n**Document ID**: `DOC-TST-SAMPLE`  \n**Version**: 1.0.0  \n"
                    "**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n**Total Tests**: 1\n\n"
                    "### TST-PRO-901: Sample [Planned]\n- **Requirement(s)**: `REQ-PRO-901`\n"
                    "- **Priority**: High\n- **Type**: Functional\n- **Verification Method**: Unit\n\n"
                    "## Change History\n\n| Version | Date | Author | Ticket | Summary |\n| :--- | :--- | :--- | :--- | :--- |\n"
                )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10000: baseline"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            base_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()

            # Two distinct violating chore(ceremony2) commits + one valid chore(ceremony2) commit
            os.makedirs(os.path.join(tmpdir, "app", "src", "main"), exist_ok=True)
            with open(os.path.join(tmpdir, "app", "src", "main", "A.kt"), "w", encoding="utf-8") as fh:
                fh.write("class A\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(ceremony2): bad commit 1"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            bad1 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()[:8]

            os.makedirs(os.path.join(tmpdir, "docs", "engineering", "retros"), exist_ok=True)
            with open(os.path.join(tmpdir, "docs", "engineering", "retros", "Sprint_Review_and_Retro_ATT-1.md"), "w", encoding="utf-8") as fh:
                fh.write("# Retro\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(ceremony2): valid retro"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            with open(os.path.join(tmpdir, "tools_bad.py"), "w", encoding="utf-8") as fh:
                fh.write("x = 1\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(ceremony2): bad commit 2"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            bad2 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()[:8]

            ok_retro, retro_errs = verify_retro_write_allowlist(base_ref=base_sha, repo_root=tmpdir)
            self.assertFalse(ok_retro)
            joined_retro = "\n".join(retro_errs)
            self.assertIn(bad1, joined_retro)
            self.assertIn(bad2, joined_retro)
            self.assertIn("app/src/main/A.kt", joined_retro)
            self.assertIn("tools_bad.py", joined_retro)

            # Also create multiple distinct verify_governance() failures simultaneously:
            # 1) Non-canonical directory under docs/engineering/
            os.makedirs(os.path.join(tmpdir, "docs", "engineering", "stray_dir"), exist_ok=True)
            # 2) Non-canonical file under docs/requirements/
            with open(os.path.join(tmpdir, "docs", "requirements", "stray_notes.md"), "w", encoding="utf-8") as fh:
                fh.write("stray\n")
            # 3) Conflict marker in a tracked file
            with open(os.path.join(tmpdir, "tools_bad.py"), "w", encoding="utf-8") as fh:
                fh.write("<<<<<<< HEAD\nx = 1\n=======\nx = 2\n>>>>>>> other\n")
            # 4) Modify REQ-PRO-901 without deliverable_text (archaeology failure)
            with open(req_path, "r", encoding="utf-8") as fh:
                req_txt = fh.read()
            with open(req_path, "w", encoding="utf-8") as fh:
                fh.write(req_txt.replace("Baseline.", "Mutated baseline."))

            ok_gov, gov_diag = verify_governance(
                deliverable_text="",
                base_ref=base_sha,
                repo_root=tmpdir,
                fail_on_orphans=False,
            )
            self.assertFalse(ok_gov)
            joined_gov = "\n".join(gov_diag)
            self.assertIn("Non-canonical entries found", joined_gov)
            self.assertIn("stray_notes.md", joined_gov)
            self.assertIn(bad1, joined_gov)
            self.assertIn(bad2, joined_gov)
            self.assertIn("conflict marker", joined_gov.lower())
            self.assertIn("Modified/Altered existing requirement(s) detected: REQ-PRO-901", joined_gov)

    @tst("TST-PRO-154.2")
    def test_tst_pro_154_2_weekly_mode_resolves_iso_week_start_and_fallback(self):
        """TST-PRO-154.2: --weekly resolves latest commit strictly before Monday 00:00:00 with clean fallback."""
        with tempfile.TemporaryDirectory() as tmpdir:
            env = self._init_git_repo(tmpdir, "2026-12-06T23:30:00+01:00")
            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as fh:
                fh.write("kw49\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10001: kw49"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            c_prev_week = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()

            env["GIT_AUTHOR_DATE"] = "2026-12-07T08:15:00+01:00"
            env["GIT_COMMITTER_DATE"] = "2026-12-07T08:15:00+01:00"
            with open(os.path.join(tmpdir, "b.txt"), "w", encoding="utf-8") as fh:
                fh.write("kw50\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(ceremony2): bad weekly violation"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            resolved, desc = resolve_weekly_base_ref(
                repo_root=tmpdir,
                now=datetime.datetime(2026, 12, 8, 15, 0, 0),
            )
            self.assertEqual(resolved, c_prev_week)
            self.assertIn("2026-KW50", desc)

            # CLI --weekly integration with --check-retro-allowlist catches the KW50 violation
            # using the live current ISO week when commits are stamped in the current week
            cur_iso_year, cur_iso_week, _ = datetime.datetime.now().isocalendar()
            prev_sunday = datetime.datetime.fromisocalendar(cur_iso_year, cur_iso_week, 1) - datetime.timedelta(hours=2)
            env_live = self._init_git_repo(tmpdir + "_cli", prev_sunday.strftime("%Y-%m-%dT%H:%M:%S+00:00")) if False else None
            _ = env_live

        with tempfile.TemporaryDirectory() as tmp_cur:
            cur_year, cur_week, _ = datetime.datetime.now().isocalendar()
            cur_monday = datetime.datetime.fromisocalendar(cur_year, cur_week, 1)
            prev_commit_ts = (cur_monday - datetime.timedelta(hours=3)).strftime("%Y-%m-%dT%H:%M:%S")
            cur_commit_ts = (cur_monday + datetime.timedelta(hours=1)).strftime("%Y-%m-%dT%H:%M:%S")

            env2 = self._init_git_repo(tmp_cur, prev_commit_ts)
            with open(os.path.join(tmp_cur, "base.txt"), "w", encoding="utf-8") as fh:
                fh.write("base\n")
            subprocess.run(["git", "add", "."], cwd=tmp_cur, env=env2, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10001: prior week"], cwd=tmp_cur, env=env2, check=True, stdout=subprocess.DEVNULL)

            env2["GIT_AUTHOR_DATE"] = cur_commit_ts
            env2["GIT_COMMITTER_DATE"] = cur_commit_ts
            with open(os.path.join(tmp_cur, "illegal.py"), "w", encoding="utf-8") as fh:
                fh.write("bad = True\n")
            subprocess.run(["git", "add", "."], cwd=tmp_cur, env=env2, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(ceremony2): touch root file"], cwd=tmp_cur, env=env2, check=True, stdout=subprocess.DEVNULL)

            out_buf = io.StringIO()
            err_buf = io.StringIO()
            with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
                with self.assertRaises(SystemExit) as cm:
                    governance_cli_main(["--repo-root", tmp_cur, "--weekly", "--check-retro-allowlist"])
            self.assertEqual(cm.exception.code, 1)
            self.assertIn("--weekly resolved base-ref", out_buf.getvalue())
            self.assertIn("illegal.py", err_buf.getvalue())

        # Clean fallback when ALL commits are in the current ISO week (no pre-week commit)
        with tempfile.TemporaryDirectory() as tmp_fb:
            cur_year, cur_week, _ = datetime.datetime.now().isocalendar()
            cur_monday = datetime.datetime.fromisocalendar(cur_year, cur_week, 1)
            t1 = (cur_monday + datetime.timedelta(hours=1)).strftime("%Y-%m-%dT%H:%M:%S")
            t2 = (cur_monday + datetime.timedelta(hours=2)).strftime("%Y-%m-%dT%H:%M:%S")

            env3 = self._init_git_repo(tmp_fb, t1)
            with open(os.path.join(tmp_fb, "init.txt"), "w", encoding="utf-8") as fh:
                fh.write("init\n")
            subprocess.run(["git", "add", "."], cwd=tmp_fb, env=env3, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10001: init"], cwd=tmp_fb, env=env3, check=True, stdout=subprocess.DEVNULL)
            root_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp_fb, text=True).strip()

            env3["GIT_AUTHOR_DATE"] = t2
            env3["GIT_COMMITTER_DATE"] = t2
            os.makedirs(os.path.join(tmp_fb, "docs", "engineering", "retros"), exist_ok=True)
            with open(os.path.join(tmp_fb, "docs", "engineering", "retros", "Sprint_Review_and_Retro_ATT-2.md"), "w", encoding="utf-8") as fh:
                fh.write("# Retro\n")
            subprocess.run(["git", "add", "."], cwd=tmp_fb, env=env3, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "chore(ceremony2): valid retro"], cwd=tmp_fb, env=env3, check=True, stdout=subprocess.DEVNULL)

            fb_ref, fb_desc = resolve_weekly_base_ref(repo_root=tmp_fb)
            self.assertEqual(fb_ref, root_sha)
            self.assertIn("fallback", fb_desc)

    @tst("TST-PRO-154.3")
    def test_tst_pro_154_3_parse_diff_requirements_walks_back_to_working_tree_heading(self):
        """TST-PRO-154.3: parse_diff_requirements walks back >3 lines to ### REQ- and ignores Change History."""
        with tempfile.TemporaryDirectory() as tmpdir:
            env = self._init_git_repo(tmpdir)
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(req_dir, exist_ok=True)
            req_file = os.path.join(req_dir, "req_process_stability_part1.md")

            filler = "\n".join(f"• Invariant clause line {i}." for i in range(1, 20))
            base_content = (
                "# Living Requirements\n\n"
                "**Version**: 1.0.5  \n\n"
                "### REQ-STB-019: MainActivity Service Binding Safety [Verified]\n"
                "- **Tests**: `TST-STB-019`\n"
                f"{filler}\n"
                "2. *Structured Coroutine Scoping (`REQ-STB-019.2`)*:\n"
                "• Calls in `checkSensorBatteryOnStart` SHALL use `Dispatchers.IO`.\n"
                "• Tail invariant line.\n\n"
                "## Change History\n\n"
                "| Version | Date | Author | Ticket | Summary |\n"
                "| :--- | :--- | :--- | :--- | :--- |\n"
                "| `1.0.5` | 2026-12-01 | Agent | `ATT-9890` | Initial. |\n"
            )
            with open(req_file, "w", encoding="utf-8") as fh:
                fh.write(base_content)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9890: base"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            # Edit >20 lines below ### REQ-STB-019 AND edit Change History referencing REQ-PRO-999
            updated_content = base_content.replace("**Version**: 1.0.5", "**Version**: 1.0.6").replace(
                "• Calls in `checkSensorBatteryOnStart` SHALL use `Dispatchers.IO`.",
                "• Calls in `checkSensorBatteryOnLaunch` SHALL use `ioDispatcher`.",
            ) + "| `1.0.6` | 2026-12-04 | Agent | `ATT-9938` | Updated `REQ-PRO-999` note. |\n"
            with open(req_file, "w", encoding="utf-8") as fh:
                fh.write(updated_content)

            diff_text = subprocess.check_output(
                ["git", "diff", "HEAD", "--", "docs/requirements/"],
                cwd=tmpdir,
                text=True,
            )
            modified, added, deleted = parse_diff_requirements(diff_text, repo_root=tmpdir)
            self.assertEqual(modified, {"REQ-STB-019"})
            self.assertEqual(added, set())
            self.assertEqual(deleted, set())

            # Purely Change History edit (even citing **REQ-STB-019.2**) must NOT flag REQ-STB-019
            subprocess.run(["git", "checkout", "--", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            history_only = base_content.replace("**Version**: 1.0.5", "**Version**: 1.0.6") + (
                "| `1.0.6` | 2026-12-07 | Agent | `ATT-10123` | Documented **REQ-STB-019.2** history. |\n"
            )
            with open(req_file, "w", encoding="utf-8") as fh:
                fh.write(history_only)
            hist_diff = subprocess.check_output(
                ["git", "diff", "HEAD", "--", "docs/requirements/"],
                cwd=tmpdir,
                text=True,
            )
            h_mod, h_add, h_del = parse_diff_requirements(hist_diff, repo_root=tmpdir)
            self.assertEqual(h_mod, set())
            self.assertEqual(h_add, set())
            self.assertEqual(h_del, set())

    @tst("TST-PRO-154.4")
    def test_tst_pro_154_4_kw49_unbumped_req_remediation_headers_and_history(self):
        """TST-PRO-154.4: Verify KW49 unbumped requirement shards carry bumped versions and Change History entries."""
        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        expected = [
            ("docs/requirements/req_process_stability_part1.md", (1, 0, 8), ["ATT-9938", "334ce444", "REQ-STB-019.2"]),
            ("docs/requirements/req_ui_design_system_part4.md", (1, 0, 9), ["ATT-9938", "334ce444", "REQ-UI-356"]),
            ("docs/requirements/req_aftermath_periods.md", (1, 0, 96), ["ATT-10004", "3ab77399", "REQ-PER-032"]),
        ]
        for rel_path, min_ver, tokens in expected:
            with open(os.path.join(live_root, rel_path), "r", encoding="utf-8") as fh:
                text = fh.read()
            hdr = parse_work_product_header(text)
            ver_tuple = tuple(int(p) for p in hdr["version"].split("."))
            self.assertGreaterEqual(ver_tuple, min_ver, f"{rel_path} version {hdr['version']} < {min_ver}")
            self.assertTrue(hdr["has_history"], f"{rel_path} missing Change History")
            history_section = text.split("## Change History", 1)[-1]
            for tok in tokens:
                self.assertIn(tok, history_section, f"{rel_path} Change History missing '{tok}'")

    @tst("TST-PRO-162.3")
    def test_tst_pro_162_3_verify_test_evidence_accepts_merge_safety_manifest_and_rejects_failures(self):
        """TST-PRO-162.3 / ATT-10424: verify_test_evidence validates Merge-Safety Gate manifest + per-ticket SHA-256 bundles without synthetic sprint XMLs."""
        import hashlib

        with tempfile.TemporaryDirectory() as tmpdir:
            rel_dir = os.path.join(tmpdir, "docs", "releases", "sprint_2026-12-11_01_Früh")
            daily_dir = os.path.join(tmpdir, "docs", "releases", "sprint_2026-12-10_02_Spät")
            tkt_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence", "tickets", "ATT-10510")
            os.makedirs(rel_dir, exist_ok=True)
            os.makedirs(daily_dir, exist_ok=True)
            os.makedirs(tkt_dir, exist_ok=True)

            with open(os.path.join(daily_dir, "manifest.md"), "w", encoding="utf-8") as f:
                f.write("# Daily Manifest\n- **Tier-2 Mode**: `Daily Tier-2 Gate`\n")

            sum_path = os.path.join(tkt_dir, "evidence_summary.json")
            with open(sum_path, "w", encoding="utf-8") as f:
                json.dump({"ticket_key": "ATT-10510", "commit_sha": "abc12345", "verdict": "PASS"}, f)
            h = hashlib.sha256()
            with open(sum_path, "rb") as f:
                h.update(f.read())
            with open(os.path.join(tkt_dir, "manifest.json"), "w", encoding="utf-8") as f:
                json.dump({
                    "ticket_key": "ATT-10510",
                    "commit_sha": "abc12345",
                    "run_started_utc": "2026-12-11T04:00:00Z",
                    "files": {"evidence_summary.json": h.hexdigest()},
                }, f)

            ms_manifest = os.path.join(rel_dir, "manifest.md")
            with open(ms_manifest, "w", encoding="utf-8") as f:
                f.write(
                    "# Baseline Content Manifest: sprint/2026-12-11_01_Früh\n\n"
                    "- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`\n\n"
                    "## 2. Verification & Test Evidence\n"
                    "- **Test Evidence Artifact**: `N/A (Merge-Safety Gate)`\n"
                    "- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-10_02_Spät/manifest.md`\n"
                    "- **Per-Ticket Evidence Bundles**: 1\n"
                    "  - `ATT-10510`: `docs/engineering/test_evidence/tickets/ATT-10510/` — PASS\n"
                )

            ok_ms, diag_ms = verify_test_evidence(target_id="sprint/2026-12-11_01_Früh", repo_root=tmpdir)
            self.assertTrue(ok_ms, diag_ms)
            self.assertTrue(any("Merge-Safety Gate" in d for d in diag_ms))

            # Tampering evidence_summary.json fails SHA-256 verification
            with open(sum_path, "w", encoding="utf-8") as f:
                json.dump({"ticket_key": "ATT-10510", "commit_sha": "abc12345", "verdict": "FAIL"}, f)
            ok_tamper, diag_tamper = verify_test_evidence(target_id="sprint/2026-12-11_01_Früh", repo_root=tmpdir)
            self.assertFalse(ok_tamper)
            self.assertTrue(any("ERROR" in d for d in diag_tamper))

            # Daily Tier-2 manifest without sprint_*.json still requires sprint evidence
            with open(os.path.join(daily_dir, "manifest.md"), "w", encoding="utf-8") as f:
                f.write("# Daily\n- **Tier-2 Mode**: `Daily Tier-2 Gate`\n")
            ok_daily, diag_daily = verify_test_evidence(target_id="sprint/2026-12-10_02_Spät", repo_root=tmpdir)
            self.assertFalse(ok_daily)
            self.assertTrue(any("Missing test evidence record" in d for d in diag_daily))


class TestRequirementQualityGovernance(unittest.TestCase):
    """TST-PRO-161: SWE.1 requirement-quality rules (Q1-Q5), diff-scoping, retirement lifecycle & pilot shard (ATT-9522 / Finding C-08)."""

    @tst("TST-PRO-161.1")
    def test_tst_pro_161_1_coding_standards_and_q1_to_q5_rules(self):
        """TST-PRO-161.1: Verify §5.14 standard and Q1-Q5 positive/negative quality rule enforcement."""
        from verify_requirement_governance import evaluate_requirement_quality

        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        with open(os.path.join(live_root, "docs", "coding_standards.md"), "r", encoding="utf-8") as fh:
            std_text = fh.read()
        self.assertIn("### 5.14 Software Requirement Quality", std_text)
        for token in ("`Q1`", "`Q2`", "`Q3`", "`Q4`", "`Q5`", "[Retired]", "[Superseded]", "REQ-PRO-161"):
            self.assertIn(token, std_text)

        # Clean single-SHALL atomic REQ passes
        clean_atomic = (
            "### REQ-TRK-901: Clear Single Capability [Verified]\n"
            "- **Tests**: `TST-TRK-901`\n"
            "- **Priority**: High\n"
            "- **Type**: Functional\n"
            "- **Verification Method**: Unit\n"
            "- **Description**: The tracking cockpit SHALL display live heart rate in beats per minute.\n"
        )
        res_ok = evaluate_requirement_quality("REQ-TRK-901", clean_atomic)
        self.assertEqual(res_ok["errors"], [])
        self.assertEqual(res_ok["shall_count"], 1)

        # Clean numbered single-SHALL sub-REQs (including inline `SHALL` meta-reference & hierarchical .1.1) pass
        clean_sub = (
            "### REQ-PRO-902: Composite Process Spec [Planned]\n"
            "- **Tests**: `TST-PRO-902`\n"
            "- **Description**:\n"
            "  - **REQ-PRO-902.1.1**: The linter SHALL enforce single-`SHALL` atomicity.\n"
            "  - **REQ-PRO-902.2**: The gate SHALL report every violation deterministically.\n"
        )
        res_sub = evaluate_requirement_quality("REQ-PRO-902", clean_sub)
        self.assertEqual(res_sub["errors"], [])
        self.assertEqual(res_sub["sub_req_count"], 2)

        # Q1: Invalid status & missing Description
        bad_q1 = "### REQ-TRK-903: Bad Status [Drafting]\n- **Tests**: `TST-TRK-903`\n"
        errs_q1 = evaluate_requirement_quality("REQ-TRK-903", bad_q1)["errors"]
        self.assertTrue(any("Q1 [REQ-TRK-903]" in e and "canonical status" in e for e in errs_q1))
        self.assertTrue(any("Q1 [REQ-TRK-903]" in e and "Description" in e for e in errs_q1))

        # Q2: Un-subdivided multi-SHALL fails; bundled sub-REQ fails; 0-SHALL fails; SHALL + uppercase MUST fails
        bad_q2_unsub = (
            "### REQ-TRK-904: Bundled Mega REQ [Planned]\n"
            "- **Description**: The system SHALL record speed. The system SHALL record cadence.\n"
        )
        errs_q2_unsub = evaluate_requirement_quality("REQ-TRK-904", bad_q2_unsub)["errors"]
        self.assertTrue(any("Q2 [REQ-TRK-904]" in e and "Un-subdivided" in e for e in errs_q2_unsub))

        bad_q2_must = (
            "### REQ-TRK-904B: Smuggled Uppercase MUST [Planned]\n"
            "- **Description**:\n"
            "  - **REQ-TRK-904B.1**: The system SHALL record speed and MUST NEVER mutate GPS altitude.\n"
            "  - **REQ-TRK-904B.2**: Inline meta-token `MUST` SHALL be ignored when only one obligation exists.\n"
        )
        errs_q2_must = evaluate_requirement_quality("REQ-TRK-904B", bad_q2_must)["errors"]
        self.assertTrue(any("REQ-TRK-904B.1" in e and "bundles 2" in e for e in errs_q2_must))
        self.assertFalse(any("REQ-TRK-904B.2" in e for e in errs_q2_must))

        bad_q2_sub = (
            "### REQ-TRK-905: Bundled Sub-REQ [Planned]\n"
            "- **Description**:\n"
            "  - **REQ-TRK-905.1**: The system SHALL record speed and SHALL export CSV.\n"
            "  - **REQ-TRK-905.2**: Non-normative note without obligation.\n"
        )
        errs_q2_sub = evaluate_requirement_quality("REQ-TRK-905", bad_q2_sub)["errors"]
        self.assertTrue(any("REQ-TRK-905.1" in e and "bundles 2" in e for e in errs_q2_sub))
        self.assertTrue(any("REQ-TRK-905.2" in e and "0 normative" in e for e in errs_q2_sub))

        # Q3: Implementation-detail & process-constraint leakage in Product REQ fails (incl. backticked LoC & getMainLooper)
        bad_q3 = (
            "### REQ-TRK-906: Leaked Implementation [Planned]\n"
            "- **Description**:\n"
            "  - **REQ-TRK-906.1**: The engine SHALL launch via `CoroutineStart.LAZY` using `CAS` on `Dispatchers.IO` and `Looper.getMainLooper()`.\n"
            "  - **REQ-TRK-906.2**: The change SHALL stay `<= 1,500` LoC with `0 edits to` TrackerService.\n"
        )
        errs_q3 = evaluate_requirement_quality("REQ-TRK-906", bad_q3)["errors"]
        self.assertTrue(any("CoroutineStart.LAZY" in e for e in errs_q3))
        self.assertTrue(any("CAS" in e for e in errs_q3))
        self.assertTrue(any("Dispatchers.IO" in e for e in errs_q3))
        self.assertTrue(any("getMainLooper" in e for e in errs_q3))
        self.assertTrue(any("LoC ceiling" in e for e in errs_q3))
        self.assertTrue(any("zero-edits" in e for e in errs_q3))

        # Q4: Unverifiable/placeholder wording fails
        bad_q4 = (
            "### REQ-TRK-907: Vague Requirement [Planned]\n"
            "- **Description**: The UI SHALL render metrics, etc. in a user-friendly way (TBD).\n"
        )
        errs_q4 = evaluate_requirement_quality("REQ-TRK-907", bad_q4)["errors"]
        self.assertTrue(any("Q4 [REQ-TRK-907]" in e and "etc." in e for e in errs_q4))
        self.assertTrue(any("Q4 [REQ-TRK-907]" in e and "user-friendly" in e for e in errs_q4))
        self.assertTrue(any("Q4 [REQ-TRK-907]" in e and "TBD" in e for e in errs_q4))

        # Q5: Retired title still [Verified] fails; [Retired]/[Superseded] without pointer fails; valid archive passes
        bad_q5_active = (
            "### REQ-CON-908: Old Simulator (Retired in ATT-8672) [Verified]\n"
            "- **Description**: The simulator SHALL be absent.\n"
        )
        errs_q5_active = evaluate_requirement_quality("REQ-CON-908", bad_q5_active)["errors"]
        self.assertTrue(any("Q5 [REQ-CON-908]" in e and "Retired" in e for e in errs_q5_active))

        bad_q5_missing_ptr = (
            "### REQ-CON-909: Merged Delta [Superseded]\n"
            "- **Description**: Consolidated into owning feature REQ.\n"
        )
        errs_q5_ptr = evaluate_requirement_quality("REQ-CON-909", bad_q5_missing_ptr)["errors"]
        self.assertTrue(any("Q5 [REQ-CON-909]" in e and "Superseded By" in e for e in errs_q5_ptr))

        good_q5_retired = (
            "### REQ-CON-910: Old Simulator [Retired]\n"
            "- **Retired By**: `ATT-8672`\n"
            "- **Description**: Permanently excised in `ATT-8672`; archived for traceability.\n"
        )
        self.assertEqual(evaluate_requirement_quality("REQ-CON-910", good_q5_retired)["errors"], [])

        good_q5_superseded = (
            "### REQ-CON-911: Old Delta [Superseded]\n"
            "- **Superseded By**: `REQ-CON-032`\n"
            "- **Description**: Consolidated into `REQ-CON-032`; archived for traceability.\n"
        )
        self.assertEqual(evaluate_requirement_quality("REQ-CON-911", good_q5_superseded)["errors"], [])

    @tst("TST-PRO-161.2")
    def test_tst_pro_161_2_diff_scoping_ignores_untouched_legacy_reqs(self):
        """TST-PRO-161.2: Diff-scoped verify_requirement_quality ignores untouched legacy violations and flags touched REQs."""
        from verify_requirement_governance import verify_requirement_quality

        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(req_dir, exist_ok=True)
            shard_path = os.path.join(req_dir, "req_sample.md")

            legacy_content = (
                "# Sample Shard\n\n"
                "### REQ-TRK-001: Legacy Unstructured Requirement [Verified]\n"
                "- **Tests**: `TST-TRK-001`\n"
                "- **Rationale**: Legacy entry lacking Description with `CoroutineStart.LAZY` and multiple SHALL SHALL.\n"
            )
            with open(shard_path, "w", encoding="utf-8") as fh:
                fh.write(legacy_content)

            env = dict(os.environ)
            env.update({
                "GIT_AUTHOR_NAME": "Test",
                "GIT_AUTHOR_EMAIL": "test@example.com",
                "GIT_COMMITTER_NAME": "Test",
                "GIT_COMMITTER_EMAIL": "test@example.com",
            })
            subprocess.run(["git", "init"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "base"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            # Adding a clean new REQ leaves untouched legacy REQ-TRK-001 unflagged -> PASS
            clean_addition = legacy_content + (
                "\n### REQ-TRK-002: Clean New Feature [Planned]\n"
                "- **Tests**: `TST-TRK-002`\n"
                "- **Description**: The tracker SHALL publish calibrated altitude at 1 Hz.\n"
            )
            with open(shard_path, "w", encoding="utf-8") as fh:
                fh.write(clean_addition)

            ok_clean, diag_clean, rep_clean = verify_requirement_quality(repo_root=tmpdir, base_ref="HEAD")
            self.assertTrue(ok_clean, f"Unexpected failure: {diag_clean}")
            self.assertEqual(rep_clean["checked_reqs"], ["REQ-TRK-002"])

            # Adding a violating REQ fails deterministically while still not flagging untouched REQ-TRK-001
            bad_addition = clean_addition + (
                "\n### REQ-TRK-003: Bad New Feature [Planned]\n"
                "- **Tests**: `TST-TRK-003`\n"
                "- **Description**: The service SHALL use `CAS` and SHALL stay `<= 1,500 LoC`.\n"
            )
            with open(shard_path, "w", encoding="utf-8") as fh:
                fh.write(bad_addition)

            ok_bad, diag_bad, rep_bad = verify_requirement_quality(repo_root=tmpdir, base_ref="HEAD")
            self.assertFalse(ok_bad)
            self.assertEqual(sorted(rep_bad["checked_reqs"]), ["REQ-TRK-002", "REQ-TRK-003"])
            self.assertNotIn("REQ-TRK-001", rep_bad["checked_reqs"])
            self.assertTrue(any("Q2 [REQ-TRK-003]" in d for d in diag_bad))
            self.assertTrue(any("Q3 [REQ-TRK-003]" in d for d in diag_bad))

            # Capability-section header / subtitle edits MUST halt/reset at '^## (?!REQ-)' and never
            # attribute to a preceding untouched legacy REQ (Bounce 1 Finding 4 regression guard).
            from verify_requirement_governance import _find_enclosing_req_in_lines

            sectioned_base = (
                "# Sample Shard\n\n"
                "## 1. Legacy Capability\n\n"
                "### REQ-CON-028: Legacy Untouched Requirement [Verified]\n"
                "- **Tests**: `TST-CON-028`\n"
                "- **Rationale**: Legacy entry lacking Description.\n\n"
                "---\n\n"
                "## 2. Second Capability\n"
                "_Original capability subtitle._\n\n"
                "### REQ-CON-031: Second Feature [Verified]\n"
                "- **Tests**: `TST-CON-031`\n"
                "- **Description**: The radar controller SHALL emit state updates.\n"
            )
            with open(shard_path, "w", encoding="utf-8") as fh:
                fh.write(sectioned_base)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "sectioned base"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            lines_sec = sectioned_base.splitlines()
            subtitle_idx_1based = next(
                idx for idx, ln in enumerate(lines_sec, 1) if "_Original capability subtitle._" in ln
            )
            self.assertEqual(_find_enclosing_req_in_lines(lines_sec, subtitle_idx_1based), (None, False))

            # Edit only the capability subtitle under '## 2. Second Capability'
            sectioned_edit = sectioned_base.replace(
                "_Original capability subtitle._",
                "_Updated capability subtitle._",
            )
            with open(shard_path, "w", encoding="utf-8") as fh:
                fh.write(sectioned_edit)

            cap_diff = subprocess.check_output(
                ["git", "diff", "HEAD", "--", "docs/requirements/"],
                cwd=tmpdir,
                text=True,
            )
            cap_mod, cap_add, cap_del = parse_diff_requirements(cap_diff, repo_root=tmpdir)
            self.assertEqual(cap_mod, set())
            self.assertEqual(cap_add, set())
            self.assertEqual(cap_del, set())

            # Also verify pure context-line parsing (without working-tree walkback) resets on '## <N>. ...'
            synthetic_ctx_diff = (
                "diff --git a/docs/requirements/req_sample.md b/docs/requirements/req_sample.md\n"
                "--- a/docs/requirements/req_sample.md\n"
                "+++ b/docs/requirements/req_sample.md\n"
                "@@ -10,6 +10,6 @@ ### REQ-CON-028: Legacy Untouched Requirement [Verified]\n"
                " - **Rationale**: Legacy entry.\n"
                " \n"
                " ## 2. Second Capability\n"
                "-_Original capability subtitle._\n"
                "+_Updated capability subtitle._\n"
                " \n"
            )
            ctx_mod, ctx_add, ctx_del = parse_diff_requirements(synthetic_ctx_diff, repo_root=None)
            self.assertEqual(ctx_mod, set())
            self.assertEqual(ctx_add, set())
            self.assertEqual(ctx_del, set())

            ok_cap, diag_cap, rep_cap = verify_requirement_quality(repo_root=tmpdir, base_ref="HEAD")
            self.assertTrue(ok_cap, f"Capability subtitle edit falsely flagged legacy REQ: {diag_cap}")
            self.assertEqual(rep_cap["checked_reqs"], [])

    @tst("TST-PRO-161.3")
    def test_tst_pro_161_3_retired_and_superseded_master_table_parity(self):
        """TST-PRO-161.3: [Retired] and [Superseded] headings preserve 4-column master-table parity without inflating Planned."""
        from verify_requirement_governance import (
            recalculate_master_index_tables,
            verify_master_table_parity,
            verify_requirement_evidence_status,
        )

        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir, exist_ok=True)
            os.makedirs(tst_dir, exist_ok=True)

            with open(os.path.join(req_dir, "req_pilot.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "# Pilot Shard\n"
                    "**Document ID**: `DOC-REQ-PILOT`\n"
                    "**Version**: 1.0.0\n"
                    "**Status**: Reviewed\n"
                    "**Total Requirements**: 4\n\n"
                    "### REQ-PLT-001: Active Feature [Verified]\n"
                    "- **Tests**: `TST-PLT-001`\n"
                    "- **Description**: The system SHALL compute metric.\n\n"
                    "### REQ-PLT-002: Planned Feature [Planned]\n"
                    "- **Tests**: `TST-PLT-002`\n"
                    "- **Description**: The system SHALL export metric.\n\n"
                    "### REQ-PLT-003: Excised Feature [Retired]\n"
                    "- **Retired By**: `ATT-8672`\n"
                    "- **Tests**: `TST-PLT-003`\n"
                    "- **Description**: Retired in ATT-8672.\n\n"
                    "### REQ-PLT-004: Consolidated Delta [Superseded]\n"
                    "- **Superseded By**: `REQ-PLT-001`\n"
                    "- **Tests**: `TST-PLT-004`\n"
                    "- **Description**: Consolidated into REQ-PLT-001.\n"
                )
            with open(os.path.join(tst_dir, "tst_pilot.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "# Pilot Tests\n"
                    "**Total Tests**: 1\n\n"
                    "### TST-PLT-001: Active Feature Test [Verified]\n"
                    "- **Requirement(s)**: `REQ-PLT-001`\n"
                )
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "# Requirements\n"
                    "This master index links to the 1 domain-sharded requirement files.\n\n"
                    "| Domain Shard | Scope | Prefixes | Total | Verified | Implemented | Planned / Open |\n"
                    "| :--- | :--- | :--- | :---: | :---: | :---: | :---: |\n"
                    "| [Pilot](requirements/req_pilot.md) | Pilot | `PLT` | 0 | 0 | 0 | 0 |\n\n"
                    "**Total Living Requirements**: 0 across 1 domain shards.\n"
                )
            with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "# Tests\n"
                    "This master index links to the 1 domain-sharded test files.\n\n"
                    "| Domain Shard | Scope | Prefixes | Total | Verified | Implemented | Planned / Open |\n"
                    "| :--- | :--- | :--- | :---: | :---: | :---: | :---: |\n"
                    "| [Pilot](tests/tst_pilot.md) | Pilot | `PLT` | 0 | 0 | 0 | 0 |\n\n"
                    "**Total Living Tests**: 0 across 1 domain shards.\n"
                )

            recalculate_master_index_tables(repo_root=tmpdir)
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "r", encoding="utf-8") as fh:
                master = fh.read()
            # Total=4, Verified=1, Implemented=0, Planned=1 (2 retired/superseded excluded from Planned!)
            self.assertIn("| 4 | 1 | 0 | 1 |", master)

            ok_p, errs_p = verify_master_table_parity(repo_root=tmpdir)
            self.assertTrue(ok_p, f"Master parity failed: {errs_p}")

            # Retired/Superseded REQs are not treated as ungrounded [Verified]
            ok_e, diag_e = verify_requirement_evidence_status(repo_root=tmpdir, fail_on_unverified=True)
            self.assertTrue(ok_e, f"Evidence status failed: {diag_e}")

    @tst("TST-PRO-161.4")
    def test_tst_pro_161_4_pilot_domain_shard_is_feature_structured_and_zero_violations(self):
        """TST-PRO-161.4: Verify live pilot shard req_tracking_cockpit_part2.md passes Q1-Q5 with 0 violations and retired/superseded hygiene."""
        from verify_requirement_governance import verify_requirement_quality

        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        pilot_path = os.path.join(live_root, "docs", "requirements", "req_tracking_cockpit_part2.md")
        with open(pilot_path, "r", encoding="utf-8") as fh:
            pilot_text = fh.read()

        # Feature capability sections + archive section present
        self.assertIn("## 1. Rearview Radar Hardware Acquisition", pilot_text)
        self.assertIn("## 7. Tracking Cockpit Recovery, Lifecycle & Sparklines", pilot_text)
        self.assertIn("## 8. Retired & Superseded Requirements (Traceability Archive)", pilot_text)
        self.assertLessEqual(len(pilot_text.splitlines()), 4000)

        # All >= 50 pilot shard REQs pass Q1-Q5 with 0 violations (one-directional lower bound, ATT-10515)
        all_pilot_ids = re.findall(r"^### (REQ-[A-Z0-9_-]+):", pilot_text, flags=re.MULTILINE)
        self.assertGreaterEqual(len(all_pilot_ids), 50)
        ok, diag, rep = verify_requirement_quality(
            repo_root=live_root,
            req_ids=all_pilot_ids,
            req_shards=["req_tracking_cockpit_part2.md"],
        )
        self.assertTrue(ok, f"Pilot shard has Q1-Q5 violations: {diag}")
        self.assertEqual(rep["violations"], [])

        # REQ-CON-029 formally [Retired]; 13 consolidated deltas formally [Superseded]
        self.assertEqual(rep["per_req"]["REQ-CON-029"]["status"], "Retired")
        expected_superseded = {
            "REQ-CON-037", "REQ-CON-038", "REQ-CON-039", "REQ-CON-040",
            "REQ-CON-042", "REQ-CON-044", "REQ-CON-046", "REQ-CON-047",
            "REQ-TRK-073", "REQ-FIL-018", "REQ-FIL-019", "REQ-FIL-020", "REQ-TRK-080",
        }
        for sid in expected_superseded:
            self.assertEqual(rep["per_req"][sid]["status"], "Superseded", f"{sid} must be [Superseded]")

        # Legacy missing-description exemption set is completely eliminated post-Wave 4 (ATT-10447)
        import verify_requirement_governance as vrg_mod
        self.assertFalse(hasattr(vrg_mod, "LEGACY_MISSING_DESCRIPTION_REQS"))

    @tst("TST-PRO-161.5")
    def test_tst_pro_161_5_repo_wide_q1_to_q5_activation_and_zero_legacy_exemptions(self):
        """TST-PRO-161.5: Wave 4 completion removes LEGACY_MISSING_DESCRIPTION_REQS and activates repo-wide Q1-Q5 enforcement."""
        import verify_requirement_governance as vrg_mod

        # 1. LEGACY_MISSING_DESCRIPTION_REQS completely removed; live repo has 0 missing descriptions
        self.assertFalse(hasattr(vrg_mod, "LEGACY_MISSING_DESCRIPTION_REQS"))
        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        desc_ok, desc_diag, desc_rep = vrg_mod.verify_req_descriptions(repo_root=live_root, fail_on_missing=True)
        self.assertTrue(desc_ok, f"verify_req_descriptions failed: {desc_diag}")
        self.assertEqual(desc_rep["missing_count"], 0)
        self.assertEqual(desc_rep["baseline_count"], 0)

        # 2. Synthetic repo: check_all=True and CLI --check-req-quality / --all catch violations in untouched shards
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(req_dir, exist_ok=True)
            shard_path = os.path.join(req_dir, "req_untouched.md")
            with open(shard_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "# Untouched Shard\n\n"
                    "### REQ-UI-901: Bad Untouched Requirement [Verified]\n"
                    "- **Tests**: `TST-UI-901`\n"
                    "- **Description**: The view SHALL use `StateFlow` and SHALL render fast enough.\n"
                )
            env = dict(os.environ)
            env.update({
                "GIT_AUTHOR_NAME": "Test",
                "GIT_AUTHOR_EMAIL": "test@example.com",
                "GIT_COMMITTER_NAME": "Test",
                "GIT_COMMITTER_EMAIL": "test@example.com",
            })
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10447: baseline"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            # Full-repo check_all=True catches untouched Q2/Q3/Q4 violations even with clean working tree
            ok_all, diag_all, rep_all = vrg_mod.verify_requirement_quality(repo_root=tmpdir, check_all=True)
            self.assertFalse(ok_all)
            self.assertEqual(rep_all["mode"], "all")
            self.assertEqual(rep_all["checked_reqs"], ["REQ-UI-901"])
            self.assertTrue(any("Q2 [REQ-UI-901]" in d for d in diag_all))
            self.assertTrue(any("Q3 [REQ-UI-901]" in d for d in diag_all))
            self.assertTrue(any("Q4 [REQ-UI-901]" in d for d in diag_all))

            # CLI default --check-req-quality (no --base-ref) and --check-req-quality --all both fail on untouched violations
            for cli_args in (
                ["--repo-root", tmpdir, "--check-req-quality"],
                ["--repo-root", tmpdir, "--check-req-quality", "--all"],
            ):
                out_buf, err_buf = io.StringIO(), io.StringIO()
                with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
                    with self.assertRaises(SystemExit) as cm:
                        governance_cli_main(cli_args)
                self.assertEqual(cm.exception.code, 1, f"Expected exit 1 for {cli_args}, got {cm.exception.code}")
                self.assertIn("Q2 [REQ-UI-901]", err_buf.getvalue())

            # Diff-scoped CLI (--check-req-quality --base-ref HEAD) remains clean when no files changed
            out_buf, err_buf = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
                with self.assertRaises(SystemExit) as cm_diff:
                    governance_cli_main(["--repo-root", tmpdir, "--check-req-quality", "--base-ref", "HEAD"])
            self.assertEqual(cm_diff.exception.code, 0, f"stderr: {err_buf.getvalue()}")

        # 3. Live repository passes full-repo Q1-Q5 across ALL shards with 0 violations
        ok_live, diag_live, rep_live = vrg_mod.verify_requirement_quality(repo_root=live_root, check_all=True)
        self.assertTrue(ok_live, f"Live repo Q1-Q5 failed: {diag_live[:10]}")
        self.assertEqual(rep_live["violations"], [])
        self.assertGreaterEqual(rep_live["scanned_shards"], 19)
        self.assertGreaterEqual(len(rep_live["checked_reqs"]), 1550)

    @tst("TST-PRO-153.3")
    def test_verify_ticket_evidence_bundle_enforces_commit_or_integrated_commit_ancestry(self):
        """ATT-10512 / C50-02 AC 2: verify_ticket_evidence_bundle fails when neither commit nor integrated_commit is an ancestor of HEAD."""
        import hashlib
        from tools import auto_gate
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.name", "Tester"], cwd=tmp, check=True)
            subprocess.run(["git", "config", "user.email", "tester@example.com"], cwd=tmp, check=True)
            with open(os.path.join(tmp, "README.md"), "w", encoding="utf-8") as f:
                f.write("base\n")
            subprocess.run(["git", "add", "README.md"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "base"], cwd=tmp, check=True, capture_output=True)
            sprint_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp, text=True).strip()

            # Create an orphaned pre-squash commit on a temporary branch and delete the branch
            subprocess.run(["git", "checkout", "-b", "feature/ATT-10599"], cwd=tmp, check=True, capture_output=True)
            with open(os.path.join(tmp, "work.txt"), "w", encoding="utf-8") as f:
                f.write("work\n")
            subprocess.run(["git", "add", "work.txt"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "pre-squash"], cwd=tmp, check=True, capture_output=True)
            orphan_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp, text=True).strip()

            subprocess.run(["git", "checkout", "develop"], cwd=tmp, check=True, capture_output=True)
            subprocess.run(["git", "branch", "-D", "feature/ATT-10599"], cwd=tmp, check=True, capture_output=True)

            xml_src = os.path.join(tmp, "TEST-com.example.AncTest.xml")
            with open(xml_src, "w", encoding="utf-8") as xf:
                xf.write('<testsuite name="com.example.AncTest" tests="1" failures="0" errors="0"><testcase classname="com.example.AncTest" name="t0"/></testsuite>')

            def _write_bundle(ticket_key, commit_sha, run_started_utc, integrated_commit=None):
                res = {
                    "ticket_key": ticket_key,
                    "risk_tier": "tier-b",
                    "commit_sha": commit_sha,
                    "integrated_commit": integrated_commit,
                    "run_started_utc": run_started_utc,
                    "ui_touching": False,
                    "verdict": "PASS",
                    "android_xml_files": [xml_src],
                    "android_test_summary": {"passed": True, "ran": 1},
                    "python_test_summary": {"passed": True, "ran": 0},
                    "checks": [],
                }
                ok, _, msgs = auto_gate.build_evidence_bundle(res, repo_root=tmp)
                self.assertTrue(ok, msgs)

            # 1. Pre-cutoff bundle with orphan SHA is grandfathered by default, rejected if require_ancestry=True
            _write_bundle("ATT-10400", orphan_sha, "2026-12-10T10:00:00+00:00")
            ok_pre, msgs_pre = vrg.verify_ticket_evidence_bundle("ATT-10400", repo_root=tmp, require_provenance=True)
            self.assertTrue(ok_pre, msgs_pre)
            ok_pre_strict, msgs_pre_strict = vrg.verify_ticket_evidence_bundle(
                "ATT-10400", repo_root=tmp, require_provenance=True, require_ancestry=True
            )
            self.assertFalse(ok_pre_strict)
            self.assertTrue(any("ancestor of HEAD" in m for m in msgs_pre_strict), msgs_pre_strict)

            # 1b. Bootstrap-exempt ATT-10512 / ATT-8977 without integrated_commit passes even post-cutoff
            # (simulates pre-ATT-10512 --merge-ticket squashing ATT-10512 before reconciliation code lands),
            # while stamping a non-ancestral integrated_commit on ATT-10512 still fails immediately.
            _write_bundle("ATT-10512", orphan_sha, "2026-12-13T21:30:00+00:00")
            ok_boot, msgs_boot = vrg.verify_ticket_evidence_bundle("ATT-10512", repo_root=tmp, require_provenance=True)
            self.assertTrue(ok_boot, msgs_boot)

            # 2. Post-cutoff non-exempt bundle with orphan commit_sha and no integrated_commit MUST fail
            _write_bundle("ATT-10599", orphan_sha, "2026-12-13T21:30:00+00:00")
            ok_orp, msgs_orp = vrg.verify_ticket_evidence_bundle("ATT-10599", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_orp)
            self.assertTrue(any("Neither commit" in m and "ancestor of HEAD" in m for m in msgs_orp), msgs_orp)

            # 3. Post-cutoff bundle with orphan commit_sha AND ancestral integrated_commit PASSES (even pre-21:00Z!)
            _write_bundle("ATT-10598", orphan_sha, "2026-12-13T16:00:00+00:00", integrated_commit=sprint_sha)
            ok_int, msgs_int = vrg.verify_ticket_evidence_bundle("ATT-10598", repo_root=tmp, require_provenance=True)
            self.assertTrue(ok_int, msgs_int)

            # 3b. Asymmetric integrated_commit (present only in manifest.json, absent in evidence_summary.json) MUST fail
            _write_bundle("ATT-10597", orphan_sha, "2026-12-13T16:00:00+00:00")
            b_asym = os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-10597")
            with open(os.path.join(b_asym, "manifest.json"), "r", encoding="utf-8") as mf:
                man_asym = json.load(mf)
            man_asym["integrated_commit"] = sprint_sha
            with open(os.path.join(b_asym, "manifest.json"), "w", encoding="utf-8") as mf:
                json.dump(man_asym, mf, indent=2, sort_keys=True)
            ok_asym, msgs_asym = vrg.verify_ticket_evidence_bundle("ATT-10597", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_asym)
            self.assertTrue(any("integrated_commit asymmetry" in m for m in msgs_asym), msgs_asym)

            # 4. Tampered integrated_commit mismatch between manifest.json and evidence_summary.json fails
            bdir = os.path.join(tmp, "docs", "engineering", "test_evidence", "tickets", "ATT-10598")
            with open(os.path.join(bdir, "manifest.json"), "r", encoding="utf-8") as mf:
                man = json.load(mf)
            man["integrated_commit"] = orphan_sha
            with open(os.path.join(bdir, "manifest.json"), "w", encoding="utf-8") as mf:
                json.dump(man, mf, indent=2, sort_keys=True)
            ok_mis, msgs_mis = vrg.verify_ticket_evidence_bundle("ATT-10598", repo_root=tmp, require_provenance=True)
            self.assertFalse(ok_mis)
            self.assertTrue(any("integrated_commit" in m and "does not match" in m for m in msgs_mis), msgs_mis)

    @tst("TST-PRO-153.3")
    def test_verify_test_evidence_enforces_weekly_ancestry_and_manifest_integrity(self):
        """ATT-10512 / C50-01 AC 2: verify_test_evidence enforces weekly commit/integrated_commit ancestry and manifest SHA-256."""
        import hashlib
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.name", "Tester"], cwd=tmp, check=True)
            subprocess.run(["git", "config", "user.email", "tester@example.com"], cwd=tmp, check=True)
            with open(os.path.join(tmp, "README.md"), "w", encoding="utf-8") as f:
                f.write("base\n")
            subprocess.run(["git", "add", "README.md"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "base"], cwd=tmp, check=True, capture_output=True)
            develop_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp, text=True).strip()

            subprocess.run(["git", "checkout", "-b", "feature/ATT-W1"], cwd=tmp, check=True, capture_output=True)
            with open(os.path.join(tmp, "w.txt"), "w", encoding="utf-8") as f:
                f.write("w\n")
            subprocess.run(["git", "add", "w.txt"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "orphan"], cwd=tmp, check=True, capture_output=True)
            orphan_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp, text=True).strip()
            subprocess.run(["git", "checkout", "develop"], cwd=tmp, check=True, capture_output=True)
            subprocess.run(["git", "branch", "-D", "feature/ATT-W1"], cwd=tmp, check=True, capture_output=True)

            ev_dir = os.path.join(tmp, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)

            def _write_weekly(stem, commit, ts, integrated_commit=None, manifest_integrated_commit=None, with_manifest=True):
                jp = os.path.join(ev_dir, f"{stem}.json")
                mp = os.path.join(ev_dir, f"{stem}.md")
                payload = {
                    "target": stem,
                    "commit": commit,
                    "timestamp": ts,
                    "overall_result": "PASS",
                    "unit_tests": {"total": 10, "passed": 10, "failures": 0, "errors": 0, "skipped": 0},
                }
                if integrated_commit:
                    payload["integrated_commit"] = integrated_commit
                with open(jp, "w", encoding="utf-8") as f:
                    json.dump(payload, f, indent=2)
                with open(mp, "w", encoding="utf-8") as f:
                    f.write(f"# {stem}\n")
                if with_manifest:
                    with open(jp, "rb") as jfh:
                        j_sha = hashlib.sha256(jfh.read()).hexdigest()
                    with open(mp, "rb") as mfh:
                        m_sha = hashlib.sha256(mfh.read()).hexdigest()
                    man = {
                        "schema_version": "1.0.0",
                        "target": stem,
                        "commit_sha": commit,
                        "timestamp_utc": ts,
                        "files": {
                            f"{stem}.json": j_sha,
                            f"{stem}.md": m_sha,
                        },
                    }
                    m_ic = manifest_integrated_commit if manifest_integrated_commit is not None else integrated_commit
                    if m_ic:
                        man["integrated_commit"] = m_ic
                    with open(os.path.join(ev_dir, f"{stem}.manifest.json"), "w", encoding="utf-8") as f:
                        json.dump(man, f, indent=2)

            # 1. Post-cutoff dangling commit without integrated_commit fails
            _write_weekly("weekly_2026_KW51", orphan_sha, "2026-12-13T21:30:00+00:00")
            ok_bad, msgs_bad = vrg.verify_test_evidence(target_id="weekly_2026_KW51", repo_root=tmp)
            self.assertFalse(ok_bad)
            self.assertTrue(any("ancestor of HEAD" in m for m in msgs_bad), msgs_bad)

            # 1b. Manifest-only integrated_commit (absent from weekly JSON) is rejected as asymmetric
            _write_weekly(
                "weekly_2026_KW51", orphan_sha, "2026-12-13T21:30:00+00:00",
                integrated_commit=None, manifest_integrated_commit=develop_sha,
            )
            ok_asym, msgs_asym = vrg.verify_test_evidence(target_id="weekly_2026_KW51", repo_root=tmp)
            self.assertFalse(ok_asym)
            self.assertTrue(any("asymmetric" in m for m in msgs_asym), msgs_asym)

            # 2. Adding ancestral integrated_commit in both JSON & manifest passes
            _write_weekly("weekly_2026_KW51", orphan_sha, "2026-12-13T21:30:00+00:00", integrated_commit=develop_sha)
            ok_good, msgs_good = vrg.verify_test_evidence(target_id="weekly_2026_KW51", repo_root=tmp)
            self.assertTrue(ok_good, msgs_good)

            # 3. Tampering weekly JSON fails SHA-256 manifest verification
            with open(os.path.join(ev_dir, "weekly_2026_KW51.json"), "a", encoding="utf-8") as f:
                f.write("\n")
            ok_tamp, msgs_tamp = vrg.verify_test_evidence(target_id="weekly_2026_KW51", repo_root=tmp)
            self.assertFalse(ok_tamp)
            self.assertTrue(any("SHA-256 mismatch" in m for m in msgs_tamp), msgs_tamp)


class TestWeeklyGovernanceNoiseElimination(unittest.TestCase):
    """ATT-10513 (G50-01 / C50-03): REQ-PRO-164 / TST-PRO-164."""

    @staticmethod
    def _git_env(commit_date):
        env = os.environ.copy()
        env.update({
            "GIT_AUTHOR_NAME": "Test Runner",
            "GIT_AUTHOR_EMAIL": "runner@example.com",
            "GIT_COMMITTER_NAME": "Test Runner",
            "GIT_COMMITTER_EMAIL": "runner@example.com",
            "GIT_AUTHOR_DATE": commit_date,
            "GIT_COMMITTER_DATE": commit_date,
        })
        return env

    @staticmethod
    def _write_po_sessions(tmpdir, rows):
        rev_dir = os.path.join(tmpdir, "docs", "engineering", "reviews")
        os.makedirs(rev_dir, exist_ok=True)
        path = os.path.join(rev_dir, "po_sessions.jsonl")
        with open(path, "w", encoding="utf-8") as fh:
            for row in rows:
                fh.write(json.dumps(row, sort_keys=True) + "\n")
        return path

    @staticmethod
    def _write_governed_doc(path, version, status, approver, baseline_line=None, tip_line=None, body="Body v1."):
        os.makedirs(os.path.dirname(path), exist_ok=True)
        extra = ""
        if baseline_line is not None:
            extra += f"**Last-Approved-Baseline**: {baseline_line}  \n"
        if tip_line is not None:
            extra += f"**Working-Tip-State**: {tip_line}  \n"
        content = (
            "# Governed Doc\n\n"
            "**Document ID**: `DOC-STD-TEST`  \n"
            f"**Version**: {version}  \n"
            f"**Status**: {status}  \n"
            f"**Approver**: {approver}  \n"
            f"{extra}\n"
            f"## 1. Scope\n{body}\n\n"
            "## Change History\n\n"
            "| Version | Date | Author | Ticket | Summary |\n"
            "| :--- | :--- | :--- | :--- | :--- |\n"
            f"| `{version}` | 2026-12-10 | Test | `ATT-10513` | Update. |\n"
        )
        with open(path, "w", encoding="utf-8") as fh:
            fh.write(content)

    @tst("TST-PRO-164.1")
    def test_tst_pro_164_1_po_baseline_followed_by_autonomous_edits_passes(self):
        """TST-PRO-164.1: PO Human-Approved baseline commit followed by autonomous doc edits passes headers & --weekly."""
        with tempfile.TemporaryDirectory() as tmpdir:
            cur_year, cur_week, _ = datetime.datetime.now().isocalendar()
            cur_monday = datetime.datetime.fromisocalendar(cur_year, cur_week, 1)
            t_pre = (cur_monday - datetime.timedelta(hours=4)).strftime("%Y-%m-%dT%H:%M:%S+01:00")
            t_po = (cur_monday + datetime.timedelta(hours=9)).strftime("%Y-%m-%dT%H:%M:%S+01:00")
            t_auto1 = (cur_monday + datetime.timedelta(hours=20)).strftime("%Y-%m-%dT%H:%M:%S+01:00")
            t_auto2 = (cur_monday + datetime.timedelta(hours=36)).strftime("%Y-%m-%dT%H:%M:%S+01:00")

            env = self._git_env(t_pre)
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            doc_path = os.path.join(tmpdir, "docs", "coding_standards.md")
            doc_legacy_app = os.path.join(tmpdir, "docs", "design_guidelines.md")
            self._write_governed_doc(doc_path, "1.0.0", "Reviewed", "Pending PO Sign-Off", body="Pre-week body.")
            self._write_governed_doc(doc_legacy_app, "1.0.0", "Approved", "Rainer Blind (PO)", body="Already Approved pre-week.")
            kw48_np = {"iso_week": "2026-KW48", "status": "NOT_PERFORMED", "minutes": 0}
            self._write_po_sessions(tmpdir, [kw48_np])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10000: pre-week"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            base_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            base_short = base_sha[:8]

            # Commit 1: PO baseline sign-off with Human-Approved trailer (append-only!)
            env = self._git_env(t_po)
            kw49_trailer = f"Human-Approved: Rainer Blind (PO) 2026-12-07 baseline={base_sha}"
            kw49_rec = {
                "iso_week": "2026-KW49",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": base_sha,
                "minutes": 35.0,
                "human_approved_trailer": kw49_trailer,
            }
            self._write_po_sessions(tmpdir, [kw48_np, kw49_rec])
            self._write_governed_doc(
                doc_path, "1.0.1", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {base_short}", tip_line="Clean", body="PO approved baseline.",
            )
            self._write_governed_doc(
                doc_legacy_app, "1.0.1", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {base_short}", tip_line="Clean", body="Already Approved pre-week.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", f"chore(baseline): ATT-10133 KW49 sign-off\n\n{kw49_trailer}"],
                cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL,
            )

            # Commit 2: Autonomous ticket modifies doc body and sets delta Working-Tip-State (no human trailer)
            env = self._git_env(t_auto1)
            self._write_governed_doc(
                doc_path, "1.0.2", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {base_short}", tip_line=f"Reviewed (delta since {base_short})",
                body="Autonomous update 1.",
            )
            self._write_governed_doc(
                doc_legacy_app, "1.0.2", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {base_short}", tip_line=f"Reviewed (delta since {base_short})",
                body="Autonomous update on pre-approved doc.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10401: autonomous doc update"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            # Commit 3: Another autonomous commit appends NOT_PERFORMED to po_sessions.jsonl and edits doc body
            env = self._git_env(t_auto2)
            self._write_po_sessions(tmpdir, [kw48_np, kw49_rec, {"iso_week": "2026-KW50", "status": "NOT_PERFORMED", "minutes": 0}])
            self._write_governed_doc(
                doc_path, "1.0.3", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {base_short}", tip_line=f"Reviewed (delta since {base_short})",
                body="Autonomous update 2.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10402: follow-up doc edit"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            ok_hdr, msgs_hdr = verify_work_product_headers(repo_root=tmpdir, base_ref=base_sha, cutoff_ts=0)
            self.assertTrue(ok_hdr, f"Expected PO baseline + subsequent autonomous edits to PASS: {msgs_hdr}")

            out_buf = io.StringIO()
            err_buf = io.StringIO()
            with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
                with self.assertRaises(SystemExit) as cm:
                    governance_cli_main(["--repo-root", tmpdir, "--weekly", "--check-doc-headers"])
            self.assertEqual(cm.exception.code, 0, err_buf.getvalue())
            self.assertIn("=== Weekly Governance Summary ===", out_buf.getvalue())
            self.assertIn("| **Total Errors** | **0** |", out_buf.getvalue())

            # Uncommitted autonomous delta edit also passes without masking earlier PO sign-off commit
            self._write_governed_doc(
                doc_path, "1.0.4", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {base_short}", tip_line=f"Reviewed (delta since {base_short})",
                body="Uncommitted delta edit.",
            )
            ok_wt, msgs_wt = verify_work_product_headers(repo_root=tmpdir, base_ref=base_sha, cutoff_ts=0)
            self.assertTrue(ok_wt, f"Uncommitted delta edit under anchored baseline should PASS: {msgs_wt}")

    @tst("TST-PRO-164.2")
    def test_tst_pro_164_2_autonomous_tampering_still_rejected(self):
        """TST-PRO-164.2: Autonomous tampering with Status: Approved / Last-Approved-Baseline / APPROVED jsonl is still caught."""
        with tempfile.TemporaryDirectory() as tmpdir:
            env = self._git_env("2026-12-06T12:00:00+01:00")
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            doc_path = os.path.join(tmpdir, "docs", "coding_standards.md")
            self._write_governed_doc(doc_path, "1.0.0", "Reviewed", "Pending PO Sign-Off", body="Base body.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10000: seed"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            kw49_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            kw49_short = kw49_sha[:8]
            kw49_trailer = f"Human-Approved: Rainer Blind (PO) 2026-12-07 baseline={kw49_sha}"
            kw49_rec = {
                "iso_week": "2026-KW49",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": kw49_sha,
                "minutes": 30.0,
                "human_approved_trailer": kw49_trailer,
            }
            self._write_po_sessions(tmpdir, [kw49_rec])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10000: KW49\n\n{kw49_trailer}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            kw50_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            kw50_short = kw50_sha[:8]
            kw50_trailer = f"Human-Approved: Rainer Blind (PO) 2026-12-13 baseline={kw50_sha}"
            kw50_rec = {
                "iso_week": "2026-KW50",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": kw50_sha,
                "minutes": 25.0,
                "human_approved_trailer": kw50_trailer,
            }
            self._write_po_sessions(tmpdir, [kw49_rec, kw50_rec])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10000: KW50\n\n{kw50_trailer}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            # 1. Autonomous commit sets Status: Approved & Last-Approved-Baseline without trailer, followed by clean edit -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/tamper-mid"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_governed_doc(
                doc_path, "1.0.1", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {kw49_short}", tip_line="Clean", body="Tampered baseline.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10501: agent sets Approved"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            self._write_governed_doc(
                doc_path, "1.0.2", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {kw49_short}", tip_line=f"Reviewed (delta since {kw49_short})", body="Later autonomous edit.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10502: later normal edit"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            ok_mid, msgs_mid = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_mid)
            self.assertTrue(any("Last-Approved-Baseline without human sign-off" in m for m in msgs_mid), msgs_mid)
            self.assertTrue(any("Status 'Approved'" in m for m in msgs_mid), msgs_mid)

            # 2. Valid PO commit -> later autonomous commit modifies Last-Approved-Baseline -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/tamper-baseline", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_governed_doc(
                doc_path, "1.0.1", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {kw49_short}", tip_line="Clean", body="Legit PO.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "chore: PO sign-off\n\nInteractive-PO: Rainer Blind (PO)"],
                cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL,
            )
            self._write_governed_doc(
                doc_path, "1.0.2", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW50 @ {kw50_short}", tip_line="Clean", body="Agent forged KW50 baseline.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10503: agent bumps baseline"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            ok_bl, msgs_bl = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_bl)
            self.assertTrue(any("adds or modifies Last-Approved-Baseline without human sign-off" in m for m in msgs_bl), msgs_bl)

            # 3. Valid PO commit -> later autonomous commit forges APPROVED row in po_sessions.jsonl -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/tamper-jsonl", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_po_sessions(tmpdir, [kw49_rec, kw50_rec, {
                "iso_week": "2026-KW51",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": "1111222233334444",
                "minutes": 20.0,
                "human_approved_trailer": "Human-Approved: Rainer Blind (PO) 2026-12-20 baseline=11112222",
            }])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10504: agent forges po_sessions"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            ok_j, msgs_j = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_j)
            self.assertTrue(any("po_sessions.jsonl" in m and "APPROVED" in m for m in msgs_j), msgs_j)

            # 4. Dirty working-tree tampering with Status: Approved on clean branch -> FAIL
            subprocess.run(["git", "checkout", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_governed_doc(doc_path, "1.0.1", "Approved", "Rainer Blind (PO)", body="Dirty approval.")
            ok_wt, msgs_wt = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_wt)
            self.assertTrue(any("Status 'Approved'" in m for m in msgs_wt), msgs_wt)
            subprocess.run(["git", "checkout", "--", "docs/coding_standards.md"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            # 5. Bounce 1 Finding 1a: Reviewed -> PO Human-Approved baseline (Clean) -> autonomous body edit leaving Clean -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/post-po-stale-clean", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_governed_doc(
                doc_path, "1.0.1", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {kw49_short}", tip_line="Clean", body="PO approved baseline.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "chore: PO baseline\n\nHuman-Approved: Rainer Blind (PO)"],
                cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL,
            )
            self._write_governed_doc(
                doc_path, "1.0.2", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {kw49_short}", tip_line="Clean", body="Autonomous body edit leaving Clean.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10505: body edit without delta tip"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            ok_sc, msgs_sc = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_sc)
            self.assertTrue(any("Working-Tip-State" in m for m in msgs_sc), msgs_sc)

            # 6. Bounce 1 Finding 1b: Reviewed -> PO Human-Approved unanchored Approved -> autonomous body edit retaining Approved -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/post-po-unanchored-body", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_governed_doc(doc_path, "1.0.1", "Approved", "Rainer Blind (PO)", body="PO unanchored approval.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "chore: PO unanchored approval\n\nInteractive-PO: Rainer Blind (PO)"],
                cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL,
            )
            self._write_governed_doc(doc_path, "1.0.2", "Approved", "Rainer Blind (PO)", body="Autonomous body edit retaining unanchored Approved.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10506: body edit retaining Approved"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            ok_ub, msgs_ub = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_ub)
            self.assertTrue(any("retains Status 'Approved'" in m for m in msgs_ub), msgs_ub)

            # 7. Bounce 1 Finding 2: Approved at base -> intermediate downgrade to Reviewed -> autonomous re-approval without trailer/body change -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/mid-window-reapprove", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_governed_doc(doc_path, "1.0.1", "Approved", "Rainer Blind (PO)", body="Base body.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "chore: initial PO Approved\n\nHuman-Approved: Rainer Blind (PO)"],
                cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL,
            )
            mid_base = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            self._write_governed_doc(doc_path, "1.0.2", "Reviewed", "Pending PO Sign-Off", body="Base body.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10507: downgrade to Reviewed"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            self._write_governed_doc(doc_path, "1.0.3", "Approved", "Rainer Blind (PO)", body="Base body.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10508: autonomous re-approval without trailer"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            ok_mw, msgs_mw = verify_work_product_headers(repo_root=tmpdir, base_ref=mid_base, cutoff_ts=0)
            self.assertFalse(ok_mw)
            self.assertTrue(any("sets or modifies Status 'Approved'" in m for m in msgs_mw), msgs_mw)

    @tst("TST-PRO-164.3")
    def test_tst_pro_164_3_weekly_q1_to_q5_post_codification_and_metadata_scoping(self):
        """TST-PRO-164.3: --weekly exempts pre-codification & metadata-only edits while enforcing post-rule substantive Q1-Q5 and strict non-weekly."""
        from tools.verify_requirement_governance import verify_requirement_quality

        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(req_dir, exist_ok=True)
            shard = os.path.join(req_dir, "req_sample.md")

            legacy_block_1 = (
                "### REQ-TRK-001: Legacy One [Implemented]\n"
                "- **Tests**: `TST-TRK-001`\n"
                "- **Rationale**: Legacy missing Description with `CoroutineStart.LAZY`.\n\n"
            )
            legacy_block_2 = (
                "### REQ-TRK-002: Legacy Two [Implemented]\n"
                "- **Tests**: `TST-TRK-002`\n"
                "- **Rationale**: Legacy also missing Description.\n"
            )
            base_doc = "# Living Requirements\n\n**Version**: 1.0.0  \n\n" + legacy_block_1 + legacy_block_2
            with open(shard, "w", encoding="utf-8") as fh:
                fh.write(base_doc)

            env0 = self._git_env("2026-12-06T12:00:00+01:00")
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env0, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env0, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10000: base"], cwd=tmpdir, env=env0, check=True, stdout=subprocess.DEVNULL)
            base_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()

            # Pre-codification commit (2026-12-07, before 2026-12-10T23:50:18+01:00): modifies REQ-TRK-001 substantively
            env1 = self._git_env("2026-12-07T13:15:00+01:00")
            pre_rule_doc = base_doc.replace(
                "### REQ-TRK-001: Legacy One [Implemented]\n",
                "### REQ-TRK-001: Legacy One [Implemented]\n- **System Requirement(s)**: Derived\n",
            ).replace(
                "- **Rationale**: Legacy missing Description with `CoroutineStart.LAZY`.",
                "- **Rationale**: Pre-codification edit still missing Description.",
            )
            with open(shard, "w", encoding="utf-8") as fh:
                fh.write(pre_rule_doc)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env1, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9521: pre-codification SYSREQ edit"], cwd=tmpdir, env=env1, check=True, stdout=subprocess.DEVNULL)

            # Post-codification commit (2026-12-11): metadata-only edit on REQ-TRK-002 + clean new REQ-TRK-003
            env2 = self._git_env("2026-12-11T10:00:00+01:00")
            post_meta_doc = pre_rule_doc.replace("**Version**: 1.0.0", "**Version**: 1.0.1").replace(
                "### REQ-TRK-002: Legacy Two [Implemented]\n- **Tests**: `TST-TRK-002`\n",
                "### REQ-TRK-002: Legacy Two [Verified]\n- **Tests**: `TST-TRK-002`, `TST-TRK-002B`\n- **System Requirement(s)**: `SYSREQ-TRK-001`\n",
            ) + (
                "\n### REQ-TRK-003: Clean Post-Rule Capability [Planned]\n"
                "- **Tests**: `TST-TRK-003`\n"
                "- **Description**: The tracker SHALL emit speed telemetry at 1 Hz.\n"
            )
            with open(shard, "w", encoding="utf-8") as fh:
                fh.write(post_meta_doc)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env2, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10425: metadata update and clean REQ"], cwd=tmpdir, env=env2, check=True, stdout=subprocess.DEVNULL)

            # Weekly mode passes and checks only substantive post-codification REQ-TRK-003
            ok_wk, diag_wk, rep_wk = verify_requirement_quality(repo_root=tmpdir, base_ref=base_sha, weekly=True)
            self.assertTrue(ok_wk, f"Weekly mode should exempt pre-rule & metadata-only edits: {diag_wk}")
            self.assertEqual(rep_wk["checked_reqs"], ["REQ-TRK-003"])

            # Non-weekly per-ticket mode MUST NOT weaken Q1-Q5 enforcement
            ok_strict, _, rep_strict = verify_requirement_quality(repo_root=tmpdir, base_ref=base_sha, weekly=False)
            self.assertFalse(ok_strict)
            self.assertIn("REQ-TRK-001", rep_strict["per_req"])
            self.assertIn("REQ-TRK-002", rep_strict["per_req"])

            # Post-codification substantive violation MUST still fail --weekly
            env3 = self._git_env("2026-12-12T10:00:00+01:00")
            bad_post_doc = post_meta_doc + (
                "\n### REQ-TRK-004: Bad Post-Rule REQ [Planned]\n"
                "- **Tests**: `TST-TRK-004`\n"
                "- **Description**: The tracker SHALL log speed and SHALL save GPX.\n"
            )
            with open(shard, "w", encoding="utf-8") as fh:
                fh.write(bad_post_doc)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env3, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10426: post-rule Q2 violation"], cwd=tmpdir, env=env3, check=True, stdout=subprocess.DEVNULL)

            ok_bad_wk, diag_bad_wk, rep_bad_wk = verify_requirement_quality(repo_root=tmpdir, base_ref=base_sha, weekly=True)
            self.assertFalse(ok_bad_wk)
            self.assertIn("REQ-TRK-004", rep_bad_wk["per_req"])
            self.assertTrue(any("Q2 [REQ-TRK-004]" in d for d in diag_bad_wk), diag_bad_wk)

    @tst("TST-PRO-164.4")
    def test_tst_pro_164_4_weekly_skips_archaeology_and_prints_summary_table(self):
        """TST-PRO-164.4: --weekly skips single-deliverable --text-file archaeology error and prints grouped summary table."""
        with tempfile.TemporaryDirectory() as tmpdir:
            cur_year, cur_week, _ = datetime.datetime.now().isocalendar()
            cur_monday = datetime.datetime.fromisocalendar(cur_year, cur_week, 1)
            t_pre = (cur_monday - datetime.timedelta(hours=5)).strftime("%Y-%m-%dT%H:%M:%S+01:00")
            t_post = (cur_monday + datetime.timedelta(days=4, hours=12)).strftime("%Y-%m-%dT%H:%M:%S+01:00")

            os.makedirs(os.path.join(tmpdir, "docs", "requirements"), exist_ok=True)
            os.makedirs(os.path.join(tmpdir, "docs", "tests"), exist_ok=True)
            os.makedirs(os.path.join(tmpdir, "docs", "engineering", "reviews"), exist_ok=True)
            for sub in (
                "analysis", "test_specs", "plans", "walkthroughs", "tickets", "retros",
                "metrics", "code_reviews", "community", "aspice_audits", "emulator_sweeps",
                "qa_audits", "gates", "test_evidence",
            ):
                os.makedirs(os.path.join(tmpdir, "docs", "engineering", sub), exist_ok=True)

            req_index = os.path.join(tmpdir, "docs", "requirements.md")
            req_shard = os.path.join(tmpdir, "docs", "requirements", "req_process_stability_part1.md")
            tst_index = os.path.join(tmpdir, "docs", "tests.md")
            tst_shard = os.path.join(tmpdir, "docs", "tests", "tst_process_stability_part1.md")

            def _write_docs(version, desc_line):
                with open(req_shard, "w", encoding="utf-8") as fh:
                    fh.write(
                        "# Living Requirements: Process\n\n"
                        "**Document ID**: `DOC-REQ-PRO`  \n"
                        f"**Version**: {version}  \n"
                        "**Status**: Reviewed  \n"
                        "**Approver**: Pending PO Sign-Off  \n\n"
                        "**Domain**: `process_stability_part1`  \n"
                        "**Total Requirements**: 1\n\n"
                        "### REQ-PRO-001: Governance Rule [Planned]\n"
                        "- **Tests**: `TST-PRO-001`\n"
                        "- **Priority**: High\n"
                        "- **Type**: Non-Functional\n"
                        "- **Verification Method**: Unit\n"
                        f"- **Description**: {desc_line}\n\n"
                        "## Change History\n\n"
                        "| Version | Date | Author | Ticket | Summary |\n"
                        "| :--- | :--- | :--- | :--- | :--- |\n"
                        f"| `{version}` | 2026-12-10 | Test | `ATT-10513` | Entry. |\n"
                    )
                with open(req_index, "w", encoding="utf-8") as fh:
                    fh.write(
                        "# Master Requirements\n\n"
                        "**Document ID**: `DOC-REQ-IDX`  \n"
                        f"**Version**: {version}  \n"
                        "**Status**: Reviewed  \n"
                        "**Approver**: Pending PO Sign-Off  \n\n"
                        "| Domain Shard | Scope & Functional Areas | Prefixes | Total | Verified | Implemented | Planned / Open |\n"
                        "| :--- | :--- | :--- | :---: | :---: | :---: | :---: |\n"
                        "| [Process](requirements/req_process_stability_part1.md) | Process | `PRO` | 1 | 0 | 0 | 1 |\n"
                        "| **Total** | | | **1** | **0** | **0** | **1** |\n\n"
                        "## Change History\n\n"
                        "| Version | Date | Author | Ticket | Summary |\n"
                        "| :--- | :--- | :--- | :--- | :--- |\n"
                        f"| `{version}` | 2026-12-10 | Test | `ATT-10513` | Entry. |\n"
                    )
                with open(tst_shard, "w", encoding="utf-8") as fh:
                    fh.write(
                        "# Living Tests: Process\n\n"
                        "**Document ID**: `DOC-TST-PRO`  \n"
                        "**Version**: 1.0.0  \n"
                        "**Status**: Reviewed  \n"
                        "**Approver**: Pending PO Sign-Off  \n\n"
                        "**Domain**: `process_stability_part1`  \n"
                        "**Total Tests**: 1\n\n"
                        "### TST-PRO-001: **Governance Test** [Planned]\n"
                        "- **Requirement(s)**: `REQ-PRO-001`\n"
                        "- **Priority**: High\n"
                        "- **Type**: Non-Functional\n"
                        "- **Verification Method**: Unit\n"
                        "- **Test Description**: Verify governance.\n\n"
                        "## Change History\n\n"
                        "| Version | Date | Author | Ticket | Summary |\n"
                        "| :--- | :--- | :--- | :--- | :--- |\n"
                        "| `1.0.0` | 2026-12-10 | Test | `ATT-10513` | Entry. |\n"
                    )
                with open(tst_index, "w", encoding="utf-8") as fh:
                    fh.write(
                        "# Master Tests\n\n"
                        "**Document ID**: `DOC-TST-IDX`  \n"
                        "**Version**: 1.0.0  \n"
                        "**Status**: Reviewed  \n"
                        "**Approver**: Pending PO Sign-Off  \n\n"
                        "| Domain Shard | Scope & Functional Areas | Prefixes | Total | Verified | Implemented | Planned / Open |\n"
                        "| :--- | :--- | :--- | :---: | :---: | :---: | :---: |\n"
                        "| [Process](tests/tst_process_stability_part1.md) | Process | `PRO` | 1 | 0 | 0 | 1 |\n"
                        "| **Total** | | | **1** | **0** | **0** | **1** |\n\n"
                        "## Change History\n\n"
                        "| Version | Date | Author | Ticket | Summary |\n"
                        "| :--- | :--- | :--- | :--- | :--- |\n"
                        "| `1.0.0` | 2026-12-10 | Test | `ATT-10513` | Entry. |\n"
                    )

            env = self._git_env(t_pre)
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            _write_docs("1.0.0", "The verifier SHALL enforce governance.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10000: base"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            base_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()

            # Modify REQ-PRO-001 in current week without providing --text-file
            env2 = self._git_env(t_post)
            _write_docs("1.0.1", "The verifier SHALL enforce governance deterministically.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env2, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "ATT-10513: refine REQ-PRO-001\n\nInteractive-PO: Rainer Blind (PO)\nAgent-Model: human-only"],
                cwd=tmpdir, env=env2, check=True, stdout=subprocess.DEVNULL,
            )

            from unittest.mock import patch
            out_buf = io.StringIO()
            err_buf = io.StringIO()
            with patch("tools.verify_requirement_governance.verify_system_software_traceability", return_value=(True, ["PASS"], {})), \
                 contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
                with self.assertRaises(SystemExit) as cm:
                    governance_cli_main(["--repo-root", tmpdir, "--weekly", "--skip-tripwires"])
            self.assertEqual(cm.exception.code, 0, f"stderr:\n{err_buf.getvalue()}\nstdout:\n{out_buf.getvalue()}")
            stdout_txt = out_buf.getvalue()
            self.assertIn("skipping single-deliverable --text-file archaeology check", stdout_txt)
            self.assertIn("=== Weekly Governance Summary ===", stdout_txt)
            self.assertIn("| Error Class | Count |", stdout_txt)
            self.assertIn("| **Total Errors** | **0** |", stdout_txt)

            # Introduce a genuine post-codification Q2 violation and confirm grouped summary counts it
            env3 = self._git_env(t_post)
            _write_docs("1.0.2", "The verifier SHALL enforce governance AND SHALL report errors.")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env3, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "ATT-10514: introduce Q2 error\n\nInteractive-PO: Rainer Blind (PO)\nAgent-Model: human-only"],
                cwd=tmpdir, env=env3, check=True, stdout=subprocess.DEVNULL,
            )

            out_err_buf = io.StringIO()
            err_err_buf = io.StringIO()
            with patch("tools.verify_requirement_governance.verify_system_software_traceability", return_value=(True, ["PASS"], {})), \
                 contextlib.redirect_stdout(out_err_buf), contextlib.redirect_stderr(err_err_buf):
                with self.assertRaises(SystemExit) as cm_err:
                    governance_cli_main(["--repo-root", tmpdir, "--weekly", "--skip-tripwires"])
            self.assertEqual(cm_err.exception.code, 1)
            self.assertIn("REQ-PRO-161 (Requirement Quality Q1-Q5) | 1", out_err_buf.getvalue())
            self.assertIn("| **Total Errors** | **1** |", out_err_buf.getvalue())

            # Non-weekly run WITHOUT deliverable_text MUST still enforce archaeology
            ok_non_weekly, diag_non_weekly = verify_governance(
                repo_root=tmpdir, base_ref=base_sha, skip_tripwires=True, weekly=False,
            )
            self.assertFalse(ok_non_weekly)
            self.assertTrue(any("no deliverable text was provided" in d for d in diag_non_weekly), diag_non_weekly)


class TestPoSessionAuthenticityAndAppendOnlyLedger(unittest.TestCase):
    """ATT-10506 (Q50-07 / REQ-PRO-165 / TST-PRO-165): Git-backed PO session authenticity, append-only ledger, and signed-commit gate."""

    @staticmethod
    def _git_env():
        env = dict(os.environ)
        env.update({
            "GIT_AUTHOR_NAME": "Rainer Blind",
            "GIT_AUTHOR_EMAIL": "rainer.blind@gmail.com",
            "GIT_COMMITTER_NAME": "Rainer Blind",
            "GIT_COMMITTER_EMAIL": "rainer.blind@gmail.com",
        })
        return env

    @staticmethod
    def _write_rows(tmpdir, rows):
        rev_dir = os.path.join(tmpdir, "docs", "engineering", "reviews")
        os.makedirs(rev_dir, exist_ok=True)
        path = os.path.join(rev_dir, "po_sessions.jsonl")
        with open(path, "w", encoding="utf-8") as fh:
            for row in rows:
                fh.write((row if isinstance(row, str) else json.dumps(row, sort_keys=True)) + "\n")
        return path

    @tst("TST-PRO-165.1")
    def test_tst_pro_165_1_git_backed_authenticity_anti_hijack_anti_replay_and_agent_contamination(self):
        """TST-PRO-165.1: Rejects synthetic SHAs, missing-baseline= hijack, non-ancestors, cross-week replay, hidden forged rows, malformed JSON, agent contamination & legacy approver mismatch."""
        from tools.verify_requirement_governance import (
            _is_authentic_po_session_record,
            verify_po_sessions_ledger,
        )

        # 1. Synthetic nonexistent SHA deadbeefdeadbeef fails even with default repo_root=None
        synthetic = {
            "iso_week": "2026-KW50",
            "status": "APPROVED",
            "approver": "Rainer Blind (PO)",
            "baseline_sha": "deadbeefdeadbeef",
            "minutes": 30.0,
            "human_approved_trailer": "Human-Approved: Rainer Blind (PO) 2026-12-13 baseline=deadbeefdeadbeef",
        }
        self.assertFalse(_is_authentic_po_session_record(synthetic))

        # 2. Live repo compatibility: KW47, KW48, KW49 pass; forged KW48 approver fails; KW50 replay of KW49 trailer fails
        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        ok_live, errs_live, adv_live = verify_po_sessions_ledger(repo_root=live_root)
        self.assertTrue(ok_live, f"Live po_sessions.jsonl should pass: {errs_live}")
        self.assertTrue(any("Unsigned PO Commit Advisory" in a for a in adv_live), adv_live)

        bad_legacy_approver = {
            "iso_week": "2026-KW48",
            "status": "APPROVED",
            "approver": "Other Human",
            "baseline_sha": "3d0dfa29c8f38f1908c856b9aa26393a9606a625",
            "minutes": 15.0,
            "human_approved_trailer": "Human-Approved: Other Human 2026-12-07 baseline=3d0dfa29c8f38f1908c856b9aa26393a9606a625",
        }
        self.assertFalse(_is_authentic_po_session_record(bad_legacy_approver, repo_root=live_root))

        replayed_kw50_on_live = {
            "iso_week": "2026-KW50",
            "status": "APPROVED",
            "approver": "Rainer Blind (PO)",
            "baseline_sha": "01b17236f5f01752646eaacb4acc2d1d321a6f8c",
            "minutes": 30.0,
            "human_approved_trailer": "Human-Approved: Rainer Blind (PO) 2026-12-07 baseline=01b17236f5f01752646eaacb4acc2d1d321a6f8c",
        }
        self.assertFalse(_is_authentic_po_session_record(replayed_kw50_on_live, repo_root=live_root))

        # 3. Isolated temp Git repo verifying all attack vectors and valid path
        with tempfile.TemporaryDirectory() as tmpdir:
            env = self._git_env()
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as fh:
                fh.write("v1\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10506: commit 1"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            sha1 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()

            # Non-session commit carrying bare Human-Approved & Interactive-PO WITHOUT baseline=<sha>
            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as fh:
                fh.write("v2\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "ATT-10506: non-session\n\nHuman-Approved: Rainer Blind (PO) 2026-12-13\nInteractive-PO: Rainer Blind (PO)"],
                cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL,
            )
            # Missing-baseline=, Interactive-PO:, and multi-line trailer hijack attempts must ALL fail
            for bad_trailer in (
                "Human-Approved: Rainer Blind (PO) 2026-12-13",
                f"Interactive-PO: Rainer Blind (PO) 2026-12-13 baseline={sha1}",
                f"Human-Approved: Rainer Blind (PO) 2026-12-13 baseline={sha1}\nExtra: line",
                f"Human-Approved: Wrong Person 2026-12-13 baseline={sha1}",
            ):
                self.assertFalse(_is_authentic_po_session_record({
                    "iso_week": "2026-KW50", "status": "APPROVED", "approver": "Rainer Blind (PO)",
                    "baseline_sha": sha1, "minutes": 25.0, "human_approved_trailer": bad_trailer,
                }, repo_root=tmpdir), f"Should reject trailer: {bad_trailer!r}")

            # Non-finite / non-positive minutes rejected
            valid_tr = f"Human-Approved: Rainer Blind (PO) 2026-12-13 baseline={sha1}"
            for bad_min in (0, -5, float("nan"), float("inf")):
                self.assertFalse(_is_authentic_po_session_record({
                    "iso_week": "2026-KW50", "status": "APPROVED", "approver": "Rainer Blind (PO)",
                    "baseline_sha": sha1, "minutes": bad_min, "human_approved_trailer": valid_tr,
                }, repo_root=tmpdir))

            # Real SHA with no matching trailer commit -> FAIL
            valid_rec = {
                "iso_week": "2026-KW50", "status": "APPROVED", "approver": "Rainer Blind (PO)",
                "baseline_sha": sha1, "minutes": 30.0, "human_approved_trailer": valid_tr,
            }
            self.assertFalse(_is_authentic_po_session_record(valid_rec, repo_root=tmpdir))

            # Agent-contaminated commit (Agent-Model: without Interactive-PO, and with synthetic Interactive-PO: agent1) -> FAIL
            for agent_trailers in (
                f"{valid_tr}\nAgent-Model: gemini-4-neon-high",
                f"{valid_tr}\nAgent-Role: coordinator\nInteractive-PO: agent1",
            ):
                subprocess.run(["git", "checkout", "-b", f"branch-{abs(hash(agent_trailers)) % 9999}", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                self._write_rows(tmpdir, [valid_rec])
                subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
                subprocess.run(["git", "commit", "-m", f"ATT-10506: contaminated\n\n{agent_trailers}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
                self.assertFalse(_is_authentic_po_session_record(valid_rec, repo_root=tmpdir), agent_trailers)

            # Agent trailer WITH authentic human Interactive-PO: Rainer Blind (PO) -> PASS
            subprocess.run(["git", "checkout", "-b", "branch-human-override", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_rows(tmpdir, [valid_rec])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10506: interactive\n\nAgent-Model: gemini-4-neon-high\nInteractive-PO: Rainer Blind (PO)\n{valid_tr}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            self.assertTrue(_is_authentic_po_session_record(valid_rec, repo_root=tmpdir))

            # Ancestry violation: trailer commit precedes a newer commit sha_future -> FAIL
            subprocess.run(["git", "checkout", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_rows(tmpdir, [valid_rec])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10506: legit KW50\n\n{valid_tr}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            self.assertTrue(_is_authentic_po_session_record(valid_rec, repo_root=tmpdir))

            with open(os.path.join(tmpdir, "future.txt"), "w", encoding="utf-8") as fh:
                fh.write("future\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10506: future commit"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            sha_future = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            future_tr = f"Human-Approved: Rainer Blind (PO) 2026-12-13 baseline={sha_future}"
            self.assertFalse(_is_authentic_po_session_record({
                "iso_week": "2026-KW51", "status": "APPROVED", "approver": "Rainer Blind (PO)",
                "baseline_sha": sha_future, "minutes": 20.0, "human_approved_trailer": future_tr,
            }, repo_root=tmpdir))

            # Cross-week replay (two distinct weeks sharing the same session_sha) -> FAIL in verify_po_sessions_ledger
            replay_rec = dict(valid_rec, iso_week="2026-KW51")
            self._write_rows(tmpdir, [valid_rec, replay_rec])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10506: replay two weeks on one commit\n\n{valid_tr}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            ok_rep, errs_rep, _ = verify_po_sessions_ledger(repo_root=tmpdir)
            self.assertFalse(ok_rep)
            self.assertTrue(any("cross-week replay" in e for e in errs_rep), errs_rep)

            # Hidden forged APPROVED row beneath a valid later appended row + malformed JSON -> FAIL
            self._write_rows(tmpdir, [synthetic, valid_rec, "{not-valid-json"])
            ok_hid, errs_hid, _ = verify_po_sessions_ledger(repo_root=tmpdir)
            self.assertFalse(ok_hid)
            self.assertTrue(any("deadbeefdeadbeef" in e for e in errs_hid), errs_hid)
            self.assertTrue(any("malformed JSON" in e for e in errs_hid), errs_hid)

    @tst("TST-PRO-165.2")
    def test_tst_pro_165_2_append_only_diff_guard_deletion_empty_governed_and_dual_violation(self):
        """TST-PRO-165.2: verify_work_product_headers catches po_sessions.jsonl deletion, in-place rewrite/reorder even with 0 governed docs, and reports both forged APPROVED + append-only errors without premature break."""
        with tempfile.TemporaryDirectory() as tmpdir:
            env = self._git_env()
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            # Zero governed markdown docs in repo!
            np_row = {"iso_week": "2026-KW50", "status": "NOT_PERFORMED", "deviation": "PO session not performed", "recorded_at": "2026-12-13T01:00:00+00:00"}
            path = self._write_rows(tmpdir, [np_row])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10506: base NOT_PERFORMED"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            base_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()

            # 1. Valid appended superseding APPROVED row with matching Human-Approved trailer -> PASS (0 governed docs)
            tr = f"Human-Approved: Rainer Blind (PO) 2026-12-13 baseline={base_sha}"
            app_row = {
                "iso_week": "2026-KW50", "status": "APPROVED", "approver": "Rainer Blind (PO)",
                "baseline_sha": base_sha, "minutes": 30.0, "human_approved_trailer": tr,
                "supersedes_status": "NOT_PERFORMED",
            }
            subprocess.run(["git", "checkout", "-b", "feature/valid-append"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_rows(tmpdir, [np_row, app_row])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10506: append KW50\n\n{tr}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            ok_app, msgs_app = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertTrue(ok_app, msgs_app)

            # 2. Deleting po_sessions.jsonl in a commit (0 governed docs) -> FAIL
            subprocess.run(["git", "checkout", "-b", "feature/delete-ledger", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            os.unlink(path)
            subprocess.run(["git", "add", "-A"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10506: delete po_sessions"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            ok_del, msgs_del = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_del)
            self.assertTrue(any("was deleted" in m for m in msgs_del), msgs_del)

            # 3. Dual violation in single commit: in-place overwrite of NOT_PERFORMED AND forged APPROVED without trailer -> BOTH errors reported!
            subprocess.run(["git", "checkout", "-b", "feature/dual-violation", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_rows(tmpdir, [app_row])  # overwrote np_row in place without Human-Approved trailer
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10506: overwrite without trailer"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            ok_dual, msgs_dual = verify_work_product_headers(repo_root=tmpdir, base_ref="develop", cutoff_ts=0)
            self.assertFalse(ok_dual)
            self.assertTrue(any("adds or modifies APPROVED record(s)" in m for m in msgs_dual), msgs_dual)
            self.assertTrue(any("violates append-only ledger semantics" in m for m in msgs_dual), msgs_dual)

            # 4. Stage 6 Bounce 1/5 Finding 1 & 2 regression:
            #    (a) Legit PO commit records KW50 (30.0 min, "Legit"); later AGENT commit with pasted Human-Approved line
            #        appends forged same-week KW50 row (minutes=9999.0, notes="Forged") -> MUST FAIL BOTH ledger AND diff guard!
            from tools.verify_requirement_governance import load_authentic_po_sessions, verify_po_sessions_ledger
            subprocess.run(["git", "checkout", "-b", "feature/forged-same-week-minutes", "feature/valid-append"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            legit_head = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            forged_minutes_row = dict(app_row, minutes=9999.0, notes="Forged same-week override")
            self._write_rows(tmpdir, [np_row, app_row, forged_minutes_row])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", f"ATT-10506: agent pastes trailer\n\nAgent-Role: agent1\nAgent-Model: gemini-4-neon-high\n{tr}"],
                cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL,
            )
            ok_fl, errs_fl, _ = verify_po_sessions_ledger(repo_root=tmpdir)
            self.assertFalse(ok_fl, "Forged same-week row with altered minutes/notes MUST fail verify_po_sessions_ledger")
            self.assertTrue(any("snapshot does not match row content" in e or "autonomous agent trailers" in e for e in errs_fl), errs_fl)
            ok_fh, msgs_fh = verify_work_product_headers(repo_root=tmpdir, base_ref=legit_head, cutoff_ts=0)
            self.assertFalse(ok_fh, "Agent-contaminated commit adding forged same-week row MUST fail verify_work_product_headers")
            self.assertTrue(any("without uncontaminated committed Human-Approved" in m for m in msgs_fh), msgs_fh)
            self.assertEqual(load_authentic_po_sessions(repo_root=tmpdir), [])

            #    (b) Clean commit with mismatched Human-Approved trailer (missing baseline=<sha>) adding new APPROVED row -> FAIL diff guard!
            subprocess.run(["git", "checkout", "-b", "feature/mismatched-trailer-diff", "feature/valid-append"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            self._write_rows(tmpdir, [np_row, app_row, forged_minutes_row])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", "ATT-10506: mismatched trailer\n\nHuman-Approved: Rainer Blind (PO) 2026-12-13"],
                cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL,
            )
            ok_mm, msgs_mm = verify_work_product_headers(repo_root=tmpdir, base_ref=legit_head, cutoff_ts=0)
            self.assertFalse(ok_mm)
            self.assertTrue(any("whose Human-Approved trailer does not match commit" in m for m in msgs_mm), msgs_mm)

    @tst("TST-PRO-165.3")
    def test_tst_pro_165_3_load_authentic_po_sessions_resolves_latest_row_per_week(self):
        """TST-PRO-165.3: load_authentic_po_sessions resolves latest row per iso_week under append-only supersession."""
        from tools.verify_requirement_governance import load_authentic_po_sessions

        with tempfile.TemporaryDirectory() as tmpdir:
            env = self._git_env()
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "f.txt"), "w", encoding="utf-8") as fh:
                fh.write("1\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10506: c1"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            sha1 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            tr1 = f"Human-Approved: Rainer Blind (PO) 2026-12-12 baseline={sha1}"
            rec1 = {"iso_week": "2026-KW50", "status": "APPROVED", "approver": "Rainer Blind (PO)", "baseline_sha": sha1, "minutes": 30.0, "human_approved_trailer": tr1}
            self._write_rows(tmpdir, [{"iso_week": "2026-KW50", "status": "NOT_PERFORMED"}, rec1])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10506: s1\n\n{tr1}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            sha2 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            tr2 = f"Human-Approved: Rainer Blind (PO) 2026-12-13 baseline={sha2}"
            rec2 = {"iso_week": "2026-KW50", "status": "APPROVED", "approver": "Rainer Blind (PO)", "baseline_sha": sha2, "minutes": 35.0, "human_approved_trailer": tr2}
            self._write_rows(tmpdir, [{"iso_week": "2026-KW50", "status": "NOT_PERFORMED"}, rec1, rec2])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10506: s2\n\n{tr2}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            sessions = load_authentic_po_sessions(repo_root=tmpdir)
            self.assertEqual(len(sessions), 1)
            self.assertEqual(sessions[0]["baseline_sha"], sha2)
            self.assertEqual(sessions[0]["minutes"], 35.0)

    @tst("TST-PRO-165.4")
    def test_tst_pro_165_4_signed_commit_opt_in_and_unsigned_advisory(self):
        """TST-PRO-165.4: --require-signed-po-commits rejects unsigned/%G?=N commits across verify_independent_reviews, verify_work_product_headers, and verify_governance while accepting mocked G/U."""
        from unittest.mock import patch
        from tools.verify_requirement_governance import _git_run_checked, _is_authentic_po_session_record

        with tempfile.TemporaryDirectory() as tmpdir:
            env = self._git_env()
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "f.txt"), "w", encoding="utf-8") as fh:
                fh.write("1\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10506: seed"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            sha1 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            tr1 = f"Human-Approved: Rainer Blind (PO) 2026-12-13 baseline={sha1}"
            rec1 = {"iso_week": "2026-KW50", "status": "APPROVED", "approver": "Rainer Blind (PO)", "baseline_sha": sha1, "minutes": 30.0, "human_approved_trailer": tr1}
            self._write_rows(tmpdir, [rec1])
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10506: unsigned PO\n\n{tr1}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            # Default require_signed=False passes and emits Unsigned PO Commit Advisory
            ok_def, msgs_def = verify_independent_reviews(repo_root=tmpdir)
            self.assertTrue(ok_def, msgs_def)
            self.assertTrue(any("Unsigned PO Commit Advisory" in m for m in msgs_def), msgs_def)

            # Explicit require_signed=True rejects unsigned commit in _is_authentic_po_session_record, verify_independent_reviews, verify_work_product_headers, and CLI --require-signed-po-commits
            self.assertFalse(_is_authentic_po_session_record(rec1, repo_root=tmpdir, require_signed=True))
            ok_sig_rev, msgs_sig_rev = verify_independent_reviews(repo_root=tmpdir, require_signed=True)
            self.assertFalse(ok_sig_rev)
            self.assertTrue(any("not validly signed" in m for m in msgs_sig_rev), msgs_sig_rev)

            ok_sig_hdr, msgs_sig_hdr = verify_work_product_headers(repo_root=tmpdir, check_diff=False, require_signed=True)
            self.assertFalse(ok_sig_hdr)
            self.assertTrue(any("not validly signed" in m for m in msgs_sig_hdr), msgs_sig_hdr)

            out_buf, err_buf = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
                with self.assertRaises(SystemExit) as cm:
                    governance_cli_main(["--repo-root", tmpdir, "--check-reviews", "--require-signed-po-commits"])
            self.assertEqual(cm.exception.code, 1)

            # verify_governance(..., require_signed=True) forwards into verify_work_product_headers
            os.makedirs(os.path.join(tmpdir, "docs", "requirements"), exist_ok=True)
            os.makedirs(os.path.join(tmpdir, "docs", "tests"), exist_ok=True)
            ok_gov, diag_gov = verify_governance(repo_root=tmpdir, base_ref="HEAD", skip_tripwires=False, require_signed=True)
            self.assertFalse(ok_gov)
            self.assertTrue(any("not validly signed" in m for m in diag_gov), diag_gov)

            # Mocked valid cryptographic signature (%G? == 'G') passes under require_signed=True
            orig_git = _git_run_checked
            def _mock_signed_git(args, cwd, timeout=15):
                if "--format=%G?" in args:
                    return 0, "G\n"
                return orig_git(args, cwd, timeout=timeout)

            with patch("tools.verify_requirement_governance._git_run_checked", side_effect=_mock_signed_git):
                self.assertTrue(_is_authentic_po_session_record(rec1, repo_root=tmpdir, require_signed=True))
                ok_g, msgs_g = verify_independent_reviews(repo_root=tmpdir, require_signed=True)
                self.assertTrue(ok_g, msgs_g)
                self.assertFalse(any("Unsigned PO Commit Advisory" in m for m in msgs_g), msgs_g)


class TestPostHocRereviewQueueCompleteness(unittest.TestCase):
    """ATT-10501 (Q50-01): Offline gate-to-queue completeness verification tests."""

    @tst("TST-PRO-166.2")
    def test_verify_post_hoc_rereview_queue_completeness(self):
        """ATT-10501 (Q50-01): Offline gate-to-queue cross-check rejects omitted tier-a independent=false tickets and duplicates."""
        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        ok_live, diag_live = verify_post_hoc_rereview_queue_completeness(repo_root=live_root)
        self.assertTrue(ok_live, diag_live)

        with tempfile.TemporaryDirectory() as tmpdir:
            gates_dir = os.path.join(tmpdir, "docs", "engineering", "gates")
            audits_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence", "tickets")
            os.makedirs(gates_dir, exist_ok=True)
            os.makedirs(audits_dir, exist_ok=True)
            os.makedirs(os.path.join(ev_dir, "ATT-10141"), exist_ok=True)
            os.makedirs(os.path.join(ev_dir, "ATT-10149"), exist_ok=True)
            os.makedirs(os.path.join(ev_dir, "ATT-10325"), exist_ok=True)
            with open(os.path.join(ev_dir, "ATT-10141", "evidence_summary.json"), "w", encoding="utf-8") as fh:
                json.dump({"risk_tier": "tier-a"}, fh)
            with open(os.path.join(ev_dir, "ATT-10149", "evidence_summary.json"), "w", encoding="utf-8") as fh:
                json.dump({"risk_tier": "tier-a"}, fh)
            with open(os.path.join(ev_dir, "ATT-10325", "evidence_summary.json"), "w", encoding="utf-8") as fh:
                json.dump({"risk_tier": "tier-b"}, fh)

            # Pre-cutoff KW48 gate file with unqueued fallback must be ignored cleanly
            with open(os.path.join(gates_dir, "sprint_2026-11-28_01_früh.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "| ATT-9789 | - | Gate 6 | Final Review (Agent) | PASS | agent2 | Agent 2 | 2026-11-28T02:07:00+0100 | "
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high independent=false fallback=claude_quota_exhausted] |\n"
                )
            # Post-cutoff KW50 gate file: tier-a ATT-10141 & ATT-10149 fallbacks + tier-b ATT-10325 fallback=none
            with open(os.path.join(gates_dir, "sprint_2026-12-08_01_früh.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "| ATT-10141 | ATT-10316 | Gate 3 | Impl-Plan (Gate 3) | PASS | agent2 | Agent 2 | 2026-12-08T04:53:00+0100 | Gate 3 PASS |\n"
                    "| ATT-10141 | - | Gate 6 | Final Review (Agent) | PASS | agent2 | Agent 2 | 2026-12-08T09:04:00+0100 | "
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high independent=false fallback=claude_upstream_outage] |\n"
                    "| ATT-10149 | - | Gate 6 | Final Review (Agent) | PASS | agent2 | Agent 2 | 2026-12-07T10:31:00+0100 | "
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high independent=false fallback=anthropic_upstream_outage] |\n"
                    "| ATT-10325 | - | Gate 6 | Final Review (Agent) | PASS | agent2 | Agent 2 | 2026-12-08T12:25:00+0100 | "
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high independent=false fallback=none] |\n"
                )

            q_path = os.path.join(audits_dir, "post_hoc_claude_rereview_queue.md")
            # 1. Missing ATT-10149 fails deterministically
            with open(q_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Probe | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| P0 | `ATT-10141` | `9c364163` | 2026-12-08 | BANAL | `claude_upstream_outage` | `0b9f53db` | `PENDING` |\n"
                )
            ok_miss, diag_miss = verify_post_hoc_rereview_queue_completeness(repo_root=tmpdir)
            self.assertFalse(ok_miss)
            self.assertTrue(any("ATT-10149" in d for d in diag_miss), diag_miss)

            # 2. Duplicate ATT-10141 rejected
            with open(q_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Probe | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| P0 | `ATT-10141` | `9c364163` | 2026-12-08 | BANAL | `claude_upstream_outage` | `0b9f53db` | `PENDING` |\n"
                    "| P0 | `ATT-10141` | `9c364163` | 2026-12-08 | BANAL | `claude_upstream_outage` | `0b9f53db` | `PENDING` |\n"
                    "| P1 | `ATT-10149` | `016d1cbe` | 2026-12-07 | Tracking | `anthropic_upstream_outage` | `3f8abc48` | `PENDING` |\n"
                )
            ok_dup, diag_dup = verify_post_hoc_rereview_queue_completeness(repo_root=tmpdir)
            self.assertFalse(ok_dup)
            self.assertTrue(any("Duplicate ticket key" in d and "ATT-10141" in d for d in diag_dup), diag_dup)

            # 3. Complete unique queue passes (even though tier-b ATT-10325 and pre-cutoff ATT-9789 are absent)
            with open(q_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Probe | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| P0 | `ATT-10141` | `9c364163` | 2026-12-08 | BANAL | `claude_upstream_outage` | `0b9f53db` | `PENDING` |\n"
                    "| P1 | `ATT-10149` | `016d1cbe` | 2026-12-07 | Tracking | `anthropic_upstream_outage` | `3f8abc48` | `PENDING` |\n"
                )
            ok_full, diag_full = verify_post_hoc_rereview_queue_completeness(repo_root=tmpdir)
            self.assertTrue(ok_full, diag_full)

    @tst("TST-PRO-166.2")
    def test_verify_post_hoc_rereview_queue_completeness_verdict_and_chronology_rules(self):
        """ATT-10532: Require queue rows strictly for latest PASS/ESCALATED independent=false, never unmerged BOUNCE or independent=true superseded."""
        with tempfile.TemporaryDirectory() as tmpdir:
            gates_dir = os.path.join(tmpdir, "docs", "engineering", "gates")
            audits_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(gates_dir, exist_ok=True)
            os.makedirs(audits_dir, exist_ok=True)
            q_path = os.path.join(audits_dir, "post_hoc_claude_rereview_queue.md")

            # 1. Unmerged BOUNCE-only independent=false ticket is NOT flagged (even when queue file does not exist yet)
            with open(os.path.join(gates_dir, "sprint_2026-12-13_03_nacht.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "| ATT-20001 | ATT-20101 | Gate 3 | Impl-Plan (Gate 3) | PASS | agent2 | Agent 2 | 2026-12-13T18:54:00+0100 | Gate 3 PASS |\n"
                    "| ATT-20001 | - | Gate 6 | Final Review (Agent) (Gate 6) | BOUNCE | agent2 | Agent 2 | 2026-12-14T03:41:19.308+0100 | "
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google independent=false fallback=anthropic_upstream_outage] |\n"
                    "| ATT-20002 | ATT-20102 | Gate 3 | Impl-Plan (Gate 3) | PASS | agent2 | Agent 2 | 2026-12-13T19:00:00+0100 | Gate 3 PASS |\n"
                    "| ATT-20002 | - | Gate 6 | Final Review (Agent) (Gate 6) | BOUNCE | agent2 | Agent 2 | 2026-12-14T03:00:00+0100 | "
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google independent=false fallback=anthropic_upstream_outage] |\n"
                )
            ok_bounce_only, diag_bounce_only = verify_post_hoc_rereview_queue_completeness(repo_root=tmpdir)
            self.assertTrue(ok_bounce_only, diag_bounce_only)

            # 2. BOUNCE (independent=false) followed by PASS (independent=true authentic Claude) across Schichten
            #    (including cross-timezone offset +0100 vs +0000 where 02:30+0000 is later than 03:00+0100) is NOT flagged.
            with open(os.path.join(gates_dir, "sprint_2026-12-14_01_früh.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "| ATT-20002 | - | Gate 6 | Final Review (Agent) (Gate 6) | PASS | agent2 | Agent 2 | 2026-12-14T02:30:00+0000 | "
                    "[STAGE6-PROVENANCE vendor=anthropic model=claude-sonnet-5-5-high author_vendor=google independent=true fallback=none] |\n"
                )
            ok_healed_claude, diag_healed_claude = verify_post_hoc_rereview_queue_completeness(repo_root=tmpdir)
            self.assertTrue(ok_healed_claude, diag_healed_claude)

            # 3. BOUNCE followed by PASS (independent=false) IS required in the queue (and flagged if missing)
            with open(os.path.join(gates_dir, "sprint_2026-12-14_02_spät.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "| ATT-20003 | ATT-20103 | Gate 3 | Impl-Plan (Gate 3) | PASS | agent2 | Agent 2 | 2026-12-14T10:00:00+0100 | Gate 3 PASS |\n"
                    "| ATT-20003 | - | Gate 6 | Final Review (Agent) (Gate 6) | BOUNCE | agent2 | Agent 2 | 2026-12-14T12:00:00+0100 | "
                    "[STAGE6-PROVENANCE vendor=anthropic model=claude-sonnet-5-5-high author_vendor=google independent=true fallback=none] |\n"
                    "| ATT-20003 | - | Gate 6 | Final Review (Agent) (Gate 6) | PASS | agent2 | Agent 2 | 2026-12-14T11:30:00+0000 | "
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google independent=false fallback=anthropic_upstream_outage] |\n"
                )
            with open(q_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                )
            ok_pass_fb_miss, diag_pass_fb_miss = verify_post_hoc_rereview_queue_completeness(repo_root=tmpdir)
            self.assertFalse(ok_pass_fb_miss)
            self.assertTrue(any("ATT-20003" in d for d in diag_pass_fb_miss), diag_pass_fb_miss)
            self.assertFalse(any("ATT-20001" in d or "ATT-20002" in d for d in diag_pass_fb_miss), diag_pass_fb_miss)

            # 4. ESCALATED (independent=false) IS required in the queue (and flagged if missing)
            with open(os.path.join(gates_dir, "sprint_2026-12-14_03_nacht.md"), "w", encoding="utf-8") as fh:
                fh.write(
                    "| ATT-20004 | ATT-20104 | Gate 3 | Impl-Plan (Gate 3) | PASS | agent2 | Agent 2 | 2026-12-14T20:00:00+0100 | Gate 3 PASS |\n"
                    "| ATT-20004 | - | Gate 6 | Final Review (Agent) (Gate 6) | BOUNCE | agent2 | Agent 2 | 2026-12-14T21:00:00+0100 | "
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google independent=false fallback=anthropic_upstream_outage] |\n"
                    "| ATT-20004 | - | Gate 6 | Final Review (Agent) (Gate 6) | ESCALATED | agent2 | Agent 2 | 2026-12-14T22:00:00+0100 | "
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google independent=false fallback=anthropic_upstream_outage] |\n"
                )
            ok_esc_miss, diag_esc_miss = verify_post_hoc_rereview_queue_completeness(repo_root=tmpdir)
            self.assertFalse(ok_esc_miss)
            self.assertTrue(any("ATT-20003" in d and "ATT-20004" in d for d in diag_esc_miss), diag_esc_miss)

            # Once ATT-20003 and ATT-20004 are queued (ATT-20001 & ATT-20002 omitted), verification passes
            with open(q_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| P1 | `ATT-20003` | `abcdef12` | 2026-12-14 | Core | `anthropic_upstream_outage` | `PENDING` |\n"
                    "| P1 | `ATT-20004` | `Pending merge` | 2026-12-14 | Core | `anthropic_upstream_outage` | `PENDING` |\n"
                )
            ok_queued, diag_queued = verify_post_hoc_rereview_queue_completeness(repo_root=tmpdir)
            self.assertTrue(ok_queued, diag_queued)


class TestDiffTestCompletenessGovernance(unittest.TestCase):
    @tst("TST-PRO-167.3")
    def test_verify_ticket_evidence_bundle_enforces_diff_test_completeness_and_per_ticket_isolation(self):
        """ATT-10504 / Q50-05: verify_ticket_evidence_bundle & verify_post_cutoff_ticket_evidence_bundles catch omitted/0-executed diff *Test*.kt suites while isolating sprint commits and grandfathering pre-cutoff bundles."""
        from tools import auto_gate
        from tools.verify_requirement_governance import (
            discover_required_diff_test_classes,
            verify_post_cutoff_ticket_evidence_bundles,
            verify_ticket_evidence_bundle,
        )

        def _write_bundle(tmp, ticket, commit_sha, run_utc, xml_suites):
            xml_paths = []
            tmp_xml_dir = os.path.join(tmp, "_tmp_xmls", ticket)
            os.makedirs(tmp_xml_dir, exist_ok=True)
            total_tests = 0
            for s in xml_suites:
                sname = s["name"]
                tests = int(s.get("tests", 1))
                skipped = int(s.get("skipped", 0))
                total_tests += tests
                xp = os.path.join(tmp_xml_dir, f"TEST-{sname}.xml")
                cases = []
                for idx in range(tests):
                    if idx < skipped:
                        cases.append(f'  <testcase classname="{sname}" name="t{idx}" time="0.0"><skipped/></testcase>')
                    else:
                        cases.append(f'  <testcase classname="{sname}" name="t{idx}" time="0.02"/>')
                with open(xp, "w", encoding="utf-8") as xf:
                    xf.write(
                        f'<testsuite name="{sname}" tests="{tests}" skipped="{skipped}" failures="0" errors="0" time="0.02">\n'
                        + "\n".join(cases)
                        + "\n</testsuite>\n"
                    )
                xml_paths.append(xp)

            res = {
                "ticket_key": ticket,
                "risk_tier": "tier-b",
                "commit_sha": commit_sha,
                "run_started_utc": run_utc,
                "ui_touching": False,
                "verdict": "PASS",
                "android_xml_files": xml_paths,
                "android_test_summary": {"passed": True, "ran": total_tests},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [],
            }
            ok, _, msgs = auto_gate.build_evidence_bundle(res, repo_root=tmp)
            self.assertTrue(ok, msgs)

        # 1. Exclusion & extraction checks for discover_required_diff_test_classes
        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(["git", "init", "-q"], cwd=tmp, check=True)
            subprocess.run(["git", "config", "user.email", "t@example.com"], cwd=tmp, check=True)
            subprocess.run(["git", "config", "user.name", "Tester"], cwd=tmp, check=True)

            t_dir = os.path.join(tmp, "app", "src", "test", "java", "com", "example")
            at_dir = os.path.join(tmp, "app", "src", "androidTest", "java", "com", "example")
            os.makedirs(t_dir, exist_ok=True)
            os.makedirs(at_dir, exist_ok=True)
            with open(os.path.join(t_dir, "HelperOnlyTest.kt"), "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass HelperOnlyTest { fun help() = 1 }\n")
            with open(os.path.join(t_dir, "AbstractBaseTest.kt"), "w", encoding="utf-8") as fh:
                fh.write("package com.example\nimport org.junit.Test\nabstract class AbstractBaseTest { @Test fun base() {} }\n")
            with open(os.path.join(at_dir, "DeviceUiTest.kt"), "w", encoding="utf-8") as fh:
                fh.write("package com.example\nimport org.junit.Test\nclass DeviceUiTest { @Test fun tap() {} }\n")
            with open(os.path.join(t_dir, "UnrelatedHelperTest.kt"), "w", encoding="utf-8") as fh:
                fh.write("package com.example\nimport org.junit.Test\nclass UnrelatedHelperTest { @Test fun ok() {} }\n")
            with open(os.path.join(t_dir, "AlphaFeatureTest.kt"), "w", encoding="utf-8") as fh:
                fh.write(
                    "package com.example\n"
                    "import org.junit.Test\n"
                    "class AlphaFeatureTest { @Test fun works() {} }\n"
                )
            req = discover_required_diff_test_classes(
                [
                    "app/src/test/java/com/example/HelperOnlyTest.kt",
                    "app/src/test/java/com/example/AbstractBaseTest.kt",
                    "app/src/androidTest/java/com/example/DeviceUiTest.kt",
                    "app/src/test/java/com/example/AlphaFeatureTest.kt",
                ],
                repo_root=tmp,
            )
            self.assertEqual(req, ["com.example.AlphaFeatureTest"])

            with open(os.path.join(tmp, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("base\n")
            subprocess.run(["git", "add", "README.md"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "init"], cwd=tmp, check=True)
            base_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp, text=True).strip()

            # Pre-cutoff bundle missing AlphaFeatureTest (only UnrelatedHelperTest ran):
            # grandfathered by default, rejected when require_diff_tests=True
            subprocess.run(["git", "add", "app/src/test/java/com/example/AlphaFeatureTest.kt"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "ATT-10141: Add alpha feature test"], cwd=tmp, check=True)
            c_old = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp, text=True).strip()
            _write_bundle(tmp, "ATT-10141", c_old, "2026-12-13T18:00:00+00:00", [{"name": "com.example.UnrelatedHelperTest", "tests": 1}])

            ok_old_default, msgs_old_default = verify_ticket_evidence_bundle(
                "ATT-10141", repo_root=tmp, base_ref=base_sha
            )
            self.assertTrue(ok_old_default, msgs_old_default)
            ok_old_strict, msgs_old_strict = verify_ticket_evidence_bundle(
                "ATT-10141", repo_root=tmp, base_ref=base_sha, require_diff_tests=True
            )
            self.assertFalse(ok_old_strict)
            self.assertTrue(
                any("Missing diff-added/modified runnable test class(es) in junit_summary.json" in m for m in msgs_old_strict),
                msgs_old_strict,
            )

            # Post-cutoff multi-ticket sprint branch isolation:
            # ATT-10511 modifies AlphaFeatureTest; ATT-10512 modifies BetaFeatureTest.
            # ATT-10511's bundle only contains AlphaFeatureTest (must NOT fail on ATT-10512's BetaFeatureTest),
            # while ATT-10512's bundle omits BetaFeatureTest and MUST fail!
            with open(os.path.join(t_dir, "BetaFeatureTest.kt"), "w", encoding="utf-8") as fh:
                fh.write(
                    "package com.example\n"
                    "import org.junit.Test\n"
                    "class BetaFeatureTest {\n"
                    "    @Test fun beta() {}\n"
                    "}\n"
                )
            with open(os.path.join(t_dir, "AlphaFeatureTest.kt"), "a", encoding="utf-8") as fh:
                fh.write("// sprint touch\n")

            subprocess.run(["git", "add", "app/src/test/java/com/example/AlphaFeatureTest.kt"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "ATT-10511: Touch AlphaFeatureTest"], cwd=tmp, check=True)
            c_10511 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp, text=True).strip()
            _write_bundle(
                tmp,
                "ATT-10511",
                c_10511,
                "2026-12-14T00:30:00+00:00",
                [{"name": "com.example.AlphaFeatureTest", "tests": 1}],
            )

            subprocess.run(["git", "add", "app/src/test/java/com/example/BetaFeatureTest.kt"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "ATT-10512: Add BetaFeatureTest"], cwd=tmp, check=True)
            c_10512 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp, text=True).strip()
            _write_bundle(
                tmp,
                "ATT-10512",
                c_10512,
                "2026-12-14T00:35:00+00:00",
                [{"name": "com.example.UnrelatedHelperTest", "tests": 1}],
            )

            subprocess.run(["git", "add", "docs/engineering/test_evidence/tickets"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "ATT-10511 ATT-10512: Commit evidence bundles"], cwd=tmp, check=True)

            # Individual check with explicit changed_files confirms 0-executed fails too
            _write_bundle(
                tmp,
                "ATT-10513",
                c_10512,
                "2026-12-14T00:40:00+00:00",
                [{"name": "com.example.BetaFeatureTest", "tests": 1, "skipped": 1}],
            )
            ok_10513, msgs_10513 = verify_ticket_evidence_bundle(
                "ATT-10513",
                repo_root=tmp,
                changed_files=["app/src/test/java/com/example/BetaFeatureTest.kt"],
            )
            self.assertFalse(ok_10513)
            self.assertTrue(
                any("recorded 0 executed tests in junit_summary.json" in m for m in msgs_10513),
                msgs_10513,
            )

            ok_10511, msgs_10511 = verify_ticket_evidence_bundle(
                "ATT-10511",
                repo_root=tmp,
                changed_files=["app/src/test/java/com/example/AlphaFeatureTest.kt"],
            )
            self.assertTrue(ok_10511, msgs_10511)

            # Sprint-level verification isolates ATT-10511 (PASS) and catches ATT-10512 (missing BetaFeatureTest)
            ok_sprint, errs_sprint = verify_post_cutoff_ticket_evidence_bundles(
                repo_root=tmp, base_ref=c_old
            )
            self.assertFalse(ok_sprint)
            self.assertTrue(any("ATT-10512" in e and "BetaFeatureTest" in e for e in errs_sprint), errs_sprint)
            self.assertFalse(any("ATT-10511" in e for e in errs_sprint), errs_sprint)

    @tst("TST-PRO-167.1")
    def test_extract_runnable_test_classes_handles_multiclass_nested_annotations_and_comments(self):
        """ATT-10504: Verify deterministic Kotlin/Java runnable test class extraction and JUnit coverage checks."""
        from tools.verify_requirement_governance import (
            extract_runnable_test_classes_from_jvm_source,
            verify_junit_summary_covers_diff_tests,
        )

        kt_src = '''
package com.example.nested

import org.junit.jupiter.api.Nested
import org.junit.jupiter.params.ParameterizedTest

// @Test comment should not turn HelperClass into a test
/* @Test block comment should not turn HelperClass into a test */
class HelperClass {
    val label = "@Test inside string literal"
}

abstract class BaseContractTest {
    @Test fun baseCase() {}
}

class ParamSuiteTest {
    @ParameterizedTest
    fun checksInput(v: Int) {}
}

class OuterSuiteTest {
    @Nested
    inner class InnerOne {
        @RepeatedTest(2)
        fun repeated() {}
    }

    @Nested
    class InnerTwo {
        @TestFactory
        fun dynamicCases() = emptyList<Any>()
    }
}
'''
        suites, filters = extract_runnable_test_classes_from_jvm_source(kt_src)
        self.assertEqual(
            sorted(suites),
            [
                "com.example.nested.OuterSuiteTest$InnerOne",
                "com.example.nested.OuterSuiteTest$InnerTwo",
                "com.example.nested.ParamSuiteTest",
            ],
        )
        self.assertEqual(
            sorted(filters),
            [
                "com.example.nested.OuterSuiteTest",
                "com.example.nested.ParamSuiteTest",
            ],
        )

        ok_cov, errs_cov = verify_junit_summary_covers_diff_tests(
            {
                "suites": [
                    {"name": "com.example.nested.ParamSuiteTest", "tests": 2, "skipped": 0},
                    {"name": "com.example.nested.OuterSuiteTest$InnerOne", "tests": 2, "skipped": 0},
                    {"name": "com.example.nested.OuterSuiteTest$InnerTwo", "tests": 1, "skipped": 0},
                ]
            },
            suites,
        )
        self.assertTrue(ok_cov, errs_cov)

    @tst("TST-PRO-167.1")
    def test_robolectric_annotation_import_raw_quotes_template_backtick_package_and_subclass(self):
        """ATT-10504 Stage 6 Bounce 1/5: Handle import ...annotation.Config, \"\"\"...\"\"\"\" raw strings, ${'\"'} templates, `package` backticks, and concrete subclasses."""
        from tools.verify_requirement_governance import extract_runnable_test_classes_from_jvm_source

        robo_src = '''
package com.example.robo

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReceiverCleanupRobolectricTest {
    @Test
    fun cleansReceivers() {}
}
'''
        suites_r, filters_r = extract_runnable_test_classes_from_jvm_source(robo_src)
        self.assertEqual(suites_r, ["com.example.robo.ReceiverCleanupRobolectricTest"])
        self.assertEqual(filters_r, ["com.example.robo.ReceiverCleanupRobolectricTest"])

        tricky_kt = r'''
package com.example.tricky

import org.junit.Test

private val RAW_QUOTES = Regex(""""([^"\n]*)"""")
private val TPL = "quote=${'"'} inner=${listOf("x").first()}"

abstract class AbstractContractBase {
    @Test fun inheritedCase() {}
}

class ConcreteBodylessSubTest : AbstractContractBase()

class QuotaBacktickTest {
    fun setupMock() {
        every { anyConstructed<Intent>().`package` } returns "com.example"
    }

    @Test
    fun quotaWorks() {}
}
'''
        suites_t, filters_t = extract_runnable_test_classes_from_jvm_source(tricky_kt)
        self.assertEqual(
            sorted(suites_t),
            [
                "com.example.tricky.ConcreteBodylessSubTest",
                "com.example.tricky.QuotaBacktickTest",
            ],
        )
        self.assertEqual(
            sorted(filters_t),
            [
                "com.example.tricky.ConcreteBodylessSubTest",
                "com.example.tricky.QuotaBacktickTest",
            ],
        )

    @tst("TST-PRO-167.1")
    def test_backtick_method_names_with_quotes_comments_and_soft_keyword_vals(self):
        """ATT-10504 Stage 6 Bounce 2/5: Backticked identifiers with '/'/'//', and top-level val annotation = 'foo'."""
        from tools.verify_requirement_governance import extract_runnable_test_classes_from_jvm_source

        src = r'''
package com.example.edge

import org.junit.Test

val annotation = "foo"

@Target(AnnotationTarget.FUNCTION)
annotation class HelperAnnotation

class SoftKeywordAndBacktickTest {
    fun `helper's setup`() {
        val x = 1
    }

    fun `parses http://example.com /* block */`() {
        val y = 2
    }

    @Test
    fun realTestAfterBacktickHelpers() {}
}
'''
        suites, filters = extract_runnable_test_classes_from_jvm_source(src)
        self.assertEqual(suites, ["com.example.edge.SoftKeywordAndBacktickTest"])
        self.assertEqual(filters, ["com.example.edge.SoftKeywordAndBacktickTest"])

    @tst("TST-PRO-167.3")
    def test_post_merge_ancestral_integrated_commit_and_detached_head_isolation(self):
        """ATT-10504 Stage 6 Bounce 2/5: --merge-ticket ancestral integrated_commit and detached HEAD / other feature branch never bleed diffs."""
        from tools import auto_gate
        from tools.verify_requirement_governance import verify_ticket_evidence_bundle

        def _commit_bundle(tmp, ticket, commit_sha, integrated_commit, xml_suites):
            xml_paths = []
            tmp_xml_dir = os.path.join(tmp, "_tmp_xmls", ticket)
            os.makedirs(tmp_xml_dir, exist_ok=True)
            total_tests = 0
            for s in xml_suites:
                sname = s["name"]
                tests = int(s.get("tests", 1))
                total_tests += tests
                xp = os.path.join(tmp_xml_dir, f"TEST-{sname}.xml")
                with open(xp, "w", encoding="utf-8") as xf:
                    xf.write(
                        f'<testsuite name="{sname}" tests="{tests}" skipped="0" failures="0" errors="0" time="0.01">\n'
                        f'  <testcase classname="{sname}" name="t0" time="0.01"/>\n'
                        f'</testsuite>\n'
                    )
                xml_paths.append(xp)
            res = {
                "ticket_key": ticket,
                "risk_tier": "tier-b",
                "commit_sha": commit_sha,
                "integrated_commit": integrated_commit,
                "run_started_utc": "2026-12-14T02:00:00+00:00",
                "ui_touching": False,
                "verdict": "PASS",
                "android_xml_files": xml_paths,
                "android_test_summary": {"passed": True, "ran": total_tests},
                "python_test_summary": {"passed": True, "ran": 1},
                "checks": [],
            }
            ok, _, msgs = auto_gate.build_evidence_bundle(res, repo_root=tmp)
            self.assertTrue(ok, msgs)

        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.email", "t@example.com"], cwd=tmp, check=True)
            subprocess.run(["git", "config", "user.name", "Tester"], cwd=tmp, check=True)

            t_dir = os.path.join(tmp, "app", "src", "test", "java", "com", "example")
            tools_dir = os.path.join(tmp, "tools")
            os.makedirs(t_dir, exist_ok=True)
            os.makedirs(tools_dir, exist_ok=True)
            with open(os.path.join(tmp, "README.md"), "w", encoding="utf-8") as f:
                f.write("init\n")
            subprocess.run(["git", "add", "README.md"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "chore: base"], cwd=tmp, check=True)

            # Create sprint branch off develop
            subprocess.run(["git", "checkout", "-b", "sprint/2026-12-13_03_Nacht"], cwd=tmp, check=True, capture_output=True)

            # 1. ATT-10901 (Android test) merged onto sprint -> sha_a
            with open(os.path.join(t_dir, "AndroidATest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example\nimport org.junit.Test\nclass AndroidATest { @Test fun a() {} }\n")
            with open(os.path.join(t_dir, "HelperTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example\nimport org.junit.Test\nclass HelperTest { @Test fun h() {} }\n")
            _commit_bundle(tmp, "ATT-10901", "111111111111", None, [{"name": "com.example.AndroidATest"}, {"name": "com.example.HelperTest"}])
            subprocess.run(["git", "add", "app/src/test", "docs/engineering/test_evidence/tickets/ATT-10901"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "ATT-10901: Android ticket A"], cwd=tmp, check=True)
            sha_a = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp, text=True).strip()

            # 2. ATT-10902 (Python-only) squashed onto sprint with integrated_commit = sha_a (ancestral parent!)
            with open(os.path.join(tools_dir, "py_b.py"), "w", encoding="utf-8") as f:
                f.write("VAL = 1\n")
            _commit_bundle(tmp, "ATT-10902", "222222222222", sha_a, [])
            subprocess.run(["git", "add", "tools/py_b.py", "docs/engineering/test_evidence/tickets/ATT-10902"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "ATT-10902: Python-only ticket B"], cwd=tmp, check=True)
            sha_b = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmp, text=True).strip()

            # Must PASS (must NOT inspect ancestral integrated_commit sha_a's AndroidATest.kt)
            ok_b, msgs_b = verify_ticket_evidence_bundle(
                "ATT-10902", repo_root=tmp, base_ref="develop", require_diff_tests=True
            )
            self.assertTrue(ok_b, msgs_b)

            # 3. ATT-10903 (Android commit missing AndroidMissingTest.kt in junit_summary) squashed with
            # integrated_commit = sha_b (Python-only ancestral parent!) -> MUST FAIL catching AndroidMissingTest!
            with open(os.path.join(t_dir, "AndroidMissingTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example\nimport org.junit.Test\nclass AndroidMissingTest { @Test fun miss() {} }\n")
            _commit_bundle(tmp, "ATT-10903", "333333333333", sha_b, [{"name": "com.example.HelperTest"}])
            subprocess.run(["git", "add", "app/src/test/java/com/example/AndroidMissingTest.kt", "docs/engineering/test_evidence/tickets/ATT-10903"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "ATT-10903: Android ticket missing test in bundle"], cwd=tmp, check=True)

            ok_c, msgs_c = verify_ticket_evidence_bundle(
                "ATT-10903", repo_root=tmp, base_ref="develop", require_diff_tests=True
            )
            self.assertFalse(ok_c)
            self.assertTrue(any("AndroidMissingTest" in m for m in msgs_c), msgs_c)

            # 4. Detached HEAD and unrelated feature branch with an unmerged Android test commit must NOT
            # bleed ActiveBranchOnlyTest onto ATT-10902
            subprocess.run(["git", "checkout", "-b", "feature/ATT-10904"], cwd=tmp, check=True, capture_output=True)
            with open(os.path.join(t_dir, "ActiveBranchOnlyTest.kt"), "w", encoding="utf-8") as f:
                f.write("package com.example\nimport org.junit.Test\nclass ActiveBranchOnlyTest { @Test fun active() {} }\n")
            subprocess.run(["git", "add", "app/src/test/java/com/example/ActiveBranchOnlyTest.kt"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "ATT-10904: Active branch test"], cwd=tmp, check=True)

            ok_b_feat, msgs_b_feat = verify_ticket_evidence_bundle(
                "ATT-10902", repo_root=tmp, base_ref="sprint/2026-12-13_03_Nacht", require_diff_tests=True
            )
            self.assertTrue(ok_b_feat, msgs_b_feat)

            subprocess.run(["git", "checkout", "--detach", "HEAD"], cwd=tmp, check=True, capture_output=True)
            ok_b_det, msgs_b_det = verify_ticket_evidence_bundle(
                "ATT-10902", repo_root=tmp, base_ref="sprint/2026-12-13_03_Nacht", require_diff_tests=True
            )
            self.assertTrue(ok_b_det, msgs_b_det)

    def test_scenario_105_att_10517_png_caps_p1_ceremony_keys_and_interactive_po_lane(self):
        """ATT-10517 AC1/AC3/AC4: PNG size caps on walkthroughs/img & emulator_sweeps/img, P1 ceremony key extraction, Interactive-PO direct-commit lane, and develop first-parent audit."""
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            env = dict(
                os.environ,
                GIT_AUTHOR_NAME="Rainer Blind",
                GIT_AUTHOR_EMAIL="rainer.blind@gmail.com",
                GIT_COMMITTER_NAME="Rainer Blind",
                GIT_COMMITTER_EMAIL="rainer.blind@gmail.com",
                GIT_AUTHOR_DATE="2026-12-15T10:00:00+01:00",
                GIT_COMMITTER_DATE="2026-12-15T10:00:00+01:00",
            )
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, check=True, stdout=subprocess.DEVNULL)

            # 1. ATT-10442 P1: trailing (ATT-10442) takes precedence over inner product keys; product classification without trailing key ignored
            self.assertEqual(
                vrg._extract_ceremony_subject_ticket_keys("chore(ceremony1): ATT-10429, ATT-10430 classified (ATT-10442)"),
                {"ATT-10442"},
            )
            self.assertEqual(
                vrg._extract_ceremony_subject_ticket_keys("chore(ceremony1): ATT-10429 tier classification"),
                set(),
            )
            self.assertEqual(
                vrg._extract_ceremony_subject_ticket_keys("chore(ceremony1): ATT-10523 record ATT-10501 escalation note"),
                {"ATT-10523"},
            )

            # 2. PNG cap guard on walkthroughs/img & emulator_sweeps/img (grandfathers pre-cutoff, rejects post-cutoff/untracked >250KB)
            wt_dir = os.path.join(tmp, "docs", "engineering", "walkthroughs", "img")
            sw_dir = os.path.join(tmp, "docs", "engineering", "emulator_sweeps", "img", "2026-12-15")
            os.makedirs(wt_dir, exist_ok=True)
            os.makedirs(sw_dir, exist_ok=True)
            old_png = os.path.join(wt_dir, "ATT-10308_legacy.png")
            with open(old_png, "wb") as f:
                f.write(b"\x89PNG\r\n\x1a\n" + b"0" * (300 * 1024))
            old_env = dict(env, GIT_AUTHOR_DATE="2026-12-10T10:00:00+01:00", GIT_COMMITTER_DATE="2026-12-10T10:00:00+01:00")
            subprocess.run(["git", "add", "--all"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-10308: legacy PNG"], cwd=tmp, env=old_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "tag", "-a", "sprint/2026-12-14_03_Nacht", "-m", "baseline"], cwd=tmp, env=old_env, check=True)

            # Historical pre-cutoff oversized PNG must NOT cause false failure
            ok_hist, msgs_hist = vrg.verify_engineering_png_caps(repo_root=tmp, base_ref="HEAD~1")
            self.assertTrue(ok_hist, msgs_hist)

            # Untracked/new oversized sweep PNG must FAIL
            big_sw = os.path.join(sw_dir, "Pixel_8_en.png")
            with open(big_sw, "wb") as f:
                f.write(b"\x89PNG\r\n\x1a\n" + b"1" * (260 * 1024))
            ok_big, msgs_big = vrg.verify_engineering_png_caps(repo_root=tmp, base_ref="sprint/2026-12-14_03_Nacht")
            self.assertFalse(ok_big)
            self.assertTrue(any("Pixel_8_en.png" in m for m in msgs_big), msgs_big)

            # Shrunk <=250KB sweep PNG passes
            with open(big_sw, "wb") as f:
                f.write(b"\x89PNG\r\n\x1a\n" + b"1" * 1024)
            ok_small, msgs_small = vrg.verify_engineering_png_caps(repo_root=tmp, base_ref="sprint/2026-12-14_03_Nacht")
            self.assertTrue(ok_small, msgs_small)

            # 3. Interactive-PO direct-commit lane + Ceremony 2 develop first-parent audit
            tools_dir = os.path.join(tmp, "tools")
            os.makedirs(tools_dir, exist_ok=True)
            with open(os.path.join(tools_dir, "test_sample.py"), "w", encoding="utf-8") as f:
                f.write("def test_ok(): assert True\n")
            subprocess.run(["git", "add", "--all"], cwd=tmp, check=True)
            subprocess.run(
                [
                    "git",
                    "commit",
                    "-m",
                    "ATT-10950: polish docs and test via PO session\n\n"
                    "Interactive-PO: Rainer Blind (PO)\n"
                    "Agent-Model: claude-opus-5-5-high\n"
                    "Verification: python3 -m unittest tools/test_sample.py -> 1/1 OK",
                ],
                cwd=tmp,
                env=env,
                check=True,
                stdout=subprocess.DEVNULL,
            )
            ok_dev_ipo, msgs_dev_ipo = vrg.verify_develop_direct_commits_since_baseline(repo_root=tmp, develop_ref="develop")
            self.assertTrue(ok_dev_ipo, msgs_dev_ipo)

            # Direct commit on develop missing trailers & manifest must FAIL Ceremony 2 develop first-parent audit
            with open(os.path.join(tools_dir, "test_untracked.py"), "w", encoding="utf-8") as f:
                f.write("def test_bad(): assert True\n")
            subprocess.run(["git", "add", "--all"], cwd=tmp, check=True)
            subprocess.run(
                ["git", "commit", "-m", "ATT-10951: un-trailered direct commit on develop"],
                cwd=tmp,
                env=env,
                check=True,
                stdout=subprocess.DEVNULL,
            )
            bad_dev, bad_dev_msgs = vrg.verify_develop_direct_commits_since_baseline(repo_root=tmp, develop_ref="develop")
            self.assertFalse(bad_dev)
            self.assertTrue(any("ATT-10951" in m or "missing mandatory agent trailer" in m for m in bad_dev_msgs), bad_dev_msgs)

            # Synthetic Interactive-PO: agent1 must be rejected
            bad_ipo_err = vrg._evaluate_commit_hygiene_entry(
                "deadbeef1234",
                "ATT-10952: fake interactive\n\nInteractive-PO: agent1\nAgent-Model: flash",
                ["tools/x.py"],
                enforce_trailers=True,
            )
            self.assertIsNotNone(bad_ipo_err)
            self.assertIn("Interactive-PO", bad_ipo_err)

    def test_beta_version_code_bump_commit_exempt_from_ticket_evidence_bundle(self):
        """ATT-10800: stage-beta-bundle versionCode bump commits touching only app/build.gradle pass bundle verification."""
        from tools import verify_requirement_governance as vrg
        with tempfile.TemporaryDirectory() as tmp:
            env = {
                **os.environ,
                "GIT_AUTHOR_NAME": "Test Author",
                "GIT_AUTHOR_EMAIL": "test@example.com",
                "GIT_COMMITTER_NAME": "Test Author",
                "GIT_COMMITTER_EMAIL": "test@example.com",
            }
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, env=env, check=True, stdout=subprocess.DEVNULL)
            app_dir = os.path.join(tmp, "app")
            os.makedirs(app_dir, exist_ok=True)
            gradle_file = os.path.join(app_dir, "build.gradle")
            with open(gradle_file, "w", encoding="utf-8") as f:
                f.write("versionCode = 274\n")
            subprocess.run(["git", "add", "--all"], cwd=tmp, check=True)
            subprocess.run(["git", "commit", "-m", "chore(baseline): init"], cwd=tmp, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "tag", "-a", "sprint/2026-12-20_01_Frueh", "-m", "base"], cwd=tmp, env=env, check=True)

            # stage-beta-bundle commit touching only app/build.gradle must be exempted
            with open(gradle_file, "w", encoding="utf-8") as f:
                f.write("versionCode = 275\n")
            subprocess.run(["git", "add", "app/build.gradle"], cwd=tmp, check=True)
            subprocess.run(
                [
                    "git", "commit", "-m",
                    "ATT-10533: bump versionCode to 275 for beta/2026-12-20_2026-12-20_02_Spaet\n\n"
                    "Agent-Role: Agent 1 (Implementer)\n"
                    "Agent-Model: google/gemini-4-neon-high\n"
                    "Reviewed-by: Agent 2 (Reviewer, google/gemini-4-neon-high)",
                ],
                cwd=tmp, env=env, check=True, stdout=subprocess.DEVNULL,
            )
            ok_beta, msgs_beta = vrg.verify_develop_direct_commits_since_baseline(repo_root=tmp, develop_ref="develop")
            self.assertTrue(ok_beta, msgs_beta)

            # Smuggling an app/src file into a fake beta bump commit must NOT be exempted
            src_dir = os.path.join(app_dir, "src", "main")
            os.makedirs(src_dir, exist_ok=True)
            with open(os.path.join(src_dir, "Sneaky.kt"), "w", encoding="utf-8") as f:
                f.write("class Sneaky\n")
            with open(gradle_file, "w", encoding="utf-8") as f:
                f.write("versionCode = 276\n")
            subprocess.run(["git", "add", "--all"], cwd=tmp, check=True)
            subprocess.run(
                [
                    "git", "commit", "-m",
                    "ATT-10999: bump versionCode to 276 for beta/2026-12-21_01_Frueh\n\n"
                    "Agent-Role: Agent 1 (Implementer)\n"
                    "Agent-Model: google/gemini-4-neon-high\n"
                    "Reviewed-by: Agent 2 (Reviewer, google/gemini-4-neon-high)",
                ],
                cwd=tmp, env=env, check=True, stdout=subprocess.DEVNULL,
            )
            ok_sneaky, msgs_sneaky = vrg.verify_develop_direct_commits_since_baseline(repo_root=tmp, develop_ref="develop")
            self.assertFalse(ok_sneaky)
            self.assertTrue(any("ATT-10999" in m for m in msgs_sneaky), msgs_sneaky)


class TestSysVerificationRecordSyncGuard(unittest.TestCase):
    """ATT-10792 (Q51-05): REQ-PRO-170.2 / TST-PRO-170.2."""

    @tst("TST-PRO-170.2")
    def test_sys_verification_record_sync_positive_negative_and_offline(self):
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            rel_dir = os.path.join(tmp, "docs", "releases", "V5.0.0")
            os.makedirs(rel_dir, exist_ok=True)
            rec_path = os.path.join(rel_dir, "sys_verification_record.md")

            def _write_record(vrf2_status="OPEN", vrf5_status="OPEN"):
                with open(rec_path, "w", encoding="utf-8") as fh:
                    fh.write(
                        "# System Verification Sign-Off Record: Release V5.0.0\n\n"
                        "| Test ID | Title | Traced Requirements | Environment | Result | Notes / Artifacts |\n"
                        "| :--- | :--- | :--- | :--- | :--- | :--- |\n"
                        f"| `SYS-VRF-002` | RF Dropout | `SYSREQ-TRK-002` | E1 | {vrf2_status} | Awaiting test (`ATT-8428`; ref `ATT-9333`) |\n"
                        f"| `SYS-VRF-005` | Battery | `SYSREQ-TRK-005` | E5 | {vrf5_status} | Awaiting (`ATT-8431`) |\n"
                    )

            _write_record(vrf2_status="OPEN", vrf5_status="OPEN")

            # 1. Negative fail: OPEN SYS-VRF-005 references Erledigt human-execution ATT-8431
            drift_issues = [
                {"key": "ATT-8428", "fields": {"summary": "Systemtest SYS-VRF-002", "status": {"name": "Zu erledigen"}, "labels": ["human-execution"]}},
                {"key": "ATT-9333", "fields": {"summary": "Polar Verity Sense Offline-HR-Backfill", "status": {"name": "Erledigt"}, "labels": ["human-execution"]}},
                {"key": "ATT-8431", "fields": {"summary": "Systemtest SYS-VRF-005 Battery", "status": {"name": "Erledigt"}, "labels": ["human-execution"]}},
            ]
            ok_fail, msgs_fail = vrg.verify_sys_verification_record_sync(
                repo_root=tmp,
                issue_fetcher=lambda _keys: drift_issues,
            )
            self.assertFalse(ok_fail)
            self.assertEqual(len(msgs_fail), 1)
            self.assertIn("SYS-VRF-005", msgs_fail[0])
            self.assertIn("ATT-8431", msgs_fail[0])

            # 2. Positive pass when OPEN auxiliary cross-ref ATT-9333 is Erledigt (not owning SYS-VRF-002) and SYS-VRF-005 is PASS
            _write_record(vrf2_status="OPEN", vrf5_status="PASS")
            ok_aux, msgs_aux = vrg.verify_sys_verification_record_sync(
                repo_root=tmp,
                issue_fetcher=lambda _keys: drift_issues,
            )
            self.assertTrue(ok_aux, msgs_aux)

            # 3. Positive pass when offline=True skips Jira fetch cleanly even with OPEN drift row
            _write_record(vrf2_status="OPEN", vrf5_status="OPEN")
            ok_off, msgs_off = vrg.verify_sys_verification_record_sync(repo_root=tmp, offline=True)
            self.assertTrue(ok_off, msgs_off)
            self.assertIn("--offline", msgs_off[0])

            # 4. Positive pass when no repo-local Jira credentials exist (no JIRA_API_TOKEN)
            saved_tok = os.environ.pop("JIRA_API_TOKEN", None)
            saved_tok2 = os.environ.pop("JIRA_TOKEN", None)
            try:
                ok_nocfg, msgs_nocfg = vrg.verify_sys_verification_record_sync(repo_root=tmp)
                self.assertTrue(ok_nocfg, msgs_nocfg)
                self.assertIn("no Jira config", msgs_nocfg[0])
            finally:
                if saved_tok is not None:
                    os.environ["JIRA_API_TOKEN"] = saved_tok
                if saved_tok2 is not None:
                    os.environ["JIRA_TOKEN"] = saved_tok2

    # @tst("TST-BLD-004.4")
    def test_flavor_source_and_test_scanning_support(self):
        """TST-BLD-004.4 / ATT-10819: verify_requirement_governance scans play/opensource/testPlay/testOpensource."""
        from tools import verify_requirement_governance as vrg
        self.assertTrue(
            vrg.is_unit_test_source_candidate(
                "app/src/testPlay/java/com/atrainingtracker/trainingtracker/monetization/SupporterBillingClientTest.kt"
            )
        )
        self.assertTrue(
            vrg.is_unit_test_source_candidate(
                "app/src/testOpensource/java/com/atrainingtracker/trainingtracker/build/OpensourceFlavorIsolationTest.kt"
            )
        )
        self.assertFalse(
            vrg.is_unit_test_source_candidate(
                "app/src/androidTest/java/com/atrainingtracker/trainingtracker/AppSmokeAndroidTest.kt"
            )
        )

        with tempfile.TemporaryDirectory() as tmp:
            play_test = os.path.join(tmp, "app/src/testPlay/java/com/example/PlayOnlyTest.kt")
            os_test = os.path.join(tmp, "app/src/testOpensource/java/com/example/OsOnlyTest.kt")
            os.makedirs(os.path.dirname(play_test), exist_ok=True)
            os.makedirs(os.path.dirname(os_test), exist_ok=True)
            with open(play_test, "w", encoding="utf-8") as fh:
                fh.write(
                    'package com.example\nimport org.junit.Test\nclass PlayOnlyTest {\n'
                    '    @Tst("TST-BLD-004.3")\n    @Test fun playWorks() {}\n}\n'
                )
            with open(os_test, "w", encoding="utf-8") as fh:
                fh.write(
                    'package com.example\nimport org.junit.Test\nclass OsOnlyTest {\n'
                    '    @Tst("TST-BLD-004.3")\n    @Test fun osWorks() {}\n}\n'
                )

            required = vrg.discover_required_diff_test_classes(
                [
                    "app/src/testPlay/java/com/example/PlayOnlyTest.kt",
                    "app/src/testOpensource/java/com/example/OsOnlyTest.kt",
                ],
                repo_root=tmp,
            )
            self.assertEqual(required, ["com.example.OsOnlyTest", "com.example.PlayOnlyTest"])

            scanned = vrg._collect_test_files_for_scanning(repo_root=tmp)
            scanned_paths = {rel for rel, _ in scanned}
            self.assertIn("app/src/testPlay/java/com/example/PlayOnlyTest.kt", scanned_paths)
            self.assertIn("app/src/testOpensource/java/com/example/OsOnlyTest.kt", scanned_paths)


class TestATT10510TierACommitTrailerEnforcement(unittest.TestCase):
    """ATT-10510 / Q50-12: Reject Agent-Model: unspecified & vendorless Reviewed-by on post-cutoff tier-a commits."""

    def test_tier_a_commit_trailer_rejection_and_grandfather_compatibility(self):
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            post_env = dict(
                os.environ,
                GIT_AUTHOR_NAME="Rainer Blind",
                GIT_AUTHOR_EMAIL="rainer.blind@gmail.com",
                GIT_COMMITTER_NAME="Rainer Blind",
                GIT_COMMITTER_EMAIL="rainer.blind@gmail.com",
                GIT_AUTHOR_DATE="1800000000 +0000",
                GIT_COMMITTER_DATE="1800000000 +0000",
            )
            pre_env = dict(
                post_env,
                GIT_AUTHOR_DATE=f"{vrg.TIER_A_EXPLICIT_MODEL_CUTOFF_TS - 100} +0000",
                GIT_COMMITTER_DATE=f"{vrg.TIER_A_EXPLICIT_MODEL_CUTOFF_TS - 100} +0000",
            )
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, env=pre_env, check=True, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmp, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("# Base\n")
            subprocess.run(["git", "add", "README.md"], cwd=tmp, env=pre_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                [
                    "git", "commit", "-m",
                    "ATT-1000: base\n\nAgent-Role: agent1\nAgent-Model: gemini-4-neon-high\nReviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)",
                ],
                cwd=tmp, env=pre_env, check=True, stdout=subprocess.DEVNULL,
            )
            subprocess.run(["git", "checkout", "-b", "sprint/2026-12-21_02_Spät"], cwd=tmp, env=pre_env, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            # 1. Pre-cutoff tier-a commit with Agent-Model: unspecified (ATT-10678/ATT-10819 pattern) -> grandfathered PASS
            os.makedirs(os.path.join(tmp, "docs", "engineering", "analysis"), exist_ok=True)
            with open(os.path.join(tmp, "docs", "engineering", "analysis", "ATT-10678_analysis.md"), "w", encoding="utf-8") as fh:
                fh.write("# Analysis\n")
            subprocess.run(["git", "add", "."], cwd=tmp, env=pre_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                [
                    "git", "commit", "-m",
                    "ATT-10678: pre-cutoff tier-a\n\nAgent-Role: agent1\nAgent-Model: unspecified\nReviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)",
                ],
                cwd=tmp, env=pre_env, check=True, stdout=subprocess.DEVNULL,
            )
            ok_pre, msgs_pre = vrg.verify_commit_hygiene(repo_root=tmp, base_ref="develop")
            self.assertTrue(ok_pre, msgs_pre)

            # 2. Post-cutoff tier-b / tier-c commits with Agent-Model: unspecified -> PASS
            os.makedirs(os.path.join(tmp, "docs", "engineering", "tickets"), exist_ok=True)
            with open(os.path.join(tmp, "docs", "engineering", "tickets", "ATT-20001.md"), "w", encoding="utf-8") as fh:
                fh.write("# Tier B\n")
            subprocess.run(["git", "add", "."], cwd=tmp, env=post_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                [
                    "git", "commit", "-m",
                    "ATT-20001: tier-b offline fallback\n\nAgent-Role: agent1\nAgent-Model: unspecified\nReviewed-by: Agent 2 (Reviewer, unspecified)",
                ],
                cwd=tmp, env=post_env, check=True, stdout=subprocess.DEVNULL,
            )
            ok_tb, msgs_tb = vrg.verify_commit_hygiene(repo_root=tmp, base_ref="develop")
            self.assertTrue(ok_tb, msgs_tb)

            # 3. Post-cutoff tier-a commit with Agent-Model: unspecified -> FAIL
            with open(os.path.join(tmp, "docs", "engineering", "analysis", "ATT-20002_analysis.md"), "w", encoding="utf-8") as fh:
                fh.write("# Tier A Analysis\n")
            subprocess.run(["git", "add", "."], cwd=tmp, env=post_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                [
                    "git", "commit", "-m",
                    "ATT-20002: tier-a missing model\n\nAgent-Role: agent1\nAgent-Model: unspecified\nReviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)",
                ],
                cwd=tmp, env=post_env, check=True, stdout=subprocess.DEVNULL,
            )
            ok_bad_am, errs_bad_am = vrg.verify_commit_hygiene(repo_root=tmp, base_ref="develop")
            self.assertFalse(ok_bad_am)
            self.assertTrue(any("unspecified" in e and "ATT-20002" in e for e in errs_bad_am), errs_bad_am)

            # 4. Post-cutoff tier-a commit with vendorless Reviewed-by (even with valid Agent-Model) -> FAIL
            for bad_rb in (
                "Agent 2 (Reviewer)",
                "Agent 2 (Reviewer, unspecified)",
                "Agent 2 (Reviewer, flash)",
                "Agent 2 (Reviewer, n/a)",
            ):
                subprocess.run(
                    [
                        "git", "commit", "--amend", "-m",
                        f"ATT-20002: tier-a vendorless rev\n\nAgent-Role: agent1\nAgent-Model: gemini-4-neon-high\nReviewed-by: {bad_rb}",
                    ],
                    cwd=tmp, env=post_env, check=True, stdout=subprocess.DEVNULL,
                )
                ok_bad_rb, errs_bad_rb = vrg.verify_commit_hygiene(repo_root=tmp, base_ref="develop")
                self.assertFalse(ok_bad_rb, f"Expected rejection for Reviewed-by: {bad_rb}")
                self.assertTrue(any("vendorless" in e and "ATT-20002" in e for e in errs_bad_rb), errs_bad_rb)

            # 5. Valid explicit Agent-Model + vendor-qualified Reviewed-by on tier-a -> PASS
            subprocess.run(
                [
                    "git", "commit", "--amend", "-m",
                    "ATT-20002: tier-a compliant\n\nAgent-Role: agent1\nAgent-Model: gemini-4-neon-high\nReviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)",
                ],
                cwd=tmp, env=post_env, check=True, stdout=subprocess.DEVNULL,
            )
            ok_good, msgs_good = vrg.verify_commit_hygiene(repo_root=tmp, base_ref="develop")
            self.assertTrue(ok_good, msgs_good)

        # 6. Live repository sprint/2026-12-21_02_Spät passes cleanly without breaking pre-ATT-10510 commits
        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        ok_live, msgs_live = vrg.verify_commit_hygiene(repo_root=live_root, base_ref="develop")
        self.assertTrue(ok_live, f"Live sprint branch commit hygiene must pass: {msgs_live}")


class TestAtt10795WeeklyGovernanceAndSignoff(unittest.TestCase):
    """ATT-10795 (G51-01 / C51-04 / C51-05): REQ-PRO-171.1..3 / TST-PRO-171.1..3."""

    @tst("TST-PRO-171.1")
    def test_tst_pro_171_1_first_parent_signoff_avoids_stale_sprint_merge_oscillation(self):
        """TST-PRO-171.1: Stale sprint-branch header merged after signed PO baseline must not fabricate revert->restore oscillation."""
        with tempfile.TemporaryDirectory() as tmpdir:
            cur_year, cur_week, _ = datetime.datetime.now().isocalendar()
            cur_monday = datetime.datetime.fromisocalendar(cur_year, cur_week, 1)
            t_pre = (cur_monday - datetime.timedelta(hours=6)).strftime("%Y-%m-%dT%H:%M:%S+01:00")
            t_po = (cur_monday + datetime.timedelta(hours=8)).strftime("%Y-%m-%dT%H:%M:%S+01:00")
            t_sprint = (cur_monday + datetime.timedelta(hours=10)).strftime("%Y-%m-%dT%H:%M:%S+01:00")
            t_merge = (cur_monday + datetime.timedelta(hours=14)).strftime("%Y-%m-%dT%H:%M:%S+01:00")

            env_pre = TestWeeklyGovernanceNoiseElimination._git_env(t_pre)
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env_pre, check=True, stdout=subprocess.DEVNULL)
            doc_path = os.path.join(tmpdir, "docs", "tests.md")

            # Seed pre-week commit (KW49 base)
            TestWeeklyGovernanceNoiseElimination._write_governed_doc(
                doc_path, "1.0.0", "Reviewed", "Pending PO Sign-Off", body="Seed body."
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env_pre, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10000: seed"], cwd=tmpdir, env=env_pre, check=True, stdout=subprocess.DEVNULL)
            kw49_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            kw49_short = kw49_sha[:8]

            kw49_trailer = f"Human-Approved: Rainer Blind (PO) 2026-12-07 baseline={kw49_sha}"
            kw49_rec = {
                "iso_week": "2026-KW49",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": kw49_sha,
                "minutes": 30.0,
                "human_approved_trailer": kw49_trailer,
            }
            TestWeeklyGovernanceNoiseElimination._write_po_sessions(tmpdir, [kw49_rec])
            TestWeeklyGovernanceNoiseElimination._write_governed_doc(
                doc_path, "1.0.1", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {kw49_short}", tip_line="Clean", body="Seed body.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env_pre, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"chore(baseline): KW49\n\n{kw49_trailer}"], cwd=tmpdir, env=env_pre, check=True, stdout=subprocess.DEVNULL)
            pre_week_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()

            # Branch open sprint BEFORE KW50 PO commit
            subprocess.run(["git", "checkout", "-b", "sprint/open-kw50"], cwd=tmpdir, env=env_pre, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            # Meanwhile on develop, PO signs KW50 baseline (Human-Approved + Interactive-PO)
            subprocess.run(["git", "checkout", "develop"], cwd=tmpdir, env=env_pre, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            env_po = TestWeeklyGovernanceNoiseElimination._git_env(t_po)
            kw50_base = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            kw50_short = kw50_base[:8]
            kw50_trailer = f"Human-Approved: Rainer Blind (PO) 2026-12-14 baseline={kw50_base}"
            kw50_rec = {
                "iso_week": "2026-KW50",
                "status": "APPROVED",
                "approver": "Rainer Blind (PO)",
                "baseline_sha": kw50_base,
                "minutes": 36.0,
                "human_approved_trailer": kw50_trailer,
            }
            TestWeeklyGovernanceNoiseElimination._write_po_sessions(tmpdir, [kw49_rec, kw50_rec])
            TestWeeklyGovernanceNoiseElimination._write_governed_doc(
                doc_path, "1.0.2", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW50 @ {kw50_short}", tip_line="Clean", body="Seed body.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env_po, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(
                ["git", "commit", "-m", f"chore(baseline): ATT-10246 KW50\n\n{kw50_trailer}\nInteractive-PO: Rainer Blind (PO)"],
                cwd=tmpdir, env=env_po, check=True, stdout=subprocess.DEVNULL,
            )

            # Sprint branch commits with stale KW49 header AFTER t_po timestamp (simulating chronological interleaving)
            subprocess.run(["git", "checkout", "sprint/open-kw50"], cwd=tmpdir, env=env_pre, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            env_spr = TestWeeklyGovernanceNoiseElimination._git_env(t_sprint)
            TestWeeklyGovernanceNoiseElimination._write_governed_doc(
                doc_path, "1.0.2", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW49 @ {kw49_short}", tip_line=f"Reviewed (delta since {kw49_short})",
                body="Sprint work body.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env_spr, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10547: sprint work with stale KW49 header"], cwd=tmpdir, env=env_spr, check=True, stdout=subprocess.DEVNULL)

            # Merge sprint branch into develop keeping develop's KW50 header + sprint body delta (no PO trailer on merge)
            subprocess.run(["git", "checkout", "develop"], cwd=tmpdir, env=env_spr, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            env_mrg = TestWeeklyGovernanceNoiseElimination._git_env(t_merge)
            subprocess.run(["git", "merge", "--no-ff", "--no-commit", "sprint/open-kw50"], cwd=tmpdir, env=env_mrg, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            TestWeeklyGovernanceNoiseElimination._write_governed_doc(
                doc_path, "1.0.3", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW50 @ {kw50_short}", tip_line=f"Reviewed (delta since {kw50_short})",
                body="Sprint work body.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env_mrg, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "Merge branch 'sprint/open-kw50' into develop"], cwd=tmpdir, env=env_mrg, check=True, stdout=subprocess.DEVNULL)

            ok_hdr, msgs_hdr = verify_work_product_headers(repo_root=tmpdir, base_ref=pre_week_sha, cutoff_ts=0)
            self.assertTrue(ok_hdr, f"First-parent signoff must ignore stale side-branch header: {msgs_hdr}")

            out_buf = io.StringIO()
            err_buf = io.StringIO()
            with contextlib.redirect_stdout(out_buf), contextlib.redirect_stderr(err_buf):
                with self.assertRaises(SystemExit) as cm:
                    governance_cli_main(["--repo-root", tmpdir, "--weekly", "--check-doc-headers"])
            self.assertEqual(cm.exception.code, 0, err_buf.getvalue())

            # Negative invariant: autonomous tampering on a merged side-branch without human trailer STILL fails
            subprocess.run(["git", "checkout", "-b", "sprint/tamper-kw50", pre_week_sha], cwd=tmpdir, env=env_mrg, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            doc2_path = os.path.join(tmpdir, "docs", "coding_standards.md")
            TestWeeklyGovernanceNoiseElimination._write_governed_doc(
                doc2_path, "1.0.0", "Approved", "Rainer Blind (PO)",
                baseline_line=f"2026-KW50 @ {kw50_short}", tip_line="Clean", body="Forged on side branch.",
            )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env_mrg, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10999: forged approved doc"], cwd=tmpdir, env=env_mrg, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "checkout", "develop"], cwd=tmpdir, env=env_mrg, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "merge", "--no-ff", "sprint/tamper-kw50", "-m", "Merge branch 'sprint/tamper-kw50' into develop"], cwd=tmpdir, env=env_mrg, check=True, stdout=subprocess.DEVNULL)
            ok_bad, msgs_bad = verify_work_product_headers(repo_root=tmpdir, base_ref=pre_week_sha, cutoff_ts=0)
            self.assertFalse(ok_bad, "Unauthorized Status: Approved introduced via merge must still fail")
            self.assertTrue(any("coding_standards.md" in m for m in msgs_bad), msgs_bad)

    @tst("TST-PRO-171.2")
    def test_tst_pro_171_2_weekly_post_baseline_verified_tst_timing_tolerance(self):
        """TST-PRO-171.2: --weekly mirrors default pending-baseline-rerun tolerance for post-baseline [Verified] TSTs."""
        with tempfile.TemporaryDirectory() as tmpdir:
            env = TestWeeklyGovernanceNoiseElimination._git_env("2026-12-14T10:00:00+01:00")
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            tst_dir = os.path.join(tmpdir, "docs", "tests")
            test_pkg = os.path.join(tmpdir, "app", "src", "test", "java", "com", "example")
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            xml_dir = os.path.join(tmpdir, "app", "build", "test-results", "testDebugUnitTest")
            os.makedirs(tst_dir, exist_ok=True)
            os.makedirs(test_pkg, exist_ok=True)
            os.makedirs(ev_dir, exist_ok=True)
            os.makedirs(xml_dir, exist_ok=True)

            # Week-start commit
            with open(os.path.join(tst_dir, "tst_sensor_part1.md"), "w", encoding="utf-8") as fh:
                fh.write("# Tests\n\n### TST-SEN-001: Old Test [Verified]\n")
            with open(os.path.join(test_pkg, "OldTest.kt"), "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass OldTest {\n    @Tst(\"TST-SEN-001\")\n    fun testOld() {}\n}\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10000: week start"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            week_start_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()

            # Weekly baseline commit
            env2 = TestWeeklyGovernanceNoiseElimination._git_env("2026-12-20T13:23:00+01:00")
            baseline_json_path = os.path.join(ev_dir, "weekly_2026_KW51.json")
            with open(baseline_json_path, "w", encoding="utf-8") as fh:
                json.dump({
                    "target": "weekly_2026_KW51",
                    "commit": week_start_sha,
                    "passed_methods": {"com.example.OldTest": ["testOld"]},
                    "failed_methods": {},
                    "skipped_methods": {},
                    "unit_tests": {"total": 1, "passed": 1, "failures": 0, "errors": 0, "skipped": 0},
                }, fh)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env2, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10755: weekly baseline"], cwd=tmpdir, env=env2, check=True, stdout=subprocess.DEVNULL)
            baseline_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            with open(baseline_json_path, "r", encoding="utf-8") as fh:
                bdata = json.load(fh)
            bdata["commit"] = baseline_sha
            with open(baseline_json_path, "w", encoding="utf-8") as fh:
                json.dump(bdata, fh)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env2, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "--amend", "-m", "ATT-10755: weekly baseline"], cwd=tmpdir, env=env2, check=True, stdout=subprocess.DEVNULL)
            baseline_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            with open(baseline_json_path, "w", encoding="utf-8") as fh:
                bdata["commit"] = baseline_sha
                json.dump(bdata, fh)
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env2, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10755: record baseline sha"], cwd=tmpdir, env=env2, check=True, stdout=subprocess.DEVNULL)

            # Post-baseline commit adds TST-SEN-049 [Verified] + PostBaselineTest.kt
            env3 = TestWeeklyGovernanceNoiseElimination._git_env("2026-12-20T17:42:00+01:00")
            with open(os.path.join(tst_dir, "tst_sensor_part1.md"), "w", encoding="utf-8") as fh:
                fh.write("# Tests\n\n### TST-SEN-001: Old Test [Verified]\n\n### TST-SEN-049: Post-Baseline [Verified]\n")
            with open(os.path.join(test_pkg, "PostBaselineTest.kt"), "w", encoding="utf-8") as fh:
                fh.write("package com.example\nclass PostBaselineTest {\n    @Tst(\"TST-SEN-049.1\")\n    fun testCal() {}\n}\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env3, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10762: post-baseline TST-SEN-049"], cwd=tmpdir, env=env3, check=True, stdout=subprocess.DEVNULL)

            # Unrelated live XML on disk (simulating another ticket's Gradle run)
            unrelated_xml = os.path.join(xml_dir, "TEST-com.example.UnrelatedTest.xml")
            with open(unrelated_xml, "w", encoding="utf-8") as fh:
                fh.write('<testsuite name="com.example.UnrelatedTest" tests="1" failures="0" errors="0" skipped="0"><testcase classname="com.example.UnrelatedTest" name="testOther" time="0.01"/></testsuite>')

            # 1. --weekly tolerates post-baseline TST-SEN-049 as pending baseline rerun
            ok_wk, diag_wk = verify_verified_test_evidence(
                repo_root=tmpdir, base_ref=week_start_sha, weekly=True,
            )
            self.assertTrue(ok_wk, f"--weekly must tolerate post-baseline TST-SEN-049 with unrelated live XMLs: {diag_wk}")
            self.assertTrue(any("1 pending baseline rerun" in d for d in diag_wk), diag_wk)

            # 2. If PostBaselineTest itself ran in live XMLs WITHOUT passing TST-SEN-049.1 -> FAIL even in --weekly
            pb_xml = os.path.join(xml_dir, "TEST-com.example.PostBaselineTest.xml")
            with open(pb_xml, "w", encoding="utf-8") as fh:
                fh.write('<testsuite name="com.example.PostBaselineTest" tests="1" failures="0" errors="0" skipped="0"><testcase classname="com.example.PostBaselineTest" name="unrelatedMethod" time="0.01"/></testsuite>')
            ok_wk_miss, diag_wk_miss = verify_verified_test_evidence(
                repo_root=tmpdir, base_ref=week_start_sha, weekly=True,
            )
            self.assertFalse(ok_wk_miss, "When linked class actually ran in live XMLs without passing TST, --weekly must still fail")

    @tst("TST-PRO-171.3")
    def test_tst_pro_171_3_rule_1_3_sha_pinned_deviation_and_non_weakening(self):
        """TST-PRO-171.3: SHA-pinned Rule 1.3 deviation exempts strictly documented ATT-9882 commits without weakening other commits."""
        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        sha1 = "5b708e67f9e7b1d8930b10a2d709ec8c20471320"
        sha2 = "fdf5991eb8cea1faee361452c8cf41a7efde7d48"

        self.assertTrue(vrg._has_documented_rule_1_3_commit_deviation(live_root, sha1))
        self.assertTrue(vrg._has_documented_rule_1_3_commit_deviation(live_root, sha2))
        self.assertFalse(vrg._has_documented_rule_1_3_commit_deviation(live_root, "0" * 40))

        ok_ch, msgs_ch = verify_commit_hygiene(
            repo_root=live_root, refs_to_check=[sha1, sha2], require_trailers=True,
        )
        self.assertTrue(ok_ch, f"Documented Rule 1.3 ATT-9882 commits should pass commit hygiene: {msgs_ch}")
        ok_eb, msgs_eb = vrg.verify_post_cutoff_ticket_evidence_bundles(
            repo_root=live_root, refs_to_check=[sha1, sha2],
        )
        self.assertTrue(ok_eb, f"Documented Rule 1.3 ATT-9882 commits should pass bundle check: {msgs_eb}")

        # Negative: arbitrary trailerless commit in a temp repo MUST still fail
        with tempfile.TemporaryDirectory() as tmpdir:
            env = TestWeeklyGovernanceNoiseElimination._git_env("2026-12-20T12:00:00+01:00")
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("seed\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10000: seed"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("no trailers\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10999: missing trailers"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            ok_bad_ch, _ = verify_commit_hygiene(repo_root=tmpdir, base_ref="HEAD~1", require_trailers=True)
            self.assertFalse(ok_bad_ch)
            ok_bad_eb, _ = vrg.verify_post_cutoff_ticket_evidence_bundles(repo_root=tmpdir, base_ref="HEAD~1")
            self.assertFalse(ok_bad_eb)


class TestMedTechProfileGovernance(unittest.TestCase):
    """ATT-10844 / REQ-PRO-174: Verify MedTech engineering profile, crosswalk, allowlist, and opt-in skill hooks."""

    REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    @tst("TST-PRO-174.1")
    def test_iec62304_crosswalk_covers_required_clauses_and_tags(self):
        profile_path = os.path.join(self.REPO_ROOT, "docs", "engineering", "medtech", "iec62304_profile.md")
        self.assertTrue(os.path.isfile(profile_path))
        with open(profile_path, encoding="utf-8") as fh:
            text = fh.read()
        self.assertIn("**Document ID**: `DOC-PRO-MEDTECH`", text)
        self.assertIn("## Change History", text)
        for clause in ("4.3", "5.1", "5.2", "5.3", "5.4", "5.5", "5.6", "5.7", "5.8", "§6", "§7", "§8", "§9"):
            self.assertIn(clause, text, f"Missing IEC 62304 clause '{clause}' in iec62304_profile.md")
        for tag in ("COVERED_BY_ASPICE", "EXTENDED_BY_MEDTECH_PROFILE", "OUT_OF_SCOPE_REGULATORY_QMS"):
            self.assertIn(tag, text)

    @tst("TST-PRO-174.2")
    def test_safety_class_mapping_and_dsp_segregation_defined(self):
        profile_path = os.path.join(self.REPO_ROOT, "docs", "engineering", "medtech", "iec62304_profile.md")
        with open(profile_path, encoding="utf-8") as fh:
            text = fh.read()
        for token in ("Class A", "Class B", "Class C", "tier-c", "tier-b", "tier-a", "Hazard", "SOUP", "Use-Error", "Verification Dossier"):
            self.assertIn(token, text, f"Missing safety classification token '{token}'")
        for pkg in ("banalservice.devices.hrv", "trainingtracker.physiology", "DfaCalculator.kt", "HrvRmssdCalculator.kt", "HrvReadinessCalculator.kt", "PolarPmdStreamCoordinator.kt"):
            self.assertIn(pkg, text, f"Missing code-grounded DSP/BLE boundary token '{pkg}'")
        self.assertIn("HrvRollingEngine.kt", text)
        self.assertIn("Context?", text)

    @tst("TST-PRO-174.3")
    def test_non_medical_boundary_and_opt_in_skill_hooks(self):
        profile_path = os.path.join(self.REPO_ROOT, "docs", "engineering", "medtech", "iec62304_profile.md")
        with open(profile_path, encoding="utf-8") as fh:
            profile_text = fh.read()
        self.assertIn("non-medical sports & wellness", profile_text.lower())
        self.assertIn("🐞", profile_text)
        self.assertIn("ATT-10352", profile_text)
        for skill_rel in (
            os.path.join(".agents", "skills", "stage1-analysis", "SKILL.md"),
            os.path.join(".agents", "skills", "stage2-req-test-spec", "SKILL.md"),
            os.path.join(".agents", "skills", "stage3-impl-plan", "SKILL.md"),
            os.path.join(".agents", "skills", "stage6-final-review", "SKILL.md"),
        ):
            with open(os.path.join(self.REPO_ROOT, skill_rel), encoding="utf-8") as fh:
                skill_text = fh.read()
            self.assertIn("medtech-profile", skill_text, f"Missing opt-in medtech-profile hook in {skill_rel}")
            self.assertIn("iec62304_profile.md", skill_text, f"Missing profile link in {skill_rel}")

    @tst("TST-PRO-174.4")
    def test_medtech_directory_registered_in_engineering_allowlist(self):
        self.assertIn("medtech", ALLOWED_ENGINEERING_ENTRIES)
        with tempfile.TemporaryDirectory() as tmpdir:
            eng_dir = os.path.join(tmpdir, "docs", "engineering")
            os.makedirs(os.path.join(eng_dir, "medtech"), exist_ok=True)
            with open(os.path.join(eng_dir, "medtech", "iec62304_profile.md"), "w", encoding="utf-8") as fh:
                fh.write("# placeholder\n")
            ok, errs = verify_engineering_directory_structure(eng_dir=eng_dir)
            self.assertTrue(ok, f"Expected medtech/ to pass engineering dir check: {errs}")


class TestAtt10664WeeklyGovernanceAndRiskCompaction(unittest.TestCase):
    """ATT-10664 / REQ-PRO-177.3 & .4 / TST-PRO-177.3 & .4."""

    REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

    @tst("TST-PRO-177.3")
    def test_weekly_evidence_norm_weekly_audit_5pct_and_weekly_tag_prior_baseline(self):
        import tools.verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmpdir:
            # 1. verify_test_evidence hyphen->underscore normalization (weekly/2026-KW52 & weekly_2026-KW52 -> weekly_2026_KW52.json)
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            with open(os.path.join(ev_dir, "weekly_2026_KW52.json"), "w", encoding="utf-8") as fh:
                json.dump({"unit_tests": {"total": 50, "passed": 50, "failures": 0, "errors": 0}}, fh)
            for target in ("weekly/2026-KW52", "weekly_2026-KW52"):
                ok_ev, diag_ev = vrg.verify_test_evidence(target_id=target, repo_root=tmpdir, require_ancestry=False)
                self.assertTrue(ok_ev, f"Expected {target} to resolve weekly_2026_KW52.json: {diag_ev}")

            # 2. verify_qa_audits accepts weekly_audit_*.md at >= 5% while rejecting < 5% and keeping weekly_qa_*.md separate
            qa_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(qa_dir, exist_ok=True)
            wk_pass = os.path.join(qa_dir, "weekly_audit_2026_KW52.md")
            with open(wk_pass, "w", encoding="utf-8") as fh:
                fh.write(
                    "# Weekly QA Process-Compliance Audit: 2026-KW52\n"
                    "**Auditor Role**: `qa`\n"
                    "| **Sample Size** | 2 / 40 tickets (>= 5% stratified dynamic threshold enforced) |\n"
                    "| **Overall Process Verdict** | **COMPLIANT** |\n"
                    "| ATT-11001 | COMPLIANT |\n| ATT-11002 | COMPLIANT |\n"
                )
            ok_qa, diag_qa = vrg.verify_qa_audits(repo_root=tmpdir)
            self.assertTrue(ok_qa, f"Expected 2/40 weekly_audit_ to pass >=5%: {diag_qa}")
            ok_qa_t, diag_qa_t = vrg.verify_qa_audits(sprint_name="weekly/2026-KW52", repo_root=tmpdir)
            self.assertTrue(ok_qa_t, f"Expected targeted weekly/2026-KW52 audit check to pass: {diag_qa_t}")

            # 2 / 60 is below ceil(60 * 0.05) = 3 -> must fail
            with open(wk_pass, "w", encoding="utf-8") as fh:
                fh.write(
                    "# Weekly QA Process-Compliance Audit: 2026-KW52\n"
                    "**Auditor Role**: `qa`\n"
                    "| **Sample Size** | 2 / 60 tickets (>= 5% stratified dynamic threshold enforced) |\n"
                    "| **Overall Process Verdict** | **COMPLIANT** |\n"
                    "| ATT-11001 | COMPLIANT |\n| ATT-11002 | COMPLIANT |\n"
                )
            ok_qa_fail, diag_qa_fail = vrg.verify_qa_audits(repo_root=tmpdir)
            self.assertFalse(ok_qa_fail, f"Expected 2/60 weekly_audit_ to fail <5%: {diag_qa_fail}")
            self.assertTrue(any("5%" in d for d in diag_qa_fail))

            # 3. _collect_develop_commits_since_prior_baseline scans both refs/tags/sprint/* and refs/tags/weekly/*
            env = dict(os.environ, GIT_AUTHOR_NAME="Test", GIT_AUTHOR_EMAIL="t@e.com", GIT_COMMITTER_NAME="Test", GIT_COMMITTER_EMAIL="t@e.com")
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as fh:
                fh.write("v1\n")
            subprocess.check_call(["git", "add", "a.txt"], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "ATT-1: c1"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            env_t1 = dict(env, GIT_COMMITTER_DATE="2026-12-24T22:00:00Z")
            subprocess.check_call(["git", "tag", "-a", "sprint/2026-12-24_03_Nacht", "-m", "sprint tag"], cwd=tmpdir, env=env_t1)

            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as fh:
                fh.write("v2\n")
            subprocess.check_call(["git", "add", "a.txt"], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "ATT-2: c2"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            env_t2 = dict(env, GIT_COMMITTER_DATE="2026-12-26T00:00:00Z")
            subprocess.check_call(["git", "tag", "-a", "weekly/2026-KW52", "-m", "weekly tag"], cwd=tmpdir, env=env_t2)

            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as fh:
                fh.write("v3\n")
            subprocess.check_call(["git", "add", "a.txt"], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "ATT-3: c3"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            prior, revs = vrg._collect_develop_commits_since_prior_baseline(tmpdir, develop_ref="develop")
            self.assertEqual(prior, "weekly/2026-KW52")
            self.assertEqual(len(revs), 1)
            prior_excl, revs_excl = vrg._collect_develop_commits_since_prior_baseline(
                tmpdir, develop_ref="develop", exclude_baseline="weekly/2026-KW52"
            )
            self.assertEqual(prior_excl, "sprint/2026-12-24_03_Nacht")
            self.assertEqual(len(revs_excl), 2)

    @tst("TST-PRO-177.4")
    def test_risk_register_compacted_and_archive_allowlisted_and_protected(self):
        import tools.verify_requirement_governance as vrg

        risk_path = os.path.join(self.REPO_ROOT, "docs", "management", "risk_register.md")
        arch_path = os.path.join(self.REPO_ROOT, "docs", "engineering", "risk_register_archive_2026.md")
        self.assertTrue(os.path.isfile(risk_path))
        self.assertTrue(os.path.isfile(arch_path))
        self.assertLessEqual(os.path.getsize(risk_path), 30720, "docs/management/risk_register.md must be <= 30 KB")
        self.assertGreater(os.path.getsize(arch_path), 100000, "Archive must preserve full 2026 history")

        with open(risk_path, "r", encoding="utf-8") as fh:
            rtxt = fh.read()
        for i in range(1, 14):
            self.assertIn(f"RISK-{i:03d}", rtxt)
        for anchor in ("DOC-MGT-RISK", "2026-46.1", "2026-11-10", "2026-46.6", "SKIPPED", "Rule 3.4 / Rule 83", "risk_register_archive_2026.md"):
            self.assertIn(anchor, rtxt)

        self.assertIn("risk_register_archive_2026.md", ALLOWED_ENGINEERING_ENTRIES)
        self.assertIn("docs/engineering/risk_register_archive_2026.md", vrg.RETRO_PROTECTED_EXACT)
        ok_eng, errs_eng = verify_engineering_directory_structure(eng_dir=os.path.join(self.REPO_ROOT, "docs", "engineering"))
        self.assertTrue(ok_eng, f"Canonical engineering directory check failed: {errs_eng}")


    @tst("TST-PRO-180.2")
    def test_verify_governance_propagates_repo_root_and_scopes_skip_tripwires_strictly(self):
        """TST-PRO-180.2 / ATT-10278 (G-02): All verify_governance sub-checks pass repo_root and --skip-tripwires skips ONLY the 3 Rule 81 tripwires."""
        import ast
        import tools.verify_requirement_governance as vrg

        src_path = os.path.join(self.REPO_ROOT, "tools", "verify_requirement_governance.py")
        with open(src_path, "r", encoding="utf-8") as fh:
            tree = ast.parse(fh.read())

        fn = next(n for n in tree.body if isinstance(n, ast.FunctionDef) and n.name == "verify_governance")
        # 1. Every verify_* call (except verify_coverage_thresholds which consumes cov_report) passes repo_root or eng_dir
        missing_root = []
        for sub in ast.walk(fn):
            if isinstance(sub, ast.Call) and isinstance(sub.func, ast.Name) and sub.func.id.startswith("verify_"):
                if sub.func.id == "verify_coverage_thresholds":
                    continue
                kws = {k.arg for k in sub.keywords}
                if "repo_root" not in kws and "eng_dir" not in kws:
                    missing_root.append((sub.func.id, sub.lineno))
        self.assertEqual(missing_root, [], f"verify_governance() sub-checks missing repo_root: {missing_root}")

        # 2. `if not skip_tripwires:` block contains strictly the 3 Rule 81 tripwires
        skip_if = next(
            n for n in fn.body
            if isinstance(n, ast.If)
            and isinstance(n.test, ast.UnaryOp)
            and isinstance(n.test.operand, ast.Name)
            and n.test.operand.id == "skip_tripwires"
        )
        skipped_calls = [
            sub.func.id for sub in ast.walk(skip_if)
            if isinstance(sub, ast.Call) and isinstance(sub.func, ast.Name) and sub.func.id.startswith("verify_")
        ]
        self.assertEqual(
            skipped_calls,
            ["verify_composable_islands", "verify_repository_encapsulation", "verify_architecture_and_system_specs"],
        )


class TestAtt10279SubprocessTimeoutAudit(unittest.TestCase):
    """ATT-10279 / TST-PRO-181.3 & TST-PRO-181.4: Zero unbounded subprocess/urlopen calls across 8 audited tools & strict --check-metrics."""

    @tst("TST-PRO-181.3")
    def test_ast_zero_unbounded_subprocess_and_urlopen_calls_and_jira_util_loc_ceiling(self):
        import ast
        import pathlib
        import parallel_sprint_lock as psl

        repo_root = pathlib.Path(__file__).resolve().parent.parent
        audited = [
            "tools/parallel_sprint_lock.py",
            "device_testing/agent_emulator.py",
            "tools/jira_util.py",
            "device_testing/run_multi_os_emulator_sweep.py",
            "tools/baseline_manager.py",
            "tools/sprint_metrics.py",
            "tools/method_scorecard.py",
            "tools/verify_requirement_governance.py",
            "tools/auto_gate.py",
            "tools/review_tool.py",
        ] + sorted(
            str(p.relative_to(repo_root))
            for sub in ("_jira", "_governance")
            for p in (repo_root / "tools" / sub).glob("*.py")
        )
        unbounded_subproc = []
        unbounded_urlopen = []
        for rel in audited:
            src = (repo_root / rel).read_text(encoding="utf-8")
            tree = ast.parse(src, filename=rel)
            for node in ast.walk(tree):
                if isinstance(node, ast.Call) and isinstance(node.func, ast.Attribute):
                    kws = {k.arg for k in node.keywords}
                    if (
                        isinstance(node.func.value, ast.Name)
                        and node.func.value.id == "subprocess"
                        and node.func.attr in ("run", "check_output", "call", "check_call")
                        and "timeout" not in kws
                    ):
                        unbounded_subproc.append(f"{rel}:{node.lineno} (subprocess.{node.func.attr})")
                    elif node.func.attr == "urlopen" and "timeout" not in kws:
                        unbounded_urlopen.append(f"{rel}:{node.lineno} (urlopen)")

        self.assertEqual(unbounded_subproc, [], f"Unbounded subprocess calls found: {unbounded_subproc}")
        self.assertEqual(unbounded_urlopen, [], f"Unbounded urlopen calls found: {unbounded_urlopen}")
        self.assertGreaterEqual(psl.DEFAULT_GIT_CMD_TIMEOUT_SEC, 120.0)
        jira_loc = len((repo_root / "tools/jira_util.py").read_text(encoding="utf-8").splitlines())
        self.assertLessEqual(jira_loc, 13540, f"tools/jira_util.py exceeded 13,540 LoC ceiling: {jira_loc}")

    @tst("TST-PRO-181.4")
    def test_verify_sprint_metrics_remains_strict_on_corrupt_jsonl_lines(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            metrics_dir = os.path.join(tmpdir, "docs", "engineering", "metrics")
            os.makedirs(metrics_dir, exist_ok=True)
            with open(os.path.join(metrics_dir, "process_metrics.jsonl"), "w", encoding="utf-8") as fh:
                fh.write(
                    '{"sprint_id": 602, "sprint_name": "2026-12-25_01_Früh", '
                    '"throughput": {"total_story_points": 5, "completed_story_points": 5}, '
                    '"quality_gates": {}}\n{corrupt-json\n'
                )
            ok, errors = vrg.verify_sprint_metrics(repo_root=tmpdir)
            self.assertFalse(ok)
            self.assertTrue(
                any("Invalid JSON" in str(e) or "JSON" in str(e) for e in errors),
                f"Expected strict JSONL error from verify_sprint_metrics, got ok={ok} errors={errors}",
            )


class TestAtt10282GovernanceModularization(unittest.TestCase):
    """ATT-10282 / TST-PRO-188.1 & TST-PRO-188.4: Governance LoC budgets, zero silent except: pass, dual-alias facade, and bisect line accuracy."""

    @tst("TST-PRO-188.1")
    def test_governance_modularization_loc_zero_silent_except_and_dual_alias(self):
        import ast
        import glob
        from unittest.mock import patch
        import tools.verify_requirement_governance as pkg_vrg

        tools_dir = os.path.dirname(os.path.abspath(__file__))
        facade_path = os.path.join(tools_dir, "verify_requirement_governance.py")
        submodules = sorted(glob.glob(os.path.join(tools_dir, "_governance", "*.py")))
        self.assertGreaterEqual(len(submodules), 8)
        with open(facade_path, encoding="utf-8") as fh:
            facade_loc = len(fh.read().splitlines())
        self.assertLessEqual(facade_loc, 2500, f"verify_requirement_governance.py LoC {facade_loc} > 2500")

        silent = []
        for path in [facade_path] + submodules:
            with open(path, encoding="utf-8") as fh:
                lines = fh.read().splitlines()
            if path != facade_path:
                self.assertLessEqual(len(lines), 1500, f"{path} LoC {len(lines)} > 1500")
            tree = ast.parse("\n".join(lines), filename=path)
            for node in ast.walk(tree):
                if isinstance(node, ast.ExceptHandler) and len(node.body) == 1 and isinstance(node.body[0], (ast.Pass, ast.Continue)):
                    silent.append(f"{os.path.basename(path)}:{node.lineno}")
        self.assertEqual(silent, [], f"Silent except: pass/continue found in governance package: {silent}")

        with patch.object(pkg_vrg, "verify_conflict_markers", return_value=(True, ["DUAL_ALIAS_OK"])):
            from _governance.diagnostics import gov as _gov_proxy
            self.assertEqual(_gov_proxy.verify_conflict_markers()[1], ["DUAL_ALIAS_OK"])

        # Visible WARNING diagnostic to stderr (never silent no-op debug with zero handlers)
        from _governance.diagnostics import _log_swallowed_exception as _gov_log
        err_buf = io.StringIO()
        with patch("sys.stderr", err_buf):
            _gov_log("audit_test", RuntimeError("unreadable audit file"))
        self.assertIn("WARNING", err_buf.getvalue())
        self.assertIn("unreadable audit file", err_buf.getvalue())

        # Synthetic exec facade must never leak into canonical verify_requirement_governance lookups
        import importlib.util
        from _governance import diagnostics as gov_diag

        spec = importlib.util.spec_from_file_location("vrg_leak_probe_mod", facade_path)
        syn_vrg = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(syn_vrg)
        try:
            leaked = lambda *a, **kw: (False, ["LEAKED"])
            syn_vrg.verify_conflict_markers = leaked
            self.assertIsNot(gov_diag._facade_attr("verify_conflict_markers"), leaked)
            with gov_diag.active_facade(syn_vrg.__dict__):
                self.assertIs(gov_diag._facade_attr("verify_conflict_markers"), leaked)
            self.assertIsNot(gov_diag._facade_attr("verify_conflict_markers"), leaked)
        finally:
            gov_diag.unregister_facade(syn_vrg.__dict__)
        remaining = [id(object.__getattribute__(r, "_mapping")) for r in gov_diag._REGISTERED_FACADES]
        self.assertNotIn(id(syn_vrg.__dict__), remaining)

    @tst("TST-PRO-188.4")
    def test_cursor_kt_extractor_and_bisect_line_numbers_exact_parity(self):
        from _governance.tst_evidence_extract import _extract_kt_java_method_tst_links

        kt_src = (
            "package com.example.perf\n"
            "// Comment mentioning TST-PRO-999 must be ignored\n"
            "class SamplePerfTest {\n"
            '    @Tst("TST-PRO-188.4")\n'
            "    fun testBisectLineAccuracy() {\n"
            '        val bodyStr = "TST-PRO-998 { not a real brace }"\n'
            "        if (true) { val nested = 1 }\n"
            "    }\n"
            "    fun testName_TST_PRO_188_5() {\n"
            "        assert(true)\n"
            "    }\n"
            "}\n"
        )
        rows = _extract_kt_java_method_tst_links("app/src/test/SamplePerfTest.kt", kt_src)
        self.assertEqual(len(rows), 2, rows)
        self.assertEqual((rows[0]["method"], rows[0]["line"], rows[0]["raw_tag"]), ("testBisectLineAccuracy", 4, "TST-PRO-188.4"))
        self.assertEqual((rows[1]["method"], rows[1]["line"], rows[1]["base_id"]), ("testName_TST_PRO_188_5", 9, "TST-PRO-188"))

    @tst("TST-PRO-190.1")
    @tst("TST-PRO-190.2")
    @tst("TST-PRO-190.3")
    def test_att_10665_ledger_validation_reexports_and_milestone_coexistence(self):
        """TST-PRO-190.1-.3 / ATT-10665: Re-exports, non-approval zero-fabrication ledger checks, and weekly+milestone coexistence in load_authentic_po_sessions."""
        from tools import verify_requirement_governance as vrg

        self.assertTrue(vrg.is_valid_milestone_label("V5.0.0-rc1"))
        self.assertTrue(vrg.is_valid_milestone_label("V5.0.0"))
        self.assertFalse(vrg.is_valid_milestone_label("2026-KW52"))
        wins = vrg.parse_po_absence_windows([
            {"status": "PLANNED_ABSENCE", "start_date": "2026-12-28", "end_date": "2027-01-10", "note": "Vac"},
            {"status": "PLANNED_ABSENCE_CLEARED", "cleared_date": "2027-01-05"},
        ])
        self.assertEqual(len(wins), 1)
        self.assertEqual(wins[0]["end_date"], "2027-01-04")
        self.assertTrue(vrg.is_iso_week_covered_by_po_away("2026-KW53", wins))
        self.assertFalse(vrg.is_iso_week_covered_by_po_away("2027-KW02", wins))

        with tempfile.TemporaryDirectory() as tmpdir:
            env = dict(os.environ)
            env.update({
                "GIT_AUTHOR_NAME": "Rainer Blind", "GIT_AUTHOR_EMAIL": "rainer.blind@gmail.com",
                "GIT_COMMITTER_NAME": "Rainer Blind", "GIT_COMMITTER_EMAIL": "rainer.blind@gmail.com",
            })
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            doc_rel = "docs/coding_standards.md"
            os.makedirs(os.path.join(tmpdir, "docs", "engineering", "reviews"), exist_ok=True)
            with open(os.path.join(tmpdir, doc_rel), "w", encoding="utf-8") as fh:
                fh.write("# Coding Standards\n\n**Document ID**: `DOC-STD-CODING`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10665: seed"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            sha1 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()

            # Weekly APPROVED + distinct milestone APPROVED in same iso_week coexist in load_authentic_po_sessions
            tr1 = f"Human-Approved: Rainer Blind (PO) 2026-12-28 baseline={sha1}"
            row_wk = {"iso_week": "2026-KW53", "status": "APPROVED", "approver": "Rainer Blind (PO)", "baseline_sha": sha1, "minutes": 20.0, "human_approved_trailer": tr1, "deviation": None, "notes": "Weekly", "recorded_at": "2026-12-28T10:00:00+00:00"}
            sess_path = os.path.join(tmpdir, "docs", "engineering", "reviews", "po_sessions.jsonl")
            with open(sess_path, "w", encoding="utf-8") as fh:
                fh.write(json.dumps(row_wk, sort_keys=True) + "\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10665: weekly\n\n{tr1}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            sha2 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            tr2 = f"Human-Approved: Rainer Blind (PO) 2026-12-30 baseline={sha2}"
            row_ms = {"iso_week": "2026-KW53", "milestone": "V5.0.0-rc1", "status": "APPROVED", "approver": "Rainer Blind (PO)", "baseline_sha": sha2, "minutes": 15.0, "human_approved_trailer": tr2, "deviation": None, "notes": "RC1", "recorded_at": "2026-12-30T10:00:00+00:00"}
            row_away = {"iso_week": None, "status": "PLANNED_ABSENCE", "start_date": "2027-01-04", "end_date": "2027-01-10", "note": "Ski", "approver": None, "baseline_sha": None, "human_approved_trailer": None, "deviation": None}
            row_async = {"iso_week": "2027-KW02", "status": "ASYNC_ACTIVE", "async_accepted_count": 2, "approver": None, "baseline_sha": None, "human_approved_trailer": None, "deviation": None}
            with open(sess_path, "a", encoding="utf-8") as fh:
                for r in (row_ms, row_away, row_async):
                    fh.write(json.dumps(r, sort_keys=True) + "\n")
            with open(os.path.join(tmpdir, doc_rel), "w", encoding="utf-8") as fh:
                fh.write(
                    f"# Coding Standards\n\n**Document ID**: `DOC-STD-CODING`  \n**Version**: 1.0.1  \n"
                    f"**Status**: Approved  \n**Approver**: Rainer Blind (PO)  \n"
                    f"**Last-Approved-Baseline**: V5.0.0-rc1 @ {sha2[:8]}  \n"
                    f"**Working-Tip-State**: Clean  \n\n## Change History\n| Version |\n| :--- |\n| `1.0.1` |\n"
                )
            subprocess.run(["git", "add", "."], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10665: rc1\n\n{tr2}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            ok_l, errs_l, _ = vrg.verify_po_sessions_ledger(repo_root=tmpdir)
            self.assertTrue(ok_l, errs_l)
            sessions = vrg.load_authentic_po_sessions(repo_root=tmpdir)
            self.assertTrue(vrg.is_authentic_baseline_anchor("2026-KW53", sha1, sessions))
            self.assertTrue(vrg.is_authentic_baseline_anchor("V5.0.0-rc1", sha2, sessions))
            ok_hdr, errs_hdr = vrg.verify_work_product_headers(repo_root=tmpdir, check_diff=False)
            self.assertTrue(ok_hdr, errs_hdr)

            # Synthetic approval hidden inside PLANNED_ABSENCE must fail verify_po_sessions_ledger
            with open(sess_path, "a", encoding="utf-8") as fh:
                fh.write(json.dumps({"iso_week": None, "status": "PLANNED_ABSENCE", "start_date": "2027-02-01", "end_date": "2027-02-05", "approver": "Rainer Blind (PO)"}) + "\n")
            ok_bad, errs_bad, _ = vrg.verify_po_sessions_ledger(repo_root=tmpdir)
            self.assertFalse(ok_bad)
            self.assertTrue(any("must not set 'approver'" in e for e in errs_bad), errs_bad)

    @tst("TST-PRO-192.3")
    def test_att_10407_device_testing_governance_discovery_and_gated_paths(self):
        """ATT-10407 / TST-PRO-192.3: Governance scans device_testing/ for @tst, index, orphans, and gated paths."""
        import parallel_sprint_lock as psl
        import baseline_manager as bm

        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        scanned_rels = {rel for rel, _ in vrg._collect_test_files_for_scanning(repo_root=repo_root)}
        self.assertIn("device_testing/test_agent_emulator.py", scanned_rels)
        self.assertIn("device_testing/test_extract_pixel_field_evidence.py", scanned_rels)
        by_base, _ = vrg._collect_test_file_index(repo_root)
        self.assertIn("device_testing/test_agent_emulator.py", by_base.get("test_agent_emulator.py", []))
        self.assertTrue(vrg._is_gated_code_or_test_path("device_testing/agent_emulator.py"))
        ok_chore, _ = psl._validate_merge_commit_hygiene(["device_testing/agent_emulator.py"], "chore: bump", "ATT-10407")
        self.assertFalse(ok_chore)
        self.assertIn("device_testing/", bm._BETA_INTERNAL_ONLY_PREFIXES)


class TestATT11005WeeklyBaseRefAndWeekSelector(unittest.TestCase):
    """ATT-11005 (G52-01 / REQ-PRO-198 / TST-PRO-198): Explicit --base-ref precedence, --week, and Monday lookback."""

    @staticmethod
    def _git_env(ts):
        env = os.environ.copy()
        env.update({"GIT_AUTHOR_NAME": "T", "GIT_AUTHOR_EMAIL": "t@e", "GIT_COMMITTER_NAME": "T", "GIT_COMMITTER_EMAIL": "t@e", "GIT_AUTHOR_DATE": ts, "GIT_COMMITTER_DATE": ts})
        return env

    @classmethod
    def _commit(cls, repo, rel_path, content, msg, ts):
        fp = os.path.join(repo, rel_path)
        os.makedirs(os.path.dirname(fp), exist_ok=True)
        with open(fp, "w", encoding="utf-8") as fh:
            fh.write(content)
        env = cls._git_env(ts)
        subprocess.run(["git", "add", "."], cwd=repo, env=env, check=True, stdout=subprocess.DEVNULL)
        subprocess.run(["git", "commit", "-m", msg], cwd=repo, env=env, check=True, stdout=subprocess.DEVNULL)
        return subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()

    @classmethod
    def _run_cli(cls, argv):
        out, err = io.StringIO(), io.StringIO()
        try:
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
                governance_cli_main(argv)
            return 0, out.getvalue(), err.getvalue()
        except SystemExit as exc:
            return exc.code, out.getvalue(), err.getvalue()

    @tst("TST-PRO-198.1")
    def test_tst_pro_198_1_explicit_base_ref_precedence_over_weekly_and_week(self):
        """TST-PRO-198.1: Explicit --base-ref is honored alongside --weekly/--week; INFO suppressed under --coverage-json."""
        with tempfile.TemporaryDirectory() as tmp:
            cur_y, cur_w, _ = datetime.datetime.now().isocalendar()
            cur_mon = datetime.datetime.fromisocalendar(cur_y, cur_w, 1)
            t_base = (cur_mon - datetime.timedelta(days=10)).strftime("%Y-%m-%dT10:00:00+00:00")
            t_bad = (cur_mon - datetime.timedelta(days=8)).strftime("%Y-%m-%dT12:00:00+00:00")
            t_clean = (cur_mon + datetime.timedelta(days=2)).strftime("%Y-%m-%dT12:00:00+00:00")
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, env=self._git_env(t_base), check=True, stdout=subprocess.DEVNULL)
            c_base = self._commit(tmp, "a.txt", "base\n", "ATT-11005: base", t_base)
            self._commit(tmp, "illegal.py", "x = 1\n", "chore(ceremony2): violation", t_bad)
            self._commit(tmp, "docs/engineering/retros/Sprint_Review_and_Retro_ATT-1.md", "# ok\n", "chore(ceremony2): ok", t_clean)

            rc, out, err = self._run_cli(["--repo-root", tmp, "--weekly", "--base-ref", c_base, "--check-retro-allowlist"])
            self.assertEqual(rc, 1)
            self.assertIn(f"INFO: --weekly honoring explicit --base-ref '{c_base}'.", out)
            self.assertIn("=== Weekly Governance Summary ===", out)
            self.assertIn("illegal.py", err)

            rc2, out2, _ = self._run_cli(["--repo-root", tmp, "--weekly", "--base-ref", c_base, "--week", "2026-KW53", "--check-retro-allowlist"])
            self.assertEqual(rc2, 1)
            self.assertIn(f"Explicit --base-ref '{c_base}' takes precedence over --week '2026-KW53'.", out2)

            rc_j, out_j, _ = self._run_cli(["--repo-root", tmp, "--weekly", "--base-ref", c_base, "--week", "2026-KW53", "--coverage-json"])
            self.assertEqual(rc_j, 0)
            self.assertNotIn("INFO:", out_j)
            self.assertIsInstance(json.loads(out_j), dict)

            rc_bad, _, _ = self._run_cli(["--repo-root", tmp, "--weekly", "--base-ref", c_base, "--week", "2026-W52", "--check-retro-allowlist"])
            self.assertEqual(rc_bad, 2)

    @tst("TST-PRO-198.2")
    def test_tst_pro_198_2_week_selector_validation_and_diff_scoped_quality(self):
        """TST-PRO-198.2: --week resolves exact ISO week (no lookback), rejects invalid weeks, keeps --check-req-quality diff-scoped."""
        for wk, exp in (("2026-KW52", (2026, 52)), ("2026-KW53", (2026, 53)), ("2027-KW01", (2027, 1))):
            self.assertEqual(parse_iso_week(wk), exp)
        for bad in ("2026-W52", "2026-KW00", "2026-KW54", "2025-KW53", "2026-KW52\n", "2026-kw52", "", None, 202652):
            with self.assertRaises(ValueError, msg=f"Expected ValueError for {bad!r}"):
                parse_iso_week(bad)

        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, env=self._git_env("2026-12-20T22:00:00+00:00"), check=True, stdout=subprocess.DEVNULL)
            bad_kw51 = (
                "# Living Requirements\n\n### REQ-PRO-901: Old Broken [Planned]\n"
                "- **Tests**: `TST-PRO-901`\n- **Priority**: High\n- **Type**: Non-Functional\n"
                "- **Verification Method**: Unit\n- **Description**: System SHALL a AND SHALL b.\n"
            )
            c_kw51 = self._commit(tmp, "docs/requirements/req_process_stability_part1.md", bad_kw51, "ATT-11005: kw51", "2026-12-20T22:00:00+00:00")
            bad_kw52 = bad_kw51 + (
                "\n### REQ-PRO-902: KW52 Broken [Planned]\n- **Tests**: `TST-PRO-902`\n"
                "- **Priority**: High\n- **Type**: Non-Functional\n- **Verification Method**: Unit\n"
                "- **Description**: System SHALL x AND SHALL y.\n"
            )
            self._commit(tmp, "docs/requirements/req_process_stability_part1.md", bad_kw52, "ATT-11005: kw52 req", "2026-12-23T12:00:00+00:00")
            c_kw52 = self._commit(tmp, "bad_kw52.py", "bad = 1\n", "chore(ceremony2): kw52 bad", "2026-12-24T12:00:00+00:00")
            self._commit(tmp, "docs/engineering/retros/Sprint_Review_and_Retro_ATT-2.md", "# kw53\n", "chore(ceremony2): kw53 ok", "2026-12-28T09:00:00+00:00")

            mon_kw53 = datetime.datetime(2026, 12, 28, 10, 0, 0, tzinfo=datetime.timezone.utc)
            r52, d52 = resolve_weekly_base_ref(repo_root=tmp, now=mon_kw53, week="2026-KW52")
            self.assertEqual(r52, c_kw51)
            self.assertIn("2026-KW52", d52)
            self.assertNotIn("Monday lookback", d52)
            r53, d53 = resolve_weekly_base_ref(repo_root=tmp, now=mon_kw53, week="2026-KW53")
            self.assertEqual(r53, c_kw52)
            self.assertIn("2026-KW53", d53)

            rc52, _, err52 = self._run_cli(["--repo-root", tmp, "--weekly", "--week", "2026-KW52", "--check-retro-allowlist"])
            self.assertEqual(rc52, 1)
            self.assertIn("bad_kw52.py", err52)
            self.assertEqual(self._run_cli(["--repo-root", tmp, "--weekly", "--week", "2026-KW53", "--check-retro-allowlist"])[0], 0)
            # Standalone --week --check-req-quality stays diff-scoped (G4)
            self.assertEqual(self._run_cli(["--repo-root", tmp, "--week", "2026-KW53", "--check-req-quality"])[0], 0)
            rc_q52, _, err_q52 = self._run_cli(["--repo-root", tmp, "--week", "2026-KW52", "--check-req-quality"])
            self.assertEqual(rc_q52, 1)
            self.assertIn("REQ-PRO-902", err_q52)
            self.assertNotIn("REQ-PRO-901", err_q52)
            self.assertEqual(self._run_cli(["--repo-root", tmp, "--week", "2025-KW53", "--check-retro-allowlist"])[0], 2)

    @tst("TST-PRO-198.3")
    def test_tst_pro_198_3_monday_lookback_utc_exact_midnight_and_year_rollover(self):
        """TST-PRO-198.3: Monday <24h prior-week lookback, Tuesday boundary, strict <00:00:00, UTC tz & 53-week year rollover."""
        utc = datetime.timezone.utc
        with tempfile.TemporaryDirectory() as tmp:
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, env=self._git_env("2026-12-20T23:59:59+00:00"), check=True, stdout=subprocess.DEVNULL)
            c_kw51 = self._commit(tmp, "f.txt", "kw51\n", "ATT-11005: kw51", "2026-12-20T23:59:59+00:00")
            self._commit(tmp, "f.txt", "kw52_00\n", "ATT-11005: exact midnight", "2026-12-21T00:00:00+00:00")
            c_kw52 = self._commit(tmp, "f.txt", "kw52\n", "ATT-11005: kw52", "2026-12-27T22:00:00+00:00")
            c_kw53 = self._commit(tmp, "f.txt", "kw53\n", "ATT-11005: kw53", "2027-01-03T20:00:00+00:00")
            self._commit(tmp, "f.txt", "2027w01\n", "ATT-11005: 2027 kw01", "2027-01-04T09:00:00+00:00")

            self.assertEqual(resolve_weekly_base_ref(repo_root=tmp, now=datetime.datetime(2026, 12, 22, 10, 0, tzinfo=utc))[0], c_kw51)
            for mon_dt in (datetime.datetime(2026, 12, 28, 0, 0, 0, tzinfo=utc), datetime.datetime(2026, 12, 28, 14, 0, 0, tzinfo=utc), datetime.datetime(2026, 12, 28, 23, 59, 59, tzinfo=utc), datetime.datetime(2026, 12, 28, 14, 0, 0)):
                r_mon, d_mon = resolve_weekly_base_ref(repo_root=tmp, now=mon_dt)
                self.assertEqual(r_mon, c_kw51, d_mon)
                self.assertIn("2026-KW52", d_mon)
                self.assertIn("Monday lookback", d_mon)
            r_tue, d_tue = resolve_weekly_base_ref(repo_root=tmp, now=datetime.datetime(2026, 12, 29, 0, 0, 0, tzinfo=utc))
            self.assertEqual(r_tue, c_kw52)
            self.assertIn("2026-KW53", d_tue)
            self.assertNotIn("Monday lookback", d_tue)
            r_roll, d_roll = resolve_weekly_base_ref(repo_root=tmp, now=datetime.datetime(2027, 1, 4, 8, 0, 0, tzinfo=utc))
            self.assertEqual(r_roll, c_kw52)
            self.assertIn("2026-KW53", d_roll)
            self.assertIn("Monday lookback", d_roll)
            r_tue27, d_tue27 = resolve_weekly_base_ref(repo_root=tmp, now=datetime.datetime(2027, 1, 5, 0, 0, 0, tzinfo=utc))
            self.assertEqual(r_tue27, c_kw53)
            self.assertIn("2027-KW01", d_tue27)
            self.assertNotIn("Monday lookback", d_tue27)


class TestATT11011ReleaseDossierFreshness(unittest.TestCase):
    """ATT-11011 / TST-PRO-200.1: Synthetic-tempdir release dossier freshness guard (>7d / lagging SHA / shipped-tag exemption / docs-only delta)."""

    @staticmethod
    def _git(cwd, *args):
        return subprocess.check_output(["git", *args], cwd=cwd, text=True, stderr=subprocess.STDOUT).strip()

    def _init_repo(self, tmp):
        self._git(tmp, "init", "-b", "develop")
        self._git(tmp, "config", "user.email", "ci@example.com")
        self._git(tmp, "config", "user.name", "CI")
        with open(os.path.join(tmp, "app.txt"), "w", encoding="utf-8") as fh:
            fh.write("v1\n")
        self._git(tmp, "add", ".")
        self._git(tmp, "commit", "-m", "ATT-11011: init")
        return self._git(tmp, "rev-parse", "HEAD")

    @staticmethod
    def _write_dossier(tmp, tag, ts_iso, sha, approval_md=None, approval_json=None):
        ddir = os.path.join(tmp, "docs", "releases", tag)
        os.makedirs(ddir, exist_ok=True)
        with open(os.path.join(ddir, "system_integration_results.json"), "w", encoding="utf-8") as fh:
            json.dump({"timestamp_utc": ts_iso, "git_commit": sha, "overall_status": "PASS"}, fh)
        with open(os.path.join(ddir, "verification_summary.md"), "w", encoding="utf-8") as fh:
            fh.write(f"# Release {tag}\n**Baseline Commit**: `{sha}`\n**Generation Timestamp**: `{ts_iso.replace('T', ' ').replace('Z', ' UTC')}`\n")
        if approval_md is not None:
            with open(os.path.join(ddir, "management_release_approval.md"), "w", encoding="utf-8") as fh:
                fh.write(approval_md)
        if approval_json is not None:
            with open(os.path.join(ddir, "management_release_approval.json"), "w", encoding="utf-8") as fh:
                json.dump(approval_json, fh)

    @tst("TST-PRO-200.1")
    def test_fresh_docs_only_delta_stale_age_lagging_sha_shipped_tag_and_cli(self):
        from verify_requirement_governance import check_release_dossier_freshness, verify_release_dossier_freshness
        from _governance.cli import main as gov_cli_main
        utc = datetime.timezone.utc
        now = datetime.datetime(2027, 1, 10, 12, 0, tzinfo=utc)
        with tempfile.TemporaryDirectory() as tmp:
            c1 = self._init_repo(tmp)
            # 1. Shipped V5.0.0 (>20d old) tagged V5.0.0 -> skipped in auto-scan, inspectable explicitly
            self._write_dossier(tmp, "V5.0.0", "2026-12-15T10:00:00Z", c1)
            self._git(tmp, "tag", "-a", "V5.0.0", "-m", "V5.0.0")
            # 2. Fresh unreleased V5.1.0 with independent per-field JSON fallback (MD has timestamp only, JSON supplies SHA)
            self._write_dossier(
                tmp, "V5.1.0", "2027-01-08T12:00:00Z", c1,
                approval_md="# Approval\n- **Recorded (UTC / Local)**: `2027-01-09T12:00:00Z` / `2027-01-09T13:00:00+01:00`\n",
                approval_json={"target_commit_sha": c1},
            )
            self._git(tmp, "add", "docs/releases/V5.1.0")
            self._git(tmp, "commit", "-m", "ATT-11011: commit fresh dossier (docs/releases-only delta)")
            rep_fresh = check_release_dossier_freshness(repo_root=tmp, now=now)
            self.assertFalse(rep_fresh["stale"], rep_fresh)
            self.assertEqual(rep_fresh["skipped_released_tags"], ["V5.0.0"])
            v51_arts = rep_fresh["dossiers"][0]["artifacts"]
            self.assertEqual(v51_arts["verification_summary.md"]["sha_status"], "CURRENT_DOCS_ONLY")
            self.assertEqual(v51_arts["management_release_approval.md"]["status"], "fresh")
            self.assertEqual(v51_arts["management_release_approval.md"]["timestamp_utc"], "2027-01-09T12:00:00Z")

            # Explicit tag inspects shipped V5.0.0 (>7d -> stale)
            rep_v5 = check_release_dossier_freshness(repo_root=tmp, release_tag="V5.0.0__277", now=now)
            self.assertTrue(rep_v5["stale"])
            self.assertEqual(rep_v5["dossiers"][0]["release_tag"], "V5.0.0")

            # 3. Independent fallback reverse (MD has SHA only, JSON supplies recorded_at_utc)
            self._write_dossier(
                tmp, "V5.1.0", "2027-01-08T12:00:00Z", c1,
                approval_md=f"# Approval\n- **Candidate Target Ref**: `develop` -> `{c1}` (`{c1[:8]}`)\n",
                approval_json={"recorded_at_utc": "2027-01-09T10:00:00Z"},
            )
            self.assertFalse(check_release_dossier_freshness(repo_root=tmp, release_tag="V5.1.0", now=now)["stale"])

            # 4. Non-docs/releases commit causes SHA lag -> advisory WARNING (ok=True) vs fail_on_stale ERROR (ok=False)
            with open(os.path.join(tmp, "app.txt"), "w", encoding="utf-8") as fh:
                fh.write("v2\n")
            self._git(tmp, "add", "app.txt")
            self._git(tmp, "commit", "-m", "ATT-11011: app change")
            ok_adv, msgs_adv = verify_release_dossier_freshness(repo_root=tmp, now=now, fail_on_stale=False)
            self.assertTrue(ok_adv)
            self.assertTrue(any(m.startswith("WARNING:") and "lagging" in m for m in msgs_adv), msgs_adv)
            ok_fail, msgs_fail = verify_release_dossier_freshness(repo_root=tmp, now=now, fail_on_stale=True)
            self.assertFalse(ok_fail)
            self.assertTrue(any(m.startswith("ERROR:") and "lagging" in m for m in msgs_fail), msgs_fail)

            # 5. Invalid/non-hex SHA & diverged SHA rejected without git injection
            self._write_dossier(tmp, "V5.1.0", "2027-01-09T12:00:00Z", "--evil-flag")
            rep_bad_sha = check_release_dossier_freshness(repo_root=tmp, release_tag="V5.1.0", now=now)
            self.assertEqual(rep_bad_sha["dossiers"][0]["artifacts"]["system_integration_results.json"]["sha_status"], "MISSING_OR_INVALID_SHA")
            self._write_dossier(tmp, "V5.1.0", "2027-01-09T12:00:00Z", "deadbeef1234")
            rep_div = check_release_dossier_freshness(repo_root=tmp, release_tag="V5.1.0", now=now)
            self.assertEqual(rep_div["dossiers"][0]["artifacts"]["system_integration_results.json"]["sha_status"], "DIVERGED_OR_UNKNOWN")

            # 6. CLI --check-release-freshness exit 0 (advisory) vs --fail-on-stale-dossier exit 1 & invalid --max-dossier-age-days exit 2
            with self.assertRaises(SystemExit) as cm_ok:
                gov_cli_main(["--repo-root", tmp, "--check-release-freshness"])
            self.assertEqual(cm_ok.exception.code, 0)
            with self.assertRaises(SystemExit) as cm_fail:
                gov_cli_main(["--repo-root", tmp, "--check-release-freshness", "--fail-on-stale-dossier"])
            self.assertEqual(cm_fail.exception.code, 1)
            with self.assertRaises(SystemExit) as cm_bad:
                gov_cli_main(["--repo-root", tmp, "--check-release-freshness", "--max-dossier-age-days", "0"])
            self.assertEqual(cm_bad.exception.code, 2)

            # 7. Unresolvable explicit target_ref / --base-ref fails closed even on fresh dossier (Bounce 1 Finding 2)
            c2 = self._git(tmp, "rev-parse", "HEAD")
            self._write_dossier(tmp, "V5.1.0", "2027-01-09T12:00:00Z", c2)
            rep_unref = check_release_dossier_freshness(repo_root=tmp, release_tag="V5.1.0", target_ref="refs/heads/typo", now=now)
            self.assertTrue(rep_unref["stale"])
            self.assertIn("refs/heads/typo", rep_unref["target_ref_error"])
            self.assertEqual(rep_unref["dossiers"][0]["artifacts"]["system_integration_results.json"]["sha_status"], "UNRESOLVED_TARGET_REF")
            ok_unref, msgs_unref = verify_release_dossier_freshness(repo_root=tmp, target_ref="refs/heads/typo", now=now, fail_on_stale=True)
            self.assertFalse(ok_unref)
            self.assertTrue(any(m.startswith("ERROR:") and "refs/heads/typo" in m for m in msgs_unref), msgs_unref)
            with self.assertRaises(SystemExit) as cm_unref:
                gov_cli_main(["--repo-root", tmp, "--check-release-freshness", "--fail-on-stale-dossier", "--base-ref", "refs/heads/typo"])
            self.assertEqual(cm_unref.exception.code, 1)


class TestATT10999WeeklyChoreExemptionAndRetroDiscovery(unittest.TestCase):
    """ATT-10999 / REQ-PRO-201 / TST-PRO-201: Fail-closed chore(weekly) exemption & safe offline rolling-retro discovery."""

    @staticmethod
    def _git_env(ts_str="1796020000 +0100"):
        return {**os.environ, "GIT_AUTHOR_NAME": "Test", "GIT_AUTHOR_EMAIL": "t@ex.com", "GIT_COMMITTER_NAME": "Test", "GIT_COMMITTER_EMAIL": "t@ex.com", "GIT_AUTHOR_DATE": ts_str, "GIT_COMMITTER_DATE": ts_str}

    def _init_repo(self, tmp):
        pre = self._git_env("1796010000 +0100")
        subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, env=pre, check=True, stdout=subprocess.DEVNULL)
        with open(os.path.join(tmp, "README.md"), "w", encoding="utf-8") as fh:
            fh.write("base\n")
        subprocess.run(["git", "add", "."], cwd=tmp, env=pre, check=True, stdout=subprocess.DEVNULL)
        subprocess.run(["git", "commit", "-m", "ATT-9829: baseline"], cwd=tmp, env=pre, check=True, stdout=subprocess.DEVNULL)
        subprocess.run(["git", "checkout", "-b", "sprint/test-weekly"], cwd=tmp, env=pre, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def _commit_files(self, tmp, rel_to_content, msg, allow_empty=False):
        post = self._git_env("1796020000 +0100")
        for rel, body in rel_to_content.items():
            abs_p = os.path.join(tmp, rel)
            os.makedirs(os.path.dirname(abs_p), exist_ok=True)
            with open(abs_p, "w", encoding="utf-8") as fh:
                fh.write(body)
        if rel_to_content:
            subprocess.run(["git", "add", "."], cwd=tmp, env=post, check=True, stdout=subprocess.DEVNULL)
        cmd = ["git", "commit", "--allow-empty", "-m", msg] if allow_empty else ["git", "commit", "-m", msg]
        subprocess.run(cmd, cwd=tmp, env=post, check=True, stdout=subprocess.DEVNULL)

    @tst("TST-PRO-201.1")
    def test_weekly_chore_exemption_and_fail_closed_spoofed_guards(self):
        from unittest.mock import patch
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            self._init_repo(tmp)
            for idx, subj in enumerate((
                "chore(weekly): record 2026-KW52 PO session truthfulness deviation (ATT-10812)",
                "ATT-10812: chore(weekly): update 2026-KW52 po_sessions truthfulness log",
                "chore(weekly): ATT-10812 record 2026-KW52 weekly review digest",
            )):
                self._commit_files(tmp, {"docs/engineering/reviews/po_deviation_2026-KW52.md": f"# Dev #{idx}\n* ATT-9545\n", "docs/engineering/reviews/po_sessions.jsonl": json.dumps({"seq": idx}) + "\n"}, subj)
            ok_valid, msgs_valid = vrg.verify_post_cutoff_ticket_evidence_bundles(repo_root=tmp, base_ref="develop", cutoff_ts=1796018800)
            self.assertTrue(ok_valid, msgs_valid)

            with patch.object(vrg, "_get_commit_changed_files_checked", return_value=None):
                ok_err, msgs_err = vrg.verify_post_cutoff_ticket_evidence_bundles(repo_root=tmp, base_ref="develop", cutoff_ts=1796018800)
            self.assertFalse(ok_err)
            self.assertTrue(any("ATT-10812" in m and "manifest missing" in m for m in msgs_err), msgs_err)

            spoof_cases = [
                ({"app/src/main/Sneaky.kt": "class Sneaky\n"}, "chore(weekly): sneak app code (ATT-10812)", "ATT-10812", False),
                ({"tools/sneaky.py": "x = 1\n"}, "chore(weekly): ATT-9961 sneak tool edit", "ATT-9961", False),
                ({"device_testing/sneaky.py": "x = 1\n"}, "chore(weekly): ATT-9962 sneak device tool", "ATT-9962", False),
                ({"app/build.gradle": "versionCode = 999\n"}, "chore(weekly): ATT-9963 sneak gradle", "ATT-9963", False),
                ({".agents/rules/aspice_governance.md": "hijack\n"}, "chore(weekly): ATT-9964 sneak rule", "ATT-9964", False),
                ({"README.md": "non-allowlisted\n"}, "chore(weekly): ATT-9965 sneak readme", "ATT-9965", False),
                ({}, "chore(weekly): empty commit (ATT-10812)", "ATT-10812", True),
                ({"app/src/main/Keyless.kt": "class Keyless\n"}, "chore(weekly): sneak code without key", "failed non-code chore path guard", False),
            ]
            for files_map, subj, expected_tok, is_empty in spoof_cases:
                with tempfile.TemporaryDirectory() as sub_tmp:
                    self._init_repo(sub_tmp)
                    self._commit_files(sub_tmp, {"docs/engineering/reviews/po_deviation_2026-KW52.md": "# dev\n"}, "chore(weekly): record deviation (ATT-10812)")
                    if expected_tok == "ATT-9961":
                        subprocess.run(["git", "checkout", "-b", "feature/ATT-9961"], cwd=sub_tmp, env=self._git_env(), check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                    self._commit_files(sub_tmp, files_map, subj, allow_empty=is_empty)
                    ok_s, msgs_s = vrg.verify_post_cutoff_ticket_evidence_bundles(repo_root=sub_tmp, base_ref="develop", cutoff_ts=1796018800)
                    self.assertFalse(ok_s, f"Expected fail-closed for {subj}, got {msgs_s}")
                    self.assertTrue(any(expected_tok in m for m in msgs_s), f"{expected_tok} missing in {msgs_s}")

            self._commit_files(tmp, {"docs/engineering/reviews/note.md": "prod\n"}, "ATT-9966: handle chore(weekly) exemption")
            ok_prod, msgs_prod = vrg.verify_post_cutoff_ticket_evidence_bundles(repo_root=tmp, base_ref="develop", cutoff_ts=1796018800)
            self.assertFalse(ok_prod)
            self.assertTrue(any("ATT-9966" in m and "manifest missing" in m for m in msgs_prod), msgs_prod)

    @tst("TST-PRO-201.2")
    def test_offline_rolling_retro_discovery_zero_product_pollution_and_fail_closed(self):
        from unittest.mock import patch
        from tools import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp:
            self._init_repo(tmp)
            self._commit_files(
                tmp,
                {
                    "docs/engineering/reviews/po_deviation_2026-KW52.md": "# Open Deviation (2026-KW52)\n* Zero synthetic approval — `ATT-9545`\n* Rolling Weekly Retro: Wochen Review & Retro - 2026-KW52 (`ATT-10815`)\n",
                    "docs/engineering/reviews/po_deviation_ATT-9882.md": "# Rule 1.3 Deviation: ATT-9882\n* Remediation: ATT-10795\n",
                },
                "chore(weekly): record 2026-KW52 PO session truthfulness deviation (ATT-10812)",
            )
            self._commit_files(tmp, {"docs/engineering/reviews/po_sessions.jsonl": "{}\n"}, "ATT-10813: chore(weekly): sync weekly session log")
            self._commit_files(tmp, {"docs/engineering/reviews/po_digest_2026-KW52.md": "# digest\n"}, "chore(weekly): ATT-10814 generate weekly digest")
            self._commit_files(tmp, {"docs/engineering/reviews/po_sessions.jsonl": "{\"n\":2}\n"}, "chore(weekly): record ATT-10998 note (ATT-10812)")
            self._commit_files(tmp, {"docs/engineering/reviews/po_sessions.jsonl": "{\"n\":3}\n"}, "chore(weekly): ATT-10997 tier classification")
            self._commit_files(tmp, {"app/src/main/Evil.kt": "class Evil\n"}, "chore(weekly): sneak code (ATT-9963)")
            self._commit_files(tmp, {}, "chore(weekly): empty commit (ATT-9964)", allow_empty=True)

            keys = vrg._collect_retro_ceremony_ticket_keys(repo_root=tmp)
            for expected in ("ATT-10812", "ATT-10813", "ATT-10814", "ATT-10815"):
                self.assertIn(expected, keys, keys)
            for excluded in ("ATT-9545", "ATT-9882", "ATT-10795", "ATT-10998", "ATT-10997", "ATT-9963", "ATT-9964"):
                self.assertNotIn(excluded, keys, f"{excluded} polluted ceremony_keys: {keys}")

            with patch.object(vrg, "_get_commit_changed_files_checked", return_value=None):
                keys_err = vrg._collect_retro_ceremony_ticket_keys(repo_root=tmp)
            self.assertIn("ATT-10815", keys_err)
            for blocked in ("ATT-10812", "ATT-10813", "ATT-10814"):
                self.assertNotIn(blocked, keys_err, keys_err)


if __name__ == "__main__":
    unittest.main()
