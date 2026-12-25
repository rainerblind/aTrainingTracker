#!/usr/bin/env python3
"""
Focused unit tests for ATT-10791 (Q51-04):
- Coordinator-only post-weekly-rollup & full 4-section extraction/validation
- Idempotency superseding broken Agent 1 / stub markers
- close-retro Coordinator authorship + full Proposals / QA Findings / Risk Review enforcement
- cmd_move blocking agent1 from transitioning directly to Final Review (Human)
"""

import os
import sys
import tempfile
import unittest
from unittest.mock import patch

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
TOOLS_DIR = os.path.join(REPO_ROOT, "tools")
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import jira_util
from verify_requirement_governance import tst


def _full_retro_markdown(include_delivery=True, include_proposals=True, include_qa=True, include_risk=True, delivery_body="- `ATT-10791` merged."):
    parts = ["# Sprint Review & Retrospective: Schicht 2026-12-25_01_Früh (ATT-10936)", ""]
    if include_delivery:
        parts.extend(["## 1. Sprint Delivery Summary (3 / 3 Tickets = 8.0 SP)", delivery_body, ""])
    if include_proposals:
        parts.extend(["## 3. Retrospective Insights & Proposals", "- Proposal P1: Enforce coordinator authorship.", ""])
    if include_qa:
        parts.extend(["## 4. QA Findings & Corrective Actions", "- QA Audit: 2/2 COMPLIANT (0 open CAs).", ""])
    if include_risk:
        parts.extend(["## 5. Per-Sprint Risk Review", "- RISK-001..012 reviewed and stable; 0 High-exposure risks.", ""])
    return "\n".join(parts)


def _valid_coordinator_rollup_comment(sprint_name="2026-12-25_01_Früh", retro_key="ATT-10936"):
    return {
        "author": {
            "accountId": jira_util.ROLE_ACCOUNT_IDS["coordinator"],
            "displayName": "AI Coordinator",
        },
        "body": (
            "[Automated comment by AI Coordinator]\n\n"
            f"h3. [Schicht-Retro-Rollup: {sprint_name}] ({retro_key})\n"
            "* *Source Retro*: Sprint Review & Retrospective\n\n"
            "h4. Sprint Delivery Summary\n"
            "* Merged ATT-10791 and sibling lanes cleanly onto sprint branch.\n\n"
            "h4. Proposals & Retrospective Insights\n"
            "* Proposal P1: Enforce Coordinator authorship and full section body.\n\n"
            "h4. QA Findings & Corrective Actions\n"
            "* QA Audit 2/2 COMPLIANT with zero open corrective actions.\n\n"
            "h4. Risk Review\n"
            "* RISK-001..012 reviewed and stable with zero High-exposure risks."
        ),
    }


