#!/usr/bin/env python3
"""
Unit and Integration Test Suite for Story Point Estimation, Complexity Split Guardrail & Sprint Capacity Tracking.
Verifies:
- REQ-PRO-029: AAA 1/2/3/5+ Story Point Estimation, Complexity Split Guardrail & Sprint Capacity Tracking
- TST-PRO-022: AAA Story Point Estimation, CLI Operations, Complexity Split Guardrail & Sprint Capacity Tracking Verification
"""

import io
import json
import os
import re
import sys
import tempfile
import unittest
from unittest.mock import patch, MagicMock

# Ensure tools directory is on sys.path
REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
TOOLS_DIR = os.path.join(REPO_ROOT, "tools")
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import jira_util
import method_scorecard
from verify_requirement_governance import tst


class TestJiraStoryPoints(unittest.TestCase):
    """Verifies TST-PRO-022.1: Jira CLI Story Point Unit & Integration Tests."""

    def setUp(self):
        self.mock_config = {
            "JIRA_URL": "https://example.atlassian.net",
            "JIRA_USER": "test@example.com",
            "JIRA_TOKEN": "token_123"
        }

    @patch("jira_util.get_config")
    @patch("jira_util.jira_request")
    def test_set_story_points_integer(self, mock_request, mock_get_config):
        """Setting an integer story point value sets customfield_10016 as float."""
        mock_get_config.return_value = self.mock_config
        stdout_capture = io.StringIO()
        with patch("sys.stdout", stdout_capture):
            jira_util.set_story_points("ATT-1234", "2")

        mock_request.assert_called_once_with(
            "https://example.atlassian.net/rest/api/2/issue/ATT-1234",
            method="PUT",
            payload={"fields": {"customfield_10016": 2.0}},
            role="agent1"
        )
        self.assertIn("Updated story points for ATT-1234 to 2 SP", stdout_capture.getvalue())

    @patch("jira_util.get_config")
    @patch("jira_util.jira_request")
    def test_set_story_points_all_allowed_fibonacci(self, mock_request, mock_get_config):
        """All canonical Fibonacci values (0, 1, 2, 3, 5, 8, 13, 21) are accepted."""
        mock_get_config.return_value = self.mock_config
        for fib in (0, 1, 2, 3, 5, 8, 13, 21):
            mock_request.reset_mock()
            stdout_capture = io.StringIO()
            with patch("sys.stdout", stdout_capture):
                jira_util.set_story_points("ATT-1234", fib, role="agent2")
            mock_request.assert_called_once_with(
                "https://example.atlassian.net/rest/api/2/issue/ATT-1234",
                method="PUT",
                payload={"fields": {"customfield_10016": float(fib)}},
                role="agent2"
            )
            self.assertIn(f"Updated story points for ATT-1234 to {fib} SP", stdout_capture.getvalue())

    @patch("jira_util.get_config")
    def test_set_story_points_non_fibonacci_rejected(self, mock_get_config):
        """Fractional and non-Fibonacci story point values must be rejected with exit code 1."""
        mock_get_config.return_value = self.mock_config
        for bad_val in (1.5, 2.5, "4", "6", "7", "9", "10", "12", "34"):
            stderr_capture = io.StringIO()
            with patch("sys.stderr", stderr_capture):
                with self.assertRaises(SystemExit) as cm:
                    jira_util.set_story_points("ATT-1234", bad_val)
                self.assertEqual(cm.exception.code, 1)
            self.assertIn("not an allowed Fibonacci number", stderr_capture.getvalue())

    @patch("jira_util.get_config")
    def test_create_issue_non_fibonacci_rejected(self, mock_get_config):
        """create_issue rejects non-Fibonacci story point values."""
        mock_get_config.return_value = self.mock_config
        stderr_capture = io.StringIO()
        with patch("sys.stderr", stderr_capture):
            with self.assertRaises(SystemExit) as cm:
                jira_util.create_issue(
                    summary="Bad SP ticket",
                    description="Desc",
                    issuetype_id="10008",
                    points="4",
                )
            self.assertEqual(cm.exception.code, 1)
        self.assertIn("not an allowed Fibonacci number", stderr_capture.getvalue())

    @patch("jira_util.get_config")
    @patch("jira_util.jira_request")
    def test_set_story_points_clear(self, mock_request, mock_get_config):
        """Passing 'none', 'clear', or empty string resets customfield_10016 to None."""
        mock_get_config.return_value = self.mock_config
        for clear_val in ("none", "clear", "null", ""):
            mock_request.reset_mock()
            jira_util.set_story_points("ATT-1234", clear_val)
            mock_request.assert_called_once_with(
                "https://example.atlassian.net/rest/api/2/issue/ATT-1234",
                method="PUT",
                payload={"fields": {"customfield_10016": None}},
                role="agent1"
            )

    @patch("jira_util.get_config")
    def test_set_story_points_negative_rejected(self, mock_get_config):
        """Negative story points must be rejected with exit code 1."""
        mock_get_config.return_value = self.mock_config
        stderr_capture = io.StringIO()
        with patch("sys.stderr", stderr_capture):
            with self.assertRaises(SystemExit) as cm:
                jira_util.set_story_points("ATT-1234", "-1")
            self.assertEqual(cm.exception.code, 1)
        self.assertIn("cannot be negative", stderr_capture.getvalue())

    @patch("jira_util.get_config")
    def test_set_story_points_invalid_string_rejected(self, mock_get_config):
        """Non-numeric string values must be rejected with exit code 1."""
        mock_get_config.return_value = self.mock_config
        stderr_capture = io.StringIO()
        with patch("sys.stderr", stderr_capture):
            with self.assertRaises(SystemExit) as cm:
                jira_util.set_story_points("ATT-1234", "huge")
            self.assertEqual(cm.exception.code, 1)
        self.assertIn("Invalid story points", stderr_capture.getvalue())

    @patch("jira_util.get_config")
    @patch("jira_util.jira_request")
    def test_create_issue_with_story_points(self, mock_request, mock_get_config):
        """create_issue with points populates customfield_10016 in payload."""
        mock_get_config.return_value = self.mock_config
        mock_request.return_value = {"key": "ATT-9999"}

        with patch("jira_util.rank_at_top_of_backlog"):
            new_key = jira_util.create_issue(
                summary="Test ticket with SP",
                description="Ticket description",
                issuetype_id="10008",
                points="3"
            )

        self.assertEqual(new_key, "ATT-9999")
        post_call = [c for c in mock_request.call_args_list if c[1].get("method") == "POST"][0]
        fields = post_call[1]["payload"]["fields"]
        self.assertEqual(fields.get("customfield_10016"), 3.0)

    @patch("jira_util.get_config")
    @patch("jira_util.jira_request")
    def test_show_issue_displays_story_points(self, mock_request, mock_get_config):
        """show_issue correctly formats story points when present and when None."""
        mock_get_config.return_value = self.mock_config
        mock_issue_with_sp = {
            "key": "ATT-1001",
            "fields": {
                "summary": "Sample Issue",
                "description": "Desc",
                "issuetype": {"name": "Verbesserung"},
                "status": {"name": "Analysis"},
                "assignee": {"displayName": "Agent 1"},
                "priority": {"name": "Medium"},
                "labels": ["process"],
                "customfield_10016": 2.0,
                "fixVersions": [],
                "comment": {"comments": []},
                "attachment": [],
                "subtasks": []
            }
        }
        mock_request.return_value = mock_issue_with_sp
        stdout_capture = io.StringIO()
        with patch("sys.stdout", stdout_capture):
            jira_util.show_issue("ATT-1001")
        self.assertIn("*Story Points*: 2 SP", stdout_capture.getvalue())

        mock_issue_no_sp = dict(mock_issue_with_sp)
        mock_issue_no_sp["fields"] = dict(mock_issue_with_sp["fields"], customfield_10016=None)
        mock_request.return_value = mock_issue_no_sp
        stdout_capture = io.StringIO()
        with patch("sys.stdout", stdout_capture):
            jira_util.show_issue("ATT-1001")
        self.assertIn("*Story Points*: None", stdout_capture.getvalue())

    @patch("jira_util.get_config")
    @patch("jira_util.resolve_active_sprint")
    @patch("jira_util.jira_request")
    def test_list_sprint_issues_aggregation(self, mock_request, mock_resolve_sprint, mock_get_config):
        """list_sprint_issues aggregates story points and counts unestimated tickets."""
        mock_get_config.return_value = self.mock_config
        mock_resolve_sprint.return_value = {"id": 100, "name": "Sprint 2026-45.2"}

        def side_effect(url, method="GET", payload=None, role="agent1"):
            if "/board" in url:
                return {"values": [{"id": 1}]}
            if "/sprint/100/issue" in url:
                return {
                    "issues": [
                        {
                            "key": "ATT-1",
                            "fields": {
                                "summary": "Ticket 1",
                                "issuetype": {"name": "Verbesserung"},
                                "status": {"name": "Analysis"},
                                "fixVersions": [],
                                "customfield_10016": 1.0
                            }
                        },
                        {
                            "key": "ATT-2",
                            "fields": {
                                "summary": "Ticket 2",
                                "issuetype": {"name": "Bug"},
                                "status": {"name": "Test"},
                                "fixVersions": [{"name": "V4.9.41"}],
                                "customfield_10016": 2.5
                            }
                        },
                        {
                            "key": "ATT-3",
                            "fields": {
                                "summary": "Ticket 3",
                                "issuetype": {"name": "Feature"},
                                "status": {"name": "Zu erledigen"},
                                "fixVersions": [],
                                "customfield_10016": None
                            }
                        }
                    ]
                }
            return {}

        mock_request.side_effect = side_effect
        stdout_capture = io.StringIO()
        with patch("sys.stdout", stdout_capture):
            jira_util.list_sprint_issues()

        out = stdout_capture.getvalue()
        self.assertIn("ATT-1: [Verbesserung] [1 SP] Ticket 1", out)
        self.assertIn("ATT-2: [Bug] [2.5 SP] Ticket 2", out)
        self.assertIn("ATT-3: [Feature] [No SP] Ticket 3", out)
        self.assertIn("Sprint Total: 3 issues, 3.5 Story Points (1 unestimated)", out)

    @patch("jira_util.get_config")
    @patch("jira_util.jira_request")
    def test_complexity_split_guardrail_blocks_oversized_tickets(self, mock_request, mock_get_config):
        """transition_issue blocks moving > 8 SP (13, 21 SP) parent tickets to analysis without --force."""
        mock_get_config.return_value = self.mock_config
        for oversized in (13.0, 21.0):
            mock_request.return_value = {
                "fields": {
                    "issuetype": {"subtask": False},
                    "status": {"name": "Zu erledigen"},
                    "summary": "Massive Epic-Like Ticket",
                    "customfield_10016": oversized
                }
            }

            stderr_capture = io.StringIO()
            with patch("sys.stderr", stderr_capture):
                with patch("sys.argv", ["jira_util.py", "move", "ATT-5000", "analysis"]):
                    with self.assertRaises(SystemExit) as cm:
                        jira_util.transition_issue("ATT-5000", "analysis")
                    self.assertEqual(cm.exception.code, 1)

            err_out = stderr_capture.getvalue()
            self.assertIn(f"estimated at {int(oversized)} Story Points (> 8 SP)", err_out)
            self.assertIn("MUST be split into smaller atomic tickets", err_out)

    @patch("jira_util.get_config")
    @patch("jira_util.jira_request")
    def test_complexity_split_guardrail_permits_up_to_5sp_directly_and_8sp_with_po_notice(self, mock_request, mock_get_config):
        """transition_issue permits 0-5 SP directly and 8 SP (PO-decision tier) with advisory notice."""
        mock_get_config.return_value = self.mock_config

        def make_side_effect(sp_val):
            def side_effect(url, method="GET", payload=None, role="agent1"):
                if "/issue/ATT-5001" in url and "transitions" not in url:
                    return {
                        "fields": {
                            "issuetype": {"subtask": False},
                            "status": {"name": "Zu erledigen"},
                            "summary": "Scoped Feature",
                            "customfield_10016": sp_val
                        }
                    }
                if "transitions" in url:
                    if method == "POST":
                        return {}
                    return {"transitions": [{"id": "21", "name": "Start Analysis", "to": {"name": "Analysis"}}]}
                return {}
            return side_effect

        for sp_val in (0.0, 2.0, 5.0):
            mock_request.side_effect = make_side_effect(sp_val)
            stdout_capture = io.StringIO()
            with patch("sys.stdout", stdout_capture):
                with patch("sys.argv", ["jira_util.py", "move", "ATT-5001", "analysis"]):
                    with patch("jira_util.inject_stage_context"):
                        jira_util.transition_issue("ATT-5001", "analysis", inject_context=False)
            self.assertNotIn("PO-decision tier", stdout_capture.getvalue())

        # 8 SP is permitted (implicit PO decision via Vom PO Freigegeben / sprint placement) with advisory notice
        mock_request.side_effect = make_side_effect(8.0)
        stdout_capture = io.StringIO()
        with patch("sys.stdout", stdout_capture):
            with patch("sys.argv", ["jira_util.py", "move", "ATT-5001", "analysis"]):
                with patch("jira_util.inject_stage_context"):
                    jira_util.transition_issue("ATT-5001", "analysis", inject_context=False)
        self.assertIn("8 SP (PO-decision tier", stdout_capture.getvalue())

    def test_greedy_bin_packing_13sp_lane_and_skips_oversized(self):
        """select_greedy_bin_pack_tickets packs 0-8 SP up to 13 SP per lane and skips > 8 SP (13/21 SP)."""
        ranked = [
            {"key": "ATT-BIG", "fields": {"issuetype": {"name": "Feature"}, "summary": "Too Big", "status": {"name": "Zu erledigen"}, "parent": {"key": "EPIC-A"}, jira_util.STORY_POINTS_FIELD: 13.0}},
            {"key": "ATT-A1", "fields": {"issuetype": {"name": "Feature"}, "summary": "A1", "status": {"name": "Zu erledigen"}, "parent": {"key": "EPIC-A"}, jira_util.STORY_POINTS_FIELD: 8.0}},
            {"key": "ATT-A2", "fields": {"issuetype": {"name": "Feature"}, "summary": "A2", "status": {"name": "Zu erledigen"}, "parent": {"key": "EPIC-A"}, jira_util.STORY_POINTS_FIELD: 5.0}},
            {"key": "ATT-A3", "fields": {"issuetype": {"name": "Feature"}, "summary": "A3", "status": {"name": "Zu erledigen"}, "parent": {"key": "EPIC-A"}, jira_util.STORY_POINTS_FIELD: 2.0}},
        ]
        packed = jira_util.select_greedy_bin_pack_tickets(ranked, max_lanes=3, max_sp_per_lane=13.0)
        self.assertEqual([i["key"] for i in packed], ["ATT-A1", "ATT-A2"])


