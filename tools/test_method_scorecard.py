#!/usr/bin/env python3
"""
Unit tests for tools/method_scorecard.py (ATT-9539, Lean AAA v2 Weekly Method Scorecard).
"""

import json
import os
import sys
import tempfile
import unittest
from unittest.mock import patch

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
TOOLS_DIR = os.path.join(REPO_ROOT, "tools")
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import method_scorecard
from verify_requirement_governance import tst


class TestMethodScorecard(unittest.TestCase):
    def test_parse_iso_week(self):
        label, start, end = method_scorecard.parse_iso_week("2026-KW47")
        self.assertEqual(label, "2026-KW47")
        self.assertEqual(start.isoformat(), "2026-11-16")
        self.assertEqual(end.isoformat(), "2026-11-22")

        label2, _, _ = method_scorecard.parse_iso_week("2026-W48")
        self.assertEqual(label2, "2026-KW48")

        with self.assertRaises(ValueError):
            method_scorecard.parse_iso_week("2026-99-bad")

    def test_classify_path_five_protocol_classes(self):
        self.assertEqual(method_scorecard.classify_path("app/src/main/java/Foo.kt"), "production_code")
        self.assertEqual(method_scorecard.classify_path("app/src/test/java/FooTest.kt"), "tests")
        self.assertEqual(method_scorecard.classify_path("app/src/androidTest/java/BarTest.kt"), "tests")
        self.assertEqual(method_scorecard.classify_path("docs/engineering/tickets/ATT-1.md"), "per_ticket_docs")
        self.assertEqual(method_scorecard.classify_path("docs/engineering/analysis/ATT-1_analysis.md"), "per_ticket_docs")
        self.assertEqual(method_scorecard.classify_path("docs/requirements/req_ui.md"), "living_specs")
        self.assertEqual(method_scorecard.classify_path("docs/architecture.md"), "living_specs")
        self.assertEqual(method_scorecard.classify_path("tools/jira_util.py"), "process_tooling_and_other_docs")
        self.assertEqual(method_scorecard.classify_path(".agents/rules/aspice_governance.md"), "process_tooling_and_other_docs")

    def test_parse_git_numstat_output(self):
        sample = "\n".join([
            "COMMIT:aaaa",
            "60\t10\tapp/src/main/java/Foo.kt",
            "40\t5\tapp/src/test/java/FooTest.kt",
            "COMMIT:bbbb",
            "100\t0\tdocs/engineering/tickets/ATT-1.md",
        ])
        res = method_scorecard.parse_git_numstat_output(sample)
        self.assertEqual(res["effort_split"]["total_lines_added"], 200)
        self.assertEqual(res["effort_split"]["classes"]["production_code"]["share_percent"], 30.0)
        self.assertEqual(res["effort_split"]["classes"]["tests"]["share_percent"], 20.0)
        self.assertEqual(res["effort_split"]["classes"]["per_ticket_docs"]["share_percent"], 50.0)
        self.assertEqual(res["commits"]["total_non_merge_commits"], 2)
        self.assertEqual(res["commits"]["commits_touching_production_code"], 1)
        self.assertEqual(res["commits"]["commits_touching_production_code_percent"], 50.0)

    def test_compute_and_render_with_baseline_deltas_and_idempotent_jsonl(self):
        with tempfile.TemporaryDirectory() as tmp:
            baseline_path = os.path.join(tmp, "baseline.json")
            with open(baseline_path, "w", encoding="utf-8") as f:
                json.dump({
                    "iso_week": "2026-KW47",
                    "effort_split_by_path_class": {
                        "classes": {
                            "production_code": {"share_percent": 18.6},
                            "tests": {"share_percent": 27.2},
                            "per_ticket_docs": {"share_percent": 13.2},
                            "living_specs": {"share_percent": 15.9},
                            "process_tooling_and_other_docs": {"share_percent": 25.0},
                        }
                    },
                    "commits": {"commits_touching_production_code_percent": 52.3},
                    "gate_and_review_effectiveness": {
                        "gates_1_to_5": {"revision_rate_percent": 6.16},
                        "stage_6_cold_review": {"ticket_bounce_rate_percent": 34.5},
                    },
                    "escapes": {"process_escape_bugs_count": 5},
                    "throughput_and_cost": {
                        "completed_tickets": 160,
                        "completed_story_points": 313.0,
                        "mean_wall_minutes_per_ticket_across_3_lanes": 43.9,
                    },
                    "human_po_effort": {"weekly_po_minutes_measured": None},
                }, f)

            pm_path = os.path.join(tmp, "process_metrics.jsonl")
            with open(pm_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({
                    "sprint_name": "2026-11-23_01_Früh",
                    "process_version": "aaa-v2",
                    "throughput": {"completed_tickets": 10, "completed_story_points": 25.0},
                    "quality_gates": {
                        "gates": {
                            "gate_1": {"total_subtasks": 10, "revisions": 1},
                            "gate_6": {"total_tickets": 10, "revisions": 4, "bounces": 5},
                        }
                    },
                }) + "\n")

            fake_git = method_scorecard.parse_git_numstat_output(
                "COMMIT:1\n30\t0\tapp/src/main/A.kt\n70\t0\tapp/src/test/ATest.kt\n"
            )
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW48",
                    repo_root=tmp,
                    process_version="aaa-v2",
                    baseline_path=baseline_path,
                    process_metrics_path=pm_path,
                    po_minutes_override=45.0,
                    query_jira=False,
                    filter_process_version=True,
                )

            self.assertEqual(card["comparisons"]["production_code_share_percent"]["delta"], 11.4)
            self.assertEqual(card["comparisons"]["stage_6_ticket_bounce_rate_percent"]["current"], 40.0)
            self.assertEqual(card["comparisons"]["stage_6_ticket_bounce_rate_percent"]["delta"], 5.5)
            self.assertEqual(card["human_po_minutes"], 45.0)

            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("[method-scorecard:2026-KW48:aaa-v2]", md)
            self.assertIn("+11.4 pp", md)
            self.assertIn("45.0 min", md)

            # Upsert twice -> strictly 1 row
            out_jsonl = os.path.join(tmp, "method_scorecard.jsonl")
            method_scorecard.persist_scorecard_jsonl(card, out_jsonl)
            method_scorecard.persist_scorecard_jsonl(card, out_jsonl)
            with open(out_jsonl, "r", encoding="utf-8") as f:
                rows = [json.loads(l) for l in f if l.strip()]
            self.assertEqual(len(rows), 1)

    def test_post_scorecard_to_weekly_retro_idempotent(self):
        card = {
            "iso_week": "2026-KW48",
            "window_start": "2026-11-23",
            "window_end": "2026-11-29",
            "process_version": "aaa-v2",
            "baseline_iso_week": "2026-KW47",
            "tiers": {"tier-a": {"tickets": 1, "story_points": 5.0}},
            "comparisons": {
                k: {"baseline": 0, "current": 0, "delta": 0}
                for k in (
                    "production_code_share_percent",
                    "tests_share_percent",
                    "per_ticket_docs_share_percent",
                    "living_specs_share_percent",
                    "process_tooling_share_percent",
                    "commits_touching_prod_percent",
                    "gates_1_to_5_revision_rate_percent",
                    "stage_6_ticket_bounce_rate_percent",
                    "process_escape_bugs_count",
                    "completed_tickets",
                    "completed_story_points",
                    "mean_wall_minutes_per_ticket",
                    "po_minutes_weekly",
                )
            },
        }
        rendered_md = method_scorecard.render_scorecard_markdown(card)
        stale_md = rendered_md.replace("| Completed tickets / SP | 0 / 0 | 0 / 0 |", "| Completed tickets / SP | 0 / 0 | 99 / 99 |")
        prefix = "[Automated comment by AI Coordinator]\n\n"

        with patch("jira_util.ensure_weekly_retro_ticket", return_value="ATT-8223"), \
             patch("jira_util.get_comment_prefix", return_value=prefix), \
             patch(
                 "jira_util.find_weekly_rollup_comment",
                 side_effect=[
                     None,
                     {"id": "555", "body": prefix + rendered_md, "text": prefix + rendered_md},
                     {"id": "555", "body": prefix + stale_md, "text": prefix + stale_md},
                 ],
             ), \
             patch("jira_util.add_comment") as mock_add, \
             patch("jira_util.update_comment") as mock_update:
            # 1. Absent -> adds new comment
            key1, posted1 = method_scorecard.post_scorecard_to_weekly_retro(card)
            self.assertEqual((key1, posted1), ("ATT-8223", True))
            mock_add.assert_called_once_with("ATT-8223", rendered_md, role="coordinator")
            mock_update.assert_not_called()

            # 2. Identical -> skips without add or update
            key2, posted2 = method_scorecard.post_scorecard_to_weekly_retro(card)
            self.assertEqual((key2, posted2), ("ATT-8223", False))
            mock_add.assert_called_once()
            mock_update.assert_not_called()

            # 3. Changed -> updates existing comment in place (no duplicate add)
            key3, posted3 = method_scorecard.post_scorecard_to_weekly_retro(card)
            self.assertEqual((key3, posted3), ("ATT-8223", True))
            mock_add.assert_called_once()
            mock_update.assert_called_once_with("ATT-8223", "555", rendered_md, role="coordinator")

    def test_classify_po_acceptance_buckets_distinguishes_clean_refinement_bug_and_ignores_beifang(self):
        accepted = [
            {
                "key": "ATT-1",
                "fields": {
                    "issuelinks": [],
                    "comment": {"comments": [{"body": "[Automated comment by AI Coordinator]\n\n[PO Review Comment]: Looks great!"}]},
                },
            },
            {
                "key": "ATT-2",
                "fields": {
                    "issuelinks": [{"inwardIssue": {"key": "ATT-20", "fields": {"issuetype": {"name": "Verbesserung"}}}}],
                    "comment": {"comments": [{"body": {"type": "doc", "content": [{"type": "paragraph", "content": [{"type": "text", "text": "[PO Review Comment]: Accepted with spacing follow-up."}]}]}}]},
                },
            },
            {
                "key": "ATT-3",
                "fields": {
                    "issuelinks": [{"inwardIssue": {"key": "ATT-30", "fields": {"issuetype": {"name": "Bug"}}}}],
                    "comment": {"comments": [{"body": "Just a bot status update."}]},
                },
            },
            # ATT-4 has an unrelated non-followup link (e.g. Epic/Relates not in po-review-followup) -> still clean
            {
                "key": "ATT-4",
                "fields": {
                    "issuelinks": [{"inwardIssue": {"key": "ATT-40", "fields": {"issuetype": {"name": "Bug"}}}}],
                    "comment": {"comments": [{"body": "[PO Review Comment]: Clean acceptance."}]},
                },
            },
            # ATT-5 has an explicit Beifang (10039) link to a Bug -> MUST remain clean
            {
                "key": "ATT-5",
                "fields": {
                    "issuelinks": [
                        {
                            "type": {"name": "Beifang", "inward": "has unrelated sighting", "outward": "spotted during review of"},
                            "inwardIssue": {
                                "key": "ATT-50",
                                "fields": {"issuetype": {"name": "Bug"}, "labels": ["review-beifang"]},
                            },
                        }
                    ],
                    "comment": {"comments": [{"body": "[PO Review Comment]: Clean acceptance despite Beifang."}]},
                },
            },
            # ATT-6 has a dedicated Follow-up (10038) link to a Verbesserung -> Accepted with Refinement
            {
                "key": "ATT-6",
                "fields": {
                    "issuelinks": [
                        {
                            "type": {"name": "Follow-up", "inward": "has follow-up", "outward": "is follow-up of "},
                            "inwardIssue": {"key": "ATT-60", "fields": {"issuetype": {"name": "Verbesserung"}}},
                        }
                    ],
                    "comment": {"comments": [{"body": "[PO Review Comment]: Accepted with dedicated Follow-up."}]},
                },
            },
        ]
        followup_types = {"ATT-20": "Verbesserung", "ATT-30": "Bug"}
        split = method_scorecard.classify_po_acceptance_buckets(accepted, followup_types)
        self.assertEqual(split, {
            "total_accepted": 6,
            "clean_accepted": 3,
            "accepted_with_refinement": 2,
            "accepted_with_bug_escape": 1,
            "with_po_comment": 5,
            "po_comment_coverage_percent": 83.3,
        })

    def test_compute_independent_stage6_metrics_and_scorecard_exposure(self):
        """ATT-9902 AC-1: Compute and expose independent_stage6_rate across Tier-A provenance tags."""
        issues = [
            # Tier-A independent Claude with verified plan_model (BOUNCE then PASS)
            {
                "key": "ATT-9817",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=anthropic model=claude-sonnet-5-5-high "
                                    "author_vendor=google independent=true fallback=none "
                                    "conv_id=c1 plan_model=MODEL_PLACEHOLDER_M405]\n\n[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
                                )
                            },
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=anthropic model=claude-sonnet-5-5-high "
                                    "author_vendor=google independent=true fallback=none "
                                    "conv_id=c1 plan_model=MODEL_PLACEHOLDER_M405]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            },
                        ]
                    },
                },
            },
            # Tier-A Gemini fallback with quota_probe and plan_model
            {
                "key": "ATT-9748",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high "
                                    "author_vendor=google independent=false fallback=claude_quota_exhausted "
                                    "quota_probe=claude-sonnet-5-5-high:0% conv_id=c2 plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            # Tier-A claimed anthropic but plan_model is Google M532 -> NOT counted as independent
            {
                "key": "ATT-9991",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=anthropic model=claude-sonnet-5-5-high "
                                    "author_vendor=google independent=true fallback=none "
                                    "plan_model=MODEL_PLACEHOLDER_M532]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            # Tier-C Google Flash -> excluded from Tier-A denominator
            {
                "key": "ATT-9902",
                "fields": {
                    "labels": ["tier-c"],
                    "status": {"name": "Final Review (Human)"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-flash "
                                    "author_vendor=google independent=false fallback=none]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
        ]

        prov = method_scorecard.compute_independent_stage6_metrics(issues)
        self.assertEqual(prov["tier_a_total"], 3)
        self.assertEqual(prov["tier_a_independent"], 1)
        self.assertEqual(prov["independent_stage6_rate"], 33.3)
        self.assertEqual(prov["tier_a_fallback"], 1)
        self.assertEqual(prov["tier_a_fallback_with_quota_probe"], 1)
        self.assertEqual(prov["tier_a_verified_plan_model"], 3)
        self.assertEqual(prov["all_tagged_total"], 4)

        fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\tapp/src/main/A.kt\n")
        with patch("method_scorecard.collect_git_metrics", return_value=fake_git), \
             patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch("jira_util.paged_jql_search", side_effect=[[], [], issues, []]):
            card = method_scorecard.compute_scorecard(
                iso_week="2026-KW48",
                repo_root="/nonexistent/repo",
                query_jira=True,
                baseline_path="/nonexistent/baseline.json",
                process_metrics_path="/nonexistent/pm.jsonl",
                po_sessions_path="/nonexistent/po.jsonl",
            )
        self.assertEqual(card["independent_stage6_rate"], 33.3)
        self.assertEqual(card["stage_6_cold_review"]["independent_stage6_rate"], 33.3)
        self.assertEqual(card["comparisons"]["independent_stage6_rate"]["current"], 33.3)
        md = method_scorecard.render_scorecard_markdown(card)
        self.assertIn("Stage 6 second-vendor independence", md)
        self.assertIn("33.3%", md)
        self.assertIn("with `quota_probe`: 1", md)

    def test_collect_jira_metrics_excludes_german_subtask_epic_and_ceremony_retro(self):
        """ATT-9897 AC-1 & AC-2: Exclude German Subtask, English Sub-task, Epic, and ceremony retros; detect ADF PO Review comments."""
        import datetime as dt

        adf_po_review = {
            "type": "doc",
            "version": 1,
            "content": [
                {"type": "paragraph", "content": [{"type": "text", "text": "[Automated comment by AI Coordinator]"}]},
                {"type": "paragraph", "content": [{"type": "text", "text": "PO Review (2026-11-28, FixVersion V5.0.0): Looks great on Pixel 10."}]},
            ],
        }
        mixed_issues = [
            # Parent ticket (Tier A, accepted with ADF PO Review comment)
            {
                "key": "ATT-9788",
                "fields": {
                    "summary": "Fix clock drift",
                    "issuetype": {"name": "Bug", "subtask": False},
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 3.0,
                    "issuelinks": [],
                    "comment": {"comments": [{"body": adf_po_review}]},
                },
            },
            # Parent ticket (unclassified, Final Review Human)
            {
                "key": "ATT-8859",
                "fields": {
                    "summary": "Show only Front and Rear",
                    "issuetype": {"name": "Verbesserung", "subtask": False},
                    "labels": [],
                    "status": {"name": "Final Review (Human)"},
                    "customfield_10016": 1.0,
                    "issuelinks": [],
                    "comment": {"comments": []},
                },
            },
            # German Subtask with subtask=True -> MUST be excluded
            {
                "key": "ATT-9789",
                "fields": {
                    "summary": "[Impl-Plan] Fix clock drift",
                    "issuetype": {"name": "Subtask", "subtask": True},
                    "labels": [],
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 0.0,
                    "issuelinks": [],
                    "comment": {"comments": []},
                },
            },
            # English Sub-task even if subtask flag omitted -> MUST be excluded
            {
                "key": "ATT-9790",
                "fields": {
                    "summary": "[Analysis] Legacy subtask",
                    "issuetype": {"name": "Sub-task"},
                    "labels": [],
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 0.0,
                    "issuelinks": [],
                    "comment": {"comments": []},
                },
            },
            # Epic container -> MUST be excluded
            {
                "key": "ATT-826",
                "fields": {
                    "summary": "Laps",
                    "issuetype": {"name": "Epic", "subtask": False},
                    "labels": [],
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 0.0,
                    "issuelinks": [],
                    "comment": {"comments": []},
                },
            },
            # Ceremony Review & Retro -> MUST be excluded
            {
                "key": "ATT-9889",
                "fields": {
                    "summary": "Review & Retro - Schicht 2026-11-29_01_Früh",
                    "issuetype": {"name": "Feature", "subtask": False},
                    "labels": [],
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 0.0,
                    "issuelinks": [],
                    "comment": {"comments": []},
                },
            },
        ]

        captured_jql = []

        def fake_paged_search(jql, fields, role="coordinator", config=None, max_total=5000):
            captured_jql.append((jql, fields))
            if "status in ('Final Review (Human)', 'Erledigt')" in jql:
                return mixed_issues
            return []

        with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch("jira_util.paged_jql_search", side_effect=fake_paged_search):
            res = method_scorecard.collect_jira_metrics(dt.date(2026, 11, 23), dt.date(2026, 11, 29))

        tier_queries = [q for q, f in captured_jql if "Final Review (Human)" in q]
        self.assertEqual(len(tier_queries), 1)
        self.assertIn("subTaskIssueTypes()", tier_queries[0])
        self.assertNotIn("issuetype != Sub-task", tier_queries[0])

        self.assertEqual(res["tiers"]["tier-a"], {"tickets": 1, "story_points": 3.0})
        self.assertEqual(res["tiers"]["unclassified"], {"tickets": 1, "story_points": 1.0})
        self.assertEqual(res["po_acceptance_split"]["total_accepted"], 1)
        self.assertEqual(res["po_acceptance_split"]["clean_accepted"], 1)
        self.assertEqual(res["po_acceptance_split"]["with_po_comment"], 1)
        self.assertEqual(res["po_acceptance_split"]["po_comment_coverage_percent"], 100.0)

    def test_gate3_only_label_clarification_and_idempotent_persist_and_target_week_post(self):
        """ATT-9897 AC-3: Clarify Gate 3 vs retired Gates 1/2/4/5, skip noop JSONL rewrite, and pass target_week when posting."""
        with tempfile.TemporaryDirectory() as tmp:
            pm_path = os.path.join(tmp, "process_metrics.jsonl")
            with open(pm_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({
                    "sprint_name": "2026-11-28_01_Früh",
                    "process_version": "aaa-v2",
                    "throughput": {"completed_tickets": 10, "completed_story_points": 20.0},
                    "quality_gates": {
                        "gates": {
                            "gate_1": {"total_subtasks": 0, "revisions": 0},
                            "gate_2": {"total_subtasks": 0, "revisions": 0},
                            "gate_3": {"total_subtasks": 8, "revisions": 5},
                            "gate_4": {"total_subtasks": 0, "revisions": 0},
                            "gate_5": {"total_subtasks": 0, "revisions": 0},
                            "gate_6": {"total_tickets": 10, "revisions": 4, "bounces": 5},
                        }
                    },
                }) + "\n")

            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n50\t0\tapp/src/main/A.kt\n")
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW48",
                    repo_root=tmp,
                    process_version="aaa-v2",
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path=pm_path,
                    po_sessions_path="/nonexistent/po.jsonl",
                    query_jira=False,
                )

            self.assertTrue(card["gates_1_to_5"]["gate_3_only"])
            self.assertEqual(card["gates_1_to_5"]["active_gates"], ["gate_3"])
            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("Gate 3 (`Tier A` Impl-Plan; Gates 1/2/4/5 retired) revision rate", md)
            self.assertIn("**Gate Denominator Note**", md)
            self.assertIn("(5/8)", md)

            # Persist twice with a different recorded_at -> preserves original recorded_at when metrics match
            out_jsonl = os.path.join(tmp, "method_scorecard.jsonl")
            card["recorded_at"] = "2026-11-30T01:00:00+00:00"
            method_scorecard.persist_scorecard_jsonl(card, out_jsonl)
            card_copy = dict(card)
            card_copy["recorded_at"] = "2026-11-30T02:00:00+00:00"
            method_scorecard.persist_scorecard_jsonl(card_copy, out_jsonl)
            with open(out_jsonl, "r", encoding="utf-8") as f:
                rows = [json.loads(l) for l in f if l.strip()]
            self.assertEqual(len(rows), 1)
            self.assertEqual(rows[0]["recorded_at"], "2026-11-30T01:00:00+00:00")

            # post_scorecard_to_weekly_retro forwards target_week=card["iso_week"]
            with patch("jira_util.ensure_weekly_retro_ticket", return_value="ATT-9740") as mock_ensure, \
                 patch("jira_util.find_weekly_rollup_comment", return_value=None), \
                 patch("jira_util.add_comment"):
                method_scorecard.post_scorecard_to_weekly_retro(card, role="coordinator")
            mock_ensure.assert_called_once_with(role="coordinator", target_week="2026-KW48")

    def test_machine_evidence_bundles_separated_from_h1_authored_effort(self):
        """ATT-9896 AC 1: docs/engineering/test_evidence/tickets/** are classified separately and excluded from H1 denominator."""
        self.assertEqual(
            method_scorecard.classify_path("docs/engineering/test_evidence/tickets/ATT-9817/junit/TEST-Foo.xml"),
            "machine_evidence_bundles",
        )
        self.assertEqual(
            method_scorecard.classify_path("docs/engineering/test_evidence/tickets/ATT-9896/junit_summary.json"),
            "machine_evidence_bundles",
        )
        # Non-ticket weekly evidence remains process_tooling_and_other_docs
        self.assertEqual(
            method_scorecard.classify_path("docs/engineering/test_evidence/weekly_2026_KW48.md"),
            "process_tooling_and_other_docs",
        )

        # Even if 900 lines of machine evidence bundles are added alongside 100 lines of authored/code changes,
        # H1 shares are computed strictly over the 100 authored/code/tooling lines (60% prod, 30% tests, 10% tools).
        sample = "\n".join([
            "COMMIT:1111",
            "60\t5\tapp/src/main/java/Foo.kt",
            "30\t2\tapp/src/test/java/FooTest.kt",
            "10\t0\ttools/auto_gate.py",
            "900\t0\tdocs/engineering/test_evidence/tickets/ATT-9817/junit/TEST-Huge.xml",
            "COMMIT:2222",
            "100\t0\tdocs/engineering/test_evidence/tickets/ATT-9817/evidence_summary.json",
        ])
        parsed = method_scorecard.parse_git_numstat_output(sample)
        es = parsed["effort_split"]
        self.assertEqual(es["total_lines_added"], 100)
        self.assertEqual(es["total_lines_added_including_machine_evidence"], 1100)
        self.assertEqual(es["classes"]["production_code"]["share_percent"], 60.0)
        self.assertEqual(es["classes"]["tests"]["share_percent"], 30.0)
        self.assertEqual(es["classes"]["process_tooling_and_other_docs"]["share_percent"], 10.0)
        self.assertEqual(es["machine_evidence_bundles"]["lines_added"], 1000)
        self.assertEqual(es["machine_evidence_bundles"]["share_of_all_lines_added_percent"], 90.9)
        self.assertEqual(parsed["commits"]["commits_touching_production_code_percent"], 50.0)

        with patch("method_scorecard.collect_git_metrics", return_value=parsed):
            card = method_scorecard.compute_scorecard(
                iso_week="2026-KW49",
                repo_root="/nonexistent/repo",
                baseline_path="/nonexistent/baseline.json",
                process_metrics_path="/nonexistent/pm.jsonl",
                po_sessions_path="/nonexistent/po.jsonl",
                query_jira=False,
            )
        md = method_scorecard.render_scorecard_markdown(card)
        self.assertIn("Machine Evidence Bundles (excluded from H1 denominator)", md)
        self.assertIn("1000 lines added (90.9% of raw repo lines)", md)

    def test_v5_release_scope_cutline_burnup_and_png_rendering(self):
        """ATT-9524 (C-10 / REQ-PRO-097.6): '-- Release VX.Y --' cut-line partitioning, burn-up metrics, PNG & weekly sync."""
        open_issues = [
            {"key": "ATT-1", "fields": {"summary": "Active WIP", "issuetype": {"name": "Bug"}, "customfield_10016": 3.0, "customfield_10020": [{"id": 495, "name": "2026-11-30_01_Früh", "state": "active"}]}},
            {"key": "ATT-2", "fields": {"summary": "Approved item", "issuetype": {"name": "Feature"}, "customfield_10016": 5.0, "customfield_10020": [{"id": 447, "name": "Vom PO Freigegeben", "state": "future"}]}},
            {"key": "ATT-3", "fields": {"summary": "Backlog above V5.0", "issuetype": {"name": "Verbesserung"}, "customfield_10016": 2.0, "customfield_10020": []}},
            {"key": "ATT-4", "fields": {"summary": "Wochen Review & Retro - 2026-KW49", "issuetype": {"name": "Verbesserung"}, "customfield_10016": 1.0, "customfield_10020": []}},
            {"key": "ATT-169", "fields": {"summary": "-- Version 5 --", "issuetype": {"name": "Feature"}, "customfield_10016": None, "customfield_10020": []}},
            {"key": "ATT-5314", "fields": {"summary": "-- Release V5.0.0 --", "issuetype": {"name": "Feature"}, "customfield_10016": None, "customfield_10020": []}},
            {"key": "ATT-5", "fields": {"summary": "Deferred V5.1 Swim IMU", "issuetype": {"name": "Feature"}, "customfield_10016": 5.0, "customfield_10020": []}},
            {"key": "ATT-3932", "fields": {"summary": "-- Release V5.1 --", "issuetype": {"name": "Feature"}, "customfield_10016": None, "customfield_10020": []}},
            {"key": "ATT-6", "fields": {"summary": "Deferred V5.2 BRouter", "issuetype": {"name": "Feature"}, "customfield_10016": 8.0, "customfield_10020": []}},
            {"key": "ATT-7", "fields": {"summary": "PO Abnahme item", "issuetype": {"name": "Verbesserung"}, "customfield_10016": 1.0, "customfield_10020": [{"id": 453, "name": "Bereit für PO Abnahme", "state": "future"}]}},
            {"key": "ATT-8", "fields": {"summary": "SYS-VRF-001 Pixel 10", "issuetype": {"name": "Feature"}, "customfield_10016": None, "customfield_10020": [{"id": 454, "name": "Bereit für PO Systemtest", "state": "future"}]}},
        ]
        accepted_v5 = [
            {"key": "ATT-100", "fields": {"summary": "Done KW47", "issuetype": {"name": "Feature"}, "customfield_10016": 5.0, "resolutiondate": "2026-11-18T12:00:00.000+0100"}},
            {"key": "ATT-101", "fields": {"summary": "Done KW48", "issuetype": {"name": "Bug"}, "customfield_10016": 3.0, "resolutiondate": "2026-11-25T12:00:00.000+0100"}},
            {"key": "ATT-102", "fields": {"summary": "Review & Retro - Schicht 2026-11-28_01_Früh", "issuetype": {"name": "Verbesserung"}, "customfield_10016": 1.0, "resolutiondate": "2026-11-28T15:00:00.000+0100"}},
            {"key": "ATT-103", "fields": {"summary": "Done KW49", "issuetype": {"name": "Verbesserung"}, "customfield_10016": 2.0, "resolutiondate": "2026-11-30T08:00:00.000+0100"}},
        ]
        velocity = {
            "aaa_v2_schichten": 10,
            "mean_tickets_per_schicht": 9.0,
            "mean_sp_per_schicht": 21.0,
            "last_21_schichten_count": 10,
            "last_21_tickets": 90,
            "last_21_sp": 210.0,
            "weekly_tickets_rate": 189.0,
            "weekly_sp_rate": 441.0,
        }

        markers = method_scorecard.parse_release_markers(open_issues)
        self.assertEqual([m["key"] for m in markers], ["ATT-5314", "ATT-3932"])

        burnup = method_scorecard.parse_release_scope_from_issues(
            open_issues=open_issues,
            accepted_v5_issues=accepted_v5,
            target_release_date="2026-12-28",
            target_date_source="jira",
            as_of_date="2026-11-30",
            velocity=velocity,
        )
        # Ceremony retro tickets & '-- ... --' separators excluded
        self.assertEqual(burnup["completed"], {"tickets": 3, "sp": 10.0})
        self.assertEqual(burnup["remaining"]["tickets"], 5)
        self.assertEqual(burnup["remaining"]["sp"], 11.0)
        self.assertEqual(burnup["remaining"]["engineering_tickets"], 3)
        self.assertEqual(burnup["remaining"]["po_and_systemtest_tickets"], 2)
        self.assertEqual(burnup["total_scope"], {"tickets": 8, "sp": 21.0})
        self.assertEqual(burnup["deferred"]["total_tickets"], 2)
        self.assertEqual(burnup["deferred"]["buckets"]["v5_1"]["tickets"], 1)
        self.assertEqual(burnup["deferred"]["buckets"]["v5_2_plus"]["tickets"], 1)
        self.assertEqual([h["iso_week"] for h in burnup["weekly_history"]], ["2026-KW47", "2026-KW48", "2026-KW49"])
        self.assertEqual(burnup["weekly_history"][-1]["cumulative_tickets"], 3)

        md = method_scorecard.render_v5_burnup_markdown(burnup, iso_week="2026-KW49")
        self.assertIn("[v5-release-burnup:2026-KW49]", md)
        self.assertIn("2026-12-28", md)
        self.assertIn("5.0.0-beta.2026-12-13", md)
        self.assertNotIn("V5.0.0-rc1", md)
        m3 = next(m for m in method_scorecard.V5_MILESTONES if m["id"] == "M3")
        self.assertEqual(m3["label"], "M3: Beta Cut (5.0.0-beta.2026-12-13)")
        self.assertEqual(m3["note"], "Dec 13 · Beta Cut")
        self.assertIn("ATT-5314 (-- Release V5.0.0 --)", md)
        self.assertIn("v5_0_0_roadmap_burnup.png", md)

        with tempfile.TemporaryDirectory() as tmp:
            png_path = os.path.join(tmp, "v5_0_0_roadmap_burnup.png")
            out = method_scorecard.render_v5_roadmap_burnup_png(burnup, output_path=png_path, as_of_date="2026-11-30")
            self.assertTrue(os.path.isfile(out))
            with open(out, "rb") as f:
                header = f.read(8)
            self.assertEqual(header, b"\x89PNG\r\n\x1a\n")
            from PIL import Image
            with Image.open(out) as im:
                self.assertEqual(im.size, (1600, 980))

            # Verify sync_v5_release_burnup_to_weekly_retro posts comment & uploads PNG
            with patch("method_scorecard.collect_v5_release_burnup", return_value=burnup), \
                 patch("jira_util.ensure_weekly_retro_ticket", return_value="ATT-9947") as mock_ensure, \
                 patch("jira_util.find_weekly_rollup_comment", return_value=None), \
                 patch("jira_util.add_comment") as mock_comment, \
                 patch("jira_util.replace_attachment") as mock_replace:
                wk_key, out_png, _ = method_scorecard.sync_v5_release_burnup_to_weekly_retro(
                    iso_week="2026-KW49",
                    repo_root=tmp,
                    role="coordinator",
                    output_path=png_path,
                    upload_png=True,
                )
            self.assertEqual(wk_key, "ATT-9947")
            self.assertEqual(out_png, png_path)
            mock_ensure.assert_called_once_with(role="coordinator", target_week="2026-KW49")
            mock_comment.assert_called_once()
            mock_replace.assert_called_once_with("ATT-9947", png_path, role="coordinator")

    def test_bounce1_cross_actor_403_fallback_and_year_boundary_slots(self):
        """ATT-9524 Stage 6 Bounce 1: HTTP 403 update_comment falls back to add_comment + still uploads PNG; year-boundary slots preserved."""
        import datetime as dt

        # 1. Year-boundary X-axis slot deduplication (2026-KW01 .. 2026-KW52 -> target 2027-01-18 = 2027-KW03)
        hist = [
            {"iso_week": "2026-KW01", "cumulative_tickets": 10, "cumulative_sp": 20.0},
            {"iso_week": "2026-KW52", "cumulative_tickets": 900, "cumulative_sp": 1800.0},
        ]
        slots = method_scorecard._build_burnup_x_axis_slots(
            hist,
            target_dt=dt.date(2027, 1, 18),
            as_of_dt=dt.date(2026, 12, 24),
        )
        # 2026-KW53 (Dec 28), 2027-KW01 (Jan 4), 2027-KW02 (Jan 11) must all appear even though 2026-KW01 also had short label 'KW01'
        self.assertEqual(slots, ["KW01", "KW52", "KW53", "KW01", "KW02", "M5 (Jan 18)"])

        # 2. Cross-actor HTTP 403 on update_comment falls back to add_comment AND still calls replace_attachment
        burnup = method_scorecard.parse_release_scope_from_issues(
            open_issues=[],
            accepted_v5_issues=[],
            target_release_date="2026-12-28",
            as_of_date="2026-11-30",
        )
        with tempfile.TemporaryDirectory() as tmp:
            png_path = os.path.join(tmp, "v5_0_0_roadmap_burnup.png")
            with patch("method_scorecard.collect_v5_release_burnup", return_value=burnup), \
                 patch("jira_util.ensure_weekly_retro_ticket", return_value="ATT-9947"), \
                 patch("jira_util.find_weekly_rollup_comment", return_value={"id": "23240", "text": "[v5-release-burnup:2026-KW49] stale"}), \
                 patch("jira_util.update_comment", side_effect=RuntimeError("HTTP Error 403: Forbidden")) as mock_upd, \
                 patch("jira_util.add_comment") as mock_add, \
                 patch("jira_util.replace_attachment") as mock_rep:
                wk_key, out_png, _ = method_scorecard.sync_v5_release_burnup_to_weekly_retro(
                    iso_week="2026-KW49",
                    repo_root=tmp,
                    role="coordinator",
                    output_path=png_path,
                    upload_png=True,
                )
            self.assertEqual(wk_key, "ATT-9947")
            self.assertTrue(os.path.isfile(out_png))
            mock_upd.assert_called_once()
            mock_add.assert_called_once()
            mock_rep.assert_called_once_with("ATT-9947", png_path, role="coordinator")

        # 3. post_scorecard_to_weekly_retro also falls back gracefully on 403 update_comment
        fake_git = method_scorecard.parse_git_numstat_output("")
        with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
            card = method_scorecard.compute_scorecard(
                iso_week="2026-KW49",
                repo_root="/nonexistent/repo",
                baseline_path="/nonexistent/b.json",
                process_metrics_path="/nonexistent/p.jsonl",
                po_sessions_path="/nonexistent/po.jsonl",
                query_jira=False,
            )
        with patch("jira_util.ensure_weekly_retro_ticket", return_value="ATT-9947"), \
             patch("jira_util.find_weekly_rollup_comment", return_value={"id": "999", "text": "stale"}), \
             patch("jira_util.update_comment", side_effect=RuntimeError("HTTP Error 403: Forbidden")), \
             patch("jira_util.add_comment") as mock_sc_add:
            wk_k, changed = method_scorecard.post_scorecard_to_weekly_retro(card, role="coordinator")
        self.assertEqual(wk_k, "ATT-9947")
        self.assertTrue(changed)
        mock_sc_add.assert_called_once()

    @tst("TST-PRO-141.3")
    def test_tst_pro_141_3_scorecard_surfaces_not_performed_po_session_deviation(self):
        """TST-PRO-141.3 / ATT-9516: Method scorecard renders OPEN DEVIATION when po_sessions.jsonl records NOT_PERFORMED."""
        import datetime as dt

        with tempfile.TemporaryDirectory() as tmp:
            jsonl = os.path.join(tmp, "po_sessions.jsonl")
            with open(jsonl, "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW48", "status": "NOT_PERFORMED", "deviation": "PO session not performed"}) + "\n")
            fake_git = method_scorecard.parse_git_numstat_output("")
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW48",
                    repo_root=tmp,
                    baseline_path="/nonexistent/b.json",
                    process_metrics_path="/nonexistent/p.jsonl",
                    po_sessions_path=jsonl,
                    query_jira=False,
                    today=dt.date(2026, 11, 30),
                )
            self.assertEqual(card["po_session_status"], "NOT_PERFORMED")
            self.assertEqual(len(card["open_po_deviations"]), 1)
            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("OPEN DEVIATION — Weekly PO Session (2026-KW48)", md)
            self.assertIn("2026-KW48 (NOT_PERFORMED)", md)

    @tst("TST-PRO-141.3")
    def test_tst_pro_141_3_scorecard_handles_missing_week_deviation_md_and_dedup(self):
        """TST-PRO-141.3 / ATT-9516: read_po_session_status_and_deviations shares po_weekly_session logic for missing weeks, po_deviation_*.md, and supersession."""
        import datetime as dt

        with tempfile.TemporaryDirectory() as tmp:
            jsonl = os.path.join(tmp, "po_sessions.jsonl")
            with open(jsonl, "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW46", "status": "NOT_PERFORMED", "deviation": "Deferred"}) + "\n")
                f.write(json.dumps({"iso_week": "2026-KW46", "status": "APPROVED", "minutes": 30}) + "\n")
                f.write(json.dumps({"iso_week": "2026-KW47", "status": "APPROVED", "minutes": 25}) + "\n")
            with open(os.path.join(tmp, "po_deviation_2026-KW45.md"), "w", encoding="utf-8") as f:
                f.write("# PO Deviation 2026-KW45\n")

            st46, devs = method_scorecard.read_po_session_status_and_deviations(
                jsonl, "2026-KW46", today=dt.date(2026, 11, 30)
            )
            self.assertEqual(st46, "APPROVED")
            by_w = {d["iso_week"]: d for d in devs}
            self.assertNotIn("2026-KW46", by_w)
            self.assertIn("2026-KW45", by_w)
            self.assertIn("2026-KW48", by_w)
            self.assertEqual(by_w["2026-KW48"]["source"], "missing_prior_week")

    def test_risk_tier_customfield_10206_precedence_and_label_fallback(self):
        """ATT-9963: collect_jira_metrics and compute_independent_stage6_metrics read customfield_10206 with label fallback."""
        import datetime as dt

        tier_issues = [
            # 1. Tier A via customfield_10206 ONLY (labels empty) + independent Stage 6 provenance
            {
                "key": "ATT-9970",
                "fields": {
                    "summary": "Tier A via customfield",
                    "issuetype": {"name": "Bug", "subtask": False},
                    "labels": [],
                    "customfield_10206": {"value": "Tier A (High Risk)", "id": "10020"},
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 5.0,
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=anthropic model=claude-sonnet-5-5-high "
                                    "author_vendor=google independent=true fallback=none]"
                                )
                            }
                        ]
                    },
                },
            },
            # 2. Tier B via customfield_10206 overriding legacy tier-c label
            {
                "key": "ATT-9971",
                "fields": {
                    "summary": "Tier B overrides label",
                    "issuetype": {"name": "Verbesserung", "subtask": False},
                    "labels": ["tier-c"],
                    "customfield_10206": {"value": "Tier B (Standard)", "id": "10021"},
                    "status": {"name": "Final Review (Human)"},
                    "customfield_10016": 3.0,
                    "issuelinks": [],
                    "comment": {"comments": []},
                },
            },
            # 3. Legacy Tier C via labels only (customfield_10206=None)
            {
                "key": "ATT-9972",
                "fields": {
                    "summary": "Legacy tier-c label",
                    "issuetype": {"name": "Verbesserung", "subtask": False},
                    "labels": ["tier-c"],
                    "customfield_10206": None,
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 2.0,
                    "issuelinks": [],
                    "comment": {"comments": []},
                },
            },
        ]

        captured_fields = []

        def fake_paged_search(jql, fields, role="coordinator", config=None, max_total=5000):
            if "Final Review (Human)" in jql:
                captured_fields.append(fields)
                return tier_issues
            return []

        with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch("jira_util.paged_jql_search", side_effect=fake_paged_search):
            res = method_scorecard.collect_jira_metrics(dt.date(2026, 11, 30), dt.date(2026, 12, 6))

        self.assertEqual(len(captured_fields), 1)
        self.assertIn("customfield_10206", captured_fields[0])
        self.assertEqual(res["tiers"]["tier-a"], {"tickets": 1, "story_points": 5.0})
        self.assertEqual(res["tiers"]["tier-b"], {"tickets": 1, "story_points": 3.0})
        self.assertEqual(res["tiers"]["tier-c"], {"tickets": 1, "story_points": 2.0})
        self.assertEqual(res["tiers"]["unclassified"], {"tickets": 0, "story_points": 0.0})
        self.assertEqual(res["stage_6_provenance"]["tier_a_total"], 1)
        self.assertEqual(res["stage_6_provenance"]["tier_a_independent"], 1)
        self.assertEqual(res["independent_stage6_rate"], 100.0)

    @tst("TST-PRO-147.2")
    def test_summarize_flake_register_and_render_repeat_offenders(self):
        """ATT-10107 / Q49-06: method_scorecard aggregates flake_register.jsonl and surfaces repeat offenders."""
        with tempfile.TemporaryDirectory() as tmp:
            reg = os.path.join(tmp, "flake_register.jsonl")
            entries = [
                {
                    "ticket_key": "ATT-9939", "commit_sha": "9ecd2f68", "domain": "android",
                    "test_id": "com.example.CropTest.tailTrim", "iso_week": "2026-KW49",
                    "root_cause_status": "fixed", "failed_at_utc": "2026-12-01T02:19:00+00:00",
                    "passed_at_utc": "2026-12-01T03:27:00+00:00",
                },
                {
                    "ticket_key": "ATT-9939", "commit_sha": "ce02ec97", "domain": "android",
                    "test_id": "com.example.CropTest.tailTrim", "iso_week": "2026-KW49",
                    "root_cause_status": "fixed", "failed_at_utc": "2026-12-01T08:24:00+00:00",
                    "passed_at_utc": "2026-12-01T08:43:00+00:00",
                },
                {
                    "ticket_key": "ATT-9515", "commit_sha": "d4ee8436", "domain": "python",
                    "test_id": "tools/test_jira_accounts.py::test_x", "iso_week": "2026-KW49",
                    "root_cause_status": "open", "failed_at_utc": "2026-11-30T16:21:00+00:00",
                    "passed_at_utc": "2026-11-30T16:33:00+00:00",
                },
            ]
            with open(reg, "w", encoding="utf-8") as f:
                for e in entries:
                    f.write(json.dumps(e) + "\n")

            summary = method_scorecard.summarize_flake_register(reg, iso_week="2026-KW49")
            self.assertEqual(summary["total_events"], 3)
            self.assertEqual(summary["weekly_events"], 3)
            self.assertEqual(summary["open_events"], 1)
            self.assertEqual(summary["repeat_offenders_count"], 1)
            self.assertEqual(summary["repeat_offenders"][0]["test_id"], "com.example.CropTest.tailTrim")
            self.assertEqual(summary["repeat_offenders"][0]["occurrences"], 2)

            # Empty/missing file returns zero counts cleanly
            missing_summary = method_scorecard.summarize_flake_register(os.path.join(tmp, "missing.jsonl"), iso_week="2026-KW49")
            self.assertEqual(missing_summary["total_events"], 0)
            self.assertEqual(missing_summary["repeat_offenders"], [])

            # End-to-end compute_scorecard + render_scorecard_markdown surfaces repeat offenders
            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\tapp/src/main/A.kt\n")
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW49",
                    repo_root=tmp,
                    flake_register_path=reg,
                    query_jira=False,
                )
            self.assertEqual(card["flakes"]["repeat_offenders_count"], 1)
            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("Flake Register (`flake_register.jsonl`)", md)
            self.assertIn("com.example.CropTest.tailTrim", md)
            self.assertIn("2x", md)

    @tst("TST-PRO-147.2")
    def test_live_repo_flake_register_parses_q49_06_and_s02_entries(self):
        """ATT-10107: Verify live docs/engineering/metrics/flake_register.jsonl seed covers Q49-06 and S-02."""
        summary = method_scorecard.summarize_flake_register(
            method_scorecard.DEFAULT_FLAKE_REGISTER_JSONL,
            iso_week="2026-KW49",
        )
        self.assertGreaterEqual(summary["total_events"], 7)
        self.assertGreaterEqual(summary["repeat_offenders_count"], 1)
        repeat_ids = {r["test_id"] for r in summary["repeat_offenders"]}
        self.assertIn(
            "com.atrainingtracker.trainingtracker.repositories.WorkoutCropExtremaRecomputerTest."
            "testCropWorkoutTailTrim_recomputesAllExtremaCaloriesLapsRrAndSkipsExport_tstWko041_3",
            repeat_ids,
        )
        # ATT-10561: Non-test wrapper / missing-class diagnostics are reclassified as not_a_flake and never repeat-offenders
        self.assertFalse(any("exited non-zero" in tid or "Missing diff-added" in tid for tid in repeat_ids))
        self.assertGreaterEqual(summary.get("not_a_flake_events", 0), 28)

    @tst("TST-PRO-147.2")
    def test_summarize_flake_register_excludes_not_a_flake_and_closed_from_open_and_repeat_offenders(self):
        """ATT-10561: not_a_flake and closed entries are excluded from open_events and repeat_offenders; not_a_flake excluded from total/weekly."""
        with tempfile.TemporaryDirectory() as tmp:
            reg = os.path.join(tmp, "flake_register.jsonl")
            entries = [
                # 3x not_a_flake wrapper lines -> must be excluded completely
                {
                    "ticket_key": "ATT-10167", "commit_sha": "c1", "domain": "android",
                    "test_id": "Gradle :app:testDebugUnitTest batch 1/1 exited non-zero (rc=1)",
                    "iso_week": "2026-KW50", "root_cause_status": "not_a_flake",
                    "failed_at_utc": "2026-12-08T01:00:00+00:00", "passed_at_utc": "2026-12-08T01:05:00+00:00",
                },
                {
                    "ticket_key": "ATT-10169", "commit_sha": "c2", "domain": "android",
                    "test_id": "Gradle :app:testDebugUnitTest batch 1/1 exited non-zero (rc=1)",
                    "iso_week": "2026-KW50", "root_cause_status": "not_a_flake",
                    "failed_at_utc": "2026-12-08T02:00:00+00:00", "passed_at_utc": "2026-12-08T02:05:00+00:00",
                },
                {
                    "ticket_key": "ATT-10490", "commit_sha": "c3", "domain": "android",
                    "test_id": "Missing diff-added/modified runnable test class(es) in junit_summary.json: FooTest",
                    "iso_week": "2026-KW50", "root_cause_status": "not_a_flake",
                    "failed_at_utc": "2026-12-08T03:00:00+00:00", "passed_at_utc": "2026-12-08T03:05:00+00:00",
                },
                # 2x closed rows -> excluded from open_events and repeat_offenders
                {
                    "ticket_key": "ATT-10200", "commit_sha": "c4", "domain": "android",
                    "test_id": "com.example.ClosedFlakeTest.caseA",
                    "iso_week": "2026-KW50", "root_cause_status": "closed",
                    "failed_at_utc": "2026-12-08T04:00:00+00:00", "passed_at_utc": "2026-12-08T04:05:00+00:00",
                },
                {
                    "ticket_key": "ATT-10201", "commit_sha": "c5", "domain": "android",
                    "test_id": "com.example.ClosedFlakeTest.caseA",
                    "iso_week": "2026-KW50", "root_cause_status": "closed",
                    "failed_at_utc": "2026-12-08T05:00:00+00:00", "passed_at_utc": "2026-12-08T05:05:00+00:00",
                },
                # 2x open real flake -> included in open_events and repeat_offenders
                {
                    "ticket_key": "ATT-10300", "commit_sha": "c6", "domain": "android",
                    "test_id": "com.example.RealFlakeTest.caseB",
                    "iso_week": "2026-KW50", "root_cause_status": "open",
                    "failed_at_utc": "2026-12-08T06:00:00+00:00", "passed_at_utc": "2026-12-08T06:05:00+00:00",
                },
                {
                    "ticket_key": "ATT-10301", "commit_sha": "c7", "domain": "android",
                    "test_id": "com.example.RealFlakeTest.caseB",
                    "iso_week": "2026-KW50", "root_cause_status": "open",
                    "failed_at_utc": "2026-12-08T07:00:00+00:00", "passed_at_utc": "2026-12-08T07:05:00+00:00",
                },
            ]
            with open(reg, "w", encoding="utf-8") as f:
                for e in entries:
                    f.write(json.dumps(e) + "\n")

            summary = method_scorecard.summarize_flake_register(reg, iso_week="2026-KW50")
            self.assertEqual(summary["not_a_flake_events"], 3)
            self.assertEqual(summary["closed_events"], 2)
            self.assertEqual(summary["total_events"], 4)
            self.assertEqual(summary["weekly_events"], 4)
            self.assertEqual(summary["open_events"], 2)
            self.assertEqual(summary["repeat_offenders_count"], 1)
            self.assertEqual([r["test_id"] for r in summary["repeat_offenders"]], ["com.example.RealFlakeTest.caseB"])

    @tst("TST-PRO-148.3")
    def test_scorecard_surfaces_verified_tst_ratchet_burndown_and_handles_absent_file(self):
        """ATT-10106 / Q49-05: summarize_verified_tst_ratchet and render_scorecard_markdown surface burn-down progress cleanly."""
        with tempfile.TemporaryDirectory() as tmp:
            self.assertIsNone(method_scorecard.summarize_verified_tst_ratchet(repo_root=tmp))

            ratchet_file = os.path.join(tmp, "verified_tst_ratchet_baseline.json")
            with open(ratchet_file, "w", encoding="utf-8") as f:
                json.dump({
                    "metadata": {
                        "initial_legacy_comment_only_count": 100,
                        "burn_down_milestones": [{"id": "B1", "target_remaining_max": 80}],
                    },
                    "legacy_comment_only": ["TST-UI-001", "TST-UI-002", "TST-PRO-001"],
                    "doc_lint_only_excluded": ["TST-STP-001"],
                }, f)

            summary = method_scorecard.summarize_verified_tst_ratchet(repo_root=tmp, ratchet_path=ratchet_file)
            self.assertIsNotNone(summary)
            self.assertEqual(summary["initial_legacy_count"], 100)
            self.assertEqual(summary["live_legacy_count"], 3)
            self.assertEqual(summary["burned_down_since_initial"], 97)
            self.assertEqual(summary["doc_lint_only_count"], 1)
            self.assertEqual(summary["top_domains"][0]["domain"], "UI")
            self.assertEqual(summary["top_domains"][0]["remaining"], 2)

            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\tapp/src/main/A.kt\n")
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW49",
                    repo_root=tmp,
                    ratchet_path=ratchet_file,
                    query_jira=False,
                )
            self.assertEqual(card["verified_tst_ratchet"]["live_legacy_count"], 3)
            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("Legacy `[Verified]` TST Ratchet", md)
            self.assertIn("3/100 remaining", md)
            self.assertIn("`UI`: 2", md)

    @tst("TST-PRO-060.1")
    def test_c49_08_git_ref_sha_resolution_and_escape_and_population_reconciliations(self):
        """ATT-10128 / C49-08: Resolve git_ref to exact commit SHA, reconcile field_escape vs accepted_with_bug_escape, and reconcile tier-sum vs completed_tickets."""
        import subprocess

        expected_head_sha = subprocess.check_output(
            ["git", "-C", REPO_ROOT, "rev-parse", "HEAD"],
            text=True,
        ).strip()
        self.assertRegex(expected_head_sha, r"^[0-9a-f]{40}$")
        self.assertEqual(method_scorecard.resolve_git_commit_sha(REPO_ROOT, "HEAD"), expected_head_sha)

        with tempfile.TemporaryDirectory() as tmp:
            # Non-git temp dir falls back gracefully
            self.assertEqual(method_scorecard.resolve_git_commit_sha(tmp, "HEAD"), "HEAD")

            pm_path = os.path.join(tmp, "process_metrics.jsonl")
            with open(pm_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({
                    "sprint_name": "2026-12-01_01_Früh",
                    "process_version": "aaa-v2",
                    "throughput": {"completed_tickets": 2, "completed_story_points": 5.0},
                    "quality_gates": {
                        "gates": {
                            "gate_3": {"total_subtasks": 1, "revisions": 0},
                            "gate_6": {"total_tickets": 2, "revisions": 0, "bounces": 0},
                        }
                    },
                }) + "\n")

            tier_issues = [
                # 1. In-window Schicht, Erledigt with linked PO-review Bug follow-up ATT-9010
                {
                    "key": "ATT-9001",
                    "fields": {
                        "summary": "In-window accepted with PO bug followup",
                        "issuetype": {"name": "Feature", "subtask": False},
                        "customfield_10206": {"value": "Tier A (High Risk)", "id": "10020"},
                        "customfield_10020": [{"id": 500, "name": "2026-12-01_01_Früh", "state": "closed"}],
                        "status": {"name": "Erledigt"},
                        "customfield_10016": 3.0,
                        "issuelinks": [
                            {
                                "type": {"name": "Follow-up"},
                                "inwardIssue": {"key": "ATT-9010", "fields": {"issuetype": {"name": "Bug"}}},
                            }
                        ],
                        "comment": {"comments": [{"body": "PO Review (2026-12-02, FixVersion V5.0.0): Filed ATT-9010."}]},
                    },
                },
                # 2. In-window Schicht, Final Review (Human)
                {
                    "key": "ATT-9002",
                    "fields": {
                        "summary": "In-window awaiting human",
                        "issuetype": {"name": "Verbesserung", "subtask": False},
                        "customfield_10206": {"value": "Tier B (Standard)", "id": "10021"},
                        "customfield_10020": [{"id": 500, "name": "2026-12-01_01_Früh", "state": "closed"}],
                        "status": {"name": "Final Review (Human)"},
                        "customfield_10016": 2.0,
                        "issuelinks": [],
                        "comment": {"comments": []},
                    },
                },
                # 3. Prior-week Schicht (KW48) updated/accepted by PO during KW49
                {
                    "key": "ATT-8900",
                    "fields": {
                        "summary": "KW48 ticket accepted in KW49",
                        "issuetype": {"name": "Bug", "subtask": False},
                        "customfield_10206": {"value": "Tier B (Standard)", "id": "10021"},
                        "customfield_10020": [
                            {"id": 490, "name": "2026-11-28_02_Spät", "state": "closed"},
                            {"id": 453, "name": "Bereit für PO Abnahme", "state": "future"},
                        ],
                        "status": {"name": "Erledigt"},
                        "customfield_10016": 2.0,
                        "issuelinks": [],
                        "comment": {"comments": [{"body": "PO Review (2026-12-01, FixVersion V5.0.0): i.O."}]},
                    },
                },
                # 4. Non-Schicht / direct PO-action item
                {
                    "key": "ATT-9050",
                    "fields": {
                        "summary": "Direct PO action",
                        "issuetype": {"name": "Verbesserung", "subtask": False},
                        "customfield_10206": {"value": "Tier C (Low Risk)", "id": "10022"},
                        "customfield_10020": [],
                        "status": {"name": "Erledigt"},
                        "customfield_10016": 1.0,
                        "issuelinks": [],
                        "comment": {"comments": []},
                    },
                },
            ]

            def fake_paged_search(jql, fields, role="coordinator", config=None, max_total=5000):
                if "process-escape" in jql:
                    return [{"key": "ATT-9958"}]
                if "field-escape" in jql:
                    return []
                if "Final Review (Human)" in jql:
                    return tier_issues
                if "po-review-followup" in jql:
                    return [{"key": "ATT-9010", "fields": {"issuetype": {"name": "Bug"}}}]
                return []

            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n20\t0\tapp/src/main/A.kt\n")
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", side_effect=fake_paged_search):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW49",
                    repo_root=REPO_ROOT,
                    ref="HEAD",
                    baseline_path="/nonexistent/b.json",
                    process_metrics_path=pm_path,
                    po_sessions_path=os.path.join(tmp, "po.jsonl"),
                    query_jira=True,
                )

            # 1. Exact SHA resolution instead of literal "HEAD"
            self.assertEqual(card["git_ref"], expected_head_sha)
            self.assertEqual(card["git_ref_requested"], "HEAD")

            # 2. Escapes reconciliation: 0 post-release field escapes vs 1 pre-release PO-review bug follow-up
            esc = card["escapes"]
            self.assertEqual(esc["field_escape_bugs_count"], 0)
            self.assertEqual(esc["po_review_bug_followups_count"], 1)
            self.assertEqual(esc["po_review_bug_followup_parent_keys"], ["ATT-9001"])
            self.assertEqual(esc["po_review_bug_followup_bug_keys"], ["ATT-9010"])
            self.assertEqual(card["po_acceptance_split"]["accepted_with_bug_escape"], 1)

            # 3. Tier-sum (4 tickets / 8.0 SP) vs Schicht throughput (2 tickets / 5.0 SP) reconciliation
            rec = card["tier_population_reconciliation"]
            self.assertEqual(rec["jira_tier_updated_tickets"], 4)
            self.assertEqual(rec["jira_tier_updated_sp"], 8.0)
            self.assertEqual(rec["throughput_completed_tickets"], 2)
            self.assertEqual(rec["throughput_completed_sp"], 5.0)
            self.assertEqual(rec["delta_tickets"], 2)
            self.assertEqual(rec["delta_sp"], 3.0)
            self.assertEqual(rec["cohort_breakdown"], {
                "in_window_schicht": 2,
                "prior_week_schicht_updated_in_window": 1,
                "later_schicht_updated_in_window": 0,
                "non_schicht_or_undated": 1,
            })

            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn(expected_head_sha, md)
            self.assertIn("**Population Reconciliation (Tiers vs. Throughput)**", md)
            self.assertNotIn("later-week updated=", md)
            self.assertIn("**Escape Reconciliation**", md)
            self.assertIn("with_po_bug_followup", md)

            # 4. Non-zero later_schicht_updated_in_window renders cleanly in cohort_note
            card_with_later = json.loads(json.dumps(card))
            card_with_later["tier_population_reconciliation"]["cohort_breakdown"]["later_schicht_updated_in_window"] = 3
            md_later = method_scorecard.render_scorecard_markdown(card_with_later)
            self.assertIn("later-week updated=3", md_later)

    @tst("TST-PRO-160.1")
    def test_m402_anthropic_opus_counted_as_independent_and_google_mismatch_rejected(self):
        """ATT-10105 AC1: MODEL_PLACEHOLDER_M402 counts as verified Anthropic independent Stage 6 review."""
        self.assertEqual(method_scorecard.KNOWN_STAGE6_PLAN_MODEL_VENDORS.get("MODEL_PLACEHOLDER_M402"), "anthropic")
        issues = [
            {
                "key": "ATT-10150",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=anthropic model=claude-opus-5-5-high "
                                    "author_vendor=google independent=true fallback=none "
                                    "conv_id=71cd45cc plan_model=MODEL_PLACEHOLDER_M402]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            {
                "key": "ATT-10151",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high "
                                    "author_vendor=google independent=true fallback=none "
                                    "conv_id=bad-m402 plan_model=MODEL_PLACEHOLDER_M402]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
        ]
        prov = method_scorecard.compute_independent_stage6_metrics(issues)
        self.assertEqual(prov["tier_a_total"], 2)
        self.assertEqual(prov["tier_a_independent"], 1)
        self.assertEqual(prov["independent_stage6_rate"], 50.0)

    @tst("TST-PRO-160.4")
    def test_fallback_reason_breakdown_stale_probe_reuse_and_kw49_rereview_queue_visibility(self):
        """ATT-10105 AC4 & S-01 / ATT-10458: Scorecard surfaces fallback reasons, stale probe reuse, and post-hoc retro-review queue."""
        q = method_scorecard.read_post_hoc_rereview_queue()
        self.assertIsNotNone(q)
        self.assertGreaterEqual(q["total"], 36)
        self.assertEqual(q["pending"] + q["completed"], q["total"])
        self.assertEqual(len(set(q["ticket_keys"])), q["total"])
        for kw49_p0 in ("ATT-9939", "ATT-9943", "ATT-9940", "ATT-9949", "ATT-10052"):
            self.assertIn(kw49_p0, q["ticket_keys"])

        with tempfile.TemporaryDirectory() as tmpdir:
            synth_queue = os.path.join(tmpdir, "post_hoc_claude_rereview_queue.md")
            with open(synth_queue, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Priority | Ticket | Squash SHA | Resolved | Summary | Reason | Probe | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| P0 | `ATT-9939` | `bd4706c0` | 2026-12-01 | TrackerService | `anthropic_upstream_outage` | - | `PENDING` |\n"
                    "| P0 | `ATT-9943` | `a3c5af14` | 2026-12-01 | Main-Thread SQLite | `anthropic_upstream_outage` | - | `COMPLETED` |\n"
                    "| P1 | `ATT-9928` | `51a64192` | 2026-12-04 | BLE Sensors | `claude_quota_exhausted` | - | `PENDING` |\n"
                )
            sq = method_scorecard.read_post_hoc_rereview_queue(queue_path=synth_queue)
            self.assertEqual(sq["total"], 3)
            self.assertEqual(sq["pending"], 2)
            self.assertEqual(sq["completed"], 1)
            self.assertEqual(sq["p0_pending"], 1)
            self.assertEqual(sq["p0_pending_keys"], ["ATT-9939"])
            self.assertEqual(sq["ticket_keys"], ["ATT-9939", "ATT-9943", "ATT-9928"])

        issues = [
            {
                "key": "ATT-10201",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high "
                                    "author_vendor=google independent=false fallback=anthropic_upstream_outage "
                                    "quota_probe=sonnet:0steps_10m;opus:0steps_10m "
                                    "probe_conv_id=bcce9057-0000-0000-0000-000000000001 "
                                    "conv_id=c-neon-1 plan_model=MODEL_PLACEHOLDER_M532]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            {
                "key": "ATT-10202",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high "
                                    "author_vendor=google independent=false fallback=anthropic_upstream_outage "
                                    "quota_probe=sonnet:0steps_10m_conv_bcce9057 "
                                    "conv_id=c-neon-2 plan_model=MODEL_PLACEHOLDER_M532]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            {
                "key": "ATT-10203",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high "
                                    "author_vendor=google independent=false fallback=claude_quota_exhausted "
                                    "quota_probe=sonnet:0%;opus:0% conv_id=c-neon-3 plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
        ]
        prov = method_scorecard.compute_independent_stage6_metrics(issues)
        self.assertEqual(prov["tier_a_fallback"], 3)
        self.assertEqual(prov["tier_a_outage_fallbacks"], 2)
        self.assertEqual(
            prov["tier_a_fallback_by_reason"],
            {"claude_quota_exhausted": 1, "anthropic_upstream_outage": 2, "unsanctioned_other": 0},
        )
        self.assertEqual(prov["stale_probe_reuse_count"], 1)
        self.assertEqual(prov["reused_probe_ids"], ["bcce9057"])

        fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\ttools/jira_util.py\n")
        with tempfile.TemporaryDirectory() as tmpdir:
            synth_queue = os.path.join(tmpdir, "post_hoc_claude_rereview_queue.md")
            with open(synth_queue, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Priority | Ticket | Squash SHA | Resolved | Summary | Reason | Probe | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| P0 | `ATT-9939` | `bd4706c0` | 2026-12-01 | TrackerService | `anthropic_upstream_outage` | - | `PENDING` |\n"
                    "| P0 | `ATT-9943` | `a3c5af14` | 2026-12-01 | Main-Thread SQLite | `anthropic_upstream_outage` | - | `COMPLETED` |\n"
                    "| P1 | `ATT-9928` | `51a64192` | 2026-12-04 | BLE Sensors | `claude_quota_exhausted` | - | `PENDING` |\n"
                )
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", side_effect=[[], [], issues, []]):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW50",
                    repo_root=tmpdir,
                    query_jira=True,
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path="/nonexistent/pm.jsonl",
                    po_sessions_path="/nonexistent/po.jsonl",
                    post_hoc_rereview_queue_path=synth_queue,
                )
            self.assertEqual(card["post_hoc_claude_rereview_queue"]["total"], 3)
            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("fallback_reasons`: quota=1, outage=2, other=0", md)
            self.assertIn("Stage 6 Second-Vendor Fallback Deviation (PO Visibility)", md)
            self.assertIn("Stage 6 Stale Probe Reuse Detected", md)
            self.assertIn("bcce9057", md)
            self.assertIn("Post-Hoc Claude Re-Review Queue", md)
            self.assertIn("2/3 pending", md)

    @tst("TST-PRO-153.1")
    def test_scorecard_consumes_weekly_pass_reconciled_and_drift(self):
        """ATT-10512 / C50-08 AC 4: method_scorecard consumes PASS (reconciled) and baseline drift from weekly evidence."""
        with tempfile.TemporaryDirectory() as tmp:
            ev_dir = os.path.join(tmp, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            wk50_path = os.path.join(ev_dir, "weekly_2026_KW50.json")
            with open(wk50_path, "w", encoding="utf-8") as f:
                json.dump({
                    "target": "weekly_2026_KW50",
                    "commit": "2cf76316",
                    "integrated_commit": "3ab48e49",
                    "overall_result": "PASS (reconciled)",
                    "unit_tests": {"total": 11373, "passed": 11373, "failures": 0, "errors": 0},
                    "rerun_provenance": {"had_first_run_failures": True, "first_run_failures": 9},
                    "coverage": {"global": {"line_percent": 89.92, "branch_percent": 70.16}},
                    "drift_since_baseline": {
                        "available": True,
                        "app_src_main_changed_count": 21,
                        "app_src_test_changed_count": 12,
                    },
                }, f)

            wte = method_scorecard.summarize_weekly_test_evidence("2026-KW50", repo_root=tmp)
            self.assertIsNotNone(wte)
            self.assertEqual(wte["overall_result"], method_scorecard.WEEKLY_VERDICT_PASS_RECONCILED)
            self.assertTrue(wte["is_reconciled"])
            self.assertEqual(wte["first_run_failures"], 9)
            self.assertEqual(wte["integrated_commit"], "3ab48e49")

            # Fallback for pre-ATT-10512 JSON lacking explicit overall_result
            wk49_path = os.path.join(ev_dir, "weekly_2026_KW49.json")
            with open(wk49_path, "w", encoding="utf-8") as f:
                json.dump({
                    "target": "weekly_2026_KW49",
                    "unit_tests": {"total": 9762, "passed": 9762, "failures": 0, "errors": 0},
                    "rerun_provenance": {"had_first_run_failures": True, "first_run_failures": 2},
                }, f)
            wte49 = method_scorecard.summarize_weekly_test_evidence("2026-KW49", repo_root=tmp)
            self.assertEqual(wte49["overall_result"], "PASS (reconciled)")
            self.assertTrue(wte49["is_reconciled"])

            # Contradictory overall_result='PASS' must be overridden when first_run_failures > 0 or failures > 0
            wk51_path = os.path.join(ev_dir, "weekly_2026_KW51.json")
            with open(wk51_path, "w", encoding="utf-8") as f:
                json.dump({
                    "target": "weekly_2026_KW51",
                    "overall_result": "PASS",
                    "unit_tests": {"total": 100, "passed": 100, "failures": 0, "errors": 0},
                    "rerun_provenance": {"had_first_run_failures": True, "first_run_failures": 5},
                }, f)
            wte51 = method_scorecard.summarize_weekly_test_evidence("2026-KW51", repo_root=tmp)
            self.assertEqual(wte51["overall_result"], "PASS (reconciled)")
            self.assertTrue(wte51["is_reconciled"])

            wk52_path = os.path.join(ev_dir, "weekly_2026_KW52.json")
            with open(wk52_path, "w", encoding="utf-8") as f:
                json.dump({
                    "target": "weekly_2026_KW52",
                    "overall_result": "PASS",
                    "unit_tests": {"total": 100, "passed": 99, "failures": 1, "errors": 0},
                }, f)
            wte52 = method_scorecard.summarize_weekly_test_evidence("2026-KW52", repo_root=tmp)
            self.assertEqual(wte52["overall_result"], "FAIL")
            self.assertFalse(wte52["is_reconciled"])

            fake_git = {
                "commits": {
                    "total_commits": 1,
                    "commits_touching_production_code": 0,
                    "commits_touching_production_code_percent": 0.0,
                },
                "effort_split": {
                    "total_lines_added": 10,
                    "classes": {
                        "production_code": {"lines_added": 0, "share_percent": 0.0},
                        "tests": {"lines_added": 10, "share_percent": 100.0},
                        "per_ticket_docs": {"lines_added": 0, "share_percent": 0.0},
                        "living_specs": {"lines_added": 0, "share_percent": 0.0},
                        "process_tooling_and_other_docs": {"lines_added": 0, "share_percent": 0.0},
                    },
                },
            }
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW50",
                    repo_root=tmp,
                    query_jira=False,
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path="/nonexistent/pm.jsonl",
                    po_sessions_path="/nonexistent/po.jsonl",
                )
            self.assertEqual(card["weekly_test_evidence"]["overall_result"], "PASS (reconciled)")
            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("**Weekly Test Suite (`weekly_2026_KW50`)**: `PASS (reconciled)`", md)
            self.assertIn("9 first-run failure(s) reconciled", md)
            self.assertIn("Drift: `21` main / `12` test", md)


class TestMethodScorecardAppendOnlyMinutes(unittest.TestCase):
    """ATT-10506 (Q50-07 / TST-PRO-165.3): Latest-row-per-week PO minutes resolution."""

    @tst("TST-PRO-165.3")
    def test_tst_pro_165_3_read_po_minutes_resolves_latest_row_without_double_counting(self):
        """TST-PRO-165.3 / ATT-10506: read_po_minutes strips iso_week, resolves latest row without double-counting, and returns minutes strictly from APPROVED rows."""
        with tempfile.TemporaryDirectory() as tmp:
            jsonl = os.path.join(tmp, "po_sessions.jsonl")
            with open(jsonl, "w", encoding="utf-8") as fh:
                fh.write(json.dumps({"iso_week": "2026-KW50", "status": "NOT_PERFORMED", "minutes": None}) + "\n")
                fh.write(json.dumps({"iso_week": "2026-KW50", "status": "APPROVED", "minutes": 30.0}) + "\n")
                fh.write(json.dumps({"iso_week": " 2026-KW50 ", "status": "APPROVED", "minutes": 35.0}) + "\n")
                fh.write(json.dumps({"iso_week": "2026-KW51", "status": "APPROVED", "minutes": 20.0}) + "\n")
                fh.write(json.dumps({"iso_week": "2026-KW51", "status": "NOT_PERFORMED", "minutes": 15.0}) + "\n")
                fh.write(json.dumps({"iso_week": "2026-KW52", "status": "DRAFT", "minutes": 12.0}) + "\n")
            self.assertEqual(method_scorecard.read_po_minutes(jsonl, "2026-KW50"), 35.0)
            self.assertEqual(method_scorecard.read_po_minutes(jsonl, " 2026-KW50 "), 35.0)
            self.assertIsNone(method_scorecard.read_po_minutes(jsonl, "2026-KW51"))
            self.assertIsNone(method_scorecard.read_po_minutes(jsonl, "2026-KW52"))

    @tst("TST-PRO-160.4")
    def test_att_10516_post_hoc_rereview_queue_p0_first_and_claude_defect_catch_rate(self):
        """ATT-10516 AC3 & AC4 (C50-07): Scorecard surfaces P0-first queue order, COMPLETED conv_id/planModel provenance, and Claude defect-catch rate."""
        fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\ttools/method_scorecard.py\n")
        with tempfile.TemporaryDirectory() as tmpdir:
            q_path = os.path.join(tmpdir, "post_hoc_claude_rereview_queue.md")
            with open(q_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Priority | Ticket | Squash SHA | Resolved | Summary | Reason | Probe | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| P2 | `ATT-9851` | `6d0a4760` | 2026-12-02 | OSM | `anthropic_upstream_outage` | - | `PENDING` |\n"
                    "| P0 | `ATT-9939` | `bd4706c0` | 2026-12-01 | TrackerService | `anthropic_upstream_outage` | - | `PENDING` |\n"
                    "| P0 | `ATT-9943` | `a3c5af14` | 2026-12-01 | Main-Thread SQLite | `anthropic_upstream_outage` | - | `COMPLETED` (`conv_id=c-m405-1`, `planModel=MODEL_PLACEHOLDER_M405`, `defects=1`, `followup=ATT-10999`) |\n"
                    "| P1 | `ATT-9928` | `51a64192` | 2026-12-04 | BLE Sensors | `claude_quota_exhausted` | - | `COMPLETED` (`conv_id=c-m402-2`, `planModel=MODEL_PLACEHOLDER_M402`, `defects=0`) |\n"
                    "| P2 | `ATT-9895` | `c33c2601` | 2026-11-30 | Pause map | `anthropic_upstream_outage` | - | `WAIVED` |\n"
                )

            q = method_scorecard.read_post_hoc_rereview_queue(queue_path=q_path)
            self.assertEqual(q["total"], 5)
            self.assertEqual(q["pending"], 2)
            self.assertEqual(q["completed"], 3)
            self.assertEqual(q["completed_audited"], 2)
            self.assertEqual(q["completed_with_provenance"], 2)
            self.assertEqual(q["completed_missing_provenance"], 0)
            self.assertEqual(q["completion_rate_percent"], 60.0)
            self.assertEqual(q["defects_caught_tickets"], 1)
            self.assertEqual(q["defects_caught_total"], 1)
            self.assertEqual(q["claude_defect_catch_rate_percent"], 50.0)
            self.assertEqual(q["defect_ticket_keys"], ["ATT-10999"])
            self.assertEqual(q["next_p0_first_keys"], ["ATT-9939", "ATT-9851"])

            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW50",
                    repo_root=tmpdir,
                    query_jira=False,
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path="/nonexistent/pm.jsonl",
                    po_sessions_path="/nonexistent/po.jsonl",
                    post_hoc_rereview_queue_path=q_path,
                )
            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("2/5 pending", md)
            self.assertIn("completed`: 3/5 (60.0%)", md)
            self.assertIn("claude_defect_catch_rate`: 50.0% (1/2; 1 defect(s))", md)

            # Even when 0 pending remain, completion & defect-catch rate stay visible
            q_done = os.path.join(tmpdir, "done_queue.md")
            with open(q_done, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Priority | Ticket | Squash SHA | Resolved | Summary | Reason | Probe | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| P0 | `ATT-9943` | `a3c5af14` | 2026-12-01 | Main-Thread SQLite | `anthropic_upstream_outage` | - | `COMPLETED` (`conv_id=c-m405-1`, `planModel=MODEL_PLACEHOLDER_M405`, `defects=0`) |\n"
                )
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                card_done = method_scorecard.compute_scorecard(
                    iso_week="2026-KW50",
                    repo_root=tmpdir,
                    query_jira=False,
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path="/nonexistent/pm.jsonl",
                    po_sessions_path="/nonexistent/po.jsonl",
                    post_hoc_rereview_queue_path=q_done,
                )
            md_done = method_scorecard.render_scorecard_markdown(card_done)
            self.assertIn("0/1 pending", md_done)
            self.assertIn("completed`: 1/1 (100.0%)", md_done)
            self.assertIn("claude_defect_catch_rate`: 0.0% (0/1; 0 defect(s))", md_done)


