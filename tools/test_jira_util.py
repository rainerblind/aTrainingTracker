#!/usr/bin/env python3
"""
Regression unit tests for tools/jira_util.py weekly Schicht rollup ISO-week routing (ATT-9899).
"""

import contextlib
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import unittest
from datetime import date, datetime, timedelta, timezone
from unittest.mock import patch

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
TOOLS_DIR = os.path.join(REPO_ROOT, "tools")
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import jira_util
from verify_requirement_governance import tst


class TestWeeklyRetroIsoWeekRouting(unittest.TestCase):
    """ATT-9899: Strict ISO-week routing for weekly Schicht rollups and close-retro."""

    def test_resolve_target_iso_week_from_schicht_dates_and_fallback(self):
        self.assertEqual(jira_util.resolve_target_iso_week("2026-11-29_03_Nacht"), "2026-KW48")
        self.assertEqual(jira_util.resolve_target_iso_week("2026-11-30_01_Früh"), "2026-KW49")
        self.assertEqual(
            jira_util.resolve_target_iso_week("Review & Retro - Schicht 2026-11-27_01_Früh (05:00 - 15:00)"),
            "2026-KW48",
        )
        # ISO year boundary: 2025-12-29 belongs to ISO week 2026-KW01
        self.assertEqual(jira_util.resolve_target_iso_week("2025-12-29_01_Früh"), "2026-KW01")
        # Explicit target_week override
        self.assertEqual(jira_util.resolve_target_iso_week("2026-11-30_01_Früh", target_week="2026-W8"), "2026-KW08")

        class _FixedDate(date):
            @classmethod
            def today(cls):
                return cls(2026, 12, 7)  # 2026-KW50

        with patch("jira_util.date", _FixedDate):
            self.assertEqual(jira_util.resolve_target_iso_week(None), "2026-KW50")
            self.assertEqual(jira_util.resolve_target_iso_week("Unknown"), "2026-KW50")
            self.assertEqual(jira_util.resolve_target_iso_week("2026-46.7"), "2026-KW50")

    @patch("jira_util.create_issue", return_value="ATT-9740")
    @patch("jira_util.paged_jql_search")
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_ensure_weekly_retro_auto_creates_when_only_prior_week_is_open(self, _mock_cfg, mock_search, mock_create):
        # Only KW47 (and an unlabelled weekly ticket) exist -> must NOT reuse KW47 for a KW48 Schicht
        mock_search.return_value = [
            {"key": "ATT-8223", "fields": {"summary": "Wochen Review & Retro - 2026-KW47", "status": {"name": "Zu erledigen"}}},
            {"key": "ATT-8000", "fields": {"summary": "Wochen Review & Retro", "status": {"name": "Zu erledigen"}}},
        ]
        key = jira_util.ensure_weekly_retro_ticket(role="coordinator", sprint_name="2026-11-29_03_Nacht")
        self.assertEqual(key, "ATT-9740")
        mock_create.assert_called_once()
        self.assertEqual(mock_create.call_args.kwargs["summary"], "Wochen Review & Retro - 2026-KW48")
        self.assertEqual(mock_create.call_args.kwargs["parent_key"], "ATT-232")

    @patch("jira_util.create_issue")
    @patch("jira_util.paged_jql_search")
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_ensure_weekly_retro_selects_strict_week_across_multiple_open_weeks(self, _mock_cfg, mock_search, mock_create):
        # Multiple open weekly tickets in newest-first order: KW49, KW47, KW48
        mock_search.return_value = [
            {"key": "ATT-9999", "fields": {"summary": "Wochen Review & Retro - 2026-KW49", "status": {"name": "Zu erledigen"}}},
            {"key": "ATT-8223", "fields": {"summary": "Wochen Review & Retro - 2026-KW47 (15.11. - 22.11.2026)", "status": {"name": "Zu erledigen"}}},
            {"key": "ATT-9740", "fields": {"summary": "Wochen Review & Retro - 2026-KW48", "status": {"name": "Zu erledigen"}}},
        ]
        self.assertEqual(
            jira_util.ensure_weekly_retro_ticket(role="coordinator", sprint_name="2026-11-29_03_Nacht"),
            "ATT-9740",
        )
        self.assertEqual(
            jira_util.ensure_weekly_retro_ticket(role="coordinator", sprint_name="2026-11-30_01_Früh"),
            "ATT-9999",
        )
        self.assertEqual(
            jira_util.ensure_weekly_retro_ticket(role="coordinator", target_week="2026-KW47"),
            "ATT-8223",
        )
        mock_create.assert_not_called()

    @patch("jira_util.add_comment")
    @patch("jira_util.create_issue", return_value="ATT-9740")
    @patch("jira_util.paged_jql_search")
    @patch("jira_util._weekly_rollup_already_posted", return_value=False)
    @patch("jira_util.resolve_sprint_object", return_value={"id": 494, "name": "2026-11-29_03_Nacht"})
    @patch("jira_util.fetch_all_sprint_issues", return_value=[])
    @patch("jira_util.jira_request", return_value={"values": [{"id": 1}]})
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_post_weekly_rollup_and_metrics_route_strictly_by_schicht_iso_week(
        self, _mock_cfg, _mock_req, _mock_issues, _mock_sprint, _mock_seen, mock_search, mock_create, mock_comment
    ):
        # Only KW47 and KW49 are open; closing KW48 Nacht Schicht must auto-create KW48 and post there
        mock_search.return_value = [
            {"key": "ATT-9999", "fields": {"summary": "Wochen Review & Retro - 2026-KW49", "status": {"name": "Zu erledigen"}}},
            {"key": "ATT-8223", "fields": {"summary": "Wochen Review & Retro - 2026-KW47", "status": {"name": "Zu erledigen"}}},
        ]
        with tempfile.TemporaryDirectory() as tmpdir:
            retro_path = os.path.join(tmpdir, "Sprint_Review_and_Retro_ATT-9898.md")
            with open(retro_path, "w", encoding="utf-8") as f:
                f.write(
                    "# Retro\n\n"
                    "## 1. Sprint Delivery Summary\n- Delivered 2/2 tickets cleanly.\n\n"
                    "## 3. Retrospective Insights & Proposals\n- ISO week strictness.\n\n"
                    "## 4. QA Findings & Corrective Actions\n- QA Audit: 2/2 COMPLIANT.\n\n"
                    "## 5. Per-Sprint Risk Review\n- RISK-001..012 stable, 0 High risks.\n"
                )

            key = jira_util.post_weekly_retro_rollup(
                sprint_arg="2026-11-29_03_Nacht", retro_file=retro_path, role="coordinator"
            )
        self.assertEqual(key, "ATT-9740")
        mock_create.assert_called_once()
        self.assertEqual(mock_create.call_args.kwargs["summary"], "Wochen Review & Retro - 2026-KW48")
        mock_comment.assert_called_once()
        self.assertEqual(mock_comment.call_args[0][0], "ATT-9740")
        self.assertIn("[Schicht-Retro-Rollup: 2026-11-29_03_Nacht]", mock_comment.call_args[0][1])

        # Metrics rollup for KW49 routes to ATT-9999 without calling create_issue again
        mock_create.reset_mock()
        mock_comment.reset_mock()
        metrics_kw49 = {
            "sprint_name": "2026-11-30_01_Früh",
            "throughput": {"completed_tickets": 2, "total_tickets": 2, "completion_rate_percent": 100.0, "completed_story_points": 4.0},
            "quality_gates": {"overall_ftpr_percent": 100.0, "total_subtasks_evaluated": 2, "gates": {}},
        }
        m_key = jira_util.post_metrics_rollup_to_weekly_retro(metrics_kw49, retro_key="ATT-9910", role="coordinator")
        self.assertEqual(m_key, "ATT-9999")
        mock_create.assert_not_called()
        mock_comment.assert_called_once()
        self.assertEqual(mock_comment.call_args[0][0], "ATT-9999")

    def test_format_weekly_metrics_rollup_separates_active_e2e_and_gate3_for_aaa_v2(self):
        """ATT-10128 Bounce 1: format_weekly_metrics_rollup honors overall_ftpr_scope == 'active_gates_e2e' while preserving legacy 5-gate formatting."""
        aaa_v2_metrics = {
            "sprint_name": "2026-12-06_01_Früh",
            "throughput": {"completed_tickets": 10, "total_tickets": 14, "completion_rate_percent": 71.4, "completed_story_points": 27.0},
            "quality_gates": {
                "overall_ftpr_percent": 68.8,
                "overall_ftpr_scope": "active_gates_e2e",
                "total_e2e_evaluated": 16,
                "gate_3_ftpr_percent": 0.0,
                "total_subtasks_evaluated": 2,
                "gates": {
                    "gate_3": {"ftpr_percent": 0.0, "total_subtasks": 2},
                    "gate_6": {"ftpr_percent": 60.0, "total_subtasks": 10},
                },
            },
        }
        rollup_v2 = jira_util.format_weekly_metrics_rollup(aaa_v2_metrics, retro_key="ATT-10161")
        self.assertIn("*Active-Gates E2E FTPR*: *68.8%* (16 active gate checks)", rollup_v2)
        self.assertIn("*Gate 3 FTPR (Tier-A Impl-Plan)*: *0.0%* (2 sub-tasks)", rollup_v2)
        self.assertIn("*Stage 6 FTPR*: *60.0%*", rollup_v2)
        self.assertNotIn("Gate 1–5 FTPR", rollup_v2)

        legacy_metrics = {
            "sprint_name": "2026-11-20_01_Früh",
            "throughput": {"completed_tickets": 8, "total_tickets": 8, "completion_rate_percent": 100.0, "completed_story_points": 20.0},
            "quality_gates": {
                "overall_ftpr_percent": 90.0,
                "overall_ftpr_scope": "gates_1_to_5",
                "total_subtasks_evaluated": 20,
                "end_to_end_ftpr_percent": 88.0,
                "gates": {"gate_6": {"ftpr_percent": 80.0}},
            },
        }
        rollup_legacy = jira_util.format_weekly_metrics_rollup(legacy_metrics)
        self.assertIn("*Gate 1–5 FTPR*: *90.0%* (20 sub-tasks)", rollup_legacy)
        self.assertIn("*End-to-End (1–6)*: *88.0%*", rollup_legacy)
        self.assertIn("*Stage 6 FTPR*: *80.0%*", rollup_legacy)

    def _build_retro_issue(self, key="ATT-9898", sprint_name="2026-11-29_03_Nacht"):
        return {
            "key": key,
            "fields": {
                "summary": f"Review & Retro - Schicht {sprint_name}",
                "issuetype": {"name": "Feature", "subtask": False},
                "status": {"name": "Zu erledigen"},
                "labels": ["process", "retro"],
                "customfield_10020": [{"id": 494, "name": sprint_name, "state": "active"}],
                "comment": {
                    "comments": [
                        {"body": f"h2. Quantitative Sprint Process Metrics (PA 4.1 & PA 4.2) — Sprint {sprint_name}"}
                    ]
                },
            },
        }

    def _write_retro_md(self, tmpdir, key="ATT-9898"):
        retro_dir = os.path.join(tmpdir, "docs", "engineering", "retros")
        os.makedirs(retro_dir, exist_ok=True)
        path = os.path.join(retro_dir, f"Sprint_Review_and_Retro_{key}.md")
        with open(path, "w", encoding="utf-8") as f:
            f.write(f"# Retro {key}\n\n## 3. Retrospective Insights\n- Done.\n")
        return path

    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://atrainingtracker.atlassian.net"})
    @patch("jira_util.jira_request")
    def test_close_retro_verifies_strict_target_iso_week_and_rejects_wrong_week(self, mock_request, _mock_cfg):
        retro_issue = self._build_retro_issue("ATT-9898", "2026-11-29_03_Nacht")

        # 1. Fail closed when ONLY KW47 is open, even if the KW48 rollup was misrouted onto KW47
        def wrong_week_only(url, method="GET", payload=None, role="coordinator"):
            if "/rest/api/2/issue/ATT-9898" in url and "/transitions" not in url and "/comment" not in url:
                return retro_issue
            if "/rest/api/3/search/jql" in url or "/rest/api/2/search" in url:
                return {
                    "issues": [
                        {"key": "ATT-8223", "fields": {"summary": "Wochen Review & Retro - 2026-KW47", "status": {"name": "Zu erledigen"}, "labels": ["weekly-retro"]}},
                    ],
                    "isLast": True,
                }
            if "/rest/api/3/issue/ATT-8223/comment" in url:
                return {"comments": [{"body": "h3. [Schicht-Retro-Rollup: 2026-11-29_03_Nacht] (ATT-9898)"}]}
            return {}

        mock_request.side_effect = wrong_week_only
        with tempfile.TemporaryDirectory() as tmpdir:
            self._write_retro_md(tmpdir, "ATT-9898")
            with self.assertRaises(SystemExit) as ctx:
                jira_util.close_retro_ticket("ATT-9898", role="coordinator", repo_root=tmpdir)
            self.assertNotEqual(ctx.exception.code, 0)

        # 2. Fail closed when both KW47 (with misrouted rollup) and KW48 (empty) are open
        def misrouted_while_target_empty(url, method="GET", payload=None, role="coordinator"):
            if "/rest/api/2/issue/ATT-9898" in url and "/transitions" not in url and "/comment" not in url:
                return retro_issue
            if "/rest/api/3/search/jql" in url or "/rest/api/2/search" in url:
                return {
                    "issues": [
                        {"key": "ATT-8223", "fields": {"summary": "Wochen Review & Retro - 2026-KW47", "status": {"name": "Zu erledigen"}, "labels": ["weekly-retro"]}},
                        {"key": "ATT-9740", "fields": {"summary": "Wochen Review & Retro - 2026-KW48", "status": {"name": "Zu erledigen"}, "labels": ["weekly-retro"]}},
                    ],
                    "isLast": True,
                }
            if "/rest/api/3/issue/ATT-8223/comment" in url:
                return {"comments": [{"body": "h3. [Schicht-Retro-Rollup: 2026-11-29_03_Nacht] (ATT-9898)"}]}
            if "/rest/api/3/issue/ATT-9740/comment" in url:
                return {"comments": []}
            return {}

        mock_request.side_effect = misrouted_while_target_empty
        with tempfile.TemporaryDirectory() as tmpdir:
            self._write_retro_md(tmpdir, "ATT-9898")
            with self.assertRaises(SystemExit) as ctx:
                jira_util.close_retro_ticket("ATT-9898", role="coordinator", repo_root=tmpdir)
            self.assertNotEqual(ctx.exception.code, 0)

        # 3. Succeeds when KW47, KW49, and KW48 are all open and KW48 holds the matching rollup
        transition_posts = []

        def multi_open_weeks_valid(url, method="GET", payload=None, role="coordinator"):
            if "/rest/api/2/issue/ATT-9898" in url and "/transitions" not in url and "/comment" not in url:
                return retro_issue
            if "/rest/api/3/search/jql" in url or "/rest/api/2/search" in url:
                return {
                    "issues": [
                        {"key": "ATT-9999", "fields": {"summary": "Wochen Review & Retro - 2026-KW49", "status": {"name": "Zu erledigen"}, "labels": ["weekly-retro"]}},
                        {"key": "ATT-8223", "fields": {"summary": "Wochen Review & Retro - 2026-KW47", "status": {"name": "Zu erledigen"}, "labels": ["weekly-retro"]}},
                        {"key": "ATT-9740", "fields": {"summary": "Wochen Review & Retro - 2026-KW48", "status": {"name": "Zu erledigen"}, "labels": ["weekly-retro"]}},
                    ],
                    "isLast": True,
                }
            if "/rest/api/3/issue/ATT-9740/comment" in url:
                return {
                    "comments": [
                        {
                            "author": {"accountId": jira_util.ROLE_ACCOUNT_IDS["coordinator"], "displayName": "AI Coordinator"},
                            "body": (
                                "h3. [Schicht-Retro-Rollup: 2026-11-29_03_Nacht] (ATT-9898)\n"
                                "h4. Delivery Summary\n* Delivered 2/2 tickets cleanly.\n"
                                "h4. Proposals & Retrospective Insights\n* Enforced strict ISO week routing.\n"
                                "h4. QA Findings & Corrective Actions\n* QA Audit 2/2 COMPLIANT with zero CAs.\n"
                                "h4. Risk Review\n* RISK-001..012 reviewed and stable with zero high-exposure items."
                            ),
                        }
                    ]
                }
            if "/rest/api/3/issue/ATT-9898/transitions" in url:
                if method == "GET":
                    return {"transitions": [{"id": "41", "name": "Erledigt", "to": {"name": "Erledigt"}}]}
                if method == "POST":
                    transition_posts.append(payload)
                    return {}
            return {}

        mock_request.side_effect = multi_open_weeks_valid
        with tempfile.TemporaryDirectory() as tmpdir:
            self._write_retro_md(tmpdir, "ATT-9898")
            res = jira_util.close_retro_ticket("ATT-9898", role="coordinator", repo_root=tmpdir)
        self.assertTrue(res)
        self.assertEqual(transition_posts, [{"transition": {"id": "41"}}])


class TestExportTestEvidenceMultiBatch(unittest.TestCase):
    """ATT-9900 AC2: Tier-2 export-test-evidence workflow preserves & merges multi-batch JUnit XMLs."""

    def test_export_test_evidence_archive_batch_and_snapshot_merge_cli(self):
        import shutil
        with tempfile.TemporaryDirectory() as tmp_root:
            results_dir = os.path.join(tmp_root, "test-results")
            out_dir = os.path.join(tmp_root, "out")
            snap_dir = os.path.join(tmp_root, "snap")
            os.makedirs(results_dir, exist_ok=True)

            # Batch 1: 3 tests
            with open(os.path.join(results_dir, "TEST-Batch1Suite.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="Batch1Suite" tests="3" failures="0" errors="0" skipped="0" time="0.3">'
                        '<testcase name="a" classname="Batch1Suite" time="0.1"/>'
                        '<testcase name="b" classname="Batch1Suite" time="0.1"/>'
                        '<testcase name="c" classname="Batch1Suite" time="0.1"/></testsuite>')

            # Step 1: --archive-batch preserves Batch 1 in isolated repo_root
            arch_dir, _, arch_info = jira_util.export_test_evidence(
                sprint_arg="2026-11-30_01_Früh",
                test_results_dir=results_dir,
                commit_sha="deadbeef01",
                archive_batch=True,
                repo_root=tmp_root,
                force=True,
            )
            self.assertEqual(arch_info["archived"], 1)
            self.assertTrue(os.path.isdir(arch_dir))

            # Step 2: --snapshot-to also snapshots via jira_util wrapper
            snap_out, _, snap_info = jira_util.export_test_evidence(
                test_results_dir=results_dir,
                snapshot_to=snap_dir,
                repo_root=tmp_root,
            )
            self.assertEqual(snap_out, snap_dir)
            self.assertEqual(snap_info["snapshotted"], 1)

            # Simulate Gradle wiping test-results before Batch 2
            shutil.rmtree(results_dir)
            os.makedirs(results_dir, exist_ok=True)
            with open(os.path.join(results_dir, "TEST-Batch2Suite.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="Batch2Suite" tests="2" failures="0" errors="0" skipped="0" time="0.2">'
                        '<testcase name="d" classname="Batch2Suite" time="0.1"/>'
                        '<testcase name="e" classname="Batch2Suite" time="0.1"/></testsuite>')

            # Step 3: Final export merges preserved Batch 1 + Batch 2 -> 5 tests total
            md_path, json_path, payload = jira_util.export_test_evidence(
                sprint_arg="2026-11-30_01_Früh",
                out_dir=out_dir,
                test_results_dir=results_dir,
                commit_sha="deadbeef01",
                skip_kover=True,
                min_tests=5,
                repo_root=tmp_root,
                force=True,
            )
            self.assertTrue(os.path.isfile(md_path))
            self.assertTrue(os.path.isfile(json_path))
            self.assertEqual(payload["unit_tests"]["total"], 5)

    def test_export_test_evidence_cli_parses_snapshot_and_rejects_unknown_flags(self):
        import subprocess
        jira_script = os.path.join(TOOLS_DIR, "jira_util.py")
        with tempfile.TemporaryDirectory() as tmp_root:
            results_dir = os.path.join(tmp_root, "results")
            snap_dir = os.path.join(tmp_root, "snap")
            os.makedirs(results_dir, exist_ok=True)
            with open(os.path.join(results_dir, "TEST-One.xml"), "w", encoding="utf-8") as f:
                f.write('<testsuite name="One" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                        '<testcase name="x" classname="One" time="0.1"/></testsuite>')

            res_snap = subprocess.run(
                [sys.executable, jira_script, "export-test-evidence",
                 "--test-results-dir", results_dir, "--snapshot-to", snap_dir],
                capture_output=True, text=True, check=False,
            )
            self.assertEqual(res_snap.returncode, 0, res_snap.stderr)
            self.assertTrue(os.path.isfile(os.path.join(snap_dir, "TEST-One.xml")))

            res_bad = subprocess.run(
                [sys.executable, jira_script, "export-test-evidence", "--unknown-flag", "foo"],
                capture_output=True, text=True, check=False,
            )
            self.assertEqual(res_bad.returncode, 1)
            self.assertIn("Unknown export-test-evidence flag", res_bad.stderr)

    def test_post_weekly_rollup_syncs_method_scorecard_and_retro_allowlist(self):
        """ATT-9897 AC-3: post_weekly_retro_rollup(..., sync_scorecard=True) records method_scorecard.jsonl and posts idempotently, and retro allowlist permits method_scorecard.jsonl."""
        import json
        from unittest.mock import patch
        import method_scorecard
        import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp_root:
            retro_path = os.path.join(tmp_root, "Sprint_Review_and_Retro_ATT-9919.md")
            with open(retro_path, "w", encoding="utf-8") as f:
                f.write(
                    "# Retro\n\n"
                    "## 1. Sprint Delivery Summary\n- Delivered 3/3 tickets cleanly.\n\n"
                    "## 3. Retrospective Insights & Proposals\n- Automated scorecard.\n\n"
                    "## 4. QA Findings & Corrective Actions\n- QA Audit: 2/2 COMPLIANT.\n\n"
                    "## 5. Per-Sprint Risk Review\n- RISK-001..012 stable, 0 High risks.\n"
                )
            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\tapp/src/main/A.kt\n")

            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.jira_request", return_value={"values": [{"id": 1}]}), \
                 patch("jira_util.resolve_sprint_object", return_value={"id": 493, "name": "2026-11-29_02_Spät"}), \
                 patch("jira_util.ensure_weekly_retro_ticket", return_value="ATT-9740"), \
                 patch("jira_util._weekly_rollup_already_posted", return_value=False), \
                 patch("jira_util.find_weekly_rollup_comment", return_value=None), \
                 patch("jira_util.add_comment") as mock_comment, \
                 patch("jira_util.paged_jql_search", return_value=[]), \
                 patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                wkey = jira_util.post_weekly_retro_rollup(
                    sprint_arg="2026-11-29_02_Spät",
                    retro_file=retro_path,
                    role="coordinator",
                    sync_scorecard=True,
                    repo_root=tmp_root,
                )

            self.assertEqual(wkey, "ATT-9740")
            self.assertEqual(mock_comment.call_count, 2)
            self.assertIn("[method-scorecard:2026-KW48:aaa-v2]", mock_comment.call_args_list[1][0][1])

            scorecard_jsonl = os.path.join(tmp_root, "docs", "engineering", "metrics", "method_scorecard.jsonl")
            self.assertTrue(os.path.isfile(scorecard_jsonl))
            with open(scorecard_jsonl, "r", encoding="utf-8") as f:
                rows = [json.loads(ln) for ln in f if ln.strip()]
            self.assertEqual(len(rows), 1)
            self.assertEqual(rows[0]["iso_week"], "2026-KW48")

        ok, msgs = vrg.verify_retro_write_allowlist(
            changed_files=["docs/engineering/metrics/method_scorecard.jsonl"],
            commit_message="chore(ceremony2): sprint 2026-11-29_02_Spät closure (ATT-9919)",
        )
        self.assertTrue(ok, msgs)

    def test_ensure_prior_week_method_scorecard_backfills_only_completed_prior_week(self):
        """ATT-9897 Bounce 1/5: Ceremony 1 backfills missing prior completed week only, never active week, and is noop when present."""
        import datetime as dt
        import json
        from unittest.mock import patch

        monday_kw49 = dt.date(2026, 11, 30)
        with tempfile.TemporaryDirectory() as tmp_root:
            metrics_dir = os.path.join(tmp_root, "docs", "engineering", "metrics")
            os.makedirs(metrics_dir, exist_ok=True)
            jsonl_path = os.path.join(metrics_dir, "method_scorecard.jsonl")

            # 1. Missing 2026-KW48 -> syncs strictly target_week='2026-KW48' (never active 2026-KW49)
            with patch("jira_util.sync_weekly_method_scorecard") as mock_sync:
                did_sync = jira_util.ensure_prior_week_method_scorecard_recorded(
                    repo_root=tmp_root,
                    role="coordinator",
                    today=monday_kw49,
                )
            self.assertTrue(did_sync)
            mock_sync.assert_called_once_with(
                target_week="2026-KW48",
                repo_root=tmp_root,
                role="coordinator",
                post_to_weekly_retro=True,
            )

            # 2. 2026-KW48 already persisted -> returns False with zero sync calls (no Ceremony 1 dirty write)
            with open(jsonl_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW48", "process_version": "aaa-v2"}) + "\n")
            with patch("jira_util.sync_weekly_method_scorecard") as mock_sync_noop:
                did_sync_again = jira_util.ensure_prior_week_method_scorecard_recorded(
                    repo_root=tmp_root,
                    role="coordinator",
                    today=monday_kw49,
                )
            self.assertFalse(did_sync_again)
            mock_sync_noop.assert_not_called()

    def test_find_weekly_rollup_comment_and_update_comment_in_place(self):
        """ATT-9897 Bounce 1/5: find_weekly_rollup_comment paginates and update_comment issues PUT on existing comment ID."""
        from unittest.mock import patch

        with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch(
                 "jira_util.jira_request",
                 side_effect=[
                     {"comments": [{"id": "10", "body": "Other comment"}], "total": 2},
                     {"comments": [{"id": "42", "body": "[Automated comment by AI Coordinator]\n\n[method-scorecard:2026-KW49:aaa-v2] old"}], "total": 2},
                     {},
                 ],
             ) as mock_req:
            found = jira_util.find_weekly_rollup_comment("ATT-9999", "[method-scorecard:2026-KW49:aaa-v2]", role="coordinator")
            self.assertIsNotNone(found)
            self.assertEqual(found["id"], "42")

            jira_util.update_comment("ATT-9999", "42", "Updated scorecard body", role="coordinator")
            put_call = mock_req.call_args_list[2]
            self.assertEqual(put_call.kwargs["method"], "PUT")
            self.assertTrue(put_call.args[0].endswith("/rest/api/2/issue/ATT-9999/comment/42"))
            self.assertIn("Updated scorecard body", put_call.kwargs["payload"]["body"])


class TestQaAuditLivingDocParity(unittest.TestCase):
    """ATT-9888: qa-audit Living Documentation Parity ignores placeholder REQ tokens."""

    def test_extract_concrete_req_ids_ignores_placeholders_and_wildcards(self):
        sample = (
            "Introduces (`REQ-FIL-xxx`), `REQ-FIL-XXX`, `REQ-XXX`, `REQ-FIL-*`, "
            "*REQ-FIL-*, `REQ-FIL-059.*`, `REQ-TRK-00x`, `REQ-TRK-00X`, "
            "`DOC-REQ-TRK-P3`, and `SYSREQ-TRK-003`, while preserving formatted "
            "concrete IDs `REQ-FIL-028`, **REQ-FIL-059.1**, *REQ-FIL-999*, "
            "**REQ-PRO-118**, **REQ-UI-106 / REQ-PRO-001**, **Amended by REQ-FIL-998**, "
            "*Amended by REQ-FIL-997*, and `REQ-SHARD-001`."
        )
        self.assertEqual(
            jira_util.extract_concrete_req_ids(sample),
            {
                "REQ-FIL-028",
                "REQ-FIL-059",
                "REQ-FIL-997",
                "REQ-FIL-998",
                "REQ-FIL-999",
                "REQ-PRO-001",
                "REQ-PRO-118",
                "REQ-SHARD-001",
                "REQ-UI-106",
            },
        )

    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://atrainingtracker.atlassian.net"})
    @patch("jira_util.jira_request")
    def test_qa_audit_ignores_req_placeholder_in_description_and_catches_missing_reqs(self, mock_request, _mock_cfg):
        import subprocess

        agent2_id = jira_util.ROLE_ACCOUNT_IDS["agent2"]
        human_id = jira_util.ROLE_ACCOUNT_IDS["human"]

        def make_subtasks():
            return [
                {
                    "key": "ATT-9885",
                    "fields": {"summary": "[Impl-Plan] Gate 3", "status": {"name": "Erledigt"}},
                    "comments": [{"author": {"accountId": agent2_id}, "body": "GATE_VERDICT: PASS"}],
                }
            ]

        def make_comments(ticket_key):
            return {
                "comments": [
                    {"author": {"accountId": agent2_id}, "body": f"[auto-gate:{ticket_key}:tier-a:PASS]"},
                    {"author": {"accountId": agent2_id}, "body": "[FINAL REVIEW (AGENT) — PASS]"},
                ]
            }

        issues_payload = {
            "issues": [
                {
                    "key": "ATT-9834",
                    "fields": {
                        "summary": "Detect motorized vehicle driving",
                        "description": "Introduces pure-JVM odometry (`REQ-FIL-xxx`).",
                        "status": {"name": "Final Review (Human)"},
                        "issuetype": {"subtask": False},
                        "labels": ["tier-a"],
                        "subtasks": make_subtasks(),
                        "comment": make_comments("ATT-9834"),
                    },
                },
                {
                    "key": "ATT-9835",
                    "fields": {
                        "summary": "Tier-A ticket with only placeholder and no living doc",
                        "description": "Plans (`REQ-FIL-xxx`) without concrete living doc.",
                        "status": {"name": "Final Review (Human)"},
                        "issuetype": {"subtask": False},
                        "labels": ["tier-a"],
                        "subtasks": make_subtasks(),
                        "comment": make_comments("ATT-9835"),
                    },
                },
                {
                    "key": "ATT-9836",
                    "fields": {
                        "summary": "Ticket citing unmapped concrete REQ",
                        "description": "Implements *REQ-FIL-999* and **REQ-FIL-998**.",
                        "status": {"name": "Final Review (Human)"},
                        "issuetype": {"subtask": False},
                        "labels": ["tier-a"],
                        "subtasks": make_subtasks(),
                        "comment": make_comments("ATT-9836"),
                    },
                },
                {
                    "key": "ATT-9837",
                    "fields": {
                        "summary": "Tier-C ticket citing unmapped bold multi-word REQ",
                        "description": "**Amended by REQ-FIL-999** without shard update.",
                        "status": {"name": "Final Review (Human)"},
                        "issuetype": {"subtask": False},
                        "labels": ["tier-c"],
                        "subtasks": [],
                        "comment": {
                            "comments": [
                                {"author": {"accountId": agent2_id}, "body": "[auto-gate:ATT-9837:tier-c:PASS]"},
                                {"author": {"accountId": agent2_id}, "body": "[FINAL REVIEW (AGENT) — PASS]"},
                            ]
                        },
                    },
                },
            ]
        }

        def mock_jira(url, method="GET", payload=None, role="qa"):
            if "/rest/agile/1.0/board" in url and "/sprint" not in url and "/backlog" not in url:
                return {"values": [{"id": 1, "name": "ATT Board"}]}
            if "/rest/agile/1.0/board/1/sprint?state=active" in url:
                return {"values": [{"id": 491, "name": "2026-11-28_03_Nacht", "state": "active"}]}
            if "/rest/agile/1.0/sprint/491/issue" in url:
                return issues_payload
            if "/changelog" in url:
                return {"values": [{"author": {"accountId": human_id}, "items": [{"field": "status", "toString": "Approved"}]}]}
            if "/rest/api/3/search/jql" in url or "/rest/api/2/search" in url:
                return {"issues": [], "isLast": True}
            if "/backlog" in url:
                return {"issues": []}
            if method == "POST" and "/rest/api/2/issue" in url:
                return {"key": "ATT-9999"}
            return {}

        mock_request.side_effect = mock_jira

        with tempfile.TemporaryDirectory() as tmpdir:
            subprocess.run(["git", "init"], cwd=tmpdir, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "config", "user.name", "Tester"], cwd=tmpdir, check=True)
            subprocess.run(["git", "config", "user.email", "test@example.com"], cwd=tmpdir, check=True)
            for msg in [
                "ATT-9834: Detect motorized vehicle driving",
                "ATT-9834: Resolve Tier-2 PMD CompareObjectsWithEquals",
                "ATT-9835: Unbacked tier-a commit",
                "ATT-9836: Missing REQ commit",
                "ATT-9837: Tier-C unmapped bold REQ commit",
            ]:
                subprocess.run(["git", "commit", "--allow-empty", "-m", msg], cwd=tmpdir, check=True, stdout=subprocess.DEVNULL)

            for k, req_line in [
                ("ATT-9834", "Implements **REQ-FIL-059.1** (`REQ-FIL-059.*`, `REQ-FIL-*`, `*REQ-FIL-*`).\n"),
                ("ATT-9835", "Placeholder only `REQ-FIL-xxx`.\n"),
                ("ATT-9836", "Cites **REQ-FIL-999** and *REQ-FIL-998*.\n"),
            ]:
                for subfolder, suffix in [
                    ("analysis", "_analysis.md"),
                    ("test_specs", "_test_spec.md"),
                    ("plans", "_plan.md"),
                    ("walkthroughs", "_walkthrough.md"),
                ]:
                    d = os.path.join(tmpdir, "docs", "engineering", subfolder)
                    os.makedirs(d, exist_ok=True)
                    with open(os.path.join(d, f"{k}{suffix}"), "w", encoding="utf-8") as f:
                        f.write(req_line)

            req_dir = os.path.join(tmpdir, "docs", "requirements")
            os.makedirs(req_dir, exist_ok=True)
            with open(os.path.join(req_dir, "req_tracking_cockpit_part3.md"), "w", encoding="utf-8") as f:
                f.write("### REQ-FIL-059: Vehicle Driving Detection (`ATT-9834`) [Verified]\n")

            out_file = os.path.join(tmpdir, "qa_audit.md")
            _, results = jira_util.qa_audit(
                sample_size=4,
                out_path=out_file,
                role="qa",
                repo_root=tmpdir,
                allow_detached=True,
            )
            by_key = {r["key"]: r for r in results}

            self.assertTrue(by_key["ATT-9834"]["living_doc_pass"], by_key["ATT-9834"])
            self.assertTrue(by_key["ATT-9834"]["compliant"], by_key["ATT-9834"])
            self.assertFalse(by_key["ATT-9835"]["living_doc_pass"], by_key["ATT-9835"])
            self.assertFalse(by_key["ATT-9836"]["living_doc_pass"], by_key["ATT-9836"])
            self.assertFalse(by_key["ATT-9837"]["living_doc_pass"], by_key["ATT-9837"])
            self.assertEqual(by_key["ATT-9837"]["failed_categories"], ["Living Documentation Parity"])


class TestSetTierAuditLogAndBundleCompat(unittest.TestCase):
    """ATT-9896 AC 3: Append-only set-tier change audit log & QA bundle verification."""

    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_set_risk_tier_appends_audit_log_and_rejects_silent_downgrade_without_logging(
        self, _mock_cfg, mock_req, _mock_comment
    ):
        import json
        import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmp_root:
            # 1. Initial assignment (None -> tier-b)
            mock_req.side_effect = [
                {"fields": {"labels": [], "summary": "New ticket"}},
                {},
            ]
            jira_util.set_risk_tier("ATT-9896", "tier-b", role="coordinator", repo_root=tmp_root)

            # 2. Upward escalation (tier-b -> tier-a)
            mock_req.side_effect = [
                {"fields": {"labels": ["tier-b"], "summary": "Touches concurrency"}},
                {},
            ]
            jira_util.set_risk_tier(
                "ATT-9896", "tier-a", reason="Touches concurrency", role="coordinator", repo_root=tmp_root
            )

            # 3. Blocked silent downgrade (tier-a -> tier-b without po_override) must NOT write audit line
            mock_req.side_effect = [{"fields": {"labels": ["tier-a"], "summary": "Touches concurrency"}}]
            with self.assertRaises(SystemExit):
                jira_util.set_risk_tier("ATT-9896", "tier-b", po_override=False, role="coordinator", repo_root=tmp_root)

            # 4. PO-override downgrade (tier-a -> tier-c)
            mock_req.side_effect = [
                {"fields": {"labels": ["tier-a"], "summary": "PO confirmed UI-only"}},
                {},
            ]
            jira_util.set_risk_tier(
                "ATT-9896", "tier-c", po_override=True, reason="PO approved", role="coordinator", repo_root=tmp_root
            )

            # 5. Idempotent no-op (tier-c -> tier-c) and second ticket assignment
            mock_req.side_effect = [
                {"fields": {"labels": ["tier-c"], "summary": "PO confirmed UI-only"}},
                {},
                {"fields": {"labels": [], "summary": "Other ticket"}},
                {},
            ]
            jira_util.set_risk_tier("ATT-9896", "tier-c", role="coordinator", repo_root=tmp_root)
            jira_util.set_risk_tier("ATT-9901", "tier-b", role="coordinator", repo_root=tmp_root)

            all_recs = jira_util.read_tier_change_audit_log(repo_root=tmp_root)
            self.assertEqual(len(all_recs), 4)
            att_recs = jira_util.read_tier_change_audit_log(issue_key="ATT-9896", repo_root=tmp_root)
            self.assertEqual([r["action"] for r in att_recs], ["assign", "escalate", "downgrade_po_override"])
            self.assertEqual(att_recs[0]["previous_tier"], None)
            self.assertEqual(att_recs[0]["new_tier"], "tier-b")
            self.assertEqual(att_recs[1]["previous_tier"], "tier-b")
            self.assertEqual(att_recs[1]["new_tier"], "tier-a")
            self.assertEqual(att_recs[1]["reason"], "Touches concurrency")
            self.assertTrue(att_recs[2]["po_override"])
            self.assertEqual(att_recs[2]["new_tier"], "tier-c")

            log_path = os.path.join(tmp_root, "docs", "engineering", "metrics", "tier_changes.jsonl")
            self.assertTrue(os.path.isfile(log_path))
            with open(log_path, "r", encoding="utf-8") as fh:
                lines = [json.loads(ln) for ln in fh if ln.strip()]
            self.assertEqual(len(lines), 4)

        ok, msgs = vrg.verify_retro_write_allowlist(
            changed_files=["docs/engineering/metrics/tier_changes.jsonl"],
            commit_message="chore(ceremony2): sprint 2026-11-30_01_Früh closure (ATT-9999)",
        )
        self.assertTrue(ok, msgs)

    def test_has_verified_ticket_evidence_bundle_validates_compact_and_rejects_mismatch(self):
        import json
        import auto_gate

        with tempfile.TemporaryDirectory() as tmp_root:
            xml_src = os.path.join(tmp_root, "TEST-com.example.UnitTest.xml")
            with open(xml_src, "w", encoding="utf-8") as xf:
                xf.write(
                    '<testsuite name="com.example.UnitTest" tests="2" failures="0" errors="0">'
                    '<testcase classname="com.example.UnitTest" name="t1"/>'
                    '<testcase classname="com.example.UnitTest" name="t2"/></testsuite>'
                )
            gate_res = {
                "ticket_key": "ATT-9896",
                "risk_tier": "tier-b",
                "commit_sha": "abcdef123456",
                "run_started_utc": "2026-11-30T07:15:00+00:00",
                "ui_touching": False,
                "verdict": "PASS",
                "android_xml_files": [xml_src],
                "android_test_summary": {"passed": True, "ran": 2},
                "python_test_summary": {"passed": True, "ran": 0},
                "checks": [],
            }
            ok, bundle_rel, _ = auto_gate.build_evidence_bundle(gate_res, repo_root=tmp_root)
            self.assertTrue(ok)
            self.assertTrue(jira_util._has_verified_ticket_evidence_bundle("ATT-9896", tmp_root))

            # Tamper junit_summary.json -> rejected
            js_path = os.path.join(tmp_root, bundle_rel, "junit_summary.json")
            with open(js_path, "r", encoding="utf-8") as jf:
                js = json.load(jf)
            js["totals"]["tests"] = 99
            with open(js_path, "w", encoding="utf-8") as jf:
                json.dump(js, jf)
            self.assertFalse(jira_util._has_verified_ticket_evidence_bundle("ATT-9896", tmp_root))

    def test_sync_weekly_method_scorecard_triggers_v5_burnup_and_replace_attachment(self):
        """ATT-9524: sync_weekly_method_scorecard hooks weekly V5.0.0 burn-up + PNG upload and replace_attachment cleans duplicates."""
        from unittest.mock import patch
        import method_scorecard

        with tempfile.TemporaryDirectory() as tmp_root:
            fake_card = {"iso_week": "2026-KW49", "process_version": "aaa-v2"}
            with patch("jira_util._check_git_repo_head_state", return_value={"is_git_repo": False}), \
                 patch.object(method_scorecard, "compute_scorecard", return_value=fake_card), \
                 patch.object(method_scorecard, "persist_scorecard_jsonl"), \
                 patch.object(method_scorecard, "post_scorecard_to_weekly_retro") as mock_post_sc, \
                 patch.object(method_scorecard, "sync_v5_release_burnup_to_weekly_retro") as mock_burnup:
                jira_util.sync_weekly_method_scorecard(
                    target_week="2026-KW49",
                    repo_root=tmp_root,
                    role="coordinator",
                    post_to_weekly_retro=True,
                )
            mock_post_sc.assert_called_once_with(fake_card, role="coordinator")
            mock_burnup.assert_called_once_with(
                iso_week="2026-KW49",
                repo_root=tmp_root,
                role="coordinator",
                upload_png=True,
            )

            # Verify replace_attachment deletes matching prior attachment before upload_attachment
            dummy_png = os.path.join(tmp_root, "v5_0_0_roadmap_burnup.png")
            with open(dummy_png, "wb") as f:
                f.write(b"\x89PNG\r\n\x1a\n")
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.jira_request", side_effect=[
                     {"fields": {"attachment": [
                         {"id": "101", "filename": "v5_0_0_roadmap_burnup.png"},
                         {"id": "102", "filename": "other.png"},
                     ]}},
                     {},
                 ]) as mock_req, \
                 patch("jira_util.upload_attachment") as mock_upload:
                jira_util.replace_attachment("ATT-9947", dummy_png, role="coordinator")
            self.assertEqual(mock_req.call_count, 2)
            self.assertEqual(mock_req.call_args_list[1].kwargs["method"], "DELETE")
            self.assertTrue(mock_req.call_args_list[1].args[0].endswith("/rest/api/2/attachment/101"))
            mock_upload.assert_called_once_with("ATT-9947", dummy_png, role="coordinator", exit_on_error=False)

    def test_bounce1_find_own_comment_and_nonfatal_upload_attachment(self):
        """ATT-9524 Stage 6 Bounce 1: find_weekly_rollup_comment prefers own latest comment; upload_attachment(exit_on_error=False) raises Exception & uses SSL context."""
        from unittest.mock import patch
        import method_scorecard

        coord_id = jira_util.ROLE_ACCOUNT_IDS["coordinator"]
        agent1_id = jira_util.ROLE_ACCOUNT_IDS["agent1"]

        # 1. Prefers latest coordinator-authored comment over newer agent1-authored comment
        with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch("jira_util.jira_request", return_value={
                 "total": 3,
                 "comments": [
                     {"id": "10", "author": {"accountId": coord_id}, "body": "[v5-release-burnup:2026-KW49] coord old"},
                     {"id": "11", "author": {"accountId": coord_id}, "body": "[v5-release-burnup:2026-KW49] coord latest"},
                     {"id": "12", "author": {"accountId": agent1_id}, "body": "[v5-release-burnup:2026-KW49] agent1 newer"},
                 ],
             }):
            found = jira_util.find_weekly_rollup_comment("ATT-9947", "[v5-release-burnup:2026-KW49]", role="coordinator")
        self.assertIsNotNone(found)
        self.assertEqual(found["id"], "11")
        self.assertEqual(found["author_account_id"], coord_id)

        # 2. Falls back to latest comment by any author if coordinator has none yet
        with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch("jira_util.jira_request", return_value={
                 "total": 1,
                 "comments": [
                     {"id": "12", "author": {"accountId": agent1_id}, "body": "[v5-release-burnup:2026-KW49] agent1 only"},
                 ],
             }):
            found_any = jira_util.find_weekly_rollup_comment("ATT-9947", "[v5-release-burnup:2026-KW49]", role="coordinator")
        self.assertIsNotNone(found_any)
        self.assertEqual(found_any["id"], "12")

        # 3. upload_attachment(exit_on_error=False) raises FileNotFoundError (not SystemExit) on missing file
        with self.assertRaises(FileNotFoundError):
            jira_util.upload_attachment("ATT-9947", "/nonexistent/missing.png", role="coordinator", exit_on_error=False)

        # 4. upload_attachment(exit_on_error=False) passes SSL context to urlopen and raises RuntimeError on HTTP error
        with tempfile.TemporaryDirectory() as tmp:
            png = os.path.join(tmp, "v5_0_0_roadmap_burnup.png")
            with open(png, "wb") as f:
                f.write(b"\x89PNG\r\n\x1a\n")
            fake_ctx = object()
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.resolve_account", return_value=("coord@example.com", "tok")), \
                 patch("jira_util.get_ssl_context", return_value=fake_ctx) as mock_ssl, \
                 patch("urllib.request.urlopen", side_effect=OSError("network boom")) as mock_open:
                with self.assertRaises(RuntimeError):
                    jira_util.upload_attachment("ATT-9947", png, role="coordinator", exit_on_error=False)
            mock_ssl.assert_called_once()
            self.assertIs(mock_open.call_args.kwargs.get("context"), fake_ctx)

            # 5. sync_weekly_method_scorecard catches upload/burn-up RuntimeError cleanly without crashing Ceremony 2
            fake_card = {"iso_week": "2026-KW49", "process_version": "aaa-v2"}
            with patch("jira_util._check_git_repo_head_state", return_value={"is_git_repo": False}), \
                 patch.object(method_scorecard, "compute_scorecard", return_value=fake_card), \
                 patch.object(method_scorecard, "persist_scorecard_jsonl"), \
                 patch.object(method_scorecard, "post_scorecard_to_weekly_retro"), \
                 patch.object(method_scorecard, "sync_v5_release_burnup_to_weekly_retro", side_effect=RuntimeError("upload failed")):
                card_out, _ = jira_util.sync_weekly_method_scorecard(
                    target_week="2026-KW49",
                    repo_root=tmp,
                    role="coordinator",
                    post_to_weekly_retro=True,
                )
            self.assertEqual(card_out, fake_card)


class TestATT9517QaAuditCliEnforcement(unittest.TestCase):
    """ATT-9517: CLI --as qa enforcement on qa-audit vs authoring/gate/Stage-6 commands."""

    def test_cli_blocks_qa_on_authoring_gate_and_stage6_and_requires_qa_on_qa_audit(self):
        script_path = os.path.join(TOOLS_DIR, "jira_util.py")
        clean_env = {k: v for k, v in os.environ.items() if k != "JIRA_ACTOR"}
        for args, expected_substr in [
            (["--as", "qa", "submit-stage", "ATT-9517", "1", "Body"], "Role 'qa' is strictly reserved"),
            (["--as", "qa", "submit-tier-c", "ATT-9517", "Summary"], "Role 'qa' is strictly reserved"),
            (["--as", "qa", "gate-verdict", "ATT-9518", "PASS", "Report"], "Role 'qa' is strictly reserved"),
            (["--as", "qa", "final-review-verdict", "ATT-9517", "PASS", "Report"], "Role 'qa' is strictly reserved"),
            (["--as", "agent2", "qa-audit"], "Auditor role cannot be 'agent2'"),
            (["--as", "agent1", "qa-audit"], "Auditor role cannot be 'agent1'"),
            (["--as", "coordinator", "qa-audit"], "Auditor role cannot be 'coordinator'"),
        ]:
            proc = subprocess.run(
                [sys.executable, script_path] + args,
                capture_output=True,
                text=True,
                env=clean_env,
                timeout=15,
            )
            self.assertEqual(proc.returncode, 1, f"{args}: stdout={proc.stdout} stderr={proc.stderr}")
            self.assertIn(expected_substr, proc.stderr)

    def test_cli_parses_qa_model_and_vendor_flags_for_qa_audit(self):
        role, rem = jira_util.parse_role_from_args([
            "--as", "qa", "qa-audit",
            "--sprint", "2026-11-30_01_Früh",
            "--vendor", "anthropic",
            "--model", "claude-sonnet-5-5-high",
            "--author-vendor", "google",
        ])
        self.assertEqual(role, "qa")
        opts = jira_util.parse_qa_audit_cli_args(rem)
        self.assertEqual(opts["sprint_arg"], "2026-11-30_01_Früh")
        self.assertEqual(opts["vendor"], "anthropic")
        self.assertEqual(opts["model"], "claude-sonnet-5-5-high")
        self.assertEqual(opts["author_vendor"], "google")


class TestATT9516BaselineGateAndAutoRevert(unittest.TestCase):
    """ATT-9516 / TST-PRO-141: Erledigt-only release gate and auto REQ/TST revert."""

    @tst("TST-PRO-141.1")
    def test_tst_pro_141_1_release_acceptance_blocks_unaccepted_and_ignores_ceremony(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            env = os.environ.copy()
            env.update({
                "GIT_AUTHOR_NAME": "Test",
                "GIT_AUTHOR_EMAIL": "t@example.com",
                "GIT_COMMITTER_NAME": "Test",
                "GIT_COMMITTER_EMAIL": "t@example.com",
            })
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as f:
                f.write("base\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "Release V4.9.41"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "tag", "-a", "V4.9.41", "-m", "V4.9.41"], cwd=tmpdir, env=env)

            for fn, msg in (
                ("b.txt", "ATT-9515: Fix evidence"),
                ("c.txt", "ATT-9516: Release gate"),
                ("d.txt", "ATT-9959: Record ATT-9958 audit log"),
                ("e.txt", "chore(ceremony2): Sprint 2026-11-30_01_Früh (ATT-9946)"),
            ):
                with open(os.path.join(tmpdir, fn), "w", encoding="utf-8") as f:
                    f.write(msg + "\n")
                subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
                subprocess.check_call(["git", "commit", "-m", msg], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            keys = jira_util.extract_commit_ticket_keys("V4.9.41", "HEAD", repo_root=tmpdir)
            self.assertEqual(keys, ["ATT-9946", "ATT-9959", "ATT-9516", "ATT-9515"])
            self.assertNotIn("ATT-9958", keys)

            mock_issues_blocked = [
                {"key": "ATT-9515", "fields": {"summary": "C-01", "status": {"name": "Erledigt"}, "issuetype": {"name": "Bug"}, "labels": []}},
                {"key": "ATT-9516", "fields": {"summary": "C-02", "status": {"name": "Final Review (Human)"}, "issuetype": {"name": "Verbesserung"}, "labels": []}},
                {"key": "ATT-9959", "fields": {"summary": "Review & Retro - Schicht 2026-11-30_02_Spät", "status": {"name": "Zu erledigen"}, "issuetype": {"name": "Feature"}, "labels": []}},
                {"key": "ATT-9946", "fields": {"summary": "Review & Retro - Schicht 2026-11-30_01_Früh", "status": {"name": "Erledigt"}, "issuetype": {"name": "Feature"}, "labels": []}},
            ]
            ok, rep = jira_util.check_release_acceptance(
                repo_root=tmpdir,
                issue_fetcher=lambda _: mock_issues_blocked,
                print_output=False,
            )
            self.assertFalse(ok)
            self.assertEqual(rep["from_ref"], "V4.9.41")
            self.assertEqual(rep["ignored_ceremony_keys"], ["ATT-9946", "ATT-9959"])
            self.assertEqual([b["key"] for b in rep["blocked_tickets"]], ["ATT-9516"])

            mock_issues_rejected = [
                {"key": "ATT-9515", "fields": {"summary": "C-01", "status": {"name": "Erledigt"}, "issuetype": {"name": "Bug"}, "labels": []}},
                {"key": "ATT-9516", "fields": {"summary": "C-02", "status": {"name": "Abgelehnt"}, "issuetype": {"name": "Verbesserung"}, "labels": []}},
                {"key": "ATT-9959", "fields": {"summary": "Review & Retro - Schicht 2026-11-30_02_Spät", "status": {"name": "Zu erledigen"}, "issuetype": {"name": "Feature"}, "labels": []}},
                {"key": "ATT-9946", "fields": {"summary": "Review & Retro - Schicht 2026-11-30_01_Früh", "status": {"name": "Erledigt"}, "issuetype": {"name": "Feature"}, "labels": []}},
            ]
            ok_rej, rep_rej = jira_util.check_release_acceptance(
                repo_root=tmpdir,
                issue_fetcher=lambda _: mock_issues_rejected,
                print_output=False,
            )
            self.assertFalse(ok_rej)
            self.assertEqual([b["key"] for b in rep_rej["blocked_tickets"]], ["ATT-9516"])

            mock_issues_pass = [
                {"key": "ATT-9515", "fields": {"summary": "C-01", "status": {"name": "Erledigt"}, "issuetype": {"name": "Bug"}, "labels": []}},
                {"key": "ATT-9516", "fields": {"summary": "C-02", "status": {"name": "Erledigt"}, "issuetype": {"name": "Verbesserung"}, "labels": []}},
                {"key": "ATT-9959", "fields": {"summary": "Review & Retro - Schicht 2026-11-30_02_Spät", "status": {"name": "Zu erledigen"}, "issuetype": {"name": "Feature"}, "labels": []}},
                {"key": "ATT-9946", "fields": {"summary": "Review & Retro - Schicht 2026-11-30_01_Früh", "status": {"name": "Erledigt"}, "issuetype": {"name": "Feature"}, "labels": []}},
            ]
            ok_pass, rep_pass = jira_util.check_release_acceptance(
                from_ref="V4.9.41",
                to_ref="HEAD",
                repo_root=tmpdir,
                issue_fetcher=lambda _: mock_issues_pass,
                print_output=False,
            )
            self.assertTrue(ok_pass)
            self.assertEqual(len(rep_pass["accepted_tickets"]), 2)

    @tst("TST-PRO-141.2")
    def test_tst_pro_141_2_auto_revert_on_major_followup_and_po_rejection(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir, exist_ok=True)
            os.makedirs(tst_dir, exist_ok=True)
            req_path = os.path.join(req_dir, "req_demo.md")
            tst_path = os.path.join(tst_dir, "tst_demo.md")
            master_req = os.path.join(tmpdir, "docs", "requirements.md")
            master_tst = os.path.join(tmpdir, "docs", "tests.md")

            def _seed_docs():
                with open(req_path, "w", encoding="utf-8") as f:
                    f.write(
                        "# Demo REQs\n\n**Document ID**: `DOC-REQ-DEMO`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                        "**Total Requirements**: 1\n\n---\n\n"
                        "### REQ-TRK-901: Demo Radar (`ATT-9100`) [Verified]\n"
                        "- **Tests**: `TST-TRK-901`\n"
                        "- **Tickets**: `ATT-9100`\n\n"
                        "## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                    )
                with open(tst_path, "w", encoding="utf-8") as f:
                    f.write(
                        "# Demo TSTs\n\n**Document ID**: `DOC-TST-DEMO`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                        "**Total Tests**: 1\n\n---\n\n"
                        "### TST-TRK-901: Demo Radar Test (`ATT-9100`) [Verified]\n"
                        "- **Requirement(s)**: `REQ-TRK-901`\n"
                        "- **Jira**: `ATT-9100`\n\n"
                        "## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                    )
                with open(master_req, "w", encoding="utf-8") as f:
                    f.write(
                        "# Master REQs\n\n**Document ID**: `DOC-REQ-INDEX`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                        "| Shard | Total | Verified | Implemented | Planned / Open |\n"
                        "| :--- | :---: | :---: | :---: | :---: |\n"
                        "| [Demo](requirements/req_demo.md) | 1 | 1 | 0 | 0 |\n\n"
                        "**Total Living Requirements**: 1 across 1 domain shards.\n\n## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                    )
                with open(master_tst, "w", encoding="utf-8") as f:
                    f.write(
                        "# Master TSTs\n\n**Document ID**: `DOC-TST-INDEX`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                        "| Shard | Total | Verified | Implemented | Planned / Open |\n"
                        "| :--- | :---: | :---: | :---: | :---: |\n"
                        "| [Demo](tests/tst_demo.md) | 1 | 1 | 0 | 0 |\n\n"
                        "**Total Living Tests**: 1 across 1 domain shards.\n\n## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                    )

            _seed_docs()
            fixed_now_utc = datetime(2026, 6, 15, 12, 0, 0, tzinfo=timezone.utc)

            class _PinnedDateTime(datetime):
                @classmethod
                def now(cls, tz=None):
                    return fixed_now_utc if tz is not None else fixed_now_utc.replace(tzinfo=None)

            recent_iso = "2026-06-15T10:00:00.000+0000"
            stale_iso = "2025-01-01T10:00:00.000+0000"

            # 1. Minor follow-up bug does NOT revert [Verified]
            with patch("jira_util.datetime", _PinnedDateTime), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://jira.example", "JIRA_USER": "u", "JIRA_TOKEN": "t"}), \
                 patch("jira_util.jira_request", side_effect=[{"key": "ATT-9960"}, {}]), \
                 patch("jira_util.rank_at_top_of_backlog"), \
                 patch("jira_util.add_comment"):
                jira_util.create_issue(
                    "Minor follow-up", "Cosmetic", issuetype_id="10006", severity="minor",
                    follow_up_of="ATT-9100", repo_root=tmpdir,
                )
            with open(req_path, "r", encoding="utf-8") as f:
                self.assertIn("[Verified]", f.read())

            # 2. Stale (>14d) accepted ticket is NOT auto-reverted
            with patch("jira_util.datetime", _PinnedDateTime), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://jira.example", "JIRA_USER": "u", "JIRA_TOKEN": "t"}), \
                 patch("jira_util.jira_request", side_effect=[
                     {"key": "ATT-9961"}, {}, {"key": "ATT-9100", "fields": {"status": {"name": "Erledigt"}, "resolutiondate": stale_iso}}
                 ]), \
                 patch("jira_util.rank_at_top_of_backlog"), \
                 patch("jira_util.add_comment"):
                jira_util.create_issue(
                    "Major bug on old ticket", "Defect", issuetype_id="10006", severity="major",
                    follow_up_of="ATT-9100", acceptance_window_days=14, repo_root=tmpdir,
                )
            with open(req_path, "r", encoding="utf-8") as f:
                self.assertIn("[Verified]", f.read())

            # 3. Major follow-up bug within 14 days DOES auto-revert REQ & TST + sync master indexes
            with patch("jira_util.datetime", _PinnedDateTime), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://jira.example", "JIRA_USER": "u", "JIRA_TOKEN": "t"}), \
                 patch("jira_util.jira_request", side_effect=[
                     {"key": "ATT-9962"}, {}, {"key": "ATT-9100", "fields": {"status": {"name": "Erledigt"}, "resolutiondate": recent_iso}}
                 ]), \
                 patch("jira_util.rank_at_top_of_backlog"), \
                 patch("jira_util.add_comment") as mock_cmt:
                jira_util.create_issue(
                    "Major radar defect", "Core legibility failed", issuetype_id="10006", severity="major",
                    follow_up_of="ATT-9100", acceptance_window_days=14, repo_root=tmpdir,
                )
            with open(req_path, "r", encoding="utf-8") as f:
                req_txt = f.read()
            with open(tst_path, "r", encoding="utf-8") as f:
                tst_txt = f.read()
            self.assertIn("[Implemented] (Reverted: ATT-9962)", req_txt)
            self.assertIn("- **Reverted By**: `ATT-9962`", req_txt)
            self.assertIn("[Implemented] (Reverted: ATT-9962)", tst_txt)
            with open(master_req, "r", encoding="utf-8") as f:
                self.assertIn("| 1 | 0 | 1 | 0 |", f.read())
            self.assertEqual(mock_cmt.call_count, 2)

            # 4. PO rejection via transition_issue (Final Review (Human) -> Analysis) also auto-reverts
            _seed_docs()
            issue_payload = {"fields": {"issuetype": {"subtask": False, "name": "Verbesserung"}, "status": {"name": "Final Review (Human)"}, "summary": "Demo", "parent": {}}}
            trans_payload = {"transitions": [{"id": "31", "name": "Analysis", "to": {"name": "Analysis"}}]}
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://jira.example", "JIRA_USER": "u", "JIRA_TOKEN": "t"}), \
                 patch("jira_util.jira_request", side_effect=[issue_payload, trans_payload, {}]), \
                 patch("jira_util.assign_issue"):
                jira_util.transition_issue("ATT-9100", "analysis", role="coordinator", inject_context=False, repo_root=tmpdir)
            with open(req_path, "r", encoding="utf-8") as f:
                self.assertIn("[Implemented] (Reverted: PO Rejection)", f.read())

    @tst("TST-PRO-141.2")
    def test_tst_pro_141_2_roundtrip_reverify_and_prefetch_before_comment(self):
        """TST-PRO-141.2 / ATT-9516: Stage-5 auto-verify strips (Reverted: ...) cleanly without heading corruption, and create_issue snapshots orig_key before add_comment."""
        import verify_requirement_governance as vrg

        with tempfile.TemporaryDirectory() as tmpdir:
            req_dir = os.path.join(tmpdir, "docs", "requirements")
            tst_dir = os.path.join(tmpdir, "docs", "tests")
            os.makedirs(req_dir, exist_ok=True)
            os.makedirs(tst_dir, exist_ok=True)
            req_path = os.path.join(req_dir, "req_demo.md")
            tst_path = os.path.join(tst_dir, "tst_demo.md")
            with open(req_path, "w", encoding="utf-8") as f:
                f.write(
                    "# Demo REQs\n\n**Document ID**: `DOC-REQ-DEMO`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "**Total Requirements**: 1\n\n---\n\n"
                    "### REQ-PRO-801: Round-Trip Requirement (`ATT-9200`) [Verified]\n"
                    "- **Tests**: `TST-PRO-801`\n"
                    "- **Tickets**: `ATT-9200`\n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )
            with open(tst_path, "w", encoding="utf-8") as f:
                f.write(
                    "# Demo TSTs\n\n**Document ID**: `DOC-TST-DEMO`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "**Total Tests**: 1\n\n---\n\n"
                    "### TST-PRO-801: Round-Trip Test (`ATT-9200`) [Verified]\n"
                    "- **Requirement(s)**: `REQ-PRO-801`\n"
                    "- **Tickets**: `ATT-9200`\n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Master REQs\n\n**Document ID**: `DOC-REQ-INDEX`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "| Shard | Total | Verified | Implemented | Planned / Open |\n"
                    "| :--- | :---: | :---: | :---: | :---: |\n"
                    "| [Demo](requirements/req_demo.md) | 1 | 1 | 0 | 0 |\n\n"
                    "**Total Living Requirements**: 1 across 1 domain shards.\n\n## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )
            with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Master TSTs\n\n**Document ID**: `DOC-TST-INDEX`  \n**Version**: 1.0.0  \n**Status**: Reviewed  \n**Approver**: Pending PO Sign-Off  \n\n"
                    "| Shard | Total | Verified | Implemented | Planned / Open |\n"
                    "| :--- | :---: | :---: | :---: | :---: |\n"
                    "| [Demo](tests/tst_demo.md) | 1 | 1 | 0 | 0 |\n\n"
                    "**Total Living Tests**: 1 across 1 domain shards.\n\n## Change History\n| Version |\n| :--- |\n| `1.0.0` |\n"
                )

            # 1. Revert -> Stage-5 re-verify -> second revert must leave zero stale or stacked suffixes
            vrg.revert_verified_specs_for_ticket("ATT-9200", defect_key="ATT-9201", repo_root=tmpdir)
            with patch("jira_util.has_verified_test_evidence", return_value=(True, "mocked pass")):
                jira_util.auto_verify_living_docs_on_stage5("ATT-9200", repo_root=tmpdir)
            with open(req_path, "r", encoding="utf-8") as f:
                hdr_reverified = [l for l in f.read().splitlines() if l.startswith("### REQ-PRO-801:")][0]
            self.assertEqual(hdr_reverified, "### REQ-PRO-801: Round-Trip Requirement (`ATT-9200`) [Verified]")

            vrg.revert_verified_specs_for_ticket("ATT-9200", defect_key="ATT-9202", repo_root=tmpdir)
            with open(req_path, "r", encoding="utf-8") as f:
                hdr_rereverted = [l for l in f.read().splitlines() if l.startswith("### REQ-PRO-801:")][0]
            self.assertEqual(hdr_rereverted, "### REQ-PRO-801: Round-Trip Requirement (`ATT-9200`) [Implemented] (Reverted: ATT-9202)")

            # 2. create_issue snapshots orig_key BEFORE add_comment (critical when resolutiondate is absent and updated is fallback)
            with patch("jira_util.has_verified_test_evidence", return_value=(True, "mocked pass")):
                jira_util.auto_verify_living_docs_on_stage5("ATT-9200", repo_root=tmpdir)
            events = []
            fixed_now_utc = datetime(2026, 6, 15, 12, 0, 0, tzinfo=timezone.utc)

            class _PinnedDateTime2(datetime):
                @classmethod
                def now(cls, tz=None):
                    return fixed_now_utc if tz is not None else fixed_now_utc.replace(tzinfo=None)

            recent_iso = "2026-06-15T10:00:00.000+0000"

            def fake_req(url, method="GET", payload=None, role="agent1"):
                if method == "POST" and url.endswith("/rest/api/2/issue"):
                    events.append("post_issue")
                    return {"key": "ATT-9205"}
                if method == "POST" and url.endswith("/rest/api/2/issueLink"):
                    events.append("post_link")
                    return {}
                if "/rest/api/2/issue/ATT-9200" in url:
                    events.append("get_orig")
                    return {"key": "ATT-9200", "fields": {"status": {"name": "Erledigt"}, "updated": recent_iso}}
                raise AssertionError(f"Unexpected jira_request: {method} {url}")

            def fake_comment(issue_key, text, role="agent1"):
                events.append(("comment", text[:16]))
                return {}

            with patch("jira_util.datetime", _PinnedDateTime2), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://jira.example", "JIRA_USER": "u", "JIRA_TOKEN": "t"}), \
                 patch("jira_util.jira_request", side_effect=fake_req), \
                 patch("jira_util.rank_at_top_of_backlog"), \
                 patch("jira_util.add_comment", side_effect=fake_comment):
                jira_util.create_issue(
                    "Major defect", "Defect desc", issuetype_id="10006", severity="major",
                    follow_up_of="ATT-9200", acceptance_window_days=14, repo_root=tmpdir,
                )
            self.assertEqual(events[:3], ["post_issue", "post_link", "get_orig"])
            self.assertEqual(events[3][0], "comment")


class TestPackSprintUpstreamDependencyGuard(unittest.TestCase):
    """ATT-9967: pack-sprint skips candidates blocked by unresolved Jira Blocks links or Depends on/Dependencies declarations."""

    mock_config = {
        "JIRA_URL": "https://jira.example.com",
        "JIRA_COORDINATOR_USER": "coord@example.com",
        "JIRA_COORDINATOR_TOKEN": "coord-tok",
    }

    @staticmethod
    def _candidate(key, epic="ATT-68", status="Zu erledigen", tier="tier-b", sp=2.0, issuelinks=None, description=""):
        fields = {
            "issuetype": {"name": "Feature"},
            "summary": f"Ticket {key}",
            "status": {"name": status},
            "labels": [tier] if tier else [],
            "parent": {"key": epic} if epic else None,
            jira_util.STORY_POINTS_FIELD: sp,
        }
        if issuelinks is not None:
            fields["issuelinks"] = issuelinks
        if description is not None:
            fields["description"] = description
        return {"key": key, "fields": fields}

    @patch("jira_util.move_issues_to_sprint_guarded")
    @patch("jira_util.paged_jql_search")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_blocks_inward_link_skips_blocked_and_pulls_upstream_or_next_then_allows_resolved(
        self, mock_cfg, mock_req, mock_search, mock_move
    ):
        mock_cfg.return_value = self.mock_config
        # Active sprint has 0 occupied lanes
        mock_req.return_value = {"total": 0, "issues": []}

        # Scenario 1: ATT-9904 is blocked by ATT-9895 (still Zu erledigen in 447, same Epic ATT-68).
        # pack-sprint must skip ATT-9904 with warning and pull ATT-9895 instead (plus ATT-9910 on Epic-2).
        blocks_link_open = [{
            "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
            "inwardIssue": {"key": "ATT-9895", "fields": {"status": {"name": "Zu erledigen"}}},
        }]
        # Outward 'blocks' link and 'Relates' link on ATT-9910 must NOT block ATT-9910
        non_blocking_links = [
            {
                "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                "outwardIssue": {"key": "ATT-9999", "fields": {"status": {"name": "Zu erledigen"}}},
            },
            {
                "type": {"name": "Relates", "inward": "relates to", "outward": "relates to"},
                "inwardIssue": {"key": "ATT-9888", "fields": {"status": {"name": "Zu erledigen"}}},
            },
        ]
        mock_search.return_value = [
            self._candidate("ATT-9904", epic="ATT-68", tier="tier-b", issuelinks=blocks_link_open),
            self._candidate("ATT-9895", epic="ATT-68", tier="tier-a"),
            self._candidate("ATT-9910", epic="ATT-166", tier="tier-c", issuelinks=non_blocking_links),
        ]

        stdout_capture = io.StringIO()
        with patch("sys.stdout", stdout_capture):
            keys = jira_util.pack_sprint_from_po_queue(497, max_lanes=3, role="coordinator")

        self.assertEqual(keys, ["ATT-9895", "ATT-9910"])
        self.assertIn(
            "Skipping ATT-9904: blocked by unresolved upstream dependency ATT-9895 (Zu erledigen)",
            stdout_capture.getvalue(),
        )
        # Verify pack-sprint requests issuelinks and description fields
        searched_fields = mock_search.call_args[0][1]
        self.assertIn("issuelinks", searched_fields)
        self.assertIn("description", searched_fields)
        mock_move.assert_called_once_with(
            497, ["ATT-9895", "ATT-9910"], role="coordinator", source_sprint_id=jira_util.PO_RELEASED_QUEUE_SPRINT_ID
        )

        # Scenario 2: Upstream ATT-9895 is resolved ('Final Review (Human)' or 'Erledigt') -> ATT-9904 is pulled
        for resolved_status in ("Final Review (Human)", "Erledigt"):
            mock_move.reset_mock()
            blocks_link_resolved = [{
                "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                "inwardIssue": {"key": "ATT-9895", "fields": {"status": {"name": resolved_status}}},
            }]
            mock_search.return_value = [
                self._candidate("ATT-9904", epic="ATT-68", tier="tier-b", issuelinks=blocks_link_resolved),
            ]
            stdout_capture = io.StringIO()
            with patch("sys.stdout", stdout_capture):
                keys_ok = jira_util.pack_sprint_from_po_queue(497, max_lanes=3, role="coordinator")
            self.assertEqual(keys_ok, ["ATT-9904"])
            self.assertNotIn("Skipping ATT-9904", stdout_capture.getvalue())
            mock_move.assert_called_once()

    @patch("jira_util.move_issues_to_sprint_guarded")
    @patch("jira_util.paged_jql_search")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_description_depends_on_and_dependencies_guard(self, mock_cfg, mock_req, mock_search, mock_move):
        mock_cfg.return_value = self.mock_config

        upstream_status_map = {
            "ATT-9895": "Implementation",
            "ATT-9896": "Final Review (Human)",
            "ATT-9897": "Erledigt",
        }

        def fake_jira_request(url, method="GET", payload=None, is_binary=False, role="agent1"):
            if "/rest/agile/1.0/sprint/" in url:
                return {"total": 0, "issues": []}
            if "/rest/api/2/issue/" in url:
                for key, st in upstream_status_map.items():
                    if f"/rest/api/2/issue/{key}" in url:
                        return {"key": key, "fields": {"status": {"name": st}}}
                raise RuntimeError("404 Not Found")
            raise AssertionError(f"Unexpected jira_request: {url}")

        mock_req.side_effect = fake_jira_request

        # 1. Plain text 'Depends on: ATT-9895' (open) & Jira list 'Dependencies:\n* [ATT-9895|...]' -> skipped
        # 2. Markdown '**Dependencies:**\n- [ATT-9896](...)' (Final Review (Human)) -> pulled
        # 3. ADF dict with inlineCard ATT-9897 (Erledigt) + self-reference ATT-9912 -> pulled
        # 4. Unrelated mention 'Source: ATT-9740' + 'Dependencies: None\n\nh2. AC\n* ATT-9895' -> pulled
        adf_desc = {
            "type": "doc",
            "version": 1,
            "content": [
                {"type": "paragraph", "content": [{"type": "text", "text": "Depends on:"}]},
                {
                    "type": "bulletList",
                    "content": [
                        {
                            "type": "listItem",
                            "content": [
                                {
                                    "type": "paragraph",
                                    "content": [
                                        {"type": "inlineCard", "attrs": {"url": "https://jira.example.com/browse/ATT-9897"}},
                                    ],
                                }
                            ],
                        },
                        {
                            "type": "listItem",
                            "content": [
                                {"type": "paragraph", "content": [{"type": "text", "text": "ATT-9912 (self)"}]}
                            ],
                        },
                    ],
                },
            ],
        }
        mock_search.return_value = [
            self._candidate(
                "ATT-9904",
                epic="ATT-68",
                tier="tier-b",
                description="Source: Retro ATT-9740\nDepends on: ATT-9895",
            ),
            self._candidate(
                "ATT-9905",
                epic="ATT-166",
                tier="tier-b",
                description="h2. Dependencies\n* [ATT-9895|https://jira.example.com/browse/ATT-9895]",
            ),
            self._candidate(
                "ATT-9906",
                epic="ATT-232",
                tier="tier-c",
                description="Dependencies: ATT-999999",  # Missing/404 upstream must be treated as unresolved
            ),
            self._candidate(
                "ATT-9911",
                epic="ATT-68",
                tier="tier-b",
                description="**Dependencies**:\n\n- [ATT-9896](https://jira.example.com/browse/ATT-9896)",
            ),
            self._candidate(
                "ATT-9912",
                epic="ATT-166",
                tier="tier-b",
                description=adf_desc,
            ),
            self._candidate(
                "ATT-9913",
                epic="ATT-235",
                tier="tier-c",
                description="Source: KW48 (ATT-9740)\nDependencies: None\n\nh2. Acceptance Criteria\n* ATT-9895 stays independent",
            ),
        ]

        stdout_capture = io.StringIO()
        with patch("sys.stdout", stdout_capture):
            keys = jira_util.pack_sprint_from_po_queue(497, max_lanes=3, role="coordinator")

        out = stdout_capture.getvalue()
        self.assertEqual(keys, ["ATT-9911", "ATT-9912", "ATT-9913"])
        self.assertIn("Skipping ATT-9904: blocked by unresolved upstream dependency ATT-9895 (Implementation)", out)
        self.assertIn("Skipping ATT-9905: blocked by unresolved upstream dependency ATT-9895 (Implementation)", out)
        self.assertIn("Skipping ATT-9906: blocked by unresolved upstream dependency ATT-999999 (UNKNOWN)", out)

        # Now mark ATT-9895 as Erledigt -> ATT-9904 is pulled cleanly
        mock_move.reset_mock()
        upstream_status_map["ATT-9895"] = "Erledigt"
        mock_search.return_value = [
            self._candidate("ATT-9904", epic="ATT-68", tier="tier-b", description="Depends on: ATT-9895"),
        ]
        stdout_capture = io.StringIO()
        with patch("sys.stdout", stdout_capture):
            keys_after = jira_util.pack_sprint_from_po_queue(497, max_lanes=3, role="coordinator")
        self.assertEqual(keys_after, ["ATT-9904"])
        mock_move.assert_called_once()


class TestFollowUpAndBeifangIssueLinks(unittest.TestCase):
    """ATT-9965: Dedicated Follow-up (10038) and Beifang (10039) Jira issue link wiring and direction."""

    mock_config = {
        "JIRA_URL": "https://jira.example.com",
        "JIRA_USER": "u",
        "JIRA_TOKEN": "t",
    }

    def test_link_issues_direction_matches_jira_cloud_semantics(self):
        """link_issues(from_key, to_key, link_type) sets inwardIssue=from_key and outwardIssue=to_key so from_key displays type.outward."""
        captured = []

        def fake_req(url, method="GET", payload=None, role="agent1"):
            captured.append((url, method, payload, role))
            return {}

        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", side_effect=fake_req):
            jira_util.link_issues("ATT-NEW", "ATT-OLD", link_type="Follow-up", role="agent1")
            jira_util.link_issues("ATT-A", "ATT-B", link_type="Blocks", role="coordinator")

        self.assertEqual(len(captured), 2)
        p1 = captured[0][2]
        self.assertEqual(p1["type"]["name"], "Follow-up")
        self.assertEqual(p1["inwardIssue"]["key"], "ATT-NEW")
        self.assertEqual(p1["outwardIssue"]["key"], "ATT-OLD")

        p2 = captured[1][2]
        self.assertEqual(p2["type"]["name"], "Blocks")
        self.assertEqual(p2["inwardIssue"]["key"], "ATT-A")
        self.assertEqual(p2["outwardIssue"]["key"], "ATT-B")

    def test_create_issue_follow_up_uses_followup_link_and_falls_back_to_relates(self):
        """--follow-up-of creates Follow-up link (inwardIssue=NEW, outwardIssue=REVIEWED) and falls back to Relates if rejected."""
        link_payloads = []

        def fake_req(url, method="GET", payload=None, role="agent1"):
            if method == "POST" and url.endswith("/rest/api/2/issue"):
                return {"key": "ATT-9970"}
            if method == "POST" and url.endswith("/rest/api/2/issueLink"):
                link_payloads.append(payload)
                if payload["type"]["name"] == "Follow-up":
                    raise RuntimeError("HTTP Error 400: No issue link type with name 'Follow-up' found.")
                return {}
            raise AssertionError(f"Unexpected call: {method} {url}")

        stderr_buf = io.StringIO()
        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", side_effect=fake_req), \
             patch("jira_util.rank_at_top_of_backlog"), \
             patch("jira_util.add_comment") as mock_cmt, \
             patch("sys.stderr", stderr_buf):
            new_key = jira_util.create_issue(
                summary="Follow-up polish",
                description="Polish detail",
                issuetype_id="10008",
                follow_up_of="ATT-9100",
            )

        self.assertEqual(new_key, "ATT-9970")
        self.assertEqual(len(link_payloads), 2)
        self.assertEqual(link_payloads[0]["type"]["name"], "Follow-up")
        self.assertEqual(link_payloads[0]["inwardIssue"]["key"], "ATT-9970")
        self.assertEqual(link_payloads[0]["outwardIssue"]["key"], "ATT-9100")
        self.assertEqual(link_payloads[1]["type"]["name"], "Relates")
        self.assertEqual(link_payloads[1]["inwardIssue"]["key"], "ATT-9970")
        self.assertEqual(link_payloads[1]["outwardIssue"]["key"], "ATT-9100")
        self.assertIn("falling back to 'Relates'", stderr_buf.getvalue())
        mock_cmt.assert_called_once()
        self.assertEqual(mock_cmt.call_args[0][0], "ATT-9100")

    def test_create_issue_beifang_of_creates_beifang_link_no_followup_label_no_revert(self):
        """--beifang-of creates Beifang link (inwardIssue=NEW, outwardIssue=REVIEWED) + review-beifang, never po-review-followup, never auto-reverts."""
        captured_posts = []

        def fake_req(url, method="GET", payload=None, role="agent1"):
            captured_posts.append((url, method, payload))
            if method == "POST" and url.endswith("/rest/api/2/issue"):
                return {"key": "ATT-9980"}
            if method == "POST" and url.endswith("/rest/api/2/issueLink"):
                return {}
            raise AssertionError(f"Unexpected call: {method} {url}")

        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", side_effect=fake_req), \
             patch("jira_util.rank_at_top_of_backlog"), \
             patch("jira_util.add_comment") as mock_cmt, \
             patch("jira_util._maybe_auto_revert_on_followup_bug") as mock_revert:
            new_key = jira_util.create_issue(
                summary="Unrelated Beifang crash elsewhere",
                description="Spotted on another screen",
                issuetype_id="10006",
                severity="major",
                beifang_of="ATT-9100",
            )

        self.assertEqual(new_key, "ATT-9980")
        self.assertEqual(len(captured_posts), 2)
        issue_labels = captured_posts[0][2]["fields"]["labels"]
        self.assertIn("review-beifang", issue_labels)
        self.assertNotIn("po-review-followup", issue_labels)

        link_payload = captured_posts[1][2]
        self.assertEqual(link_payload["type"]["name"], "Beifang")
        self.assertEqual(link_payload["inwardIssue"]["key"], "ATT-9980")
        self.assertEqual(link_payload["outwardIssue"]["key"], "ATT-9100")
        mock_cmt.assert_not_called()
        mock_revert.assert_not_called()

    def test_create_issue_beifang_link_failure_handled_gracefully(self):
        """If target Jira instance rejects Beifang link type, issue creation still succeeds with review-beifang label."""
        def fake_req(url, method="GET", payload=None, role="agent1"):
            if method == "POST" and url.endswith("/rest/api/2/issue"):
                return {"key": "ATT-9981"}
            if method == "POST" and url.endswith("/rest/api/2/issueLink"):
                raise RuntimeError("HTTP Error 400: No issue link type with name 'Beifang' found.")
            raise AssertionError(f"Unexpected call: {method} {url}")

        stderr_buf = io.StringIO()
        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", side_effect=fake_req), \
             patch("jira_util.rank_at_top_of_backlog"), \
             patch("sys.stderr", stderr_buf):
            new_key = jira_util.create_issue(
                summary="Beifang UI glitch",
                description="Minor text glitch",
                issuetype_id="10008",
                beifang_of="ATT-9100",
            )

        self.assertEqual(new_key, "ATT-9981")
        self.assertIn("Could not create 'Beifang' link", stderr_buf.getvalue())

    def test_create_issue_rejects_simultaneous_follow_up_of_and_beifang_of(self):
        """Passing both follow_up_of and beifang_of must fail immediately before creating any Jira issue."""
        stderr_buf = io.StringIO()
        with patch("jira_util.jira_request") as mock_req, \
             patch("sys.stderr", stderr_buf):
            with self.assertRaises(SystemExit) as cm:
                jira_util.create_issue(
                    summary="Invalid dual link",
                    description="Should fail",
                    issuetype_id="10008",
                    follow_up_of="ATT-9100",
                    beifang_of="ATT-9100",
                )
        self.assertEqual(cm.exception.code, 1)
        self.assertIn("mutually exclusive", stderr_buf.getvalue())
        mock_req.assert_not_called()

        # Also verify CLI rejects passing both --follow-up-of and --beifang-of
        cli_proc = subprocess.run(
            [
                sys.executable,
                os.path.join(TOOLS_DIR, "jira_util.py"),
                "create-issue",
                "Dual flag",
                "Desc",
                "Verbesserung",
                "--follow-up-of=ATT-9100",
                "--beifang-of=ATT-9100",
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(cli_proc.returncode, 1)
        self.assertIn("mutually exclusive", cli_proc.stderr)


class TestRiskTierCustomField10206(unittest.TestCase):
    """ATT-9963: Bidirectional wiring of Jira Cloud Risk Tier customfield_10206 with label fallback."""

    mock_config = {"JIRA_URL": "https://example.atlassian.net"}

    def test_bidirectional_mapping_and_field_precedence(self):
        self.assertEqual(jira_util.RISK_TIER_FIELD_ID, "customfield_10206")
        self.assertEqual(jira_util.format_risk_tier_field_value("tier-a"), {"value": "Tier A (High Risk)"})
        self.assertEqual(jira_util.format_risk_tier_field_value("Tier B"), {"value": "Tier B (Standard)"})
        self.assertEqual(jira_util.format_risk_tier_field_value("c"), {"value": "Tier C (Low Risk)"})
        self.assertEqual(jira_util.format_risk_tier_field_value("Tier A (High Risk)"), {"value": "Tier A (High Risk)"})

        # Option dict / ID / string extraction
        self.assertEqual(
            jira_util.extract_risk_tier({"fields": {"customfield_10206": {"value": "Tier A (High Risk)", "id": "10020"}, "labels": ["tier-c"]}}),
            "tier-a",
        )
        self.assertEqual(
            jira_util.extract_risk_tier({"fields": {"customfield_10206": {"id": "10021"}, "labels": []}}),
            "tier-b",
        )
        self.assertEqual(
            jira_util.extract_risk_tier({"fields": {"customfield_10206": "tier c (low risk)", "labels": []}}),
            "tier-c",
        )
        # Fallback to legacy labels when customfield_10206 is None/missing
        self.assertEqual(
            jira_util.extract_risk_tier_with_source({"fields": {"customfield_10206": None, "labels": ["backend", "tier-b", "tier-a"]}}),
            ("tier-a", "labels"),
        )
        self.assertEqual(
            jira_util.extract_risk_tier_with_source({"fields": {"customfield_10206": {"value": "Tier C (Low Risk)"}, "labels": []}}),
            ("tier-c", "customfield_10206"),
        )
        self.assertEqual(jira_util.extract_risk_tier({"fields": {"labels": ["backend"]}}), None)

    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_set_risk_tier_writes_customfield_10206_syncs_labels_blocks_downgrade_and_logs(
        self, mock_cfg, mock_req, mock_comment
    ):
        mock_cfg.return_value = self.mock_config
        with tempfile.TemporaryDirectory() as tmp_dir:
            audit_log = os.path.join(tmp_dir, "tier_changes.jsonl")

            # 1. Ticket classified ONLY via customfield_10206 (no tier-* label) -> silent downgrade blocked
            mock_req.side_effect = [
                {
                    "fields": {
                        "labels": ["backend"],
                        "summary": "BLE Gatt callback fix",
                        "customfield_10206": {"value": "Tier A (High Risk)", "id": "10020"},
                    }
                }
            ]
            stderr_buf = io.StringIO()
            with patch("sys.stderr", stderr_buf):
                with self.assertRaises(SystemExit) as cm:
                    jira_util.set_risk_tier(
                        "ATT-9963", "tier-b", po_override=False, role="coordinator", audit_log_path=audit_log
                    )
            self.assertEqual(cm.exception.code, 1)
            self.assertIn("Silent risk-tier downgrade", stderr_buf.getvalue())
            self.assertIn("customfield_10206", mock_req.call_args_list[0][0][0])

            # 2. Authorized --po-override downgrade writes customfield_10206 + syncs labels + logs JSONL
            mock_req.reset_mock()
            mock_req.side_effect = [
                {
                    "fields": {
                        "labels": ["backend", "tier-a"],
                        "summary": "UI copy change",
                        "customfield_10206": {"value": "Tier A (High Risk)", "id": "10020"},
                    }
                },
                {},
            ]
            res = jira_util.set_risk_tier(
                "ATT-9963",
                "tier-c",
                po_override=True,
                reason="PO approved UI-only scope",
                role="coordinator",
                audit_log_path=audit_log,
            )
            self.assertEqual(res, "tier-c")
            put_payload = mock_req.call_args_list[1][1]["payload"]
            self.assertEqual(put_payload["fields"]["labels"], ["backend", "tier-c"])
            self.assertEqual(put_payload["fields"]["customfield_10206"], {"value": "Tier C (Low Risk)"})
            mock_comment.assert_called_once()
            self.assertIn("PO override", mock_comment.call_args[0][1])
            with open(audit_log, "r", encoding="utf-8") as f:
                records = [json.loads(line) for line in f if line.strip()]
            self.assertEqual(len(records), 1)
            self.assertEqual(records[0]["previous_tier"], "tier-a")
            self.assertEqual(records[0]["new_tier"], "tier-c")
            self.assertEqual(records[0]["action"], "downgrade_po_override")

    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_show_issue_displays_customfield_10206_and_label_fallback(self, mock_cfg, mock_req):
        mock_cfg.return_value = self.mock_config
        mock_req.return_value = {
            "key": "ATT-9963",
            "fields": {
                "issuetype": {"name": "Verbesserung", "subtask": False},
                "status": {"name": "Implementation"},
                "summary": "Wire Risk Tier field",
                "assignee": None,
                "priority": {"name": "Medium"},
                "customfield_10016": 2.0,
                "labels": ["tooling"],
                "customfield_10206": {"value": "Tier B (Standard)", "id": "10021"},
                "fixVersions": [],
                "parent": None,
                "subtasks": [],
                "description": "Desc",
                "attachment": [],
                "comment": {"comments": []},
            },
        }
        out1 = io.StringIO()
        with patch("sys.stdout", out1):
            jira_util.show_issue("ATT-9963", role="agent1")
        self.assertIn("customfield_10206", mock_req.call_args[0][0])
        self.assertIn("*Risk Tier*: tier-b (customfield_10206)", out1.getvalue())

        # Fallback when customfield_10206 is None
        mock_req.return_value["fields"]["customfield_10206"] = None
        mock_req.return_value["fields"]["labels"] = ["tier-c"]
        out2 = io.StringIO()
        with patch("sys.stdout", out2):
            jira_util.show_issue("ATT-9963", role="agent1")
        self.assertIn("*Risk Tier*: tier-c (fallback: labels)", out2.getvalue())

    @patch("jira_util.move_issues_to_sprint_guarded")
    @patch("jira_util.get_active_sprint_lane_occupancy", return_value=(set(), 0))
    @patch("jira_util.paged_jql_search")
    @patch("jira_util.get_config")
    def test_pack_sprint_requests_and_reads_customfield_10206_with_label_fallback(
        self, mock_cfg, mock_search, mock_occ, mock_move
    ):
        mock_cfg.return_value = self.mock_config
        mock_search.return_value = [
            {
                "key": "ATT-9901",
                "fields": {
                    "summary": "Field-only tier",
                    "status": {"name": "Zu erledigen"},
                    "issuetype": {"name": "Verbesserung"},
                    "parent": {"key": "ATT-232"},
                    "labels": [],
                    "customfield_10206": {"value": "Tier C (Low Risk)", "id": "10022"},
                    "customfield_10016": 2.0,
                },
            },
            {
                "key": "ATT-9902",
                "fields": {
                    "summary": "Legacy label-only tier",
                    "status": {"name": "Zu erledigen"},
                    "issuetype": {"name": "Bug"},
                    "parent": {"key": "ATT-235"},
                    "labels": ["tier-a"],
                    "customfield_10206": None,
                    "customfield_10016": 3.0,
                },
            },
        ]
        out = io.StringIO()
        with patch("sys.stdout", out):
            packed = jira_util.pack_sprint_from_po_queue(500, max_lanes=3, role="coordinator")
        self.assertEqual(packed, ["ATT-9901", "ATT-9902"])
        requested_fields = mock_search.call_args[0][1]
        self.assertIn("customfield_10206", requested_fields)
        self.assertIn("Packed Tier Mix: tier-a=1, tier-b=0, tier-c=1", out.getvalue())

    @patch("jira_util.rank_at_top_of_backlog")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_create_issue_populates_customfield_10206_from_tier_or_label(
        self, mock_cfg, mock_req, mock_rank
    ):
        mock_cfg.return_value = self.mock_config
        mock_req.return_value = {"key": "ATT-9990"}
        jira_util.create_issue(
            summary="Tooling fix",
            description="Details",
            issuetype_id="Verbesserung",
            tier="tier-b",
            labels=["tooling"],
        )
        fields_sent = mock_req.call_args[1]["payload"]["fields"]
        self.assertEqual(fields_sent["customfield_10206"], {"value": "Tier B (Standard)"})
        self.assertEqual(fields_sent["labels"], ["tooling", "tier-b"])

    @patch("jira_util.paged_jql_search")
    @patch("jira_util.resolve_active_sprint", return_value={"id": 500, "name": "2026-12-01_01_Früh"})
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_backfill_tier_field_dry_run_and_apply(self, mock_cfg, mock_req, mock_active, mock_search):
        mock_cfg.return_value = self.mock_config
        sample_issues = [
            {
                "key": "ATT-9910",
                "fields": {
                    "summary": "Needs backfill",
                    "status": {"name": "Zu erledigen"},
                    "issuetype": {"name": "Bug", "subtask": False},
                    "labels": ["tier-a", "ble"],
                    "customfield_10206": None,
                },
            },
            {
                "key": "ATT-9911",
                "fields": {
                    "summary": "Already populated",
                    "status": {"name": "Implementation"},
                    "issuetype": {"name": "Verbesserung", "subtask": False},
                    "labels": ["tier-b"],
                    "customfield_10206": {"value": "Tier B (Standard)", "id": "10021"},
                },
            },
            {
                "key": "ATT-9912",
                "fields": {
                    "summary": "No tier yet",
                    "status": {"name": "Zu erledigen"},
                    "issuetype": {"name": "Feature", "subtask": False},
                    "labels": ["ui"],
                    "customfield_10206": None,
                },
            },
        ]
        mock_search.return_value = sample_issues

        def fake_req(url, method="GET", payload=None, role="coordinator"):
            if method == "GET" and url.endswith("/rest/agile/1.0/board"):
                return {"values": [{"id": 1}]}
            if method == "PUT":
                return {}
            raise AssertionError(f"Unexpected call: {method} {url}")

        mock_req.side_effect = fake_req

        # 1. Dry-run performs zero PUT calls
        dry_res = jira_util.backfill_risk_tier_field(dry_run=True, role="agent1")
        self.assertTrue(dry_res["dry_run"])
        self.assertEqual(len(dry_res["updated"]), 1)
        self.assertEqual(dry_res["updated"][0]["key"], "ATT-9910")
        self.assertEqual(dry_res["already_populated"], 1)
        self.assertEqual(dry_res["unclassified"], ["ATT-9912"])
        put_calls_dry = [c for c in mock_req.call_args_list if c[1].get("method") == "PUT"]
        self.assertEqual(put_calls_dry, [])
        jql_passed = mock_search.call_args[0][0]
        for expected_sid in ("447", "453", "454", "500"):
            self.assertIn(expected_sid, jql_passed)

        # 2. Apply mode writes customfield_10206 only for ATT-9910
        mock_req.reset_mock()
        apply_res = jira_util.backfill_risk_tier_field(dry_run=False, role="coordinator")
        self.assertFalse(apply_res["dry_run"])
        self.assertEqual(len(apply_res["updated"]), 1)
        put_calls = [c for c in mock_req.call_args_list if c[1].get("method") == "PUT"]
        self.assertEqual(len(put_calls), 1)
        self.assertTrue(put_calls[0][0][0].endswith("/rest/api/2/issue/ATT-9910"))
        self.assertEqual(
            put_calls[0][1]["payload"],
            {"fields": {"customfield_10206": {"value": "Tier A (High Risk)"}}},
        )


class TestWeeklyRedditScanPillar(unittest.TestCase):
    """ATT-10061 / REQ-PRO-145 / TST-PRO-144: 7th weekly read-only Reddit community & product-idea scan pillar."""

    @tst("TST-PRO-144.1")
    def test_is_weekly_reddit_scan_overdue_and_subreddit_resolution(self):
        """TST-PRO-144.1 / ATT-10089: 5-day overdue threshold, date/KW filename parsing, README ignore & configurable subreddits."""
        with tempfile.TemporaryDirectory() as tmpdir:
            community_dir = os.path.join(tmpdir, "community")
            ref_now = datetime(2026, 12, 4, 12, 0, 0)  # 2026-KW49

            # 1. Missing directory -> overdue
            self.assertTrue(jira_util.is_weekly_reddit_scan_overdue(community_dir=community_dir, now=ref_now))

            # 2. Only README.md / template_*.md -> still overdue
            os.makedirs(community_dir, exist_ok=True)
            with open(os.path.join(community_dir, "README.md"), "w", encoding="utf-8") as f:
                f.write("# Community Scan\n")
            with open(os.path.join(community_dir, "template_weekly_reddit.md"), "w", encoding="utf-8") as f:
                f.write("| **Date** | 2026-12-03 |\n")
            self.assertTrue(jira_util.is_weekly_reddit_scan_overdue(community_dir=community_dir, now=ref_now))

            # 3. Fresh report 4 days ago (< 5) -> NOT overdue
            report_file = os.path.join(community_dir, "weekly_reddit_2026-KW49.md")
            with open(report_file, "w", encoding="utf-8") as f:
                f.write("# Weekly Reddit Scan\n| **Date** | 2026-11-30 |\n")
            self.assertFalse(jira_util.is_weekly_reddit_scan_overdue(community_dir=community_dir, now=ref_now))

            # 4. Boundary report 5 days ago (>= 5) -> overdue
            with open(report_file, "w", encoding="utf-8") as f:
                f.write("# Weekly Reddit Scan\n| **Date** | 2026-11-29 |\n")
            self.assertTrue(jira_util.is_weekly_reddit_scan_overdue(community_dir=community_dir, now=ref_now))

            # 5. Filename-only KW fallback (no Date header): KW47 ended 2026-11-22 (12d ago) -> overdue; KW49 ends 2026-12-06 -> fresh
            os.remove(report_file)
            kw47_file = os.path.join(community_dir, "weekly_reddit_2026-KW47.md")
            with open(kw47_file, "w", encoding="utf-8") as f:
                f.write("# Weekly Reddit Scan KW47\n")
            self.assertTrue(jira_util.is_weekly_reddit_scan_overdue(community_dir=community_dir, now=ref_now))

            kw49_file = os.path.join(community_dir, "weekly_reddit_2026-KW49.md")
            with open(kw49_file, "w", encoding="utf-8") as f:
                f.write("# Weekly Reddit Scan KW49\n")
            self.assertFalse(jira_util.is_weekly_reddit_scan_overdue(community_dir=community_dir, now=ref_now))

            # 6. Filename YYYY-MM-DD fallback (4 days ago -> NOT overdue; 5 days ago -> overdue)
            os.remove(kw49_file)
            os.remove(kw47_file)
            date_file = os.path.join(community_dir, "weekly_reddit_2026-11-30.md")
            with open(date_file, "w", encoding="utf-8") as f:
                f.write("# Date filename\n")
            self.assertFalse(jira_util.is_weekly_reddit_scan_overdue(community_dir=community_dir, now=ref_now))
            os.remove(date_file)
            overdue_date_file = os.path.join(community_dir, "weekly_reddit_2026-11-29.md")
            with open(overdue_date_file, "w", encoding="utf-8") as f:
                f.write("# Date filename overdue\n")
            self.assertTrue(jira_util.is_weekly_reddit_scan_overdue(community_dir=community_dir, now=ref_now))

        # 7. Subreddit defaults & configuration overrides
        default_subs = jira_util._resolve_weekly_reddit_subreddits()
        for expected_sub in (
            "r/cycling",
            "r/bicycling",
            "r/velo",
            "r/running",
            "r/triathlon",
            "r/strava",
            "r/garmin",
            "r/Polarfitness",
            "r/polar",
            "r/AndroidApps",
            "r/fossdroid",
        ):
            self.assertIn(expected_sub, default_subs)

        custom_subs = jira_util._resolve_weekly_reddit_subreddits(
            ["/r/Polarfitness/", "r/polar", "R/cycling", "/R/Polarfitness", "garmin", "GARMIN", "/R/"]
        )
        self.assertEqual(custom_subs, ["r/Polarfitness", "r/polar", "r/cycling", "r/garmin"])

        with patch.dict(os.environ, {"ATT_WEEKLY_REDDIT_SUBREDDITS": "r/cycling, fossdroid, /r/Polarfitness"}):
            env_subs = jira_util._resolve_weekly_reddit_subreddits()
            self.assertEqual(env_subs, ["r/cycling", "r/fossdroid", "r/Polarfitness"])

    @tst("TST-PRO-144.2")
    @patch("jira_util.create_issue", return_value="ATT-10099")
    @patch("jira_util.paged_jql_search", return_value=[])
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_ensure_weekly_reddit_scan_ticket_creation_dedup_and_force(self, mock_config, mock_search, mock_create):
        """TST-PRO-144.2: Overdue-first short-circuit, ATT-2273/tier-c/rank-top creation, read-only runbook, force & ISO-week dedup."""
        # 1. Fresh (< 6d) -> short-circuits before Jira search
        with patch("jira_util.is_weekly_reddit_scan_overdue", return_value=False):
            self.assertIsNone(jira_util.ensure_weekly_reddit_scan_ticket(role="coordinator", force=False))
            mock_search.assert_not_called()
            mock_create.assert_not_called()

        # 2. Overdue -> creates Verbesserung under Epic ATT-2273 at rank-top with tier-c & read-only spec
        with patch("jira_util.is_weekly_reddit_scan_overdue", return_value=True):
            key1 = jira_util.ensure_weekly_reddit_scan_ticket(role="coordinator")
            self.assertEqual(key1, "ATT-10099")
            mock_create.assert_called_once()
            kw = mock_create.call_args.kwargs
            self.assertEqual(kw["issuetype_id"], "Verbesserung")
            self.assertEqual(kw["parent_key"], "ATT-2273")
            self.assertFalse(kw["add_to_sprint"])
            self.assertTrue(kw["rank_top"])
            self.assertEqual(kw["tier"], "tier-c")
            self.assertIn("tier-c", kw["labels"])
            self.assertIn("weekly-reddit-scan", kw["labels"])
            self.assertEqual(kw["points"], 2.0)

            jql_arg = mock_search.call_args.args[0]
            self.assertIn("parent = ATT-2273", jql_arg)
            self.assertIn('status != "Erledigt" OR summary ~', jql_arg)

            desc = kw["description"]
            for required_token in (
                "r/cycling",
                "r/bicycling",
                "r/velo",
                "r/running",
                "r/triathlon",
                "r/strava",
                "r/garmin",
                "r/Polarfitness",
                "r/polar",
                "r/AndroidApps",
                "r/fossdroid",
                "NEVER post, comment, upvote/downvote, log in",
                "NEVER auto-create product backlog tickets",
                "new.json",
                "top.json?t=week",
                "site:reddit.com",
                "top comments",
                "< 7 days",
                "14 days",
                "docs/engineering/community/weekly_reddit_",
                "Section A",
                "Section B",
                "Subreddit + Title + Date + Direct URL",
                "Reddit Discussion / Topic",
                "App Solution / Highlight",
                "Draft Reply",
                "Source(s)",
                "Codebase-First Gap Check",
                "app/src/main/",
                "What Already Exists",
                "What's Missing",
                "Jira summary comment",
            ):
                self.assertIn(required_token, desc, f"Missing expected token '{required_token}' in ticket description")

            # 3. Meta/implementation ticket under ATT-2273 (like ATT-10061 itself) MUST NOT block recurring creation
            mock_create.reset_mock()
            mock_search.return_value = [
                {
                    "key": "ATT-10061",
                    "fields": {
                        "summary": "Add weekly read-only Reddit community & product-idea scan pillar to ensure-weekly-reviews",
                        "issuetype": {"name": "Feature"},
                        "status": {"name": "Final Review (Human)"},
                        "labels": ["tier-c"],
                    },
                }
            ]
            key_not_blocked = jira_util.ensure_weekly_reddit_scan_ticket(role="coordinator")
            self.assertEqual(key_not_blocked, "ATT-10099")
            mock_create.assert_called_once()

            # 4. Deduplication: open or same-ISO-week recurring ticket returned without duplicate creation
            mock_create.reset_mock()
            mock_search.return_value = [
                {
                    "key": "ATT-10099",
                    "fields": {
                        "summary": "Weekly Read-Only Reddit Community & Product-Idea Scan (2026-KW49)",
                        "issuetype": {"name": "Verbesserung"},
                        "status": {"name": "Zu erledigen"},
                        "labels": ["weekly-reddit-scan"],
                    },
                }
            ]
            key2 = jira_util.ensure_weekly_reddit_scan_ticket(role="coordinator")
            self.assertEqual(key2, "ATT-10099")
            mock_create.assert_not_called()

            # 4b. Canonical summary match deduplicates even without weekly-reddit-scan label
            mock_create.reset_mock()
            mock_search.return_value = [
                {
                    "key": "ATT-10100",
                    "fields": {
                        "summary": "Weekly Read-Only Reddit Community & Product-Idea Scan (2026-KW49)",
                        "issuetype": {"name": "Verbesserung"},
                        "status": {"name": "Zu erledigen"},
                        "labels": [],
                    },
                }
            ]
            key2b = jira_util.ensure_weekly_reddit_scan_ticket(role="coordinator")
            self.assertEqual(key2b, "ATT-10100")
            mock_create.assert_not_called()

        # 5. force=True bypasses fresh local state and creates when Jira has no open/same-week ticket
        mock_search.return_value = []
        mock_create.reset_mock()
        with patch("jira_util.is_weekly_reddit_scan_overdue", return_value=False):
            key3 = jira_util.ensure_weekly_reddit_scan_ticket(role="coordinator", force=True)
            self.assertEqual(key3, "ATT-10099")
            mock_create.assert_called_once()


class TestAtt10095AuditedGeminiOnlyPriorityAndTemplates(unittest.TestCase):
    """ATT-10095: 3-tier get_next_review_subsystem() priority and quota-verified AUDITED_GEMINI_ONLY templates."""

    @tst("TST-PRO-095.2")
    def test_get_next_review_subsystem_three_tier_priority_dates_and_ties(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            matrix_file = os.path.join(tmpdir, "coverage_matrix.md")

            # Tier 1: UNREVIEWED takes precedence over AUDITED_GEMINI_ONLY and AUDITED
            with open(matrix_file, "w", encoding="utf-8") as f:
                f.write(
                    "| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `tracker/` | `app/tracker/` | 2026-10-01 | a1 | Gemini | Claude | `AUDITED` | - |\n"
                    "| `banalservice/` | `app/banalservice/` | 2026-11-15 | b1 | Gemini | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | - |\n"
                    "| `database/` | `app/database/` | - | - | - | - | `UNREVIEWED` | `NEXT` |\n"
                    "| `repositories/` | `app/repositories/` | - | - | - | - | `UNREVIEWED` | - |\n"
                )
            self.assertEqual(
                jira_util.get_next_review_subsystem(matrix_path=matrix_file),
                ("database/", "app/database/", "UNREVIEWED"),
            )

            # Tier 2: Once zero UNREVIEWED rows remain, oldest AUDITED_GEMINI_ONLY beats older AUDITED
            with open(matrix_file, "w", encoding="utf-8") as f:
                f.write(
                    "| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `tracker/` | `app/tracker/` | 2026-09-01 | a1 | Gemini | Claude | `AUDITED` | - |\n"
                    "| `banalservice/` | `app/banalservice/` | 2026-11-28 | b1 | Gemini | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | - |\n"
                    "| `database/` | `app/database/` | 2026-11-12 | c1 | Gemini | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | - |\n"
                    "| `repositories/` | `app/repositories/` | 2026-11-12 | d1 | Gemini | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | - |\n"
                )
            # Tie on 2026-11-12 picks first row in matrix order (database/)
            self.assertEqual(
                jira_util.get_next_review_subsystem(matrix_path=matrix_file),
                ("database/", "app/database/", "AUDITED_GEMINI_ONLY"),
            )

            # Tier 2 with missing/empty/'-' date sorts as oldest (datetime.min)
            with open(matrix_file, "w", encoding="utf-8") as f:
                f.write(
                    "| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `tracker/` | `app/tracker/` | 2026-11-10 | a1 | Gemini | SKIPPED | `AUDITED_GEMINI_ONLY` | - |\n"
                    "| `banalservice/` | `app/banalservice/` |  | b1 | Gemini | SKIPPED | `AUDITED_GEMINI_ONLY` | - |\n"
                    "| `database/` | `app/database/` | - | c1 | Gemini | SKIPPED | `AUDITED_GEMINI_ONLY` | - |\n"
                )
            self.assertEqual(
                jira_util.get_next_review_subsystem(matrix_path=matrix_file),
                ("banalservice/", "app/banalservice/", "AUDITED_GEMINI_ONLY"),
            )

            # Tier 3: Only AUDITED rows -> oldest Last Audited Date (with missing date & tie-break)
            with open(matrix_file, "w", encoding="utf-8") as f:
                f.write(
                    "| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `tracker/` | `app/tracker/` | 2026-11-20 | a1 | Gemini | Claude | `AUDITED` | - |\n"
                    "| `banalservice/` | `app/banalservice/` | 2026-11-05 | b1 | Gemini | Claude | `AUDITED` | - |\n"
                    "| `database/` | `app/database/` | 2026-11-05 | c1 | Gemini | Claude | `AUDITED` | - |\n"
                )
            self.assertEqual(
                jira_util.get_next_review_subsystem(matrix_path=matrix_file),
                ("banalservice/", "app/banalservice/", "AUDITED"),
            )

    @tst("TST-PRO-095.3")
    @patch("jira_util.create_issue", return_value="ATT-10095-CR")
    @patch("jira_util.paged_jql_search", return_value=[])
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_weekly_review_template_documents_quota_exhausted_gemini_only_and_non_simulation(
        self, _mock_cfg, _mock_search, mock_create
    ):
        with patch("jira_util.is_weekly_review_overdue", return_value=True), \
             patch("jira_util.get_next_review_subsystem", return_value=("banalservice/", "app/banalservice/", "AUDITED_GEMINI_ONLY")):
            key = jira_util.ensure_weekly_review_ticket(role="coordinator")
        self.assertEqual(key, "ATT-10095-CR")
        desc = mock_create.call_args.kwargs["description"]
        for expected in (
            "Claude Non-Simulation Protocol",
            "ATT-8426",
            "ATT-10095",
            'swarm(action="models", all=true)',
            "0%",
            "Claude Model: SKIPPED (claude_quota_exhausted)",
            "Status: AUDITED_GEMINI_ONLY",
            "PENDING / EXTERNAL HANDOFF REQUIRED",
        ):
            self.assertIn(expected, desc)

    @tst("TST-PRO-096.3")
    @patch("jira_util.create_issue", return_value="ATT-10095-AS")
    @patch("jira_util.paged_jql_search", return_value=[])
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_weekly_aspice_audit_template_documents_quota_exhausted_gemini_only_and_non_simulation(
        self, _mock_cfg, _mock_search, mock_create
    ):
        with patch("jira_util.is_weekly_aspice_audit_overdue", return_value=True):
            key = jira_util.ensure_weekly_aspice_audit_ticket(role="coordinator")
        self.assertEqual(key, "ATT-10095-AS")
        desc = mock_create.call_args.kwargs["description"]
        for expected in (
            "Claude Non-Simulation Protocol",
            "ATT-8426",
            "ATT-10095",
            'swarm(action="models", all=true)',
            "0%",
            "Claude Model: SKIPPED (claude_quota_exhausted)",
            "Status: AUDITED_GEMINI_ONLY",
            "PENDING / EXTERNAL HANDOFF REQUIRED",
        ):
            self.assertIn(expected, desc)


class TestAtt10094CoverageMatrixConsolidation(unittest.TestCase):
    """ATT-10094: Consolidated coverage matrix slices, multi-path parsing, and S-04 full package coverage."""

    @tst("TST-PRO-095.2")
    def test_parse_consolidated_multi_path_cells(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            matrix_file = os.path.join(tmpdir, "coverage_matrix.md")
            with open(matrix_file, "w", encoding="utf-8") as f:
                f.write(
                    "| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `tracker/` | `app/src/main/java/com/atrainingtracker/trainingtracker/tracker/` | 2026-11-30 | `597e2032` | Gemini 4 Neon High | Claude Sonnet 5.5 High | `AUDITED` | - |\n"
                    "| `exporter, cloud & onlinecommunities` | `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/`, `app/src/main/java/com/atrainingtracker/trainingtracker/cloud/`, `app/src/main/java/com/atrainingtracker/trainingtracker/onlinecommunities/` | - | - | - | - | `UNREVIEWED` | `NEXT` |\n"
                    "| `segments & climbs` | `app/src/main/java/com/atrainingtracker/trainingtracker/segments/`, `app/src/main/java/com/atrainingtracker/trainingtracker/climbs/` | - | - | - | - | `UNREVIEWED` | - |\n"
                )

            domain, target_path, status = jira_util.get_next_review_subsystem(matrix_path=matrix_file)
            self.assertEqual(domain, "exporter, cloud & onlinecommunities")
            self.assertEqual(status, "UNREVIEWED")
            self.assertNotIn("`", target_path)
            self.assertEqual(
                jira_util.parse_coverage_matrix_paths(target_path),
                [
                    "app/src/main/java/com/atrainingtracker/trainingtracker/exporter/",
                    "app/src/main/java/com/atrainingtracker/trainingtracker/cloud/",
                    "app/src/main/java/com/atrainingtracker/trainingtracker/onlinecommunities/",
                ],
            )

            rows = jira_util.parse_coverage_matrix_rows(matrix_path=matrix_file)
            self.assertEqual(len(rows), 3)
            self.assertEqual(
                rows[2]["target_paths"],
                [
                    "app/src/main/java/com/atrainingtracker/trainingtracker/segments/",
                    "app/src/main/java/com/atrainingtracker/trainingtracker/climbs/",
                ],
            )

            with patch("jira_util.is_weekly_review_overdue", return_value=True), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", return_value=[]), \
                 patch("jira_util.create_issue", return_value="ATT-10099") as mock_create, \
                 patch("jira_util.get_next_review_subsystem", return_value=(domain, target_path, status)):
                key = jira_util.ensure_weekly_review_ticket(role="coordinator")
            self.assertEqual(key, "ATT-10099")
            self.assertIn(domain, mock_create.call_args.kwargs["summary"])
            self.assertIn(f"`{domain}` ({target_path})", mock_create.call_args.kwargs["description"])

            # Once the first UNREVIEWED slice rotates to PENDING/AUDITED, exact rotation advances to segments & climbs
            with open(matrix_file, "w", encoding="utf-8") as f:
                f.write(
                    "| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `tracker/` | `app/src/main/java/com/atrainingtracker/trainingtracker/tracker/` | 2026-11-30 | `597e2032` | Gemini 4 Neon High | Claude Sonnet 5.5 High | `AUDITED` | - |\n"
                    "| `exporter, cloud & onlinecommunities` | `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/`, `app/src/main/java/com/atrainingtracker/trainingtracker/cloud/`, `app/src/main/java/com/atrainingtracker/trainingtracker/onlinecommunities/` | 2026-12-06 | `3241b367` | Gemini 4 Neon High | PENDING / EXTERNAL HANDOFF REQUIRED | `PENDING / EXTERNAL HANDOFF REQUIRED` | - |\n"
                    "| `segments & climbs` | `app/src/main/java/com/atrainingtracker/trainingtracker/segments/`, `app/src/main/java/com/atrainingtracker/trainingtracker/climbs/` | - | - | - | - | `UNREVIEWED` | `NEXT` |\n"
                )
            rotated_domain, rotated_path, rotated_status = jira_util.get_next_review_subsystem(matrix_path=matrix_file)
            self.assertEqual(rotated_domain, "segments & climbs")
            self.assertEqual(rotated_status, "UNREVIEWED")
            self.assertEqual(
                jira_util.parse_coverage_matrix_paths(rotated_path),
                [
                    "app/src/main/java/com/atrainingtracker/trainingtracker/segments/",
                    "app/src/main/java/com/atrainingtracker/trainingtracker/climbs/",
                ],
            )

    @tst("TST-PRO-095.2")
    def test_live_coverage_matrix_full_package_coverage_and_no_overlaps(self):
        matrix_path = os.path.join(REPO_ROOT, "docs", "engineering", "code_reviews", "coverage_matrix.md")
        rows = jira_util.parse_coverage_matrix_rows(matrix_path=matrix_path, repo_root=REPO_ROOT)
        self.assertGreaterEqual(len(rows), 15)

        by_domain = {r["domain"]: r for r in rows}
        next_domain, next_path, next_status = jira_util.get_next_review_subsystem(
            matrix_path=matrix_path, repo_root=REPO_ROOT
        )
        self.assertIsInstance(next_domain, str)
        self.assertTrue(next_domain.strip(), "get_next_review_subsystem() returned empty domain")
        self.assertIn(next_domain, by_domain, f"Returned domain {next_domain!r} not present in live matrix")
        self.assertTrue(next_path.strip(), "get_next_review_subsystem() returned empty target_path")
        self.assertNotIn("`", next_path)
        self.assertEqual(next_path, by_domain[next_domain]["target_path"])

        # Priority invariant: UNREVIEWED -> oldest AUDITED_GEMINI_ONLY / PENDING* -> oldest AUDITED
        unreviewed_rows = [r for r in rows if r["status"] == "UNREVIEWED"]
        incomplete_rows = [
            r for r in rows
            if jira_util.is_claude_completion_eligible_status(r["status"])
        ]
        if unreviewed_rows:
            expected_row = unreviewed_rows[0]
        elif incomplete_rows:
            expected_row = min(incomplete_rows, key=lambda r: jira_util._parse_review_date_for_sort(r["last_date"]))
        else:
            audited_rows = [r for r in rows if r["status"] == "AUDITED"] or rows
            expected_row = min(audited_rows, key=lambda r: jira_util._parse_review_date_for_sort(r["last_date"]))
        self.assertEqual(next_domain, expected_row["domain"])
        self.assertEqual(next_status, expected_row["status"])

        for required_domain in (
            "tracker/",
            "banalservice/",
            "database/",
            "repositories/",
            "ui/tracking/",
            "ui/aftermath/",
            "ui/settings/",
            "ui/map/",
            "exporter, cloud & onlinecommunities",
            "segments & climbs",
            "tools/",
            "test/",
        ):
            self.assertIn(required_domain, by_domain, f"Missing matrix row: {required_domain}")

        # Verify structural metadata invariants on all live matrix rows without pinning mutable live state
        for row in rows:
            if row["status"] != "UNREVIEWED":
                self.assertRegex(
                    row["last_date"],
                    r"^\d{4}-\d{2}-\d{2}$",
                    f"Row {row['domain']} missing ISO Last Audited Date: {row['last_date']!r}",
                )
                self.assertRegex(
                    row["last_sha"],
                    r"^[0-9a-fA-F]{7,40}$",
                    f"Row {row['domain']} missing Audited Commit SHA: {row['last_sha']!r}",
                )
                self.assertNotIn(row["gemini_model"], ("", "-"))
                self.assertNotIn(row["claude_model"], ("", "-"))
                if row["status"] == "AUDITED":
                    self.assertFalse(row["claude_model"].startswith("SKIPPED"))
                    self.assertFalse(row["claude_model"].startswith("PENDING"))

        # S-04: Exact non-overlapping ui/ subdirectories
        self.assertEqual(
            by_domain["ui/tracking/"]["target_paths"],
            ["app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/"],
        )
        self.assertEqual(
            by_domain["ui/aftermath/"]["target_paths"],
            ["app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/"],
        )
        self.assertEqual(
            by_domain["ui/settings/"]["target_paths"],
            ["app/src/main/java/com/atrainingtracker/trainingtracker/ui/settings/"],
        )

        # Verify every listed path exists and collect 100% of app/src/main/java/com/atrainingtracker files without overlap
        prod_prefix = "app/src/main/java/com/atrainingtracker/"
        prod_root = os.path.join(REPO_ROOT, prod_prefix.rstrip("/"))
        actual_prod_files = set()
        for dirpath, _, filenames in os.walk(prod_root):
            for fname in filenames:
                if fname.endswith((".kt", ".java")):
                    rel = os.path.relpath(os.path.join(dirpath, fname), REPO_ROOT).replace(os.sep, "/")
                    actual_prod_files.add(rel)

        file_to_domains = {}
        for row in rows:
            self.assertIn(
                row["status"],
                {"AUDITED", "AUDITED_GEMINI_ONLY", "UNREVIEWED", "PENDING / EXTERNAL HANDOFF REQUIRED"},
            )
            self.assertTrue(row["target_paths"], f"Row {row['domain']} has no parsed target_paths")
            for rel_path in row["target_paths"]:
                abs_path = os.path.join(REPO_ROOT, rel_path.rstrip("/"))
                self.assertTrue(
                    os.path.exists(abs_path),
                    f"Matrix path '{rel_path}' in row '{row['domain']}' does not exist on disk",
                )
                if not rel_path.startswith(prod_prefix):
                    continue
                if os.path.isdir(abs_path):
                    for dirpath, _, filenames in os.walk(abs_path):
                        for fname in filenames:
                            if fname.endswith((".kt", ".java")):
                                f_rel = os.path.relpath(os.path.join(dirpath, fname), REPO_ROOT).replace(os.sep, "/")
                                file_to_domains.setdefault(f_rel, []).append(row["domain"])
                elif rel_path.endswith((".kt", ".java")):
                    file_to_domains.setdefault(rel_path, []).append(row["domain"])

        uncovered = sorted(actual_prod_files - set(file_to_domains.keys()))
        overlaps = {f: domains for f, domains in file_to_domains.items() if len(domains) > 1}
        self.assertEqual(uncovered, [], f"Uncovered production files: {uncovered[:10]}")
        self.assertEqual(overlaps, {}, f"Overlapping matrix file coverage: {list(overlaps.items())[:5]}")


class TestWeeklyPoSessionPillar(unittest.TestCase):
    """ATT-10137 / ATT-10163 / REQ-PRO-146 / TST-PRO-145: Unified rolling Wochen Review & Retro + Monday PO decision session routing."""

    def test_is_weekly_po_session_overdue(self):
        """Legacy helper preserved: 5-day default threshold, custom threshold, APPROVED & NOT_PERFORMED, missing/empty/malformed files."""
        from datetime import timezone

        with tempfile.TemporaryDirectory() as tmpdir:
            sessions_path = os.path.join(tmpdir, "po_sessions.jsonl")
            ref_now = datetime(2026, 12, 6, 12, 0, 0, tzinfo=timezone.utc)

            # 1. Missing file -> overdue
            self.assertTrue(jira_util.is_weekly_po_session_overdue(sessions_path=sessions_path, now=ref_now))

            # 2. Empty / whitespace / malformed / non-session status -> overdue
            with open(sessions_path, "w", encoding="utf-8") as f:
                f.write("\n   \nnot-json\n")
                f.write(json.dumps({"iso_week": "2026-KW49", "status": "PENDING", "recorded_at": "2026-12-05T12:00:00Z"}) + "\n")
                f.write(json.dumps({"iso_week": "2026-KW49", "status": "APPROVED", "recorded_at": "unparseable"}) + "\n")
            self.assertTrue(jira_util.is_weekly_po_session_overdue(sessions_path=sessions_path, now=ref_now))

            # 3. APPROVED 4 days ago (< 5) -> NOT overdue
            with open(sessions_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW49", "status": "APPROVED", "recorded_at": "2026-12-02T12:00:00+00:00"}) + "\n")
            self.assertFalse(jira_util.is_weekly_po_session_overdue(sessions_path=sessions_path, now=ref_now))

            # 4. APPROVED 5 days ago (>= 5) -> overdue, while days_threshold=6 returns False
            with open(sessions_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW49", "status": "APPROVED", "recorded_at": "2026-12-01T12:00:00Z"}) + "\n")
            self.assertTrue(jira_util.is_weekly_po_session_overdue(sessions_path=sessions_path, now=ref_now))
            self.assertFalse(
                jira_util.is_weekly_po_session_overdue(sessions_path=sessions_path, days_threshold=6, now=ref_now)
            )

            # 5. NOT_PERFORMED 4 days ago (< 5) -> NOT overdue; 5 days ago -> overdue
            with open(sessions_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW49", "status": "NOT_PERFORMED", "recorded_at": "2026-12-02T13:00:00+01:00"}) + "\n")
            self.assertFalse(jira_util.is_weekly_po_session_overdue(sessions_path=sessions_path, now=ref_now))

            with open(sessions_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW48", "status": "APPROVED", "recorded_at": "2026-11-22T10:19:21+00:00"}) + "\n")
                f.write(json.dumps({"iso_week": "2026-KW49", "status": "NOT_PERFORMED", "recorded_at": "2026-12-01T12:00:00"}) + "\n")
            self.assertTrue(jira_util.is_weekly_po_session_overdue(sessions_path=sessions_path, now=ref_now))

            # 6. Older APPROVED + newer NOT_PERFORMED (< 5d) uses latest timestamp
            with open(sessions_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW48", "status": "APPROVED", "recorded_at": "2026-11-22T10:19:21+00:00"}) + "\n")
                f.write(json.dumps({"iso_week": "2026-KW49", "status": "NOT_PERFORMED", "recorded_at": "2026-12-04T12:00:00+00:00"}) + "\n")
            self.assertFalse(jira_util.is_weekly_po_session_overdue(sessions_path=sessions_path, now=ref_now))

    @tst("TST-PRO-145.1")
    @patch("jira_util.subprocess.run")
    @patch("jira_util.move_issues_to_sprint_guarded")
    @patch("jira_util.assign_issue")
    @patch("jira_util.add_label")
    @patch("jira_util.jira_request")
    @patch("jira_util.create_issue", return_value="ATT-10500")
    @patch("jira_util.paged_jql_search")
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_mon_sun_backlog_retention_and_sunday_nacht_guard(
        self,
        _mock_config,
        mock_search,
        mock_create,
        mock_jira_req,
        mock_add_label,
        mock_assign,
        mock_move_sprint,
        mock_subproc,
    ):
        """TST-PRO-145.1: Unified runbook in Backlog without human-execution Mon-Sun; no premature day-5 Saturday routing; Sunday 03_Nacht active guard."""
        # 1. Creating KW49 Wochen Review & Retro embeds PO session runbook without human-execution in Product Backlog
        mock_search.return_value = []
        created_key = jira_util.ensure_weekly_retro_ticket(role="coordinator", target_week="2026-KW49")
        self.assertEqual(created_key, "ATT-10500")
        kw = mock_create.call_args.kwargs
        self.assertEqual(kw["summary"], "Wochen Review & Retro - 2026-KW49")
        self.assertFalse(kw["add_to_sprint"])
        self.assertNotIn("human-execution", kw["labels"])
        self.assertNotIn("weekly-po-session", kw["labels"])
        self.assertIn("weekly-retro", kw["labels"])
        self.assertIn("po_weekly_session.py generate-digest --week 2026-KW49", kw["description"])
        self.assertIn("po_weekly_session.py record-session --week 2026-KW49", kw["description"])

        mock_create.reset_mock()

        # 2. Saturday 2026-12-05 (KW49, day 5 after Monday): KW49 stays in Backlog (no premature routing, no 2nd ticket)
        mock_search.return_value = [
            {
                "key": "ATT-10500",
                "fields": {
                    "summary": "Wochen Review & Retro - 2026-KW49",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["process", "retro", "weekly-retro"],
                    "assignee": None,
                    "description": kw["description"],
                    "customfield_10020": [],
                },
            }
        ]
        self.assertIsNone(jira_util.ensure_weekly_po_session_ticket(role="coordinator", force=False, now=date(2026, 12, 5)))
        self.assertIsNone(jira_util.ensure_weekly_po_session_ticket(role="coordinator", force=False, now=date(2026, 12, 6)))
        mock_create.assert_not_called()
        mock_add_label.assert_not_called()
        mock_assign.assert_not_called()
        mock_move_sprint.assert_not_called()

        # 3. Monday 2026-12-07 (KW50) at 03:30 while Sunday 2026-12-06_03_Nacht (KW49) is STILL active -> guarded!
        def _active_sunday_nacht(url, method="GET", payload=None, role="coordinator"):
            if url.endswith("/rest/agile/1.0/board"):
                return {"values": [{"id": 1}]}
            if "sprint?state=active" in url:
                return {"values": [{"id": 519, "name": "2026-12-06_03_Nacht", "state": "active"}]}
            return {}

        mock_jira_req.side_effect = _active_sunday_nacht
        self.assertIsNone(jira_util.ensure_weekly_po_session_ticket(role="coordinator", force=False, now=date(2026, 12, 7)))
        mock_create.assert_not_called()
        mock_add_label.assert_not_called()
        mock_move_sprint.assert_not_called()

        # 4. Fail-closed when active sprints API fails (force=False)
        mock_jira_req.side_effect = RuntimeError("transient Jira error")
        self.assertIsNone(jira_util.ensure_weekly_po_session_ticket(role="coordinator", force=False, now=date(2026, 12, 7)))
        mock_move_sprint.assert_not_called()
        mock_subproc.assert_not_called()

    @tst("TST-PRO-145.2")
    @patch("jira_util.subprocess.run")
    @patch("jira_util.update_issue_description")
    @patch("jira_util.move_issues_to_sprint_guarded")
    @patch("jira_util.assign_issue")
    @patch("jira_util.add_label")
    @patch("jira_util.jira_request")
    @patch("jira_util.create_issue")
    @patch("jira_util.paged_jql_search")
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_monday_rollover_routes_completed_prior_week_to_453_idempotently(
        self,
        _mock_config,
        mock_search,
        mock_create,
        mock_jira_req,
        mock_add_label,
        mock_assign,
        mock_move_sprint,
        mock_update_desc,
        mock_subproc,
    ):
        """TST-PRO-145.2: Monday rollover routes KW<prev> to 453 + human with labels & runbook, leaves KW<current> in Backlog, skips redundant mutations, honors --force."""
        def _monday_frueh_active(url, method="GET", payload=None, role="coordinator"):
            if url.endswith("/rest/agile/1.0/board"):
                return {"values": [{"id": 1}]}
            if "sprint?state=active" in url:
                return {"values": [{"id": 520, "name": "2026-12-07_01_Früh", "state": "active"}]}
            return {}

        mock_jira_req.side_effect = _monday_frueh_active
        mock_search.return_value = [
            {
                "key": "ATT-10510",
                "fields": {
                    "summary": "Wochen Review & Retro - 2026-KW50",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["process", "retro", "weekly-retro"],
                    "assignee": None,
                    "description": "po_weekly_session.py generate-digest --week 2026-KW50 record-session",
                    "customfield_10020": [],
                },
            },
            {
                "key": "ATT-10500",
                "fields": {
                    "summary": "Wochen Review & Retro - 2026-KW49",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["process", "retro", "weekly-retro"],
                    "assignee": None,
                    "description": "h2. Rolling Weekly Retrospective (2026-KW49)",
                    "customfield_10020": [],
                },
            },
        ]

        routed = jira_util.ensure_weekly_po_session_ticket(role="coordinator", now=date(2026, 12, 7))
        self.assertEqual(routed, "ATT-10500")
        mock_create.assert_not_called()
        mock_update_desc.assert_called_once()
        self.assertEqual(mock_update_desc.call_args.args[0], "ATT-10500")
        self.assertIn("po_weekly_session.py generate-digest --week 2026-KW49", mock_update_desc.call_args.args[1])
        self.assertEqual(
            [c.args for c in mock_add_label.call_args_list],
            [("ATT-10500", ["weekly-po-session"]), ("ATT-10500", ["human-execution"])],
        )
        mock_assign.assert_called_once_with("ATT-10500", "human", role="coordinator")
        mock_move_sprint.assert_called_once_with(453, ["ATT-10500"], role="coordinator")
        mock_subproc.assert_not_called()

        # Idempotent re-run when ATT-10500 is already in 453 + human + labels + runbook -> 0 mutations
        mock_update_desc.reset_mock()
        mock_add_label.reset_mock()
        mock_assign.reset_mock()
        mock_move_sprint.reset_mock()
        mock_search.return_value = [
            {
                "key": "ATT-10500",
                "fields": {
                    "summary": "Wochen Review & Retro - 2026-KW49",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["process", "retro", "weekly-retro", "weekly-po-session", "human-execution"],
                    "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["human"]},
                    "description": "po_weekly_session.py generate-digest --week 2026-KW49 record-session",
                    "customfield_10020": [{"id": 453, "name": "Bereit für PO Abnahme", "state": "future"}],
                },
            }
        ]
        self.assertEqual(jira_util.ensure_weekly_po_session_ticket(role="coordinator", now=date(2026, 12, 7)), "ATT-10500")
        mock_update_desc.assert_not_called()
        mock_add_label.assert_not_called()
        mock_assign.assert_not_called()
        mock_move_sprint.assert_not_called()

        # force=True bypasses active Sunday 03_Nacht guard for KW49
        def _sunday_nacht_still_active(url, method="GET", payload=None, role="coordinator"):
            if url.endswith("/rest/agile/1.0/board"):
                return {"values": [{"id": 1}]}
            if "sprint?state=active" in url:
                return {"values": [{"id": 519, "name": "2026-12-06_03_Nacht", "state": "active"}]}
            return {}

        mock_jira_req.side_effect = _sunday_nacht_still_active
        mock_search.return_value = [
            {
                "key": "ATT-10500",
                "fields": {
                    "summary": "Wochen Review & Retro - 2026-KW49",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["process", "retro", "weekly-retro"],
                    "assignee": None,
                    "description": "po_weekly_session.py generate-digest --week 2026-KW49 record-session",
                    "customfield_10020": [],
                },
            }
        ]
        self.assertEqual(
            jira_util.ensure_weekly_po_session_ticket(role="coordinator", force=True, now=date(2026, 12, 7)),
            "ATT-10500",
        )
        mock_move_sprint.assert_called_once_with(453, ["ATT-10500"], role="coordinator")
        mock_create.assert_not_called()

    @tst("TST-PRO-145.3")
    def test_pack_sprint_explicitly_skips_weekly_retro_and_weekly_po_session_labels(self):
        """TST-PRO-145.3: pack-sprint skips weekly-retro / weekly-po-session tickets regardless of summary or queue placement."""
        ranked = [
            {
                "key": "ATT-9001",
                "fields": {
                    "issuetype": {"name": "Verbesserung"},
                    "summary": "Custom Weekly Ceremony",
                    "status": {"name": "Zu erledigen"},
                    "parent": {"key": "ATT-232"},
                    "labels": ["weekly-retro", "tier-c"],
                    jira_util.STORY_POINTS_FIELD: 1.0,
                },
            },
            {
                "key": "ATT-9002",
                "fields": {
                    "issuetype": {"name": "Verbesserung"},
                    "summary": "PO Decision Ceremony",
                    "status": {"name": "Zu erledigen"},
                    "parent": {"key": "ATT-232"},
                    "labels": ["weekly-po-session", "tier-c"],
                    jira_util.STORY_POINTS_FIELD: 1.0,
                },
            },
            {
                "key": "ATT-9003",
                "fields": {
                    "issuetype": {"name": "Verbesserung"},
                    "summary": "Normal Product Task",
                    "status": {"name": "Zu erledigen"},
                    "parent": {"key": "ATT-232"},
                    "labels": ["tier-b"],
                    jira_util.STORY_POINTS_FIELD: 2.0,
                },
            },
        ]
        selected = jira_util.select_greedy_bin_pack_tickets(ranked, max_lanes=3, require_tier=True)
        self.assertEqual([i["key"] for i in selected], ["ATT-9003"])

    def test_pack_sprint_selects_operational_kw_retro_review_tickets_like_att_10105(self):
        """ATT-10426: pack-sprint selects operational KWnn + retro-review/retroactive/retro tickets normally."""
        ranked = [
            {
                "key": "ATT-9990",
                "fields": {
                    "issuetype": {"name": "Verbesserung"},
                    "summary": "Wochen Review & Retro - 2026-KW50",
                    "status": {"name": "Zu erledigen"},
                    "parent": {"key": "ATT-232"},
                    "labels": ["weekly-retro", "tier-c"],
                    jira_util.STORY_POINTS_FIELD: 1.0,
                },
            },
            {
                "key": "ATT-10105",
                "fields": {
                    "issuetype": {"name": "Verbesserung"},
                    "summary": (
                        "Harden Stage 6 second-vendor resilience: Opus (M402) fallback before Gemini, "
                        "controlled fallback-reason enum, mandatory provenance fields & KW49 tier-a "
                        "retro-review (Q49-01/Q49-02)"
                    ),
                    "status": {"name": "Zu erledigen"},
                    "parent": {"key": "ATT-232"},
                    "labels": ["claude-audit", "dual-vendor", "process", "qa-sample-2026-kw49", "severity-major", "tier-c"],
                    jira_util.STORY_POINTS_FIELD: 3.0,
                },
            },
            {
                "key": "ATT-10106",
                "fields": {
                    "issuetype": {"name": "Bug"},
                    "summary": "Fix retroactive KW49 export and KW50 retro-review telemetry",
                    "status": {"name": "Zu erledigen"},
                    "parent": {"key": "ATT-123"},
                    "labels": ["severity-major", "tier-c"],
                    jira_util.STORY_POINTS_FIELD: 1.0,
                },
            },
        ]
        selected = jira_util.select_greedy_bin_pack_tickets(ranked, max_lanes=3, require_tier=True)
        self.assertEqual([i["key"] for i in selected], ["ATT-10105", "ATT-10106"])

    @tst("TST-PRO-135.4")
    @patch("jira_util.create_issue", return_value="ATT-10999")
    @patch("jira_util.paged_jql_search", return_value=[])
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://mock.atlassian.net"})
    @patch("jira_util.is_weekly_emulator_sweep_overdue", return_value=True)
    def test_ensure_weekly_emulator_sweep_ticket_includes_c49_11_hygiene_api26_and_bundle_hashing(
        self, _mock_overdue, _mock_cfg, _mock_search, mock_create
    ):
        key = jira_util.ensure_weekly_emulator_sweep_ticket(role="coordinator")
        self.assertEqual(key, "ATT-10999")
        desc = mock_create.call_args.kwargs["description"]
        self.assertIn("check-api26-30", desc)
        self.assertIn("Api26To30PermissionBoundaryMatrixTest", desc)
        self.assertIn(">= 28", desc)
        self.assertIn("--pre-test-hygiene", desc)
        self.assertIn("--android-test-results-dir app/build/outputs/androidTest-results/connected", desc)


class TestATT10186LeanAaaV2Adjustments(unittest.TestCase):
    """ATT-10186: Stage 3 pre-submission architectural self-check & stratified >=5% weekly QA sample."""

    @staticmethod
    def _make_pool(counts):
        tickets = []
        idx = 1000
        for tier, count in counts.items():
            for _ in range(count):
                idx += 1
                tickets.append(
                    {
                        "key": f"ATT-{idx}",
                        "fields": {
                            "summary": f"Ticket {idx} ({tier})",
                            "labels": [tier] if tier != "unlabeled" else [],
                        },
                    }
                )
        return tickets

    def test_stratified_weekly_qa_sample_gte_5_percent_and_all_tiers_represented(self):
        # N=115 (KW49 proportions: 39 tier-a, 50 tier-b, 26 tier-c) -> ceil(0.05 * 115) = 6
        pool_115 = self._make_pool({"tier-a": 39, "tier-b": 50, "tier-c": 26})
        res_115 = jira_util.select_stratified_weekly_qa_sample(pool_115, seed=202649)
        self.assertEqual(res_115["population_size"], 115)
        self.assertEqual(res_115["target_sample_size"], 6)
        self.assertEqual(len(res_115["selected"]), 6)
        self.assertEqual(res_115["allocated_counts"], {"tier-a": 2, "tier-b": 3, "tier-c": 1})
        self.assertGreaterEqual(res_115["allocated_counts"]["tier-c"], 1)

        # N=80 -> ceil(0.05 * 80) = 4, floored up to min_sample=5
        pool_80 = self._make_pool({"tier-a": 40, "tier-b": 25, "tier-c": 15})
        res_80 = jira_util.select_stratified_weekly_qa_sample(pool_80, seed=202649)
        self.assertEqual(res_80["target_sample_size"], 5)
        self.assertEqual(len(res_80["selected"]), 5)
        for tier in ("tier-a", "tier-b", "tier-c"):
            self.assertGreaterEqual(res_80["allocated_counts"][tier], 1)

        # N=100 heavily skewed (90/5/5) -> still guarantees >=1 per non-empty tier
        pool_100 = self._make_pool({"tier-a": 90, "tier-b": 5, "tier-c": 5})
        res_100 = jira_util.select_stratified_weekly_qa_sample(pool_100, seed=42)
        self.assertEqual(res_100["target_sample_size"], 5)
        self.assertEqual(res_100["allocated_counts"], {"tier-a": 3, "tier-b": 1, "tier-c": 1})

    def test_stratified_weekly_qa_sample_seed_reproducibility_and_order_invariance(self):
        pool = self._make_pool({"tier-a": 20, "tier-b": 30, "tier-c": 15})
        # Mix customfield_10206 and flat-dict representations
        pool[0]["fields"]["labels"] = []
        pool[0]["fields"][jira_util.RISK_TIER_FIELD_ID] = {"value": "Tier A (High Risk)"}
        reversed_pool = list(reversed(pool))

        r1 = jira_util.select_stratified_weekly_qa_sample(pool, seed=202649)
        r2 = jira_util.select_stratified_weekly_qa_sample(reversed_pool, seed=202649)
        r3 = jira_util.select_stratified_weekly_qa_sample(pool, seed=202650)

        self.assertEqual(r1["selected_keys"], r2["selected_keys"])
        self.assertEqual(r1["allocated_counts"], r2["allocated_counts"])
        self.assertNotEqual(r1["selected_keys"], r3["selected_keys"])

    def test_stratified_weekly_qa_sample_edge_cases_small_empty_and_single_tier(self):
        empty = jira_util.select_stratified_weekly_qa_sample([], seed=202649)
        self.assertEqual(empty["population_size"], 0)
        self.assertEqual(empty["target_sample_size"], 0)
        self.assertEqual(empty["selected"], [])

        # < 5 tickets across 3 tiers -> selects all N tickets
        small_3 = self._make_pool({"tier-a": 1, "tier-b": 1, "tier-c": 1})
        res_3 = jira_util.select_stratified_weekly_qa_sample(small_3, seed=202649)
        self.assertEqual(res_3["target_sample_size"], 3)
        self.assertEqual(len(res_3["selected"]), 3)
        self.assertEqual(res_3["allocated_counts"], {"tier-a": 1, "tier-b": 1, "tier-c": 1})

        small_4 = self._make_pool({"tier-a": 1, "tier-b": 3})
        res_4 = jira_util.select_stratified_weekly_qa_sample(small_4, seed=202649)
        self.assertEqual(res_4["target_sample_size"], 4)
        self.assertEqual(res_4["allocated_counts"], {"tier-a": 1, "tier-b": 3, "tier-c": 0})

        # Single-tier pool -> draws all 5 from that single tier
        single_c = self._make_pool({"tier-c": 12})
        res_single = jira_util.select_stratified_weekly_qa_sample(single_c, seed=202649)
        self.assertEqual(res_single["target_sample_size"], 5)
        self.assertEqual(res_single["allocated_counts"], {"tier-a": 0, "tier-b": 0, "tier-c": 5})
        self.assertTrue(all(item["tier"] == "tier-c" for item in res_single["selected"]))

    @patch("jira_util.create_issue", return_value="ATT-10950")
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://mock.atlassian.net"})
    @patch("jira_util.is_weekly_qa_sample_overdue", return_value=True)
    def test_ensure_weekly_qa_sample_ticket_brief_embeds_stratified_seed_and_picks(
        self, _mock_overdue, _mock_cfg, mock_create
    ):
        pool_20 = self._make_pool({"tier-a": 6, "tier-b": 8, "tier-c": 6})
        with patch("jira_util.paged_jql_search", side_effect=[[], pool_20]):
            key = jira_util.ensure_weekly_qa_sample_ticket(role="coordinator")

        self.assertEqual(key, "ATT-10950")
        desc = mock_create.call_args.kwargs["description"]
        self.assertIn("max(5, ceil(0.05 * N))", desc)
        self.assertIn("seed=", desc)
        self.assertIn(jira_util.WEEKLY_QA_SAMPLE_ALGORITHM, desc)
        self.assertIn("Population (`N=20`)", desc)
        self.assertIn("`tier-a`=6, `tier-b`=8, `tier-c`=6", desc)
        self.assertIn("`tier-c`", desc)

        # Empty pool fallback still renders visible seed, algorithm, and formula
        mock_create.reset_mock()
        with patch("jira_util.paged_jql_search", side_effect=[[], []]):
            key_empty = jira_util.ensure_weekly_qa_sample_ticket(role="coordinator")
        self.assertEqual(key_empty, "ATT-10950")
        desc_empty = mock_create.call_args.kwargs["description"]
        self.assertIn("max(5, ceil(0.05 * N))", desc_empty)
        self.assertIn("seed=", desc_empty)
        self.assertIn("select_stratified_weekly_qa_sample", desc_empty)

    def test_stage3_skill_and_qa_plan_contracts(self):
        repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
        with open(os.path.join(repo_root, ".agents", "skills", "stage3-impl-plan", "SKILL.md"), encoding="utf-8") as f:
            stage3 = f.read()
        self.assertIn("Pre-Submission Architectural Self-Check", stage3)
        self.assertIn("Invariants", stage3)
        self.assertIn("Concurrency & Dispatcher Ownership", stage3)
        self.assertIn("Failure & Rollback Behavior", stage3)
        self.assertIn("Explicit Test Contract & `@Tst` Linkage", stage3)

        with open(os.path.join(repo_root, "docs", "management", "qa_plan.md"), encoding="utf-8") as f:
            qa_plan = f.read()
        import verify_requirement_governance as vrg

        hdr = vrg.parse_work_product_header(qa_plan)
        self.assertEqual(hdr["document_id"], "DOC-MGT-QA")
        self.assertIn(hdr["status"], ("Approved", "Reviewed"))
        if hdr["status"] == "Approved":
            self.assertTrue(
                vrg._is_human_approver(hdr["approver"]),
                f"DOC-MGT-QA Approved status requires authentic human approver, got {hdr['approver']!r}",
            )
            self.assertIsNotNone(
                vrg.parse_last_approved_baseline(hdr["last_approved_baseline"]),
                f"DOC-MGT-QA missing valid Last-Approved-Baseline: {hdr['last_approved_baseline']!r}",
            )
            self.assertIsNotNone(
                vrg.parse_working_tip_state(hdr["working_tip_state"]),
                f"DOC-MGT-QA missing valid Working-Tip-State: {hdr['working_tip_state']!r}",
            )
        else:
            self.assertEqual(hdr["approver"], "Pending PO Sign-Off")
        self.assertIn("stratified", qa_plan.lower())
        self.assertIn("0.05", qa_plan)
        self.assertIn("tier-c", qa_plan)
        self.assertIn("select_stratified_weekly_qa_sample", qa_plan)


class TestQaRoleSeparationAutoGate(unittest.TestCase):
    """ATT-10243: _is_qa_verdict_comment & _evaluate_qa_role_separation handle auto-gate reports vs Stage 6 verdicts."""

    def test_agent1_auto_gate_plus_agent2_stage6_pass_preserves_four_augen(self):
        agent1_id = jira_util.ROLE_ACCOUNT_IDS["agent1"]
        agent2_id = jira_util.ROLE_ACCOUNT_IDS["agent2"]

        auto_gate_comment = {
            "author": {"accountId": agent1_id, "displayName": "AI Agent 1 (Implementer)"},
            "body": (
                "[Automated comment by AI Agent 1 (Implementer)]\n\n"
                "### Automated Gate Report — ATT-10180 (tier-b) — **PASS**\n"
                "Marker: `[auto-gate:ATT-10180:abc123:PASS]` | Commit: `abc123` | Run UTC: `2026-12-06T22:11:26+00:00`"
            ),
        }
        stage6_comment = {
            "author": {"accountId": agent2_id, "displayName": "Agent 2 (Reviewer)"},
            "body": (
                "[Automated comment by AI Agent 2 (Auditor)]\n\n"
                "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google independent=false fallback=none]\n\n"
                "[FINAL REVIEW (AGENT) — PASS]\n\n"
                "* Evidence & manifest integrity: `[auto-gate:ATT-10180:abc123:PASS]` recorded in Jira."
            ),
        }

        self.assertFalse(jira_util._is_qa_verdict_comment(auto_gate_comment["body"], is_parent=True))
        self.assertTrue(jira_util._is_qa_verdict_comment(stage6_comment["body"], is_parent=True))
        self.assertTrue(jira_util._evaluate_qa_role_separation([], [auto_gate_comment, stage6_comment]))

        # Also works when Stage 6 comment does not cite the auto-gate marker
        bare_stage6_comment = {
            "author": {"accountId": agent2_id, "displayName": "Agent 2 (Reviewer)"},
            "body": "[FINAL REVIEW (AGENT) — PASS]\nReviewed cleanly.",
        }
        self.assertTrue(
            jira_util._evaluate_qa_role_separation(
                [],
                [
                    {"author": {"accountId": agent1_id}, "body": "[auto-gate:ATT-10180:abc123:PASS]"},
                    bare_stage6_comment,
                ],
            )
        )

    def test_agent1_actual_stage6_or_gate_verdict_still_fails_four_augen(self):
        agent1_id = jira_util.ROLE_ACCOUNT_IDS["agent1"]
        agent2_id = jira_util.ROLE_ACCOUNT_IDS["agent2"]

        # agent1 posts [FINAL REVIEW (AGENT) — PASS] alongside agent2 Stage 6 PASS -> MUST FAIL
        agent1_stage6 = {
            "author": {"accountId": agent1_id, "displayName": "AI Agent 1 (Implementer)"},
            "body": "[FINAL REVIEW (AGENT) — PASS]",
        }
        agent2_stage6 = {
            "author": {"accountId": agent2_id, "displayName": "Agent 2 (Reviewer)"},
            "body": "[FINAL REVIEW (AGENT) — PASS]",
        }
        self.assertFalse(jira_util._evaluate_qa_role_separation([], [agent1_stage6, agent2_stage6]))

        # agent1 embedding [auto-gate:...] inside a spoofed Stage 6 verdict MUST still be caught
        agent1_spoofed_stage6 = {
            "author": {"accountId": agent1_id, "displayName": "AI Agent 1 (Implementer)"},
            "body": "[auto-gate:ATT-10180:abc123:PASS]\n\n[FINAL REVIEW (AGENT) — PASS]",
        }
        self.assertTrue(jira_util._is_qa_verdict_comment(agent1_spoofed_stage6["body"], is_parent=True))
        self.assertFalse(jira_util._evaluate_qa_role_separation([], [agent1_spoofed_stage6, agent2_stage6]))

        # agent1 posting a subtask Gate verdict MUST fail even if auto-gate marker is present
        spoofed_subtask = [
            {
                "key": "ATT-10181",
                "fields": {"summary": "[Impl-Plan] Gate 3", "status": {"name": "Erledigt"}},
                "comments": [
                    {
                        "author": {"accountId": agent1_id, "displayName": "AI Agent 1 (Implementer)"},
                        "body": "[auto-gate:ATT-10180:abc123:PASS]\nGATE_VERDICT: PASS",
                    }
                ],
            }
        ]
        self.assertFalse(jira_util._evaluate_qa_role_separation(spoofed_subtask, [agent2_stage6]))

    def test_agent1_auto_gate_without_agent2_verdict_does_not_pass(self):
        agent1_id = jira_util.ROLE_ACCOUNT_IDS["agent1"]
        only_auto_gate = [
            {
                "author": {"accountId": agent1_id, "displayName": "AI Agent 1 (Implementer)"},
                "body": "[auto-gate:ATT-10180:abc123:PASS]",
            }
        ]
        self.assertFalse(jira_util._evaluate_qa_role_separation([], only_auto_gate))

        # Tier C Fast Lane submission + auto-gate by agent1 without agent2 Stage 6 verdict -> MUST FAIL
        tier_c_sub = {
            "author": {"accountId": agent1_id, "displayName": "AI Agent 1 (Implementer)"},
            "body": "*Tier C Fast Lane Submission (ATT-9542)* (tests + Stage 6 Flash review only; zero stage documents):\n\nAll tests PASS.",
        }
        self.assertFalse(jira_util._evaluate_qa_role_separation([], [tier_c_sub, only_auto_gate[0]]))

    def test_parse_and_get_stage6_provenance_prefers_latest_pass(self):
        from unittest.mock import patch

        comments = [
            {
                "body": "[STAGE6-PROVENANCE vendor=google model=gemini-4-flash author_vendor=google independent=false fallback=none]\n\n[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
            },
            {
                "body": "[STAGE6-PROVENANCE vendor=anthropic model=claude-sonnet-5-5-high author_vendor=google independent=true fallback=none]\n\n[FINAL REVIEW (AGENT) — PASS]"
            },
        ]
        parsed = jira_util.parse_stage6_provenance_from_comments(comments)
        self.assertEqual(len(parsed), 2)
        self.assertEqual(parsed[-1]["vendor"], "anthropic")
        self.assertEqual(parsed[-1]["model"], "claude-sonnet-5-5-high")

        mock_cfg = {"JIRA_URL": "https://jira.example.invalid"}
        with patch.object(
            jira_util,
            "jira_request",
            return_value={"fields": {"comment": {"comments": comments}}},
        ):
            prov = jira_util.get_stage6_provenance("ATT-9525", config=mock_cfg)
        self.assertEqual(prov["vendor"], "anthropic")
        self.assertEqual(prov["model"], "claude-sonnet-5-5-high")


class TestWeeklyPlayStoreBetaOptionA(unittest.TestCase):
    """ATT-10162 / REQ-PRO-144 / TST-PRO-143.1: Option A local beta runbook, no premature human-execution, and pack-sprint eligibility."""

    @tst("TST-PRO-143.1")
    @patch("jira_util.create_issue", return_value="ATT-10299")
    @patch("jira_util.paged_jql_search", return_value=[])
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://mock.atlassian.net"})
    def test_weekly_play_store_beta_ticket_omits_human_execution_and_uses_option_a_runbook(
        self,
        mock_config,
        mock_search,
        mock_create,
    ):
        """TST-PRO-143.1: Weekly beta ticket omits human-execution at creation and documents Option A local stage + route-po-action."""
        with patch("jira_util.is_weekly_play_store_beta_overdue", return_value=True):
            key = jira_util.ensure_weekly_play_store_beta_ticket(role="coordinator")
        self.assertEqual(key, "ATT-10299")
        kw = mock_create.call_args.kwargs
        self.assertEqual(kw["parent_key"], "ATT-232")
        self.assertFalse(kw["add_to_sprint"])
        self.assertTrue(kw["rank_top"])
        self.assertEqual(kw["tier"], "tier-a")
        self.assertNotIn("human-execution", kw["labels"])
        self.assertIn("weekly-play-store-beta", kw["labels"])
        self.assertIn("stage-beta-bundle", kw["description"])
        self.assertIn("parallel_sprint_lock.py", kw["description"])
        self.assertIn('Workspace: "share"', kw["description"])
        self.assertIn("route-po-action", kw["description"])
        self.assertIn("453", kw["description"])
        self.assertIn("app-release.aab", kw["description"])
        self.assertIn("mapping.txt", kw["description"])
        self.assertNotIn("gh workflow run android-weekly-beta.yml", kw["description"])

    @tst("TST-PRO-143.1")
    @patch("jira_util.move_issues_to_sprint_guarded")
    @patch("jira_util.get_active_sprint_lane_occupancy", return_value=(set(), 0))
    @patch("jira_util.paged_jql_search")
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://mock.atlassian.net"})
    def test_pack_sprint_pulls_weekly_beta_ticket_from_447_without_human_execution(
        self,
        mock_config,
        mock_search,
        mock_occupancy,
        mock_move_sprint,
    ):
        """TST-PRO-143.1: Once moved to Vom PO Freigegeben (447), pack-sprint pulls weekly beta ticket without human-execution."""
        mock_search.return_value = [
            {
                "key": "ATT-10299",
                "fields": {
                    "summary": "Play Store Open Testing Release (2026-KW50)",
                    "issuetype": {"name": "Verbesserung"},
                    "status": {"name": "Zu erledigen"},
                    "labels": ["process", "release", "weekly-play-store-beta", "weekly-review", "tier-a"],
                    "parent": {"key": "ATT-232"},
                    "customfield_10016": 1.0,
                    "customfield_10206": {"value": "tier-a"},
                },
            }
        ]
        packed = jira_util.pack_sprint_from_po_queue(517, max_lanes=3, role="coordinator")
        self.assertEqual(packed, ["ATT-10299"])
        mock_move_sprint.assert_called_once_with(517, ["ATT-10299"], role="coordinator", source_sprint_id=447)

        # Conversely, if human-execution were prematurely attached, pack-sprint skips it
        mock_move_sprint.reset_mock()
        mock_search.return_value[0]["fields"]["labels"].append("human-execution")
        packed_blocked = jira_util.pack_sprint_from_po_queue(517, max_lanes=3, role="coordinator")
        self.assertEqual(packed_blocked, [])
        mock_move_sprint.assert_not_called()

    @tst("TST-PRO-143.1")
    def test_has_substantive_commits_ignores_ticket_bump_version_code_commit(self):
        """TST-PRO-143.1: _has_substantive_commits_since_tag ignores ATT-<KEY>: bump versionCode commits."""
        git_env = {
            **os.environ,
            "GIT_AUTHOR_NAME": "Test Bot",
            "GIT_AUTHOR_EMAIL": "bot@example.com",
            "GIT_COMMITTER_NAME": "Test Bot",
            "GIT_COMMITTER_EMAIL": "bot@example.com",
        }
        with tempfile.TemporaryDirectory() as tmpdir:
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "build.txt"), "w", encoding="utf-8") as f:
                f.write("275\n")
            subprocess.check_call(["git", "add", "build.txt"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "ATT-10162: init"], cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "tag", "-a", "beta/2026-12-07_02_Spaet", "-m", "tag"], cwd=tmpdir, env=git_env)

            with open(os.path.join(tmpdir, "build.txt"), "w", encoding="utf-8") as f:
                f.write("276\n")
            subprocess.check_call(["git", "add", "build.txt"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            subprocess.check_call(
                ["git", "commit", "-m", "ATT-10162: bump versionCode to 276 for beta/2026-12-07_02_Spaet"],
                cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL,
            )
            self.assertFalse(jira_util._has_substantive_commits_since_tag("beta/2026-12-07_02_Spaet", repo_root=tmpdir))

            with open(os.path.join(tmpdir, "feature.txt"), "w", encoding="utf-8") as f:
                f.write("feature\n")
            subprocess.check_call(["git", "add", "feature.txt"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "ATT-10300: real feature"], cwd=tmpdir, env=git_env, stdout=subprocess.DEVNULL)
            self.assertTrue(jira_util._has_substantive_commits_since_tag("beta/2026-12-07_02_Spaet", repo_root=tmpdir))


class TestAtt10297JiraUtilRegressions(unittest.TestCase):
    """ATT-10297: get_next_review_subsystem PENDING rotation, Agile Sprint Issues pagination/carryover settlement, and Epic upstream exclusion."""

    mock_config = {
        "JIRA_URL": "https://jira.example.com",
        "JIRA_COORDINATOR_USER": "coord@example.com",
        "JIRA_COORDINATOR_TOKEN": "coord-tok",
    }

    @tst("TST-PRO-095.2")
    def test_get_next_review_subsystem_rotates_pending_states_before_audited(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            matrix_file = os.path.join(tmpdir, "coverage_matrix.md")

            # 1. With 0 UNREVIEWED and 0 AUDITED_GEMINI_ONLY, PENDING / EXTERNAL HANDOFF REQUIRED
            # and PENDING* variants MUST rotate before older AUDITED rows (preventing starvation).
            with open(matrix_file, "w", encoding="utf-8") as f:
                f.write(
                    "| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `tracker/` | `app/tracker/` | 2026-11-30 | a1 | Gemini | Claude | `AUDITED` | - |\n"
                    "| `banalservice/` | `app/banalservice/` | 2026-12-05 | b1 | Gemini | Claude | `AUDITED` | - |\n"
                    "| `ui/map/` | `app/ui/map/` | 2026-12-07 | c1 | Gemini | PENDING | `PENDING / EXTERNAL HANDOFF REQUIRED` | - |\n"
                    "| `exporter/` | `app/exporter/` | 2026-12-06 | d1 | Gemini | PENDING | `PENDING / EXTERNAL HANDOFF REQUIRED` | - |\n"
                    "| `tools/` | `tools/` | 2026-12-06 | e1 | Gemini | PENDING | `PENDING_CLAUDE` | - |\n"
                )
            self.assertEqual(
                jira_util.get_next_review_subsystem(matrix_path=matrix_file),
                ("exporter/", "app/exporter/", "PENDING / EXTERNAL HANDOFF REQUIRED"),
            )

            # 2. Mixed AUDITED_GEMINI_ONLY and PENDING*: oldest date across both Tier-2 incomplete states wins
            with open(matrix_file, "w", encoding="utf-8") as f:
                f.write(
                    "| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `tracker/` | `app/tracker/` | 2026-11-01 | a1 | Gemini | Claude | `AUDITED` | - |\n"
                    "| `database/` | `app/database/` | 2026-12-06 | b1 | Gemini | SKIPPED | `AUDITED_GEMINI_ONLY` | - |\n"
                    "| `exporter/` | `app/exporter/` | 2026-12-04 | c1 | Gemini | PENDING | `PENDING` | - |\n"
                )
            self.assertEqual(
                jira_util.get_next_review_subsystem(matrix_path=matrix_file),
                ("exporter/", "app/exporter/", "PENDING"),
            )

            # 3. UNREVIEWED still beats PENDING* and AUDITED_GEMINI_ONLY
            with open(matrix_file, "w", encoding="utf-8") as f:
                f.write(
                    "| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `exporter/` | `app/exporter/` | 2026-12-01 | c1 | Gemini | PENDING | `PENDING / EXTERNAL HANDOFF REQUIRED` | - |\n"
                    "| `routes/` | `app/routes/` | - | - | - | - | `UNREVIEWED` | - |\n"
                )
            self.assertEqual(
                jira_util.get_next_review_subsystem(matrix_path=matrix_file),
                ("routes/", "app/routes/", "UNREVIEWED"),
            )

    def test_get_active_sprint_lane_occupancy_paginates_agile_endpoint_and_carryover_settles(self):
        # Verify multi-page /rest/agile/1.0/sprint/{id}/issue pagination via fetch_all_sprint_issues
        page_1_issues = [
            {
                "key": f"ATT-DONE-{idx}",
                "fields": {
                    "summary": f"Done {idx}",
                    "status": {"name": "Final Review (Human)"},
                    "issuetype": {"name": "Feature"},
                    "parent": {"key": "ATT-68"},
                    "labels": ["tier-c"],
                },
            }
            for idx in range(100)
        ]
        page_2_issues = [
            {
                "key": "ATT-WIP-1",
                "fields": {
                    "summary": "Carried over lane 1",
                    "status": {"name": "Implementation"},
                    "issuetype": {"name": "Bug"},
                    "parent": {"key": "ATT-166"},
                    "labels": ["tier-b"],
                },
            },
            {
                "key": "ATT-WIP-2",
                "fields": {
                    "summary": "Carried over lane 2",
                    "status": {"name": "Test"},
                    "issuetype": {"name": "Verbesserung"},
                    "parent": {"key": "ATT-235"},
                    "labels": ["tier-a"],
                },
            },
        ]

        requested_urls = []

        def fake_req(url, method="GET", payload=None, role="agent1"):
            requested_urls.append((method, url))
            if "/rest/agile/1.0/sprint/530/issue" in url:
                if "startAt=0" in url:
                    return {"total": 102, "issues": page_1_issues}
                if "startAt=100" in url:
                    return {"total": 102, "issues": page_2_issues}
            raise AssertionError(f"Unexpected request: {method} {url}")

        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", side_effect=fake_req):
            active_epics, occupied_lanes = jira_util.get_active_sprint_lane_occupancy(530, role="coordinator")

        self.assertEqual(active_epics, {"ATT-166", "ATT-235"})
        self.assertEqual(occupied_lanes, 2)
        self.assertEqual(len(requested_urls), 2)
        self.assertIn("/rest/agile/1.0/sprint/530/issue", requested_urls[0][1])

        # Verify carryover_wip_to_sprint waits until carried-over keys appear in target sprint endpoint
        # before returning, so immediate pack-sprint sees all occupied lanes.
        dst_poll_calls = {"count": 0}

        def fake_carryover_req(url, method="GET", payload=None, role="agent1"):
            if url.endswith("/rest/agile/1.0/board"):
                return {"values": [{"id": 1}]}
            if "/rest/agile/1.0/sprint/529/issue" in url:
                return {
                    "total": 2,
                    "issues": [
                        {"key": "ATT-WIP-1", "fields": {"summary": "W1", "status": {"name": "Implementation"}, "issuetype": {"name": "Bug", "subtask": False}}},
                        {"key": "ATT-WIP-2", "fields": {"summary": "W2", "status": {"name": "Test"}, "issuetype": {"name": "Feature", "subtask": False}}},
                    ],
                }
            if method == "POST" and url.endswith("/rest/agile/1.0/sprint/530/issue"):
                return {}
            if method == "GET" and "/rest/agile/1.0/sprint/530/issue" in url:
                dst_poll_calls["count"] += 1
                if dst_poll_calls["count"] == 1:
                    return {"total": 0, "issues": []}  # Simulate transient 1s Jira Cloud index lag
                return {"total": 2, "issues": page_2_issues}
            raise AssertionError(f"Unexpected carryover request: {method} {url}")

        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.resolve_sprint_object", side_effect=[{"id": 529, "name": "529"}, {"id": 530, "name": "530"}]), \
             patch("jira_util.jira_request", side_effect=fake_carryover_req), \
             patch("jira_util.time.sleep") as mock_sleep:
            moved = jira_util.carryover_wip_to_sprint("529", "530", role="coordinator")
            self.assertEqual(moved, ["ATT-WIP-1", "ATT-WIP-2"])
            self.assertEqual(dst_poll_calls["count"], 2)
            mock_sleep.assert_called_once()

            # Immediate pack-sprint right after carryover-wip sees occupied=2/3 and pulls only 1 disjoint-Epic ticket
            with patch("jira_util.paged_jql_search", return_value=[
                {"key": "ATT-C1", "fields": {"issuetype": {"name": "Feature"}, "summary": "Collides", "status": {"name": "Zu erledigen"}, "labels": ["tier-b"], "parent": {"key": "ATT-166"}, jira_util.STORY_POINTS_FIELD: 2.0}},
                {"key": "ATT-C2", "fields": {"issuetype": {"name": "Bug"}, "summary": "Disjoint", "status": {"name": "Zu erledigen"}, "labels": ["tier-c"], "parent": {"key": "ATT-232"}, jira_util.STORY_POINTS_FIELD: 2.0}},
            ]), patch("jira_util.move_issues_to_sprint_guarded") as mock_move:
                pulled = jira_util.pack_sprint_from_po_queue(530, max_lanes=3, role="coordinator")
            self.assertEqual(pulled, ["ATT-C2"])
            mock_move.assert_called_once_with(530, ["ATT-C2"], role="coordinator", source_sprint_id=jira_util.PO_RELEASED_QUEUE_SPRINT_ID)

    @patch("jira_util.move_issues_to_sprint_guarded")
    @patch("jira_util.paged_jql_search")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_pack_sprint_upstream_blocker_excludes_parent_epic_and_other_epics(
        self, mock_cfg, mock_req, mock_search, mock_move
    ):
        mock_cfg.return_value = self.mock_config
        issue_lookups = []

        def fake_req(url, method="GET", payload=None, role="agent1"):
            if "/rest/agile/1.0/sprint/" in url:
                return {"total": 0, "issues": []}
            if "/rest/api/2/issue/" in url:
                issue_lookups.append(url)
                if "/rest/api/2/issue/ATT-8190" in url:
                    return {"key": "ATT-8190", "fields": {"status": {"name": "Zu erledigen"}, "issuetype": {"name": "Epic"}}}
                if "/rest/api/2/issue/ATT-9895" in url:
                    return {"key": "ATT-9895", "fields": {"status": {"name": "Implementation"}, "issuetype": {"name": "Feature"}}}
                raise AssertionError(f"Unexpected issue lookup: {url}")
            raise AssertionError(f"Unexpected request: {url}")

        mock_req.side_effect = fake_req

        # ATT-10054 mentions its own open parent Epic ATT-8171 (must NOT be skipped or fetched).
        # ATT-10055 has an issuelinks Blocks reference to ATT-8171 (its parent Epic) + Depends on another open Epic ATT-8190 (resolved as issuetype=Epic -> must NOT be skipped).
        # ATT-8194 has an inline Blocks link with issuetype=Epic (must NOT be skipped).
        # ATT-9904 depends on non-Epic open ticket ATT-9895 (MUST still be skipped).
        mock_search.return_value = [
            {
                "key": "ATT-10054",
                "fields": {
                    "issuetype": {"name": "Feature"},
                    "summary": "Self-epic dependency mention",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["tier-b"],
                    "parent": {"key": "ATT-8171"},
                    "description": "Depends on: ATT-8171",
                    jira_util.STORY_POINTS_FIELD: 2.0,
                },
            },
            {
                "key": "ATT-10055",
                "fields": {
                    "issuetype": {"name": "Verbesserung"},
                    "summary": "Links own parent epic and external epic",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["tier-c"],
                    "parent": {"key": "ATT-232"},
                    "issuelinks": [
                        {
                            "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                            "inwardIssue": {"key": "ATT-232", "fields": {"status": {"name": "Zu erledigen"}}},
                        }
                    ],
                    "description": "Depends on: ATT-8190",
                    jira_util.STORY_POINTS_FIELD: 2.0,
                },
            },
            {
                "key": "ATT-8194",
                "fields": {
                    "issuetype": {"name": "Feature"},
                    "summary": "Inline Epic link",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["tier-b"],
                    "parent": {"key": "ATT-166"},
                    "issuelinks": [
                        {
                            "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                            "inwardIssue": {
                                "key": "ATT-8199",
                                "fields": {"status": {"name": "Zu erledigen"}, "issuetype": {"name": "Epic"}},
                            },
                        }
                    ],
                    jira_util.STORY_POINTS_FIELD: 2.0,
                },
            },
            {
                "key": "ATT-9904",
                "fields": {
                    "issuetype": {"name": "Feature"},
                    "summary": "Real open ticket blocker",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["tier-b"],
                    "parent": {"key": "ATT-68"},
                    "description": "Depends on: ATT-9895",
                    jira_util.STORY_POINTS_FIELD: 2.0,
                },
            },
        ]

        out = io.StringIO()
        with patch("sys.stdout", out):
            keys = jira_util.pack_sprint_from_po_queue(530, max_lanes=4, role="coordinator")

        self.assertEqual(keys, ["ATT-10054", "ATT-10055", "ATT-8194"])
        self.assertIn("Skipping ATT-9904: blocked by unresolved upstream dependency ATT-9895 (Implementation)", out.getvalue())
        self.assertFalse(any("ATT-8171" in u for u in issue_lookups))
        self.assertFalse(any("ATT-232" in u for u in issue_lookups))
        self.assertTrue(any("ATT-8190" in u and "issuetype" in u for u in issue_lookups))
        mock_move.assert_called_once_with(
            530, ["ATT-10054", "ATT-10055", "ATT-8194"], role="coordinator", source_sprint_id=jira_util.PO_RELEASED_QUEUE_SPRINT_ID
        )


class TestAtt10516ClaudeCompletionAndPostHocQueue(unittest.TestCase):
    """ATT-10516 (G50-03 / C50-06 / C50-07): Claude-completion code-review mode and P0-first post-hoc re-review queue drainage."""

    @tst("TST-PRO-095.3")
    def test_claude_completion_mode_ticket_and_prompt_for_audited_gemini_only_and_pending(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            reviews_dir = os.path.join(tmpdir, "docs", "engineering", "code_reviews")
            os.makedirs(reviews_dir, exist_ok=True)
            matrix_file = os.path.join(reviews_dir, "coverage_matrix.md")
            db_report = os.path.join(reviews_dir, "2026-12-05_dual_vendor_code_review_database.md")
            tools_report = os.path.join(reviews_dir, "2026-12-07_dual_vendor_code_review_tools.md")
            for p in (db_report, tools_report):
                with open(p, "w", encoding="utf-8") as fh:
                    fh.write("# Existing Gemini Review\n")

            with open(matrix_file, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `tracker/` | `app/tracker/` | 2026-11-30 | `597e2032` | Gemini 4 Neon High | Claude Sonnet 5.5 High | `AUDITED` | - |\n"
                    "| `database/` | `app/database/` | 2026-12-05 | `8ba2a9ab` | Gemini 4 Neon High | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | `NEXT` |\n"
                    "| `tools/` | `tools/` | 2026-12-07 | `e4c7ce2b` | Gemini 4 Neon High | PENDING / EXTERNAL HANDOFF REQUIRED | `PENDING / EXTERNAL HANDOFF REQUIRED` | - |\n"
                )

            incomplete = jira_util.get_incomplete_claude_review_subsystems(
                matrix_path=matrix_file,
                reviews_dir=reviews_dir,
                repo_root=tmpdir,
            )
            self.assertEqual([r["domain"] for r in incomplete], ["database/", "tools/"])
            self.assertEqual(incomplete[0]["last_sha"], "8ba2a9ab")
            self.assertEqual(incomplete[0]["existing_report"], "docs/engineering/code_reviews/2026-12-05_dual_vendor_code_review_database.md")
            self.assertEqual(incomplete[1]["existing_report"], "docs/engineering/code_reviews/2026-12-07_dual_vendor_code_review_tools.md")

            with patch("jira_util.is_weekly_review_overdue", return_value=True), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", return_value=[]), \
                 patch("jira_util.create_issue", return_value="ATT-10901") as mock_create:
                key = jira_util.ensure_weekly_review_ticket(
                    role="coordinator",
                    matrix_path=matrix_file,
                    reviews_dir=reviews_dir,
                    repo_root=tmpdir,
                )
            self.assertEqual(key, "ATT-10901")
            call_kw = mock_create.call_args.kwargs
            self.assertIn("Claude Completion", call_kw["summary"])
            self.assertIn("database/", call_kw["summary"])
            self.assertIn("claude-completion", call_kw["labels"])
            desc = call_kw["description"]
            self.assertIn("Do NOT re-run Google Gemini Pass A", desc)
            self.assertIn("8ba2a9ab", desc)
            self.assertIn("docs/engineering/code_reviews/2026-12-05_dual_vendor_code_review_database.md", desc)
            self.assertIn("MODEL_PLACEHOLDER_M405", desc)
            self.assertIn("MODEL_PLACEHOLDER_M402", desc)
            self.assertIn("AUDITED_GEMINI_ONLY", desc)

            # PENDING / EXTERNAL HANDOFF REQUIRED also uses Claude-completion mode
            p_sum, p_desc, p_labels = jira_util.build_code_review_ticket_payload(
                target_domain="tools/",
                target_path="tools/",
                target_status="PENDING / EXTERNAL HANDOFF REQUIRED",
                week_label="2026-KW50",
                last_sha="e4c7ce2b",
                last_date="2026-12-07",
                gemini_model="Gemini 4 Neon High",
                existing_report="docs/engineering/code_reviews/2026-12-07_dual_vendor_code_review_tools.md",
            )
            self.assertIn("Claude Completion", p_sum)
            self.assertIn("claude-completion", p_labels)
            self.assertIn("e4c7ce2b", p_desc)
            self.assertIn("Do NOT re-run Google Gemini Pass A", p_desc)
            self.assertIn("2026-12-07_dual_vendor_code_review_tools.md", p_desc)

            # Explicit claude_completion=False preserves standard dual-vendor mode
            std_sum, std_desc, std_labels = jira_util.build_code_review_ticket_payload(
                target_domain="tools/",
                target_path="tools/",
                target_status="PENDING / EXTERNAL HANDOFF REQUIRED",
                week_label="2026-KW50",
                claude_completion=False,
            )
            self.assertNotIn("Claude Completion", std_sum)
            self.assertNotIn("claude-completion", std_labels)
            self.assertIn("Independent blind evaluations by Gemini and Claude", std_desc)

    @tst("TST-PRO-095.3")
    def test_ensure_claude_completion_review_tickets_dedups_open_and_limits(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            reviews_dir = os.path.join(tmpdir, "docs", "engineering", "code_reviews")
            os.makedirs(reviews_dir, exist_ok=True)
            matrix_file = os.path.join(reviews_dir, "coverage_matrix.md")
            with open(matrix_file, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `tracker/` | `app/tracker/` | 2026-11-30 | `597e2032` | Gemini 4 Neon High | Claude Sonnet 5.5 High | `AUDITED` | - |\n"
                    "| `database/` | `app/database/` | 2026-12-05 | `8ba2a9ab` | Gemini 4 Neon High | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | `NEXT` |\n"
                    "| `repositories/` | `app/repositories/` | 2026-12-05 | `d09cf20c` | Gemini 4 Neon High | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | - |\n"
                    "| `tools/` | `tools/` | 2026-12-07 | `e4c7ce2b` | Gemini 4 Neon High | PENDING | `PENDING / EXTERNAL HANDOFF REQUIRED` | - |\n"
                )

            open_jira = [
                {
                    "key": "ATT-10317",
                    "fields": {
                        "summary": "Weekly Dual-Vendor Gemini and Claude Code Review - database/ (2026-KW50)",
                        "status": {"name": "Zu erledigen"},
                        "labels": ["code-review"],
                    },
                }
            ]
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", return_value=open_jira), \
                 patch("jira_util.create_issue", side_effect=["ATT-10910", "ATT-10911"]) as mock_create:
                dry_res = jira_util.ensure_claude_completion_review_tickets(
                    role="coordinator",
                    dry_run=True,
                    matrix_path=matrix_file,
                    reviews_dir=reviews_dir,
                    repo_root=tmpdir,
                )
                self.assertEqual([(r["domain"], r["action"]) for r in dry_res], [
                    ("database/", "existing"),
                    ("repositories/", "dry_run"),
                    ("tools/", "dry_run"),
                ])
                mock_create.assert_not_called()

                created_res = jira_util.ensure_claude_completion_review_tickets(
                    role="coordinator",
                    limit=1,
                    matrix_path=matrix_file,
                    reviews_dir=reviews_dir,
                    repo_root=tmpdir,
                )

            self.assertEqual([(r["domain"], r["action"], r["ticket_key"]) for r in created_res], [
                ("database/", "existing", "ATT-10317"),
                ("repositories/", "created", "ATT-10910"),
            ])
            mock_create.assert_called_once()
            self.assertEqual(mock_create.call_args.kwargs["tier"], "tier-c")
            self.assertIn("repositories/", mock_create.call_args.kwargs["summary"])
            self.assertIn("d09cf20c", mock_create.call_args.kwargs["description"])

    def test_live_coverage_matrix_and_template_align_with_lifecycle_and_claude_completion(self):
        matrix_path = os.path.join(REPO_ROOT, "docs", "engineering", "code_reviews", "coverage_matrix.md")
        tmpl_path = os.path.join(REPO_ROOT, "docs", "engineering", "code_reviews", "template_dual_vendor_code_review.md")
        with open(matrix_path, "r", encoding="utf-8") as fh:
            matrix_text = fh.read()
        with open(tmpl_path, "r", encoding="utf-8") as fh:
            tmpl_text = fh.read()

        self.assertIn("**Status**: Reviewed", matrix_text)
        self.assertIn("AUDITED_GEMINI_ONLY", matrix_text)
        self.assertIn("PENDING*", matrix_text)
        self.assertIn("Gemini cycle complete, Claude 2/19", matrix_text)
        self.assertIn("Claude-Completion Mode", matrix_text)
        self.assertIn("Claude-Completion Mode Protocol", tmpl_text)
        self.assertIn("Do NOT re-run Google Gemini Pass A", tmpl_text)

    @tst("TST-PRO-160.4")
    def test_post_hoc_rereview_queue_p0_first_order_and_completion_contract(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            q_path = os.path.join(tmpdir, "post_hoc_claude_rereview_queue.md")
            with open(q_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Probe | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| P2 | `ATT-9851` | `6d0a4760` | 2026-12-02 | OSM | `anthropic_upstream_outage` | - | `PENDING` |\n"
                    "| P1 | `ATT-9928` | `51a64192` | 2026-12-04 | BLE | `claude_quota_exhausted` | - | `PENDING` |\n"
                    "| P0 | `ATT-9939` | `bd4706c0` | 2026-12-01 | TrackerService | `anthropic_upstream_outage` | - | `PENDING` |\n"
                    "| P0 | `ATT-10193` | `600fe927` | 2026-12-11 | StravaUploader | `anthropic_upstream_outage` | - | `PENDING` |\n"
                )

            ordered = jira_util.get_next_post_hoc_rereview_items(queue_path=q_path)
            self.assertEqual([r["ticket"] for r in ordered], ["ATT-9939", "ATT-10193", "ATT-9928", "ATT-9851"])

            with self.assertRaises(ValueError):
                jira_util.record_post_hoc_rereview_completion(
                    "ATT-9939",
                    conv_id="conv-g1",
                    plan_model="MODEL_PLACEHOLDER_M532",
                    queue_path=q_path,
                )
            with self.assertRaises(ValueError):
                jira_util.record_post_hoc_rereview_completion(
                    "ATT-9939",
                    conv_id="",
                    plan_model="MODEL_PLACEHOLDER_M405",
                    queue_path=q_path,
                )

            res = jira_util.record_post_hoc_rereview_completion(
                "ATT-9939",
                conv_id="claude-conv-123",
                plan_model="MODEL_PLACEHOLDER_M405",
                defects=1,
                followups=["ATT-10999"],
                queue_path=q_path,
            )
            self.assertEqual(res["status"], "COMPLETED")
            self.assertEqual(res["defects"], 1)
            self.assertEqual(res["followups"], ["ATT-10999"])

            remaining = jira_util.get_next_post_hoc_rereview_items(queue_path=q_path)
            self.assertEqual([r["ticket"] for r in remaining], ["ATT-10193", "ATT-9928", "ATT-9851"])

            parsed = jira_util.parse_post_hoc_rereview_queue_rows(queue_path=q_path)
            done_row = next(r for r in parsed if r["ticket"] == "ATT-9939")
            self.assertEqual(done_row["status"], "COMPLETED")
            self.assertEqual(done_row["conv_id"], "claude-conv-123")
            self.assertEqual(done_row["plan_model"], "MODEL_PLACEHOLDER_M405")
            self.assertEqual(done_row["defects"], 1)
            self.assertEqual(done_row["followups"], ["ATT-10999"])

        # Live queue file verification
        live_items = jira_util.get_next_post_hoc_rereview_items()
        self.assertGreaterEqual(len(live_items), 9)
        seen_non_p0 = False
        for item in live_items:
            if item["priority"] != "P0":
                seen_non_p0 = True
            else:
                self.assertFalse(seen_non_p0, "P0 items must strictly precede P1/P2 items")

    @tst("TST-PRO-160.5")
    def test_parse_stage6_provenance_preserves_literal_space_quota_probe_and_extracts_bare_hex(self):
        """ATT-10502 (Q50-02): Parse quota_probe across spaces/embedded '=' up to next key= and normalize bare-hex probe IDs."""
        adf_comment = {
            "body": {
                "type": "doc",
                "version": 1,
                "content": [
                    {
                        "type": "paragraph",
                        "content": [
                            {
                                "type": "text",
                                "text": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high "
                                    "author_vendor=google independent=false fallback=anthropic_upstream_outage "
                                    "quota_probe=Fresh_per-verdict_probes_stalled_at_step_index=0_after_>10m_each: "
                                    "claude-sonnet-5-5-high (M405) conv=a4054600-02e8-4655-b75f-ac6902f9b3b3 "
                                    "(>20m,_0_planner_steps probe_conv_id=e93edd95-4fa3-4633-8282-d892157d033a "
                                    "conv_id=b29ea435-a45b-4fab-b701-42fa8fb86af7 plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                ),
                            }
                        ],
                    }
                ],
            }
        }
        parsed = jira_util.parse_stage6_provenance_from_comments([adf_comment])
        self.assertEqual(len(parsed), 1)
        row = parsed[0]
        self.assertEqual(row["probe_conv_id"], "e93edd95-4fa3-4633-8282-d892157d033a")
        self.assertEqual(row["conv_id"], "b29ea435-a45b-4fab-b701-42fa8fb86af7")
        self.assertEqual(row["plan_model"], "MODEL_PLACEHOLDER_M532")
        self.assertIn("conv=a4054600-02e8-4655-b75f-ac6902f9b3b3", row["quota_probe"])
        self.assertEqual(jira_util.extract_stage6_probe_ids(row), {"a4054600", "e93edd95"})

        # Bare 8-hex *_probe_<hex>, KW50 probe tokens, truncated UUIDs, and unrelated git SHA rejection
        ids = jira_util.extract_stage6_probe_ids(
            {
                "fallback": "anthropic_upstream_outage_probe_2ee9c317",
                "quota_probe": (
                    "claude-sonnet-5-5-high=100%(M405_7b948c13_stalled_258m@step0);"
                    "_claude-opus-5-5-high=100%(M402_9d965cab_stalled_246m@step0,_025bfdb5_stalled_56m@step0);"
                    "_step0_1b9f3a97_37m;_9df38fd0-72b6-4270-b013; git_commit_deadbeef sha=12345678 cafebabe"
                ),
            }
        )
        self.assertEqual(ids, {"2ee9c317", "7b948c13", "9d965cab", "025bfdb5", "1b9f3a97", "9df38fd0"})
        self.assertNotIn("deadbeef", ids)
        self.assertNotIn("12345678", ids)
        self.assertNotIn("cafebabe", ids)


class TestStage6CircuitBreakerAndQuotaFastPath(unittest.TestCase):
    """ATT-10563 (REQ-PRO-160.2/.3/.5): 0%-quota fast-path, 3-min parallel probe & 60-min circuit breaker."""

    VALID_REPORT = (
        "*Pros (Was ist gut/gelungen?)*\nOK.\n\n"
        "*Cons / Auffälligkeiten / Defects Identified*\nKeine kritischen Mängel festgestellt.\n\n"
        "*Würdest du das freigeben? (Freigabe-Empfehlung)*\nJA — Freigabe empfohlen."
    )

    @tst("TST-PRO-160.2")
    def test_rule_3_3_and_stage6_skill_document_fast_path_parallel_probe_and_circuit_breaker(self):
        """ATT-10563 AC1-AC3: Rule 3.3 (v>=1.0.51) & SKILL.md mandate 0%-quota fast-path, 3-min parallel probe, and 60-min circuit breaker."""
        import re as _re

        gov_path = os.path.join(REPO_ROOT, ".agents", "rules", "aspice_governance.md")
        skill_path = os.path.join(REPO_ROOT, ".agents", "skills", "stage6-final-review", "SKILL.md")
        with open(gov_path, "r", encoding="utf-8") as fh:
            gov_text = fh.read()
        with open(skill_path, "r", encoding="utf-8") as fh:
            skill_text = fh.read()

        ver_match = _re.search(r"\*\*Version\*\*:\s*(\d+)\.(\d+)\.(\d+)", gov_text)
        self.assertIsNotNone(ver_match)
        self.assertGreaterEqual(tuple(int(x) for x in ver_match.groups()), (1, 0, 51))

        # Condensed Rule 3.3 retains core fast-path/probe/breaker policy; exact CLI flags live in stage6-final-review/SKILL.md (ATT-10410).
        for tok in ("0%", "0s", "3-minute", "in parallel", "60-minute", "claude_quota_exhausted", "anthropic_upstream_outage"):
            self.assertIn(tok, gov_text.lower() if tok in ("in parallel", "60-minute") else gov_text, "aspice_governance.md")
        for tok in (
            "0%",
            "0s",
            "3-minute",
            "in parallel",
            "60-minute",
            "--circuit-breaker",
            "--probe-ts",
            "claude_quota_exhausted",
            "anthropic_upstream_outage",
        ):
            self.assertIn(tok, skill_text.lower() if tok in ("in parallel", "60-minute") else skill_text, "stage6-final-review/SKILL.md")

    @tst("TST-PRO-160.3")
    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_zero_percent_quota_fast_path_and_60_min_circuit_breaker_guards(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        """ATT-10563 AC1/AC3/AC4: Verify 0%-quota fast-path, probe_ts auto-stamp, <=60m CB validity, and >60m rejection."""
        mock_cfg = {"JIRA_URL": "https://example.atlassian.net"}
        empty_resolver = lambda _cid: {}
        mock_req.return_value = {
            "fields": {
                "summary": "Tier-A circuit breaker test",
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {"comments": []},
                "subtasks": [],
            }
        }

        # 1. 0% quota fast-path: zero probe_conv_id required, immediate fallback accepted
        res_q = jira_util.final_review_verdict(
            "ATT-10563", "PASS", self.VALID_REPORT, config=mock_cfg,
            vendor="google", model="gemini-4-neon-high",
            allow_same_vendor_fallback=True, fallback_reason="claude_quota_exhausted",
            quota_probe="claude-sonnet-5-5-high:0%;claude-opus-5-5-high:0%",
            reviewer_conv_id="conv-neon-q0", plan_model="MODEL_PLACEHOLDER_M532",
            metadata_resolver=empty_resolver,
        )
        self.assertEqual(res_q, "PASS")
        self.assertIn("fallback=claude_quota_exhausted", mock_comment.call_args[0][1])

        # 1b. --circuit-breaker cannot be paired with claude_quota_exhausted
        with self.assertRaises(SystemExit) as cm_cb_q:
            jira_util.final_review_verdict(
                "ATT-10563", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="claude_quota_exhausted",
                quota_probe="sonnet:0%;opus:0%", reviewer_conv_id="conv-neon-q1",
                plan_model="MODEL_PLACEHOLDER_M532", probe_conv_id="aa00bb11-0000-0000-0000-000000000001",
                probe_ts="2026-12-14T22:00:00Z", circuit_breaker=True,
                now_utc="2026-12-14T22:10:00Z", metadata_resolver=empty_resolver,
            )
        self.assertEqual(cm_cb_q.exception.code, 1)

        # 2. Originating outage verdict requires explicit probe_ts + dual Sonnet & Opus probe IDs
        with self.assertRaises(SystemExit) as cm_no_ts:
            jira_util.final_review_verdict(
                "ATT-10563", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet:0steps_3m;opus:0steps_3m",
                reviewer_conv_id="conv-neon-orig",
                sonnet_probe_conv_id="aa112233-0000-0000-0000-000000000001",
                opus_probe_conv_id="bb223344-0000-0000-0000-000000000001",
                plan_model="MODEL_PLACEHOLDER_M532",
                now_utc="2026-12-14T22:00:00Z",
                metadata_resolver=empty_resolver,
            )
        self.assertEqual(cm_no_ts.exception.code, 1)

        mock_comment.reset_mock()
        res_orig = jira_util.final_review_verdict(
            "ATT-10563", "PASS", self.VALID_REPORT, config=mock_cfg,
            vendor="google", model="gemini-4-neon-high",
            allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
            quota_probe="sonnet:0steps_3m;opus:0steps_3m",
            reviewer_conv_id="conv-neon-orig",
            sonnet_probe_conv_id="aa112233-0000-0000-0000-000000000001",
            opus_probe_conv_id="bb223344-0000-0000-0000-000000000001",
            probe_ts="2026-12-14T22:00:00Z",
            plan_model="MODEL_PLACEHOLDER_M532",
            now_utc="2026-12-14T22:03:00Z",
            metadata_resolver=empty_resolver,
        )
        self.assertEqual(res_orig, "PASS")
        self.assertIn("probe_ts=2026-12-14T22:00:00Z", mock_comment.call_args[0][1])
        self.assertIn("sonnet_probe_conv_id=aa112233-0000-0000-0000-000000000001", mock_comment.call_args[0][1])
        self.assertIn("opus_probe_conv_id=bb223344-0000-0000-0000-000000000001", mock_comment.call_args[0][1])

        # 3. Subsequent verdict at exact 60 min (3600s) boundary with --circuit-breaker accepted
        mock_comment.reset_mock()
        res_cb60 = jira_util.final_review_verdict(
            "ATT-10564", "PASS", self.VALID_REPORT, config=mock_cfg,
            vendor="google", model="gemini-4-neon-high",
            allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
            quota_probe="circuit_breaker:ATT-10563@2026-12-14T22:00:00Z",
            reviewer_conv_id="conv-neon-cb60",
            probe_conv_id="aa112233-0000-0000-0000-000000000001",
            opus_probe_conv_id="bb223344-0000-0000-0000-000000000001",
            probe_ts="2026-12-14T22:00:00Z",
            circuit_breaker=True,
            plan_model="MODEL_PLACEHOLDER_M532",
            now_utc="2026-12-14T23:00:00Z",
            metadata_resolver=empty_resolver,
        )
        self.assertEqual(res_cb60, "PASS")
        posted_cb = mock_comment.call_args[0][1]
        self.assertIn("probe_ts=2026-12-14T22:00:00Z", posted_cb)
        self.assertIn("circuit_breaker=true", posted_cb)

        # 4. Expired > 60 min (3601s) circuit-breaker probe rejected
        with self.assertRaises(SystemExit) as cm_exp:
            jira_util.final_review_verdict(
                "ATT-10564", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="circuit_breaker:ATT-10563@2026-12-14T22:00:00Z",
                reviewer_conv_id="conv-neon-cb61",
                probe_conv_id="aa112233-0000-0000-0000-000000000001",
                opus_probe_conv_id="bb223344-0000-0000-0000-000000000001",
                probe_ts="2026-12-14T22:00:00Z",
                circuit_breaker=True,
                plan_model="MODEL_PLACEHOLDER_M532",
                now_utc="2026-12-14T23:00:01Z",
                metadata_resolver=empty_resolver,
            )
        self.assertEqual(cm_exp.exception.code, 1)

        # 5. Same-ticket bounce re-review citing active <=60m circuit-breaker probe passes; without circuit_breaker fails
        mock_req.return_value = {
            "fields": {
                "summary": "Tier-A same-ticket CB bounce",
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {
                    "comments": [
                        {
                            "created": "2026-12-14T22:00:00Z",
                            "body": (
                                "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                "independent=false fallback=anthropic_upstream_outage "
                                "quota_probe=sonnet:0steps_3m;opus:0steps_3m "
                                "probe_conv_id=aa112233-0000-0000-0000-000000000001 "
                                "sonnet_probe_conv_id=aa112233-0000-0000-0000-000000000001 "
                                "opus_probe_conv_id=bb223344-0000-0000-0000-000000000001 "
                                "probe_ts=2026-12-14T22:00:00Z conv_id=conv-b1 plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                                "[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
                            ),
                        }
                    ]
                },
                "subtasks": [],
            }
        }
        with self.assertRaises(SystemExit) as cm_no_cb:
            jira_util.final_review_verdict(
                "ATT-10563", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet:0steps_3m;opus:0steps_3m", reviewer_conv_id="conv-b2",
                probe_conv_id="aa112233-0000-0000-0000-000000000001",
                opus_probe_conv_id="bb223344-0000-0000-0000-000000000001",
                probe_ts="2026-12-14T22:00:00Z",
                plan_model="MODEL_PLACEHOLDER_M532",
                now_utc="2026-12-14T22:30:00Z",
                metadata_resolver=empty_resolver,
            )
        self.assertEqual(cm_no_cb.exception.code, 1)

        res_same_cb = jira_util.final_review_verdict(
            "ATT-10563", "PASS", self.VALID_REPORT, config=mock_cfg,
            vendor="google", model="gemini-4-neon-high",
            allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
            quota_probe="circuit_breaker:ATT-10563@2026-12-14T22:00:00Z",
            reviewer_conv_id="conv-b2",
            probe_conv_id="aa112233-0000-0000-0000-000000000001",
            opus_probe_conv_id="bb223344-0000-0000-0000-000000000001",
            probe_ts="2026-12-14T22:00:00Z",
            circuit_breaker=True,
            plan_model="MODEL_PLACEHOLDER_M532",
            now_utc="2026-12-14T22:30:00Z",
            metadata_resolver=empty_resolver,
        )
        self.assertEqual(res_same_cb, "PASS")

        # 6. Malformed, future, or missing probe_ts with --circuit-breaker rejected
        for bad_ts, now_str in (("not-a-ts", "2026-12-14T22:30:00Z"), ("2026-12-14T22:40:00Z", "2026-12-14T22:30:00Z"), (None, "2026-12-14T22:30:00Z")):
            with self.assertRaises(SystemExit) as cm_bad_ts:
                jira_util.final_review_verdict(
                    "ATT-10564", "PASS", self.VALID_REPORT, config=mock_cfg,
                    vendor="google", model="gemini-4-neon-high",
                    allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                    quota_probe="cb", reviewer_conv_id="conv-bad-ts",
                    probe_conv_id="ff00ee11-0000-0000-0000-000000000001",
                    opus_probe_conv_id="ee00dd22-0000-0000-0000-000000000002",
                    probe_ts=bad_ts, circuit_breaker=True,
                    plan_model="MODEL_PLACEHOLDER_M532",
                    now_utc=now_str, metadata_resolver=empty_resolver,
                )
            self.assertEqual(cm_bad_ts.exception.code, 1)

    @tst("TST-PRO-160.5")
    def test_parse_stage6_provenance_extracts_probe_ts_circuit_breaker_and_comment_created(self):
        """ATT-10563: Provenance parser preserves probe_ts, circuit_breaker, and Jira comment created timestamp."""
        comments = [
            {
                "created": "2026-12-14T22:30:00.000+0000",
                "body": (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=circuit_breaker:ATT-10563@2026-12-14T22:00:00Z "
                    "probe_conv_id=aa112233-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:00:00Z circuit_breaker=true "
                    "conv_id=conv-cb plan_model=MODEL_PLACEHOLDER_M532]"
                ),
            }
        ]
        parsed = jira_util.parse_stage6_provenance_from_comments(comments)
        self.assertEqual(len(parsed), 1)
        self.assertEqual(parsed[0]["probe_ts"], "2026-12-14T22:00:00Z")
        self.assertEqual(parsed[0]["circuit_breaker"], "true")
        self.assertEqual(parsed[0]["comment_created"], "2026-12-14T22:30:00.000+0000")


class TestATT10562ExportTestEvidenceTier2Guard(unittest.TestCase):
    """ATT-10562 / TST-PRO-162.5: Guard export-test-evidence against executing full suites in Fast Merge-Safety Gate mode."""

    _FIXED_NOW_UTC = datetime(2026, 12, 14, 12, 0, 0, tzinfo=timezone.utc)
    _FIXED_NOW_ISO = "2026-12-14T12:00:00Z"

    @classmethod
    def _init_temp_repo_with_daily_baseline(cls, tmpdir, hours_ago=2):
        env = dict(os.environ)
        env["GIT_AUTHOR_NAME"] = "Test"
        env["GIT_AUTHOR_EMAIL"] = "test@example.com"
        env["GIT_COMMITTER_NAME"] = "Test"
        env["GIT_COMMITTER_EMAIL"] = "test@example.com"
        env["ATT_TEST_NOW_UTC"] = cls._FIXED_NOW_ISO
        subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        gen_dt = cls._FIXED_NOW_UTC - timedelta(hours=hours_ago)
        gen_iso = gen_dt.strftime("%Y-%m-%dT%H:%M:%SZ")
        base_tag = "sprint/2026-12-13_02_Spät"
        manifest_dir = os.path.join(tmpdir, "docs", "releases", "sprint_2026-12-13_02_Spät")
        os.makedirs(manifest_dir, exist_ok=True)
        with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as f:
            f.write("# Repo\n")
        subprocess.check_call(["git", "add", "README.md"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
        subprocess.check_call(["git", "commit", "-m", "initial"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
        base_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
        with open(os.path.join(manifest_dir, "manifest.md"), "w", encoding="utf-8") as f:
            f.write(
                f"# Baseline Content Manifest: {base_tag}\n\n"
                f"- **Baseline Tag**: `{base_tag}`\n"
                f"- **Baseline Commit**: `{base_sha}`\n"
                f"- **Generated (UTC)**: `{gen_iso}`\n"
                f"- **Tier-2 Mode**: `Daily Tier-2 Gate`\n"
                f"- **Test Evidence Artifact**: `docs/engineering/test_evidence/sprint_2026-12-13_02_Spät.md`\n"
                f"- **Test Evidence Summary**: PASS (768 passed, 0 failed)\n"
            )
        subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
        subprocess.check_call(["git", "commit", "-m", "chore(baseline): daily manifest"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
        daily_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
        subprocess.check_call(["git", "tag", "-a", base_tag, daily_sha, "-m", "Daily"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
        return env

    @staticmethod
    def _write_junit_fixture(results_dir):
        os.makedirs(results_dir, exist_ok=True)
        with open(os.path.join(results_dir, "TEST-Sample.xml"), "w", encoding="utf-8") as f:
            f.write(
                '<?xml version="1.0" encoding="UTF-8"?>'
                '<testsuite name="Sample" tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                '<testcase name="testA" classname="Sample" time="0.1"/>'
                '</testsuite>'
            )

    @tst("TST-PRO-162.5")
    def test_merge_safety_fast_exit_python_and_cli_no_synthetic_files(self):
        """ATT-10562 AC1/AC2/AC4: --sprint on 01_Früh within 24h of Daily Tier-2 fast-exits 0 with baseline_manager.py --tier2-mode auto and writes 0 files."""
        import contextlib
        with tempfile.TemporaryDirectory() as tmpdir:
            env = self._init_temp_repo_with_daily_baseline(tmpdir, hours_ago=2)
            subprocess.check_call(["git", "checkout", "-b", "sprint/2026-12-14_01_Früh"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            os.makedirs(os.path.join(tmpdir, "app", "src", "main"), exist_ok=True)
            with open(os.path.join(tmpdir, "app", "src", "main", "A.kt"), "w", encoding="utf-8") as f:
                f.write("class A\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "ATT-10562: sample app edit"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            out_dir = os.path.join(tmpdir, "evidence_out")
            results_dir = os.path.join(tmpdir, "results")
            self._write_junit_fixture(results_dir)

            buf = io.StringIO()
            with contextlib.redirect_stdout(buf):
                md_path, json_path, payload = jira_util.export_test_evidence(
                    sprint_arg="2026-12-14_01_Früh",
                    out_dir=out_dir,
                    test_results_dir=results_dir,
                    skip_kover=True,
                    min_tests=1,
                    repo_root=tmpdir,
                    now_utc=self._FIXED_NOW_UTC,
                )
            self.assertIsNone(md_path)
            self.assertIsNone(json_path)
            self.assertTrue(payload["skipped"])
            self.assertEqual(payload["reason"], "merge_safety")
            self.assertEqual(payload["tier2_mode"], "merge-safety")
            self.assertIn("baseline_manager.py --tier2-mode auto", buf.getvalue())
            self.assertFalse(os.path.exists(out_dir), "Must not create synthetic sprint evidence directory on merge-safety fast-exit")

            # CLI subprocess check
            jira_script = os.path.join(TOOLS_DIR, "jira_util.py")
            res = subprocess.run(
                [
                    sys.executable, jira_script, "export-test-evidence",
                    "--sprint", "2026-12-14_01_Früh",
                    "--out-dir", out_dir,
                    "--test-results-dir", results_dir,
                    "--repo-root", tmpdir,
                    "--no-kover", "--min-tests", "1",
                ],
                env=env,
                capture_output=True, text=True, check=False,
            )
            self.assertEqual(res.returncode, 0, res.stderr)
            self.assertIn("baseline_manager.py --tier2-mode auto", res.stdout)
            self.assertIn("merge-safety", res.stdout)
            self.assertFalse(os.path.exists(out_dir))

    @tst("TST-PRO-162.5")
    def test_daily_tier2_and_force_override_execute_normally(self):
        """ATT-10562 AC3/AC4: daily_tier2 (02_Spät) and --force override preserve full export-test-evidence file generation."""
        with tempfile.TemporaryDirectory() as tmpdir:
            env = self._init_temp_repo_with_daily_baseline(tmpdir, hours_ago=2)
            subprocess.check_call(["git", "checkout", "-b", "sprint/2026-12-14_01_Früh"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            out_dir = os.path.join(tmpdir, "evidence_out")
            results_dir = os.path.join(tmpdir, "results")
            self._write_junit_fixture(results_dir)

            # 1. Explicit --force override via CLI on 01_Früh (which would otherwise fast-exit)
            jira_script = os.path.join(TOOLS_DIR, "jira_util.py")
            res_force = subprocess.run(
                [
                    sys.executable, jira_script, "export-test-evidence",
                    "--sprint", "2026-12-14_01_Früh",
                    "--out-dir", out_dir,
                    "--test-results-dir", results_dir,
                    "--repo-root", tmpdir,
                    "--no-kover", "--min-tests", "1", "--force",
                ],
                capture_output=True, text=True, check=False,
            )
            self.assertEqual(res_force.returncode, 0, res_force.stderr)
            self.assertTrue(os.path.isfile(os.path.join(out_dir, "sprint_2026-12-14_01_Früh.md")))
            self.assertTrue(os.path.isfile(os.path.join(out_dir, "sprint_2026-12-14_01_Früh.json")))

            # 2. Daily Tier-2 (02_Spät) executes normally without --force
            md_path, json_path, payload = jira_util.export_test_evidence(
                sprint_arg="2026-12-14_02_Spät",
                out_dir=out_dir,
                test_results_dir=results_dir,
                skip_kover=True,
                min_tests=1,
                repo_root=tmpdir,
            )
            self.assertTrue(os.path.isfile(md_path))
            self.assertTrue(os.path.isfile(json_path))
            self.assertEqual(payload["target"], "sprint_2026-12-14_02_Spät")
            self.assertEqual(payload["unit_tests"]["total"], 1)

    @tst("TST-PRO-162.5")
    def test_release_and_weekly_target_bypass_tier2_mode_check(self):
        """ATT-10562 AC3/AC4: --release and --target weekly_* bypass check_tier2_mode completely."""
        import baseline_manager
        with tempfile.TemporaryDirectory() as tmpdir, tempfile.TemporaryDirectory() as io_dir:
            self._init_temp_repo_with_daily_baseline(tmpdir, hours_ago=2)
            out_dir = os.path.join(io_dir, "evidence_out")
            results_dir = os.path.join(io_dir, "results")
            self._write_junit_fixture(results_dir)

            with patch.object(baseline_manager, "check_tier2_mode", side_effect=AssertionError("Must not be called for release/weekly")) as mock_check:
                md_rel, json_rel, payload_rel = jira_util.export_test_evidence(
                    release_arg="V5.0.0",
                    out_dir=out_dir,
                    test_results_dir=results_dir,
                    skip_kover=True,
                    min_tests=1,
                    preserve_batches=False,
                    repo_root=tmpdir,
                )
                self.assertTrue(os.path.isfile(md_rel))
                self.assertTrue(os.path.isfile(json_rel))
                self.assertEqual(payload_rel["type"], "release")

                md_wk, json_wk, payload_wk = jira_util.export_test_evidence(
                    target_arg="weekly_2026_KW50",
                    out_dir=out_dir,
                    test_results_dir=results_dir,
                    skip_kover=True,
                    min_tests=1,
                    preserve_batches=False,
                    repo_root=tmpdir,
                )
                self.assertTrue(os.path.isfile(md_wk))
                self.assertTrue(os.path.isfile(json_wk))
                self.assertEqual(payload_wk["target"], "weekly_2026_KW50")
                mock_check.assert_not_called()


class TestAtt10560HeldBlockedLaneOccupancy(unittest.TestCase):
    """ATT-10560: Exclude human-assigned and unresolved-Blocks held tickets from occupied_lanes while retaining Epic exclusion."""

    def setUp(self):
        self.mock_config = {"JIRA_URL": "https://jira.example.test"}

    @tst("TST-PRO-097.7")
    def test_human_assigned_held_ticket_excluded_from_occupied_lanes_but_keeps_epic_excluded(self):
        sprint_issues = [
            {
                "key": "ATT-10477",
                "fields": {
                    "summary": "Held waiting for PO approval",
                    "status": {"name": "Final Review (Agent)"},
                    "issuetype": {"name": "Feature"},
                    "parent": {"key": "ATT-8171"},
                    "labels": ["tier-b"],
                    "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["human"], "displayName": "Rainer Blind"},
                    "issuelinks": [],
                },
            },
            {
                "key": "ATT-10478",
                "fields": {
                    "summary": "Held in Implementation assigned by displayName",
                    "status": {"name": "Implementation"},
                    "issuetype": {"name": "Verbesserung"},
                    "parent": {"key": "ATT-68"},
                    "labels": ["tier-c"],
                    "assignee": {"displayName": "human"},
                },
            },
            {
                "key": "ATT-10501",
                "fields": {
                    "summary": "Active agent1 ticket",
                    "status": {"name": "Implementation"},
                    "issuetype": {"name": "Bug"},
                    "parent": {"key": "ATT-166"},
                    "labels": ["tier-b"],
                    "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"], "displayName": "agent1"},
                },
            },
        ]

        requested_urls = []

        def fake_req(url, method="GET", payload=None, role="coordinator"):
            requested_urls.append(url)
            if "/rest/agile/1.0/sprint/568/issue" in url:
                return {"total": len(sprint_issues), "issues": sprint_issues}
            raise AssertionError(f"Unexpected request: {method} {url}")

        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", side_effect=fake_req):
            active_epics, occupied_lanes = jira_util.get_active_sprint_lane_occupancy(568, role="coordinator")

        self.assertEqual(active_epics, {"ATT-8171", "ATT-68", "ATT-166"})
        self.assertEqual(occupied_lanes, 1)
        self.assertTrue(requested_urls)
        self.assertIn("assignee", requested_urls[0])
        self.assertIn("issuelinks", requested_urls[0])

    @tst("TST-PRO-097.7")
    def test_unresolved_blocks_link_excluded_from_occupied_lanes_but_keeps_epic_excluded(self):
        sprint_issues = [
            {
                "key": "ATT-8977",
                "fields": {
                    "summary": "Blocked by open ATT-10521",
                    "status": {"name": "Final Review (Agent)"},
                    "issuetype": {"name": "Feature"},
                    "parent": {"key": "ATT-235"},
                    "labels": ["tier-a"],
                    "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"]},
                    "issuelinks": [
                        {
                            "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                            "inwardIssue": {"key": "ATT-10521", "fields": {"status": {"name": "Final Review (Human)"}}},
                        }
                    ],
                },
            },
            {
                "key": "ATT-8978",
                "fields": {
                    "summary": "Reversed outward is-blocked-by link",
                    "status": {"name": "Implementation"},
                    "issuetype": {"name": "Feature"},
                    "parent": {"key": "ATT-236"},
                    "labels": ["tier-b"],
                    "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"]},
                    "issuelinks": [
                        {
                            "type": {"name": "Blocks", "inward": "blocks", "outward": "is blocked by"},
                            "outwardIssue": {"key": "ATT-10522", "fields": {"status": {"name": "Zu erledigen"}}},
                        }
                    ],
                },
            },
        ]

        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", return_value={"total": len(sprint_issues), "issues": sprint_issues}):
            active_epics, occupied_lanes = jira_util.get_active_sprint_lane_occupancy(569, role="coordinator")

        self.assertEqual(active_epics, {"ATT-235", "ATT-236"})
        self.assertEqual(occupied_lanes, 0)

    @tst("TST-PRO-097.7")
    def test_resolved_blocks_link_and_outward_blocks_count_as_occupied_lanes(self):
        for resolved_status in ("Erledigt", "Done", "Abgebrochen"):
            sprint_issues = [
                {
                    "key": "ATT-9001",
                    "fields": {
                        "summary": f"Blocker is {resolved_status}",
                        "status": {"name": "Implementation"},
                        "issuetype": {"name": "Feature"},
                        "parent": {"key": "ATT-68"},
                        "labels": ["tier-b"],
                        "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"]},
                        "issuelinks": [
                            {
                                "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                                "inwardIssue": {"key": "ATT-8999", "fields": {"status": {"name": resolved_status}}},
                            }
                        ],
                    },
                },
                {
                    "key": "ATT-9002",
                    "fields": {
                        "summary": "Outward blocks (this ticket blocks another) + Relates + Epic link",
                        "status": {"name": "Test"},
                        "issuetype": {"name": "Bug"},
                        "parent": {"key": "ATT-166"},
                        "labels": ["tier-c"],
                        "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"]},
                        "issuelinks": [
                            {
                                "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                                "outwardIssue": {"key": "ATT-9999", "fields": {"status": {"name": "Zu erledigen"}}},
                            },
                            {
                                "type": {"name": "Relates", "inward": "relates to", "outward": "relates to"},
                                "inwardIssue": {"key": "ATT-9888", "fields": {"status": {"name": "Zu erledigen"}}},
                            },
                            {
                                "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                                "inwardIssue": {
                                    "key": "ATT-166",
                                    "fields": {"status": {"name": "Zu erledigen"}, "issuetype": {"name": "Epic"}},
                                },
                            },
                        ],
                    },
                },
            ]

            with patch("jira_util.get_config", return_value=self.mock_config), \
                 patch("jira_util.jira_request", return_value={"total": len(sprint_issues), "issues": sprint_issues}):
                active_epics, occupied_lanes = jira_util.get_active_sprint_lane_occupancy(570, role="coordinator")

            self.assertEqual(active_epics, {"ATT-68", "ATT-166"})
            self.assertEqual(occupied_lanes, 2, msg=f"Failed for resolved blocker status {resolved_status}")

    @tst("TST-PRO-097.7")
    def test_pack_sprint_fills_free_lanes_around_held_tickets_without_same_epic_collision(self):
        sprint_issues = [
            {
                "key": "ATT-10477",
                "fields": {
                    "summary": "Held by human",
                    "status": {"name": "Final Review (Agent)"},
                    "issuetype": {"name": "Feature"},
                    "parent": {"key": "ATT-8171"},
                    "labels": ["tier-b"],
                    "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["human"]},
                },
            },
            {
                "key": "ATT-8977",
                "fields": {
                    "summary": "Held by unresolved blocker",
                    "status": {"name": "Final Review (Agent)"},
                    "issuetype": {"name": "Feature"},
                    "parent": {"key": "ATT-235"},
                    "labels": ["tier-a"],
                    "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"]},
                    "issuelinks": [
                        {
                            "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                            "inwardIssue": {"key": "ATT-10521", "fields": {"status": {"name": "In Bearbeitung"}}},
                        }
                    ],
                },
            },
            {
                "key": "ATT-10550",
                "fields": {
                    "summary": "Active agent lane 1",
                    "status": {"name": "Implementation"},
                    "issuetype": {"name": "Bug"},
                    "parent": {"key": "ATT-68"},
                    "labels": ["tier-c"],
                    "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"]},
                },
            },
        ]

        po_queue = [
            {
                "key": "ATT-C1",
                "fields": {
                    "issuetype": {"name": "Feature"},
                    "summary": "Collides with human-held ATT-8171",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["tier-b"],
                    "parent": {"key": "ATT-8171"},
                    jira_util.STORY_POINTS_FIELD: 2.0,
                },
            },
            {
                "key": "ATT-C2",
                "fields": {
                    "issuetype": {"name": "Feature"},
                    "summary": "Collides with blocker-held ATT-235",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["tier-b"],
                    "parent": {"key": "ATT-235"},
                    jira_util.STORY_POINTS_FIELD: 2.0,
                },
            },
            {
                "key": "ATT-C3",
                "fields": {
                    "issuetype": {"name": "Feature"},
                    "summary": "Collides with active ATT-68",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["tier-b"],
                    "parent": {"key": "ATT-68"},
                    jira_util.STORY_POINTS_FIELD: 2.0,
                },
            },
            {
                "key": "ATT-FREE-1",
                "fields": {
                    "issuetype": {"name": "Verbesserung"},
                    "summary": "Disjoint Epic ATT-232",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["tier-c"],
                    "parent": {"key": "ATT-232"},
                    jira_util.STORY_POINTS_FIELD: 1.0,
                },
            },
            {
                "key": "ATT-FREE-2",
                "fields": {
                    "issuetype": {"name": "Bug"},
                    "summary": "Disjoint Epic ATT-166",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["tier-c"],
                    "parent": {"key": "ATT-166"},
                    jira_util.STORY_POINTS_FIELD: 2.0,
                },
            },
            {
                "key": "ATT-FREE-3",
                "fields": {
                    "issuetype": {"name": "Feature"},
                    "summary": "Extra disjoint Epic beyond 3 lanes",
                    "status": {"name": "Zu erledigen"},
                    "labels": ["tier-b"],
                    "parent": {"key": "ATT-237"},
                    jira_util.STORY_POINTS_FIELD: 3.0,
                },
            },
        ]

        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", return_value={"total": len(sprint_issues), "issues": sprint_issues}), \
             patch("jira_util.paged_jql_search", return_value=po_queue), \
             patch("jira_util.move_issues_to_sprint_guarded") as mock_move:
            pulled = jira_util.pack_sprint_from_po_queue(571, max_lanes=3, role="coordinator")

        self.assertEqual(pulled, ["ATT-FREE-1", "ATT-FREE-2"])
        mock_move.assert_called_once_with(
            571, ["ATT-FREE-1", "ATT-FREE-2"], role="coordinator", source_sprint_id=jira_util.PO_RELEASED_QUEUE_SPRINT_ID
        )

    @tst("TST-PRO-097.7")
    def test_in_sprint_sibling_blocker_still_counts_as_occupied_lanes(self):
        """ATT-10536: In-sprint sibling blocker (e.g. ATT-10745 blocking ATT-10623 & ATT-10720) must not drop active lanes."""
        sprint_issues = [
            {
                "key": "ATT-10745",
                "fields": {
                    "summary": "Sibling blocker already in same sprint",
                    "status": {"name": "Test"},
                    "issuetype": {"name": "Bug"},
                    "parent": {"key": "ATT-235"},
                    "labels": ["tier-b"],
                    "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"]},
                    "issuelinks": [],
                },
            },
            {
                "key": "ATT-10623",
                "fields": {
                    "summary": "Blocked only by in-sprint ATT-10745",
                    "status": {"name": "Test"},
                    "issuetype": {"name": "Bug"},
                    "parent": {"key": "ATT-166"},
                    "labels": ["tier-a"],
                    "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"]},
                    "issuelinks": [
                        {
                            "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                            "inwardIssue": {"key": "ATT-10745", "fields": {"status": {"name": "Test"}}},
                        }
                    ],
                },
            },
            {
                "key": "ATT-10720",
                "fields": {
                    "summary": "Also blocked only by in-sprint ATT-10745 (even after ATT-10745 moves to FR Human)",
                    "status": {"name": "Test"},
                    "issuetype": {"name": "Bug"},
                    "parent": {"key": "ATT-281"},
                    "labels": ["tier-b"],
                    "assignee": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"]},
                    "issuelinks": [
                        {
                            "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                            "inwardIssue": {"key": "ATT-10745", "fields": {"status": {"name": "Final Review (Human)"}}},
                        }
                    ],
                },
            },
        ]

        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", return_value={"total": len(sprint_issues), "issues": sprint_issues}):
            active_epics, occupied_lanes = jira_util.get_active_sprint_lane_occupancy(585, role="coordinator")

        self.assertEqual(active_epics, {"ATT-235", "ATT-166", "ATT-281"})
        self.assertEqual(occupied_lanes, 3)


class TestCheckReleaseAcceptanceSys5Sync(unittest.TestCase):
    """ATT-10792 (Q51-05): REQ-PRO-170.3 / TST-PRO-170.3."""

    @tst("TST-PRO-170.3")
    def test_check_release_acceptance_blocks_sys_verification_record_drift(self):
        """TST-PRO-170.3 / ATT-10792: check_release_acceptance blocks OPEN SYS-VRF rows whose human-execution ticket is Erledigt."""
        with tempfile.TemporaryDirectory() as tmpdir:
            env = {**os.environ, "GIT_AUTHOR_NAME": "Test", "GIT_AUTHOR_EMAIL": "t@e.com", "GIT_COMMITTER_NAME": "Test", "GIT_COMMITTER_EMAIL": "t@e.com"}
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            rel_dir = os.path.join(tmpdir, "docs", "releases", "V5.0.0")
            os.makedirs(rel_dir, exist_ok=True)
            rec_path = os.path.join(rel_dir, "sys_verification_record.md")
            with open(rec_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Test ID | Title | Traced Requirements | Environment | Result | Notes / Artifacts |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `SYS-VRF-001` | Multi-Sensor | `SYSREQ-TRK-001` | E2 | OPEN | Awaiting (`ATT-8423`) |\n"
                    "| `SYS-VRF-005` | Battery | `SYSREQ-TRK-005` | E5 | OPEN | Awaiting (`ATT-8431`) |\n"
                )
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "Release V4.9.41"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "tag", "-a", "V4.9.41", "-m", "V4.9.41"], cwd=tmpdir, env=env)

            with open(os.path.join(tmpdir, "a.txt"), "w", encoding="utf-8") as fh:
                fh.write("ok\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "ATT-9515: Accepted change"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            mock_issues = [
                {"key": "ATT-9515", "fields": {"summary": "Accepted change", "status": {"name": "Erledigt"}, "issuetype": {"name": "Bug"}, "labels": []}},
                {"key": "ATT-8423", "fields": {"summary": "Systemtest SYS-VRF-001", "status": {"name": "Zu erledigen"}, "issuetype": {"name": "Feature"}, "labels": ["human-execution"]}},
                {"key": "ATT-8431", "fields": {"summary": "Systemtest SYS-VRF-005", "status": {"name": "Erledigt"}, "issuetype": {"name": "Feature"}, "labels": ["human-execution"]}},
            ]
            ok_fail, rep_fail = jira_util.check_release_acceptance(
                from_ref="V4.9.41",
                to_ref="HEAD",
                repo_root=tmpdir,
                issue_fetcher=lambda _keys: mock_issues,
                print_output=False,
            )
            self.assertFalse(ok_fail)
            self.assertFalse(rep_fail["sys_verification_sync"]["passed"])
            self.assertEqual([b["key"] for b in rep_fail["blocked_tickets"]], ["ATT-8431"])

            # Once SYS-VRF-005 is updated to PASS, check_release_acceptance passes (SYS-VRF-001 ATT-8423 is Zu erledigen)
            with open(rec_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Test ID | Title | Traced Requirements | Environment | Result | Notes / Artifacts |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| `SYS-VRF-001` | Multi-Sensor | `SYSREQ-TRK-001` | E2 | OPEN | Awaiting (`ATT-8423`) |\n"
                    "| `SYS-VRF-005` | Battery | `SYSREQ-TRK-005` | E5 | PASS | `ATT-8431` PO-attested |\n"
                )
            ok_pass, rep_pass = jira_util.check_release_acceptance(
                from_ref="V4.9.41",
                to_ref="HEAD",
                repo_root=tmpdir,
                issue_fetcher=lambda _keys: mock_issues,
                print_output=False,
            )
            self.assertTrue(ok_pass)
            self.assertTrue(rep_pass["sys_verification_sync"]["passed"])
            self.assertEqual(rep_pass["blocked_tickets"], [])

            # Offline mode with zero commits in range skips Jira sync without error
            ok_off, rep_off = jira_util.check_release_acceptance(
                from_ref="HEAD",
                to_ref="HEAD",
                repo_root=tmpdir,
                print_output=False,
                offline=True,
            )
            self.assertTrue(ok_off)
            self.assertTrue(rep_off["sys_verification_sync"]["passed"])


class TestATT10510ActorAgentApiMetadata(unittest.TestCase):
    """ATT-10510 / Q50-12: Actor agentapi metadata resolution, vendor inference, and Stage 6 non-tier-a defaulting."""

    def test_resolve_actor_agentapi_metadata_placeholders_transcript_and_offline(self):
        # 1. Placeholder resolution from ANTIGRAVITY_CONVERSATION_ID
        meta_neon = jira_util.resolve_actor_agentapi_metadata(
            env={"ANTIGRAVITY_CONVERSATION_ID": "conv-neon-1"},
            metadata_resolver=lambda _cid: {"conv_id": _cid, "plan_model": "MODEL_PLACEHOLDER_M532", "requested_model": None},
            include_transcript=False,
        )
        self.assertEqual(meta_neon["model"], "gemini-4-neon-high")
        self.assertEqual(meta_neon["vendor"], "google")
        self.assertEqual(meta_neon["plan_model"], "MODEL_PLACEHOLDER_M532")

        meta_claude = jira_util.resolve_actor_agentapi_metadata(
            env={"ANTIGRAVITY_SOURCE_METADATA": json.dumps({"conversationId": "conv-claude-1"})},
            metadata_resolver=lambda _cid: {"conv_id": _cid, "plan_model": "MODEL_PLACEHOLDER_M405", "requested_model": None},
            include_transcript=False,
        )
        self.assertEqual(meta_claude["model"], "claude-sonnet-5-5-high")
        self.assertEqual(meta_claude["vendor"], "anthropic")

        # 2. Explicit requestedModel overrides generic placeholder
        meta_req = jira_util.resolve_actor_agentapi_metadata(
            conv_id="conv-flash-req",
            metadata_resolver=lambda _cid: {"conv_id": _cid, "plan_model": "MODEL_PLACEHOLDER_M530", "requested_model": "gemini-3-flash"},
            include_transcript=False,
        )
        self.assertEqual(meta_req["model"], "gemini-3-flash")
        self.assertEqual(meta_req["vendor"], "google")

        # 3. Transcript fallback when agentapi returns no model/placeholder
        with tempfile.TemporaryDirectory() as brain_dir:
            log_dir = os.path.join(brain_dir, "conv-tr-1", ".system_generated", "logs")
            os.makedirs(log_dir, exist_ok=True)
            with open(os.path.join(log_dir, "transcript.jsonl"), "w", encoding="utf-8") as tf:
                tf.write(json.dumps({"type": "PLANNER_RESPONSE", "model": "gemini-4-hydrogen-tiered-high"}) + "\n")
            meta_tr = jira_util.resolve_actor_agentapi_metadata(
                conv_id="conv-tr-1",
                metadata_resolver=lambda _cid: {},
                include_transcript=True,
                brain_dir=brain_dir,
            )
            self.assertEqual(meta_tr["model"], "gemini-4-hydrogen-tiered-high")
            self.assertEqual(meta_tr["vendor"], "google")

        # 4. Offline / missing env returns clean empty metadata without raising
        meta_off = jira_util.resolve_actor_agentapi_metadata(env={}, include_transcript=False)
        self.assertIsNone(meta_off["model"])
        self.assertIsNone(meta_off["vendor"])
        self.assertIsNone(meta_off["conv_id"])

        # 5. Vendor inference edge cases
        self.assertEqual(jira_util.infer_vendor_for_model("claude-opus-5-5-high"), "anthropic")
        self.assertEqual(jira_util.infer_vendor_for_model("gemini-4-flash"), "google")
        self.assertEqual(jira_util.infer_vendor_for_model("MODEL_PLACEHOLDER_M402"), "anthropic")
        self.assertEqual(jira_util.infer_vendor_for_model("human-only"), "human")
        self.assertIsNone(jira_util.infer_vendor_for_model("unspecified"))

    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_final_review_verdict_defaults_non_tier_a_from_agentapi_and_extracts_actor_provenance(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        report = (
            "* *Pros (Was ist gut/gelungen?)*:\n  - Clean.\n"
            "* *Cons / Auffälligkeiten / Defects Identified (Was ist kritisch/unvollständig?)*:\n  - None.\n"
            "* *Würdest du das freigeben? (Freigabe-Empfehlung)*:\n  - JA — Freigabe empfohlen."
        )
        mock_req.return_value = {
            "fields": {
                "summary": "Tier-C tooling fix",
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-c"],
                "comment": {
                    "comments": [
                        {
                            "body": (
                                "*Tier C Fast Lane Submission*\n\n"
                                "[ACTOR-PROVENANCE role=agent1 model=gemini-4-flash vendor=google conv_id=conv-a1 plan_model=MODEL_PLACEHOLDER_M530]"
                            )
                        },
                        {"body": "Marker: `[auto-gate:ATT-10510:1234abcd:PASS]`"},
                    ]
                },
                "subtasks": [],
            }
        }
        with patch.dict(os.environ, {"ANTIGRAVITY_CONVERSATION_ID": "conv-rev-c"}, clear=False):
            res = jira_util.final_review_verdict(
                "ATT-10510",
                "PASS",
                report,
                config={"JIRA_URL": "https://mock.atlassian.net"},
                metadata_resolver=lambda _cid: {"conv_id": _cid, "plan_model": "MODEL_PLACEHOLDER_M530", "requested_model": None},
            )
        self.assertEqual(res, "PASS")
        posted = mock_comment.call_args[0][1]
        self.assertIn("vendor=google", posted)
        self.assertIn("model=gemini-4-flash", posted)
        self.assertIn("author_model=gemini-4-flash", posted)
        self.assertIn("conv_id=conv-rev-c", posted)


class TestAtt10901PackBarrierSupport(unittest.TestCase):
    """ATT-10901 / REQ-PRO-097.8 / TST-PRO-097.8: pack-barrier release-cut boundary enforcement in pack-sprint."""

    mock_config = {"JIRA_URL": "https://mock.atlassian.net"}

    @staticmethod
    def _issue(
        key,
        *,
        status="Zu erledigen",
        epic="ATT-232",
        labels=None,
        sp=2.0,
        itype="Verbesserung",
        issuelinks=None,
        description=None,
    ):
        fields = {
            "summary": f"Ticket {key}",
            "issuetype": {"name": itype},
            "status": {"name": status},
            "labels": list(labels if labels is not None else ["tier-c"]),
            "parent": {"key": epic} if epic else None,
            jira_util.STORY_POINTS_FIELD: sp,
        }
        if issuelinks is not None:
            fields["issuelinks"] = issuelinks
        if description is not None:
            fields["description"] = description
        return {"key": key, "fields": fields}

    @tst("TST-PRO-097.8")
    def test_ac1_higher_ranked_tickets_including_epic_collision_and_blocker_fence_barrier(self):
        """AC1: Any eligible ticket above pack-barrier (selected, Epic-colliding, or upstream-blocked) blocks barrier & lower tickets."""
        # 1a: Higher-ranked tickets exist (1 selected, 1 same-Epic skipped) -> barrier and lower-ranked V5.1.0 skipped
        queue_1a = [
            self._issue("ATT-5001", epic="ATT-68", labels=["tier-b"]),
            self._issue("ATT-5002", epic="ATT-68", labels=["tier-b"]),
            self._issue("ATT-10810", epic="ATT-232", labels=["tier-a", "pack-barrier"], sp=1.0),
            self._issue("ATT-5101", epic="ATT-166", labels=["tier-b"]),
        ]
        out_1a = io.StringIO()
        with patch("sys.stdout", out_1a):
            selected_1a = jira_util.select_greedy_bin_pack_tickets(
                queue_1a, max_lanes=3, require_tier=True, sprint_has_non_ceremony=False
            )
        self.assertEqual([i["key"] for i in selected_1a], ["ATT-5001"])
        self.assertIn("Stopping at pack-barrier ATT-10810", out_1a.getvalue())
        self.assertIn("higher-ranked eligible ticket(s)", out_1a.getvalue())

        # 1b: Higher-ranked ticket is skipped due to Epic collision with active sprint -> barrier still fenced
        queue_1b = [
            self._issue("ATT-5001", epic="ATT-68", labels=["tier-b"]),
            self._issue("ATT-10810", epic="ATT-232", labels=["tier-a", "pack-barrier"], sp=1.0),
            self._issue("ATT-5101", epic="ATT-166", labels=["tier-b"]),
        ]
        out_1b = io.StringIO()
        with patch("sys.stdout", out_1b):
            selected_1b = jira_util.select_greedy_bin_pack_tickets(
                queue_1b,
                max_lanes=3,
                require_tier=True,
                active_epics={"ATT-68"},
                occupied_lanes=1,
                sprint_has_non_ceremony=True,
            )
        self.assertEqual(selected_1b, [])
        self.assertIn("Stopping at pack-barrier ATT-10810", out_1b.getvalue())

        # 1c: Higher-ranked ticket is skipped due to unresolved upstream blocker -> barrier still fenced even on clean sprint
        blocked_link = [
            {
                "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                "inwardIssue": {"key": "ATT-4999", "fields": {"status": {"name": "In Bearbeitung"}}},
            }
        ]
        queue_1c = [
            self._issue("ATT-5003", epic="ATT-68", labels=["tier-b"], issuelinks=blocked_link),
            self._issue("ATT-10810", epic="ATT-232", labels=["tier-a", "pack-barrier"], sp=1.0),
            self._issue("ATT-5101", epic="ATT-166", labels=["tier-b"]),
        ]
        out_1c = io.StringIO()
        with patch("sys.stdout", out_1c):
            selected_1c = jira_util.select_greedy_bin_pack_tickets(
                queue_1c, max_lanes=3, require_tier=True, sprint_has_non_ceremony=False
            )
        self.assertEqual(selected_1c, [])
        self.assertIn("Stopping at pack-barrier ATT-10810", out_1c.getvalue())

        # 1d: Ineligible tickets above barrier (human-execution, >8 SP, Sub-task, weekly-retro) do NOT fence barrier
        queue_1d = [
            self._issue("ATT-HUMAN", epic="ATT-68", labels=["tier-c", "human-execution"]),
            self._issue("ATT-BIG", epic="ATT-166", labels=["tier-a"], sp=13.0),
            self._issue("ATT-SUB", epic="ATT-68", itype="Sub-task", labels=[]),
            self._issue("ATT-RETRO", epic="ATT-232", labels=["weekly-retro"]),
            self._issue("ATT-10810", epic="ATT-232", labels=["tier-a", "pack-barrier"], sp=1.0),
            self._issue("ATT-5101", epic="ATT-166", labels=["tier-b"]),
        ]
        out_1d = io.StringIO()
        with patch("sys.stdout", out_1d):
            selected_1d = jira_util.select_greedy_bin_pack_tickets(
                queue_1d, max_lanes=3, require_tier=True, sprint_has_non_ceremony=False
            )
        self.assertEqual([i["key"] for i in selected_1d], ["ATT-10810"])

    @tst("TST-PRO-097.8")
    def test_ac2_active_sprint_wip_or_final_review_human_blocks_barrier_and_lower(self):
        """AC2: In-flight WIP OR Final Review (Human) non-ceremony tickets in target sprint block barrier & lower tickets."""
        po_queue = [
            self._issue("ATT-10810", epic="ATT-232", labels=["tier-a", "pack-barrier"], sp=1.0),
            self._issue("ATT-5101", epic="ATT-68", labels=["tier-b"]),
            self._issue("ATT-5102", epic="ATT-166", labels=["tier-c"]),
        ]

        for blocking_status in ("Implementation", "Final Review (Human)"):
            sprint_issues = [
                self._issue("ATT-5001", status=blocking_status, epic="ATT-68", labels=["tier-b"]),
            ]
            out = io.StringIO()
            with patch("jira_util.get_config", return_value=self.mock_config), \
                 patch("jira_util.jira_request", return_value={"total": 1, "issues": sprint_issues}), \
                 patch("jira_util.paged_jql_search", return_value=po_queue), \
                 patch("jira_util.move_issues_to_sprint_guarded") as mock_move, \
                 patch("sys.stdout", out):
                pulled = jira_util.pack_sprint_from_po_queue(601, max_lanes=3, role="coordinator")
            self.assertEqual(pulled, [], msg=f"Expected empty pull when sprint has {blocking_status}")
            mock_move.assert_not_called()
            self.assertIn("Stopping at pack-barrier ATT-10810", out.getvalue())
            self.assertIn("target sprint still contains non-ceremony ticket(s)", out.getvalue())

    @tst("TST-PRO-097.8")
    def test_ac3_clean_sprint_and_zero_above_pulls_only_barrier_ticket(self):
        """AC3: Clean sprint (only ceremony/subtask items) + 0 eligible above barrier pulls ONLY the barrier ticket."""
        sprint_issues = [
            self._issue(
                "ATT-9999",
                status="Zu erledigen",
                epic=None,
                labels=[],
                itype="Verbesserung",
            ),
            self._issue("ATT-9998", status="Zu erledigen", epic=None, labels=["weekly-retro"]),
            self._issue("ATT-9997", status="Zu erledigen", epic=None, labels=["weekly-po-session"]),
            self._issue("ATT-9996", status="Implementation", epic=None, labels=[], itype="Sub-task"),
        ]
        sprint_issues[0]["fields"]["summary"] = "Review & Retro - Schicht 2026-12-24_01_Früh"
        po_queue = [
            self._issue("ATT-10810", epic="ATT-232", labels=["tier-a", "pack-barrier"], sp=1.0),
            self._issue("ATT-5101", epic="ATT-68", labels=["tier-b"]),
            self._issue("ATT-5102", epic="ATT-166", labels=["tier-c"]),
        ]
        out = io.StringIO()
        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", return_value={"total": len(sprint_issues), "issues": sprint_issues}), \
             patch("jira_util.paged_jql_search", return_value=po_queue), \
             patch("jira_util.move_issues_to_sprint_guarded") as mock_move, \
             patch("sys.stdout", out):
            pulled = jira_util.pack_sprint_from_po_queue(602, max_lanes=3, role="coordinator")
        self.assertEqual(pulled, ["ATT-10810"])
        mock_move.assert_called_once_with(
            602, ["ATT-10810"], role="coordinator", source_sprint_id=jira_util.PO_RELEASED_QUEUE_SPRINT_ID
        )
        self.assertIn("Pack-barrier ATT-10810: clean cut boundary reached", out.getvalue())

    @tst("TST-PRO-097.8")
    def test_ac4_active_sprint_barrier_lock_blocks_lower_tickets_until_terminal(self):
        """AC4: Non-terminal pack-barrier ticket in target sprint locks pack-sprint to [] with diagnostic."""
        po_queue = [
            self._issue("ATT-5101", epic="ATT-68", labels=["tier-b"]),
            self._issue("ATT-5102", epic="ATT-166", labels=["tier-c"]),
        ]
        for active_status in ("Zu erledigen", "Analysis", "Implementation", "Test", "Final Review (Agent)"):
            sprint_issues = [
                self._issue("ATT-10810", status=active_status, epic="ATT-232", labels=["tier-a", "pack-barrier"]),
            ]
            out = io.StringIO()
            with patch("jira_util.get_config", return_value=self.mock_config), \
                 patch("jira_util.jira_request", return_value={"total": 1, "issues": sprint_issues}), \
                 patch("jira_util.paged_jql_search", return_value=po_queue) as mock_search, \
                 patch("jira_util.move_issues_to_sprint_guarded") as mock_move, \
                 patch("sys.stdout", out):
                pulled = jira_util.pack_sprint_from_po_queue(603, max_lanes=3, role="coordinator")
            self.assertEqual(pulled, [], msg=f"Active barrier in {active_status} must block pack-sprint")
            mock_search.assert_not_called()
            mock_move.assert_not_called()
            self.assertIn("Pack-barrier lock active in sprint 603", out.getvalue())
            self.assertIn("ATT-10810", out.getvalue())

    @tst("TST-PRO-097.8")
    def test_ac5_post_barrier_unlock_resumes_three_lane_jit_pull(self):
        """AC5: Once barrier ticket leaves 447 and target sprint, normal 3-lane JIT pull resumes immediately."""
        sprint_issues = [
            self._issue("ATT-9999", status="Zu erledigen", epic=None, labels=[]),
        ]
        sprint_issues[0]["fields"]["summary"] = "Review & Retro - Schicht 2026-12-24_01_Früh"
        po_queue = [
            self._issue("ATT-5101", epic="ATT-68", labels=["tier-b"]),
            self._issue("ATT-5102", epic="ATT-166", labels=["tier-c"]),
            self._issue("ATT-5103", epic="ATT-235", labels=["tier-a"]),
            self._issue("ATT-5104", epic="ATT-68", labels=["tier-b"]),
        ]
        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", return_value={"total": 1, "issues": sprint_issues}), \
             patch("jira_util.paged_jql_search", return_value=po_queue), \
             patch("jira_util.move_issues_to_sprint_guarded") as mock_move:
            pulled = jira_util.pack_sprint_from_po_queue(604, max_lanes=3, role="coordinator")
        self.assertEqual(pulled, ["ATT-5101", "ATT-5102", "ATT-5103"])
        mock_move.assert_called_once_with(
            604,
            ["ATT-5101", "ATT-5102", "ATT-5103"],
            role="coordinator",
            source_sprint_id=jira_util.PO_RELEASED_QUEUE_SPRINT_ID,
        )


class TestAtt10666ProcessLaneCapAndCl1Cl2Filter(unittest.TestCase):
    """ATT-10666 / REQ-PRO-176 / TST-PRO-176: 1-of-3 process-lane cap, product-empty fallback, and CL1/CL2 pragmatism filter."""

    mock_config = {"JIRA_URL": "https://mock.atlassian.net"}

    @staticmethod
    def _issue(
        key,
        *,
        status="Zu erledigen",
        epic="ATT-232",
        labels=None,
        sp=2.0,
        itype="Verbesserung",
        assignee=None,
        issuelinks=None,
        description=None,
    ):
        fields = {
            "summary": f"Ticket {key}",
            "issuetype": {"name": itype},
            "status": {"name": status},
            "labels": list(labels if labels is not None else ["tier-b"]),
            "parent": {"key": epic} if epic else None,
            jira_util.STORY_POINTS_FIELD: sp,
        }
        if assignee is not None:
            fields["assignee"] = assignee
        if issuelinks is not None:
            fields["issuelinks"] = issuelinks
        if description is not None:
            fields["description"] = description
        return {"key": key, "fields": fields}

    @tst("TST-PRO-176.1")
    def test_process_lane_cap_limits_to_one_of_three_and_reserves_two_product_lanes(self):
        """AC1: 3 top-ranked Process/Governance Epic tickets followed by Android product tickets -> 1 process + 2 product."""
        po_queue = [
            self._issue("ATT-P1", epic="ATT-232", labels=["tier-b"]),
            self._issue("ATT-P2", epic="ATT-10406", labels=["tier-b"]),
            self._issue("ATT-P3", epic="ATT-9494", labels=["tier-c"]),
            self._issue("ATT-A1", epic="ATT-68", labels=["tier-b"]),
            self._issue("ATT-A2", epic="ATT-166", labels=["tier-a"]),
        ]
        out = io.StringIO()
        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", return_value={"total": 0, "issues": []}), \
             patch("jira_util.paged_jql_search", return_value=po_queue), \
             patch("jira_util.move_issues_to_sprint_guarded") as mock_move, \
             patch("sys.stdout", out):
            pulled = jira_util.pack_sprint_from_po_queue(605, max_lanes=3, role="coordinator")
        self.assertEqual(pulled, ["ATT-P1", "ATT-A1", "ATT-A2"])
        mock_move.assert_called_once_with(
            605, ["ATT-P1", "ATT-A1", "ATT-A2"], role="coordinator", source_sprint_id=jira_util.PO_RELEASED_QUEUE_SPRINT_ID
        )
        self.assertIn("Process-lane cap (1/3): deferring ATT-P2 (Epic ATT-10406)", out.getvalue())

    @tst("TST-PRO-176.1")
    def test_active_in_sprint_process_lane_prevents_second_process_lane_across_epics(self):
        """AC1: When 1 process lane is already active in-sprint (ATT-10406), JIT refill skips ATT-6142/ATT-10843 for product Epics."""
        sprint_issues = [
            self._issue("ATT-ACTIVE-PROC", status="Implementation", epic="ATT-10406", labels=["tier-b"]),
        ]
        po_queue = [
            self._issue("ATT-P2", epic="ATT-6142", labels=["tier-c"]),
            self._issue("ATT-P3", epic="ATT-10843", labels=["tier-b"]),
            self._issue("ATT-A1", epic="ATT-68", labels=["tier-b"]),
            self._issue("ATT-A2", epic="ATT-235", labels=["tier-a"]),
        ]
        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", return_value={"total": 1, "issues": sprint_issues}), \
             patch("jira_util.paged_jql_search", return_value=po_queue), \
             patch("jira_util.move_issues_to_sprint_guarded") as mock_move:
            pulled = jira_util.pack_sprint_from_po_queue(606, max_lanes=3, role="coordinator")
        self.assertEqual(pulled, ["ATT-A1", "ATT-A2"])
        mock_move.assert_called_once_with(
            606, ["ATT-A1", "ATT-A2"], role="coordinator", source_sprint_id=jira_util.PO_RELEASED_QUEUE_SPRINT_ID
        )

    @tst("TST-PRO-176.1")
    def test_terminal_and_human_held_process_tickets_do_not_consume_active_process_cap(self):
        """Terminal or human-held process tickets in sprint do not starve the 1 active process lane."""
        sprint_issues = [
            self._issue("ATT-DONE-PROC", status="Final Review (Human)", epic="ATT-8138", labels=["tier-c"]),
            self._issue(
                "ATT-HELD-PROC",
                status="Final Review (Agent)",
                epic="ATT-9494",
                labels=["tier-b"],
                assignee={"accountId": jira_util.ROLE_ACCOUNT_IDS["human"]},
            ),
        ]
        po_queue = [
            self._issue("ATT-P1", epic="ATT-232", labels=["tier-b"]),
            self._issue("ATT-P2", epic="ATT-10406", labels=["tier-b"]),
            self._issue("ATT-A1", epic="ATT-68", labels=["tier-b"]),
            self._issue("ATT-A2", epic="ATT-166", labels=["tier-b"]),
        ]
        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", return_value={"total": 2, "issues": sprint_issues}), \
             patch("jira_util.paged_jql_search", return_value=po_queue), \
             patch("jira_util.move_issues_to_sprint_guarded"):
            pulled = jira_util.pack_sprint_from_po_queue(607, max_lanes=3, role="coordinator")
        self.assertEqual(pulled, ["ATT-P1", "ATT-A1", "ATT-A2"])

    @tst("TST-PRO-176.2")
    def test_fallback_fills_open_lanes_when_zero_eligible_product_tickets_exist(self):
        """AC2: Zero eligible product tickets in 447 -> fallback fills open lanes with process tickets and logs explicitly."""
        blocked_link = [
            {
                "type": {"name": "Blocks", "inward": "is blocked by", "outward": "blocks"},
                "inwardIssue": {"key": "ATT-9991", "fields": {"status": {"name": "In Bearbeitung"}}},
            }
        ]
        po_queue = [
            self._issue("ATT-P1", epic="ATT-232", labels=["tier-b"]),
            self._issue("ATT-P2", epic="ATT-10406", labels=["tier-b"]),
            self._issue("ATT-P3", epic="ATT-9494", labels=["tier-c"]),
            # Ineligible product tickets must NOT prevent fallback:
            self._issue("ATT-A-HUMAN", epic="ATT-68", labels=["tier-b", "human-execution"]),
            self._issue("ATT-A-BIG", epic="ATT-166", labels=["tier-a"], sp=13.0),
            self._issue("ATT-A-BLOCKED", epic="ATT-235", labels=["tier-b"], issuelinks=blocked_link),
        ]
        out = io.StringIO()
        with patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.jira_request", return_value={"total": 0, "issues": []}), \
             patch("jira_util.paged_jql_search", return_value=po_queue), \
             patch("jira_util.move_issues_to_sprint_guarded") as mock_move, \
             patch("sys.stdout", out):
            pulled = jira_util.pack_sprint_from_po_queue(608, max_lanes=3, role="coordinator")
        self.assertEqual(pulled, ["ATT-P1", "ATT-P2", "ATT-P3"])
        mock_move.assert_called_once_with(
            608, ["ATT-P1", "ATT-P2", "ATT-P3"], role="coordinator", source_sprint_id=jira_util.PO_RELEASED_QUEUE_SPRINT_ID
        )
        self.assertIn("Process-lane cap fallback: 0 eligible product tickets remain", out.getvalue())
        self.assertIn("ATT-P2, ATT-P3", out.getvalue())

    @tst("TST-PRO-176.2")
    def test_fallback_preserves_pack_barrier_and_cli_override(self):
        """AC2: Fallback never crosses pack-barrier to reach lower product tickets, and CLI --process-epics/--max-process-lanes wire through."""
        po_queue = [
            self._issue("ATT-P1", epic="ATT-232", labels=["tier-b"]),
            self._issue("ATT-P2", epic="ATT-10406", labels=["tier-b"]),
            self._issue("ATT-BARRIER", epic="ATT-232", labels=["tier-a", "pack-barrier"], sp=1.0),
            self._issue("ATT-A-AFTER", epic="ATT-68", labels=["tier-b"]),
        ]
        out = io.StringIO()
        with patch("sys.stdout", out):
            selected = jira_util.select_greedy_bin_pack_tickets(
                po_queue, max_lanes=3, require_tier=True, sprint_has_non_ceremony=False
            )
        self.assertEqual([i["key"] for i in selected], ["ATT-P1", "ATT-P2"])
        self.assertIn("Stopping at pack-barrier ATT-BARRIER", out.getvalue())
        self.assertIn("Process-lane cap fallback", out.getvalue())

        # Configurable custom process_epics + max_process_lanes=2 via CLI helper + pack_sprint_from_po_queue
        parsed_cli = jira_util._parse_pack_sprint_cli_args(
            ["--lanes", "3", "--max-process-lanes", "2", "--process-epics", "ATT-CUSTOM1,ATT-CUSTOM2"]
        )
        self.assertEqual(parsed_cli["max_lanes"], 3)
        self.assertEqual(parsed_cli["max_process_lanes"], 2)
        self.assertEqual(parsed_cli["process_epics"], ["ATT-CUSTOM1", "ATT-CUSTOM2"])
        custom_queue = [
            self._issue("ATT-C1", epic="ATT-CUSTOM1", labels=["tier-b"]),
            self._issue("ATT-C2", epic="ATT-CUSTOM2", labels=["tier-b"]),
            self._issue("ATT-C3", epic="ATT-CUSTOM3", labels=["tier-b"]),
            self._issue("ATT-N1", epic="ATT-232", labels=["tier-b"]),
        ]
        custom_selected = jira_util.select_greedy_bin_pack_tickets(
            custom_queue,
            max_lanes=parsed_cli["max_lanes"],
            require_tier=True,
            process_epics=parsed_cli["process_epics"],
            max_process_lanes=1,
        )
        self.assertEqual([i["key"] for i in custom_selected], ["ATT-C1", "ATT-C3", "ATT-N1"])

    @tst("TST-PRO-176.3")
    def test_cl1_cl2_pragmatism_filter_in_audit_prompts_and_governance_docs(self):
        """AC3: Rule 3.5, sprint-planner, and weekly QA/ASPICE audit prompt generators enforce CL1/CL2 pragmatism filter."""
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        gov_path = os.path.join(repo_root, ".agents", "rules", "aspice_governance.md")
        skill_path = os.path.join(repo_root, ".agents", "skills", "sprint-planner", "SKILL.md")
        with open(gov_path, "r", encoding="utf-8") as fh:
            gov_txt = fh.read()
        with open(skill_path, "r", encoding="utf-8") as fh:
            skill_txt = fh.read()
        for doc_txt, label in ((gov_txt, "aspice_governance.md"), (skill_txt, "sprint-planner/SKILL.md")):
            self.assertIn("CL1/CL2 Pragmatism Filter", doc_txt, msg=label)
            self.assertIn("Wochen Review & Retro", doc_txt, msg=label)
            self.assertIn("3-Strikes", doc_txt, msg=label)
            self.assertIn("1-of-3 Process-Lane", doc_txt, msg=label)

        qa_desc = jira_util.build_weekly_qa_sample_description(
            week_label="2026-KW52",
            qa_target="docs/engineering/qa_audits/weekly_qa_2026_KW52.md",
            sample_info={},
        )
        self.assertIn("CL1/CL2 Pragmatism Filter", qa_desc)
        self.assertIn("Wochen Review & Retro", qa_desc)
        self.assertIn("3-Strikes", qa_desc)

        with patch("jira_util.is_weekly_aspice_audit_overdue", return_value=True), \
             patch("jira_util.get_config", return_value=self.mock_config), \
             patch("jira_util.paged_jql_search", return_value=[]), \
             patch("jira_util.create_issue", return_value="ATT-10999") as mock_create:
            created_key = jira_util.ensure_weekly_aspice_audit_ticket(role="coordinator")
        self.assertEqual(created_key, "ATT-10999")
        audit_desc = mock_create.call_args[1]["description"]
        self.assertIn("CL1/CL2 Pragmatism Filter", audit_desc)
        self.assertIn("Wochen Review & Retro", audit_desc)
        self.assertIn("3-Strikes", audit_desc)


class TestAtt10767HeliumM562Provenance(unittest.TestCase):
    """ATT-10767 AC 2: MODEL_PLACEHOLDER_M562 (Gemini Helium xhigh) provenance acceptance & mismatch rejection."""

    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_m562_provenance_registered_accepted_for_google_and_rejected_for_anthropic(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        self.assertEqual(jira_util.KNOWN_STAGE6_PLAN_MODEL_VENDORS.get("MODEL_PLACEHOLDER_M562"), "google")
        self.assertEqual(jira_util.infer_vendor_for_model("MODEL_PLACEHOLDER_M562"), "google")

        meta = jira_util.resolve_actor_agentapi_metadata(
            conv_id="conv-helium-1",
            metadata_resolver=lambda _cid: {
                "conv_id": _cid,
                "plan_model": "MODEL_PLACEHOLDER_M562",
                "requested_model": None,
            },
            include_transcript=False,
        )
        self.assertEqual(meta["vendor"], "google")
        self.assertEqual(meta["model"], "gemini-helium-tiered-xhigh")
        self.assertEqual(meta["plan_model"], "MODEL_PLACEHOLDER_M562")

        report = (
            "* *Pros (Was ist gut/gelungen?)*:\n  - Clean diff.\n"
            "* *Cons / Auffälligkeiten / Defects Identified (Was ist kritisch/unvollständig?)*:\n  - None.\n"
            "* *Würdest du das freigeben? (Freigabe-Empfehlung)*:\n  - JA — Freigabe empfohlen."
        )
        mock_req.return_value = {
            "fields": {
                "summary": "Routine Tier-B backend fix",
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-b"],
                "comment": {
                    "comments": [
                        {"body": "Marker: `[auto-gate:ATT-10767:1234abcd:PASS]`"},
                    ]
                },
                "subtasks": [],
            }
        }

        res = jira_util.final_review_verdict(
            "ATT-10767",
            "PASS",
            report,
            vendor="google",
            model="gemini-helium-tiered-xhigh",
            plan_model="MODEL_PLACEHOLDER_M562",
            reviewer_conv_id="conv-helium-6",
            config={"JIRA_URL": "https://mock.atlassian.net"},
            metadata_resolver=lambda _cid: {
                "conv_id": _cid,
                "plan_model": "MODEL_PLACEHOLDER_M562",
                "requested_model": None,
            },
        )
        self.assertEqual(res, "PASS")
        posted = mock_comment.call_args[0][1]
        self.assertIn("vendor=google", posted)
        self.assertIn("model=gemini-helium-tiered-xhigh", posted)
        self.assertIn("plan_model=MODEL_PLACEHOLDER_M562", posted)

        with self.assertRaises(SystemExit) as cm:
            jira_util.final_review_verdict(
                "ATT-10767",
                "PASS",
                report,
                vendor="anthropic",
                model="claude-sonnet-5-5-high",
                plan_model="MODEL_PLACEHOLDER_M562",
                reviewer_conv_id="conv-mismatch-6",
                config={"JIRA_URL": "https://mock.atlassian.net"},
                metadata_resolver=lambda _cid: {
                    "conv_id": _cid,
                    "plan_model": "MODEL_PLACEHOLDER_M562",
                    "requested_model": None,
                },
            )
        self.assertEqual(cm.exception.code, 1)


class TestAtt10664StreamlinedCeremonyCadence(unittest.TestCase):
    """ATT-10664 / REQ-PRO-177 / TST-PRO-177.1 & TST-PRO-177.3: Lightweight handoff & weekly stratified QA audit."""

    @tst("TST-PRO-177.1")
    def test_post_schicht_handoff_compact_cap_and_paginated_idempotency(self):
        from unittest import mock
        # 1. <= 15 non-empty lines even with 12 delivered tickets, 6 WIP items, 5 blockers
        body = jira_util.format_schicht_handoff_comment(
            schicht_name="2026-12-25_02_Spät",
            develop_sha="abcdef1234567890",
            tier2_mode="daily",
            tier2_status="PASS",
            delivered=[f"ATT-{1000 + i}" for i in range(12)],
            delivered_sp="28.0",
            wip=[f"feature/ATT-{2000 + i}@sha{i}" for i in range(6)],
            apk_status="5.0.0-dev-2026-12-25_02_Spaet-abcdef12",
            archived_453=12,
            blockers=[f"blk-{i}" for i in range(5)],
        )
        non_empty = [ln for ln in body.splitlines() if ln.strip()]
        self.assertLessEqual(len(non_empty), 15)
        self.assertIn("[Schicht-Handoff: 2026-12-25_02_Spät]", body)
        self.assertIn("(+6 more)", body)
        self.assertIn("(+2 more)", body)
        self.assertIn("(+2 more)", body)
        self.assertIn("28.0 SP", body)

        # 2. First post writes onto rolling Wochen Review & Retro; second post deduplicates via paginated find_weekly_rollup_comment
        with mock.patch.object(jira_util, "ensure_weekly_retro_ticket", return_value="ATT-10812") as mock_ensure, \
             mock.patch.object(jira_util, "find_weekly_rollup_comment", side_effect=[None, {"id": "999", "text": "[Schicht-Handoff: 2026-12-25_02_Spät]"}]) as mock_find, \
             mock.patch.object(jira_util, "add_comment") as mock_add:
            res1 = jira_util.post_schicht_handoff(
                schicht_name="2026-12-25_02_Spät",
                develop_sha="abcdef12",
                tier2_mode="daily",
                tier2_status="PASS",
                delivered=["ATT-10664"],
                delivered_sp="3.0",
                archived_453=1,
            )
            res2 = jira_util.post_schicht_handoff(
                schicht_name="2026-12-25_02_Spät",
                develop_sha="abcdef12",
                tier2_mode="daily",
                tier2_status="PASS",
                delivered=["ATT-10664"],
                delivered_sp="3.0",
                archived_453=1,
            )
            self.assertTrue(res1["posted"])
            self.assertFalse(res2["posted"])
            self.assertEqual(mock_add.call_count, 1)
            self.assertEqual(mock_find.call_count, 2)
            mock_ensure.assert_called()

    @tst("TST-PRO-177.3")
    def test_qa_audit_weekly_mode_stratified_5pct_and_non_colliding_output(self):
        from unittest import mock
        parsed = jira_util.parse_qa_audit_cli_args(["qa-audit", "--weekly", "2026-KW52", "--seed=42", "--model=gemini-4-neon-high", "--vendor=google"])
        self.assertEqual(parsed["weekly"], "2026-KW52")
        self.assertEqual(parsed["seed"], 42)

        # Build 40 completed tickets across 2 Schichten in 2026-KW52 (tier-a, tier-b, tier-c) -> ceil(40*0.05)=2
        def _mk_issue(num, tier):
            return {
                "key": f"ATT-{num}",
                "fields": {
                    "summary": f"Ticket {num}",
                    "description": "",
                    "status": {"name": "Final Review (Human)"},
                    "issuetype": {"name": "Verbesserung", "subtask": False},
                    "priority": {"name": "Medium"},
                    "labels": [tier],
                    "subtasks": [],
                    "comment": {"comments": [], "total": 0},
                },
            }

        sprint1_issues = [_mk_issue(11000 + i, "tier-a" if i < 4 else "tier-b") for i in range(20)]
        sprint2_issues = [_mk_issue(11020 + i, "tier-c") for i in range(20)]

        with tempfile.TemporaryDirectory() as tmpdir:
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "config", "user.email", "t@e.com"], cwd=tmpdir)
            subprocess.check_call(["git", "config", "user.name", "Test"], cwd=tmpdir)
            with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("init\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir)
            subprocess.check_call(["git", "commit", "-m", "ATT-11000: init"], cwd=tmpdir, stdout=subprocess.DEVNULL)

            fake_sprints = [
                {"id": 600, "name": "2026-12-24_02_Spät", "state": "closed"},
                {"id": 601, "name": "2026-12-24_03_Nacht", "state": "closed"},
                {"id": 590, "name": "2026-12-17_01_Früh", "state": "closed"},  # KW51 - excluded
            ]

            def _fake_jira_req(url, *args, **kwargs):
                if url.endswith("/board"):
                    return {"values": [{"id": 1}]}
                if "/sprint?" in url:
                    return {"values": fake_sprints, "isLast": True}
                return {"comments": []}

            with mock.patch.object(jira_util, "get_config", return_value={"JIRA_URL": "https://mock.atlassian.net", "JIRA_QA_USER": "qa@example.com", "JIRA_USER": "a1@example.com"}), \
                 mock.patch.object(jira_util, "jira_request", side_effect=_fake_jira_req), \
                 mock.patch.object(jira_util, "fetch_all_sprint_issues", side_effect=lambda _b, sid, *_a, **_k: sprint1_issues if sid == 600 else sprint2_issues), \
                 mock.patch.object(jira_util, "create_issue", return_value="ATT-19999"), \
                 mock.patch.object(jira_util, "paged_jql_search", return_value=[]):
                out_path, results = jira_util.qa_audit(
                    weekly="2026-KW52",
                    role="qa",
                    repo_root=tmpdir,
                    seed=202652,
                    allow_detached=True,
                    model="gemini-4-neon-high",
                    vendor="google",
                )
            self.assertTrue(out_path.endswith(os.path.join("docs", "engineering", "qa_audits", "weekly_audit_2026_KW52.md")))
            self.assertNotIn("weekly_qa_", os.path.basename(out_path))
            self.assertEqual(len(results), 2)
            with open(out_path, "r", encoding="utf-8") as fh:
                md = fh.read()
            self.assertIn("# Weekly QA Process-Compliance Audit: 2026-KW52", md)
            self.assertIn(">= 5% stratified dynamic threshold enforced", md)
            self.assertNotIn(">= 10%", md)


class TestATT10789DualProbeHygieneAndModelEnum(unittest.TestCase):
    """ATT-10789 (REQ-PRO-178.1/.2): Dual Sonnet+Opus probes, 400-char quota_probe, probe_ts/CB hygiene, canonical --model enum."""

    VALID_REPORT = (
        "*Pros (Was ist gut/gelungen?)*\nOK.\n\n"
        "*Cons / Auffälligkeiten / Defects Identified*\nNone.\n\n"
        "*Würdest du das freigeben? (Freigabe-Empfehlung)*\nJA — Freigabe empfohlen."
    )

    @tst("TST-PRO-178.1")
    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_dual_probe_ids_agentapi_0_step_validation_and_400_char_quota_probe(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        from unittest import mock

        mock_cfg = {"JIRA_URL": "https://example.atlassian.net"}
        mock_req.return_value = {
            "fields": {
                "summary": "Tier-A dual probe check",
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {"comments": []},
                "subtasks": [],
            }
        }
        sonnet_id = "1111aaaa-0000-0000-0000-000000000405"
        opus_id = "2222bbbb-0000-0000-0000-000000000402"
        rev_id = "3333cccc-0000-0000-0000-000000000532"

        # 1. Missing Opus probe ID rejected
        with self.assertRaises(SystemExit):
            jira_util.final_review_verdict(
                "ATT-10789", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet=0steps;opus=0steps", reviewer_conv_id=rev_id,
                sonnet_probe_conv_id=sonnet_id, probe_ts="2026-12-25T09:00:00Z",
                now_utc="2026-12-25T09:03:00Z", plan_model="MODEL_PLACEHOLDER_M532",
                metadata_resolver=lambda _cid: {},
            )

        # 2. Missing Sonnet probe ID rejected
        with self.assertRaises(SystemExit):
            jira_util.final_review_verdict(
                "ATT-10789", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet=0steps;opus=0steps", reviewer_conv_id=rev_id,
                opus_probe_conv_id=opus_id, probe_ts="2026-12-25T09:00:00Z",
                now_utc="2026-12-25T09:03:00Z", plan_model="MODEL_PLACEHOLDER_M532",
                metadata_resolver=lambda _cid: {},
            )

        # 3. Opus probe resolving to non-M402 or >0 planner steps via transcript.jsonl / agentapi rejected
        with tempfile.TemporaryDirectory() as tmpbrain:
            for step_lines, pm, should_reject in (
                ([{"type": "SYSTEM_MESSAGE"}], "MODEL_PLACEHOLDER_M405", True),
                ([{"type": "SYSTEM_MESSAGE"}, {"type": "PLANNER_RESPONSE"}], "MODEL_PLACEHOLDER_M402", True),
                ([{"type": "SYSTEM_MESSAGE"}], "MODEL_PLACEHOLDER_M402", False),
            ):
                for cid_dir in (sonnet_id, opus_id):
                    log_dir = os.path.join(tmpbrain, cid_dir, ".system_generated", "logs")
                    os.makedirs(log_dir, exist_ok=True)
                    entries = [{"type": "SYSTEM_MESSAGE"}] if cid_dir == sonnet_id else step_lines
                    with open(os.path.join(log_dir, "transcript.jsonl"), "w", encoding="utf-8") as tf:
                        for entry in entries:
                            tf.write(json.dumps(entry) + "\n")

                def _fake_agentapi(cmd, *args, **kwargs):
                    cid = cmd[2]
                    if cid == sonnet_id:
                        m_val = "MODEL_PLACEHOLDER_M405"
                    elif cid == opus_id:
                        m_val = pm
                    else:
                        m_val = "MODEL_PLACEHOLDER_M532"
                    payload = {"response": {"conversationMetadata": {"metadata": {"staticConfig": {"cascadeConfig": {"plannerConfig": {"planModel": m_val}}}}}}}
                    return mock.Mock(returncode=0, stdout=json.dumps(payload))

                long_qp = (
                    f"swarm(models,all=true)@2026-12-25T09:00:00Z:sonnet=100%,opus=100%;"
                    f"3m_parallel_stalled_0_steps:sonnet_M405={sonnet_id};opus_M402={opus_id};"
                    f"extra_telemetry=0000000000000000000000000000000000000000_preserved_past_160_chars"
                )
                self.assertGreater(len(long_qp), 200)
                with mock.patch.dict(os.environ, {"ANTIGRAVITY_BRAIN_DIR": tmpbrain}), \
                     mock.patch("jira_util.subprocess.run", side_effect=_fake_agentapi):
                    if should_reject:
                        with self.assertRaises(SystemExit):
                            jira_util.final_review_verdict(
                                "ATT-10789", "PASS", self.VALID_REPORT, config=mock_cfg,
                                vendor="google", model="gemini-4-neon-high",
                                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                                quota_probe=long_qp, reviewer_conv_id=rev_id,
                                sonnet_probe_conv_id=sonnet_id, opus_probe_conv_id=opus_id,
                                probe_ts="2026-12-25T09:00:00Z", now_utc="2026-12-25T09:03:00Z",
                            )
                    else:
                        mock_comment.reset_mock()
                        res = jira_util.final_review_verdict(
                            "ATT-10789", "PASS", self.VALID_REPORT, config=mock_cfg,
                            vendor="google", model="gemini-4-neon-high",
                            allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                            quota_probe=long_qp, reviewer_conv_id=rev_id,
                            sonnet_probe_conv_id=sonnet_id, opus_probe_conv_id=opus_id,
                            probe_ts="2026-12-25T09:00:00Z", now_utc="2026-12-25T09:03:00Z",
                        )
                        self.assertEqual(res, "PASS")
                        posted = mock_comment.call_args[0][1]
                        self.assertIn(f"sonnet_probe_conv_id={sonnet_id}", posted)
                        self.assertIn(f"opus_probe_conv_id={opus_id}", posted)
                        self.assertIn("preserved_past_160_chars", posted)

        # 4. CLI flags --sonnet-probe-conv-id and --opus-probe-conv-id parse cleanly
        parsed_cli = jira_util.parse_final_review_verdict_cli_args([
            "final-review-verdict", "ATT-10789", "PASS", self.VALID_REPORT,
            "--vendor", "google", "--model", "gemini-4-neon-high", "--allow-same-vendor-fallback",
            "--fallback-reason", "anthropic_upstream_outage", "--quota-probe", "sonnet=0;opus=0",
            "--sonnet-probe-conv-id", sonnet_id, "--opus-probe-conv-id", opus_id,
            "--probe-ts", "2026-12-25T09:00:00Z", "--circuit-breaker", "--reviewer-conv-id", rev_id,
            "--plan-model", "MODEL_PLACEHOLDER_M532",
        ])
        self.assertEqual(parsed_cli["sonnet_probe_conv_id"], sonnet_id)
        self.assertEqual(parsed_cli["opus_probe_conv_id"], opus_id)
        self.assertEqual(parsed_cli["probe_ts"], "2026-12-25T09:00:00Z")
        self.assertTrue(parsed_cli["circuit_breaker"])

        # 5. Bounce 1/5 regressions: agentapi error still reads transcript.jsonl >0 steps, and conflicting probe_conv_id vs sonnet_probe_conv_id rejected
        with tempfile.TemporaryDirectory() as tmpbrain2:
            log_dir = os.path.join(tmpbrain2, opus_id, ".system_generated", "logs")
            os.makedirs(log_dir, exist_ok=True)
            with open(os.path.join(log_dir, "transcript.jsonl"), "w", encoding="utf-8") as tf:
                tf.write(json.dumps({"type": "PLANNER_RESPONSE"}) + "\n")
            with mock.patch.dict(os.environ, {"ANTIGRAVITY_BRAIN_DIR": tmpbrain2}), \
                 mock.patch("jira_util.subprocess.run", side_effect=FileNotFoundError("agentapi missing")):
                prov_meta = jira_util.resolve_agentapi_conversation_provenance(opus_id)
                self.assertEqual(prov_meta["planner_steps"], 1)
                with self.assertRaises(SystemExit):
                    jira_util.final_review_verdict(
                        "ATT-10789", "PASS", self.VALID_REPORT, config=mock_cfg,
                        vendor="google", model="gemini-4-neon-high",
                        allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                        quota_probe="sonnet=0;opus=1", reviewer_conv_id=rev_id,
                        sonnet_probe_conv_id=sonnet_id, opus_probe_conv_id=opus_id,
                        probe_ts="2026-12-25T09:00:00Z", now_utc="2026-12-25T09:03:00Z",
                        plan_model="MODEL_PLACEHOLDER_M532",
                    )

        with self.assertRaises(SystemExit):
            jira_util.final_review_verdict(
                "ATT-10789", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet=0;opus=0", reviewer_conv_id=rev_id,
                probe_conv_id="aaaa1111-0000-0000-0000-000000000405",
                sonnet_probe_conv_id=sonnet_id, opus_probe_conv_id=opus_id,
                probe_ts="2026-12-25T09:00:00Z", now_utc="2026-12-25T09:03:00Z",
                plan_model="MODEL_PLACEHOLDER_M532", metadata_resolver=lambda _cid: {},
            )

    @tst("TST-PRO-178.2")
    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_probe_ts_circuit_breaker_gt_5m_and_canonical_model_enum(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        mock_cfg = {"JIRA_URL": "https://example.atlassian.net"}
        mock_req.return_value = {
            "fields": {
                "summary": "Tier-B/A hygiene check",
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {"comments": []},
                "subtasks": [],
            }
        }
        empty_res = lambda _cid: {}

        # 1. probe_ts > 5 min (e.g. 47.8 min, ATT-10709) without --circuit-breaker rejected; with --circuit-breaker passes
        with self.assertRaises(SystemExit):
            jira_util.final_review_verdict(
                "ATT-10709", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet:0steps;opus:0steps", reviewer_conv_id="conv-rev-1",
                sonnet_probe_conv_id="1111aaaa-0000-0000-0000-000000000405",
                opus_probe_conv_id="2222bbbb-0000-0000-0000-000000000402",
                probe_ts="2026-12-25T09:00:00Z", now_utc="2026-12-25T09:47:48Z",
                circuit_breaker=False, plan_model="MODEL_PLACEHOLDER_M532", metadata_resolver=empty_res,
            )
        res_cb = jira_util.final_review_verdict(
            "ATT-10709", "PASS", self.VALID_REPORT, config=mock_cfg,
            vendor="google", model="gemini-4-neon-high",
            allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
            quota_probe="sonnet:0steps;opus:0steps", reviewer_conv_id="conv-rev-1",
            sonnet_probe_conv_id="1111aaaa-0000-0000-0000-000000000405",
            opus_probe_conv_id="2222bbbb-0000-0000-0000-000000000402",
            probe_ts="2026-12-25T09:00:00Z", now_utc="2026-12-25T09:47:48Z",
            circuit_breaker=True, plan_model="MODEL_PLACEHOLDER_M532", metadata_resolver=empty_res,
        )
        self.assertEqual(res_cb, "PASS")

        # 2. Canonical --model enum: reject non-canonical & vendor-mismatched models; accept ATT-10767 Option A models
        mock_req.return_value["fields"]["labels"] = ["tier-b"]
        mock_req.return_value["fields"]["comment"]["comments"] = [
            {"body": "[auto-gate:ATT-10709:abcd1234:PASS]"}
        ]
        for bad_model in ("gemini-2.5-flash", "gemini-flash", "gemini-3-flash", "flash"):
            with self.assertRaises(SystemExit):
                jira_util.final_review_verdict(
                    "ATT-10709", "PASS", self.VALID_REPORT, config=mock_cfg,
                    vendor="google", model=bad_model, plan_model="MODEL_PLACEHOLDER_M562",
                )
        with self.assertRaises(SystemExit):
            jira_util.final_review_verdict(
                "ATT-10709", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="claude-sonnet-5-5-high", plan_model="MODEL_PLACEHOLDER_M532",
            )
        for good_model, pm in (
            ("gemini-4-hydrogen-tiered-high", "MODEL_PLACEHOLDER_M530"),
            ("gemini-helium-tiered-xhigh", "MODEL_PLACEHOLDER_M562"),
            ("gemini-4-neon-high", "MODEL_PLACEHOLDER_M532"),
        ):
            self.assertEqual(
                jira_util.final_review_verdict(
                    "ATT-10709", "PASS", self.VALID_REPORT, config=mock_cfg,
                    vendor="google", model=good_model, plan_model=pm,
                ),
                "PASS",
            )


class TestATT10790ProbeBeforeReviewerChronology(unittest.TestCase):
    """ATT-10790 (Q51-03): Enforce probe-before-reviewer chronology and 180s stall threshold on anthropic_upstream_outage."""

    VALID_REPORT = TestATT10789DualProbeHygieneAndModelEnum.VALID_REPORT

    def test_resolve_agentapi_conversation_provenance_extracts_created_at(self):
        from unittest import mock

        cid = "aaaaaaaa-0000-0000-0000-000000000790"
        payload_created_at = {
            "response": {
                "conversationMetadata": {
                    "metadata": {
                        "createdAt": "2026-12-25T10:08:31.679436963Z",
                        "staticConfig": {"cascadeConfig": {"plannerConfig": {"planModel": "MODEL_PLACEHOLDER_M405"}}},
                    }
                }
            }
        }
        with mock.patch("jira_util.subprocess.run", return_value=mock.Mock(returncode=0, stdout=json.dumps(payload_created_at))):
            res = jira_util.resolve_agentapi_conversation_provenance(cid)
            self.assertEqual(res["created_at"], "2026-12-25T10:08:31.679436963Z")
            self.assertEqual(res["plan_model"], "MODEL_PLACEHOLDER_M405")

        payload_created_time = {
            "response": {
                "conversationMetadata": {
                    "metadata": {
                        "createdTime": "2026-12-25T10:00:00Z",
                        "staticConfig": {"cascadeConfig": {"plannerConfig": {"planModel": "MODEL_PLACEHOLDER_M402", "plannerSteps": 0}}},
                    }
                }
            }
        }
        with mock.patch("jira_util.subprocess.run", return_value=mock.Mock(returncode=0, stdout=json.dumps(payload_created_time))):
            res = jira_util.resolve_agentapi_conversation_provenance(cid)
            self.assertEqual(res["created_at"], "2026-12-25T10:00:00Z")
            self.assertEqual(res["planner_steps"], 0)

        with tempfile.TemporaryDirectory() as tmpbrain:
            log_dir = os.path.join(tmpbrain, cid, ".system_generated", "logs")
            os.makedirs(log_dir, exist_ok=True)
            with open(os.path.join(log_dir, "transcript.jsonl"), "w", encoding="utf-8") as tf:
                tf.write(json.dumps({"type": "SYSTEM_MESSAGE", "created_at": "2026-12-25T09:55:00Z"}) + "\n")
            payload_no_ts = {
                "response": {
                    "conversationMetadata": {
                        "metadata": {"staticConfig": {"cascadeConfig": {"plannerConfig": {"planModel": "MODEL_PLACEHOLDER_M405", "plannerSteps": 0}}}}
                    }
                }
            }
            with mock.patch.dict(os.environ, {"ANTIGRAVITY_BRAIN_DIR": tmpbrain}), \
                 mock.patch("jira_util.subprocess.run", return_value=mock.Mock(returncode=0, stdout=json.dumps(payload_no_ts))):
                res = jira_util.resolve_agentapi_conversation_provenance(cid)
                self.assertEqual(res["created_at"], "2026-12-25T09:55:00Z")
                self.assertEqual(res["planner_steps"], 0)

            with mock.patch.dict(os.environ, {"ANTIGRAVITY_BRAIN_DIR": tmpbrain}), \
                 mock.patch("jira_util.subprocess.run", side_effect=FileNotFoundError("offline")):
                res = jira_util.resolve_agentapi_conversation_provenance(cid)
                self.assertEqual(res["created_at"], "2026-12-25T09:55:00Z")
                self.assertEqual(res["planner_steps"], 0)

    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_probe_before_reviewer_chronology_and_stall_threshold(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        mock_cfg = {"JIRA_URL": "https://example.atlassian.net"}
        mock_req.return_value = {
            "fields": {
                "summary": "Tier-A probe chronology",
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {"comments": []},
                "subtasks": [],
            }
        }
        sonnet_id = "1111aaaa-0000-0000-0000-000000000405"
        opus_id = "2222bbbb-0000-0000-0000-000000000402"
        rev_id = "3333cccc-0000-0000-0000-000000000532"

        def _make_resolver(rev_ts, sonnet_ts, opus_ts):
            mapping = {
                rev_id: {"plan_model": "MODEL_PLACEHOLDER_M532", "created_at": rev_ts},
                sonnet_id: {"plan_model": "MODEL_PLACEHOLDER_M405", "planner_steps": 0, "created_at": sonnet_ts},
                opus_id: {"plan_model": "MODEL_PLACEHOLDER_M402", "planner_steps": 0, "created_at": opus_ts},
            }
            return lambda cid: mapping.get(cid, {})

        def _call(resolver, cb=False, probe_ts="2026-12-25T09:00:00Z", now_utc="2026-12-25T09:03:30Z", fb_reason="anthropic_upstream_outage"):
            return jira_util.final_review_verdict(
                "ATT-10790", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason=fb_reason,
                quota_probe="sonnet=0steps;opus=0steps", reviewer_conv_id=rev_id,
                sonnet_probe_conv_id=sonnet_id if fb_reason == "anthropic_upstream_outage" else None,
                opus_probe_conv_id=opus_id if fb_reason == "anthropic_upstream_outage" else None,
                probe_ts=probe_ts if fb_reason == "anthropic_upstream_outage" else None,
                circuit_breaker=cb, now_utc=now_utc,
                plan_model="MODEL_PLACEHOLDER_M532", metadata_resolver=resolver,
            )

        # 1. Reject probe created AFTER reviewer conversation
        with self.assertRaises(SystemExit) as cm_after:
            _call(_make_resolver("2026-12-25T09:00:00Z", "2026-12-25T09:20:00Z", "2026-12-25T09:20:00Z"))
        self.assertEqual(cm_after.exception.code, 1)

        # 2. Reject premature reviewer (< 180s after probe, e.g. +60s)
        with self.assertRaises(SystemExit) as cm_early:
            _call(_make_resolver("2026-12-25T09:01:00Z", "2026-12-25T09:00:00Z", "2026-12-25T09:00:00Z"))
        self.assertEqual(cm_early.exception.code, 1)

        # 3. Accept reviewer >= probe + 180s (fresh probe at exact 180s and circuit-breaker at +25m)
        self.assertEqual(_call(_make_resolver("2026-12-25T09:03:00Z", "2026-12-25T09:00:00Z", "2026-12-25T09:00:00Z")), "PASS")
        self.assertEqual(
            _call(_make_resolver("2026-12-25T09:25:00Z", "2026-12-25T09:00:00Z", "2026-12-25T09:00:00Z"), cb=True, now_utc="2026-12-25T09:26:00Z"),
            "PASS",
        )

        # 4. Check both Sonnet and Opus probes (if Opus created after reviewer while Sonnet is >= 180s before, still rejects)
        with self.assertRaises(SystemExit) as cm_opus_after:
            _call(_make_resolver("2026-12-25T09:05:00Z", "2026-12-25T09:00:00Z", "2026-12-25T09:10:00Z"))
        self.assertEqual(cm_opus_after.exception.code, 1)

        # 5. Offline fail-open when created_at is unavailable
        self.assertEqual(_call(_make_resolver(None, "2026-12-25T09:20:00Z", "2026-12-25T09:20:00Z")), "PASS")
        self.assertEqual(_call(_make_resolver("2026-12-25T09:00:00Z", None, None)), "PASS")

        # 6. claude_quota_exhausted does not demand probe timestamps
        self.assertEqual(_call(_make_resolver("2026-12-25T09:00:00Z", None, None), fb_reason="claude_quota_exhausted"), "PASS")


class TestAtt10279LockModeAndHttpTimeout(unittest.TestCase):
    """ATT-10279 / TST-PRO-181.1 & TST-PRO-181.3: 0o600 id_reservation_lock mode and bounded jira_request urlopen timeout."""

    @tst("TST-PRO-181.1")
    def test_id_reservation_lock_creates_0600_lock_file(self):
        import stat
        with tempfile.TemporaryDirectory() as tmpdir:
            lock_path = os.path.join(tmpdir, "id_res.lock")
            with jira_util.id_reservation_lock(lock_path=lock_path, timeout_sec=1.0):
                self.assertTrue(os.path.exists(lock_path))
            self.assertEqual(stat.S_IMODE(os.stat(lock_path).st_mode), 0o600)

    @tst("TST-PRO-181.3")
    def test_jira_request_passes_bounded_timeout_to_urlopen(self):
        captured = {}

        class _FakeResp:
            def __enter__(self):
                return self

            def __exit__(self, *_a):
                return False

            def read(self):
                return b'{"ok": true}'

        def fake_urlopen(req, context=None, timeout=None):
            captured["timeout"] = timeout
            return _FakeResp()

        cfg = {"JIRA_URL": "https://example.atlassian.net", "JIRA_AGENT1_USER": "a@b.c", "JIRA_AGENT1_TOKEN": "tok"}
        with patch.object(jira_util, "get_config", return_value=cfg), \
             patch("urllib.request.urlopen", side_effect=fake_urlopen):
            res = jira_util.jira_request("https://example.atlassian.net/rest/api/2/myself", role="agent1")
        self.assertEqual(res, {"ok": True})
        self.assertEqual(captured["timeout"], jira_util.DEFAULT_HTTP_TIMEOUT_SEC)
        self.assertGreater(captured["timeout"], 0)


class TestAtt10509QaAuditAutoEscalatedTier(unittest.TestCase):
    """ATT-10509 / TST-PRO-185.3: qa-audit accepts auto-escalated tier-a tickets lacking Gate 3 / 4-stage docs."""

    @tst("TST-PRO-185.3")
    def test_qa_audit_accepts_auto_escalated_tier_c_to_tier_a_ticket(self):
        import auto_gate

        with tempfile.TemporaryDirectory() as tmpdir:
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "config", "user.email", "t@e.com"], cwd=tmpdir)
            subprocess.check_call(["git", "config", "user.name", "Test"], cwd=tmpdir)
            with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("init\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir)
            subprocess.check_call(["git", "commit", "-m", "ATT-10509: Q50-11 control-plane auto-tier"], cwd=tmpdir, stdout=subprocess.DEVNULL)

            head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            agent2_id = "acc-agent2"
            res = {
                "ticket_key": "ATT-10509",
                "risk_tier": "tier-a",
                "original_risk_tier": "tier-c",
                "auto_escalated_to_tier_a": True,
                "control_plane_touched": True,
                "control_plane_matches": ["tools/auto_gate.py"],
                "commit_sha": head_sha,
                "run_started_utc": "2026-12-26T08:00:00+00:00",
                "ui_touching": False,
                "verdict": "PASS",
                "android_xml_files": [],
                "android_test_summary": {"passed": True, "ran": 0},
                "python_test_summary": {"passed": True, "ran": 3},
                "checks": [{"name": "dependent_unit_tests", "passed": True, "details": "3 passed"}],
            }
            ok, _, msgs = auto_gate.build_evidence_bundle(res, repo_root=tmpdir)
            self.assertTrue(ok, msgs)

            # Record authentic ATT-10509 auto-escalation provenance in tier_changes.jsonl
            metrics_dir = os.path.join(tmpdir, "docs", "engineering", "metrics")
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

            fake_issue = {
                "key": "ATT-10509",
                "fields": {
                    "summary": "Q50-11 control-plane auto-tier",
                    "description": "",
                    "issuetype": {"name": "Verbesserung", "subtask": False},
                    "status": {"name": "Final Review (Human)"},
                    "labels": ["tier-a"],
                    "customfield_10206": {"value": "Tier A (High Risk)"},
                    "subtasks": [],
                    "comment": {
                        "total": 2,
                        "comments": [
                            {"author": {"displayName": "AI Agent 1"}, "body": "[auto-gate:ATT-10509:deadbeef:PASS]"},
                            {"author": {"displayName": "AI Agent 2"}, "body": "[FINAL REVIEW (AGENT) — PASS]\n* *Pros*: Solid\n* *Cons*: None\n* *Würdest du das freigeben?*: JA\n[ROLE: agent2]"},
                        ],
                    },
                },
            }
            out_file = os.path.join(tmpdir, "qa_audit_10509.md")
            fake_cfg = {
                "JIRA_URL": "https://example.atlassian.net",
                "JIRA_QA_USER": "qa@example.com",
                "JIRA_QA_TOKEN": "tok-qa",
                "JIRA_AGENT1_USER": "a1@example.com",
                "JIRA_AGENT2_USER": "a2@example.com",
                "JIRA_AGENT2_ACCOUNT_ID": agent2_id,
            }
            fake_sprints = [{"id": 605, "name": "2026-12-26_01_Früh", "state": "active"}]

            def _fake_jira_req(url, *args, **kwargs):
                if url.endswith("/board"):
                    return {"values": [{"id": 1}]}
                if "/sprint?" in url:
                    return {"values": fake_sprints, "isLast": True}
                if "/comment" in url:
                    return fake_issue["fields"]["comment"]
                return {}

            with patch("jira_util.get_config", return_value=fake_cfg), \
                 patch("jira_util.jira_request", side_effect=_fake_jira_req), \
                 patch("jira_util.fetch_all_sprint_issues", return_value=[fake_issue]), \
                 patch("jira_util.create_issue", return_value="ATT-19999"), \
                 patch("jira_util.paged_jql_search", return_value=[]):
                _, results = jira_util.qa_audit(
                    sprint_arg="605",
                    sample_size=1,
                    out_path=out_file,
                    role="qa",
                    repo_root=tmpdir,
                    allow_detached=True,
                )
            self.assertEqual(len(results), 1)
            self.assertTrue(results[0]["deliv_pass"], results[0])
            self.assertTrue(results[0]["gate_pass"], results[0])
            self.assertTrue(results[0]["compliant"], results[0])
            with open(out_file, "r", encoding="utf-8") as fh:
                report_txt = fh.read()
            self.assertIn("tier-a auto-escalated from tier-c fast lane", report_txt)
            self.assertIn("tier-a auto-escalated from tier-c: auto_gate + Stage 6 verified; Gate 3 subtask not required", report_txt)
            self.assertNotIn("Gate 3 plan subtask + auto_gate", report_txt)

    @tst("TST-PRO-185.3")
    def test_resolve_auto_escalated_origin_tier_rejects_forged_bundles_and_formats_gate_lines(self):
        import auto_gate

        with tempfile.TemporaryDirectory() as tmpdir:
            key = "ATT-19509"
            bdir = os.path.join(tmpdir, "docs", "engineering", "test_evidence", "tickets", key)
            os.makedirs(bdir, exist_ok=True)
            ev_path = os.path.join(bdir, "evidence_summary.json")
            metrics_dir = os.path.join(tmpdir, "docs", "engineering", "metrics")
            os.makedirs(metrics_dir, exist_ok=True)
            log_path = os.path.join(metrics_dir, "tier_changes.jsonl")

            # 1. Forged raw evidence_summary.json without manifest.json MUST be rejected
            forged = {
                "ticket_key": key,
                "verdict": "PASS",
                "risk_tier": "tier-a",
                "original_risk_tier": "tier-c",
                "auto_escalated_to_tier_a": True,
                "control_plane_matches": ["tools/auto_gate.py"],
            }
            with open(ev_path, "w", encoding="utf-8") as fh:
                json.dump(forged, fh)
            self.assertIsNone(jira_util._resolve_auto_escalated_origin_tier(key, repo_root=tmpdir))

            # 2. Build genuine SHA-256 verified bundle, but WITHOUT escalation provenance -> rejected
            res = {
                "ticket_key": key,
                "risk_tier": "tier-a",
                "original_risk_tier": "tier-c",
                "auto_escalated_to_tier_a": True,
                "control_plane_touched": True,
                "control_plane_matches": ["tools/auto_gate.py"],
                "commit_sha": "deadbeef1234",
                "run_started_utc": "2026-12-26T08:00:00+00:00",
                "ui_touching": False,
                "verdict": "PASS",
                "android_xml_files": [],
                "android_test_summary": {"passed": True, "ran": 0},
                "python_test_summary": {"passed": True, "ran": 1},
                "checks": [{"name": "dependent_unit_tests", "passed": True, "details": "1 passed"}],
            }
            ok, _, _ = auto_gate.build_evidence_bundle(res, repo_root=tmpdir)
            self.assertTrue(ok)
            self.assertIsNone(jira_util._resolve_auto_escalated_origin_tier(key, repo_root=tmpdir))

            # 3. With Jira escalation comment provenance (no tier_changes.jsonl entry) -> accepted
            esc_comments = [{
                "body": "Risk tier escalated: `tier-c` -> `tier-a` (ATT-9540). Rationale: ATT-10509 auto-classification: control-plane.",
            }]
            self.assertEqual(
                jira_util._resolve_auto_escalated_origin_tier(key, repo_root=tmpdir, parent_comments=esc_comments),
                "tier-c",
            )

            # 4. Contradicting tier_changes.jsonl (originally assigned tier-a) overrides comment and rejects
            with open(log_path, "w", encoding="utf-8") as lf:
                lf.write(json.dumps({"action": "assign", "issue_key": key, "new_tier": "tier-a", "previous_tier": None, "reason": "High risk"}) + "\n")
            self.assertIsNone(
                jira_util._resolve_auto_escalated_origin_tier(key, repo_root=tmpdir, parent_comments=esc_comments)
            )

            # 5. Origin downgrade (tier_changes.jsonl says tier-b -> tier-a, bundle claims tier-c) -> rejected
            with open(log_path, "w", encoding="utf-8") as lf:
                lf.write(json.dumps({
                    "action": "escalate",
                    "issue_key": key,
                    "previous_tier": "tier-b",
                    "new_tier": "tier-a",
                    "reason": "ATT-10509 auto-classification: control-plane",
                }) + "\n")
            self.assertIsNone(jira_util._resolve_auto_escalated_origin_tier(key, repo_root=tmpdir))

            # 6. Authentic tier-c -> tier-a record in tier_changes.jsonl -> accepted
            with open(log_path, "w", encoding="utf-8") as lf:
                lf.write(json.dumps({
                    "action": "escalate",
                    "issue_key": key,
                    "previous_tier": "tier-c",
                    "new_tier": "tier-a",
                    "reason": "ATT-10509 auto-classification: control-plane",
                }) + "\n")
            self.assertEqual(jira_util._resolve_auto_escalated_origin_tier(key, repo_root=tmpdir), "tier-c")

            # 7. Tampering with evidence_summary.json breaks SHA-256 manifest -> rejected
            with open(ev_path, "r", encoding="utf-8") as fh:
                tampered = json.load(fh)
            tampered["original_risk_tier"] = "tier-b"
            with open(ev_path, "w", encoding="utf-8") as fh:
                json.dump(tampered, fh)
            self.assertIsNone(jira_util._resolve_auto_escalated_origin_tier(key, repo_root=tmpdir))

            # 8. Non-canonical control_plane_matches in freshly signed bundle -> rejected
            res_bad_cp = dict(res, control_plane_matches=["docs/notes.md"])
            ok2, _, _ = auto_gate.build_evidence_bundle(res_bad_cp, repo_root=tmpdir)
            self.assertTrue(ok2)
            self.assertIsNone(jira_util._resolve_auto_escalated_origin_tier(key, repo_root=tmpdir))

            # 9. _format_qa_tier_deliverable_and_gate_lines reports accurate gate text
            d_b, g_b = jira_util._format_qa_tier_deliverable_and_gate_lines(
                key, "tier-a", True, True, deliv_details={"combined_ticket_doc": True}, auto_escalated_origin="tier-b"
            )
            self.assertIn("tier-a auto-escalated from tier-b", d_b)
            self.assertIn("Gate 3 subtask not required", g_b)
            self.assertNotIn("Gate 3 plan subtask", g_b)
            _, g_a = jira_util._format_qa_tier_deliverable_and_gate_lines(key, "tier-a", True, True)
            self.assertIn("Gate 3 plan subtask", g_a)


class TestAtt10505WeeklyQaSampleFrame(unittest.TestCase):
    """ATT-10505 (Q50-06): Weekly QA sample frame (resolved + FR(Human), ceremony exclusion, full pool persistence)."""

    @tst("TST-PRO-186.1")
    def test_weekly_qa_pool_jql_uses_resolved_and_final_review_human_and_draw_cli_finalizes(self):
        jql = jira_util._build_weekly_qa_pool_jql("2026-12-07", "2026-12-14")
        self.assertIn("issuetype in (10006, 10007, 10008)", jql)
        self.assertNotIn("Verbesserung", jql)
        self.assertIn('status = "Erledigt" AND resolved >= "2026-12-07" AND resolved < "2026-12-14"', jql)
        self.assertIn('status = "Final Review (Human)" AND updated >= "2026-12-07" AND updated < "2026-12-14"', jql)
        self.assertNotIn('status in ("Final Review (Human)", "Erledigt") AND updated', jql)

        pool_creation = [
            {"key": f"ATT-{10100 + i}", "fields": {"summary": f"Item {i}", "labels": [t], "issuetype": {"name": "Feature"}}}
            for i, t in enumerate(["tier-a", "tier-a", "tier-b", "tier-b", "tier-c", "tier-c"], start=1)
        ]
        with patch("jira_util.is_weekly_qa_sample_overdue", return_value=True), \
             patch("jira_util.get_config", return_value={"JIRA_URL": "https://mock.atlassian.net"}), \
             patch("jira_util.paged_jql_search", side_effect=[[], pool_creation]) as mock_search, \
             patch("jira_util.create_issue", return_value="ATT-10399") as mock_create:
            created = jira_util.ensure_weekly_qa_sample_ticket(role="coordinator")
        self.assertEqual(created, "ATT-10399")
        self.assertIn('resolved >=', mock_search.call_args_list[1].args[0])
        creation_desc = mock_create.call_args.kwargs["description"]
        self.assertIn("Provisional Creation-Time Preview", creation_desc)
        self.assertIn("draw-weekly-qa-sample", creation_desc)

        pool_final = pool_creation + [
            {"key": "ATT-10300", "fields": {"summary": "Late week resolved", "labels": ["tier-a"], "issuetype": {"name": "Bug"}}},
            {"key": "ATT-10301", "fields": {"summary": "Late week FR(Human)", "labels": ["tier-b"], "issuetype": {"name": "Verbesserung"}}},
            {"key": "ATT-10346", "fields": {"summary": "Review & Retro - 2026-12-10_01_Früh", "labels": [], "issuetype": {"name": "Feature"}}},
        ]
        with tempfile.TemporaryDirectory() as tmpdir:
            meta_file = os.path.join(tmpdir, "qa_audits", "weekly_qa_2026_KW50_pool.json")
            stdout_buf = io.StringIO()
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://mock.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", return_value=pool_final) as mock_draw_search, \
                 patch("jira_util.update_issue_description") as mock_upd_desc, \
                 contextlib.redirect_stdout(stdout_buf):
                jira_util._run_draw_weekly_qa_sample_cli(
                    ["draw-weekly-qa-sample", "--week", "2026-KW50", "--ticket", "ATT-10399", "--persist", "--out-meta", meta_file, "--json"],
                    active_role="qa",
                )
            self.assertIn('resolved >= "2026-12-07" AND resolved < "2026-12-14"', mock_draw_search.call_args.args[0])
            cli_out = json.loads(stdout_buf.getvalue())
            self.assertEqual(cli_out["week"], "2026-KW50")
            self.assertEqual(cli_out["seed"], 202650)
            self.assertEqual(cli_out["population_size"], 8)
            self.assertEqual(cli_out["issue_type_counts"], {"Bug": 1, "Feature": 6, "Verbesserung": 1})
            self.assertEqual(cli_out["ceremony_excluded_count"], 1)
            self.assertTrue(os.path.isfile(meta_file))
            mock_upd_desc.assert_called_once()
            updated_desc = mock_upd_desc.call_args.args[1]
            self.assertIn("Finalized Audit-Time Sample", updated_desc)
            self.assertIn("*Issue Types (`N=8`)*: `Bug`=1, `Feature`=6, `Verbesserung`=1", updated_desc)
            self.assertIn("ATT-10300 (tier-a)", updated_desc)
            self.assertIn("ATT-10301 (tier-b)", updated_desc)

    @tst("TST-PRO-186.2")
    def test_weekly_qa_sample_excludes_ceremony_tickets_from_product_strata(self):
        product_only = [
            {"key": "ATT-10101", "fields": {"summary": "Sensor fix", "labels": ["tier-a"], "issuetype": {"name": "Bug"}}},
            {"key": "ATT-10102", "fields": {"summary": "BLE retry", "labels": ["tier-a"], "issuetype": {"name": "Feature"}}},
            {"key": "ATT-10505", "fields": {"summary": "Q50-06: Fix sample frame (exclude ceremony Review & Retro)", "labels": ["tier-b"], "issuetype": {"name": "Verbesserung"}}},
            {"key": "ATT-10104", "fields": {"summary": "Chart axis", "labels": ["tier-b"], "issuetype": {"name": "Feature"}}},
            {"key": "ATT-10105", "fields": {"summary": "Docs tweak", "labels": ["tier-c"], "issuetype": {"name": "Verbesserung"}}},
            {"key": "ATT-8431", "fields": {"summary": "PO Systemtest SYS-VRF-005", "labels": ["human-execution"], "issuetype": {"name": "Feature"}}},
        ]
        ceremony_items = [
            {"key": "ATT-10346", "fields": {"summary": "Review & Retro - 2026-12-10_01_Früh", "labels": [], "issuetype": {"name": "Feature"}}},
            {"key": "ATT-10390", "fields": {"summary": "Sprint Review & Retro (2026-12-11)", "labels": [], "issuetype": {"name": "Feature"}}},
            {"key": "ATT-10536", "fields": {"summary": "Wochen Review & Retro - 2026-KW50", "labels": ["weekly-retro"], "issuetype": {"name": "Verbesserung"}}},
        ]
        res_pure = jira_util.select_stratified_weekly_qa_sample(product_only, seed=202650)
        res_mixed = jira_util.select_stratified_weekly_qa_sample(product_only + ceremony_items, seed=202650)

        self.assertEqual(res_mixed["population_size"], 6)
        self.assertEqual(res_mixed["tier_counts"], {"tier-a": 2, "tier-b": 2, "tier-c": 1, "unlabeled": 1})
        self.assertEqual(res_mixed["selected_keys"], res_pure["selected_keys"])
        pool_keys = {e["key"] for e in res_mixed["candidate_pool"]}
        self.assertIn("ATT-10505", pool_keys)
        self.assertIn("ATT-8431", pool_keys)
        for ck in ("ATT-10346", "ATT-10390", "ATT-10536"):
            self.assertNotIn(ck, pool_keys)
            self.assertNotIn(ck, res_mixed["selected_keys"])
        self.assertEqual(res_mixed["ceremony_excluded_count"], 3)
        self.assertEqual([c["key"] for c in res_mixed["ceremony_pool"]], ["ATT-10346", "ATT-10390", "ATT-10536"])
        self.assertEqual(len(res_mixed["ceremony_sample"]), 1)
        self.assertIn(res_mixed["ceremony_sample"][0]["key"], {"ATT-10346", "ATT-10390", "ATT-10536"})

    @tst("TST-PRO-186.3")
    def test_weekly_qa_sample_persists_full_candidate_pool_and_reproduces_identically(self):
        tickets = [
            {"key": f"ATT-{10200 + i}", "fields": {"summary": f"Ticket {i}", "labels": [t], "issuetype": {"name": "Verbesserung"}}}
            for i, t in enumerate(["tier-a", "tier-a", "tier-a", "tier-b", "tier-b", "tier-b", "tier-c", "tier-c"], start=1)
        ] + [
            {"key": "ATT-10299", "fields": {"summary": "Review & Retro - 2026-12-12_02_Spät", "labels": [], "issuetype": {"name": "Feature"}}},
        ]
        with tempfile.TemporaryDirectory() as tmpdir:
            meta_file = os.path.join(tmpdir, "weekly_qa_2026_KW50_pool.json")
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://mock.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", return_value=tickets), \
                 patch("jira_util.update_issue_description") as mock_upd:
                meta = jira_util.draw_weekly_qa_sample(
                    week="2026-KW50", ticket_key="ATT-10399", role="qa", out_meta=meta_file, persist_jira=True
                )
            with open(meta_file, "r", encoding="utf-8") as fh:
                loaded = json.load(fh)
            desc = mock_upd.call_args.args[1]

        self.assertEqual(len(loaded["candidate_pool"]), 8)
        for entry in loaded["candidate_pool"]:
            self.assertIn(f"{entry['key']} ({entry['tier']})", desc)
        self.assertIn("Excluded Ceremony Pool (`M=1`", desc)
        self.assertIn("ATT-10299", desc)

        reproduced = jira_util.select_stratified_weekly_qa_sample(loaded["candidate_pool"], seed=loaded["seed"])
        self.assertEqual(reproduced["selected_keys"], loaded["selected_keys"])
        self.assertEqual(reproduced["tier_counts"], loaded["tier_counts"])
        self.assertEqual(reproduced["allocated_counts"], loaded["allocated_counts"])
        self.assertEqual(reproduced["candidate_pool"], loaded["candidate_pool"])

        jira_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "jira_util.py")
        with open(jira_path, "r", encoding="utf-8") as fh:
            self.assertLessEqual(sum(1 for _ in fh), 13540)

    @tst("TST-PRO-186.1")
    def test_draw_weekly_qa_sample_rejects_invalid_week_missing_ticket_and_conflicting_meta_flags(self):
        # Finding 1: malformed or out-of-range ISO week raises ValueError (no silent today fallback)
        for bad_week in ("invalid", "2026-KW99", "2025-KW53", "2026-12-10", ""):
            with self.assertRaises(ValueError):
                jira_util.draw_weekly_qa_sample(week=bad_week, role="qa")
            with self.assertRaises(SystemExit) as cm:
                jira_util._run_draw_weekly_qa_sample_cli(["draw-weekly-qa-sample", "--week", bad_week, "--no-meta"], active_role="qa")
            self.assertEqual(cm.exception.code, 1)

        # Finding 2: persist_jira=True / --persist without --ticket raises ValueError (exit 1) and N=0 brief includes --ticket <KEY>
        with self.assertRaises(ValueError):
            jira_util.draw_weekly_qa_sample(week="2026-KW50", ticket_key="", persist_jira=True, role="qa")
        with self.assertRaises(SystemExit) as cm_persist:
            jira_util._run_draw_weekly_qa_sample_cli(["draw-weekly-qa-sample", "--week", "2026-KW50", "--persist", "--no-meta"], active_role="qa")
        self.assertEqual(cm_persist.exception.code, 1)

        empty_desc = jira_util.build_weekly_qa_sample_description("2026-KW50", "docs/engineering/qa_audits/weekly_qa_2026_KW50.md", sample_info={"seed": 202650})
        self.assertIn("--week 2026-KW50 --ticket <KEY> --persist", empty_desc)

        # Finding 3b: mutually exclusive --out-meta and --no-meta rejected by argparse (exit 2)
        with contextlib.redirect_stderr(io.StringIO()):
            with self.assertRaises(SystemExit) as cm_excl:
                jira_util._run_draw_weekly_qa_sample_cli(
                    ["draw-weekly-qa-sample", "--week", "2026-KW50", "--out-meta", "/tmp/pool.json", "--no-meta"], active_role="qa"
                )
        self.assertEqual(cm_excl.exception.code, 2)

    @tst("TST-PRO-186.3")
    def test_missing_candidate_pool_not_mislabeled_and_bug_with_ceremony_summary_reproduces(self):
        # Finding 3a: missing/incomplete candidate_pool must NOT fall back to selected
        partial_desc = jira_util.build_weekly_qa_sample_description(
            "2026-KW50",
            "docs/engineering/qa_audits/weekly_qa_2026_KW50.md",
            sample_info={
                "seed": 202650,
                "population_size": 20,
                "target_sample_size": 5,
                "tier_counts": {"tier-a": 10, "tier-b": 10, "tier-c": 0},
                "allocated_counts": {"tier-a": 2, "tier-b": 3, "tier-c": 0},
                "selected": [{"key": "ATT-1", "tier": "tier-a", "summary": "S1"}],
            },
        )
        self.assertIn("Unavailable/incomplete", partial_desc)
        self.assertNotIn("*Full Candidate Pool (`N=20`)*: ATT-1 (tier-a)\n", partial_desc)

        # Finding 4: Bug with ceremony-like summary retains issuetype in candidate_pool and reproduces identically
        bug_pool = [
            {"key": "ATT-10500", "fields": {"summary": "Review & Retro - 2026-12-10 broken", "labels": ["tier-b"], "issuetype": {"name": "Bug"}}},
            {"key": "ATT-10501", "fields": {"summary": "Normal fix", "labels": ["tier-a"], "issuetype": {"name": "Feature"}}},
        ]
        res1 = jira_util.select_stratified_weekly_qa_sample(bug_pool, seed=202650)
        self.assertEqual(res1["population_size"], 2)
        self.assertEqual(res1["ceremony_excluded_count"], 0)
        res2 = jira_util.select_stratified_weekly_qa_sample(res1["candidate_pool"], seed=202650)
        self.assertEqual(res2["population_size"], 2)
        self.assertEqual(res2["ceremony_excluded_count"], 0)
        self.assertEqual(res2["selected_keys"], res1["selected_keys"])
        self.assertEqual(res2["candidate_pool"], res1["candidate_pool"])

    @tst("TST-PRO-186.1")
    def test_att11002_jql_uses_numeric_issuetype_ids_and_no_sibling_verbesserung_jql(self):
        self.assertEqual(jira_util.WEEKLY_QA_POOL_ISSUETYPE_IDS, ("10006", "10007", "10008"))
        self.assertEqual(jira_util.ISSUE_TYPE_ALIASES["bug"], "10006")
        self.assertEqual(jira_util.ISSUE_TYPE_ALIASES["feature"], "10007")
        self.assertEqual(jira_util.ISSUE_TYPE_ALIASES["verbesserung"], "10008")
        self.assertEqual(jira_util.ISSUE_TYPE_ALIASES["improvement"], "10008")

        jql = jira_util._build_weekly_qa_pool_jql("2026-12-21", "2026-12-28")
        self.assertIn("issuetype in (10006, 10007, 10008)", jql)
        self.assertNotIn("Verbesserung", jql)

        tools_dir = os.path.dirname(os.path.abspath(__file__))
        bad_jql_re = re.compile(r"\bissuetype\b[^\n'\"]*\bVerbesserung\b", re.IGNORECASE)
        offenders = []
        for root, dirs, files in os.walk(tools_dir):
            dirs[:] = [d for d in dirs if d not in ("__pycache__", "hoechstmass")]
            for fname in sorted(files):
                if not fname.endswith(".py") or fname.startswith("test_"):
                    continue
                fpath = os.path.join(root, fname)
                with open(fpath, "r", encoding="utf-8") as fh:
                    for lineno, line in enumerate(fh, start=1):
                        if bad_jql_re.search(line):
                            offenders.append(f"{os.path.relpath(fpath, tools_dir)}:{lineno}: {line.strip()}")
        self.assertEqual(offenders, [], f"Localized 'Verbesserung' in JQL issuetype filter: {offenders}")

    @tst("TST-PRO-186.3")
    def test_att11002_verbesserung_and_improvement_counted_persisted_printed_and_flagged(self):
        mixed_pool = [
            {"key": "ATT-11001", "fields": {"summary": "Bug fix", "labels": ["tier-a"], "issuetype": {"id": "10006", "name": "Bug"}}},
            {"key": "ATT-11002", "fields": {"summary": "New feat", "labels": ["tier-b"], "issuetype": {"id": "10007", "name": "Feature"}}},
            {"key": "ATT-11003", "fields": {"summary": "Localized Verbesserung", "labels": ["tier-a"], "issuetype": {"id": "10008", "name": "Verbesserung"}}},
            {"key": "ATT-11004", "fields": {"summary": "Canonical Improvement", "labels": ["tier-b"], "issuetype": {"name": "Improvement"}}},
            {"key": "ATT-11005", "fields": {"summary": "ID-only 10008", "labels": ["tier-c"], "issuetype": {"id": "10008"}}},
            {"key": "ATT-11009", "fields": {"summary": "Wochen Review & Retro - 2026-KW52", "labels": ["weekly-retro"], "issuetype": {"id": "10008", "name": "Verbesserung"}}},
        ]
        with tempfile.TemporaryDirectory() as tmpdir:
            meta_file = os.path.join(tmpdir, "weekly_qa_2026_KW52_pool.json")
            stdout_buf, stderr_buf = io.StringIO(), io.StringIO()
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://mock.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", return_value=mixed_pool), \
                 patch("jira_util.update_issue_description") as mock_upd, \
                 contextlib.redirect_stdout(stdout_buf), contextlib.redirect_stderr(stderr_buf):
                jira_util._run_draw_weekly_qa_sample_cli(
                    ["draw-weekly-qa-sample", "--week", "2026-KW52", "--ticket", "ATT-10935", "--persist", "--out-meta", meta_file],
                    active_role="qa",
                )
            with open(meta_file, "r", encoding="utf-8") as fh:
                loaded = json.load(fh)
            desc = mock_upd.call_args.args[1]

        self.assertEqual(loaded["population_size"], 5)
        self.assertEqual(loaded["issue_type_counts"], {"Bug": 1, "Feature": 1, "Verbesserung": 3})
        self.assertEqual(sum(loaded["issue_type_counts"].values()), loaded["population_size"])
        self.assertIn("*Issue Types (`N=5`)*: `Bug`=1, `Feature`=1, `Verbesserung`=3", desc)
        self.assertNotIn("warning: 0", desc)
        self.assertIn("issue_types=(Bug=1, Feature=1, Verbesserung=3)", stdout_buf.getvalue())
        self.assertEqual(stderr_buf.getvalue(), "")

        reproduced = jira_util.select_stratified_weekly_qa_sample(loaded["candidate_pool"], seed=loaded["seed"])
        self.assertEqual(reproduced["issue_type_counts"], loaded["issue_type_counts"])
        self.assertEqual(reproduced["selected_keys"], loaded["selected_keys"])
        self.assertEqual(reproduced["candidate_pool"], loaded["candidate_pool"])

        missing_verb_pool = [
            {"key": "ATT-11011", "fields": {"summary": "Bug only", "labels": ["tier-a"], "issuetype": {"id": "10006", "name": "Bug"}}},
            {"key": "ATT-11012", "fields": {"summary": "Feature only", "labels": ["tier-b"], "issuetype": {"id": "10007", "name": "Feature"}}},
        ]
        with tempfile.TemporaryDirectory() as tmpdir:
            meta_file = os.path.join(tmpdir, "weekly_qa_2026_KW52_missing.json")
            stdout_buf, stderr_buf = io.StringIO(), io.StringIO()
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://mock.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", return_value=missing_verb_pool), \
                 patch("jira_util.update_issue_description") as mock_upd, \
                 contextlib.redirect_stdout(stdout_buf), contextlib.redirect_stderr(stderr_buf):
                jira_util._run_draw_weekly_qa_sample_cli(
                    ["draw-weekly-qa-sample", "--week", "2026-KW52", "--ticket", "ATT-10935", "--persist", "--out-meta", meta_file],
                    active_role="qa",
                )
            with open(meta_file, "r", encoding="utf-8") as fh:
                loaded_missing = json.load(fh)
            desc_missing = mock_upd.call_args.args[1]

        self.assertEqual(loaded_missing["issue_type_counts"], {"Bug": 1, "Feature": 1, "Verbesserung": 0})
        self.assertIn("*(warning: 0 Verbesserung tickets in pool)*", desc_missing)
        self.assertIn("issue_types=(Bug=1, Feature=1, Verbesserung=0)", stdout_buf.getvalue())
        self.assertIn("Warning:", stderr_buf.getvalue())
        self.assertIn("Verbesserung", stderr_buf.getvalue())


class TestATT10503QuotaProbeCapAndTruncation(unittest.TestCase):
    """ATT-10503 (Q50-04): Raise quota_probe cap >=512, preserve separate probe IDs, and warn on truncation without mid-UUID cuts."""

    VALID_REPORT = (
        "*Pros (Was ist gut/gelungen?)*\nOK.\n\n"
        "*Cons / Auffälligkeiten / Defects Identified*\nNone.\n\n"
        "*Würdest du das freigeben? (Freigabe-Empfehlung)*\nJA — Freigabe empfohlen."
    )

    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_long_quota_probe_roundtrip_separate_probe_ids_and_truncation_warning(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        sonnet_id = "9df38fd0-72b6-4270-b013-112233445566"
        opus_id = "a4054600-02e8-4655-b75f-ac6902f9b3b3"
        rev_id = "b29ea435-a45b-4fab-b701-42fa8fb86af7"
        mock_cfg = {"JIRA_URL": "https://example.atlassian.net"}
        mock_req.return_value = {
            "fields": {
                "summary": "ATT-10503 quota_probe roundtrip",
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {"comments": []},
                "subtasks": [],
            }
        }

        # 1. >=250 and >400 char quota_probe with full UUIDs + Opus stall evidence survives roundtrip intact with zero warnings
        long_qp = (
            f"swarm(models,all=true)@2026-12-26T11:00:00Z:sonnet=100%,opus=100%;"
            f"3m_parallel_stalled_0_steps:claude-sonnet-5-5-high(M405)={sonnet_id}_0_steps_185s;"
            f"claude-opus-5-5-high(M402)={opus_id}_0_steps_185s_opus_stall_evidence_preserved;"
            f"extra_context=full_dual_probe_telemetry_verified_beyond_400_chars_" + ("x" * 100)
        )
        self.assertGreaterEqual(len(long_qp), 250)
        self.assertGreater(len(long_qp), 400)
        self.assertLessEqual(len(long_qp), 512)

        stderr_ok = io.StringIO()
        with contextlib.redirect_stderr(stderr_ok):
            norm_qp = jira_util.normalize_stage6_quota_probe(long_qp)
            res = jira_util.final_review_verdict(
                "ATT-10503", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe=long_qp, reviewer_conv_id=rev_id,
                sonnet_probe_conv_id=sonnet_id, opus_probe_conv_id=opus_id,
                probe_ts="2026-12-26T11:00:00Z", now_utc="2026-12-26T11:03:10Z",
                plan_model="MODEL_PLACEHOLDER_M532", metadata_resolver=lambda _cid: {},
            )
        self.assertEqual(res, "PASS")
        self.assertEqual(stderr_ok.getvalue(), "")
        self.assertEqual(norm_qp, long_qp)

        posted = mock_comment.call_args[0][1]
        parsed = jira_util.parse_stage6_provenance_from_comments([{"body": posted}])
        self.assertEqual(len(parsed), 1)
        row = parsed[0]
        self.assertEqual(row["quota_probe"], long_qp)
        self.assertIn(opus_id, row["quota_probe"])
        self.assertIn("opus_stall_evidence_preserved", row["quota_probe"])
        self.assertEqual(row["sonnet_probe_conv_id"], sonnet_id)
        self.assertEqual(row["opus_probe_conv_id"], opus_id)
        self.assertEqual(row["probe_conv_id"], sonnet_id)
        self.assertEqual(jira_util.extract_stage6_probe_ids(row), {"9df38fd0", "a4054600"})

        # 2. >512 char input emits stderr warning, avoids mid-UUID truncation, and keeps separate probe IDs intact
        mid_uuid_span = ("a" * 485) + f";opus_M402={opus_id};tail_evidence"
        self.assertGreater(len(mid_uuid_span), 512)
        stderr_warn = io.StringIO()
        with contextlib.redirect_stderr(stderr_warn):
            truncated = jira_util._sanitize_provenance_token(mid_uuid_span)
        self.assertIn("truncated token", stderr_warn.getvalue())
        self.assertLessEqual(len(truncated), 512)
        self.assertNotIn("a4054600-", truncated)
        self.assertEqual(truncated, "a" * 485)

        mock_comment.reset_mock()
        stderr_verdict = io.StringIO()
        with contextlib.redirect_stderr(stderr_verdict):
            res2 = jira_util.final_review_verdict(
                "ATT-10503", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe=mid_uuid_span, reviewer_conv_id=rev_id,
                sonnet_probe_conv_id=sonnet_id, opus_probe_conv_id=opus_id,
                probe_ts="2026-12-26T11:00:00Z", now_utc="2026-12-26T11:03:10Z",
                plan_model="MODEL_PLACEHOLDER_M532", metadata_resolver=lambda _cid: {},
            )
        self.assertEqual(res2, "PASS")
        self.assertIn("truncated token", stderr_verdict.getvalue())
        parsed2 = jira_util.parse_stage6_provenance_from_comments([{"body": mock_comment.call_args[0][1]}])[0]
        self.assertEqual(parsed2["sonnet_probe_conv_id"], sonnet_id)
        self.assertEqual(parsed2["opus_probe_conv_id"], opus_id)
        self.assertEqual(parsed2["probe_conv_id"], sonnet_id)


class TestATT10508ExportTestEvidenceLintFlags(unittest.TestCase):
    """ATT-10508 Bounce 1 (Finding 2): jira_util.py export-test-evidence parses and forwards --lint-* flags within 13,540 LoC."""

    def test_export_test_evidence_cli_forwards_lint_flags_and_enforces_errors(self):
        import subprocess
        import sys

        jira_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "jira_util.py")
        with open(jira_path, "r", encoding="utf-8") as fh:
            self.assertLessEqual(sum(1 for _ in fh), 13540)

        with tempfile.TemporaryDirectory() as tmp_root:
            results_dir = os.path.join(tmp_root, "test-results")
            out_dir = os.path.join(tmp_root, "out")
            os.makedirs(results_dir, exist_ok=True)
            with open(os.path.join(results_dir, "TEST-Sample.xml"), "w", encoding="utf-8") as fh:
                fh.write(
                    '<?xml version="1.0"?><testsuite tests="1" failures="0" errors="0" skipped="0" time="0.1">'
                    '<testcase name="testA" classname="Sample"/></testsuite>'
                )
            custom_xml = os.path.join(tmp_root, "custom-lint.xml")
            with open(custom_xml, "w", encoding="utf-8") as fh:
                fh.write('<?xml version="1.0" encoding="UTF-8"?><issues format="6"></issues>\n')
            custom_base = os.path.join(tmp_root, "custom-baseline.xml")
            with open(custom_base, "w", encoding="utf-8") as fh:
                fh.write('<?xml version="1.0" encoding="UTF-8"?><issues format="6"></issues>\n')

            res_ok = subprocess.run(
                [
                    sys.executable, jira_path, "export-test-evidence",
                    "--target", "generic_lint_cli",
                    "--repo-root", tmp_root,
                    "--test-results-dir", results_dir,
                    "--out-dir", out_dir,
                    "--no-kover",
                    "--min-tests", "1",
                    "--lint-status", "PASS",
                    "--lint-errors", "0",
                    "--lint-seconds", "12.5",
                    "--lint-xml", custom_xml,
                    "--lint-baseline", custom_base,
                ],
                capture_output=True, text=True, check=False, timeout=30,
            )
            self.assertEqual(res_ok.returncode, 0, res_ok.stderr)
            with open(os.path.join(out_dir, "generic_lint_cli.json"), "r", encoding="utf-8") as fh:
                data_ok = json.load(fh)
            self.assertEqual(data_ok["lint_status"], "PASS")
            self.assertEqual(data_ok["lint_errors"], 0)
            self.assertEqual(data_ok["lint_seconds"], 12.5)

            # Error XML forwarded via --lint-xml fails closed unless --allow-failure is passed
            with open(custom_xml, "w", encoding="utf-8") as fh:
                fh.write(
                    '<?xml version="1.0" encoding="UTF-8"?><issues format="6">'
                    '<issue id="NewApi" severity="Error" message="API 34"><location file="src/main/Foo.kt" line="7"/></issue>'
                    '</issues>\n'
                )
            res_fail = subprocess.run(
                [
                    sys.executable, jira_path, "export-test-evidence",
                    "--target", "generic_lint_cli",
                    "--repo-root", tmp_root,
                    "--test-results-dir", results_dir,
                    "--out-dir", out_dir,
                    "--no-kover",
                    "--min-tests", "1",
                    "--lint-seconds", "14.0",
                    "--lint-xml", custom_xml,
                ],
                capture_output=True, text=True, check=False, timeout=30,
            )
            self.assertNotEqual(res_fail.returncode, 0)
            self.assertIn("Android Lint failed", res_fail.stderr)


class TestATT10507RetroExtractionAndCeremonyHygiene(unittest.TestCase):
    """ATT-10507 (Q50-08): Delivery Summary heading extraction, empty-body warn/fail, ceremony labeling, deterministic close-retro assignee, and show_issue exemption."""

    def test_delivery_summary_extraction_handles_real_retro_headings_and_warns_or_fails_on_empty_body(self):
        repo_root = os.path.abspath(os.path.join(TOOLS_DIR, ".."))
        retros_dir = os.path.join(repo_root, "docs", "engineering", "retros")

        # 1. Real retro with standard Delivered Scope & Velocity Summary + table rows
        att9996 = os.path.join(retros_dir, "Sprint_Review_and_Retro_ATT-9996.md")
        out_9996 = jira_util.extract_retro_highlights_markdown(att9996, require_complete=True)
        self.assertIn("ATT-9990", out_9996)
        self.assertIn("Delivered Scope & Velocity Summary", out_9996)

        # 2. Real retros with Executive Summary headings & ### subsections extract real body (not heading-only)
        for fname, expected_tok in (
            ("Sprint_Review_and_Retro_ATT-10439.md", "Story Point Velocity"),
            ("Sprint_Review_and_Retro_ATT-10535.md", "Delivered Tickets"),
        ):
            fpath = os.path.join(retros_dir, fname)
            stderr_buf = io.StringIO()
            with patch("sys.stderr", stderr_buf):
                extracted = jira_util.extract_retro_highlights_markdown(fpath, require_complete=False)
            self.assertIn("h4. Delivery Summary", extracted)
            self.assertIn(expected_tok, extracted)
            self.assertNotIn("WARNING: Delivery Summary", stderr_buf.getvalue())

        # 3. Heading-only / placeholder Delivery Summary body warns loudly (non-strict) and fails loudly (strict & post-weekly-rollup)
        for bad_body in ("### Subheading Only Without Body", "TBD"):
            with tempfile.TemporaryDirectory() as tmpdir:
                bad_path = os.path.join(tmpdir, "Sprint_Review_and_Retro_ATT-10507.md")
                with open(bad_path, "w", encoding="utf-8") as fh:
                    fh.write(
                        "# Retro ATT-10507\n\n"
                        f"## 1. Delivered Scope & Velocity Summary\n{bad_body}\n\n"
                        "## 3. Retrospective Insights & Proposals\n- Proposal body with enough text.\n\n"
                        "## 4. QA Findings & Corrective Actions\n- QA Audit 2/2 COMPLIANT cleanly.\n\n"
                        "## 5. Per-Sprint Risk Review\n- RISK-001..012 stable and reviewed.\n"
                    )
                stderr_warn = io.StringIO()
                with patch("sys.stderr", stderr_warn):
                    non_strict = jira_util.extract_retro_highlights_markdown(bad_path, require_complete=False)
                self.assertIn("WARNING: Delivery Summary section missing or empty", stderr_warn.getvalue())
                self.assertNotIn("h4. Delivery Summary", non_strict)

                with self.assertRaises(ValueError) as ctx:
                    jira_util.extract_retro_highlights_markdown(bad_path, require_complete=True)
                self.assertIn("Delivery Summary", str(ctx.exception))

                stderr_rollup = io.StringIO()
                with patch("sys.stderr", stderr_rollup), \
                     patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                     patch("jira_util.jira_request", return_value={"values": [{"id": 1}]}), \
                     patch("jira_util.resolve_sprint_object", return_value={"id": 605, "name": "2026-12-26_01_Früh"}):
                    with self.assertRaises(SystemExit) as sysexit:
                        jira_util.post_weekly_retro_rollup(
                            sprint_arg="2026-12-26_01_Früh", retro_file=bad_path, role="coordinator"
                        )
                    self.assertNotEqual(sysexit.exception.code, 0)
                self.assertIn("Delivery Summary", stderr_rollup.getvalue())

    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    @patch("jira_util.add_to_active_sprint")
    @patch("jira_util.update_issue_description")
    @patch("jira_util.create_issue", return_value="ATT-10999")
    @patch("jira_util.add_label")
    @patch("jira_util.jira_request")
    def test_ensure_retro_ticket_adds_ceremony_label_idempotently(
        self, mock_req, mock_add_label, mock_create, _mock_desc, _mock_sprint_add, _mock_cfg
    ):
        def make_req(sprint_issues):
            def _fn(url, method="GET", payload=None, role="coordinator"):
                if url.endswith("/rest/agile/1.0/board"):
                    return {"values": [{"id": 1}]}
                if "/rest/agile/1.0/board/1/sprint" in url and "issue" not in url:
                    return {"values": [{"id": 605, "name": "2026-12-26_01_Früh", "state": "active"}]}
                if "/rest/agile/1.0/sprint/605/issue" in url:
                    return {"issues": sprint_issues, "total": len(sprint_issues)}
                return {}
            return _fn

        # 1. Existing retro ticket without 'ceremony' label -> adds 'ceremony'
        mock_req.side_effect = make_req([
            {
                "key": "ATT-10950",
                "fields": {
                    "summary": "Review & Retro - Schicht 2026-12-26_01_Früh",
                    "status": {"name": "Zu erledigen"},
                    "issuetype": {"name": "Feature", "subtask": False},
                    "labels": ["process", "retro"],
                },
            }
        ])
        self.assertEqual(jira_util.ensure_retro_ticket(role="coordinator"), "ATT-10950")
        mock_add_label.assert_called_once_with("ATT-10950", ["ceremony"], role="coordinator")
        mock_create.assert_not_called()

        # 2. Existing retro ticket already carrying 'ceremony' label -> idempotent no-op
        mock_add_label.reset_mock()
        mock_req.side_effect = make_req([
            {
                "key": "ATT-10950",
                "fields": {
                    "summary": "Review & Retro - Schicht 2026-12-26_01_Früh",
                    "status": {"name": "Zu erledigen"},
                    "issuetype": {"name": "Verbesserung", "subtask": False},
                    "labels": ["ceremony", "process", "retro"],
                },
            }
        ])
        self.assertEqual(jira_util.ensure_retro_ticket(role="coordinator"), "ATT-10950")
        mock_add_label.assert_not_called()

        # 3. Missing retro ticket -> create_issue receives 'ceremony' label
        mock_req.side_effect = make_req([])
        self.assertEqual(jira_util.ensure_retro_ticket(role="coordinator"), "ATT-10999")
        self.assertIn("ceremony", mock_create.call_args.kwargs["labels"])

    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    @patch("jira_util.jira_request")
    def test_close_retro_adds_ceremony_label_and_sets_coordinator_assignee_when_unassigned(
        self, mock_req, _mock_cfg
    ):
        def run_close(retro_labels, retro_assignee):
            label_puts = []
            assignee_puts = []
            retro_issue = {
                "key": "ATT-10950",
                "fields": {
                    "summary": "Review & Retro - Schicht 2026-12-26_01_Früh",
                    "issuetype": {"name": "Feature", "subtask": False},
                    "status": {"name": "Zu erledigen"},
                    "labels": list(retro_labels),
                    "assignee": retro_assignee,
                    "customfield_10020": [{"id": 605, "name": "2026-12-26_01_Früh", "state": "active"}],
                    "comment": {"comments": [{"body": "h2. Quantitative Sprint Process Metrics (PA 4.1 & PA 4.2)"}]},
                },
            }

            def fake_req(url, method="GET", payload=None, role="coordinator"):
                if "/rest/api/2/issue/ATT-10950/assignee" in url and method == "PUT":
                    assignee_puts.append(payload)
                    return {}
                if "/rest/api/2/issue/ATT-10950" in url and "/transitions" not in url and "/comment" not in url:
                    if method == "PUT":
                        label_puts.append(payload)
                        return {}
                    return retro_issue
                if "/rest/api/3/search/jql" in url or "/rest/api/2/search" in url:
                    return {
                        "issues": [{
                            "key": "ATT-10812",
                            "fields": {
                                "summary": "Wochen Review & Retro - 2026-KW52",
                                "status": {"name": "Zu erledigen"},
                                "labels": ["weekly-retro"],
                            },
                        }],
                        "isLast": True,
                    }
                if "/rest/api/3/issue/ATT-10812/comment" in url:
                    return {
                        "comments": [{
                            "author": {"accountId": jira_util.ROLE_ACCOUNT_IDS["coordinator"], "displayName": "AI Coordinator"},
                            "body": (
                                "h3. [Schicht-Retro-Rollup: 2026-12-26_01_Früh] (ATT-10950)\n"
                                "h4. Delivery Summary\n* Delivered 2/2 tickets cleanly onto sprint branch.\n"
                                "h4. Proposals & Retrospective Insights\n* Proposal P1: Deterministic close-retro assignee.\n"
                                "h4. QA Findings & Corrective Actions\n* QA Audit 2/2 COMPLIANT with zero open CAs.\n"
                                "h4. Risk Review\n* RISK-001..012 reviewed and stable with zero High-exposure risks."
                            ),
                        }],
                        "total": 1,
                    }
                if "/rest/api/3/issue/ATT-10950/transitions" in url:
                    if method == "GET":
                        return {"transitions": [{"id": "41", "name": "Erledigt", "to": {"name": "Erledigt"}}]}
                    return {}
                return {}

            mock_req.side_effect = fake_req
            with tempfile.TemporaryDirectory() as tmpdir:
                rdir = os.path.join(tmpdir, "docs", "engineering", "retros")
                os.makedirs(rdir, exist_ok=True)
                with open(os.path.join(rdir, "Sprint_Review_and_Retro_ATT-10950.md"), "w", encoding="utf-8") as fh:
                    fh.write("# Retro\n\n## 1. Delivery Summary\n- Done.\n")
                self.assertTrue(jira_util.close_retro_ticket("ATT-10950", role="coordinator", repo_root=tmpdir))
            return label_puts, assignee_puts

        # Unassigned without ceremony label -> sets ceremony label and coordinator accountId
        lbl_puts, asgn_puts = run_close([], None)
        self.assertEqual(lbl_puts, [{"fields": {"labels": ["ceremony"]}}])
        self.assertEqual(asgn_puts, [{"accountId": jira_util.ROLE_ACCOUNT_IDS["coordinator"]}])

        # Already labeled & assigned -> preserves existing assignee and skips redundant label PUT
        lbl_puts2, asgn_puts2 = run_close(["ceremony", "retro"], {"accountId": "existing-coord-id"})
        self.assertEqual(lbl_puts2, [])
        self.assertEqual(asgn_puts2, [])

    @patch("sys.stdout", new_callable=io.StringIO)
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_show_issue_suppresses_fixversion_warning_on_completed_ceremony_ticket(
        self, _mock_cfg, mock_req, mock_stdout
    ):
        mock_req.return_value = {
            "key": "ATT-10950",
            "fields": {
                "summary": "Review & Retro - Schicht 2026-12-26_01_Früh",
                "issuetype": {"name": "Feature", "subtask": False},
                "status": {"name": "Erledigt"},
                "labels": ["ceremony"],
                "fixVersions": [],
                "description": "Ceremony retro",
                "comment": {"comments": []},
            },
        }
        jira_util.show_issue("ATT-10950")
        out = mock_stdout.getvalue()
        self.assertIn("Exempt: Ceremony ticket", out)
        self.assertNotIn("WARNING: Mandatory field missing", out)


class TestAtt10282JiraModularizationAndHygiene(unittest.TestCase):
    """ATT-10282 / TST-PRO-188.1, .3, .5: LoC budgets, zero silent except: pass, dual-alias facade, pinned clocks, zero pytest."""

    @tst("TST-PRO-188.1")
    def test_jira_modularization_loc_zero_silent_except_and_dual_alias_facade(self):
        import ast
        import glob
        import tools.jira_util as pkg_jira_util

        facade_path = os.path.join(TOOLS_DIR, "jira_util.py")
        submodules = sorted(glob.glob(os.path.join(TOOLS_DIR, "_jira", "*.py")))
        self.assertGreaterEqual(len(submodules), 8)
        with open(facade_path, encoding="utf-8") as fh:
            facade_loc = len(fh.read().splitlines())
        self.assertLessEqual(facade_loc, 4500, f"tools/jira_util.py LoC {facade_loc} > 4500")

        silent = []
        for path in [facade_path] + submodules:
            with open(path, encoding="utf-8") as fh:
                lines = fh.read().splitlines()
            if path != facade_path:
                self.assertLessEqual(len(lines), 1500, f"{path} LoC {len(lines)} > 1500")
            tree = ast.parse("\n".join(lines), filename=path)
            for node in ast.walk(tree):
                if isinstance(node, ast.ExceptHandler) and len(node.body) == 1 and isinstance(node.body[0], ast.Pass):
                    silent.append(f"{os.path.basename(path)}:{node.lineno}")
        self.assertEqual(silent, [], f"Silent except: pass found: {silent}")

        # Dual-alias patch symmetry: patching tools.jira_util.get_config intercepts jira_util submodules
        with patch.object(pkg_jira_util, "get_config", return_value={"JIRA_URL": "https://dual-alias.test"}):
            from _jira.diagnostics import ju as _ju_proxy
            self.assertEqual(_ju_proxy.get_config()["JIRA_URL"], "https://dual-alias.test")

        # Visible WARNING diagnostics to stderr (never silent no-op debug with zero handlers)
        from _jira.diagnostics import _log_swallowed_exception as _ju_log
        err_buf = io.StringIO()
        with patch("sys.stderr", err_buf):
            _ju_log("test_ctx", RuntimeError("synthetic boom"))
        self.assertIn("WARNING", err_buf.getvalue())
        self.assertIn("synthetic boom", err_buf.getvalue())

        # Fresh-interpreter standalone test of synthetic jira_util exec (test_host_memory_hygiene AC2)
        proc = subprocess.run(
            [
                sys.executable,
                "-m",
                "unittest",
                "tools.test_host_memory_hygiene.TestHostMemoryHygiene.test_ac2_notify_po_jira_ticket_cli_args_parse_in_real_jira_util",
            ],
            cwd=REPO_ROOT,
            capture_output=True,
            text=True,
            timeout=30,
            check=False,
        )
        self.assertEqual(proc.returncode, 0, f"Standalone synthetic jira_util CLI exec failed:\n{proc.stderr}")

    @tst("TST-PRO-188.1")
    def test_synthetic_facade_never_leaks_into_real_jira_util_across_modules(self):
        """Regression test (ATT-10282): synthetic exec facade mutations must never leak into real jira_util lookups."""
        import importlib.util
        from _jira import diagnostics as jira_diag

        jira_util_path = os.path.join(TOOLS_DIR, "jira_util.py")
        spec = importlib.util.spec_from_file_location("jira_util_leak_probe_mod", jira_util_path)
        syn_mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(syn_mod)
        try:
            leaked_fn = lambda *a, **kw: "ATT-10999"
            syn_mod.create_issue = leaked_fn

            # Even WITHOUT calling unregister_facade, canonical sys.modules['jira_util'] wins over _REGISTERED_FACADES.
            self.assertIsNot(jira_diag._facade_attr("create_issue"), leaked_fn)
            self.assertIs(jira_diag._facade_attr("create_issue"), jira_util.create_issue)

            # Explicit active_facade still honors the synthetic module strictly inside its context manager.
            with jira_diag.active_facade(syn_mod.__dict__):
                self.assertIs(jira_diag._facade_attr("create_issue"), leaked_fn)
            self.assertIs(jira_diag._facade_attr("create_issue"), jira_util.create_issue)

            # Explicit patch on canonical jira_util still intercepts ju.create_issue cleanly.
            patched_fn = lambda *a, **kw: "ATT-PATCHED"
            with patch.object(jira_util, "create_issue", patched_fn):
                self.assertIs(jira_diag.ju.create_issue, patched_fn)
            self.assertIs(jira_diag.ju.create_issue, jira_util.create_issue)
        finally:
            jira_diag.unregister_facade(syn_mod.__dict__)
        remaining_ids = [id(object.__getattribute__(r, "_mapping")) for r in jira_diag._REGISTERED_FACADES]
        self.assertNotIn(id(syn_mod.__dict__), remaining_ids)

        # Cross-module same-process execution: test_host_memory_hygiene followed by create_issue tests in
        # test_jira_accounts and test_jira_util must execute with zero leaked ATT-10999 stubs.
        proc = subprocess.run(
            [
                sys.executable,
                "-m",
                "unittest",
                "tools.test_host_memory_hygiene.TestHostMemoryHygiene.test_ac2_notify_po_jira_ticket_cli_args_parse_in_real_jira_util",
                "tools.test_jira_accounts.TestSup9ProblemResolution.test_tst_pro_121_4_process_escape_bug_deduplication_and_revision_hook",
                "tools.test_jira_util.TestWeeklyPlayStoreBetaOptionA.test_weekly_play_store_beta_ticket_omits_human_execution_and_uses_option_a_runbook",
            ],
            cwd=REPO_ROOT,
            capture_output=True,
            text=True,
            timeout=60,
            check=False,
        )
        # Note: if either downstream test name ever renames, fall back check is explicit in assertEqual.
        self.assertEqual(
            proc.returncode,
            0,
            f"Same-process cross-module unittest failed (facade leak regression):\nSTDOUT:\n{proc.stdout}\nSTDERR:\n{proc.stderr}",
        )

    @tst("TST-PRO-188.3")
    def test_zero_unpinned_datetime_now_in_jira_test_suites(self):
        import ast

        offenders = []
        for rel in ("tools/test_jira_util.py", "tools/test_jira_accounts.py"):
            path = os.path.join(REPO_ROOT, rel)
            with open(path, encoding="utf-8") as fh:
                tree = ast.parse(fh.read(), filename=path)
            for node in ast.walk(tree):
                if (
                    isinstance(node, ast.Call)
                    and isinstance(node.func, ast.Attribute)
                    and node.func.attr == "now"
                    and (
                        (isinstance(node.func.value, ast.Name) and node.func.value.id == "datetime")
                        or (isinstance(node.func.value, ast.Attribute) and node.func.value.attr == "datetime")
                    )
                ):
                    offenders.append(f"{rel}:{node.lineno}")
        self.assertEqual(offenders, [], f"Unpinned datetime.now() calls found: {offenders}")

    @tst("TST-PRO-188.5")
    def test_zero_pytest_invocations_in_tools_and_agent_skills(self):
        import glob

        pytest_word = "py" + "test"
        hits = []
        scan_files = sorted(glob.glob(os.path.join(TOOLS_DIR, "*.py")))
        for root_dir in (os.path.join(REPO_ROOT, ".agents", "skills"), os.path.join(REPO_ROOT, ".agents", "rules")):
            for dirpath, _, filenames in os.walk(root_dir):
                for fn in filenames:
                    if fn.endswith(".md"):
                        scan_files.append(os.path.join(dirpath, fn))
        for path in scan_files:
            if os.path.basename(path).startswith("test_"):
                continue
            with open(path, encoding="utf-8") as fh:
                txt = fh.read()
            if re.search(rf"\b{pytest_word}\b", txt):
                hits.append(os.path.relpath(path, REPO_ROOT))
        self.assertEqual(hits, [], f"Unexpected {pytest_word} references found: {hits}")

    @tst("TST-PRO-190.2")
    def test_po_away_suppresses_monday_po_session_routing_and_annotates_handoff_preserving_453(self):
        """TST-PRO-190.2 / ATT-10665: PO_AWAY suppresses Monday PO-session routing (force=False), annotates post_schicht_handoff (<=15 lines), and keeps archive_po_acceptance (453) working."""
        import po_weekly_session

        with tempfile.TemporaryDirectory() as tmp:
            sessions = os.path.join(tmp, "po_sessions.jsonl")
            po_weekly_session.set_po_away_window("2026-12-28", "2027-01-10", note="Winter break", po_sessions_path=sessions)

            # 1. ensure_weekly_po_session_ticket suppresses routing during PO_AWAY without touching Jira
            with patch("jira_util.paged_jql_search", side_effect=AssertionError("Must not query/route Jira while PO_AWAY")):
                res = jira_util.ensure_weekly_po_session_ticket(
                    role="coordinator", force=False, now=date(2027, 1, 4), po_sessions_path=sessions,
                )
            self.assertIsNone(res)

            # 2. post_schicht_handoff annotates PLANNED_ABSENCE within <= 15 lines
            posted_bodies = []
            with patch("jira_util.ensure_weekly_retro_ticket", return_value="ATT-11020"), \
                 patch("jira_util.find_weekly_rollup_comment", return_value=None), \
                 patch("jira_util.add_comment", side_effect=lambda k, b, role="coordinator": posted_bodies.append(b)):
                out = jira_util.post_schicht_handoff(
                    schicht_name="2026-12-30_01_Früh", develop_sha="abcdef123456",
                    delivered=["ATT-10665"], archived_453=1, po_sessions_path=sessions,
                )
            self.assertTrue(out["posted"])
            self.assertEqual(len(posted_bodies), 1)
            non_empty = [ln for ln in posted_bodies[0].splitlines() if ln.strip()]
            self.assertLessEqual(len(non_empty), 15)
            self.assertIn("PLANNED_ABSENCE", posted_bodies[0])
            self.assertIn("453", posted_bodies[0])

            # 3. archive_po_acceptance continues queuing finished Final Review (Human) tickets into 453 unaffected
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.jira_request", return_value={"values": [{"id": 1}]}), \
                 patch("jira_util.resolve_sprint_object", return_value={"id": 617, "name": "2026-12-30_01_Früh"}), \
                 patch("jira_util.fetch_all_sprint_issues", return_value=[{
                     "key": "ATT-10665",
                     "fields": {"summary": "Done ticket", "status": {"name": "Final Review (Human)"}, "issuetype": {"subtask": False}, "labels": ["tier-a"]},
                 }]), \
                 patch("jira_util.move_issues_to_sprint_guarded", return_value=["ATT-10665"]) as mock_move:
                moved = jira_util.archive_po_acceptance(sprint_arg="617", role="coordinator")
            self.assertEqual(moved, ["ATT-10665"])
            mock_move.assert_called_once_with(jira_util.PO_REVIEW_QUEUE_SPRINT_ID, ["ATT-10665"], role="coordinator", source_sprint_id=617)


class TestATT11028BounceOutageProbeChronology(unittest.TestCase):
    """ATT-11028 / TST-PRO-193.1 & TST-PRO-193.3: Resumed Stage 6 bounce refreshed outage-probe chronology & skill verifier smoke."""

    VALID_REPORT = TestATT10789DualProbeHygieneAndModelEnum.VALID_REPORT

    @tst("TST-PRO-193.1")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.assign_issue")
    @patch("jira_util._enforce_auto_gate_before_stage6")
    @patch("jira_util.jira_request")
    def test_resumed_bounce_reviewer_refreshed_outage_probe_chronology(
        self, mock_req, _mock_ag, _mock_assign, _mock_comment, _mock_trans
    ):
        mock_cfg = {"JIRA_URL": "https://example.atlassian.net"}
        rev_id = "3333cccc-0000-0000-0000-000000011028"
        other_rev_id = "4444dddd-0000-0000-0000-000000011028"
        sonnet_old = "1111aaaa-0000-0000-0000-000000000001"
        opus_old = "2222bbbb-0000-0000-0000-000000000002"
        sonnet_new = "5555eeee-0000-0000-0000-000000000101"
        opus_new = "6666ffff-0000-0000-0000-000000000102"

        def _bounce_comment(conv_id, created_ts, bounce_num=1):
            c = {
                "body": (
                    f"[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    f"independent=false fallback=anthropic_upstream_outage sonnet_probe_conv_id={sonnet_old} "
                    f"opus_probe_conv_id={opus_old} probe_ts=2026-12-29T09:35:00Z conv_id={conv_id} "
                    f"plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                    f"[FINAL REVIEW (AGENT) — BOUNCE {bounce_num}/5]\n\nNeeds fix."
                )
            }
            if created_ts is not None:
                c["created"] = created_ts
            return c

        def _set_comments(comment_list):
            mock_req.return_value = {
                "fields": {
                    "summary": "Tier-A bounce re-review chronology",
                    "issuetype": {"subtask": False},
                    "status": {"name": "Final Review (Agent)"},
                    "labels": ["tier-a"],
                    "comment": {"comments": comment_list},
                    "subtasks": [],
                }
            }

        def _make_resolver(rev_ts, s_ts, o_ts, target_rev=rev_id, s_id=sonnet_new, o_id=opus_new):
            mapping = {
                target_rev: {"plan_model": "MODEL_PLACEHOLDER_M532", "created_at": rev_ts},
                s_id: {"plan_model": "MODEL_PLACEHOLDER_M405", "planner_steps": 0, "created_at": s_ts},
                o_id: {"plan_model": "MODEL_PLACEHOLDER_M402", "planner_steps": 0, "created_at": o_ts},
            }
            return lambda cid: mapping.get(cid, {})

        def _call(
            resolver,
            probe_ts="2026-12-29T12:58:00Z",
            now_utc="2026-12-29T13:02:00Z",
            cb=False,
            target_rev=rev_id,
            s_id=sonnet_new,
            o_id=opus_new,
        ):
            return jira_util.final_review_verdict(
                "ATT-11028", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet=0steps;opus=0steps", reviewer_conv_id=target_rev,
                sonnet_probe_conv_id=s_id, opus_probe_conv_id=o_id,
                probe_ts=probe_ts, circuit_breaker=cb, now_utc=now_utc,
                plan_model="MODEL_PLACEHOLDER_M532", metadata_resolver=resolver,
            )

        # 1. Resumed reviewer R with prior BOUNCE 1/5 PASSES with refreshed post-bounce probes (>= 180s, <= 60m)
        _set_comments([_bounce_comment(rev_id, "2026-12-29T10:05:00.000+0000")])
        self.assertEqual(
            _call(
                _make_resolver("2026-12-29T09:39:00Z", "2026-12-29T12:58:00Z", "2026-12-29T12:58:00Z"),
                probe_ts="2026-12-29T12:58:00Z", now_utc="2026-12-29T13:01:00Z", cb=False,
            ),
            "PASS",
        )
        # Also passes > 5m later with --circuit-breaker within 60m window
        self.assertEqual(
            _call(
                _make_resolver("2026-12-29T09:39:00Z", "2026-12-29T12:58:00Z", "2026-12-29T12:58:00Z"),
                probe_ts="2026-12-29T12:58:00Z", now_utc="2026-12-29T13:15:00Z", cb=True,
            ),
            "PASS",
        )

        # 2. Same-window pre-bounce probe reuse (p_dt <= rev_dt - 180s, within 60m) still passes cleanly
        self.assertEqual(
            _call(
                _make_resolver("2026-12-29T09:39:00Z", "2026-12-29T09:35:00Z", "2026-12-29T09:35:00Z", s_id=sonnet_old, o_id=opus_old),
                probe_ts="2026-12-29T09:35:00Z", now_utc="2026-12-29T10:25:00Z", cb=True, s_id=sonnet_old, o_id=opus_old,
            ),
            "PASS",
        )

        # 3. Multi-bounce ticket requires probe strictly AFTER the LATEST bounce timestamp
        _set_comments([
            _bounce_comment(rev_id, "2026-12-29T10:05:00.000+0000", bounce_num=1),
            _bounce_comment(rev_id, "2026-12-29T11:30:00.000+0000", bounce_num=2),
        ])
        with self.assertRaises(SystemExit) as cm_mid_bounce:
            _call(
                _make_resolver("2026-12-29T09:39:00Z", "2026-12-29T11:00:00Z", "2026-12-29T11:00:00Z"),
                probe_ts="2026-12-29T11:00:00Z", now_utc="2026-12-29T11:45:00Z", cb=True,
            )
        self.assertEqual(cm_mid_bounce.exception.code, 1)
        self.assertEqual(
            _call(
                _make_resolver("2026-12-29T09:39:00Z", "2026-12-29T12:58:00Z", "2026-12-29T12:58:00Z"),
                probe_ts="2026-12-29T12:58:00Z", now_utc="2026-12-29T13:02:00Z",
            ),
            "PASS",
        )

        # 4. First-time reviewer (no prior bounce comments) MUST still reject probe after reviewer
        _set_comments([])
        with self.assertRaises(SystemExit) as cm_first:
            _call(_make_resolver("2026-12-29T09:39:00Z", "2026-12-29T12:58:00Z", "2026-12-29T12:58:00Z"))
        self.assertEqual(cm_first.exception.code, 1)

        # 5. Different replacement reviewer (conv_id != prior bounce conv_id) MUST still be rejected
        _set_comments([_bounce_comment(rev_id, "2026-12-29T10:05:00.000+0000")])
        with self.assertRaises(SystemExit) as cm_other:
            _call(
                _make_resolver("2026-12-29T09:39:00Z", "2026-12-29T12:58:00Z", "2026-12-29T12:58:00Z", target_rev=other_rev_id),
                target_rev=other_rev_id,
            )
        self.assertEqual(cm_other.exception.code, 1)

        # 6. Bounce comment missing/unparseable created timestamp fails closed
        _set_comments([_bounce_comment(rev_id, None)])
        with self.assertRaises(SystemExit) as cm_no_ts:
            _call(_make_resolver("2026-12-29T09:39:00Z", "2026-12-29T12:58:00Z", "2026-12-29T12:58:00Z"))
        self.assertEqual(cm_no_ts.exception.code, 1)

        # 7. Refreshed probe under-stalled (< 180s), future, expired (> 60m), or mixed asymmetric probe MUST fail
        _set_comments([_bounce_comment(rev_id, "2026-12-29T10:05:00.000+0000")])
        for label, s_ts, o_ts, p_ts, now_ts, cb_flag in (
            ("under_180s", "2026-12-29T12:58:00Z", "2026-12-29T12:58:00Z", "2026-12-29T12:58:00Z", "2026-12-29T13:00:59Z", False),
            ("future_probe", "2026-12-29T13:05:00Z", "2026-12-29T13:05:00Z", "2026-12-29T13:01:00Z", "2026-12-29T13:02:00Z", False),
            ("expired_over_60m", "2026-12-29T11:50:00Z", "2026-12-29T11:50:00Z", "2026-12-29T12:58:00Z", "2026-12-29T13:02:00Z", False),
            ("pre_bounce_probe", "2026-12-29T09:50:00Z", "2026-12-29T09:50:00Z", "2026-12-29T12:58:00Z", "2026-12-29T13:02:00Z", False),
            ("asymmetric_opus_pre_bounce", "2026-12-29T12:58:00Z", "2026-12-29T09:50:00Z", "2026-12-29T12:58:00Z", "2026-12-29T13:02:00Z", False),
        ):
            with self.subTest(case=label):
                with self.assertRaises(SystemExit) as cm_bad:
                    _call(
                        _make_resolver("2026-12-29T09:39:00Z", s_ts, o_ts),
                        probe_ts=p_ts, now_utc=now_ts, cb=cb_flag,
                    )
                self.assertEqual(cm_bad.exception.code, 1)

    @tst("TST-PRO-193.3")
    def test_verify_skills_passes_after_att11028_skill_updates(self):
        """TST-PRO-193.3: Behavioral verify_skills() smoke passes across all registered skills with zero live-markdown grep."""
        import verify_skills
        with patch("sys.stdout", io.StringIO()):
            self.assertTrue(verify_skills.verify_skills(workspace_root=REPO_ROOT))


class TestATT11007HandoffCacheAndWeekBackfill(unittest.TestCase):
    """ATT-11007 / REQ-PRO-197.1 / TST-PRO-197.1: post-schicht-handoff cache & completeDate-anchored week backfill."""

    @tst("TST-PRO-197.1")
    def test_post_schicht_handoff_writes_host_cache_and_week_backfill_uses_complete_date(self):
        import sprint_metrics as sm

        with tempfile.TemporaryDirectory() as tmp:
            cache_path = os.path.join(tmp, "schicht_metrics_cache.jsonl")
            # 1. post_schicht_handoff writes lightweight throughput + MAN.3.BP8 timebox into explicit cache
            with patch.object(jira_util, "ensure_weekly_retro_ticket", return_value="ATT-10812"), \
                 patch.object(jira_util, "find_weekly_rollup_comment", return_value=None), \
                 patch.object(jira_util, "add_comment"):
                res = jira_util.post_schicht_handoff(
                    schicht_name="2026-12-25_02_Spät",
                    develop_sha="1234567890ab",
                    tier2_mode="daily",
                    tier2_status="PASS",
                    delivered=["ATT-100", "ATT-101"],
                    delivered_sp="5.0",
                    wip=["ATT-102"],
                    archived_453=2,
                    sprint_id=603,
                    metrics_cache_path=cache_path,
                    recorded_at="2026-12-25T21:59:25Z",
                )
            self.assertTrue(res["posted"])
            self.assertEqual(res["metrics_cache_path"], cache_path)
            cached = sm.load_schicht_metrics_cache(cache_path=cache_path)
            self.assertEqual(len(cached), 1)
            self.assertEqual(cached[0]["sprint_name"], "2026-12-25_02_Spät")
            self.assertEqual(cached[0]["throughput"]["completed_tickets"], 2)
            self.assertEqual(cached[0]["throughput"]["completed_story_points"], 5.0)
            self.assertEqual(cached[0]["schedule_timebox"]["status"], "DEVIATION")

            # 2. backfill_week_process_metrics skips already-recorded shift and backfills missing shift using completeDate
            metrics_dir = os.path.join(tmp, "docs", "engineering", "metrics")
            os.makedirs(metrics_dir, exist_ok=True)
            pm_path = os.path.join(metrics_dir, "process_metrics.jsonl")
            with open(pm_path, "w", encoding="utf-8") as fh:
                fh.write(json.dumps({"sprint_id": 602, "sprint_name": "2026-12-25_01_Früh", "throughput": {"completed_tickets": 1, "completed_story_points": 2.0, "total_story_points": 2.0}, "quality_gates": {"gates": {}}}) + "\n")

            fake_sprints = [
                {"id": 602, "name": "2026-12-25_01_Früh", "completeDate": "2026-12-25T14:19:00.000Z"},
                {"id": 603, "name": "2026-12-25_02_Spät", "completeDate": "2026-12-25T21:59:25.000Z"},
                {"id": 611, "name": "2026-12-28_01_Früh", "completeDate": "2026-12-28T14:15:00.000Z"},  # KW53, excluded
            ]
            fake_issues = [{
                "key": "ATT-9001",
                "fields": {
                    "summary": "Delivered feature",
                    "status": {"name": "Final Review (Human)"},
                    "issuetype": {"name": "Feature", "subtask": False},
                    "priority": {"name": "Medium"},
                    "labels": ["tier-b"],
                    "subtasks": [],
                    "comment": {"comments": []},
                    "issuelinks": [],
                    jira_util.STORY_POINTS_FIELD: 3.0,
                },
            }]

            def fake_req(url, **_kw):
                if url.endswith("/rest/agile/1.0/board"):
                    return {"values": [{"id": 1}]}
                if "/sprint?state=closed" in url:
                    return {"values": fake_sprints, "isLast": True}
                return {}

            with patch.object(jira_util, "get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch.object(jira_util, "jira_request", side_effect=fake_req), \
                 patch.object(jira_util, "fetch_all_sprint_issues", return_value=fake_issues), \
                 patch.object(jira_util, "_fetch_po_review_followup_types", return_value={}):
                bf_res = jira_util.backfill_week_process_metrics("2026-KW52", role="coordinator", repo_root=tmp, cache_path=cache_path)

            self.assertEqual(bf_res["total_closed_sprints"], 2)
            self.assertEqual(bf_res["skipped_count"], 1)
            self.assertEqual(bf_res["recorded_count"], 1)
            self.assertEqual(bf_res["recorded"][0]["sprint_name"], "2026-12-25_02_Spät")
            self.assertEqual(bf_res["recorded"][0]["timebox_status"], "DEVIATION")
            self.assertAlmostEqual(bf_res["recorded"][0]["overrun_minutes"], 59.4, places=1)

    @tst("TST-PRO-197.1")
    def test_post_schicht_handoff_retry_preserves_original_cache_timestamp_and_force_backfill_slices_history(self):
        """Stage 6 Bounce 1/5 regression: retry never overwrites authentic close timestamp; --force slices preceding history & upserts in-place."""
        import sprint_metrics as sm

        with tempfile.TemporaryDirectory() as tmp:
            cache_path = os.path.join(tmp, "schicht_metrics_cache.jsonl")
            # 1. First handoff closes within timebox (+15m); duplicate retry 3h later MUST NOT overwrite cached timestamp/status
            with patch.object(jira_util, "ensure_weekly_retro_ticket", return_value="ATT-10812"), \
                 patch.object(jira_util, "find_weekly_rollup_comment", side_effect=[None, {"id": "77", "text": "[Schicht-Handoff: 2026-12-25_02_Spät]"}]), \
                 patch.object(jira_util, "add_comment"):
                r1 = jira_util.post_schicht_handoff(
                    schicht_name="2026-12-25_02_Spät", delivered=["ATT-1"], delivered_sp="2.0",
                    metrics_cache_path=cache_path, recorded_at="2026-12-25T21:15:00Z",
                )
                r2 = jira_util.post_schicht_handoff(
                    schicht_name="2026-12-25_02_Spät", delivered=["ATT-1"], delivered_sp="2.0",
                    metrics_cache_path=cache_path, recorded_at="2026-12-26T00:15:00Z",
                )
            self.assertTrue(r1["posted"])
            self.assertFalse(r2["posted"])
            cached = sm.load_schicht_metrics_cache(cache_path=cache_path)
            self.assertEqual(len(cached), 1)
            self.assertEqual(cached[0]["recorded_at"], "2026-12-25T21:15:00+00:00")
            self.assertEqual(cached[0]["schedule_timebox"]["status"], "WITHIN_TIMEBOX")
            self.assertEqual(r2["metrics_record"]["schedule_timebox"]["status"], "WITHIN_TIMEBOX")

            # 2. --force re-backfill slices strictly preceding history (excludes stale self & future KW53) and upserts in-place
            metrics_dir = os.path.join(tmp, "docs", "engineering", "metrics")
            os.makedirs(metrics_dir, exist_ok=True)
            pm_path = os.path.join(metrics_dir, "process_metrics.jsonl")
            seed_rows = [
                {"sprint_id": 601, "sprint_name": "2026-12-24_03_Nacht", "recorded_at": "2026-12-25T04:11:00+00:00", "throughput": {"completed_tickets": 1, "completed_story_points": 2.0, "total_story_points": 2.0}, "problem_trends": {"total_bugs": 1, "open_bugs": 0, "closed_bugs": 1, "fixed_awaiting_human": 0, "resolution_rate_percent": 100.0}, "quality_gates": {"gates": {}}},
                {"sprint_id": 602, "sprint_name": "2026-12-25_01_Früh", "recorded_at": "2026-12-25T14:19:00+00:00", "throughput": {"completed_tickets": 99, "completed_story_points": 99.0, "total_story_points": 99.0}, "problem_trends": {"total_bugs": 9, "open_bugs": 9, "closed_bugs": 0, "fixed_awaiting_human": 0, "resolution_rate_percent": 0.0}, "quality_gates": {"gates": {}}},
                {"sprint_id": 603, "sprint_name": "2026-12-25_02_Spät", "recorded_at": "2026-12-25T21:59:00+00:00", "throughput": {"completed_tickets": 88, "completed_story_points": 88.0, "total_story_points": 88.0}, "problem_trends": {"total_bugs": 8, "open_bugs": 8, "closed_bugs": 0, "fixed_awaiting_human": 0, "resolution_rate_percent": 0.0}, "quality_gates": {"gates": {}}},
                {"sprint_id": 611, "sprint_name": "2026-12-28_01_Früh", "recorded_at": "2026-12-28T14:15:00+00:00", "throughput": {"completed_tickets": 7, "completed_story_points": 14.0, "total_story_points": 14.0}, "problem_trends": {"total_bugs": 7, "open_bugs": 0, "closed_bugs": 7, "fixed_awaiting_human": 0, "resolution_rate_percent": 100.0}, "quality_gates": {"gates": {}}},
            ]
            with open(pm_path, "w", encoding="utf-8") as fh:
                for row in seed_rows:
                    fh.write(json.dumps(row) + "\n")

            fake_sprints = [
                {"id": 602, "name": "2026-12-25_01_Früh", "completeDate": "2026-12-25T14:19:00.000Z"},
                {"id": 603, "name": "2026-12-25_02_Spät", "completeDate": "2026-12-25T21:59:25.000Z"},
                {"id": 611, "name": "2026-12-28_01_Früh", "completeDate": "2026-12-28T14:15:00.000Z"},
            ]
            seen_histories = {}
            orig_parse = jira_util.parse_sprint_gate_metrics

            def spy_parse(parent_issues, sprint_info, **kwargs):
                seen_histories[sprint_info["id"]] = [
                    (h.get("sprint_id"), (h.get("problem_trends") or {}).get("total_bugs"))
                    for h in (kwargs.get("history") or [])
                ]
                return orig_parse(parent_issues, sprint_info, **kwargs)

            def fake_req(url, **_kw):
                if url.endswith("/rest/agile/1.0/board"):
                    return {"values": [{"id": 1}]}
                if "/sprint?state=closed" in url:
                    return {"values": fake_sprints, "isLast": True}
                return {}

            fake_issue = [{
                "key": "ATT-9100",
                "fields": {
                    "summary": "Clean bug fix",
                    "status": {"name": "Final Review (Human)"},
                    "issuetype": {"name": "Bug", "subtask": False},
                    "priority": {"name": "Medium"},
                    "labels": ["tier-b"],
                    "subtasks": [],
                    "comment": {"comments": []},
                    "issuelinks": [],
                    jira_util.STORY_POINTS_FIELD: 2.0,
                },
            }]
            with patch.object(jira_util, "get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch.object(jira_util, "jira_request", side_effect=fake_req), \
                 patch.object(jira_util, "fetch_all_sprint_issues", return_value=fake_issue), \
                 patch.object(jira_util, "_fetch_po_review_followup_types", return_value={}), \
                 patch.object(jira_util, "parse_sprint_gate_metrics", side_effect=spy_parse):
                bf_force = jira_util.backfill_week_process_metrics("2026-KW52", role="coordinator", repo_root=tmp, force=True, cache_path=cache_path)

            self.assertEqual(bf_force["recorded_count"], 2)
            # 602 must see ONLY 601 (no stale 602, no 603, no future 611)
            self.assertEqual(seen_histories[602], [(601, 1)])
            # 603 must see 601 and freshly updated 602 (total_bugs=1, NOT stale 9), and NO future 611
            self.assertEqual(seen_histories[603], [(601, 1), (602, 1)])
            final_rows = sm.load_historical_metrics(repo_root=tmp)
            self.assertEqual(len(final_rows), 4)
            row_603 = [r for r in final_rows if r["sprint_id"] == 603][0]
            trend_ids = [t["sprint_id"] for t in row_603["problem_trends"]["bug_trend_history"]]
            self.assertNotIn(611, trend_ids)
            self.assertEqual([t["total_bugs"] for t in row_603["problem_trends"]["bug_trend_history"] if t["sprint_id"] == 602], [1])


class TestATT11011WeeklyReleaseDossierRefresh(unittest.TestCase):
    """ATT-11011 / TST-PRO-200.3: ensure_weekly_release_dossier_refresh_ticket creates/deduplicates refresh tickets strictly for stale unreleased dossiers."""

    @staticmethod
    def _git(cwd, *args):
        return subprocess.check_output(["git", *args], cwd=cwd, text=True, stderr=subprocess.STDOUT).strip()

    @tst("TST-PRO-200.3")
    def test_weekly_release_dossier_refresh_fresh_shipped_stale_and_dedup(self):
        import datetime as _dt
        utc = _dt.timezone.utc
        now = _dt.datetime(2027, 1, 10, 12, 0, tzinfo=utc)
        with tempfile.TemporaryDirectory() as tmp:
            self._git(tmp, "init", "-b", "develop")
            self._git(tmp, "config", "user.email", "ci@example.com")
            self._git(tmp, "config", "user.name", "CI")
            with open(os.path.join(tmp, "a.txt"), "w", encoding="utf-8") as fh:
                fh.write("1\n")
            self._git(tmp, "add", ".")
            self._git(tmp, "commit", "-m", "ATT-11011: init")
            c1 = self._git(tmp, "rev-parse", "HEAD")

            # Shipped V5.0.0 (>20d old) -> skipped, 0 Jira API calls
            d50 = os.path.join(tmp, "docs", "releases", "V5.0.0")
            os.makedirs(d50, exist_ok=True)
            with open(os.path.join(d50, "system_integration_results.json"), "w", encoding="utf-8") as fh:
                json.dump({"timestamp_utc": "2026-12-15T10:00:00Z", "git_commit": c1}, fh)
            with open(os.path.join(d50, "verification_summary.md"), "w", encoding="utf-8") as fh:
                fh.write(f"**Baseline Commit**: `{c1}`\n**Generation Timestamp**: `2026-12-15 10:00:00 UTC`\n")
            self._git(tmp, "tag", "-a", "V5.0.0", "-m", "V5.0.0")

            with patch.object(jira_util, "paged_jql_search") as m_search, patch.object(jira_util, "create_issue") as m_create:
                self.assertIsNone(jira_util.ensure_weekly_release_dossier_refresh_ticket(role="coordinator", repo_root=tmp, now=now))
                m_search.assert_not_called()
                m_create.assert_not_called()

            # Add fresh unreleased V5.1.0 -> still 0 Jira calls
            d51 = os.path.join(tmp, "docs", "releases", "V5.1.0")
            os.makedirs(d51, exist_ok=True)
            with open(os.path.join(d51, "system_integration_results.json"), "w", encoding="utf-8") as fh:
                json.dump({"timestamp_utc": "2027-01-09T10:00:00Z", "git_commit": c1}, fh)
            with open(os.path.join(d51, "verification_summary.md"), "w", encoding="utf-8") as fh:
                fh.write(f"**Baseline Commit**: `{c1}`\n**Generation Timestamp**: `2027-01-09 10:00:00 UTC`\n")
            with patch.object(jira_util, "paged_jql_search") as m_search, patch.object(jira_util, "create_issue") as m_create:
                self.assertIsNone(jira_util.ensure_weekly_release_dossier_refresh_ticket(role="coordinator", repo_root=tmp, now=now))
                m_create.assert_not_called()

            # Make V5.1.0 stale (>7d) -> creates 1 Verbesserung under ATT-232 with label release-dossier-refresh
            with open(os.path.join(d51, "system_integration_results.json"), "w", encoding="utf-8") as fh:
                json.dump({"timestamp_utc": "2026-12-25T10:00:00Z", "git_commit": c1}, fh)
            with patch.object(jira_util, "get_config", return_value={"JIRA_URL": "https://example.test"}), \
                 patch.object(jira_util, "paged_jql_search", return_value=[]), \
                 patch.object(jira_util, "create_issue", return_value="ATT-19901") as m_create:
                key = jira_util.ensure_weekly_release_dossier_refresh_ticket(role="coordinator", repo_root=tmp, now=now)
                self.assertEqual(key, "ATT-19901")
                m_create.assert_called_once()
                kw = m_create.call_args.kwargs
                self.assertEqual(kw["parent_key"], "ATT-232")
                self.assertEqual(kw["tier"], "tier-b")
                self.assertIn("release-dossier-refresh", kw["labels"])
                self.assertIn("V5.1.0", kw["summary"])
                self.assertIn("python3 device_testing/run_sys4_apk_integration.py --release-copy docs/releases/V5.1.0/system_integration_results.json", kw["description"])
                self.assertNotIn("run_sys4_apk_integration.py --tag", kw["description"])

            # Existing open refresh ticket deduplicates without creating a second one
            existing = [{"key": "ATT-19901", "fields": {"summary": "Refresh stale release dossier: V5.1.0 (2027-KW01)", "status": {"name": "Zu erledigen"}, "labels": ["release-dossier-refresh"]}}]
            with patch.object(jira_util, "get_config", return_value={"JIRA_URL": "https://example.test"}), \
                 patch.object(jira_util, "paged_jql_search", return_value=existing), \
                 patch.object(jira_util, "create_issue") as m_create:
                self.assertEqual(jira_util.ensure_weekly_release_dossier_refresh_ticket(role="coordinator", repo_root=tmp, now=now), "ATT-19901")
                m_create.assert_not_called()


if __name__ == "__main__":
    unittest.main()