class TestRiskTiers(unittest.TestCase):
    """Verifies ATT-9540: Risk Tiers A/B/C classification, pack-sprint refusal, escalation & PO override."""

    def setUp(self):
        self.mock_config = {"JIRA_URL": "https://example.atlassian.net"}

    def test_pack_refuses_unlabeled_ticket_when_require_tier_true(self):
        ranked = [
            {"key": "ATT-9001", "fields": {"issuetype": {"name": "Feature"}, "summary": "Labeled", "status": {"name": "Zu erledigen"}, "labels": ["tier-b"], "parent": {"key": "EPIC-A"}, jira_util.STORY_POINTS_FIELD: 2.0}},
            {"key": "ATT-9002", "fields": {"issuetype": {"name": "Bug"}, "summary": "Unlabeled", "status": {"name": "Zu erledigen"}, "labels": [], "parent": {"key": "EPIC-B"}, jira_util.STORY_POINTS_FIELD: 2.0}},
        ]
        stderr_capture = io.StringIO()
        with patch("sys.stderr", stderr_capture):
            with self.assertRaises(SystemExit) as cm:
                jira_util.select_greedy_bin_pack_tickets(ranked, max_lanes=3, max_sp_per_lane=13.0, require_tier=True)
            self.assertEqual(cm.exception.code, 1)
        self.assertIn("ATT-9002", stderr_capture.getvalue())
        self.assertIn("tier-a / tier-b / tier-c", stderr_capture.getvalue())

    @patch("jira_util.move_issues_to_sprint_guarded")
    @patch("jira_util.paged_jql_search")
    @patch("jira_util.get_config")
    def test_pack_sprint_prints_tier_mix(self, mock_cfg, mock_search, mock_move):
        mock_cfg.return_value = self.mock_config
        mock_search.return_value = [
            {"key": "ATT-1", "fields": {"issuetype": {"name": "Bug"}, "summary": "BLE", "status": {"name": "Zu erledigen"}, "labels": ["tier-a"], "parent": {"key": "EPIC-A"}, jira_util.STORY_POINTS_FIELD: 5.0}},
            {"key": "ATT-2", "fields": {"issuetype": {"name": "Feature"}, "summary": "UI", "status": {"name": "Zu erledigen"}, "labels": ["tier-c"], "parent": {"key": "EPIC-B"}, jira_util.STORY_POINTS_FIELD: 1.0}},
        ]
        stdout_capture = io.StringIO()
        with patch("sys.stdout", stdout_capture):
            keys = jira_util.pack_sprint_from_po_queue(470, max_lanes=3, max_sp_per_lane=13.0, role="coordinator")
        self.assertEqual(keys, ["ATT-1", "ATT-2"])
        self.assertIn("Packed Tier Mix: tier-a=1, tier-b=0, tier-c=1", stdout_capture.getvalue())
        mock_move.assert_called_once()

    def test_jit_pack_pulls_one_per_free_lane_and_respects_active_epics(self):
        """JIT pull (max_sp_per_lane=None) excludes active lane Epics and pulls the top-ranked 4th Epic without leapfrogging."""
        ranked = [
            {"key": "ATT-9859", "fields": {"issuetype": {"name": "Feature"}, "summary": "Same as active lane 1", "status": {"name": "Zu erledigen"}, "labels": ["tier-a"], "parent": {"key": "ATT-166"}, jira_util.STORY_POINTS_FIELD: 5.0}},
            {"key": "ATT-9907", "fields": {"issuetype": {"name": "Bug"}, "summary": "Same as active lane 2", "status": {"name": "Zu erledigen"}, "labels": ["tier-b"], "parent": {"key": "ATT-235"}, jira_util.STORY_POINTS_FIELD: 2.0}},
            {"key": "ATT-8313", "fields": {"issuetype": {"name": "Verbesserung"}, "summary": "Weekly Code Review", "status": {"name": "Zu erledigen"}, "labels": ["tier-c"], "parent": {"key": "ATT-232"}, jira_util.STORY_POINTS_FIELD: 2.0}},
            {"key": "ATT-9895", "fields": {"issuetype": {"name": "Feature"}, "summary": "Lower ranked epic", "status": {"name": "Zu erledigen"}, "labels": ["tier-a"], "parent": {"key": "ATT-68"}, jira_util.STORY_POINTS_FIELD: 5.0}},
        ]
        packed = jira_util.select_greedy_bin_pack_tickets(
            ranked, max_lanes=3, max_sp_per_lane=None, require_tier=True,
            active_epics={"ATT-166", "ATT-235"}, occupied_lanes=2,
        )
        self.assertEqual([i["key"] for i in packed], ["ATT-8313"])

    def test_jit_pack_returns_empty_when_all_lanes_occupied(self):
        ranked = [
            {"key": "ATT-8313", "fields": {"issuetype": {"name": "Verbesserung"}, "summary": "Weekly Code Review", "status": {"name": "Zu erledigen"}, "labels": ["tier-c"], "parent": {"key": "ATT-232"}, jira_util.STORY_POINTS_FIELD: 2.0}},
        ]
        packed = jira_util.select_greedy_bin_pack_tickets(
            ranked, max_lanes=3, max_sp_per_lane=None, require_tier=True,
            active_epics={"ATT-68", "ATT-166", "ATT-235"}, occupied_lanes=3,
        )
        self.assertEqual(packed, [])

    def test_jit_pack_does_not_leapfrog_4th_epic_with_lower_ranked_followups(self):
        """At Schicht start (0 occupied lanes), JIT mode pulls strictly 1 ticket per lane so follow-ups do not leapfrog a 4th Epic."""
        ranked = [
            {"key": "ATT-1", "fields": {"issuetype": {"name": "Feature"}, "summary": "E1 #1", "status": {"name": "Zu erledigen"}, "labels": ["tier-b"], "parent": {"key": "EPIC-1"}, jira_util.STORY_POINTS_FIELD: 2.0}},
            {"key": "ATT-2", "fields": {"issuetype": {"name": "Feature"}, "summary": "E2 #1", "status": {"name": "Zu erledigen"}, "labels": ["tier-b"], "parent": {"key": "EPIC-2"}, jira_util.STORY_POINTS_FIELD: 2.0}},
            {"key": "ATT-3", "fields": {"issuetype": {"name": "Feature"}, "summary": "E3 #1", "status": {"name": "Zu erledigen"}, "labels": ["tier-b"], "parent": {"key": "EPIC-3"}, jira_util.STORY_POINTS_FIELD: 2.0}},
            {"key": "ATT-8313", "fields": {"issuetype": {"name": "Verbesserung"}, "summary": "E4 #1", "status": {"name": "Zu erledigen"}, "labels": ["tier-c"], "parent": {"key": "EPIC-4"}, jira_util.STORY_POINTS_FIELD: 2.0}},
            {"key": "ATT-5", "fields": {"issuetype": {"name": "Feature"}, "summary": "E1 #2", "status": {"name": "Zu erledigen"}, "labels": ["tier-b"], "parent": {"key": "EPIC-1"}, jira_util.STORY_POINTS_FIELD: 2.0}},
        ]
        packed = jira_util.select_greedy_bin_pack_tickets(ranked, max_lanes=3, max_sp_per_lane=None, require_tier=True)
        self.assertEqual([i["key"] for i in packed], ["ATT-1", "ATT-2", "ATT-3"])

    @patch("jira_util.move_issues_to_sprint_guarded")
    @patch("jira_util.paged_jql_search")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_jit_pack_sprint_from_po_queue_ignores_terminal_and_retro_tickets(self, mock_cfg, mock_req, mock_search, mock_move):
        """Terminal ('Final Review (Human)', 'Erledigt') and Review & Retro tickets do not occupy active JIT lanes."""
        mock_cfg.return_value = self.mock_config
        mock_req.return_value = {
            "total": 4,
            "issues": [
                {"key": "ATT-9837", "fields": {"issuetype": {"name": "Feature"}, "summary": "Done lane 1", "status": {"name": "Final Review (Human)"}, "parent": {"key": "ATT-68"}, "labels": ["tier-a"]}},
                {"key": "ATT-9859", "fields": {"issuetype": {"name": "Feature"}, "summary": "Active lane 2", "status": {"name": "Implementation"}, "parent": {"key": "ATT-166"}, "labels": ["tier-a"]}},
                {"key": "ATT-9903", "fields": {"issuetype": {"name": "Bug"}, "summary": "Active lane 3", "status": {"name": "Test"}, "parent": {"key": "ATT-235"}, "labels": ["tier-a"]}},
                {"key": "ATT-9919", "fields": {"issuetype": {"name": "Feature"}, "summary": "Review & Retro - Schicht 2026-11-29_02_Spät", "status": {"name": "Zu erledigen"}, "parent": None, "labels": []}},
            ],
        }
        mock_search.return_value = [
            {"key": "ATT-9861", "fields": {"issuetype": {"name": "Verbesserung"}, "summary": "Blocked by active ATT-166", "status": {"name": "Zu erledigen"}, "labels": ["tier-b"], "parent": {"key": "ATT-166"}, jira_util.STORY_POINTS_FIELD: 3.0}},
            {"key": "ATT-8313", "fields": {"issuetype": {"name": "Verbesserung"}, "summary": "Weekly Code Review", "status": {"name": "Zu erledigen"}, "labels": ["tier-c"], "parent": {"key": "ATT-232"}, jira_util.STORY_POINTS_FIELD: 2.0}},
            {"key": "ATT-9895", "fields": {"issuetype": {"name": "Feature"}, "summary": "Lower ranked ATT-68", "status": {"name": "Zu erledigen"}, "labels": ["tier-a"], "parent": {"key": "ATT-68"}, jira_util.STORY_POINTS_FIELD: 5.0}},
        ]
        stdout_capture = io.StringIO()
        with patch("sys.stdout", stdout_capture):
            keys = jira_util.pack_sprint_from_po_queue(493, max_lanes=3, role="coordinator")
        self.assertEqual(keys, ["ATT-8313"])
        self.assertIn("JIT Pull: filling 1 free lane(s) (occupied=2/3, excluded active Epics=ATT-166, ATT-235)", stdout_capture.getvalue())
        mock_move.assert_called_once_with(493, ["ATT-8313"], role="coordinator", source_sprint_id=jira_util.PO_RELEASED_QUEUE_SPRINT_ID)

    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_set_risk_tier_escalation_logged_and_silent_downgrade_blocked(self, mock_cfg, mock_req, mock_comment):
        import tempfile
        mock_cfg.return_value = self.mock_config
        with tempfile.TemporaryDirectory() as tmp_log_dir:
            tmp_log = os.path.join(tmp_log_dir, "tier_changes.jsonl")
            # 1. Escalate tier-b -> tier-a: allowed and logged in Jira
            mock_req.side_effect = [
                {"fields": {"labels": ["tier-b", "backend"], "summary": "TrackerService concurrency"}},
                {},
            ]
            res = jira_util.set_risk_tier(
                "ATT-7777",
                "tier-a",
                reason="Touches TrackerService concurrency",
                role="coordinator",
                audit_log_path=tmp_log,
            )
            self.assertEqual(res, "tier-a")
            put_payload = mock_req.call_args_list[1][1]["payload"]
            self.assertEqual(put_payload["fields"]["labels"], ["backend", "tier-a"])
            self.assertEqual(put_payload["fields"]["customfield_10206"], {"value": "Tier A (High Risk)"})
            mock_comment.assert_called_once()
            self.assertIn("escalated", mock_comment.call_args[0][1])

            # 2. Silent downgrade tier-a -> tier-b without --po-override: rejected
            mock_req.side_effect = [{"fields": {"labels": ["tier-a"], "summary": "BLE"}}]
            stderr_capture = io.StringIO()
            with patch("sys.stderr", stderr_capture):
                with self.assertRaises(SystemExit) as cm:
                    jira_util.set_risk_tier(
                        "ATT-7777", "tier-b", po_override=False, role="coordinator", audit_log_path=tmp_log
                    )
                self.assertEqual(cm.exception.code, 1)
            self.assertIn("Silent risk-tier downgrade", stderr_capture.getvalue())

            # 3. Downgrade with --po-override: permitted and logged
            mock_comment.reset_mock()
            mock_req.side_effect = [{"fields": {"labels": ["tier-a"], "summary": "UI only"}}, {}]
            res2 = jira_util.set_risk_tier(
                "ATT-7777",
                "tier-c",
                po_override=True,
                reason="PO confirmed UI-only",
                role="coordinator",
                audit_log_path=tmp_log,
            )
            self.assertEqual(res2, "tier-c")
            mock_comment.assert_called_once()
            self.assertIn("PO override", mock_comment.call_args[0][1])

    def test_tier_b_combined_deliverable_verified_without_four_files(self):
        """ATT-9541: Governance verifier accepts single docs/engineering/tickets/<KEY>.md for Tier B."""
        import tempfile
        import verify_requirement_governance as vrg
        with tempfile.TemporaryDirectory() as tmp:
            tickets_dir = os.path.join(tmp, "docs", "engineering", "tickets")
            os.makedirs(tickets_dir, exist_ok=True)
            doc_path = os.path.join(tickets_dir, "ATT-9991.md")
            with open(doc_path, "w", encoding="utf-8") as f:
                f.write(
                    "# Ticket Deliverable: ATT-9991\n\n"
                    "## 1. Problem, Scope & Change-Request Impact Analysis\n- Root cause\n\n"
                    "## 2. Decision & Architecture Impact\n- Design decision\n\n"
                    "## 3. REQ / TST Delta\n- REQ-UI-999 / TST-UI-999\n\n"
                    "## 4. Implementation Plan\n1. Step 1\n\n"
                    "## 5. Verification & Evidence Links\n- Bundle: docs/engineering/test_evidence/tickets/ATT-9991/\n"
                )
            ok, msgs = vrg.verify_tier_b_ticket_deliverable("ATT-9991", repo_root=tmp)
            self.assertTrue(ok, msgs)
            dir_ok, dir_msgs = vrg.verify_engineering_directory_structure(os.path.join(tmp, "docs", "engineering"))
            self.assertTrue(dir_ok, dir_msgs)

    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_submit_tier_c_fast_lane_and_rejects_non_tier_c(self, mock_cfg, mock_req, mock_comment, mock_trans):
        """ATT-9542 / ATT-10568: submit-tier-c moves tier-c tickets with PASS auto_gate to Final Review (Agent) and rejects non-tier-c."""
        mock_cfg.return_value = self.mock_config
        mock_req.return_value = {
            "fields": {
                "summary": "UI tweak",
                "status": {"name": "Zu erledigen"},
                "labels": ["tier-c"],
                "comment": {
                    "comments": [
                        {"body": "Marker: `[auto-gate:ATT-9558:abcd1234:PASS]`"}
                    ]
                },
            }
        }
        res = jira_util.submit_tier_c("ATT-9558", "Adjusted border width; Compose test + screenshot verified.")
        self.assertEqual(res, "ATT-9558")
        mock_comment.assert_called_once()
        mock_trans.assert_called_once_with(
            "ATT-9558", "final review (agent)", role="agent1", inject_context=False
        )

        # Reject tier-b
        mock_req.return_value = {"fields": {"summary": "Normal feature", "status": {"name": "Zu erledigen"}, "labels": ["tier-b"]}}
        stderr_capture = io.StringIO()
        with patch("sys.stderr", stderr_capture):
            with self.assertRaises(SystemExit) as cm:
                jira_util.submit_tier_c("ATT-9553", "Attempt bypass")
            self.assertEqual(cm.exception.code, 1)
        self.assertIn("strictly restricted to 'tier-c'", stderr_capture.getvalue())