class TestMethodScorecardRereviewQueueCrossCheck(unittest.TestCase):
    """ATT-10501 (Q50-01 / Q50-03): Scorecard queue backfill & missing-row cross-check tests."""

    @tst("TST-PRO-166.1")
    def test_kw50_backfill_32_omitted_tickets_and_deviation_record_in_queue(self):
        """ATT-10501 / ATT-10537 (Q50-01 / Q50-03): Live queue includes all 32 backfilled KW50 tickets (>= 78 unique rows) and Q50-03 deviation notice."""
        import jira_util

        q = method_scorecard.read_post_hoc_rereview_queue()
        self.assertIsNotNone(q)
        parsed_rows = jira_util.parse_post_hoc_rereview_queue_rows(
            queue_path=method_scorecard.DEFAULT_POST_HOC_REREVIEW_QUEUE_PATH
        )
        # Baseline cohort: 36 KW49 + 32 KW50 backfill + >= 10 KW50 forward = >= 78 (>= 19 P0);
        # append-only forward fallback rows grow monotonically over time.
        self.assertGreaterEqual(q["total"], 78)
        self.assertEqual(q["total"], len(parsed_rows))
        self.assertEqual(q["ticket_keys"], [r["ticket"] for r in parsed_rows])
        self.assertEqual(len(set(q["ticket_keys"])), q["total"])
        self.assertEqual(q["pending"] + q["completed"], q["total"])
        self.assertEqual(sum(bucket["total"] for bucket in q["by_priority"].values()), q["total"])
        self.assertGreaterEqual(q["p0_total"], 19)
        self.assertEqual(q["p0_total"], q["by_priority"]["P0"]["total"])
        self.assertEqual(q["p0_total"], sum(1 for r in parsed_rows if r["priority"] == "P0"))
        self.assertEqual(q["p0_pending"] + q["p0_completed"], q["p0_total"])
        omitted_32 = [
            "ATT-9813", "ATT-10080", "ATT-10111", "ATT-10113", "ATT-10114", "ATT-10115",
            "ATT-10134", "ATT-10135", "ATT-10136", "ATT-10141", "ATT-10142", "ATT-10143",
            "ATT-10147", "ATT-10148", "ATT-10149", "ATT-10153", "ATT-10154", "ATT-10167",
            "ATT-10168", "ATT-10293", "ATT-10294", "ATT-10295", "ATT-10321", "ATT-10322",
            "ATT-10323", "ATT-10359", "ATT-10360", "ATT-10361", "ATT-10383", "ATT-10386",
            "ATT-10387", "ATT-10433",
        ]
        for key in omitted_32:
            self.assertIn(key, q["ticket_keys"], f"Missing backfilled KW50 ticket {key}")
        with open(method_scorecard.DEFAULT_POST_HOC_REREVIEW_QUEUE_PATH, "r", encoding="utf-8") as fh:
            q_text = fh.read()
        self.assertIn("Q50-03", q_text)
        self.assertIn("2026-KW50 Pre-`ATT-10105` PO Deviation Notice", q_text)

    @tst("TST-PRO-166.3")
    def test_scorecard_crosschecks_tier_a_fallbacks_against_rereview_queue(self):
        """ATT-10501 (Q50-01): method_scorecard detects and alerts on tier-a independent=false tickets absent from queue."""
        issues = [
            {
                "key": "ATT-10141",
                "fields": {
                    "labels": ["tier-a", "severity-critical"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high "
                                    "author_vendor=google independent=false fallback=claude_upstream_outage]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            {
                "key": "ATT-10149",
                "fields": {
                    "labels": ["tier-a", "severity-major"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high "
                                    "author_vendor=google independent=false fallback=anthropic_upstream_outage]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
        ]
        fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\ttools/jira_util.py\n")
        with tempfile.TemporaryDirectory() as tmpdir:
            q_path = os.path.join(tmpdir, "post_hoc_claude_rereview_queue.md")
            with open(q_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Probe | Status |\n"
                    "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                    "| P0 | `ATT-10141` | `9c364163` | 2026-12-08 | BANAL | `claude_upstream_outage` | `0b9f53db` | `PENDING` |\n"
                )
            prov = method_scorecard.compute_independent_stage6_metrics(issues, queue_path=q_path)
            self.assertTrue(prov["queue_crosscheck_enabled"])
            self.assertEqual(prov["missing_from_rereview_queue_count"], 1)
            self.assertEqual(prov["missing_from_rereview_queue_keys"], ["ATT-10149"])

            with patch("method_scorecard.collect_git_metrics", return_value=fake_git), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", side_effect=[[], [], issues, []]):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW50",
                    repo_root=tmpdir,
                    query_jira=True,
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path="/nonexistent/pm.jsonl",
                    po_sessions_path="/nonexistent/po.jsonl",
                    post_hoc_rereview_queue_path=q_path,
                )
            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("Stage 6 Re-Review Queue Cross-Check Violation", md)
            self.assertIn("`ATT-10149`", md)

    @tst("TST-PRO-160.4")
    @tst("TST-PRO-160.5")
    def test_kw50_adf_bare_hex_literal_space_and_multi_tag_stale_probe_reuse(self):
        """ATT-10502 (Q50-02): Detect reused bare-hex, literal-space ADF, and earlier-tag probes without bounce double-counting."""
        def _adf(text):
            return {
                "type": "doc",
                "version": 1,
                "content": [
                    {
                        "type": "paragraph",
                        "content": [{"type": "text", "text": text}],
                    }
                ],
            }

        issues = [
            # 1. Literal-space ADF quota_probe + multi-tag (c[0] shares 7a28ce53 with ATT-10322; c[1] shares 779ab943 with ATT-10136)
            {
                "key": "ATT-10080",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=claude_api_outage quota_probe=swarm(models): "
                                    "claude-sonnet-5-5-high_100%;_live_probe_conv_7a28ce53-d259-4bf0-96eb-c84886d06472 "
                                    "(MODEL_PLACEHOLDER_M405) stalled_at_step_index=0_for_108+_min (]\n\n[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
                                )
                            },
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=claude_api_outage quota_probe=swarm(models): "
                                    "claude-sonnet-5-5-high_100%;_live_probe_conv_779ab943-4d78-4e0a-a466-d7717cfb0c85 "
                                    "(MODEL_PLACEHOLDER_M405)_stalled_at_step_index=0_for_12+_min]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            },
                        ]
                    },
                },
            },
            {
                "key": "ATT-10322",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=claude_api_outage quota_probe=swarm(models): "
                                    "claude-sonnet-5-5-high_100%;_live_probe_conv_7a28ce53-d259-4bf0-96eb-c84886d06472 "
                                    "(MODEL_PLACEHOLDER_M405) stalled_at_step_index=0_for_10+_min (1]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            {
                "key": "ATT-10136",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=claude_api_outage quota_probe=swarm(models): "
                                    "claude-sonnet-5-5-high_100%;_live_probe_conv_779ab943-4d78-4e0a-a466-d7717cfb0c85 "
                                    "(MODEL_PLACEHOLDER_M405)_stalled_at_step_index=0_for_118+_min]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            # 2. Bare 8-hex *_probe_<hex> (2ee9c317 across ATT-10113 & ATT-10114; ca47dc48 in ATT-9813 earlier row vs 14963674 in ATT-9813 final row)
            {
                "key": "ATT-10113",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_upstream_outage_probe_2ee9c317 "
                                    "quota_probe=claude-sonnet-5-5-high:100%_outage_probe_2ee9c317_step0_10m]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            {
                "key": "ATT-10114",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_upstream_outage_probe_2ee9c317 "
                                    "quota_probe=claude-sonnet-5-5-high:100%_outage_probe_2ee9c317_step0_48m]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            {
                "key": "ATT-9813",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_m405_outage_probe_ca47dc48]\n\n"
                                    "[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
                                )
                            },
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_m405_outage_probe_14963674]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            },
                        ]
                    },
                },
            },
            {
                "key": "ATT-10115",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_m405_outage_probe_ca47dc48]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            {
                "key": "ATT-10361",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_m405_outage_probe_14963674]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            # 3. Earlier-bounce literal-space probe (8fe9d6a6 in ATT-10383 c[0], fresh in c[1])
            {
                "key": "ATT-10359",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=claude_upstream_outage_m405 quota_probe=swarm(models): "
                                    "claude-sonnet-5-5-high_100%;_live_probe_conv_8fe9d6a6-bfb1-4670-8ee0-76a3a7d3a932 "
                                    "(MODEL_PLACEHOLDER_M405) stalled_at_step_index=0_for >110_min "
                                    "conv_id=195d0435-a0e4-4e4f-86c1-fa70c5071e6d plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            {
                "key": "ATT-10383",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=claude_upstream_outage_m405 quota_probe=swarm(models): "
                                    "claude-sonnet-5-5-high_100%;_live_probe_conv_8fe9d6a6-bfb1-4670-8ee0-76a3a7d3a932 "
                                    "(MODEL_PLACEHOLDER_M405) stalled_at_step_index=0_for >195_min "
                                    "conv_id=c0c36d0a-3523-4780-9055-5dff5554a28a plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                                    "[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
                                )
                            },
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_upstream_outage quota_probe=swarm_models: "
                                    "claude-sonnet-5-5-high=100% (M405_probe_8191273f-d978-4e79-9584-f32af9b4e726_0_steps_after_21m), "
                                    "claude-opus-5-5-high=100% (M402_probe_90a359d4-7b "
                                    "probe_conv_id=90a359d4-7bbd-4c4f-9dc7-df652c05020c "
                                    "conv_id=34bc0de9-8a98-4cfe-9f4b-ddbc9c446922 plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            },
                        ]
                    },
                },
            },
            # 4. Intra-ticket bounce citing the SAME unique probe twice (94bb8e90) + unrelated git SHA (deadbeef) -> MUST NOT count as reused
            {
                "key": "ATT-10147",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_upstream_outage quota_probe=swarm(models): "
                                    "claude-sonnet-5-5-high=100% (git_commit_deadbeef);_live_probe_94bb8e90-93c5-4188-b39a-8870f8880aae]\n\n"
                                    "[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
                                )
                            },
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_upstream_outage quota_probe=swarm(models): "
                                    "claude-sonnet-5-5-high=100% (sha=deadbeef);_live_probe_94bb8e90-93c5-4188-b39a-8870f8880aae]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                )
                            },
                        ]
                    },
                },
            },
            # 5. Cross-format match: full UUID on one ticket vs bare 8-hex *_probe_<hex> on another (abcd1234) + unrelated git SHA on both
            {
                "key": "ATT-10950",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_upstream_outage "
                                    "quota_probe=sonnet_sha=deadbeef "
                                    "probe_conv_id=abcd1234-1111-2222-3333-444444444444 conv_id=c-n1 plan_model=MODEL_PLACEHOLDER_M532]"
                                )
                            }
                        ]
                    },
                },
            },
            {
                "key": "ATT-10951",
                "fields": {
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": _adf(
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_upstream_outage_probe_abcd1234 "
                                    "quota_probe=sonnet_commit_deadbeef conv_id=c-n2 plan_model=MODEL_PLACEHOLDER_M532]"
                                )
                            }
                        ]
                    },
                },
            },
        ]

        prov = method_scorecard.compute_independent_stage6_metrics(issues)
        self.assertEqual(prov["tier_a_total"], 13)
        self.assertEqual(prov["tier_a_fallback"], 13)
        self.assertEqual(
            prov["reused_probe_ids"],
            ["14963674", "2ee9c317", "779ab943", "7a28ce53", "8fe9d6a6", "abcd1234", "ca47dc48"],
        )
        self.assertEqual(prov["stale_probe_reuse_count"], 7)
        self.assertNotIn("94bb8e90", prov["reused_probe_ids"])
        self.assertNotIn("deadbeef", prov["reused_probe_ids"])
        # ATT-10383 prov_list[-1] is anthropic_upstream_outage while c[0] was unsanctioned
        self.assertEqual(prov["tier_a_fallback_by_reason"]["anthropic_upstream_outage"], 3)
        self.assertEqual(prov["tier_a_fallback_by_reason"]["unsanctioned_other"], 10)


