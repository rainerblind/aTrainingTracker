#!/usr/bin/env python3
"""
Regression unit tests for tools/jira_util.py weekly Schicht rollup ISO-week routing (ATT-9899).
"""

import os
import sys
import tempfile
import unittest
from datetime import date
from unittest.mock import patch

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
TOOLS_DIR = os.path.join(REPO_ROOT, "tools")
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import jira_util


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
                f.write("# Retro\n\n## 3. Retrospective Insights\n- ISO week strictness.\n")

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
                return {"comments": [{"body": "h3. [Schicht-Retro-Rollup: 2026-11-29_03_Nacht] (ATT-9898)"}]}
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


if __name__ == "__main__":
    unittest.main()