class TestSecondVendorStage6(unittest.TestCase):
    """Verifies ATT-9546: Claude Tier A second-vendor enforcement, Gemini quota fallback tracking, and 5-bounce cap."""

    def setUp(self):
        self.mock_config = {"JIRA_URL": "https://example.atlassian.net"}
        self.valid_report = (
            "* *Pros (Was ist gut/gelungen?)*:\n  - Clean fix and tests.\n"
            "* *Cons / Auffälligkeiten / Defects Identified (Was ist kritisch/unvollständig?)*:\n  - None.\n"
            "* *Würdest du das freigeben? (Freigabe-Empfehlung)*:\n  - JA — Freigabe empfohlen."
        )

    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_tier_a_requires_anthropic_or_explicit_gemini_quota_fallback_and_rejects_gpt(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        mock_req.return_value = {
            "fields": {
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {"comments": []},
                "subtasks": [],
            }
        }
        # 1. Missing vendor rejected on tier-a
        with self.assertRaises(SystemExit) as cm1:
            jira_util.final_review_verdict("ATT-9600", "PASS", self.valid_report, config=self.mock_config)
        self.assertEqual(cm1.exception.code, 1)

        # 2. GPT/openai vendor rejected
        with self.assertRaises(SystemExit) as cm2:
            jira_util.final_review_verdict(
                "ATT-9600", "PASS", self.valid_report, config=self.mock_config, vendor="openai", model="gpt-oss-120b"
            )
        self.assertEqual(cm2.exception.code, 1)

        # 3. Same-vendor google without explicit fallback flag rejected
        with self.assertRaises(SystemExit) as cm3:
            jira_util.final_review_verdict(
                "ATT-9600", "PASS", self.valid_report, config=self.mock_config, vendor="google", model="gemini-4-neon-high"
            )
        self.assertEqual(cm3.exception.code, 1)

        # 4. Independent Anthropic Claude PASS accepted with provenance
        res = jira_util.final_review_verdict(
            "ATT-9600", "PASS", self.valid_report, config=self.mock_config,
            vendor="anthropic", model="claude-sonnet-5-5-high",
        )
        self.assertEqual(res, "PASS")
        self.assertIn(
            "[STAGE6-PROVENANCE vendor=anthropic model=claude-sonnet-5-5-high author_vendor=google independent=true fallback=none]",
            mock_comment.call_args[0][1],
        )

        # 5. Gemini fallback when Claude weekly quota exhausted accepted with mandatory provenance flags (ATT-10105)
        mock_comment.reset_mock()
        res_fb = jira_util.final_review_verdict(
            "ATT-9600", "PASS", self.valid_report, config=self.mock_config,
            vendor="google", model="gemini-4-neon-high",
            allow_same_vendor_fallback=True, fallback_reason="claude_quota_exhausted",
            quota_probe="claude-sonnet-5-5-high:0%;claude-opus-5-5-high:0%",
            reviewer_conv_id="conv-neon-9600",
            plan_model="MODEL_PLACEHOLDER_M532",
            metadata_resolver=lambda _cid: {},
        )
        self.assertEqual(res_fb, "PASS")
        self.assertIn(
            "vendor=google model=gemini-4-neon-high author_vendor=google independent=false fallback=claude_quota_exhausted",
            mock_comment.call_args[0][1],
        )

    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_stage6_provenance_records_quota_probe_and_agentapi_plan_model(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        """ATT-9902 AC-1: final_review_verdict records quota_probe and agentapi conv_id/plan_model metadata and blocks mismatches."""
        mock_req.return_value = {
            "fields": {
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {"comments": []},
                "subtasks": [],
            }
        }

        # 1. Auto-resolving agentapi conversation metadata for Anthropic Claude (mocked offline)
        agentapi_json = json.dumps({
            "response": {
                "conversationMetadata": {
                    "metadata": {
                        "staticConfig": {
                            "cascadeConfig": {
                                "plannerConfig": {
                                    "planModel": "MODEL_PLACEHOLDER_M405",
                                    "requestedModel": None,
                                }
                            }
                        }
                    }
                }
            }
        })
        with patch("jira_util.subprocess.run") as mock_subproc:
            mock_subproc.return_value = unittest.mock.Mock(returncode=0, stdout=agentapi_json)
            res = jira_util.final_review_verdict(
                "ATT-9902", "PASS", self.valid_report, config=self.mock_config,
                vendor="anthropic", model="claude-sonnet-5-5-high",
                reviewer_conv_id="conv-claude-1234",
            )
            self.assertEqual(res, "PASS")
            posted = mock_comment.call_args[0][1]
            self.assertIn("conv_id=conv-claude-1234", posted)
            self.assertIn("plan_model=MODEL_PLACEHOLDER_M405", posted)
            mock_subproc.assert_called_once()

        # 2. Gemini fallback with JSON quota_probe file and explicit plan_model
        mock_comment.reset_mock()
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as tf:
            json.dump({"model": "claude-sonnet-5-5-high", "remaining_percent": 0}, tf)
            probe_path = tf.name
        try:
            with patch("jira_util.subprocess.run", side_effect=FileNotFoundError("agentapi missing")):
                res_fb = jira_util.final_review_verdict(
                    "ATT-9902", "PASS", self.valid_report, config=self.mock_config,
                    vendor="google", model="gemini-4-neon-high",
                    allow_same_vendor_fallback=True, fallback_reason="claude_quota_exhausted",
                    quota_probe=f"@{probe_path}",
                    reviewer_conv_id="conv-neon-5678",
                    plan_model="MODEL_PLACEHOLDER_M532",
                )
            self.assertEqual(res_fb, "PASS")
            posted_fb = mock_comment.call_args[0][1]
            self.assertIn("quota_probe=claude-sonnet-5-5-high:0%", posted_fb)
            self.assertIn("conv_id=conv-neon-5678", posted_fb)
            self.assertIn("plan_model=MODEL_PLACEHOLDER_M532", posted_fb)
        finally:
            os.unlink(probe_path)

        # 3. Vendor vs resolved planModel mismatch (e.g. claiming anthropic while planModel is Google M532) rejected
        with patch(
            "jira_util.resolve_agentapi_conversation_provenance",
            return_value={"conv_id": "conv-fake", "plan_model": "MODEL_PLACEHOLDER_M532", "requested_model": None},
        ):
            with self.assertRaises(SystemExit) as cm_mismatch:
                jira_util.final_review_verdict(
                    "ATT-9902", "PASS", self.valid_report, config=self.mock_config,
                    vendor="anthropic", model="claude-sonnet-5-5-high",
                    reviewer_conv_id="conv-fake",
                )
            self.assertEqual(cm_mismatch.exception.code, 1)

    @tst("TST-PRO-160.1")
    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_m402_symmetric_registration_and_opus_provenance_validation(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        """ATT-10105 AC1: MODEL_PLACEHOLDER_M402 registered symmetrically as anthropic in jira_util and method_scorecard."""
        self.assertEqual(
            jira_util.KNOWN_STAGE6_PLAN_MODEL_VENDORS,
            method_scorecard.KNOWN_STAGE6_PLAN_MODEL_VENDORS,
        )
        self.assertEqual(jira_util.KNOWN_STAGE6_PLAN_MODEL_VENDORS.get("MODEL_PLACEHOLDER_M402"), "anthropic")
        self.assertEqual(jira_util.KNOWN_STAGE6_PLAN_MODEL_VENDORS.get("MODEL_PLACEHOLDER_M405"), "anthropic")

        mock_req.return_value = {
            "fields": {
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {"comments": []},
                "subtasks": [],
            }
        }
        # 1. Anthropic Claude Opus (M402) accepted as independent second-vendor review
        res = jira_util.final_review_verdict(
            "ATT-10105", "PASS", self.valid_report, config=self.mock_config,
            vendor="anthropic", model="claude-opus-5-5-high",
            reviewer_conv_id="71cd45cc-9728-418d-8a17-305b54586a5a",
            metadata_resolver=lambda _cid: {"plan_model": "MODEL_PLACEHOLDER_M402", "requested_model": None},
        )
        self.assertEqual(res, "PASS")
        posted = mock_comment.call_args[0][1]
        self.assertIn("vendor=anthropic model=claude-opus-5-5-high author_vendor=google independent=true fallback=none", posted)
        self.assertIn("plan_model=MODEL_PLACEHOLDER_M402", posted)

        # 2. Vendor mismatch (claiming google with Anthropic M402 planModel) rejected
        with self.assertRaises(SystemExit) as cm_bad:
            jira_util.final_review_verdict(
                "ATT-10105", "PASS", self.valid_report, config=self.mock_config,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="claude_quota_exhausted",
                quota_probe="claude-sonnet-5-5-high:0%;claude-opus-5-5-high:0%",
                reviewer_conv_id="conv-mismatch-m402",
                plan_model="MODEL_PLACEHOLDER_M402",
                metadata_resolver=lambda _cid: {},
            )
        self.assertEqual(cm_bad.exception.code, 1)

    @tst("TST-PRO-160.2")
    def test_rule_3_3_and_stage6_skill_opus_fallback_and_non_retroactive_outage_contract(self):
        """ATT-10105 AC2: Rule 3.3 (v>=1.0.48) & stage6-final-review/SKILL.md enforce Opus-before-Gemini & forward-looking outage rules."""
        gov_path = os.path.join(REPO_ROOT, ".agents", "rules", "aspice_governance.md")
        skill_path = os.path.join(REPO_ROOT, ".agents", "skills", "stage6-final-review", "SKILL.md")
        with open(gov_path, "r", encoding="utf-8") as fh:
            gov_text = fh.read()
        with open(skill_path, "r", encoding="utf-8") as fh:
            skill_text = fh.read()

        ver_match = re.search(r"\*\*Version\*\*:\s*(\d+)\.(\d+)\.(\d+)", gov_text)
        self.assertIsNotNone(ver_match)
        self.assertGreaterEqual(tuple(int(x) for x in ver_match.groups()), (1, 0, 48))

        # Condensed Rule 3.3 retains core policy invariants; exact CLI flags live in stage6-final-review/SKILL.md (ATT-10410).
        for tok in ("anthropic_upstream_outage", "forward-looking", "post_hoc_claude_rereview_queue.md"):
            self.assertIn(tok, gov_text, "aspice_governance.md")
        for tok in (
            "claude-opus-5-5-high",
            "MODEL_PLACEHOLDER_M402",
            "anthropic_upstream_outage",
            "forward-looking",
            "retroactively",
            "post_hoc_claude_rereview_queue.md",
            "--probe-conv-id",
        ):
            self.assertIn(tok, skill_text, "stage6-final-review/SKILL.md")

    @tst("TST-PRO-160.3")
    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_tier_a_fallback_controlled_enum_mandatory_provenance_and_fresh_probe_guard(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        """ATT-10105 AC3 & S-01: Controlled --fallback-reason enum, mandatory provenance flags, and fresh-probe guard."""
        base_issue = {
            "fields": {
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {"comments": []},
                "subtasks": [],
            }
        }
        mock_req.return_value = base_issue
        empty_resolver = lambda _cid: {}

        # 1. Free-text and omitted fallback_reason rejected
        for bad_reason in (None, "", "anthropic_upstream_unresponsive", "claude_upstream_outage", "random_free_text"):
            with self.assertRaises(SystemExit) as cm_reason:
                jira_util.final_review_verdict(
                    "ATT-10105", "PASS", self.valid_report, config=self.mock_config,
                    vendor="google", model="gemini-4-neon-high",
                    allow_same_vendor_fallback=True, fallback_reason=bad_reason,
                    quota_probe="sonnet:0%;opus:0%", reviewer_conv_id="conv-r1",
                    plan_model="MODEL_PLACEHOLDER_M532", metadata_resolver=empty_resolver,
                )
            self.assertEqual(cm_reason.exception.code, 1, f"Expected rejection for fallback_reason={bad_reason!r}")

        # 2. Missing --quota-probe, --reviewer-conv-id, or --plan-model each exit 1
        with self.assertRaises(SystemExit) as cm_qp:
            jira_util.final_review_verdict(
                "ATT-10105", "PASS", self.valid_report, config=self.mock_config,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="claude_quota_exhausted",
                quota_probe=None, reviewer_conv_id="conv-r1",
                plan_model="MODEL_PLACEHOLDER_M532", metadata_resolver=empty_resolver,
            )
        self.assertEqual(cm_qp.exception.code, 1)

        with self.assertRaises(SystemExit) as cm_cid:
            jira_util.final_review_verdict(
                "ATT-10105", "PASS", self.valid_report, config=self.mock_config,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet:0steps_10m;opus:0steps_10m", reviewer_conv_id=None,
                plan_model="MODEL_PLACEHOLDER_M532", metadata_resolver=empty_resolver,
            )
        self.assertEqual(cm_cid.exception.code, 1)

        with self.assertRaises(SystemExit) as cm_pm:
            jira_util.final_review_verdict(
                "ATT-10105", "PASS", self.valid_report, config=self.mock_config,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet:0steps_10m;opus:0steps_10m", reviewer_conv_id="conv-r1",
                plan_model=None, metadata_resolver=empty_resolver,
            )
        self.assertEqual(cm_pm.exception.code, 1)

        # 3. Valid anthropic_upstream_outage with agentapi-resolved plan_model & dual probes accepted
        res_ok = jira_util.final_review_verdict(
            "ATT-10105", "PASS", self.valid_report, config=self.mock_config,
            vendor="google", model="gemini-4-neon-high",
            allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
            quota_probe="sonnet:0steps_10m;opus:0steps_10m",
            reviewer_conv_id="conv-neon-10105",
            probe_conv_id="aa11bb22-1111-2222-3333-444444444444",
            opus_probe_conv_id="cc33dd44-1111-2222-3333-555555555555",
            probe_ts="2026-12-10T10:00:00Z",
            now_utc="2026-12-10T10:03:00Z",
            metadata_resolver=lambda cid: {"plan_model": "MODEL_PLACEHOLDER_M532", "requested_model": None} if cid == "conv-neon-10105" else {},
        )
        self.assertEqual(res_ok, "PASS")
        posted_ok = mock_comment.call_args[0][1]
        self.assertIn("fallback=anthropic_upstream_outage", posted_ok)
        self.assertIn("probe_conv_id=aa11bb22-1111-2222-3333-444444444444", posted_ok)
        self.assertIn("sonnet_probe_conv_id=aa11bb22-1111-2222-3333-444444444444", posted_ok)
        self.assertIn("opus_probe_conv_id=cc33dd44-1111-2222-3333-555555555555", posted_ok)
        self.assertIn("plan_model=MODEL_PLACEHOLDER_M532", posted_ok)

        # 4. probe_conv_id == reviewer_conv_id rejected
        with self.assertRaises(SystemExit) as cm_same:
            jira_util.final_review_verdict(
                "ATT-10105", "PASS", self.valid_report, config=self.mock_config,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet:0steps_10m;opus:0steps_10m",
                reviewer_conv_id="conv-dup-1",
                probe_conv_id="conv-dup-1",
                opus_probe_conv_id="cc33dd44-1111-2222-3333-555555555555",
                probe_ts="2026-12-10T10:00:00Z",
                now_utc="2026-12-10T10:03:00Z",
                plan_model="MODEL_PLACEHOLDER_M532",
                metadata_resolver=empty_resolver,
            )
        self.assertEqual(cm_same.exception.code, 1)

        # 5. Stale probe reuse from prior verdict comment on the same ticket rejected; distinct fresh probe accepted
        mock_req.return_value = {
            "fields": {
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {
                    "comments": [
                        {
                            "body": (
                                "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                "independent=false fallback=anthropic_upstream_outage "
                                "quota_probe=sonnet:0steps_10m_conv_bcce9057 probe_conv_id=bcce9057-0000-0000-0000-000000000001 "
                                "conv_id=conv-neon-b1 plan_model=MODEL_PLACEHOLDER_M532]\n\n[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
                            )
                        }
                    ]
                },
                "subtasks": [],
            }
        }
        with self.assertRaises(SystemExit) as cm_stale:
            jira_util.final_review_verdict(
                "ATT-10105", "PASS", self.valid_report, config=self.mock_config,
                vendor="google", model="gemini-4-neon-high",
                allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet:0steps_10m;opus:0steps_10m",
                reviewer_conv_id="conv-neon-b2",
                probe_conv_id="bcce9057-0000-0000-0000-000000000001",
                opus_probe_conv_id="cc33dd44-1111-2222-3333-555555555555",
                probe_ts="2026-12-10T10:00:00Z",
                now_utc="2026-12-10T10:03:00Z",
                plan_model="MODEL_PLACEHOLDER_M532",
                metadata_resolver=empty_resolver,
            )
        self.assertEqual(cm_stale.exception.code, 1)

        # Distinct fresh probe ID succeeds
        res_fresh = jira_util.final_review_verdict(
            "ATT-10105", "PASS", self.valid_report, config=self.mock_config,
            vendor="google", model="gemini-4-neon-high",
            allow_same_vendor_fallback=True, fallback_reason="anthropic_upstream_outage",
            quota_probe="sonnet:0steps_10m;opus:0steps_10m",
            reviewer_conv_id="conv-neon-b2",
            probe_conv_id="ff99ee88-0000-0000-0000-000000000002",
            opus_probe_conv_id="ee88dd77-0000-0000-0000-000000000003",
            probe_ts="2026-12-10T10:00:00Z",
            now_utc="2026-12-10T10:03:00Z",
            plan_model="MODEL_PLACEHOLDER_M532",
            metadata_resolver=empty_resolver,
        )
        self.assertEqual(res_fresh, "PASS")

    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_stage6_allows_5_bounces_before_escalating(self, mock_req, mock_comment, mock_trans, mock_assign):
        # 4 prior bounces -> 5th bounce still returns to implementation (BOUNCE 5/5)
        mock_req.return_value = {
            "fields": {
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-b"],
                "comment": {
                    "comments": [
                        {"body": "[FINAL REVIEW (AGENT) — BOUNCE 1/5]\n1"},
                        {"body": "[FINAL REVIEW (AGENT) — BOUNCE 2/5]\n2"},
                        {"body": "[FINAL REVIEW (AGENT) — BOUNCE 3/5]\n3"},
                        {"body": "[FINAL REVIEW (AGENT) — BOUNCE 4/5]\n4"},
                    ]
                },
                "subtasks": [],
            }
        }
        res5 = jira_util.final_review_verdict("ATT-9601", "BOUNCE", "Defect 5", config=self.mock_config)
        self.assertEqual(res5, "BOUNCE_5")
        self.assertIn("[FINAL REVIEW (AGENT) — BOUNCE 5/5]", mock_comment.call_args[0][1])

    @patch("jira_util.add_comment")
    @patch("jira_util.rank_at_top_of_backlog")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_create_issue_follow_up_links_and_beifang_does_not_link(self, mock_cfg, mock_req, mock_rank, mock_comment):
        """PO review follow-up links via Follow-up (10038) + po-review-followup; standalone Beifang (follow_up_of=None) creates zero links."""
        mock_cfg.return_value = self.mock_config
        mock_req.side_effect = [{"key": "ATT-9950"}, {}]
        new_key = jira_util.create_issue(
            summary="Fix broken edge case",
            description="Existing REQ unchanged",
            issuetype_id="10006",
            severity="major",
            follow_up_of="ATT-9100",
        )
        self.assertEqual(new_key, "ATT-9950")
        post_issue_fields = mock_req.call_args_list[0][1]["payload"]["fields"]
        self.assertIn("po-review-followup", post_issue_fields["labels"])
        link_call_url = mock_req.call_args_list[1][0][0]
        link_payload = mock_req.call_args_list[1][1]["payload"]
        self.assertTrue(link_call_url.endswith("/rest/api/2/issueLink"))
        self.assertEqual(link_payload["type"]["name"], "Follow-up")
        self.assertEqual(link_payload["inwardIssue"]["key"], "ATT-9950")
        self.assertEqual(link_payload["outwardIssue"]["key"], "ATT-9100")
        mock_comment.assert_called_once()
        self.assertEqual(mock_comment.call_args[0][0], "ATT-9100")

        # Beifang (follow_up_of=None): strictly 1 POST (no issueLink, no po-review-followup label, no comment)
        mock_req.reset_mock()
        mock_comment.reset_mock()
        mock_req.side_effect = [{"key": "ATT-9951"}]
        beifang_key = jira_util.create_issue(
            summary="Unrelated Beifang tweak",
            description="Spotted on another screen",
            issuetype_id="10008",
        )
        self.assertEqual(beifang_key, "ATT-9951")
        self.assertEqual(len(mock_req.call_args_list), 1)
        self.assertNotIn("po-review-followup", mock_req.call_args_list[0][1]["payload"]["fields"].get("labels", []))
        mock_comment.assert_not_called()

    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config")
    def test_set_fix_version_requires_and_posts_po_review_comment_atomically(self, mock_cfg, mock_req, mock_comment):
        """Rule 3.1 tripwire: CLI set-fixversion requires --comment and posts PO Review comment atomically."""
        mock_cfg.return_value = self.mock_config
        # 1. Missing comment rejected when require_comment=True
        stderr_capture = io.StringIO()
        with patch("sys.stderr", stderr_capture):
            with self.assertRaises(SystemExit) as cm:
                jira_util.set_fix_version("ATT-9500", "V5.0.0", role="coordinator", comment=None, require_comment=True)
            self.assertEqual(cm.exception.code, 1)
        self.assertIn("requires the PO review comment", stderr_capture.getvalue())

        # 2. Valid comment sets fixVersions AND posts formatted PO Review comment
        mock_req.side_effect = [
            [{"name": "V5.0.0", "released": False, "archived": False}],
            {"fields": {"status": {"name": "Final Review (Human)"}, "issuetype": {"subtask": False}}},
            {},
        ]
        jira_util.set_fix_version(
            "ATT-9500", "V5.0.0", role="coordinator", comment="i.O. tested on Pixel 10", require_comment=True
        )
        mock_comment.assert_called_once()
        self.assertEqual(mock_comment.call_args[0][0], "ATT-9500")
        self.assertIn("FixVersion V5.0.0): i.O. tested on Pixel 10", mock_comment.call_args[0][1])

        # 3. Clearing FixVersion ("none") works without comment even when require_comment=True
        mock_req.reset_mock()
        mock_comment.reset_mock()
        mock_req.side_effect = [{}]
        jira_util.set_fix_version("ATT-9500", "none", role="coordinator", comment=None, require_comment=True)
        mock_comment.assert_not_called()


class TestPostHocClaudeRereviewQueueAppending(unittest.TestCase):
    """ATT-10501 (REQ-PRO-166.4): Atomic queue appending & git staging tests for final_review_verdict."""

    @tst("TST-PRO-166.4")
    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_final_review_verdict_atomically_appends_and_stages_tier_a_fallback_row(
        self, mock_req, mock_comment, mock_trans, mock_assign
    ):
        """ATT-10501 (REQ-PRO-166.4): final_review_verdict appends/stages P0/P1/P2 queue row idempotently on tier-a fallbacks."""
        import subprocess

        valid_report = (
            "* *Pros (Was ist gut/gelungen?)*:\n  - Clean fix.\n"
            "* *Cons / Auffälligkeiten / Defects Identified (Was ist kritisch/unvollständig?)*:\n  - None.\n"
            "* *Würdest du das freigeben? (Freigabe-Empfehlung)*:\n  - JA — Freigabe empfohlen."
        )
        with tempfile.TemporaryDirectory() as tmpdir:
            subprocess.run(["git", "init", "-b", "feature/ATT-10901"], cwd=tmpdir, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.name", "Test"], cwd=tmpdir, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.email", "test@example.com"], cwd=tmpdir, check=True, capture_output=True)
            qa_dir = os.path.join(tmpdir, "docs", "engineering", "qa_audits")
            os.makedirs(qa_dir, exist_ok=True)
            q_path = os.path.join(qa_dir, "post_hoc_claude_rereview_queue.md")
            with open(q_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "# Queue\n\n"
                    "| Priority | Ticket | Squash SHA | Resolved (UTC/CET) | Severity / Risk Area | Recorded Fallback Reason & Fresh Probes | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| P1 | `ATT-10425` | `216a71e6` | 2026-12-11 | `severity-major` · GATT | `anthropic_upstream_outage` | `PENDING` |\n\n"
                    "---\n\n## Change History\n"
                )
            subprocess.run(["git", "add", "."], cwd=tmpdir, check=True, capture_output=True)
            subprocess.run(["git", "commit", "-m", "init"], cwd=tmpdir, check=True, capture_output=True)

            # 1. Tier-A same-vendor fallback PASS appends P0 row and stages in git
            mock_req.return_value = {
                "fields": {
                    "summary": "Fix critical BLE crash | pipe sanitized",
                    "issuetype": {"subtask": False},
                    "status": {"name": "Final Review (Agent)"},
                    "labels": ["tier-a", "severity-critical"],
                    "comment": {"comments": []},
                    "subtasks": [],
                }
            }
            res = jira_util.final_review_verdict(
                "ATT-10901",
                "PASS",
                valid_report,
                config={"JIRA_URL": "https://example.atlassian.net"},
                vendor="google",
                model="gemini-4-neon-high",
                allow_same_vendor_fallback=True,
                fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet:0steps_10m;opus:0steps_10m",
                reviewer_conv_id="conv-neon-10901",
                probe_conv_id="aa112233-0000-0000-0000-000000000001",
                opus_probe_conv_id="cc112233-0000-0000-0000-000000000003",
                probe_ts="2026-12-13T10:00:00Z",
                now_utc="2026-12-13T10:03:00Z",
                plan_model="MODEL_PLACEHOLDER_M532",
                metadata_resolver=lambda _cid: {},
                repo_root=tmpdir,
            )
            self.assertEqual(res, "PASS")
            rows = jira_util.parse_post_hoc_rereview_queue_rows(queue_path=q_path)
            self.assertEqual([r["ticket"] for r in rows], ["ATT-10425", "ATT-10901"])
            self.assertEqual(rows[1]["priority"], "P0")
            self.assertEqual(rows[1]["status"], "PENDING")
            self.assertNotIn("| pipe", rows[1]["summary"])
            staged_out = subprocess.check_output(["git", "diff", "--cached", "--name-only"], cwd=tmpdir, text=True).strip()
            self.assertEqual(staged_out, "docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md")

            # 2. Re-running on same ticket is idempotent (no duplicate row)
            jira_util.final_review_verdict(
                "ATT-10901",
                "PASS",
                valid_report,
                config={"JIRA_URL": "https://example.atlassian.net"},
                vendor="google",
                model="gemini-4-neon-high",
                allow_same_vendor_fallback=True,
                fallback_reason="anthropic_upstream_outage",
                quota_probe="sonnet:0steps_10m;opus:0steps_10m",
                reviewer_conv_id="conv-neon-10901",
                probe_conv_id="bb112233-0000-0000-0000-000000000002",
                opus_probe_conv_id="dd112233-0000-0000-0000-000000000004",
                probe_ts="2026-12-13T10:00:00Z",
                now_utc="2026-12-13T10:03:00Z",
                plan_model="MODEL_PLACEHOLDER_M532",
                metadata_resolver=lambda _cid: {},
                repo_root=tmpdir,
            )
            rows_after = jira_util.parse_post_hoc_rereview_queue_rows(queue_path=q_path)
            self.assertEqual(len(rows_after), 2)

            # 3. Tier-A independent Claude PASS does NOT append queue row
            mock_req.return_value = {
                "fields": {
                    "summary": "Independent Claude review",
                    "issuetype": {"subtask": False},
                    "status": {"name": "Final Review (Agent)"},
                    "labels": ["tier-a", "severity-major"],
                    "comment": {"comments": []},
                    "subtasks": [],
                }
            }
            jira_util.final_review_verdict(
                "ATT-10902",
                "PASS",
                valid_report,
                config={"JIRA_URL": "https://example.atlassian.net"},
                vendor="anthropic",
                model="claude-sonnet-5-5-high",
                reviewer_conv_id="conv-claude-10902",
                plan_model="MODEL_PLACEHOLDER_M405",
                metadata_resolver=lambda _cid: {},
                repo_root=tmpdir,
            )
            self.assertEqual(len(jira_util.parse_post_hoc_rereview_queue_rows(queue_path=q_path)), 2)

    @tst("TST-PRO-166.4")
    def test_append_targets_forward_cohort_not_backfill_table(self):
        backfill_row = "| P0 | `ATT-9813` | `abc1234` | 2026-12-08 | `severity-critical` | `Fallback` | `KW50 stale probe` | `PENDING` |"
        forward_row = "| P1 | `ATT-10425` | `def5678` | 2026-12-10 | `severity-major` | `Reason` | `PENDING` |"
        for backfill_first in (True, False):
            sections = [
                (
                    "## 2026-KW50 Backfill Cohort\n\n"
                    "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Stale Probe Note (S-01) | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    f"{backfill_row}\n"
                ),
                (
                    "## 2026-KW50 Forward Cohort\n\n"
                    "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    f"{forward_row}\n"
                ),
            ]
            ordered = sections if backfill_first else [sections[1], sections[0]]
            with tempfile.TemporaryDirectory() as tmpdir:
                q_path = os.path.join(tmpdir, "post_hoc_claude_rereview_queue.md")
                with open(q_path, "w", encoding="utf-8") as fh:
                    fh.write(
                        "# Post-Hoc Queue\n\n"
                        + "\n".join(ordered)
                        + "\n## Change History\n\n- 2026-12-13: init\n"
                    )
                jira_util.append_post_hoc_rereview_queue_row(
                    "ATT-10910",
                    summary="Forward fallback",
                    labels=["tier-a", "severity-major"],
                    squash_sha="Pending merge",
                    resolved_date="2026-12-13",
                    fallback_reason="probe fallback",
                    queue_path=q_path,
                    stage_in_git=False,
                )
                with open(q_path, "r", encoding="utf-8") as fh:
                    content = fh.read()
                backfill_section = content.split("## 2026-KW50 Backfill Cohort", 1)[1].split("## ", 1)[0]
                forward_section = content.split("## 2026-KW50 Forward Cohort", 1)[1].split("## ", 1)[0]
                self.assertNotIn("ATT-10910", backfill_section)
                self.assertIn("ATT-10910", forward_section)
                inserted = [ln for ln in forward_section.splitlines() if "ATT-10910" in ln]
                self.assertEqual(len(inserted), 1)
                cols = [c.strip() for c in inserted[0].strip("|").split("|")]
                self.assertEqual(len(cols), 7)
                self.assertEqual(cols[1], "`ATT-10910`")
                self.assertEqual(cols[6], "`PENDING`")

    @tst("TST-PRO-160.3")
    def test_fresh_probe_guard_blocks_full_uuid_reusing_prior_bare_hex_probe(self):
        """ATT-10502 (Q50-02): final_review_verdict normalizes prior bare 8-hex *_probe_<hex> vs new full UUID."""
        valid_report = (
            "*Pros (Was ist gut/gelungen?)*\nOK.\n\n"
            "*Cons / Auffälligkeiten / Defects Identified*\nNone.\n\n"
            "*Würdest du das freigeben? (Freigabe-Empfehlung)*\nJA — Freigabe empfohlen."
        )
        issue_payload = {
            "fields": {
                "summary": "Tier-A fallback fresh-probe normalization",
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-a"],
                "comment": {
                    "comments": [
                        {
                            "body": (
                                "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                "independent=false fallback=anthropic_upstream_outage_probe_2ee9c317 "
                                "quota_probe=claude-sonnet-5-5-high:100%_outage_probe_2ee9c317_step0_10m]\n\n"
                                "[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
                            )
                        }
                    ]
                },
                "subtasks": [],
            }
        }
        with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch("jira_util.jira_request", return_value=issue_payload), \
             patch("jira_util.assign_issue"), \
             patch("jira_util.add_comment"):
            with self.assertRaises(SystemExit) as ctx:
                jira_util.final_review_verdict(
                    "ATT-10960",
                    "PASS",
                    valid_report,
                    config={"JIRA_URL": "https://example.atlassian.net"},
                    vendor="google",
                    model="gemini-4-neon-high",
                    allow_same_vendor_fallback=True,
                    fallback_reason="anthropic_upstream_outage",
                    quota_probe="sonnet:0steps_10m;opus:0steps_10m",
                    reviewer_conv_id="conv-neon-10960",
                    probe_conv_id="2ee9c317-1111-2222-3333-444444444444",
                    opus_probe_conv_id="3ff9c317-1111-2222-3333-555555555555",
                    probe_ts="2026-12-14T10:00:00Z",
                    now_utc="2026-12-14T10:03:00Z",
                    plan_model="MODEL_PLACEHOLDER_M532",
                    metadata_resolver=lambda _cid: {},
                )
            self.assertEqual(ctx.exception.code, 1)


class TestATT10568AutoGateBypassGuard(unittest.TestCase):
    """ATT-10568: Systemic countermeasure preventing tier-b/tier-c & failed-auto_gate Stage 6 / merge bypasses."""

    VALID_REPORT = (
        "* *Pros (Was ist gut/gelungen?)*:\n  - Clean fix and tests.\n"
        "* *Cons / Auffälligkeiten / Defects Identified (Was ist kritisch/unvollständig?)*:\n  - None.\n"
        "* *Würdest du das freigeben? (Freigabe-Empfehlung)*:\n  - JA — Freigabe empfohlen."
    )

    @staticmethod
    def _write_bundle(root_dir, ticket_key, verdict="PASS", run_started_utc="2026-12-16T00:30:00+00:00"):
        import hashlib

        bundle_dir = os.path.join(root_dir, "docs", "engineering", "test_evidence", "tickets", ticket_key)
        os.makedirs(bundle_dir, exist_ok=True)
        summary_bytes = json.dumps(
            {
                "ticket_key": ticket_key,
                "verdict": verdict,
                "run_started_utc": run_started_utc,
            }
        ).encode("utf-8")
        with open(os.path.join(bundle_dir, "evidence_summary.json"), "wb") as sf:
            sf.write(summary_bytes)
        manifest_data = {
            "ticket_key": ticket_key,
            "run_started_utc": run_started_utc,
            "files": {
                "evidence_summary.json": hashlib.sha256(summary_bytes).hexdigest(),
            },
        }
        with open(os.path.join(bundle_dir, "manifest.json"), "w", encoding="utf-8") as mf:
            json.dump(manifest_data, mf)

    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_submit_tier_c_blocks_missing_or_failed_auto_gate_and_accepts_pass_or_bundle(
        self, _mock_cfg, mock_req, mock_comment, mock_trans
    ):
        # 1. Missing auto_gate (comments=[]) -> rejected with exit(1)
        mock_req.return_value = {
            "fields": {"summary": "Tier C", "status": {"name": "Test"}, "labels": ["tier-c"], "comment": {"comments": []}}
        }
        err_missing = io.StringIO()
        with patch("sys.stderr", err_missing):
            with self.assertRaises(SystemExit) as cm_missing:
                jira_util.submit_tier_c("ATT-99562", "Attempt without auto_gate")
        self.assertEqual(cm_missing.exception.code, 1)
        self.assertIn("ATT-10568", err_missing.getvalue())
        mock_comment.assert_not_called()
        mock_trans.assert_not_called()

        # 2. ATT-10562 pattern: [auto-gate:...:FAIL] + FAIL bundle -> rejected
        with tempfile.TemporaryDirectory() as tmpdir:
            self._write_bundle(tmpdir, "ATT-99562", verdict="FAIL", run_started_utc="2026-12-15T00:40:30+00:00")
            mock_req.return_value = {
                "fields": {
                    "summary": "Tier C",
                    "status": {"name": "Test"},
                    "labels": ["tier-c"],
                    "comment": {
                        "comments": [
                            {
                                "created": "2026-12-15T00:48:51.000+0100",
                                "body": "Marker: `[auto-gate:ATT-99562:163c4016:FAIL]`",
                            }
                        ]
                    },
                }
            }
            err_fail = io.StringIO()
            with patch("sys.stderr", err_fail):
                with self.assertRaises(SystemExit) as cm_fail:
                    jira_util.submit_tier_c("ATT-99562", "Bypass failed auto_gate", repo_root=tmpdir)
            self.assertEqual(cm_fail.exception.code, 1)
            self.assertIn("Unresolved auto-gate FAIL", err_fail.getvalue())

            # 3. Subsequent PASS bundle newer than Jira FAIL comment -> accepted
            self._write_bundle(tmpdir, "ATT-99562", verdict="PASS", run_started_utc="2026-12-15T01:05:00+00:00")
            res = jira_util.submit_tier_c("ATT-99562", "Fixed and verified.", repo_root=tmpdir)
            self.assertEqual(res, "ATT-99562")
            mock_comment.assert_called_once()
            mock_trans.assert_called_once_with(
                "ATT-99562", "final review (agent)", role="agent1", inject_context=False, repo_root=tmpdir
            )

        # 4. Earlier Jira FAIL followed by newer Jira PASS comment -> accepted
        mock_comment.reset_mock()
        mock_trans.reset_mock()
        mock_req.return_value = {
            "fields": {
                "summary": "Tier C",
                "status": {"name": "Test"},
                "labels": ["tier-c"],
                "comment": {
                    "comments": [
                        {"body": "Marker: `[auto-gate:ATT-99562:163c4016:FAIL]`"},
                        {"body": "Marker: `[auto-gate:ATT-99562:deadbeef:PASS]`"},
                    ]
                },
            }
        }
        res2 = jira_util.submit_tier_c("ATT-99562", "Re-ran auto_gate and passed.")
        self.assertEqual(res2, "ATT-99562")
        mock_trans.assert_called_once()

    @patch("jira_util.assign_issue")
    @patch("jira_util.transition_issue")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request")
    def test_final_review_verdict_pass_blocks_missing_or_failed_auto_gate_while_allowing_bounce(
        self, mock_req, mock_comment, mock_trans, _mock_assign
    ):
        mock_cfg = {"JIRA_URL": "https://example.atlassian.net"}

        # 1. tier-c with unresolved [auto-gate:...:FAIL] cannot PASS Stage 6
        mock_req.return_value = {
            "fields": {
                "issuetype": {"subtask": False},
                "status": {"name": "Final Review (Agent)"},
                "labels": ["tier-c"],
                "comment": {"comments": [{"body": "Marker: `[auto-gate:ATT-99562:163c4016:FAIL]`"}]},
                "subtasks": [],
            }
        }
        with self.assertRaises(SystemExit) as cm_pass_fail:
            jira_util.final_review_verdict("ATT-99562", "PASS", self.VALID_REPORT, config=mock_cfg)
        self.assertEqual(cm_pass_fail.exception.code, 1)
        mock_comment.assert_not_called()

        # 2. tier-b with zero auto_gate markers/bundle cannot PASS Stage 6
        mock_req.return_value["fields"]["labels"] = ["tier-b"]
        mock_req.return_value["fields"]["comment"]["comments"] = []
        with self.assertRaises(SystemExit) as cm_b_missing:
            jira_util.final_review_verdict("ATT-99563", "PASS", self.VALID_REPORT, config=mock_cfg)
        self.assertEqual(cm_b_missing.exception.code, 1)

        # 3. BOUNCE remains permitted even when auto_gate failed/missing
        res_bounce = jira_util.final_review_verdict("ATT-99562", "BOUNCE", "Re-run auto_gate.", config=mock_cfg)
        self.assertEqual(res_bounce, "BOUNCE_1")
        mock_trans.assert_called_with("ATT-99562", "implementation", role="agent2", inject_context=False)

        # 4. tier-a with unresolved [auto-gate:...:FAIL] also blocked from PASS
        mock_comment.reset_mock()
        mock_req.return_value["fields"]["labels"] = ["tier-a"]
        mock_req.return_value["fields"]["comment"]["comments"] = [
            {"body": "Marker: `[auto-gate:ATT-99564:163c4016:FAIL]`"}
        ]
        with self.assertRaises(SystemExit) as cm_a_fail:
            jira_util.final_review_verdict(
                "ATT-99564", "PASS", self.VALID_REPORT, config=mock_cfg,
                vendor="anthropic", model="claude-sonnet-5-5-high",
            )
        self.assertEqual(cm_a_fail.exception.code, 1)
        mock_comment.assert_not_called()

        # 5. tier-c with [auto-gate:...:PASS] succeeds on Stage 6 PASS
        mock_req.return_value["fields"]["labels"] = ["tier-c"]
        mock_req.return_value["fields"]["comment"]["comments"] = [
            {"body": "Marker: `[auto-gate:ATT-99562:deadbeef:PASS]`"}
        ]
        res_pass = jira_util.final_review_verdict("ATT-99562", "PASS", self.VALID_REPORT, config=mock_cfg)
        self.assertEqual(res_pass, "PASS")

    @patch("jira_util.jira_request")
    def test_verify_stage6_pass_verdict_blocks_merge_without_passing_auto_gate(self, mock_req):
        cfg = {"JIRA_URL": "https://example.atlassian.net"}
        stage6_pass_comment = {"body": "[FINAL REVIEW (AGENT) — PASS]\nApproved."}

        # 1. tier-c with Stage 6 PASS + auto-gate FAIL -> blocked from --merge-ticket
        mock_req.return_value = {
            "fields": {
                "labels": ["tier-c"],
                "comment": {
                    "comments": [
                        {"body": "Marker: `[auto-gate:ATT-99562:163c4016:FAIL]`"},
                        stage6_pass_comment,
                    ]
                },
            }
        }
        ok, msg = jira_util.verify_stage6_pass_verdict("ATT-99562", config=cfg)
        self.assertFalse(ok)
        self.assertIn("ATT-10568", msg)

        # 2. tier-b with Stage 6 PASS + verified PASS evidence bundle on disk -> passes
        with tempfile.TemporaryDirectory() as tmpdir:
            self._write_bundle(tmpdir, "ATT-99565", verdict="PASS")
            mock_req.return_value = {
                "fields": {"labels": ["tier-b"], "comment": {"comments": [stage6_pass_comment]}}
            }
            ok_bundle, _ = jira_util.verify_stage6_pass_verdict("ATT-99565", config=cfg, repo_root=tmpdir)
            self.assertTrue(ok_bundle)

        # 3. Non-code bug resolution (resolution-duplicate) remains exempted
        mock_req.return_value = {
            "fields": {
                "labels": ["tier-c", "resolution-duplicate"],
                "comment": {"comments": [stage6_pass_comment]},
            }
        }
        ok_dup, _ = jira_util.verify_stage6_pass_verdict("ATT-99566", config=cfg)
        self.assertTrue(ok_dup)

    @patch("jira_util.assign_issue")
    @patch("jira_util.jira_request")
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_transition_issue_blocks_direct_move_to_final_review_agent_without_auto_gate(
        self, _mock_cfg, mock_req, _mock_assign
    ):
        mock_req.side_effect = [
            {
                "fields": {
                    "issuetype": {"name": "Verbesserung", "subtask": False},
                    "status": {"name": "Test"},
                    "summary": "Tier-C bypass attempt via move",
                    "parent": {},
                    "labels": ["tier-c"],
                    "comment": {"comments": [{"body": "Marker: `[auto-gate:ATT-99567:163c4016:FAIL]`"}]},
                }
            },
            {"transitions": [{"id": "6", "name": "Final Review (Agent)", "to": {"name": "Final Review (Agent)"}}]},
        ]
        with self.assertRaises(SystemExit) as cm:
            jira_util.transition_issue("ATT-99567", "final review (agent)", role="agent1", inject_context=False)
        self.assertEqual(cm.exception.code, 1)

    def test_qa_gate_progression_rejects_pass_superseded_by_newer_fail(self):
        agent2_id = jira_util.ROLE_ACCOUNT_IDS["agent2"]
        comments = [
            {"body": "Marker: `[auto-gate:ATT-99568:11111111:PASS]`"},
            {"body": "Marker: `[auto-gate:ATT-99568:22222222:FAIL]`"},
            {"author": {"accountId": agent2_id}, "body": "[FINAL REVIEW (AGENT) — PASS]"},
        ]
        self.assertFalse(jira_util._evaluate_qa_gate_progression("tier-c", "ATT-99568", [], comments))


if __name__ == "__main__":
    unittest.main()