class TestMethodScorecardStage6CircuitBreaker(unittest.TestCase):
    """ATT-10563 (REQ-PRO-160.4): Time-bounded 60-min Schicht circuit-breaker vs >60-min stale reuse."""

    @staticmethod
    def _make_tier_a_issue(key, body, created=None):
        comment = {"body": body}
        if created is not None:
            comment["created"] = created
        return {
            "key": key,
            "fields": {
                "labels": ["tier-a"],
                "status": {"name": "Final Review (Human)"},
                "issuelinks": [],
                "comment": {"comments": [comment]},
            },
        }

    @tst("TST-PRO-160.4")
    def test_circuit_breaker_within_60_min_including_exact_boundary_is_valid(self):
        """ATT-10563 AC3/AC4: <= 60 min (including exact 3600s boundary) circuit-breaker citations are not stale."""
        issues = [
            self._make_tier_a_issue(
                "ATT-10601",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=sonnet:0steps_3m;opus:0steps_3m "
                    "probe_conv_id=cb112233-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:00:00Z conv_id=c-1 plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                    "[FINAL REVIEW (AGENT) — PASS]"
                ),
                created="2026-12-14T22:00:00.000+0000",
            ),
            self._make_tier_a_issue(
                "ATT-10602",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=circuit_breaker:ATT-10601@2026-12-14T22:00:00Z "
                    "probe_conv_id=cb112233-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:00:00Z circuit_breaker=true "
                    "conv_id=c-2 plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                    "[FINAL REVIEW (AGENT) — PASS]"
                ),
                created="2026-12-14T22:30:00Z",
            ),
            # Exact 60-minute (3600s) boundary
            self._make_tier_a_issue(
                "ATT-10603",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=circuit_breaker:ATT-10601@2026-12-14T22:00:00Z "
                    "probe_conv_id=cb112233-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:00:00Z circuit_breaker=true "
                    "conv_id=c-3 plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                    "[FINAL REVIEW (AGENT) — PASS]"
                ),
                created="2026-12-14T23:00:00Z",
            ),
        ]
        prov = method_scorecard.compute_independent_stage6_metrics(issues)
        self.assertEqual(prov["stale_probe_reuse_count"], 0)
        self.assertEqual(prov["reused_probe_ids"], [])
        self.assertEqual(prov["circuit_breaker_probe_reuse_count"], 1)
        self.assertEqual(prov["circuit_breaker_probe_ids"], ["cb112233"])

        fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\ttools/jira_util.py\n")
        with patch("method_scorecard.collect_git_metrics", return_value=fake_git), \
             patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch("jira_util.paged_jql_search", side_effect=[[], [], issues, []]):
            card = method_scorecard.compute_scorecard(
                iso_week="2026-KW51",
                repo_root="/nonexistent/repo",
                query_jira=True,
                baseline_path="/nonexistent/baseline.json",
                process_metrics_path="/nonexistent/pm.jsonl",
                po_sessions_path="/nonexistent/po.jsonl",
                post_hoc_rereview_queue_path="/nonexistent/queue.md",
            )
        md = method_scorecard.render_scorecard_markdown(card)
        self.assertIn("`circuit_breaker_<=60m`: 1", md)
        self.assertNotIn("Stage 6 Stale Probe Reuse Detected", md)

    @tst("TST-PRO-160.4")
    def test_circuit_breaker_over_60_min_untagged_missing_created_or_tampered_flagged_stale(self):
        """ATT-10563 AC4: > 60 min (3601s), untagged, missing comment_created, tampered probe_ts, and quota fallbacks flag stale."""
        issues = [
            # 1. > 60 min boundary (3601s) -> stale (cb445566)
            self._make_tier_a_issue(
                "ATT-10611",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=sonnet:0steps_3m;opus:0steps_3m "
                    "probe_conv_id=cb445566-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:00:00Z conv_id=c-11 plan_model=MODEL_PLACEHOLDER_M532]"
                ),
                created="2026-12-14T22:00:00Z",
            ),
            self._make_tier_a_issue(
                "ATT-10612",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=cb probe_conv_id=cb445566-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:00:00Z circuit_breaker=true "
                    "conv_id=c-12 plan_model=MODEL_PLACEHOLDER_M532]"
                ),
                created="2026-12-14T23:00:01Z",
            ),
            # 2. Pre-ATT-10563 untagged reuse within 30 min (no probe_ts, no circuit_breaker) -> stale (1122aabb)
            self._make_tier_a_issue(
                "ATT-10613",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=sonnet:0steps_10m probe_conv_id=1122aabb-0000-0000-0000-000000000001 "
                    "conv_id=c-13 plan_model=MODEL_PLACEHOLDER_M532]"
                ),
                created="2026-12-14T22:00:00Z",
            ),
            self._make_tier_a_issue(
                "ATT-10614",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=sonnet:0steps_10m probe_conv_id=1122aabb-0000-0000-0000-000000000001 "
                    "conv_id=c-14 plan_model=MODEL_PLACEHOLDER_M532]"
                ),
                created="2026-12-14T22:30:00Z",
            ),
            # 3. Missing comment created timestamp on subsequent CB citation -> stale (cc778899)
            self._make_tier_a_issue(
                "ATT-10615",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=sonnet:0steps_3m probe_conv_id=cc778899-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:00:00Z conv_id=c-15 plan_model=MODEL_PLACEHOLDER_M532]"
                ),
                created="2026-12-14T22:00:00Z",
            ),
            self._make_tier_a_issue(
                "ATT-10616",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=cb probe_conv_id=cc778899-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:00:00Z circuit_breaker=true "
                    "conv_id=c-16 plan_model=MODEL_PLACEHOLDER_M532]"
                ),
                created=None,
            ),
            # 4. Tampered newer probe_ts on subsequent ticket when origin created was >60m ago -> stale (dd990011)
            self._make_tier_a_issue(
                "ATT-10617",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=sonnet:0steps_3m probe_conv_id=dd990011-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:00:00Z conv_id=c-17 plan_model=MODEL_PLACEHOLDER_M532]"
                ),
                created="2026-12-14T22:00:00Z",
            ),
            self._make_tier_a_issue(
                "ATT-10618",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=anthropic_upstream_outage "
                    "quota_probe=cb probe_conv_id=dd990011-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:50:00Z circuit_breaker=true "
                    "conv_id=c-18 plan_model=MODEL_PLACEHOLDER_M532]"
                ),
                created="2026-12-14T23:05:00Z",
            ),
            # 5. claude_quota_exhausted cannot use outage circuit-breaker exemption -> stale (ee223344)
            self._make_tier_a_issue(
                "ATT-10619",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=claude_quota_exhausted "
                    "quota_probe=sonnet:0%;opus:0% probe_conv_id=ee223344-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:00:00Z conv_id=c-19 plan_model=MODEL_PLACEHOLDER_M532]"
                ),
                created="2026-12-14T22:00:00Z",
            ),
            self._make_tier_a_issue(
                "ATT-10620",
                (
                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                    "independent=false fallback=claude_quota_exhausted "
                    "quota_probe=sonnet:0%;opus:0% probe_conv_id=ee223344-0000-0000-0000-000000000001 "
                    "probe_ts=2026-12-14T22:00:00Z circuit_breaker=true "
                    "conv_id=c-20 plan_model=MODEL_PLACEHOLDER_M532]"
                ),
                created="2026-12-14T22:15:00Z",
            ),
        ]
        prov = method_scorecard.compute_independent_stage6_metrics(issues)
        self.assertEqual(prov["circuit_breaker_probe_reuse_count"], 0)
        self.assertEqual(prov["stale_probe_reuse_count"], 5)
        self.assertEqual(
            prov["reused_probe_ids"],
            ["1122aabb", "cb445566", "cc778899", "dd990011", "ee223344"],
        )