class TestRetroRollupAndMoveGuardATT10791(unittest.TestCase):
    """Q51-04 / ATT-10791: Coordinator authorship, full section body, and cmd_move guard."""

    @tst("TST-PRO-179.1")
    @patch("jira_util.add_comment")
    def test_post_weekly_rollup_rejects_non_coordinator_roles(self, mock_comment):
        for bad_role in ("agent1", "agent2", "qa", "human"):
            with self.assertRaises(SystemExit) as ctx:
                jira_util.post_weekly_retro_rollup(sprint_arg="2026-12-25_01_Früh", role=bad_role)
            self.assertNotEqual(ctx.exception.code, 0)
        mock_comment.assert_not_called()

    @tst("TST-PRO-179.1")
    @patch("jira_util.add_comment")
    @patch("jira_util.jira_request", return_value={"values": [{"id": 1}]})
    @patch("jira_util.resolve_sprint_object", return_value={"id": 602, "name": "2026-12-25_01_Früh"})
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_post_weekly_rollup_extracts_all_4_sections_and_rejects_missing_or_empty(
        self, _mock_cfg, _mock_sprint, _mock_req, mock_comment
    ):
        # Reject missing / empty required sections loudly
        bad_cases = [
            _full_retro_markdown(include_delivery=False),
            _full_retro_markdown(include_delivery=True, delivery_body="TBD"),
            _full_retro_markdown(include_proposals=False),
            _full_retro_markdown(include_qa=False),
            _full_retro_markdown(include_risk=False),
        ]
        for idx, md in enumerate(bad_cases):
            with tempfile.TemporaryDirectory() as tmpdir:
                p = os.path.join(tmpdir, f"Sprint_Review_and_Retro_ATT-1093{idx}.md")
                with open(p, "w", encoding="utf-8") as fh:
                    fh.write(md)
                with self.assertRaises(SystemExit) as ctx:
                    jira_util.post_weekly_retro_rollup(
                        sprint_arg="2026-12-25_01_Früh", retro_file=p, role="coordinator", weekly_key="ATT-10812"
                    )
                self.assertNotEqual(ctx.exception.code, 0)
        mock_comment.assert_not_called()

        # Valid 4-section file extracts full Delivery Summary body (ATT-10507), Proposals, QA Findings, and Risk Review
        with tempfile.TemporaryDirectory() as tmpdir:
            p = os.path.join(tmpdir, "Sprint_Review_and_Retro_ATT-10936.md")
            with open(p, "w", encoding="utf-8") as fh:
                fh.write(_full_retro_markdown(delivery_body="| ATT-10791 | Merged | Full delivery table row |"))
            with patch("jira_util._weekly_rollup_already_posted", return_value=False):
                wkey = jira_util.post_weekly_retro_rollup(
                    sprint_arg="2026-12-25_01_Früh", retro_file=p, role="coordinator", weekly_key="ATT-10812"
                )
        self.assertEqual(wkey, "ATT-10812")
        mock_comment.assert_called_once()
        posted_body = mock_comment.call_args[0][1]
        self.assertIn("[Schicht-Retro-Rollup: 2026-12-25_01_Früh] (ATT-10936)", posted_body)
        self.assertIn("Full delivery table row", posted_body)
        self.assertIn("Proposal P1: Enforce coordinator authorship.", posted_body)
        self.assertIn("QA Audit: 2/2 COMPLIANT", posted_body)
        self.assertIn("RISK-001..012 reviewed and stable", posted_body)

    @tst("TST-PRO-179.1")
    @patch("jira_util.add_comment")
    @patch("jira_util.ensure_weekly_retro_ticket", return_value="ATT-10536")
    @patch("jira_util.resolve_sprint_object", return_value={"id": 576, "name": "2026-12-16_02_Spät"})
    @patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"})
    def test_post_weekly_rollup_supersedes_existing_agent1_stub_on_weekly_ticket(
        self, _mock_cfg, _mock_sprint, _mock_weekly, mock_comment
    ):
        agent1_stub = {
            "author": {
                "accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"],
                "displayName": "AI Agent 1 (Implementer)",
            },
            "body": (
                "[Automated comment by AI Agent 1 (Implementer)]\n\n"
                "h3. [Schicht-Retro-Rollup: 2026-12-16_02_Spät] (ATT-10614)\n"
                "* Schicht `2026-12-16_02_Spät` closed; see `docs/engineering/retros/` for full details."
            ),
        }

        def fake_req(url, method="GET", payload=None, role="coordinator"):
            if "/rest/agile/1.0/board" in url:
                return {"values": [{"id": 1}]}
            if "/rest/api/3/issue/ATT-10536/comment" in url:
                return {"comments": [agent1_stub], "total": 1}
            return {}

        with tempfile.TemporaryDirectory() as tmpdir:
            p = os.path.join(tmpdir, "Sprint_Review_and_Retro_ATT-10614.md")
            with open(p, "w", encoding="utf-8") as fh:
                fh.write(_full_retro_markdown())
            with patch("jira_util.jira_request", side_effect=fake_req):
                res = jira_util.post_weekly_retro_rollup(
                    sprint_arg="2026-12-16_02_Spät", retro_file=p, role="coordinator", weekly_key="ATT-10536"
                )
        self.assertEqual(res, "ATT-10536")
        mock_comment.assert_called_once()

    def _run_close_retro_with_comments(self, comments_pages):
        retro_issue = {
            "key": "ATT-10936",
            "fields": {
                "summary": "Review & Retro - Schicht 2026-12-25_01_Früh",
                "issuetype": {"name": "Feature", "subtask": False},
                "status": {"name": "Zu erledigen"},
                "labels": ["process", "retro"],
                "customfield_10020": [{"id": 602, "name": "2026-12-25_01_Früh", "state": "active"}],
                "comment": {"comments": [{"body": "h2. Quantitative Sprint Process Metrics (PA 4.1 & PA 4.2)"}]},
            },
        }
        transitions_posted = []

        def fake_req(url, method="GET", payload=None, role="coordinator"):
            if "/rest/api/2/issue/ATT-10936" in url and "/transitions" not in url and "/comment" not in url:
                return retro_issue
            if "/rest/api/3/search/jql" in url or "/rest/api/2/search" in url:
                return {
                    "issues": [
                        {
                            "key": "ATT-10812",
                            "fields": {
                                "summary": "Wochen Review & Retro - 2026-KW52",
                                "status": {"name": "Zu erledigen"},
                                "labels": ["weekly-retro"],
                            },
                        }
                    ],
                    "isLast": True,
                }
            if "/rest/api/3/issue/ATT-10812/comment" in url:
                if "startAt=0" not in url and len(comments_pages) > 1:
                    return comments_pages[1]
                return comments_pages[0]
            if "/rest/api/3/issue/ATT-10936/transitions" in url:
                if method == "GET":
                    return {"transitions": [{"id": "41", "name": "Erledigt", "to": {"name": "Erledigt"}}]}
                if method == "POST":
                    transitions_posted.append(payload)
                    return {}
            return {}

        with tempfile.TemporaryDirectory() as tmpdir:
            retro_dir = os.path.join(tmpdir, "docs", "engineering", "retros")
            os.makedirs(retro_dir, exist_ok=True)
            with open(os.path.join(retro_dir, "Sprint_Review_and_Retro_ATT-10936.md"), "w", encoding="utf-8") as fh:
                fh.write(_full_retro_markdown())
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.jira_request", side_effect=fake_req):
                res = jira_util.close_retro_ticket("ATT-10936", role="coordinator", repo_root=tmpdir)
        return res, transitions_posted

    @tst("TST-PRO-179.2")
    def test_close_retro_rejects_non_coordinator_stub_and_incomplete_sections(self):
        # 0. Author-less comment with spoofed Coordinator body prefix AND non-coordinator accountId with spoofed displayName -> rejected
        authorless_spoof = {
            "body": _valid_coordinator_rollup_comment()["body"],
        }
        spoofed_acc_id = {
            "author": {"accountId": "712020:not-coordinator", "displayName": "AI Coordinator"},
            "body": _valid_coordinator_rollup_comment()["body"],
        }
        self.assertFalse(jira_util._is_coordinator_comment(authorless_spoof))
        self.assertFalse(jira_util._is_coordinator_comment(spoofed_acc_id))
        # 1. Agent 1 author even with full body text or spoofed header -> rejected
        spoofed_agent1 = {
            "author": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"], "displayName": "AI Agent 1 (Implementer)"},
            "body": _valid_coordinator_rollup_comment()["body"],
        }
        # 2. 195-char Coordinator stub -> rejected
        short_coord_stub = {
            "author": {"accountId": jira_util.ROLE_ACCOUNT_IDS["coordinator"], "displayName": "AI Coordinator"},
            "body": "h3. [Schicht-Retro-Rollup: 2026-12-25_01_Früh] (ATT-10936)\n* Closed; see docs.",
        }
        # 3. Long Coordinator comment with placeholder-only Risk Review (TBD) -> rejected
        missing_risk = {
            "author": {"accountId": jira_util.ROLE_ACCOUNT_IDS["coordinator"], "displayName": "AI Coordinator"},
            "body": (
                "h3. [Schicht-Retro-Rollup: 2026-12-25_01_Früh] (ATT-10936)\n"
                "h4. Proposals\n* Proposal P1: Long substantive text explaining process improvement in detail for weekly review. "
                + ("Details " * 15) + "\n"
                "h4. QA Findings\n* QA Audit: 2/2 COMPLIANT across all 6 ASPICE dimensions with zero open CAs.\n"
                "h4. Risk Review\nTBD\n"
            ),
        }
        for bad_comment in (authorless_spoof, spoofed_acc_id, spoofed_agent1, short_coord_stub, missing_risk):
            with self.assertRaises(SystemExit) as ctx:
                self._run_close_retro_with_comments([{"comments": [bad_comment], "total": 1}])
            self.assertNotEqual(ctx.exception.code, 0)

    @tst("TST-PRO-179.2")
    def test_close_retro_accepts_valid_coordinator_rollup_even_after_old_agent1_stub_paginated(self):
        agent1_stub = {
            "author": {"accountId": jira_util.ROLE_ACCOUNT_IDS["agent1"], "displayName": "AI Agent 1 (Implementer)"},
            "body": "h3. [Schicht-Retro-Rollup: 2026-12-25_01_Früh] (ATT-10936)\n* Stub.",
        }
        valid_coord = _valid_coordinator_rollup_comment("2026-12-25_01_Früh", "ATT-10936")
        res, posted = self._run_close_retro_with_comments([
            {"comments": [agent1_stub], "total": 2},
            {"comments": [valid_coord], "total": 2},
        ])
        self.assertTrue(res)
        self.assertEqual(posted, [{"transition": {"id": "41"}}])

        # Also verify real Jira Cloud v3 ADF multi-block comment (separate heading level=4 + bulletList nodes)
        cloud_adf_coord = {
            "author": {"accountId": jira_util.ROLE_ACCOUNT_IDS["coordinator"], "displayName": "AI Coordinator"},
            "body": {
                "version": 1,
                "type": "doc",
                "content": [
                    {"type": "paragraph", "content": [{"type": "text", "text": "[Automated comment by AI Coordinator]"}]},
                    {"type": "heading", "attrs": {"level": 3}, "content": [{"type": "text", "text": "[Schicht-Retro-Rollup: 2026-12-25_01_Früh] (ATT-10936)"}]},
                    {"type": "heading", "attrs": {"level": 4}, "content": [{"type": "text", "text": "3. Retrospective Insights & Proposals"}]},
                    {"type": "bulletList", "content": [{"type": "listItem", "content": [{"type": "paragraph", "content": [{"type": "text", "text": "Proposal P1: Enforce coordinator authorship and full sections in weekly rollup."}]}]}]},
                    {"type": "heading", "attrs": {"level": 4}, "content": [{"type": "text", "text": "4. QA Findings & Corrective Actions"}]},
                    {"type": "bulletList", "content": [{"type": "listItem", "content": [{"type": "paragraph", "content": [{"type": "text", "text": "QA Audit 2/2 COMPLIANT across all 6 ASPICE dimensions with zero open CAs."}]}]}]},
                    {"type": "heading", "attrs": {"level": 4}, "content": [{"type": "text", "text": "5. Per-Sprint Risk Review"}]},
                    {"type": "bulletList", "content": [{"type": "listItem", "content": [{"type": "paragraph", "content": [{"type": "text", "text": "RISK-001..012 reviewed and stable with zero High-exposure risks."}]}]}]},
                ],
            },
        }
        res_adf, posted_adf = self._run_close_retro_with_comments([{"comments": [cloud_adf_coord], "total": 1}])
        self.assertTrue(res_adf)
        self.assertEqual(posted_adf, [{"transition": {"id": "41"}}])

        # Also verify Jira Cloud v3 ADF inlineCard preserves ATT-10614 key & multi-item bulletList does not glue items
        inline_card_adf = {
            "author": {"accountId": jira_util.ROLE_ACCOUNT_IDS["coordinator"], "displayName": "AI Coordinator"},
            "body": {
                "version": 1,
                "type": "doc",
                "content": [
                    {
                        "type": "heading",
                        "attrs": {"level": 3},
                        "content": [
                            {"type": "text", "text": "[Schicht-Retro-Rollup: 2026-12-16_02_Spät] ("},
                            {"type": "inlineCard", "attrs": {"url": "https://atrainingtracker.atlassian.net/browse/ATT-10614"}},
                            {"type": "text", "text": ")"},
                        ],
                    },
                    {"type": "heading", "attrs": {"level": 4}, "content": [{"type": "text", "text": "3. Proposals"}]},
                    {
                        "type": "bulletList",
                        "content": [
                            {"type": "listItem", "content": [{"type": "paragraph", "content": [{"type": "text", "text": "Proposal 1: Keep items separate."}]}]},
                            {"type": "listItem", "content": [{"type": "paragraph", "content": [{"type": "text", "text": "Proposal 2: Preserve inlineCard keys."}]}]},
                        ],
                    },
                    {"type": "heading", "attrs": {"level": 4}, "content": [{"type": "text", "text": "4. QA Findings"}]},
                    {"type": "paragraph", "content": [{"type": "text", "text": "QA Audit 2/2 COMPLIANT across all 6 ASPICE criteria."}]},
                    {"type": "heading", "attrs": {"level": 4}, "content": [{"type": "text", "text": "5. Risk Review"}]},
                    {"type": "paragraph", "content": [{"type": "text", "text": "RISK-001..012 reviewed and stable with zero High-exposure items."}]},
                ],
            },
        }
        adf_lines = jira_util._adf_body_to_lines(inline_card_adf["body"])
        self.assertIn("Proposal 1: Keep items separate.\nProposal 2: Preserve inlineCard keys.", adf_lines)
        ok_ic, reason_ic = jira_util._validate_retro_rollup_comment(inline_card_adf, sprint_name=None, retro_key="ATT-10614")
        self.assertTrue(ok_ic, reason_ic)

    @tst("TST-PRO-179.3")
    def test_cmd_move_blocks_agent1_and_qa_from_final_review_human_while_allowing_subtasks_and_authorized_roles(self):
        # Parent ticket: agent1 and qa are blocked from Final Review (Human) & aliases via transition_issue/cmd_move
        parent_issue = {
            "fields": {
                "issuetype": {"name": "Bug", "subtask": False},
                "status": {"name": "Test"},
                "summary": "Parent bug",
                "parent": {},
            }
        }
        subtask_issue = {
            "fields": {
                "issuetype": {"name": "Sub-task", "subtask": True},
                "status": {"name": "In Bearbeitung"},
                "summary": "[Analysis] Subtask",
                "parent": {"key": "ATT-10791"},
            }
        }
        for bad_role in ("agent1", "qa"):
            for alias in ("final review (human)", "final review", "human_review", "human", "i.o."):
                with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                     patch("jira_util.jira_request", return_value=parent_issue):
                    with self.assertRaises(SystemExit) as ctx:
                        jira_util.cmd_move("ATT-10644", alias, role=bad_role)
                    self.assertNotEqual(ctx.exception.code, 0)

        # Subtask transitions 'review' and 'human' by agent1 are NOT blocked by parent Final Review (Human) guard
        def fake_subtask_req(url, method="GET", payload=None, role="agent1"):
            if "/transitions" in url:
                return {"transitions": [{"id": "31", "name": "In Überprüfung", "to": {"name": "In Überprüfung"}}]} if method == "GET" else {}
            return subtask_issue

        with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch("jira_util.jira_request", side_effect=fake_subtask_req), \
             patch("jira_util.assign_issue"):
            jira_util.cmd_move("ATT-10799", "review", role="agent1")

        # Authorized roles (coordinator, agent2) pass through for Final Review (Human); agent1 passes for non-human stages
        with patch("jira_util.transition_issue") as mock_trans:
            jira_util.cmd_move("ATT-10644", "final review (human)", role="coordinator")
            jira_util.cmd_move("ATT-10644", "final review (human)", role="agent2")
            jira_util.cmd_move("ATT-10644", "implementation", role="agent1")
            self.assertEqual(mock_trans.call_count, 3)

    @tst("TST-PRO-179.4")
    def test_att10614_retro_file_extracts_all_4_required_sections(self):
        retro_path = os.path.join(REPO_ROOT, "docs", "engineering", "retros", "Sprint_Review_and_Retro_ATT-10614.md")
        extracted = jira_util.extract_retro_highlights_markdown(retro_path, require_complete=True)
        self.assertIn("Sprint Delivery Summary", extracted)
        self.assertIn("Proposals", extracted)
        self.assertIn("QA Findings", extracted)
        self.assertIn("Risk Review", extracted)
        self.assertGreaterEqual(len(extracted), jira_util.MIN_RETRO_ROLLUP_BODY_CHARS)


if __name__ == "__main__":
    unittest.main()