class TestAtt10788PlatformStateMachineAndEscapedRegressions(unittest.TestCase):
    """ATT-10788 (Q51-01): REQ-PRO-172.1..3 / TST-PRO-172.1..3."""

    @tst("TST-PRO-172.1")
    def test_post_hoc_queue_reprioritizes_followup_bug_rows_to_p0(self):
        """TST-PRO-172.1: ATT-10218 and all PENDING rows with linked Follow-up/po-review-followup Bugs are P0 ahead of P1/P2."""
        import jira_util

        q = method_scorecard.read_post_hoc_rereview_queue()
        self.assertIsNotNone(q)
        expected_p0 = {
            "ATT-10218",
            "ATT-10167",
            "ATT-10478",
            "ATT-10483",
            "ATT-10551",
            "ATT-10606",
            "ATT-10705",
        }
        p0_pending = set(q["p0_pending_keys"])
        for key in expected_p0:
            self.assertIn(key, p0_pending, f"{key} must be prioritized as P0 in post_hoc_claude_rereview_queue.md")

        ordered = jira_util.get_next_post_hoc_rereview_items()
        first_non_p0_idx = next(
            (i for i, row in enumerate(ordered) if row["priority"] != "P0"),
            len(ordered),
        )
        p0_slice = {row["ticket"] for row in ordered[:first_non_p0_idx]}
        self.assertTrue(expected_p0.issubset(p0_slice))
        self.assertEqual(len(ordered), len({row["ticket"] for row in ordered}))

    @tst("TST-PRO-172.2")
    def test_coding_standards_and_stage6_require_platform_state_machine_tests(self):
        """TST-PRO-172.2: coding_standards.md and stage6-final-review/SKILL.md enforce real state-machine tests for Audio/BLE/Sensor validators."""
        import verify_skills

        cs_path = os.path.join(REPO_ROOT, "docs", "coding_standards.md")
        s6_path = os.path.join(REPO_ROOT, ".agents", "skills", "stage6-final-review", "SKILL.md")
        with open(cs_path, "r", encoding="utf-8") as fh:
            cs_text = fh.read()
        with open(s6_path, "r", encoding="utf-8") as fh:
            s6_text = fh.read()

        self.assertTrue(
            "**Status**: Reviewed" in cs_text or "**Status**: Approved" in cs_text,
            "coding_standards.md must carry a governed Reviewed or Approved status header",
        )
        self.assertTrue(
            "**Approver**: Pending PO Sign-Off" in cs_text or "**Approver**: Rainer Blind (PO)" in cs_text,
            "coding_standards.md must carry a governed Approver header",
        )
        for token in ("AudioTrack", "BluetoothGatt", "SensorManager", "ShadowAudioTrack", "STATE_NO_STATIC_DATA"):
            self.assertIn(token, cs_text)
            self.assertIn(token, s6_text)
        self.assertIn("BOUNCE", s6_text)
        self.assertTrue(verify_skills.verify_skills(REPO_ROOT))

    @tst("TST-PRO-172.3")
    def test_escaped_regression_counter_detects_regression_from_and_followup_bugs(self):
        """TST-PRO-172.3: method_scorecard detects 'Regression from ATT-xxxx' and po-review-followup/Follow-up Bugs and surfaces combined process escapes."""
        import datetime as dt

        with tempfile.TemporaryDirectory() as tmpdir:
            ana_dir = os.path.join(tmpdir, "docs", "engineering", "analysis")
            os.makedirs(ana_dir, exist_ok=True)
            with open(os.path.join(ana_dir, "ATT-10647_analysis.md"), "w", encoding="utf-8") as fh:
                fh.write("* **Verified Root Cause (Regression from `ATT-10218` / `68d5765c`)**:\n")

            bugs = [
                # 1. ATT-10647-style: local analysis 'Regression from ATT-10218' + Follow-up link -> counted once
                {
                    "key": "ATT-10647",
                    "fields": {
                        "summary": "Fix MODE_STATIC AudioTrack STATE_NO_STATIC_DATA rejection",
                        "issuetype": {"name": "Bug"},
                        "labels": ["severity-critical", "tier-a"],
                        "issuelinks": [{"type": {"name": "Follow-up"}, "outwardIssue": {"key": "ATT-10218"}}],
                    },
                },
                # 2. Jira ADF description with 'Regression from ATT-10111' AND also labeled process-escape
                {
                    "key": "ATT-10740",
                    "fields": {
                        "summary": "Process-Escape: BLE disconnect regression",
                        "issuetype": {"name": "Bug"},
                        "labels": ["process-escape", "tier-c"],
                        "description": {
                            "type": "doc",
                            "content": [{"type": "paragraph", "content": [{"type": "text", "text": "Regression from ATT-10111"}]}],
                        },
                        "issuelinks": [],
                    },
                },
                # 3. Jira summary with 'Regression of ATT-10333'
                {
                    "key": "ATT-10741",
                    "fields": {
                        "summary": "Sensor freeze (Regression of ATT-10333)",
                        "issuetype": {"name": "Bug"},
                        "labels": ["severity-major"],
                        "issuelinks": [],
                    },
                },
                # 4. Unrelated normal Bug -> NOT counted as escaped regression
                {
                    "key": "ATT-10742",
                    "fields": {
                        "summary": "Normal UI spacing bug",
                        "issuetype": {"name": "Bug"},
                        "labels": ["severity-minor"],
                        "issuelinks": [],
                    },
                },
            ]
            followups = [
                # In-window po-review-followup Bug -> counted
                {
                    "key": "ATT-10751",
                    "fields": {
                        "summary": "ERTS altitude ignores cache",
                        "issuetype": {"name": "Bug"},
                        "labels": ["po-review-followup", "severity-major"],
                        "created": "2026-12-20T10:00:00.000+0100",
                        "issuelinks": [{"type": {"name": "Follow-up"}, "outwardIssue": {"key": "ATT-10705"}}],
                    },
                },
                # Out-of-window po-review-followup Bug -> excluded
                {
                    "key": "ATT-10545",
                    "fields": {
                        "summary": "Old week followup bug",
                        "issuetype": {"name": "Bug"},
                        "labels": ["po-review-followup"],
                        "created": "2026-12-10T10:00:00.000+0100",
                        "issuelinks": [{"type": {"name": "Follow-up"}, "outwardIssue": {"key": "ATT-10478"}}],
                    },
                },
                # Non-Bug Verbesserung -> excluded
                {
                    "key": "ATT-10755",
                    "fields": {
                        "summary": "Refinement suggestion",
                        "issuetype": {"name": "Verbesserung"},
                        "labels": ["po-review-followup"],
                        "created": "2026-12-20T10:00:00.000+0100",
                        "issuelinks": [],
                    },
                },
            ]

            res_direct = method_scorecard.collect_escaped_regressions(
                bugs,
                followups=followups,
                repo_root=tmpdir,
                start_date=dt.date(2026, 12, 14),
                end_date=dt.date(2026, 12, 20),
            )
            self.assertEqual(res_direct["escaped_regressions_count"], 4)
            self.assertEqual(res_direct["escaped_regression_bug_keys"], ["ATT-10647", "ATT-10740", "ATT-10741", "ATT-10751"])
            self.assertEqual(res_direct["escaped_regression_source_keys"], ["ATT-10218", "ATT-10111", "ATT-10333", "ATT-10705"])

            # End-to-end compute_scorecard + render_scorecard_markdown + JSONL persistence
            escape_query_items = bugs + [
                {
                    "key": "ATT-10745",
                    "fields": {
                        "summary": "Process-Escape: Detekt baseline violation",
                        "issuetype": {"name": "Bug"},
                        "labels": ["process-escape", "escape-tier2"],
                        "issuelinks": [],
                    },
                }
            ]
            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\ttools/method_scorecard.py\n")
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", side_effect=[escape_query_items, [], [], followups]):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW51",
                    repo_root=tmpdir,
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path="/nonexistent/pm.jsonl",
                    po_sessions_path="/nonexistent/po.jsonl",
                    post_hoc_rereview_queue_path="/nonexistent/queue.md",
                    query_jira=True,
                )

            esc = card["escapes"]
            # process-escape bugs: ATT-10740, ATT-10745 (2)
            # escaped regressions: ATT-10647, ATT-10740, ATT-10741, ATT-10751 (4)
            # unique union: ATT-10740, ATT-10745, ATT-10647, ATT-10741, ATT-10751 (5)
            self.assertEqual(esc["process_escape_bugs_count"], 2)
            self.assertEqual(esc["escaped_regressions_count"], 4)
            self.assertEqual(esc["total_process_escapes_count"], 5)
            self.assertEqual(esc["escaped_regression_source_keys"], ["ATT-10218", "ATT-10111", "ATT-10333", "ATT-10705"])

            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("Escaped regressions (`Regression from` / PO Bug follow-up) | n/a | 4 (combined unique process escapes: 5) | n/a |", md)
            self.assertIn("`escaped-regressions`: 4 (combined unique process escapes: 5)", md)

            out_jsonl = os.path.join(tmpdir, "scorecard.jsonl")
            method_scorecard.persist_scorecard_jsonl(card, out_jsonl)
            with open(out_jsonl, "r", encoding="utf-8") as fh:
                saved = json.loads(fh.readline())
            self.assertEqual(saved["escapes"]["escaped_regressions_count"], 4)
            self.assertEqual(saved["escapes"]["total_process_escapes_count"], 5)


class TestAtt10666MethodScorecardAdvisorySignals(unittest.TestCase):
    """ATT-10666 / TST-PRO-176.3: Non-blocking advisory efficiency signals in method_scorecard.py."""

    @tst("TST-PRO-176.3")
    def test_advisory_efficiency_health_signals_commit_prod_and_gate3_revision_rate(self):
        """ATT-10666 AC3: Emit non-blocking advisory warnings for CommitProd% < 65% and Gate 3 revision rate >= 35%."""
        with tempfile.TemporaryDirectory() as tmp:
            pm_warn = os.path.join(tmp, "pm_warn.jsonl")
            with open(pm_warn, "w", encoding="utf-8") as fh:
                fh.write(json.dumps({
                    "sprint_name": "2026-12-22_01_Früh",
                    "process_version": "aaa-v2",
                    "throughput": {"completed_tickets": 6, "completed_story_points": 12.0},
                    "quality_gates": {
                        "gates": {
                            "gate_3": {"total_subtasks": 5, "revisions": 2},
                            "gate_6": {"total_tickets": 6, "revisions": 1, "bounces": 1},
                        }
                    },
                }) + "\n")

            low_prod_git = method_scorecard.parse_git_numstat_output("\n".join([
                "COMMIT:1",
                "40\t0\tapp/src/main/A.kt",
                "COMMIT:2",
                "20\t0\ttools/jira_util.py",
                "COMMIT:3",
                "15\t0\tdocs/requirements/req_process_stability_part3.md",
            ]))
            with patch("method_scorecard.collect_git_metrics", return_value=low_prod_git):
                card_warn = method_scorecard.compute_scorecard(
                    iso_week="2026-KW52",
                    repo_root=tmp,
                    process_version="aaa-v2",
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path=pm_warn,
                    po_sessions_path="/nonexistent/po.jsonl",
                    query_jira=False,
                )

            adv = card_warn["advisory_health_signals"]
            self.assertTrue(adv["non_blocking"])
            self.assertEqual(adv["commit_prod_percent"], 33.3)
            self.assertTrue(adv["commit_prod_below_target"])
            self.assertEqual(adv["gate3_revision_rate_percent"], 40.0)
            self.assertTrue(adv["gate3_revision_rate_above_target"])
            self.assertEqual(len(adv["warnings"]), 2)
            md_warn = method_scorecard.render_scorecard_markdown(card_warn)
            self.assertIn("Advisory Efficiency Warning (Non-Blocking)", md_warn)
            self.assertIn("CommitProd%` is 33.3% (< 65.0% target", md_warn)
            self.assertIn("Tier-A Gate 3 first-pass revision rate is 40.0% (>= 35.0% target", md_warn)

            # Healthy week (>= 65% CommitProd% and < 35% Gate 3 revision rate) emits zero advisory warnings
            pm_ok = os.path.join(tmp, "pm_ok.jsonl")
            with open(pm_ok, "w", encoding="utf-8") as fh:
                fh.write(json.dumps({
                    "sprint_name": "2026-12-22_01_Früh",
                    "process_version": "aaa-v2",
                    "throughput": {"completed_tickets": 6, "completed_story_points": 12.0},
                    "quality_gates": {
                        "gates": {
                            "gate_3": {"total_subtasks": 5, "revisions": 1},
                            "gate_6": {"total_tickets": 6, "revisions": 0, "bounces": 0},
                        }
                    },
                }) + "\n")
            high_prod_git = method_scorecard.parse_git_numstat_output("\n".join([
                "COMMIT:1",
                "40\t0\tapp/src/main/A.kt",
                "COMMIT:2",
                "30\t0\tapp/src/main/B.kt",
                "COMMIT:3",
                "10\t0\ttools/jira_util.py",
            ]))
            with patch("method_scorecard.collect_git_metrics", return_value=high_prod_git):
                card_ok = method_scorecard.compute_scorecard(
                    iso_week="2026-KW52",
                    repo_root=tmp,
                    process_version="aaa-v2",
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path=pm_ok,
                    po_sessions_path="/nonexistent/po.jsonl",
                    query_jira=False,
                )
            adv_ok = card_ok["advisory_health_signals"]
            self.assertFalse(adv_ok["commit_prod_below_target"])
            self.assertFalse(adv_ok["gate3_revision_rate_above_target"])
            self.assertEqual(adv_ok["warnings"], [])
            md_ok = method_scorecard.render_scorecard_markdown(card_ok)
            self.assertNotIn("Advisory Efficiency Warning", md_ok)
            self.assertIn("Advisory Efficiency Health (Non-Blocking)", md_ok)


class TestAtt10307BeifangYieldAndContinuousPoReview(unittest.TestCase):
    """ATT-10307: Report PO Follow-Up + Beifang ticket yield and clarify continuous per-ticket PO reviews."""

    def test_beifang_yield_followup_rejections_and_continuous_po_reviews_in_scorecard(self):
        with tempfile.TemporaryDirectory() as tmp:
            pm_path = os.path.join(tmp, "process_metrics.jsonl")
            with open(pm_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({
                    "sprint_name": "2026-12-03_01_Früh",
                    "process_version": "aaa-v2",
                    "throughput": {"completed_tickets": 4, "completed_story_points": 6.0},
                    "quality_gates": {
                        "gates": {
                            "gate_3": {"total_subtasks": 1, "revisions": 0},
                            "gate_6": {"total_tickets": 4, "revisions": 0, "bounces": 0},
                        }
                    },
                }) + "\n")

            po_sessions_path = os.path.join(tmp, "po_sessions.jsonl")
            with open(po_sessions_path, "w", encoding="utf-8") as f:
                f.write(json.dumps({
                    "iso_week": "2026-KW49",
                    "status": "APPROVED",
                    "minutes": 35.0,
                    "baseline_sha": "abc1234",
                }) + "\n")

            tier_issues = [
                {
                    "key": "ATT-9101",
                    "fields": {
                        "summary": "Accepted with bug follow-up and Beifang",
                        "issuetype": {"name": "Feature", "subtask": False},
                        "labels": ["tier-b"],
                        "status": {"name": "Erledigt"},
                        "customfield_10016": 2.0,
                        "issuelinks": [
                            {"type": {"name": "Follow-up"}, "inwardIssue": {"key": "ATT-9111", "fields": {"issuetype": {"name": "Bug"}}}},
                            {"type": {"name": "Beifang"}, "inwardIssue": {"key": "ATT-9121", "fields": {"issuetype": {"name": "Bug"}, "labels": ["review-beifang"]}}},
                        ],
                        "comment": {"comments": [{"body": "PO Review (2026-12-03, FixVersion V5.0.0): Bug follow-up filed."}]},
                    },
                },
                {
                    "key": "ATT-9102",
                    "fields": {
                        "summary": "Accepted with refinement follow-up and Beifang",
                        "issuetype": {"name": "Verbesserung", "subtask": False},
                        "labels": ["tier-b"],
                        "status": {"name": "Erledigt"},
                        "customfield_10016": 1.0,
                        "issuelinks": [
                            {"type": {"name": "Follow-up"}, "inwardIssue": {"key": "ATT-9112", "fields": {"issuetype": {"name": "Verbesserung"}}}},
                            {"type": {"name": "Beifang"}, "inwardIssue": {"key": "ATT-9122", "fields": {"issuetype": {"name": "Verbesserung"}, "labels": ["review-beifang"]}}},
                        ],
                        "comment": {"comments": [{"body": "PO Review (2026-12-04, FixVersion V5.0.0): Refinement follow-up filed."}]},
                    },
                },
                {
                    "key": "ATT-9103",
                    "fields": {
                        "summary": "Clean accepted despite Beifang sighting",
                        "issuetype": {"name": "Verbesserung", "subtask": False},
                        "labels": ["tier-c"],
                        "status": {"name": "Erledigt"},
                        "customfield_10016": 1.0,
                        "issuelinks": [
                            {"type": {"name": "Beifang"}, "inwardIssue": {"key": "ATT-9123", "fields": {"issuetype": {"name": "Bug"}, "labels": ["review-beifang"]}}},
                        ],
                        "comment": {"comments": [{"body": "PO Review (2026-12-05, FixVersion V5.0.0): Clean acceptance."}]},
                    },
                },
                {
                    "key": "ATT-9104",
                    "fields": {
                        "summary": "Deferred field test with PO comment",
                        "issuetype": {"name": "Feature", "subtask": False},
                        "labels": ["tier-b"],
                        "status": {"name": "Final Review (Human)"},
                        "customfield_10016": 2.0,
                        "issuelinks": [],
                        "comment": {"comments": [{"body": "PO Review (2026-12-06): Deferred to Pixel 10 ride."}]},
                    },
                },
            ]

            non_accepted_po_issues = [
                {
                    "key": "ATT-9105",
                    "fields": {
                        "summary": "Outright rejected ticket",
                        "issuetype": {"name": "Feature", "subtask": False},
                        "labels": ["tier-b"],
                        "status": {"name": "Analysis"},
                        "issuelinks": [],
                        "comment": {"comments": [{"body": "PO Review (2026-12-06): n.i.O. Crash on resume."}]},
                    },
                },
            ]

            followup_issues = [
                {
                    "key": "ATT-9111",
                    "fields": {
                        "issuetype": {"name": "Bug"},
                        "labels": ["po-review-followup"],
                        "created": "2026-12-03T10:00:00.000+0100",
                    },
                },
                {
                    "key": "ATT-9112",
                    "fields": {
                        "issuetype": {"name": "Verbesserung"},
                        "labels": ["po-review-followup"],
                        "created": "2026-12-04T11:00:00.000+0100",
                    },
                },
            ]

            beifang_issues = [
                {
                    "key": "ATT-9121",
                    "fields": {
                        "issuetype": {"name": "Bug"},
                        "labels": ["review-beifang"],
                        "created": "2026-12-03T10:05:00.000+0100",
                    },
                },
                {
                    "key": "ATT-9122",
                    "fields": {
                        "issuetype": {"name": "Verbesserung"},
                        "labels": ["review-beifang"],
                        "created": "2026-12-04T11:05:00.000+0100",
                    },
                },
                {
                    "key": "ATT-9123",
                    "fields": {
                        "issuetype": {"name": "Bug"},
                        "labels": ["review-beifang"],
                        "created": "2026-12-05T09:00:00.000+0100",
                    },
                },
                {
                    "key": "ATT-9124",
                    "fields": {
                        "issuetype": {"name": "Feature"},
                        "labels": [],
                        "issuelinks": [
                            {"type": {"name": "Beifang"}, "outwardIssue": {"key": "ATT-9103"}},
                        ],
                        "created": "2026-12-05T12:00:00.000+0100",
                    },
                },
                # Reviewed parent ticket returned by issueLinkType = Beifang (has inwardIssue only, no review-beifang) -> must NOT count as Beifang!
                {
                    "key": "ATT-9103",
                    "fields": {
                        "issuetype": {"name": "Verbesserung"},
                        "labels": ["tier-c"],
                        "issuelinks": [
                            {"type": {"name": "Beifang"}, "inwardIssue": {"key": "ATT-9123"}},
                        ],
                        "created": "2026-12-02T08:00:00.000+0100",
                    },
                },
                # Out-of-window Beifang (prior week) -> must NOT be counted in KW49!
                {
                    "key": "ATT-9199",
                    "fields": {
                        "issuetype": {"name": "Bug"},
                        "labels": ["review-beifang"],
                        "created": "2026-11-29T18:00:00.000+0100",
                    },
                },
            ]

            def fake_paged_search(jql, fields, role="coordinator", config=None, max_total=5000):
                if "Final Review (Human)" in jql:
                    return tier_issues
                if "po-review-followup" in jql:
                    return followup_issues
                if "review-beifang" in jql:
                    return beifang_issues
                if "status != 'Erledigt'" in jql:
                    return non_accepted_po_issues
                return []

            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n20\t0\tapp/src/main/A.kt\n")
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git), \
                 patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", side_effect=fake_paged_search):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW49",
                    repo_root=tmp,
                    ref="HEAD",
                    baseline_path="/nonexistent/b.json",
                    process_metrics_path=pm_path,
                    po_sessions_path=po_sessions_path,
                    query_jira=True,
                )

            # Invariant Rule 3.1.4: Beifang MUST NOT pollute single-ticket acceptance buckets
            split = card["po_acceptance_split"]
            self.assertEqual(split["total_accepted"], 3)
            self.assertEqual(split["clean_accepted"], 1)
            self.assertEqual(split["accepted_with_refinement"], 1)
            self.assertEqual(split["accepted_with_bug_escape"], 1)

            # PO Review Yield (Follow-ups + Beifang + Rejections)
            y = card["po_review_yield"]
            self.assertEqual(y["direct_followups"]["total"], 2)
            self.assertEqual(y["direct_followups"]["bugs_count"], 1)
            self.assertEqual(y["direct_followups"]["bug_keys"], ["ATT-9111"])
            self.assertEqual(y["direct_followups"]["refinements_count"], 1)
            self.assertEqual(y["direct_followups"]["refinement_keys"], ["ATT-9112"])
            self.assertEqual(y["direct_followups"]["with_refinement_parents_count"], 1)
            self.assertEqual(y["direct_followups"]["with_po_bug_followup_parents_count"], 1)

            bf = y["beifang"]
            self.assertTrue(bf["excluded_from_single_ticket_escape_buckets"])
            self.assertEqual(bf["total"], 4)
            self.assertEqual(bf["bugs_count"], 2)
            self.assertEqual(bf["bug_keys"], ["ATT-9121", "ATT-9123"])
            self.assertEqual(bf["refinements_count"], 2)
            self.assertEqual(bf["refinement_keys"], ["ATT-9122", "ATT-9124"])
            self.assertEqual(bf["verbesserung_keys"], ["ATT-9122"])
            self.assertEqual(bf["feature_keys"], ["ATT-9124"])

            self.assertEqual(y["outright_rejections"]["count"], 1)
            self.assertEqual(y["outright_rejections"]["issue_keys"], ["ATT-9105"])
            self.assertEqual(y["total_yield_tickets"], 7)

            # Continuous per-ticket PO reviews alongside weekly PO session minutes
            cont = card["continuous_po_reviews"]
            self.assertEqual(cont["individually_reviewed_tickets_count"], 5)
            self.assertEqual(cont["accepted_with_po_comment_count"], 3)
            self.assertEqual(cont["non_accepted_with_po_comment_count"], 2)
            self.assertEqual(cont["weekly_session_minutes"], 35.0)

            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("Weekly PO Decision Session minutes (`po_sessions.jsonl`)", md)
            self.assertNotIn("| Measured human PO minutes |", md)
            self.assertIn("**PO Review Yield (Follow-Ups, Beifang & Rejections)**", md)
            self.assertIn("`ATT-9121`, `ATT-9123`", md)
            self.assertIn("`ATT-9122`, `ATT-9124`", md)
            self.assertIn("`ATT-9111`", md)
            self.assertIn("`ATT-9112`", md)
            self.assertIn("Outright Rejections=1 (`ATT-9105`)", md)
            self.assertIn("**PO Effort & Continuous Review Cadence Note**", md)
            self.assertIn("5 individually PO-reviewed/commented ticket(s) in-window (3 accepted, 2 deferred/rejected/in-flight)", md)

    def test_beifang_jql_fallback_on_missing_link_type_and_offline_cadence_note(self):
        import datetime as dt

        def fake_paged_search(jql, fields, role="coordinator", config=None, max_total=5000):
            if "issueLinkType = Beifang" in jql:
                raise RuntimeError("HTTP 400: Link type Beifang does not exist")
            if "labels = review-beifang" in jql:
                return [{"key": "ATT-9201", "fields": {"issuetype": {"name": "Bug"}, "labels": ["review-beifang"], "created": "2026-12-03T10:00:00.000+0100"}}]
            return []

        with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch("jira_util.paged_jql_search", side_effect=fake_paged_search):
            res = method_scorecard.collect_jira_metrics(dt.date(2026, 11, 30), dt.date(2026, 12, 6))

        self.assertEqual(res["po_review_yield"]["beifang"]["bug_keys"], ["ATT-9201"])
        self.assertEqual(res["po_review_yield"]["beifang"]["total"], 1)

        fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\ttools/a.py\n")
        with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
            offline_card = method_scorecard.compute_scorecard(
                iso_week="2026-KW49",
                repo_root="/nonexistent/repo",
                baseline_path="/nonexistent/b.json",
                process_metrics_path="/nonexistent/pm.jsonl",
                po_sessions_path="/nonexistent/po.jsonl",
                po_minutes_override=40.0,
                query_jira=False,
            )
        md_offline = method_scorecard.render_scorecard_markdown(offline_card)
        self.assertIn("Weekly PO Decision Session minutes (`po_sessions.jsonl`)", md_offline)
        self.assertIn("40.0 min", md_offline)
        self.assertIn("n/a (Jira query skipped)", md_offline)


class TestAtt10767Stage6ByReviewerModel(unittest.TestCase):
    """ATT-10767 AC 3: Stratify Stage 6 metrics by reviewer plan_model/model and render compact markdown."""

    def test_stage6_by_reviewer_model_stratification_and_markdown_rendering(self):
        import sprint_metrics

        self.assertEqual(method_scorecard.KNOWN_STAGE6_PLAN_MODEL_VENDORS.get("MODEL_PLACEHOLDER_M562"), "google")
        self.assertEqual(sprint_metrics.ACTIVE_PROCESS_VERSION, "aaa-v2")

        issues = [
            # M530 (Hydrogen High) - 1 evaluated, 0 bounced, Erledigt clean
            {
                "key": "ATT-2001",
                "fields": {
                    "issuetype": {"name": "Verbesserung", "subtask": False},
                    "labels": ["tier-c"],
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 1.0,
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-hydrogen-tiered-high "
                                    "author_vendor=google independent=false fallback=none "
                                    "conv_id=c-h1 plan_model=MODEL_PLACEHOLDER_M530]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            # M562 (Helium xhigh) - ticket 1: bounced once then PASS, Erledigt clean
            {
                "key": "ATT-2002",
                "fields": {
                    "issuetype": {"name": "Verbesserung", "subtask": False},
                    "labels": ["tier-b"],
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 2.0,
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-helium-tiered-xhigh "
                                    "author_vendor=google independent=false fallback=none "
                                    "conv_id=c-he1 plan_model=MODEL_PLACEHOLDER_M562]\n\n[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
                                )
                            },
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-helium-tiered-xhigh "
                                    "author_vendor=google independent=false fallback=none "
                                    "conv_id=c-he2 plan_model=MODEL_PLACEHOLDER_M562]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            },
                        ]
                    },
                },
            },
            # M562 (Helium xhigh) - ticket 2: no bounce, Erledigt with PO-caught Bug follow-up
            {
                "key": "ATT-2003",
                "fields": {
                    "issuetype": {"name": "Bug", "subtask": False},
                    "labels": ["tier-b"],
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 2.0,
                    "issuelinks": [
                        {
                            "type": {"name": "Follow-up"},
                            "inwardIssue": {
                                "key": "ATT-2099",
                                "fields": {"issuetype": {"name": "Bug"}, "labels": ["po-review-followup"]},
                            },
                        }
                    ],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-helium-tiered-xhigh "
                                    "author_vendor=google independent=false fallback=none "
                                    "conv_id=c-he3 plan_model=MODEL_PLACEHOLDER_M562]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            # M532 (Neon High) - 1 evaluated, 1 bounced, Final Review (Human) (not yet accepted)
            {
                "key": "ATT-2004",
                "fields": {
                    "issuetype": {"name": "Feature", "subtask": False},
                    "labels": ["tier-b"],
                    "status": {"name": "Final Review (Human)"},
                    "customfield_10016": 3.0,
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high "
                                    "author_vendor=google independent=false fallback=none "
                                    "conv_id=c-n1 plan_model=MODEL_PLACEHOLDER_M532]\n\n[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
                                )
                            },
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high "
                                    "author_vendor=google independent=false fallback=none "
                                    "conv_id=c-n2 plan_model=MODEL_PLACEHOLDER_M532]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            },
                        ]
                    },
                },
            },
            # M405 (Claude Sonnet) - 1 evaluated, 0 bounced, Erledigt clean
            {
                "key": "ATT-2005",
                "fields": {
                    "issuetype": {"name": "Bug", "subtask": False},
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 3.0,
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=anthropic model=claude-sonnet-5-5-high "
                                    "author_vendor=google independent=true fallback=none "
                                    "conv_id=c-c1 plan_model=MODEL_PLACEHOLDER_M405]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            }
                        ]
                    },
                },
            },
            # M402 (Claude Opus) - 1 evaluated, 1 bounced, Erledigt clean
            {
                "key": "ATT-2006",
                "fields": {
                    "issuetype": {"name": "Bug", "subtask": False},
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 5.0,
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=anthropic model=claude-opus-5-5-high "
                                    "author_vendor=google independent=true fallback=none "
                                    "conv_id=c-c2 plan_model=MODEL_PLACEHOLDER_M402]\n\n[FINAL REVIEW (AGENT) — BOUNCE 1/5]"
                                )
                            },
                            {
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=anthropic model=claude-opus-5-5-high "
                                    "author_vendor=google independent=true fallback=none "
                                    "conv_id=c-c2 plan_model=MODEL_PLACEHOLDER_M402]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                )
                            },
                        ]
                    },
                },
            },
        ]

        prov = method_scorecard.compute_independent_stage6_metrics(issues)
        by_model = prov["stage6_by_reviewer_model"]
        self.assertEqual(
            by_model["MODEL_PLACEHOLDER_M530"],
            {
                "evaluated_tickets": 1,
                "bounced_tickets": 0,
                "bounce_rate_percent": 0.0,
                "accepted_clean": 1,
                "accepted_with_bug_escape": 0,
                "accepted_with_refinement": 0,
                "accepted_total": 1,
            },
        )
        self.assertEqual(
            by_model["MODEL_PLACEHOLDER_M562"],
            {
                "evaluated_tickets": 2,
                "bounced_tickets": 1,
                "bounce_rate_percent": 50.0,
                "accepted_clean": 1,
                "accepted_with_bug_escape": 1,
                "accepted_with_refinement": 0,
                "accepted_total": 2,
            },
        )
        self.assertEqual(
            by_model["MODEL_PLACEHOLDER_M532"],
            {
                "evaluated_tickets": 1,
                "bounced_tickets": 1,
                "bounce_rate_percent": 100.0,
                "accepted_clean": 0,
                "accepted_with_bug_escape": 0,
                "accepted_with_refinement": 0,
                "accepted_total": 0,
            },
        )
        self.assertEqual(by_model["MODEL_PLACEHOLDER_M405"]["evaluated_tickets"], 1)
        self.assertEqual(by_model["MODEL_PLACEHOLDER_M405"]["bounce_rate_percent"], 0.0)
        self.assertEqual(by_model["MODEL_PLACEHOLDER_M405"]["accepted_clean"], 1)
        self.assertEqual(by_model["MODEL_PLACEHOLDER_M402"]["evaluated_tickets"], 1)
        self.assertEqual(by_model["MODEL_PLACEHOLDER_M402"]["bounced_tickets"], 1)
        self.assertEqual(by_model["MODEL_PLACEHOLDER_M402"]["bounce_rate_percent"], 100.0)
        self.assertEqual(by_model["MODEL_PLACEHOLDER_M402"]["accepted_clean"], 1)

        fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\ttools/a.py\n")
        followup_bug = {
            "key": "ATT-2099",
            "fields": {"issuetype": {"name": "Bug"}, "labels": ["po-review-followup"]},
        }
        with patch("method_scorecard.collect_git_metrics", return_value=fake_git), \
             patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch("jira_util.paged_jql_search", side_effect=[[], [], issues, [followup_bug], [], []]):
            card = method_scorecard.compute_scorecard(
                iso_week="2026-KW52",
                repo_root="/nonexistent/repo",
                query_jira=True,
                baseline_path="/nonexistent/baseline.json",
                process_metrics_path="/nonexistent/pm.jsonl",
                po_sessions_path="/nonexistent/po.jsonl",
            )
        self.assertEqual(card["process_version"], "aaa-v2")
        self.assertIn("MODEL_PLACEHOLDER_M562", card["stage6_by_reviewer_model"])
        self.assertEqual(card["stage_6_cold_review"]["by_reviewer_model"], card["stage6_by_reviewer_model"])

        md = method_scorecard.render_scorecard_markdown(card)
        self.assertIn("stage6_by_reviewer_model", md)
        self.assertIn("`MODEL_PLACEHOLDER_M530` | 1 | 0 | 0.0% | 1 | 0", md)
        self.assertIn("`MODEL_PLACEHOLDER_M562` | 2 | 1 | 50.0% | 1 | 1", md)
        self.assertIn("`MODEL_PLACEHOLDER_M532` | 1 | 1 | 100.0% | 0 | 0", md)
        self.assertIn("`MODEL_PLACEHOLDER_M405` | 1 | 0 | 0.0% | 1 | 0", md)
        self.assertIn("`MODEL_PLACEHOLDER_M402` | 1 | 1 | 100.0% | 1 | 0", md)


class TestAtt10789DualProbeScorecardVerification(unittest.TestCase):
    """ATT-10789 (REQ-PRO-178.3): Verify both Sonnet (M405) and Opus (M402) outage probes and isolate legacy single-probe rows."""

    @tst("TST-PRO-178.3")
    def test_dual_probe_agentapi_verification_and_legacy_single_probe_distinction(self):
        issues = [
            # 1. Valid dual-probe row (M405 + M402, 0 planner steps)
            {
                "key": "ATT-3001",
                "fields": {
                    "issuetype": {"name": "Bug", "subtask": False},
                    "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "comment": {
                        "comments": [
                            {
                                "created": "2026-12-25T09:05:00Z",
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_upstream_outage "
                                    "quota_probe=sonnet=0steps;opus=0steps "
                                    "sonnet_probe_conv_id=s4050001-0000-0000-0000-000000000001 "
                                    "opus_probe_conv_id=o4020001-0000-0000-0000-000000000002 "
                                    "probe_ts=2026-12-25T09:00:00Z conv_id=c-n1 plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                ),
                            }
                        ]
                    },
                },
            },
            # 2. Failed dual-probe row (Opus probe ran 3 steps & resolved to M532)
            {
                "key": "ATT-3002",
                "fields": {
                    "issuetype": {"name": "Bug", "subtask": False},
                    "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "comment": {
                        "comments": [
                            {
                                "created": "2026-12-25T09:10:00Z",
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_upstream_outage "
                                    "quota_probe=sonnet=0steps;opus=3steps "
                                    "sonnet_probe_conv_id=s4050002-0000-0000-0000-000000000003 "
                                    "opus_probe_conv_id=o402bad1-0000-0000-0000-000000000004 "
                                    "probe_ts=2026-12-25T09:05:00Z conv_id=c-n2 plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                ),
                            }
                        ]
                    },
                },
            },
            # 3. Historical pre-cutoff single-probe legacy row (no opus_probe_conv_id) -> distinguished cleanly without crash
            {
                "key": "ATT-3003",
                "fields": {
                    "issuetype": {"name": "Bug", "subtask": False},
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "comment": {
                        "comments": [
                            {
                                "created": "2026-12-16T09:10:00Z",
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                                    "independent=false fallback=anthropic_upstream_outage "
                                    "quota_probe=sonnet=0steps "
                                    "probe_conv_id=a057f1f4-0000-0000-0000-000000000005 "
                                    "probe_ts=2026-12-16T09:05:00Z conv_id=c-n3 plan_model=MODEL_PLACEHOLDER_M532]\n\n"
                                    "[FINAL REVIEW (AGENT) — PASS]"
                                ),
                            }
                        ]
                    },
                },
            },
        ]
        meta_map = {
            "s4050001-0000-0000-0000-000000000001": {"plan_model": "MODEL_PLACEHOLDER_M405", "planner_steps": 0},
            "o4020001-0000-0000-0000-000000000002": {"plan_model": "MODEL_PLACEHOLDER_M402", "planner_steps": 0},
            "s4050002-0000-0000-0000-000000000003": {"plan_model": "MODEL_PLACEHOLDER_M405", "planner_steps": 0},
            "o402bad1-0000-0000-0000-000000000004": {"plan_model": "MODEL_PLACEHOLDER_M532", "planner_steps": 3},
        }
        prov = method_scorecard.compute_independent_stage6_metrics(
            issues,
            probe_metadata_resolver=lambda cid: meta_map.get(cid, {}),
        )
        self.assertEqual(prov["dual_probe_rows_count"], 2)
        self.assertEqual(prov["dual_probe_verified_count"], 1)
        self.assertEqual(prov["single_probe_legacy_count"], 1)
        self.assertEqual(prov["dual_probe_verification_failure_count"], 1)
        self.assertEqual(prov["dual_probe_verification_failures"][0]["ticket"], "ATT-3002")
        self.assertIn("plan_model=MODEL_PLACEHOLDER_M532!=MODEL_PLACEHOLDER_M402", prov["dual_probe_verification_failures"][0]["reason"])
        self.assertIn("planner_steps=3!=0", prov["dual_probe_verification_failures"][0]["reason"])

        fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\ttools/jira_util.py\n")
        with patch("method_scorecard.collect_git_metrics", return_value=fake_git), \
             patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
             patch("jira_util.paged_jql_search", side_effect=[[], [], issues, []]), \
             patch("jira_util.resolve_agentapi_conversation_provenance", side_effect=lambda cid: meta_map.get(cid, {})):
            card = method_scorecard.compute_scorecard(
                iso_week="2026-KW52",
                repo_root="/nonexistent/repo",
                query_jira=True,
                baseline_path="/nonexistent/baseline.json",
                process_metrics_path="/nonexistent/pm.jsonl",
                po_sessions_path="/nonexistent/po.jsonl",
                post_hoc_rereview_queue_path="/nonexistent/queue.md",
            )
        md = method_scorecard.render_scorecard_markdown(card)
        self.assertIn("`dual_probes`: 1/2 (`legacy_single`: 1)", md)
        self.assertIn("Stage 6 Dual-Probe Verification Failure", md)
        self.assertIn("`ATT-3002`", md)

        # 4. Bounce 1/5 regressions: partial Opus {} or planner_steps=None -> unverified_offline (NOT verified); identical Sonnet==Opus offline -> failed
        edge_issues = [
            {
                "key": "ATT-3004",
                "fields": {
                    "issuetype": {"name": "Bug", "subtask": False}, "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "comment": {"comments": [{"created": "2026-12-25T09:05:00Z", "body": (
                        "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                        "independent=false fallback=anthropic_upstream_outage "
                        "sonnet_probe_conv_id=s405part-0000-0000-0000-000000000001 "
                        "opus_probe_conv_id=o402miss-0000-0000-0000-000000000002 "
                        "probe_ts=2026-12-25T09:00:00Z conv_id=c-n4 plan_model=MODEL_PLACEHOLDER_M532]\n\n[FINAL REVIEW (AGENT) — PASS]"
                    )}]},
                },
            },
            {
                "key": "ATT-3005",
                "fields": {
                    "issuetype": {"name": "Bug", "subtask": False}, "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "comment": {"comments": [{"created": "2026-12-25T09:06:00Z", "body": (
                        "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                        "independent=false fallback=anthropic_upstream_outage "
                        "sonnet_probe_conv_id=s405nostep-0000-0000-0000-000000000001 "
                        "opus_probe_conv_id=o402nostep-0000-0000-0000-000000000002 "
                        "probe_ts=2026-12-25T09:00:00Z conv_id=c-n5 plan_model=MODEL_PLACEHOLDER_M532]\n\n[FINAL REVIEW (AGENT) — PASS]"
                    )}]},
                },
            },
            {
                "key": "ATT-3006",
                "fields": {
                    "issuetype": {"name": "Bug", "subtask": False}, "labels": ["tier-a"],
                    "status": {"name": "Final Review (Human)"},
                    "comment": {"comments": [{"created": "2026-12-25T09:07:00Z", "body": (
                        "[STAGE6-PROVENANCE vendor=google model=gemini-4-neon-high author_vendor=google "
                        "independent=false fallback=anthropic_upstream_outage "
                        "sonnet_probe_conv_id=same0001-0000-0000-0000-000000000001 "
                        "opus_probe_conv_id=same0001-0000-0000-0000-000000000001 "
                        "probe_ts=2026-12-25T09:00:00Z conv_id=c-n6 plan_model=MODEL_PLACEHOLDER_M532]\n\n[FINAL REVIEW (AGENT) — PASS]"
                    )}]},
                },
            },
        ]
        edge_meta = {
            "s405part-0000-0000-0000-000000000001": {"plan_model": "MODEL_PLACEHOLDER_M405", "planner_steps": 0},
            "s405nostep-0000-0000-0000-000000000001": {"plan_model": "MODEL_PLACEHOLDER_M405", "planner_steps": None},
            "o402nostep-0000-0000-0000-000000000002": {"plan_model": "MODEL_PLACEHOLDER_M402", "planner_steps": None},
        }
        edge_prov = method_scorecard.compute_independent_stage6_metrics(
            edge_issues, probe_metadata_resolver=lambda cid: edge_meta.get(cid, {}),
        )
        self.assertEqual(edge_prov["dual_probe_rows_count"], 3)
        self.assertEqual(edge_prov["dual_probe_verified_count"], 0)
        self.assertEqual(edge_prov["dual_probe_verification_failure_count"], 1)
        self.assertEqual(edge_prov["dual_probe_verification_failures"][0]["ticket"], "ATT-3006")

    def test_c51_09_scorecard_persists_population_query_and_consumes_android_python_breakdown(self):
        """ATT-10799 / C51-09: Scorecard persists explicit population_query & window definitions and surfaces Android vs Python breakdown."""
        with tempfile.TemporaryDirectory() as tmp:
            ev_dir = os.path.join(tmp, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            with open(os.path.join(ev_dir, "weekly_2026_KW51.json"), "w", encoding="utf-8") as f:
                json.dump({
                    "target": "weekly_2026_KW51",
                    "overall_result": "PASS",
                    "unit_tests": {"total": 12146, "passed": 12146, "failures": 0, "errors": 0, "skipped": 0},
                    "android_tests": {"total": 11085, "passed": 11085, "failures": 0, "errors": 0, "skipped": 0},
                    "python_tests": {"total": 1061, "passed": 1061, "failures": 0, "errors": 0, "skipped": 0},
                    "coverage": {"global": {"line_percent": 90.92, "branch_percent": 71.6}},
                }, f)

            tier_a_issue = {
                "key": "ATT-9001",
                "fields": {
                    "issuetype": {"name": "Feature", "subtask": False},
                    "labels": ["tier-a"],
                    "status": {"name": "Erledigt"},
                    "customfield_10016": 3.0,
                    "issuelinks": [],
                    "comment": {
                        "comments": [
                            {
                                "created": "2026-12-18T10:00:00Z",
                                "body": (
                                    "[STAGE6-PROVENANCE vendor=anthropic model=claude-sonnet-5-5-high "
                                    "author_vendor=google independent=true fallback=none "
                                    "conv_id=c-1 plan_model=MODEL_PLACEHOLDER_M405]\n\n[FINAL REVIEW (AGENT) — PASS]"
                                ),
                            }
                        ]
                    },
                },
            }

            def _fake_jql(jql, fields_arg, role="coordinator", config=None):
                if "Final Review (Human)" in jql:
                    return [tier_a_issue]
                return []

            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\tapp/src/main/A.kt\n")
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git), \
                 patch("jira_util.get_config", return_value={}), \
                 patch("jira_util.paged_jql_search", side_effect=_fake_jql):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW51",
                    repo_root=tmp,
                    query_jira=True,
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path="/nonexistent/pm.jsonl",
                    po_sessions_path="/nonexistent/po.jsonl",
                    flake_register_path="/nonexistent/flake.jsonl",
                    post_hoc_rereview_queue_path="/nonexistent/queue.md",
                )

            pop_q = card.get("population_query") or {}
            self.assertEqual(pop_q["iso_week"], "2026-KW51")
            self.assertEqual(pop_q["window_start"], "2026-12-14")
            self.assertEqual(pop_q["window_end"], "2026-12-20")
            self.assertEqual(pop_q["window_end_exclusive"], "2026-12-21")
            self.assertEqual(pop_q["snapshot_timestamp_field"], "recorded_at")
            s6_pq = pop_q["independent_stage6_rate"]
            self.assertIn("Final Review (Human)", s6_pq["population_query"])
            self.assertIn("2026-12-14", s6_pq["population_query"])
            self.assertIn("2026-12-21", s6_pq["population_query"])
            self.assertEqual(s6_pq["window_semantics"], "updated_in_iso_week_point_in_time_snapshot")
            self.assertEqual(card["stage_6_cold_review"]["population_query"], s6_pq)
            self.assertIn("population_definition", card["stage_6_cold_review"]["provenance"])

            wte = card["weekly_test_evidence"]
            self.assertEqual(wte["total_tests"], 12146)
            self.assertEqual(wte["android_total_tests"], 11085)
            self.assertEqual(wte["python_total_tests"], 1061)
            self.assertTrue(wte["unit_tests_is_combined"])

            # Idempotency check across distinct recorded_at timestamps
            out_jsonl = os.path.join(tmp, "method_scorecard.jsonl")
            card["recorded_at"] = "2026-12-20T14:06:00+00:00"
            method_scorecard.persist_scorecard_jsonl(card, out_jsonl)
            card2 = json.loads(json.dumps(card))
            card2["recorded_at"] = "2026-12-20T18:00:00+00:00"
            method_scorecard.persist_scorecard_jsonl(card2, out_jsonl)
            with open(out_jsonl, "r", encoding="utf-8") as f:
                rows = [json.loads(line) for line in f if line.strip()]
            self.assertEqual(len(rows), 1)
            self.assertEqual(rows[0]["recorded_at"], "2026-12-20T14:06:00+00:00")

            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("KPI Population & Snapshot (`population_query`)", md)
            self.assertIn("11,085 Android + 1,061 Python", md)


class TestAtt10279BerlinDstAndVendorImport(unittest.TestCase):
    """ATT-10279 / TST-PRO-181.4: Europe/Berlin CET/CEST DST bounds, corrupt JSONL warn/skip & single-source vendor import."""

    @tst("TST-PRO-181.4")
    def test_collect_git_metrics_uses_europe_berlin_cet_and_cest_offsets_with_timeout(self):
        import datetime as dt
        captured = []

        def fake_check_output(cmd, **kwargs):
            captured.append((cmd, kwargs))
            return ""

        with patch("method_scorecard.subprocess.check_output", side_effect=fake_check_output):
            # Winter week (CET = +01:00)
            method_scorecard.collect_git_metrics("/tmp", "HEAD", dt.date(2026, 1, 12), dt.date(2026, 1, 18))
            # Summer week (CEST = +02:00)
            method_scorecard.collect_git_metrics("/tmp", "HEAD", dt.date(2026, 7, 6), dt.date(2026, 7, 12))

        winter_cmd, winter_kw = captured[0]
        summer_cmd, summer_kw = captured[1]
        self.assertIn("--since=2026-01-12T00:00:00+01:00", winter_cmd)
        self.assertIn("--until=2026-01-18T23:59:59+01:00", winter_cmd)
        self.assertGreater(winter_kw.get("timeout", 0), 0)
        self.assertIn("--since=2026-07-06T00:00:00+02:00", summer_cmd)
        self.assertIn("--until=2026-07-12T23:59:59+02:00", summer_cmd)
        self.assertGreater(summer_kw.get("timeout", 0), 0)

    @tst("TST-PRO-181.4")
    def test_aggregate_process_metrics_warns_and_skips_corrupt_jsonl_lines(self):
        import datetime as dt
        import io
        with tempfile.TemporaryDirectory() as tmpdir:
            p = os.path.join(tmpdir, "process_metrics.jsonl")
            valid_rec = {
                "sprint_name": "2026-12-25_01_Früh",
                "process_version": "aaa-v2",
                "throughput": {"completed_tickets": 4, "completed_story_points": 9.0},
                "quality_gates": {},
            }
            with open(p, "w", encoding="utf-8") as fh:
                fh.write(json.dumps(valid_rec) + "\n{broken-json-line\n")
            stderr_buf = io.StringIO()
            with patch("sys.stderr", stderr_buf):
                agg = method_scorecard.aggregate_process_metrics(p, dt.date(2026, 12, 21), dt.date(2026, 12, 27))
            self.assertEqual(agg["schichten_completed"], 1)
            self.assertIn("Warning: Skipping malformed JSONL line 2", stderr_buf.getvalue())

    @tst("TST-PRO-181.4")
    def test_known_stage6_plan_model_vendors_single_source_across_import_paths(self):
        import jira_util as ju_direct
        from tools import method_scorecard as ms_pkg

        self.assertIs(method_scorecard.KNOWN_STAGE6_PLAN_MODEL_VENDORS, ju_direct.KNOWN_STAGE6_PLAN_MODEL_VENDORS)
        self.assertEqual(ms_pkg.KNOWN_STAGE6_PLAN_MODEL_VENDORS, ju_direct.KNOWN_STAGE6_PLAN_MODEL_VENDORS)
        self.assertEqual(method_scorecard.KNOWN_STAGE6_PLAN_MODEL_VENDORS.get("MODEL_PLACEHOLDER_M402"), "anthropic")

    @tst("TST-PRO-188.4")
    def test_live_repo_ratchet_and_flake_register_integration_retained(self):
        """ATT-10282: Confirm live REPO_ROOT ratchet summary and flake register remain exercised directly."""
        ratchet = method_scorecard.summarize_verified_tst_ratchet(repo_root=REPO_ROOT)
        self.assertIn("live_legacy_count", ratchet)
        self.assertGreaterEqual(ratchet["live_legacy_count"], 0)
        self.assertIn("ratchet_file_legacy_count", ratchet)
        flakes = method_scorecard.summarize_flake_register(
            method_scorecard.DEFAULT_FLAKE_REGISTER_JSONL,
            iso_week="2026-KW49",
        )
        self.assertGreaterEqual(flakes["total_events"], 1)

    @tst("TST-PRO-190.1")
    def test_scorecard_async_first_po_oversight_suppresses_not_performed_deviation(self):
        """TST-PRO-190.1 / ATT-10665: Async PO acceptances (>=1 with PO comment) resolve ASYNC_ACTIVE with zero deviations."""
        import datetime as dt

        with tempfile.TemporaryDirectory() as tmp:
            po_path = os.path.join(tmp, "po_sessions.jsonl")
            with open(po_path, "w", encoding="utf-8") as fh:
                fh.write(json.dumps({"iso_week": "2026-KW51", "status": "NOT_PERFORMED", "deviation": "PO session not performed"}) + "\n")
            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\tapp/src/main/A.kt\n")
            fake_jira = {
                "process_escape_bugs_count": 0, "process_escape_bug_keys": [],
                "escaped_regressions_count": 0, "escaped_regression_bug_keys": [], "escaped_regression_source_keys": [],
                "total_process_escapes_count": 0, "field_escape_bugs_count": 0, "field_escape_bug_keys": [],
                "po_review_bug_followup_parent_keys": [], "po_review_bug_followup_bug_keys": [],
                "tiers": {t: {"tickets": 0, "story_points": 0.0} for t in ("tier-a", "tier-b", "tier-c", "unclassified")},
                "tier_cohort_breakdown": None, "tier_status_breakdown": None,
                "independent_stage6_rate": None, "stage_6_provenance": None, "stage6_by_reviewer_model": None,
                "po_acceptance_split": {"total_accepted": 2, "clean_accepted": 2, "accepted_with_refinement": 0, "accepted_with_bug_escape": 0, "with_po_comment": 2, "po_comment_coverage_percent": 100.0},
                "po_review_yield": None,
                "continuous_po_reviews": {
                    "individually_reviewed_tickets_count": 2,
                    "individually_reviewed_ticket_keys": ["ATT-1", "ATT-2"],
                    "accepted_with_po_comment_count": 2,
                    "non_accepted_with_po_comment_count": 0,
                },
            }
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git), \
                 patch("method_scorecard.collect_jira_metrics", return_value=fake_jira):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW51", repo_root=tmp, po_sessions_path=po_path,
                    process_metrics_path=os.path.join(tmp, "none.jsonl"), query_jira=True,
                    today=dt.date(2026, 12, 22),
                )
            self.assertEqual(card["po_session_status"], "ASYNC_ACTIVE")
            self.assertEqual(card["open_po_deviations"], [])
            self.assertTrue(card["continuous_po_reviews"]["sup10_oversight_active"])
            self.assertEqual(card["continuous_po_reviews"]["sup10_oversight_mode"], "ASYNC_ACTIVE")
            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("ASYNC_ACTIVE", md)
            self.assertNotIn("OPEN DEVIATION", md)

    @tst("TST-PRO-190.2")
    def test_scorecard_po_away_planned_absence_suppresses_deviation_and_renders_truthfully(self):
        """TST-PRO-190.2 / ATT-10665: Active PO_AWAY window reports PLANNED_ABSENCE with zero deviation warnings."""
        import datetime as dt
        import po_weekly_session

        with tempfile.TemporaryDirectory() as tmp:
            po_path = os.path.join(tmp, "po_sessions.jsonl")
            po_weekly_session.set_po_away_window("2026-12-28", "2027-01-10", note="Vacation", po_sessions_path=po_path)
            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\tapp/src/main/A.kt\n")
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW53", repo_root=tmp, po_sessions_path=po_path,
                    process_metrics_path=os.path.join(tmp, "none.jsonl"), query_jira=False,
                    today=dt.date(2026, 12, 30),
                )
            self.assertEqual(card["po_session_status"], "PLANNED_ABSENCE")
            self.assertEqual(card["open_po_deviations"], [])
            self.assertEqual(card["continuous_po_reviews"]["sup10_oversight_mode"], "PLANNED_ABSENCE")
            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("PLANNED_ABSENCE", md)
            self.assertNotIn("OPEN DEVIATION", md)

    @tst("TST-PRO-197.1", "TST-PRO-197.2")
    def test_aggregate_process_metrics_merges_post_cutover_cache_to_21_schichten(self):
        """TST-PRO-197.1/.2 / ATT-11007: Merges 13 process_metrics.jsonl + 8 cached shifts to 21/21 Schichten & MAN.3.BP8 timebox stats."""
        import datetime as dt
        import sprint_metrics as sm

        slots = [
            ("01_Früh", "14:15:00Z", 10.0),
            ("02_Spät", "21:50:00Z", 7.0),
            ("03_Nacht", "04:15:00Z", 7.0),
        ]
        all_shifts = []
        base_day = dt.date(2026, 12, 21)
        for day_offset in range(7):
            d = base_day + dt.timedelta(days=day_offset)
            for slot_name, utc_t, _wh in slots:
                rec_day = d + dt.timedelta(days=1) if slot_name == "03_Nacht" else d
                all_shifts.append((f"{d.isoformat()}_{slot_name}", f"{rec_day.isoformat()}T{utc_t}"))
        self.assertEqual(len(all_shifts), 21)

        with tempfile.TemporaryDirectory() as tmp:
            pm_path = os.path.join(tmp, "process_metrics.jsonl")
            cache_path = os.path.join(tmp, "schicht_metrics_cache.jsonl")
            # First 13 shifts in process_metrics.jsonl (pre-cutover)
            with open(pm_path, "w", encoding="utf-8") as fh:
                for idx, (sname, ts) in enumerate(all_shifts[:13], start=590):
                    row = {
                        "process_version": "aaa-v2",
                        "sprint_id": idx,
                        "sprint_name": sname,
                        "recorded_at": ts,
                        "throughput": {"completed_tickets": 5, "completed_story_points": 10.0},
                        "quality_gates": {"gates": {}},
                        "schedule_timebox": sm.evaluate_schicht_timebox(sname, recorded_at=ts),
                    }
                    fh.write(json.dumps(row) + "\n")
            # Duplicate of 13th shift + remaining 8 post-cutover shifts in host-local cache
            with open(cache_path, "w", encoding="utf-8") as cf:
                dup_rec = sm.build_lightweight_schicht_metrics_record(
                    schicht_name=all_shifts[12][0], delivered=["ATT-DUP"], delivered_sp="99.0", recorded_at=all_shifts[12][1],
                )
                cf.write(json.dumps(dup_rec) + "\n")
                for sname, ts in all_shifts[13:]:
                    rec = sm.build_lightweight_schicht_metrics_record(
                        schicht_name=sname, delivered=["ATT-1", "ATT-2", "ATT-3"], delivered_sp="6.0", recorded_at=ts,
                    )
                    cf.write(json.dumps(rec) + "\n")

            # Without cache_path -> only 13 shifts (temp-dir isolation verified)
            agg_only_pm = method_scorecard.aggregate_process_metrics(pm_path, dt.date(2026, 12, 21), dt.date(2026, 12, 27))
            self.assertEqual(agg_only_pm["schichten_completed"], 13)
            self.assertEqual(agg_only_pm["cache_merged_schichten"], 0)

            # With cache_path -> all 21 shifts, duplicate ignored, MAN.3.BP8 timebox counted
            agg_full = method_scorecard.aggregate_process_metrics(
                pm_path, dt.date(2026, 12, 21), dt.date(2026, 12, 27), cache_path=cache_path,
            )
            self.assertEqual(agg_full["schichten_completed"], 21)
            self.assertEqual(agg_full["cache_merged_schichten"], 8)
            self.assertEqual(agg_full["throughput"]["completed_tickets"], 13 * 5 + 8 * 3)
            self.assertEqual(agg_full["throughput"]["completed_story_points"], 13 * 10.0 + 8 * 6.0)
            self.assertEqual(agg_full["throughput"]["estimated_schicht_wall_hours_total"], 168.0)
            self.assertEqual(agg_full["timebox_summary"]["evaluated_schichten"], 21)
            self.assertEqual(agg_full["timebox_summary"]["deviations"], 7)  # all 7 02_Spät at +50m
            self.assertEqual(agg_full["timebox_summary"]["within_timebox"], 14)


class TestATT11006WeeklyVerdictFailPreservation(unittest.TestCase):
    """ATT-11006 (C52-02 / TST-PRO-199.1-.2): Preserve FAIL over PASS (reconciled) on raw FAIL, lint, instrumented, and critical-floor failures."""

    def _write_weekly(self, tmp, iso_week, payload):
        ev_dir = os.path.join(tmp, "docs", "engineering", "test_evidence")
        os.makedirs(ev_dir, exist_ok=True)
        path = os.path.join(ev_dir, f"weekly_{iso_week.replace('-', '_')}.json")
        with open(path, "w", encoding="utf-8") as fh:
            json.dump(payload, fh)
        return path

    @tst("TST-PRO-199.1")
    def test_raw_fail_and_non_unit_failures_never_downgraded_to_pass_reconciled(self):
        """TST-PRO-199.1 / ATT-11006: raw FAIL, lint_status=FAIL/lint_errors>0, instrumented failures, and critical_floors_status=FAIL all force FAIL."""
        with tempfile.TemporaryDirectory() as tmp:
            # 1. raw_verdict == FAIL with first_run_failures > 0 and single_full_green_run == False -> stays FAIL
            self._write_weekly(tmp, "2026-KW52", {
                "target": "weekly_2026_KW52",
                "overall_result": "FAIL",
                "unit_tests": {"total": 12923, "passed": 12923, "failures": 0, "errors": 0},
                "rerun_provenance": {
                    "had_first_run_failures": True,
                    "first_run_failures": 1,
                    "single_full_green_run": False,
                },
            })
            wte_raw = method_scorecard.summarize_weekly_test_evidence("2026-KW52", repo_root=tmp)
            self.assertEqual(wte_raw["overall_result"], method_scorecard.WEEKLY_VERDICT_FAIL)
            self.assertFalse(wte_raw["is_reconciled"])

            # 2a. top-level lint_status == FAIL with passing unit tests and raw PASS -> FAIL
            self._write_weekly(tmp, "2026-KW51", {
                "target": "weekly_2026_KW51",
                "overall_result": "PASS",
                "unit_tests": {"total": 500, "passed": 500, "failures": 0, "errors": 0},
                "lint_status": "FAIL",
                "lint_errors": 3,
                "rerun_provenance": {"had_first_run_failures": True, "first_run_failures": 2},
            })
            wte_lint = method_scorecard.summarize_weekly_test_evidence("2026-KW51", repo_root=tmp)
            self.assertEqual(wte_lint["overall_result"], method_scorecard.WEEKLY_VERDICT_FAIL)
            self.assertFalse(wte_lint["is_reconciled"])
            self.assertEqual(wte_lint["lint_status"], "FAIL")
            self.assertEqual(wte_lint["lint_errors"], 3)

            # 2b. nested lint.lint_errors > 0 even when lint_status omitted -> FAIL
            self._write_weekly(tmp, "2026-KW50", {
                "target": "weekly_2026_KW50",
                "overall_result": "PASS",
                "unit_tests": {"total": 500, "passed": 500, "failures": 0, "errors": 0},
                "lint": {"lint_errors": 1},
            })
            wte_lint_nested = method_scorecard.summarize_weekly_test_evidence("2026-KW50", repo_root=tmp)
            self.assertEqual(wte_lint_nested["overall_result"], method_scorecard.WEEKLY_VERDICT_FAIL)
            self.assertEqual(wte_lint_nested["lint_errors"], 1)

            # 3a. instrumented androidTest failures > 0 -> FAIL
            self._write_weekly(tmp, "2026-KW49", {
                "target": "weekly_2026_KW49",
                "overall_result": "PASS (reconciled)",
                "unit_tests": {"total": 500, "passed": 500, "failures": 0, "errors": 0},
                "instrumented_tests": {"total": 18, "passed": 17, "failures": 1, "errors": 0},
                "rerun_provenance": {"had_first_run_failures": True, "first_run_failures": 1},
            })
            wte_inst = method_scorecard.summarize_weekly_test_evidence("2026-KW49", repo_root=tmp)
            self.assertEqual(wte_inst["overall_result"], method_scorecard.WEEKLY_VERDICT_FAIL)
            self.assertFalse(wte_inst["is_reconciled"])
            self.assertEqual(wte_inst["instrumented_failures"], 1)

            # 3b. connected_android_test_summary passed=False (auto_gate shape) -> FAIL
            self._write_weekly(tmp, "2026-KW48", {
                "target": "weekly_2026_KW48",
                "overall_result": "PASS",
                "unit_tests": {"total": 500, "passed": 500, "failures": 0, "errors": 0},
                "connected_android_test_summary": {"passed": False, "ran": 18, "failures": 1, "errors": 0},
            })
            wte_conn = method_scorecard.summarize_weekly_test_evidence("2026-KW48", repo_root=tmp)
            self.assertEqual(wte_conn["overall_result"], method_scorecard.WEEKLY_VERDICT_FAIL)
            self.assertEqual(wte_conn["instrumented_failures"], 1)
            self.assertEqual(wte_conn["instrumented_status"], "FAIL")

            # 3c. flat instrumented_errors combined with flat failures (Bounce 1 Finding #1) -> FAIL with full count
            self._write_weekly(tmp, "2026-KW46", {
                "target": "weekly_2026_KW46",
                "overall_result": "PASS",
                "unit_tests": {"total": 500, "passed": 500, "failures": 0, "errors": 0},
                "instrumented_failures": 1,
                "instrumented_errors": 2,
            })
            wte_flat_err = method_scorecard.summarize_weekly_test_evidence("2026-KW46", repo_root=tmp)
            self.assertEqual(wte_flat_err["overall_result"], method_scorecard.WEEKLY_VERDICT_FAIL)
            self.assertEqual(wte_flat_err["instrumented_failures"], 3)
            self.assertEqual(wte_flat_err["instrumented_status"], "FAIL")

            # 3d. string-encoded total/passed counts ("18"/"17") -> FAIL with count=1 (Bounce 1 Finding #2)
            self._write_weekly(tmp, "2026-KW45", {
                "target": "weekly_2026_KW45",
                "overall_result": "PASS",
                "unit_tests": {"total": 500, "passed": 500, "failures": 0, "errors": 0},
                "instrumented_tests": {"total": "18", "passed": "17"},
            })
            wte_str_passed = method_scorecard.summarize_weekly_test_evidence("2026-KW45", repo_root=tmp)
            self.assertEqual(wte_str_passed["overall_result"], method_scorecard.WEEKLY_VERDICT_FAIL)
            self.assertEqual(wte_str_passed["instrumented_failures"], 1)
            self.assertEqual(wte_str_passed["instrumented_status"], "FAIL")

            # 4. measured coverage critical_floors_status == FAIL -> FAIL
            self._write_weekly(tmp, "2026-KW47", {
                "target": "weekly_2026_KW47",
                "overall_result": "PASS",
                "unit_tests": {"total": 500, "passed": 500, "failures": 0, "errors": 0},
                "coverage": {"measured": True, "critical_floors_status": "FAIL"},
                "rerun_provenance": {"had_first_run_failures": True, "first_run_failures": 1},
            })
            wte_floor = method_scorecard.summarize_weekly_test_evidence("2026-KW47", repo_root=tmp)
            self.assertEqual(wte_floor["overall_result"], method_scorecard.WEEKLY_VERDICT_FAIL)
            self.assertFalse(wte_floor["is_reconciled"])
            self.assertEqual(wte_floor["critical_floors_status"], "FAIL")

    @tst("TST-PRO-199.2")
    def test_legitimate_pass_reconciled_preserved_and_fail_reasons_rendered(self):
        """TST-PRO-199.2 / ATT-11006: Clean reconciled run stays PASS (reconciled) and markdown surfaces FAIL reasons."""
        with tempfile.TemporaryDirectory() as tmp:
            # Legitimate PASS (reconciled): raw PASS, clean lint/instrumented/floors, first_run_failures > 0
            self._write_weekly(tmp, "2026-KW50", {
                "target": "weekly_2026_KW50",
                "overall_result": "PASS",
                "unit_tests": {"total": 1000, "passed": 1000, "failures": 0, "errors": 0},
                "lint_status": "PASS",
                "lint_errors": 0,
                "instrumented_tests": {"total": 18, "passed": 18, "failures": 0, "errors": 0},
                "coverage": {"measured": True, "critical_floors_status": "PASS"},
                "rerun_provenance": {
                    "had_first_run_failures": True,
                    "first_run_failures": 2,
                    "single_full_green_run": False,
                },
            })
            wte_ok = method_scorecard.summarize_weekly_test_evidence("2026-KW50", repo_root=tmp)
            self.assertEqual(wte_ok["overall_result"], method_scorecard.WEEKLY_VERDICT_PASS_RECONCILED)
            self.assertTrue(wte_ok["is_reconciled"])
            self.assertEqual(wte_ok["lint_errors"], 0)
            self.assertEqual(wte_ok["instrumented_failures"], 0)

            # Markdown rendering surfaces FAIL with lint + instrumented reasons (and never PASS (reconciled))
            self._write_weekly(tmp, "2026-KW52", {
                "target": "weekly_2026_KW52",
                "overall_result": "FAIL",
                "unit_tests": {"total": 12923, "passed": 12923, "failures": 0, "errors": 0},
                "lint_status": "FAIL",
                "lint_errors": 3,
                "instrumented_tests": {"total": 18, "passed": 17, "failures": 1, "errors": 0},
                "rerun_provenance": {
                    "had_first_run_failures": True,
                    "first_run_failures": 1,
                    "single_full_green_run": False,
                },
            })
            wte_fail = method_scorecard.summarize_weekly_test_evidence("2026-KW52", repo_root=tmp)
            self.assertEqual(wte_fail["overall_result"], method_scorecard.WEEKLY_VERDICT_FAIL)
            fake_git = {
                "commits": {
                    "total_commits": 1,
                    "commits_touching_production_code": 0,
                    "commits_touching_production_code_percent": 0.0,
                },
                "effort_split": {
                    "total_lines_added": 10,
                    "classes": {
                        "production_code": {"lines_added": 0, "share_percent": 0.0},
                        "tests": {"lines_added": 10, "share_percent": 100.0},
                        "per_ticket_docs": {"lines_added": 0, "share_percent": 0.0},
                        "living_specs": {"lines_added": 0, "share_percent": 0.0},
                        "process_tooling_and_other_docs": {"lines_added": 0, "share_percent": 0.0},
                    },
                },
            }
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                card = method_scorecard.compute_scorecard(
                    iso_week="2026-KW52",
                    repo_root=tmp,
                    query_jira=False,
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path="/nonexistent/pm.jsonl",
                    po_sessions_path="/nonexistent/po.jsonl",
                )
            md = method_scorecard.render_scorecard_markdown(card)
            self.assertIn("**Weekly Test Suite (`weekly_2026_KW52`)**: `FAIL`", md)
            self.assertIn("lint FAIL (3 error(s))", md)
            self.assertIn("1 instrumented failure(s)", md)
            self.assertNotIn("PASS (reconciled)", md)

            # Status-only instrumented failure (instrumented_failures == 0, status=FAIL) renders "instrumented FAIL"
            self._write_weekly(tmp, "2026-KW44", {
                "target": "weekly_2026_KW44",
                "overall_result": "PASS",
                "unit_tests": {"total": 500, "passed": 500, "failures": 0, "errors": 0},
                "instrumented_status": "FAIL",
            })
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                card_status_only = method_scorecard.compute_scorecard(
                    iso_week="2026-KW44",
                    repo_root=tmp,
                    query_jira=False,
                    baseline_path="/nonexistent/baseline.json",
                    process_metrics_path="/nonexistent/pm.jsonl",
                    po_sessions_path="/nonexistent/po.jsonl",
                )
            self.assertEqual(card_status_only["weekly_test_evidence"]["overall_result"], "FAIL")
            self.assertEqual(card_status_only["weekly_test_evidence"]["instrumented_status"], "FAIL")
            self.assertEqual(card_status_only["weekly_test_evidence"]["instrumented_failures"], 0)
            md_status_only = method_scorecard.render_scorecard_markdown(card_status_only)
            self.assertIn("**Weekly Test Suite (`weekly_2026_KW44`)**: `FAIL`", md_status_only)
            self.assertIn("instrumented FAIL", md_status_only)


if __name__ == "__main__":
    unittest.main()
