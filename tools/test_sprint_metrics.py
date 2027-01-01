#!/usr/bin/env python3
"""
tools/test_sprint_metrics.py

Automated unit tests for tools/sprint_metrics.py.
Validates PA 4.1 Quantitative Metrics computation (Gate 1–5 FTPR, Swiss Cheese escape rates,
Human Acceptance Rate) and PA 4.2 Statistical Process Control (mu +/- 2sigma outlier detection,
JSONL time-series persistence, and formatting).
"""

import datetime
import math
import os
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, os.path.abspath(os.path.dirname(__file__)))

from sprint_metrics import (
    calculate_spc_limits,
    classify_comment_actor_role,
    evaluate_schicht_timebox,
    extract_text_from_comment_body,
    format_metrics_markdown,
    identify_gate_number,
    load_historical_metrics,
    parse_final_review_agent_verdicts_from_comments,
    parse_sprint_gate_metrics,
    parse_subtask_verdict_from_text,
    parse_verdicts_from_comments,
    record_sprint_metrics,
)
from verify_requirement_governance import tst


class TestSprintMetrics(unittest.TestCase):

    def setUp(self):
        self.test_dir = tempfile.mkdtemp(prefix="att_spc_test_")
        self.metrics_file = os.path.join(self.test_dir, "test_metrics.jsonl")

    def tearDown(self):
        shutil.rmtree(self.test_dir, ignore_errors=True)

    def test_identify_gate_number(self):
        self.assertEqual(identify_gate_number("[Analysis] Problem Investigation"), 1)
        self.assertEqual(identify_gate_number("[Req & Test Spec] Specification"), 2)
        self.assertEqual(identify_gate_number("[Impl-Plan] Architecture Blueprint"), 3)
        self.assertEqual(identify_gate_number("[Implementation] Code Construction"), 4)
        self.assertEqual(identify_gate_number("[Test] Verification & Walkthrough"), 5)
        self.assertIsNone(identify_gate_number("Regular Task Without Stage Prefix"))

    def test_parse_verdicts_from_comments(self):
        # 1. First-time pass comment
        c1 = [{"author": {"displayName": "Agent 2 (Reviewer)"}, "body": "[ROLE: agent2]\nGate 1 PASS: Verified."}]
        self.assertEqual(parse_verdicts_from_comments(c1), ["PASS"])

        # 2. Revision followed by re-review pass
        c2 = [
            {"author": {"displayName": "Agent 2 (Reviewer)"}, "body": "[ROLE: agent2]\nGate 4 Audit: REVISION required."},
            {"author": {"displayName": "Agent 1 (Implementer)"}, "body": "[ROLE: agent1]\nFixed feedback."},
            {"author": {"displayName": "Agent 2 (Reviewer)"}, "body": "[ROLE: agent2]\nGate 4 Audit PASS (Re-Review): Verified."},
        ]
        self.assertEqual(parse_verdicts_from_comments(c2), ["REVISION", "PASS"])

        # 3. Non-agent2 comments ignored
        c3 = [{"author": {"displayName": "Human Developer"}, "body": "Please review this ticket."}]
        self.assertEqual(parse_verdicts_from_comments(c3), [])

    def test_parse_sprint_gate_metrics(self):
        parent_issues = [
            {
                "key": "ATT-100",
                "fields": {
                    "summary": "Feature 1",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "Medium"},
                    "customfield_10016": 3.0,
                    "subtasks": [
                        {"fields": {"summary": "[Analysis] F1", "status": {"name": "Erledigt"}}, "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 1 PASS"}]},
                        {"fields": {"summary": "[Req & Test Spec] F1", "status": {"name": "Erledigt"}}, "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 2 PASS"}]},
                        {"fields": {"summary": "[Impl-Plan] F1", "status": {"name": "Erledigt"}}, "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 3 PASS"}]},
                        {"fields": {"summary": "[Implementation] F1", "status": {"name": "Erledigt"}}, "comments": [
                            {"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 4 REVISION"},
                            {"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 4 PASS"}
                        ]},
                        {"fields": {"summary": "[Test] F1", "status": {"name": "Erledigt"}}, "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 5 PASS"}]},
                    ]
                }
            },
            {
                "key": "ATT-101",
                "fields": {
                    "summary": "Feature 2",
                    "status": {"name": "In Bearbeitung"},
                    "priority": {"name": "High"},
                    "customfield_10016": 2.0,
                    "subtasks": [
                        {"fields": {"summary": "[Analysis] F2", "status": {"name": "Erledigt"}}, "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 1 PASS"}]},
                    ]
                }
            }
        ]

        sprint_info = {"id": 999, "name": "Sprint 2026-Test"}
        metrics = parse_sprint_gate_metrics(parent_issues, sprint_info)

        # Throughput assertions
        tp = metrics["throughput"]
        self.assertEqual(tp["total_tickets"], 2)
        self.assertEqual(tp["completed_tickets"], 1)
        self.assertEqual(tp["total_story_points"], 5.0)
        self.assertEqual(tp["completed_story_points"], 3.0)

        # Gate assertions
        qg = metrics["quality_gates"]
        self.assertEqual(qg["total_subtasks_evaluated"], 6)
        # Gate 4 had 1 revision, others passed first time -> 5 out of 6 passed first time
        self.assertAlmostEqual(qg["overall_ftpr_percent"], round((5 / 6) * 100.0, 1))

        # Gate 4 specific
        g4 = qg["gates"]["gate_4"]
        self.assertEqual(g4["total_subtasks"], 1)
        self.assertEqual(g4["passed_first_time"], 0)
        self.assertEqual(g4["revisions"], 1)
        self.assertEqual(g4["ftpr_percent"], 0.0)
        self.assertEqual(g4["escape_rate_p"], 1.0)

        # Swiss Cheese layers
        sc = qg["swiss_cheese"]
        self.assertIn("p1_analysis_escape", sc)
        self.assertIn("theoretical_cumulative_escape_prob", sc)

    def test_calculate_spc_limits_and_outlier_detection(self):
        # Historical baseline: 3 sprints with steady ~95% FTPR
        history = [
            {"quality_gates": {"overall_ftpr_percent": 96.0, "human_acceptance_rate_percent": 100.0}, "throughput": {"completed_tickets": 10, "completed_story_points": 20.0}},
            {"quality_gates": {"overall_ftpr_percent": 94.0, "human_acceptance_rate_percent": 100.0}, "throughput": {"completed_tickets": 11, "completed_story_points": 22.0}},
            {"quality_gates": {"overall_ftpr_percent": 95.0, "human_acceptance_rate_percent": 100.0}, "throughput": {"completed_tickets": 9, "completed_story_points": 18.0}},
        ]

        spc_base = calculate_spc_limits(history)
        self.assertTrue(spc_base["has_history"])
        self.assertEqual(spc_base["sample_size"], 3)
        ftpr_stat = spc_base["limits"]["overall_ftpr"]
        self.assertAlmostEqual(ftpr_stat["mu"], 95.0, places=1)
        self.assertTrue(ftpr_stat["sigma"] > 0)
        self.assertTrue(ftpr_stat["lcl"] < 95.0)

        # 1. Normal current sprint (in statistical control)
        curr_normal = {"quality_gates": {"overall_ftpr_percent": 95.0, "human_acceptance_rate_percent": 100.0}, "throughput": {"completed_tickets": 10, "completed_story_points": 20.0}}
        res_normal = calculate_spc_limits(history, current_metrics=curr_normal)
        self.assertEqual(len(res_normal["warnings"]), 0)

        # 2. Outlier sprint (severe drop in FTPR to 50%) -> triggers Special Cause Variation
        curr_anomaly = {"quality_gates": {"overall_ftpr_percent": 50.0, "human_acceptance_rate_percent": 60.0}, "throughput": {"completed_tickets": 3, "completed_story_points": 6.0}}
        res_anomaly = calculate_spc_limits(history, current_metrics=curr_anomaly)
        self.assertTrue(len(res_anomaly["warnings"]) > 0)
        self.assertTrue(any("PA 4.2 Special Cause Variation" in w for w in res_anomaly["warnings"]))

    def test_record_and_load_sprint_metrics_idempotent(self):
        m1 = {"sprint_id": 101, "sprint_name": "2026-40.1", "quality_gates": {"overall_ftpr_percent": 90.0}}
        m2 = {"sprint_id": 102, "sprint_name": "2026-40.2", "quality_gates": {"overall_ftpr_percent": 92.0}}

        record_sprint_metrics(m1, filepath=self.metrics_file)
        record_sprint_metrics(m2, filepath=self.metrics_file)

        loaded = load_historical_metrics(filepath=self.metrics_file)
        self.assertEqual(len(loaded), 2)
        self.assertEqual(loaded[0]["sprint_name"], "2026-40.1")

        # Upsert m1 with updated data
        m1_updated = {"sprint_id": 101, "sprint_name": "2026-40.1", "quality_gates": {"overall_ftpr_percent": 95.0}}
        record_sprint_metrics(m1_updated, filepath=self.metrics_file)

        reloaded = load_historical_metrics(filepath=self.metrics_file)
        # Length remains 2 (idempotent overwrite)
        self.assertEqual(len(reloaded), 2)
        self.assertEqual(reloaded[0]["quality_gates"]["overall_ftpr_percent"], 95.0)

    def test_format_metrics_markdown(self):
        metrics = {
            "sprint_name": "2026-45.12",
            "throughput": {"total_tickets": 10, "completed_tickets": 9, "completion_rate_percent": 90.0, "completed_story_points": 18.0},
            "quality_gates": {
                "overall_ftpr_percent": 88.5,
                "total_subtasks_evaluated": 25,
                "gates": {
                    f"gate_{i}": {"name": f"Gate {i}", "total_subtasks": 5, "passed_first_time": 4, "revisions": 1, "ftpr_percent": 80.0, "escape_rate_p": 0.2}
                    for i in range(1, 6)
                },
                "swiss_cheese": {
                    "p1_analysis_escape": 0.2, "p2_req_test_spec_escape": 0.2, "p3_impl_plan_escape": 0.2, "p4_implementation_escape": 0.2, "p5_test_verification_escape": 0.2,
                    "theoretical_cumulative_escape_prob": 0.00032
                },
                "human_acceptance_rate_percent": 100.0,
            }
        }

        spc = {
            "has_history": True,
            "sample_size": 5,
            "limits": {"overall_ftpr": {"mu": 90.0, "sigma": 3.0, "lcl": 84.0, "ucl": 96.0}},
            "warnings": [],
        }

        md = format_metrics_markdown(metrics, spc)
        self.assertIn("Quantitative Sprint Process Metrics", md)
        self.assertIn("Gate / Stage", md)
        self.assertIn("Empirical Swiss Cheese Multiplicative Defect Reduction", md)
        self.assertIn("Statistical Process Control", md)

    def test_gate6_final_review_agent_metrics(self):
        # Test parse_final_review_agent_verdicts_from_comments
        parent_comments_bounce_then_pass = [
            {"author": {"displayName": "Agent 2 (Reviewer)"}, "body": "[ROLE: agent2]\nStage 6 Final Review (Agent) BOUNCE (1/3): Defect found."},
            {"author": {"displayName": "Agent 2 (Reviewer)"}, "body": "[ROLE: agent2]\nStage 6 Final Review (Agent) PASS: Clean re-review."},
        ]
        self.assertEqual(
            parse_final_review_agent_verdicts_from_comments(parent_comments_bounce_then_pass),
            ["BOUNCE", "PASS"]
        )

        parent_issues = [
            {
                "key": "ATT-200",
                "fields": {
                    "summary": "Ticket with Stage 6 First-Time Pass",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "Medium"},
                    "customfield_10016": 2.0,
                    "comment": {
                        "comments": [
                            {"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Stage 6 Final Review (Agent) PASS: Ready."}
                        ]
                    },
                    "subtasks": []
                }
            },
            {
                "key": "ATT-201",
                "fields": {
                    "summary": "Ticket with Stage 6 Bounce then Pass",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "High"},
                    "customfield_10016": 3.0,
                    "comment": {
                        "comments": parent_comments_bounce_then_pass
                    },
                    "subtasks": []
                }
            }
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 439, "name": "Sprint 2026-46.2"})
        g6 = metrics["quality_gates"]["gates"]["gate_6"]
        self.assertEqual(g6["total_subtasks"], 2)
        self.assertEqual(g6["passed_first_time"], 1)
        self.assertEqual(g6["revisions"], 1)
        self.assertEqual(g6["ftpr_percent"], 50.0)
        self.assertEqual(g6["escape_rate_p"], 0.5)
        self.assertEqual(metrics["quality_gates"]["swiss_cheese"]["p6_final_review_agent_escape"], 0.5)

    def test_parse_sprint_gate_metrics_problem_trends(self):
        """TST-PRO-063.2: Verify problem trends extraction by severity and defect resolution rates."""
        parent_issues = [
            {
                "key": "ATT-301",
                "fields": {
                    "summary": "Critical crash in sensor listener",
                    "status": {"name": "Erledigt"},
                    "priority": {"name": "Highest"},
                    "issuetype": {"id": "10006", "name": "Bug"},
                    "labels": ["severity-critical"],
                    "customfield_10016": 1.0,
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-302",
                "fields": {
                    "summary": "Major calculation error in cadence",
                    "status": {"name": "Erledigt"},
                    "priority": {"name": "High"},
                    "issuetype": {"id": "10006", "name": "Fehler"},
                    "labels": ["severity-major"],
                    "customfield_10016": 2.0,
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-303",
                "fields": {
                    "summary": "Minor label overlap on dashboard",
                    "status": {"name": "In Bearbeitung"},
                    "priority": {"name": "Medium"},
                    "issuetype": {"id": "10006", "name": "Bug"},
                    "labels": ["severity-minor"],
                    "customfield_10016": 1.0,
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-304",
                "fields": {
                    "summary": "Feature ticket: add heart rate export",
                    "status": {"name": "Erledigt"},
                    "priority": {"name": "Medium"},
                    "issuetype": {"id": "10007", "name": "Feature"},
                    "customfield_10016": 3.0,
                    "subtasks": [],
                },
            },
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 440, "name": "Sprint 2026-46.3"})
        self.assertIn("problem_trends", metrics)
        pt = metrics["problem_trends"]
        self.assertEqual(pt["total_bugs"], 3)
        self.assertEqual(pt["closed_bugs"], 2)
        self.assertEqual(pt["open_bugs"], 1)
        self.assertEqual(pt["resolution_rate_percent"], 66.7)
        self.assertEqual(pt["by_severity"]["Critical"], 1)
        self.assertEqual(pt["by_severity"]["Major"], 1)
        self.assertEqual(pt["by_severity"]["Minor"], 1)
        self.assertEqual(pt["by_severity"]["Cosmetic"], 0)
        self.assertEqual(pt["closed_by_severity"]["Critical"], 1)
        self.assertEqual(pt["closed_by_severity"]["Major"], 1)
        self.assertEqual(pt["open_by_severity"]["Minor"], 1)

    def test_format_metrics_markdown_includes_problem_trends(self):
        """TST-PRO-063.3: Verify format_metrics_markdown renders problem trends section."""
        metrics = {
            "sprint_name": "2026-46.3",
            "throughput": {"completed_tickets": 2, "total_tickets": 3, "completion_rate_percent": 66.7, "completed_story_points": 5.0},
            "quality_gates": {
                "overall_ftpr_percent": 100.0,
                "total_subtasks_evaluated": 5,
                "gates": {},
                "swiss_cheese": {"theoretical_cumulative_escape_prob": 0.001},
                "human_acceptance_rate_percent": 100.0,
            },
            "problem_trends": {
                "total_bugs": 2,
                "open_bugs": 0,
                "closed_bugs": 2,
                "resolution_rate_percent": 100.0,
                "by_severity": {"Critical": 1, "Major": 1, "Minor": 0, "Cosmetic": 0},
                "open_by_severity": {"Critical": 0, "Major": 0, "Minor": 0, "Cosmetic": 0},
                "closed_by_severity": {"Critical": 1, "Major": 1, "Minor": 0, "Cosmetic": 0},
            },
        }
        md = format_metrics_markdown(metrics)
        self.assertIn("Problem Trends & Defect Severity", md)
        self.assertIn("*Total Bugs*: 2", md)
        self.assertIn("Critical", md)
        self.assertIn("Major", md)
        self.assertIn("*Resolution Rate*: *100.0%*", md)

    def test_collect_sprint_metrics_extracts_labels_and_description(self):
        """TST-PRO-092.1: Priority to labels and description for bug severity classification."""
        parent_issues = [
            {
                "key": "ATT-401",
                "fields": {
                    "summary": "Crash on sensor connect",
                    "status": {"name": "Erledigt"},
                    "priority": {"name": "Lowest"},  # would fallback to Cosmetic without label
                    "issuetype": {"id": "10006", "name": "Bug"},
                    "labels": ["severity-critical"],
                    "customfield_10016": 1.0,
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-402",
                "fields": {
                    "summary": "ANR in workout summary",
                    "status": {"name": "Erledigt"},
                    "priority": {"name": "Medium"},  # would fallback to Minor without description
                    "issuetype": {"id": "10006", "name": "Bug"},
                    "description": "App freezes on save.\n\n**Severity**: Major",
                    "labels": [],
                    "customfield_10016": 2.0,
                    "subtasks": [],
                },
            },
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 441, "name": "Sprint 2026-46.4"})
        pt = metrics["problem_trends"]
        self.assertEqual(pt["by_severity"]["Critical"], 1)
        self.assertEqual(pt["by_severity"]["Major"], 1)
        self.assertEqual(pt["by_severity"]["Minor"], 0)
        self.assertEqual(pt["by_severity"]["Cosmetic"], 0)

    def test_parse_verdicts_from_adf_comments(self):
        """TST-PRO-092.2: Parse ADF dict comment structures recursively without exception."""
        adf_rev = {
            "type": "doc",
            "version": 1,
            "content": [
                {
                    "type": "paragraph",
                    "content": [
                        {"type": "text", "text": "[ROLE: agent2] Gate 4 Audit: REVISION required."}
                    ]
                }
            ]
        }
        adf_pass = {
            "type": "doc",
            "version": 1,
            "content": [
                {
                    "type": "paragraph",
                    "content": [
                        {"type": "text", "text": "[ROLE: agent2] Gate 4 Audit PASS (Re-Review): Verified."}
                    ]
                }
            ]
        }
        adf_fr_bounce = {
            "type": "doc",
            "version": 1,
            "content": [
                {
                    "type": "paragraph",
                    "content": [
                        {"type": "text", "text": "[ROLE: agent2] Stage 6 Final Review (Agent) BOUNCE (1/3): Architecture violation."}
                    ]
                }
            ]
        }

        # Subtask comments
        comments = [
            {"author": {"displayName": "Agent 2"}, "body": adf_rev},
            {"author": {"displayName": "Agent 2"}, "body": adf_pass},
        ]
        verdicts = parse_verdicts_from_comments(comments)
        self.assertEqual(verdicts, ["REVISION", "PASS"])

        # Final review comments
        fr_comments = [
            {"author": {"displayName": "Agent 2"}, "body": adf_fr_bounce},
        ]
        fr_verdicts = parse_final_review_agent_verdicts_from_comments(fr_comments)
        self.assertEqual(fr_verdicts, ["BOUNCE"])

        # Direct text extractor test
        extracted = extract_text_from_comment_body(adf_rev)
        self.assertIn("[ROLE: agent2]", extracted)
        self.assertIn("REVISION", extracted)

    def test_gate_subtasks_without_verdicts_marked_unverified(self):
        """TST-PRO-092.3: Unverified subtasks in Erledigt are segregated and do not increment passed_first_time."""
        parent_issues = [
            {
                "key": "ATT-501",
                "fields": {
                    "summary": "Feature without reviewer comment",
                    "status": {"name": "Erledigt"},
                    "priority": {"name": "Medium"},
                    "customfield_10016": 3.0,
                    "subtasks": [
                        {"fields": {"summary": "[Analysis] F501", "status": {"name": "Erledigt"}}, "comments": []},
                        {"fields": {"summary": "[Req & Test Spec] F501", "status": {"name": "Erledigt"}}, "comments": []},
                    ],
                },
            }
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 442, "name": "Sprint 2026-46.5"})
        qg = metrics["quality_gates"]
        self.assertEqual(qg["total_unverified_subtasks"], 2)
        self.assertEqual(qg["total_subtasks_evaluated"], 0)
        self.assertEqual(qg["gates"]["gate_1"]["unverified"], 1)
        self.assertEqual(qg["gates"]["gate_1"]["passed_first_time"], 0)
        self.assertEqual(qg["gates"]["gate_2"]["unverified"], 1)
        self.assertEqual(qg["gates"]["gate_2"]["passed_first_time"], 0)

    def test_downstream_stage6_bounces_attributed_to_escape_rate(self):
        """TST-PRO-092.4: Stage 6 Cold Review defect bounces are attributed to upstream gate escape rates."""
        parent_issues = [
            {
                "key": "ATT-601",
                "fields": {
                    "summary": "Feature ticket with Stage 6 defect bounce",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "High"},
                    "customfield_10016": 5.0,
                    "comment": {
                        "comments": [
                            {"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Stage 6 Final Review (Agent) BOUNCE (1/3): Code flaw."}
                            for _ in range(5)
                        ]
                    },
                    "subtasks": [
                        {"fields": {"summary": "[Analysis] F601", "status": {"name": "Erledigt"}}, "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 1 PASS"}]},
                        {"fields": {"summary": "[Req & Test Spec] F601", "status": {"name": "Erledigt"}}, "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 2 PASS"}]},
                        {"fields": {"summary": "[Impl-Plan] F601", "status": {"name": "Erledigt"}}, "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 3 PASS"}]},
                        {"fields": {"summary": "[Implementation] F601", "status": {"name": "Erledigt"}}, "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 4 PASS"}]},
                        {"fields": {"summary": "[Test] F601", "status": {"name": "Erledigt"}}, "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Gate 5 PASS"}]},
                    ],
                },
            }
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 443, "name": "Sprint 2026-46.6"})
        sc = metrics["quality_gates"]["swiss_cheese"]
        # Analysis and Req/Spec are unaffected by Stage 6 code defect
        self.assertEqual(sc["p1_analysis_escape"], 0.0)
        self.assertEqual(sc["p2_req_test_spec_escape"], 0.0)
        # Upstream gates (Impl-Plan, Implementation, Test) must have escape rates > 0 due to downstream escape attribution
        self.assertTrue(sc["p3_impl_plan_escape"] > 0.0, f"Expected p3 > 0, got {sc['p3_impl_plan_escape']}")
        self.assertTrue(sc["p4_implementation_escape"] > 0.0, f"Expected p4 > 0, got {sc['p4_implementation_escape']}")
        self.assertTrue(sc["p5_test_verification_escape"] > 0.0, f"Expected p5 > 0, got {sc['p5_test_verification_escape']}")

    def test_plausibility_warning_emitted_on_100_percent_pass(self):
        """TST-PRO-092.5: Plausibility warning emitted when FTPR is 100% across >= 20 gate subtasks."""
        subtasks = []
        for i in range(20):
            g = (i % 5) + 1
            stage_name = ["Analysis", "Req & Test Spec", "Impl-Plan", "Implementation", "Test"][g - 1]
            subtasks.append({
                "fields": {"summary": f"[{stage_name}] Subtask {i}", "status": {"name": "Erledigt"}},
                "comments": [{"author": {"displayName": "Agent 2"}, "body": f"[ROLE: agent2] Gate {g} PASS: Clean."}],
            })

        parent_issues = [
            {
                "key": "ATT-701",
                "fields": {
                    "summary": "Large sprint with 100% gate pass rate",
                    "status": {"name": "Erledigt"},
                    "priority": {"name": "Medium"},
                    "customfield_10016": 20.0,
                    "subtasks": subtasks,
                },
            }
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 444, "name": "Sprint 2026-47.1"})
        warnings = metrics.get("plausibility_warnings", [])
        self.assertTrue(len(warnings) > 0, "Expected plausibility warning for 100% FTPR across 20 subtasks")
        self.assertTrue(any("PA 4.1 Plausibility Warning" in w for w in warnings))

        md = format_metrics_markdown(metrics)
        self.assertIn("PA 4.1 Plausibility Warning", md)

    def test_bug_age_resolution_states_and_multi_sprint_trend(self):
        """TST-PRO-121.1: Verify open bug age, awaiting-human/non-fix resolutions, and multi-sprint trend chart."""
        ref_now = datetime.datetime(2026, 11, 17, 18, 0, 0, tzinfo=datetime.timezone.utc)
        parent_issues = [
            {
                "key": "ATT-901",
                "fields": {
                    "summary": "Critical open bug aged 10 days",
                    "status": {"name": "Analysis"},
                    "priority": {"name": "Highest"},
                    "issuetype": {"id": "10006", "name": "Bug"},
                    "labels": ["severity-critical"],
                    "created": "2026-11-07T18:00:00.000+0000",
                    "customfield_10016": 2.0,
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-902",
                "fields": {
                    "summary": "Major bug fixed awaiting human sign-off",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "High"},
                    "issuetype": {"id": "10006", "name": "Bug"},
                    "labels": ["severity-major", "resolution-fixed"],
                    "created": "2026-11-15T18:00:00.000+0000",
                    "customfield_10016": 1.0,
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-903",
                "fields": {
                    "summary": "Minor duplicate bug closed via label",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "Medium"},
                    "issuetype": {"id": "10006", "name": "Bug"},
                    "labels": ["severity-minor", "resolution-duplicate"],
                    "created": "2026-11-16T18:00:00.000+0000",
                    "customfield_10016": 1.0,
                    "subtasks": [],
                },
            },
        ]
        history = [
            {
                "sprint_id": 443,
                "sprint_name": "2026-46.6",
                "problem_trends": {
                    "total_bugs": 17,
                    "open_bugs": 17,
                    "closed_bugs": 0,
                    "resolution_rate_percent": 0.0,
                    "by_severity": {"Critical": 3, "Major": 8, "Minor": 6, "Cosmetic": 0},
                },
            }
        ]
        metrics = parse_sprint_gate_metrics(
            parent_issues,
            {"id": 457, "name": "2026-11-17_02_Spät"},
            history=history,
            now=ref_now,
        )
        pt = metrics["problem_trends"]
        self.assertEqual(pt["total_bugs"], 3)
        self.assertEqual(pt["open_bugs"], 1)
        self.assertEqual(pt["fixed_awaiting_human"], 1)
        self.assertEqual(pt["closed_bugs"], 1)
        self.assertEqual(pt["resolution_rate_percent"], 66.7)
        self.assertEqual(pt["by_resolution"]["Duplicate"], 1)
        self.assertEqual(pt["by_resolution"]["Fixed"], 1)
        age = pt["open_bug_age_days"]
        self.assertEqual(age["avg"], 10.0)
        self.assertEqual(age["max"], 10.0)
        self.assertEqual(age["gt_7d"], 1)
        self.assertEqual(age["by_severity"]["Critical"]["gt_7d"], 1)
        self.assertEqual(len(pt["bug_trend_history"]), 2)

        md = format_metrics_markdown(metrics)
        self.assertIn("Open Bug Age (days)", md)
        self.assertIn("Awaiting Human", md)
        self.assertIn("Bug Trend vs Previous Sprints", md)
        self.assertIn("2026-46.6", md)
        self.assertIn("2026-11-17_02_Spät", md)

    def test_spc_percentage_bounds_and_process_version_reset(self):
        """TST-PRO-122.1: Percentage SPC limits stay in [0, 100] and reset on process_version change."""
        # High variance history that previously yielded UCL > 100% (e.g. 116.58%)
        legacy_history = [
            {
                "process_version": "1.0",
                "quality_gates": {"overall_ftpr_percent": 68.0, "human_acceptance_rate_percent": 40.0, "total_subtasks_evaluated": 50},
                "throughput": {"total_tickets": 20, "completed_tickets": 8, "completed_story_points": 16.0},
            },
            {
                "process_version": "1.0",
                "quality_gates": {"overall_ftpr_percent": 100.0, "human_acceptance_rate_percent": 100.0, "total_subtasks_evaluated": 50},
                "throughput": {"total_tickets": 20, "completed_tickets": 20, "completed_story_points": 40.0},
            },
            {
                "process_version": "1.0",
                "quality_gates": {"overall_ftpr_percent": 100.0, "human_acceptance_rate_percent": 95.0, "total_subtasks_evaluated": 50},
                "throughput": {"total_tickets": 20, "completed_tickets": 19, "completed_story_points": 38.0},
            },
        ]
        spc_v1 = calculate_spc_limits(legacy_history)
        self.assertTrue(spc_v1["has_history"])
        for metric_key in ("overall_ftpr", "human_acceptance"):
            lim = spc_v1["limits"][metric_key]
            self.assertGreaterEqual(lim["lcl"], 0.0)
            self.assertLessEqual(lim["ucl"], 100.0)
            self.assertEqual(lim["method"], "p_chart")

        # Also test clamped_normal fallback when denominators are missing
        no_denom_hist = [
            {"quality_gates": {"overall_ftpr_percent": 60.0, "human_acceptance_rate_percent": 40.0}, "throughput": {"completed_tickets": 5, "completed_story_points": 10.0}},
            {"quality_gates": {"overall_ftpr_percent": 100.0, "human_acceptance_rate_percent": 100.0}, "throughput": {"completed_tickets": 15, "completed_story_points": 30.0}},
        ]
        spc_nod = calculate_spc_limits(no_denom_hist)
        self.assertLessEqual(spc_nod["limits"]["overall_ftpr"]["ucl"], 100.0)
        self.assertLessEqual(spc_nod["limits"]["human_acceptance"]["ucl"], 100.0)
        self.assertEqual(spc_nod["limits"]["overall_ftpr"]["method"], "clamped_normal")

        # Baseline reset when current_metrics introduces a new process_version
        curr_v2 = {
            "process_version": "2.0",
            "quality_gates": {"overall_ftpr_percent": 80.0, "human_acceptance_rate_percent": 50.0, "total_subtasks_evaluated": 25},
            "throughput": {"total_tickets": 10, "completed_tickets": 5, "completed_story_points": 10.0},
        }
        spc_reset = calculate_spc_limits(legacy_history, current_metrics=curr_v2)
        self.assertFalse(spc_reset["has_history"])
        self.assertTrue(spc_reset.get("baseline_reset"))
        self.assertEqual(spc_reset["sample_size"], 0)
        self.assertEqual(spc_reset["limits"], {})

    def test_human_acceptance_rate_separated_from_completion_rate(self):
        """TST-PRO-122.2: human_acceptance_rate_percent counts terminal Erledigt/Done/Closed only."""
        parent_issues = [
            {"key": "ATT-1", "fields": {"summary": "Accepted", "status": {"name": "Erledigt"}, "priority": {"name": "Medium"}, "customfield_10016": 2.0, "subtasks": []}},
            {"key": "ATT-2", "fields": {"summary": "Awaiting Human", "status": {"name": "Final Review (Human)"}, "priority": {"name": "Medium"}, "customfield_10016": 2.0, "subtasks": []}},
            {"key": "ATT-3", "fields": {"summary": "Awaiting Agent", "status": {"name": "Final Review (Agent)"}, "priority": {"name": "Medium"}, "customfield_10016": 2.0, "subtasks": []}},
            {"key": "ATT-4", "fields": {"summary": "In Work", "status": {"name": "In Bearbeitung"}, "priority": {"name": "Medium"}, "customfield_10016": 2.0, "subtasks": []}},
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 458, "name": "Sprint 2026-11-17_03_Nacht"})
        # ATT-9848: Final Review (Agent) (ATT-3) is unmerged WIP and must be excluded from completed velocity.
        self.assertEqual(metrics["throughput"]["completed_tickets"], 2)
        self.assertEqual(metrics["throughput"]["completion_rate_percent"], 50.0)
        self.assertEqual(metrics["throughput"]["completed_story_points"], 4.0)
        self.assertEqual(metrics["quality_gates"]["human_accepted_tickets"], 1)
        self.assertEqual(metrics["quality_gates"]["human_acceptance_rate_percent"], 25.0)
        self.assertEqual(metrics["process_version"], "aaa-v2")

    def test_zero_revision_gates_no_synthetic_002_floor_and_unmasked_plausibility(self):
        """TST-PRO-122.3 & TST-PRO-122.4: No p=0.02 floor and Gate 6 bounces never mask Gate 1-5 plausibility."""
        subtasks = []
        for i in range(20):
            g = (i % 5) + 1
            stage_name = ["Analysis", "Req & Test Spec", "Impl-Plan", "Implementation", "Test"][g - 1]
            subtasks.append({
                "fields": {"summary": f"[{stage_name}] S{i}", "status": {"name": "Erledigt"}},
                "comments": [{"author": {"displayName": "Agent 2"}, "body": f"[ROLE: agent2] Gate {g} PASS"}],
            })
        parent_issues = [
            {
                "key": "ATT-801",
                "fields": {
                    "summary": "Ticket with 100% Gate 1-5 FTPR but Gate 6 bounce",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "Medium"},
                    "customfield_10016": 3.0,
                    "comment": {"comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Stage 6 Final Review (Agent) BOUNCE (1/3): Missed bug."}]},
                    "subtasks": subtasks,
                },
            }
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 459, "name": "Sprint 2026-Test-Blindspot"})
        sc = metrics["quality_gates"]["swiss_cheese"]
        self.assertEqual(sc["p1_analysis_escape"], 0.0)
        self.assertEqual(sc["p2_req_test_spec_escape"], 0.0)
        self.assertEqual(sc["theoretical_cumulative_escape_prob"], 0.0)
        warnings = metrics.get("plausibility_warnings", [])
        self.assertTrue(any("PA 4.1 Plausibility Warning" in w for w in warnings), f"Expected unmasked warning, got {warnings}")

    def test_static_analysis_baseline_metrics_and_markdown(self):
        """TST-PRO-123.2: Verify sprint_metrics captures Detekt/Lint baseline counts, deltas, and markdown."""
        repo_root = Path(self.test_dir) / "repo"
        (repo_root / "app").mkdir(parents=True)
        (repo_root / "app" / "detekt-baseline.xml").write_text("<ID>a</ID>\n<ID>b</ID>\n", encoding="utf-8")
        (repo_root / "app" / "lint-baseline.xml").write_text('<issue id="x"/>\n', encoding="utf-8")
        history = [{"static_analysis": {"detekt_baseline_count": 5, "lint_baseline_count": 3}}]
        metrics = parse_sprint_gate_metrics([], {"id": 460, "name": "Sprint 2026-SA"}, history=history, repo_root=repo_root)
        sa = metrics.get("static_analysis")
        self.assertIsNotNone(sa)
        self.assertEqual(sa["detekt_baseline_count"], 2)
        self.assertEqual(sa["lint_baseline_count"], 1)
        self.assertEqual(sa["detekt_delta"], -3)
        self.assertEqual(sa["lint_delta"], -2)
        md = format_metrics_markdown(metrics, history=history)
        self.assertIn("Static Analysis Baseline Ratchet", md)
        self.assertIn("-3", md)
        self.assertIn("-2", md)

    def test_extended_verdict_synonyms_adf_and_role_filtering(self):
        """TST-PRO-128.1: Parse APPROVED/FREIGABE/REWORK/FAIL in plain text & ADF while ignoring non-reviewer authors."""
        adf_rework = {
            "type": "doc",
            "version": 1,
            "content": [{"type": "paragraph", "content": [{"type": "text", "text": "[ROLE: agent2] REWORK needed."}]}],
        }
        adf_freigabe = {
            "type": "doc",
            "version": 1,
            "content": [{"type": "paragraph", "content": [{"type": "text", "text": "[ROLE: agent2] Freigabe erteilt."}]}],
        }
        comments = [
            {"author": {"displayName": "Some Dev"}, "body": "Approved by peer, please pass."},
            {"author": {"displayName": "Agent 2"}, "body": "Approved: Gate 1 clean."},
            {"author": {"displayName": "Agent 2"}, "body": adf_rework},
            {"author": {"displayName": "Agent 2"}, "body": "Gate FAIL due to missing test."},
            {"author": {"displayName": "Agent 2"}, "body": adf_freigabe},
        ]
        self.assertEqual(parse_verdicts_from_comments(comments), ["PASS", "REVISION", "REVISION", "PASS"])

    def test_end_to_end_ftpr_additive_preserves_gates_1_to_5_overall_ftpr(self):
        """TST-PRO-128.2: Additive end_to_end_ftpr_percent (Gates 1-6) preserves Gate 1-5 overall_ftpr_percent and plausibility warnings."""
        subtasks = []
        for i in range(20):
            g = (i % 5) + 1
            stage_name = ["Analysis", "Req & Test Spec", "Impl-Plan", "Implementation", "Test"][g - 1]
            subtasks.append({
                "fields": {"summary": f"[{stage_name}] Sub {i}", "status": {"name": "Erledigt"}},
                "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] APPROVED"}],
            })
        parent_issues = [
            {
                "key": "ATT-950",
                "fields": {
                    "summary": "Gate 1-5 100% but Gate 6 bounced",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "Medium"},
                    "customfield_10016": 2.0,
                    "comment": {"comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Stage 6 Final Review (Agent) BOUNCE (1/3): Miss."}]},
                    "subtasks": subtasks,
                },
            }
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 470, "name": "Sprint 2026-E2E"})
        qg = metrics["quality_gates"]
        self.assertEqual(qg["overall_ftpr_percent"], 100.0)
        self.assertEqual(qg["end_to_end_ftpr_percent"], round((20 / 21) * 100.0, 1))
        self.assertTrue(any("PA 4.1 Plausibility Warning" in w for w in metrics["plausibility_warnings"]))
        md = format_metrics_markdown(metrics)
        self.assertIn("End-to-End Gate FTPR (Gates 1–6)", md)

    def test_multi_signal_risk_distribution_classification(self):
        """TST-PRO-128.3: Derive risk_distribution from severity-* labels, summary tags, and Stage 1 Risk Rating before priority fallback."""
        repo_root = Path(self.test_dir) / "risk_repo"
        ana_dir = repo_root / "docs" / "engineering" / "analysis"
        ana_dir.mkdir(parents=True)
        (ana_dir / "ATT-963_analysis.md").write_text("**Risk Rating**: **Low** (1 SP)\n", encoding="utf-8")

        parent_issues = [
            {"key": "ATT-961", "fields": {"summary": "Bug A", "status": {"name": "Erledigt"}, "priority": {"name": "Medium"}, "labels": ["severity-critical"], "subtasks": []}},
            {"key": "ATT-962", "fields": {"summary": "[High] Feature B", "status": {"name": "Erledigt"}, "priority": {"name": "Medium"}, "labels": [], "subtasks": []}},
            {"key": "ATT-963", "fields": {"summary": "Doc tweak C", "status": {"name": "Erledigt"}, "priority": {"name": "Medium"}, "labels": [], "subtasks": []}},
            {"key": "ATT-964", "fields": {"summary": "Standard D", "status": {"name": "Erledigt"}, "priority": {"name": "Medium"}, "labels": [], "subtasks": []}},
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 471, "name": "Sprint 2026-Risk"}, repo_root=repo_root)
        self.assertEqual(metrics["risk_distribution"], {"Low": 1, "Medium": 1, "High": 1, "Highest": 1})

    def test_extended_german_english_bug_and_terminal_statuses(self):
        """TST-PRO-128.4: Recognize abgelehnt, rejected, geschlossen, resolved as terminal closed statuses."""
        parent_issues = [
            {"key": "ATT-971", "fields": {"summary": "Bug 1", "status": {"name": "Abgelehnt"}, "priority": {"name": "High"}, "issuetype": {"id": "10006", "name": "Bug"}, "labels": ["severity-major"], "subtasks": []}},
            {"key": "ATT-972", "fields": {"summary": "Bug 2", "status": {"name": "Rejected"}, "priority": {"name": "Medium"}, "issuetype": {"id": "10006", "name": "Bug"}, "labels": ["severity-minor"], "subtasks": []}},
            {"key": "ATT-973", "fields": {"summary": "Bug 3", "status": {"name": "Geschlossen"}, "priority": {"name": "Low"}, "issuetype": {"id": "10006", "name": "Bug"}, "labels": ["severity-cosmetic"], "subtasks": []}},
            {"key": "ATT-974", "fields": {"summary": "Bug 4", "status": {"name": "Resolved"}, "priority": {"name": "Medium"}, "issuetype": {"id": "10006", "name": "Bug"}, "labels": ["severity-minor"], "subtasks": []}},
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 472, "name": "Sprint 2026-Status"})
        pt = metrics["problem_trends"]
        self.assertEqual(pt["total_bugs"], 4)
        self.assertEqual(pt["closed_bugs"], 4)
        self.assertEqual(pt["open_bugs"], 0)
        self.assertEqual(pt["resolution_rate_percent"], 100.0)
        self.assertEqual(metrics["quality_gates"]["human_accepted_tickets"], 4)

    def test_verdict_negation_rubric_precedence_role_precedence_and_backtick_risk(self):
        """TST-PRO-128.1 / TST-PRO-128.3 / TST-PRO-128.4: Negated PASS, ATT-8856 rubric PASS, agent1 role precedence, TERMINAL_CLOSED_STATUSES unverified, and backticked Risk Rating."""
        self.assertEqual(parse_subtask_verdict_from_text("not approved"), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("non-PASS"), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("non-approved"), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("did not pass"), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("failed to pass"), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("keine freigabe"), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("nicht freigegeben"), "REVISION")
        att8856_comment = (
            "Gate 4 Independent Code Review PASS (ATT-8856, diff d518a72c..c588c61c):\n"
            "- [x] Extended Verdict Parsing (PASS/APPROVED/FREIGABE vs REVISION/REWORK/FAIL): Verified."
        )
        self.assertEqual(parse_subtask_verdict_from_text(att8856_comment), "PASS")

        quoted_agent1 = {
            "author": {"displayName": "Agent 1 (Implementer)"},
            "body": "[Automated comment by AI Agent 1 (Implementer)]\n\nAddressing [ROLE: agent2] feedback: GATE_VERDICT: PASS",
        }
        self.assertEqual(classify_comment_actor_role(quoted_agent1), "agent1")
        self.assertEqual(parse_verdicts_from_comments([quoted_agent1]), [])

        repo_root = Path(self.test_dir) / "backtick_risk_repo"
        ana_dir = repo_root / "docs" / "engineering" / "analysis"
        ana_dir.mkdir(parents=True)
        (ana_dir / "ATT-985_analysis.md").write_text("* **Risk Rating**: `LOW` (1 SP)\n", encoding="utf-8")
        issues = [
            {
                "key": "ATT-985",
                "fields": {
                    "summary": "Backtick risk and abgelehnt unverified subtask",
                    "status": {"name": "Erledigt"},
                    "priority": {"name": "Medium"},
                    "subtasks": [
                        {"fields": {"summary": "[Analysis] Zero comment", "status": {"name": "Abgelehnt"}}, "comments": []}
                    ],
                },
            }
        ]
        m = parse_sprint_gate_metrics(issues, {"id": 473, "name": "Sprint 2026-Bounce1"}, repo_root=repo_root)
        self.assertEqual(m["risk_distribution"], {"Low": 1, "Medium": 0, "High": 0, "Highest": 0})
        self.assertEqual(m["quality_gates"]["gates"]["gate_1"]["unverified"], 1)

    def test_r2_lead_line_negation_markdown_wrappers_and_multiline_verdict(self):
        """TST-PRO-128.1: R2 lead-line negation guard, markdown wrappers, multiline header, and body negation after explicit lead approval."""
        self.assertEqual(parse_subtask_verdict_from_text("Gate 4 not approved"), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("[Automated comment by AI Agent 2 (Auditor)]\n\nGate 4 - Not approved"), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("Gate 4 is not approved"), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("Gate 4 will not pass"), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("Gate 4 (Impl) - Rejected / Not Approved"), "REVISION")
        self.assertEqual(
            parse_subtask_verdict_from_text(
                "[Automated comment by AI Agent 2 (Auditor)]\n\nApproved: fixed issue where tests did not pass previously."
            ),
            "PASS",
        )
        self.assertEqual(parse_subtask_verdict_from_text("Gate 4: **PASS**"), "PASS")
        self.assertEqual(parse_subtask_verdict_from_text("**Verdict**: **PASS**"), "PASS")
        self.assertEqual(
            parse_subtask_verdict_from_text("Gate 4 Audit (ATT-8856):\nPASS\nDetails: checked PASS vs REVISION/REWORK/FAIL."),
            "PASS",
        )
        self.assertEqual(parse_subtask_verdict_from_text("Tests failed, did not pass checks."), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("GATE_VERDICT: PASS (fixed prior REVISION)"), "PASS")
        self.assertEqual(
            parse_subtask_verdict_from_text("Review note\nGATE_VERDICT: PASS\nChecked REVISION/REWORK/FAIL"),
            "PASS",
        )
        self.assertEqual(parse_subtask_verdict_from_text("non_PASS"), "REVISION")
        self.assertEqual(parse_subtask_verdict_from_text("Gate 4: __PASS__"), "PASS")
        self.assertEqual(parse_subtask_verdict_from_text("_APPROVED_"), "PASS")

    def test_gate3_implementation_plan_alias_and_zero_subtask_na_ftpr_and_backfill(self):
        """ATT-9499 / Findings M14 & M15: Match [Implementation Plan] at Gate 3, report None/N/A for 0/0 FTPR, and backfill human acceptance."""
        from sprint_metrics import refresh_human_acceptance_rates

        # 1. Both [Impl-Plan] and [Implementation Plan] (plus bounce suffixes) map to Gate 3
        self.assertEqual(identify_gate_number("[Impl-Plan] Design sync"), 3)
        self.assertEqual(identify_gate_number("[Implementation Plan] Design sync"), 3)
        self.assertEqual(identify_gate_number("[Implementation Plan - Bounce 2] Design sync"), 3)

        # 2. Gate with 0 evaluated subtasks reports None (rendered N/A), never fabricated 100.0%
        issues = [
            {
                "key": "ATT-9901",
                "fields": {
                    "summary": "Ticket with Implementation Plan subtask only",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "Medium"},
                    "subtasks": [
                        {
                            "fields": {"summary": "[Implementation Plan] Atomic steps", "status": {"name": "Erledigt"}},
                            "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] GATE_VERDICT: PASS"}],
                        }
                    ],
                },
            }
        ]
        m = parse_sprint_gate_metrics(issues, {"id": 464, "name": "2026-47.4"})
        g3 = m["quality_gates"]["gates"]["gate_3"]
        g1 = m["quality_gates"]["gates"]["gate_1"]
        self.assertEqual(g3["total_subtasks"], 1)
        self.assertEqual(g3["ftpr_percent"], 100.0)
        self.assertEqual(g1["total_subtasks"], 0)
        self.assertIsNone(g1["ftpr_percent"])
        md = format_metrics_markdown(m)
        self.assertIn("| Analysis (Gate 1) | 0 | 0 | 0 | *N/A* |", md)

        # 3. Sprint with zero evaluated subtasks reports overall_ftpr_percent = None (N/A)
        m_empty = parse_sprint_gate_metrics(
            [{"key": "ATT-9902", "fields": {"summary": "Empty", "status": {"name": "Zu erledigen"}, "subtasks": []}}],
            {"id": 465, "name": "2026-47.5"},
        )
        self.assertIsNone(m_empty["quality_gates"]["overall_ftpr_percent"])
        self.assertIn("*Overall Gate FTPR*: *N/A*", format_metrics_markdown(m_empty))

        # 4. Backfill/refresh updates flatlined 0.0% human_acceptance_rate_percent from terminal Jira statuses
        record_sprint_metrics(m, filepath=self.metrics_file)
        self.assertEqual(load_historical_metrics(filepath=self.metrics_file)[0]["quality_gates"]["human_acceptance_rate_percent"], 0.0)

        def fake_fetch(s_id, s_name):
            self.assertEqual(s_id, 464)
            return [
                {"key": "ATT-9901", "fields": {"summary": "Ticket 1", "status": {"name": "Erledigt"}, "issuetype": {"subtask": False}}},
                {"key": "ATT-9902", "fields": {"summary": "Ticket 2", "status": {"name": "Erledigt"}, "issuetype": {"subtask": False}}},
                {"key": "ATT-9903", "fields": {"summary": "Ticket 3", "status": {"name": "Final Review (Human)"}, "issuetype": {"subtask": False}}},
                {"key": "ATT-9904", "fields": {"summary": "Review & Retro - 2026-47.4", "status": {"name": "Erledigt"}, "issuetype": {"subtask": False}}},
            ]

        updated = refresh_human_acceptance_rates(fake_fetch, filepath=self.metrics_file)
        self.assertEqual(len(updated), 1)
        self.assertEqual(updated[0]["accepted"], 2)
        self.assertEqual(updated[0]["total"], 3)
        self.assertEqual(updated[0]["new_rate"], 66.7)
        reloaded = load_historical_metrics(filepath=self.metrics_file)[0]
        self.assertEqual(reloaded["quality_gates"]["human_acceptance_rate_percent"], 66.7)
        self.assertEqual(reloaded["quality_gates"]["human_accepted_tickets"], 2)

    def test_tst_pro_139_2_refresh_human_acceptance_preserves_product_titles_mentioning_review_and_retro(self):
        """TST-PRO-139.2: Product tickets mentioning 'Review & Retro' mid-title are counted, while ceremony retros are excluded."""
        from sprint_metrics import (
            is_ceremony_retro_ticket,
            is_per_schicht_retro_ceremony_ticket,
            is_weekly_retro_ticket,
            parse_sprint_gate_metrics,
            record_sprint_metrics,
            refresh_human_acceptance_rates,
        )

        m = parse_sprint_gate_metrics(
            [{"key": "ATT-9800", "fields": {"summary": "Schicht Retro Lifecycle: Auto-Close Review & Retro", "status": {"name": "Zu erledigen"}, "subtasks": []}}],
            {"id": 486, "name": "2026-11-27_01_Früh"},
        )
        record_sprint_metrics(m, filepath=self.metrics_file)

        def fake_fetch(_s_id, _s_name):
            return [
                {
                    "key": "ATT-9800",
                    "fields": {
                        "summary": "Schicht Retro Lifecycle (ATT-9728 Follow-up): Auto-Close Per-Schicht Review & Retro After Rollup",
                        "status": {"name": "Erledigt"},
                        "issuetype": {"name": "Verbesserung", "subtask": False},
                    },
                },
                {
                    "key": "ATT-9784",
                    "fields": {
                        "summary": "Review & Retro - Schicht 2026-11-27_01_Früh",
                        "status": {"name": "Erledigt"},
                        "issuetype": {"name": "Feature", "subtask": False},
                    },
                },
                {
                    "key": "ATT-8223",
                    "fields": {
                        "summary": "Wochen Review & Retro - 2026-KW47",
                        "status": {"name": "Zu erledigen"},
                        "issuetype": {"name": "Verbesserung", "subtask": False},
                        "labels": ["weekly-retro"],
                    },
                },
            ]

        updated = refresh_human_acceptance_rates(fake_fetch, filepath=self.metrics_file)
        self.assertEqual(len(updated), 1)
        self.assertEqual(updated[0]["accepted"], 1)
        self.assertEqual(updated[0]["total"], 1)
        self.assertEqual(updated[0]["new_rate"], 100.0)

        self.assertFalse(is_ceremony_retro_ticket({"fields": {"summary": "Fix Review & Retro auto-close", "issuetype": {"name": "Bug", "subtask": False}}}))
        self.assertTrue(is_per_schicht_retro_ceremony_ticket({"fields": {"summary": "Review & Retro ", "issuetype": {"name": "Feature", "subtask": False}}}))
        self.assertFalse(is_per_schicht_retro_ceremony_ticket({"fields": {"summary": "Review & Retro - 2026-KW48", "issuetype": {"name": "Verbesserung", "subtask": False}}}))
        self.assertTrue(is_weekly_retro_ticket({"fields": {"summary": "Wochen Review & Retro - 2026-KW48", "labels": ["weekly-retro"]}}))
        # Operational weekly review/audit/sweep/test-suite tickets with (YYYY-KWxx) MUST NOT be misclassified as retro ceremonies
        for operational_summary, operational_labels in [
            ("Weekly Full Test Suite, Static Analysis & Finding Remediation (2026-KW48)", ["process", "tier-c", "verification", "weekly-review", "weekly-test-suite"]),
            ("Weekly Multi-OS & 9-Language Emulator UI Verification Sweep (2026-KW48)", ["emulator-sweep", "localization", "process", "tier-c", "weekly-review"]),
            ("Weekly Dual-Vendor Gemini and Claude ASPICE 4.0 Cross-Audit (2026-KW48)", ["aspice-audit", "dual-vendor", "process", "tier-c", "weekly-review"]),
        ]:
            issue = {"fields": {"summary": operational_summary, "labels": operational_labels, "issuetype": {"name": "Verbesserung", "subtask": False}}}
            self.assertFalse(is_weekly_retro_ticket(issue), f"Must not classify as weekly retro: {operational_summary}")
            self.assertFalse(is_ceremony_retro_ticket(issue), f"Must not classify as ceremony retro: {operational_summary}")

    def test_sprint_metrics_po_acceptance_followup_split_and_comment_coverage(self):
        """PO Acceptance stats in sprint_metrics track linked follow-ups (clean/refinement/bug) & [PO Review Comment] coverage."""
        from sprint_metrics import refresh_human_acceptance_rates

        followup_types = {"ATT-9951": "Verbesserung", "ATT-9952": "Bug"}
        parent_issues = [
            {
                "key": "ATT-9940",
                "fields": {
                    "summary": "Clean ticket",
                    "status": {"name": "Erledigt"},
                    "issuelinks": [],
                    "comment": {"comments": [{"body": "[PO Review Comment]: Verified on Pixel 10, works cleanly."}]},
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-9941",
                "fields": {
                    "summary": "Accepted with refinement",
                    "status": {"name": "Erledigt"},
                    "issuelinks": [{"inwardIssue": {"key": "ATT-9951", "fields": {"issuetype": {"name": "Verbesserung"}}}}],
                    "comment": {"comments": [{"body": "[PO Review Comment]: Accepted; follow-up ATT-9951 filed for contrast."}]},
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-9942",
                "fields": {
                    "summary": "Accepted with bug escape",
                    "status": {"name": "Erledigt"},
                    "issuelinks": [{"inwardIssue": {"key": "ATT-9952", "fields": {"issuetype": {"name": "Bug"}}}}],
                    "comment": {"comments": [{"body": "Agent comment only"}]},
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-9943",
                "fields": {
                    "summary": "Still awaiting PO",
                    "status": {"name": "Final Review (Human)"},
                    "issuelinks": [],
                    "comment": {"comments": []},
                    "subtasks": [],
                },
            },
        ]

        m = parse_sprint_gate_metrics(
            parent_issues,
            {"id": 474, "name": "2026-11-22_01_Früh"},
            followup_issue_types_by_key=followup_types,
        )
        split = m["quality_gates"]["po_acceptance_split"]
        self.assertEqual(split, {
            "total_accepted": 3,
            "clean_accepted": 1,
            "accepted_with_refinement": 1,
            "accepted_with_bug_escape": 1,
            "with_po_comment": 2,
            "po_comment_coverage_percent": 66.7,
        })
        md = format_metrics_markdown(m)
        self.assertIn("PO Acceptance Breakdown", md)
        self.assertIn("Clean=1 | Refinement (Verbesserung/Feature)=1 | Bug Escape=1", md)
        self.assertIn("PO Comment Coverage=2/3 (66.7%)", md)

        # Verify refresh_human_acceptance_rates also persists po_acceptance_split
        record_sprint_metrics(m, filepath=self.metrics_file)
        updated = refresh_human_acceptance_rates(
            lambda sid, sname: parent_issues,
            filepath=self.metrics_file,
            followup_issue_types_by_key=followup_types,
        )
        self.assertEqual(updated[0]["po_acceptance_split"]["with_po_comment"], 2)
        reloaded = load_historical_metrics(filepath=self.metrics_file)[0]
        self.assertEqual(reloaded["quality_gates"]["po_acceptance_split"]["accepted_with_bug_escape"], 1)

    def test_small_n_overall_ftpr_suppresses_false_spc_alert_and_evaluates_e2e_ftpr(self):
        """ATT-9848 AC-1: N < 8 Gate 1-5 subtasks tag OVERALL_FTPR Insufficient Sample without false SPC alert while evaluating E2E FTPR & N >= 8."""
        history = [
            {
                "process_version": "aaa-v2",
                "quality_gates": {
                    "overall_ftpr_percent": 62.0,
                    "end_to_end_ftpr_percent": 75.0,
                    "total_subtasks_evaluated": 40,
                    "total_e2e_evaluated": 55,
                    "human_acceptance_rate_percent": 100.0,
                },
                "throughput": {"total_tickets": 15, "completed_tickets": 15, "completed_story_points": 35.0},
            },
            {
                "process_version": "aaa-v2",
                "quality_gates": {
                    "overall_ftpr_percent": 64.0,
                    "end_to_end_ftpr_percent": 78.0,
                    "total_subtasks_evaluated": 38,
                    "total_e2e_evaluated": 52,
                    "human_acceptance_rate_percent": 100.0,
                },
                "throughput": {"total_tickets": 14, "completed_tickets": 14, "completed_story_points": 33.0},
            },
        ]

        # 1. N=1 and N=4 at 0.0% Gate 3 FTPR with healthy E2E FTPR (>= 8 E2E samples) -> NO false PA 4.2 Special Cause alert
        for n_sub in (1, 4):
            curr_small = {
                "process_version": "aaa-v2",
                "sprint_name": f"2026-11-27_n{n_sub}",
                "quality_gates": {
                    "overall_ftpr_percent": 0.0,
                    "end_to_end_ftpr_percent": 73.7,
                    "total_subtasks_evaluated": n_sub,
                    "total_e2e_evaluated": 15 + n_sub,
                    "human_acceptance_rate_percent": 100.0,
                    "gates": {f"gate_{g}": {"name": f"Gate {g}", "total_subtasks": 0, "passed_first_time": 0, "revisions": 0} for g in range(1, 7)},
                    "swiss_cheese": {},
                },
                "throughput": {"total_tickets": 15, "completed_tickets": 15, "completion_rate_percent": 100.0, "completed_story_points": 41.0},
            }
            spc_small = calculate_spc_limits(history, current_metrics=curr_small)
            self.assertEqual(spc_small["warnings"], [], f"Unexpected alert for n={n_sub}: {spc_small['warnings']}")
            lim = spc_small["limits"]["overall_ftpr"]
            self.assertTrue(lim.get("small_sample"))
            self.assertEqual(lim.get("sample_n"), n_sub)
            self.assertEqual(lim.get("status_note"), f"Insufficient Sample (n={n_sub})")
            self.assertFalse(spc_small["limits"]["end_to_end_ftpr"].get("small_sample", False))

            md = format_metrics_markdown(curr_small, spc=spc_small)
            self.assertIn(f"* *OVERALL_FTPR*: Insufficient Sample (n={n_sub})", md)
            self.assertIn("In Statistical Control", md)

        # 2. Genuine degradation on E2E FTPR (n_e2e >= 8) MUST still trigger PA 4.2 Special Cause Variation
        curr_bad_e2e = {
            "process_version": "aaa-v2",
            "quality_gates": {
                "overall_ftpr_percent": 0.0,
                "end_to_end_ftpr_percent": 20.0,
                "total_subtasks_evaluated": 4,
                "total_e2e_evaluated": 19,
                "human_acceptance_rate_percent": 100.0,
            },
            "throughput": {"total_tickets": 15, "completed_tickets": 15, "completed_story_points": 41.0},
        }
        spc_bad_e2e = calculate_spc_limits(history, current_metrics=curr_bad_e2e)
        self.assertTrue(
            any("Special Cause Variation on END_TO_END_FTPR" in w for w in spc_bad_e2e["warnings"]),
            spc_bad_e2e["warnings"],
        )
        self.assertFalse(any("OVERALL_FTPR" in w for w in spc_bad_e2e["warnings"]))

        # 3. N >= 8 (N=8) Gate 1-5 degradation MUST still fire PA 4.2 Special Cause Variation on OVERALL_FTPR
        curr_n8 = {
            "process_version": "aaa-v2",
            "quality_gates": {
                "overall_ftpr_percent": 0.0,
                "end_to_end_ftpr_percent": 75.0,
                "total_subtasks_evaluated": 8,
                "total_e2e_evaluated": 24,
                "human_acceptance_rate_percent": 100.0,
            },
            "throughput": {"total_tickets": 15, "completed_tickets": 15, "completed_story_points": 41.0},
        }
        spc_n8 = calculate_spc_limits(history, current_metrics=curr_n8)
        self.assertTrue(
            any("Special Cause Variation on OVERALL_FTPR" in w for w in spc_n8["warnings"]),
            spc_n8["warnings"],
        )

    def test_completed_velocity_excludes_unmerged_final_review_agent_wip(self):
        """ATT-9848 AC-2: Exclude unmerged Final Review (Agent) WIP from completed_tickets and completed_story_points."""
        parent_issues = [
            {
                "key": f"ATT-97{i:02d}",
                "fields": {
                    "summary": f"Merged Ticket {i}",
                    "status": {"name": "Erledigt" if i < 2 else "Final Review (Human)"},
                    "priority": {"name": "Medium"},
                    "customfield_10016": 3.0 if i < 11 else 2.0,  # 11*3 + 4*2 = 41.0 SP
                    "subtasks": [],
                },
            }
            for i in range(15)
        ] + [
            {
                "key": "ATT-9791",
                "fields": {
                    "summary": "Unmerged WIP in Stage 6",
                    "status": {"name": "Final Review (Agent)"},
                    "priority": {"name": "Medium"},
                    "customfield_10016": 2.0,
                    "subtasks": [],
                },
            }
        ]

        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 488, "name": "2026-11-27_03_Nacht"})
        tp = metrics["throughput"]
        self.assertEqual(tp["total_tickets"], 16)
        self.assertEqual(tp["completed_tickets"], 15)
        self.assertEqual(tp["total_story_points"], 43.0)
        self.assertEqual(tp["completed_story_points"], 41.0)
        self.assertEqual(tp["completion_rate_percent"], round((15 / 16) * 100.0, 1))

    def test_po_review_comment_detection_adf_and_plain_text_with_backfill(self):
        """ATT-9897 AC-2: Detect PO Review (YYYY-MM-DD...) in Jira v3 ADF and plain text, and refresh with record_filter."""
        from sprint_metrics import classify_po_acceptance_buckets, has_po_review_comment, refresh_human_acceptance_rates

        adf_fixversion = {
            "type": "doc",
            "version": 1,
            "content": [
                {"type": "paragraph", "content": [{"type": "text", "text": "[Automated comment by AI Coordinator]"}]},
                {
                    "type": "paragraph",
                    "content": [
                        {"type": "text", "text": "PO Review "},
                        {"type": "text", "text": "(2026-11-28, FixVersion V5.0.0): Checked on Pixel 10, i.O."},
                    ],
                },
            ],
        }
        adf_deferred = {
            "type": "doc",
            "version": 1,
            "content": [
                {"type": "paragraph", "content": [{"type": "text", "text": "PO Review (2026-11-29): Deferred to Pixel 10 field test."}]}
            ],
        }

        issues = [
            {
                "key": "ATT-9806",
                "fields": {
                    "summary": "Accepted with FixVersion ADF",
                    "status": {"name": "Erledigt"},
                    "issuetype": {"name": "Verbesserung", "subtask": False},
                    "issuelinks": [],
                    "comment": {"comments": [{"body": adf_fixversion}]},
                },
            },
            {
                "key": "ATT-9807",
                "fields": {
                    "summary": "Accepted with plain PO Review comment",
                    "status": {"name": "Erledigt"},
                    "issuetype": {"name": "Bug", "subtask": False},
                    "issuelinks": [],
                    "comment": {"comments": [{"body": "PO Review (2026-11-28, FixVersion V5.0.0): Verified."}]},
                },
            },
            {
                "key": "ATT-9808",
                "fields": {
                    "summary": "Accepted with date-only ADF PO Review",
                    "status": {"name": "Erledigt"},
                    "issuetype": {"name": "Feature", "subtask": False},
                    "issuelinks": [],
                    "comment": {"comments": [{"body": adf_deferred}]},
                },
            },
            {
                "key": "ATT-9809",
                "fields": {
                    "summary": "Accepted without PO review comment",
                    "status": {"name": "Erledigt"},
                    "issuetype": {"name": "Bug", "subtask": False},
                    "issuelinks": [],
                    "comment": {"comments": [{"body": "[STAGE6-PROVENANCE vendor=google] PASS"}]},
                },
            },
        ]

        self.assertTrue(has_po_review_comment(issues[0]))
        self.assertTrue(has_po_review_comment(issues[1]))
        self.assertTrue(has_po_review_comment(issues[2]))
        self.assertFalse(has_po_review_comment(issues[3]))

        split = classify_po_acceptance_buckets(issues, followup_issue_types_by_key={})
        self.assertEqual(split["total_accepted"], 4)
        self.assertEqual(split["with_po_comment"], 3)
        self.assertEqual(split["po_comment_coverage_percent"], 75.0)

        # Verify refresh_human_acceptance_rates excludes German Subtask even if subtask=False and honors record_filter
        m_old = parse_sprint_gate_metrics(
            [{"key": "ATT-1", "fields": {"summary": "Old", "status": {"name": "Final Review (Human)"}, "subtasks": []}}],
            {"id": 470, "name": "2026-11-21_03_Nacht"},
        )
        m_new = parse_sprint_gate_metrics(
            [{"key": "ATT-9806", "fields": {"summary": "New", "status": {"name": "Final Review (Human)"}, "subtasks": []}}],
            {"id": 490, "name": "2026-11-28_02_Spät"},
        )
        record_sprint_metrics(m_old, filepath=self.metrics_file)
        record_sprint_metrics(m_new, filepath=self.metrics_file)

        fetched_ids = []

        def fake_fetch(s_id, _s_name):
            fetched_ids.append(s_id)
            return [
                issues[0],
                {"key": "ATT-SUB", "fields": {"summary": "[Impl-Plan] Sub", "status": {"name": "Erledigt"}, "issuetype": {"name": "Subtask"}}},
            ]

        updated = refresh_human_acceptance_rates(
            fake_fetch,
            filepath=self.metrics_file,
            record_filter=lambda r: r.get("sprint_id") == 490,
        )
        self.assertEqual(fetched_ids, [490])
        self.assertEqual(len(updated), 1)
        self.assertEqual(updated[0]["accepted"], 1)
        self.assertEqual(updated[0]["total"], 1)
        self.assertEqual(updated[0]["po_acceptance_split"]["with_po_comment"], 1)
        self.assertEqual(updated[0]["po_acceptance_split"]["po_comment_coverage_percent"], 100.0)

    def test_is_weekly_retro_ticket_kw_operational_vs_ceremony_edge_cases(self):
        """ATT-9886: (YYYY-KWxx) / KWxx operational tickets return False while weekly retro ceremonies return True."""
        from sprint_metrics import is_ceremony_retro_ticket, is_weekly_retro_ticket

        operational_titles = [
            ("Weekly Full Test Suite (2026-KW49)", ["weekly-review", "weekly-test-suite"]),
            ("Weekly Multi-OS & 9-Language Emulator Sweep (2026-KW49)", ["emulator-sweep", "weekly-review"]),
            ("Weekly Holistic Code & Architecture Review (2026-KW49)", ["code-review", "weekly-review"]),
            ("Weekly Dual-Vendor Gemini and Claude ASPICE 4.0 Cross-Audit (KW49)", []),
            # ATT-10426: operational summaries containing KWnn + retro-review / retroactive / retro mid-sentence
            (
                "Harden Stage 6 second-vendor resilience: Opus (M402) fallback before Gemini, controlled fallback-reason enum, mandatory provenance fields & KW49 tier-a retro-review (Q49-01/Q49-02)",
                ["claude-audit", "dual-vendor", "process", "qa-sample-2026-kw49", "severity-major", "tier-c"],
            ),
            ("Schedule retroactive 2026-KW49 tier-a audit follow-ups", ["process", "tier-c"]),
            ("Retro-review of KW49 fallback provenance verdicts", ["process", "tier-c"]),
            ("KW49 retro-review cleanup for fallback verdicts", ["process", "tier-c"]),
            ("Fix retrospective 2026-KW50 chart export regression", ["severity-major", "tier-b"]),
            ("Retrospective data migration for KW49 workout summaries", ["tier-b"]),
        ]
        for summary, labels in operational_titles:
            issue = {"fields": {"summary": summary, "labels": labels, "issuetype": {"name": "Verbesserung", "subtask": False}}}
            self.assertFalse(is_weekly_retro_ticket(issue), f"Operational ticket misclassified as weekly retro: {summary}")
            self.assertFalse(is_ceremony_retro_ticket(issue), f"Operational ticket misclassified as ceremony retro: {summary}")

        ceremony_titles = [
            "Wochen Review & Retro - 2026-KW49",
            "Wochen Review & Retro - 2026-KW50",
            "Weekly Review & Retro (2026-KW49)",
            "Weekly Review and Retro - KW49",
            "Review & Retro - 2026-KW48",
            "Sprint Retrospective (2026-KW49)",
            "Weekly Retro - KW49",
            "Wochen Retro - 2026-KW50 (07.12. - 14.12.2026)",
            "KW49 Retro",
            "2026-KW50 Weekly Retro",
        ]
        for summary in ceremony_titles:
            issue = {"fields": {"summary": summary, "labels": [], "issuetype": {"name": "Verbesserung", "subtask": False}}}
            self.assertTrue(is_weekly_retro_ticket(issue), f"Weekly retro ceremony missed: {summary}")
            self.assertTrue(is_ceremony_retro_ticket(issue), f"Ceremony retro missed: {summary}")

    @tst("TST-PRO-141.3")
    def test_tst_pro_141_3_metrics_surfaces_open_po_session_deviations(self):
        """TST-PRO-141.3 / ATT-9516: parse_sprint_gate_metrics & format_metrics_markdown surface NOT_PERFORMED PO sessions."""
        import json

        with tempfile.TemporaryDirectory() as tmpdir:
            rev_dir = os.path.join(tmpdir, "docs", "engineering", "reviews")
            os.makedirs(rev_dir, exist_ok=True)
            with open(os.path.join(rev_dir, "po_sessions.jsonl"), "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW48", "status": "NOT_PERFORMED", "deviation": "PO session not performed"}) + "\n")

            metrics = parse_sprint_gate_metrics(
                [],
                {"id": 496, "name": "2026-11-30_02_Spät"},
                now=datetime.datetime(2026, 11, 30, 12, 0, tzinfo=datetime.timezone.utc),
                repo_root=tmpdir,
            )
            self.assertEqual(len(metrics.get("open_po_deviations", [])), 1)
            md = format_metrics_markdown(metrics)
            self.assertIn("OPEN DEVIATION (2026-KW48)", md)
            self.assertIn("NOT_PERFORMED", md)

    @tst("TST-PRO-141.3")
    def test_tst_pro_141_3_metrics_handles_missing_week_deviation_md_and_dedup(self):
        """TST-PRO-141.3 / ATT-9516: sprint_metrics delegates open PO deviations to po_weekly_session (missing_prior_week, po_deviation_*.md, iso_week dedup)."""
        import json

        with tempfile.TemporaryDirectory() as tmpdir:
            rev_dir = os.path.join(tmpdir, "docs", "engineering", "reviews")
            os.makedirs(rev_dir, exist_ok=True)
            with open(os.path.join(rev_dir, "po_sessions.jsonl"), "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW46", "status": "NOT_PERFORMED", "deviation": "Deferred"}) + "\n")
                f.write(json.dumps({"iso_week": "2026-KW46", "status": "APPROVED", "minutes": 30}) + "\n")
                f.write(json.dumps({"iso_week": "2026-KW47", "status": "APPROVED", "minutes": 25}) + "\n")
            with open(os.path.join(rev_dir, "po_deviation_2026-KW45.md"), "w", encoding="utf-8") as f:
                f.write("# PO Deviation 2026-KW45\n")

            metrics = parse_sprint_gate_metrics(
                [],
                {"id": 496, "name": "2026-11-30_02_Spät"},
                now=datetime.datetime(2026, 11, 30, 12, 0, tzinfo=datetime.timezone.utc),
                repo_root=tmpdir,
            )
            by_w = {d["iso_week"]: d for d in metrics.get("open_po_deviations", [])}
            self.assertNotIn("2026-KW46", by_w)
            self.assertIn("2026-KW45", by_w)
            self.assertIn("2026-KW48", by_w)
            self.assertEqual(by_w["2026-KW48"]["source"], "missing_prior_week")

    def test_classify_po_acceptance_buckets_followup_vs_beifang_links(self):
        """ATT-9965: Recognize Follow-up (10038) & legacy Relates+po-review-followup while ignoring Beifang (10039) & review-beifang."""
        from sprint_metrics import classify_po_acceptance_buckets

        issues = [
            # 1. Dedicated Follow-up link (Bug) without po-review-followup in followup_types -> Bug Escape
            {
                "key": "ATT-9001",
                "fields": {
                    "issuelinks": [
                        {
                            "type": {"name": "Follow-up", "inward": "has follow-up", "outward": "is follow-up of "},
                            "inwardIssue": {"key": "ATT-9011", "fields": {"issuetype": {"name": "Bug"}}},
                        }
                    ],
                    "comment": {"comments": [{"body": "PO Review (2026-12-01, FixVersion V5.0.0): Bug filed."}]},
                },
            },
            # 2. Dedicated Follow-up link (Verbesserung) -> Accepted with Refinement
            {
                "key": "ATT-9002",
                "fields": {
                    "issuelinks": [
                        {
                            "type": {"name": "Follow-up", "inward": "has follow-up", "outward": "is follow-up of "},
                            "inwardIssue": {"key": "ATT-9012", "fields": {"issuetype": {"name": "Verbesserung"}}},
                        }
                    ],
                    "comment": {"comments": [{"body": "PO Review (2026-12-01, FixVersion V5.0.0): Refinement."}]},
                },
            },
            # 3. Dedicated Beifang link (even with Bug issuetype!) -> MUST remain Clean Accepted
            {
                "key": "ATT-9003",
                "fields": {
                    "issuelinks": [
                        {
                            "type": {"name": "Beifang", "inward": "has unrelated sighting", "outward": "spotted during review of"},
                            "inwardIssue": {
                                "key": "ATT-9013",
                                "fields": {"issuetype": {"name": "Bug"}, "labels": ["review-beifang"]},
                            },
                        }
                    ],
                    "comment": {"comments": [{"body": "PO Review (2026-12-01, FixVersion V5.0.0): Clean."}]},
                },
            },
            # 4. Legacy Relates link + review-beifang-only (no po-review-followup) -> MUST remain Clean Accepted
            {
                "key": "ATT-9004",
                "fields": {
                    "issuelinks": [
                        {
                            "type": {"name": "Relates"},
                            "inwardIssue": {
                                "key": "ATT-9014",
                                "fields": {"issuetype": {"name": "Bug"}, "labels": ["review-beifang"]},
                            },
                        }
                    ],
                    "comment": {"comments": [{"body": "PO Review (2026-12-01, FixVersion V5.0.0): Clean."}]},
                },
            },
            # 5. Legacy Relates link + po-review-followup (in followup_types) -> Accepted with Refinement
            {
                "key": "ATT-9005",
                "fields": {
                    "issuelinks": [
                        {
                            "type": {"name": "Relates"},
                            "outwardIssue": {"key": "ATT-9015", "fields": {"issuetype": {"name": "Feature"}}},
                        }
                    ],
                    "comment": {"comments": [{"body": "PO Review (2026-12-01, FixVersion V5.0.0): Feature follow-up."}]},
                },
            },
            # 6. Follow-up child itself accepted later (only outwardIssue pointing to reviewed parent) -> Clean Accepted
            {
                "key": "ATT-9012",
                "fields": {
                    "issuelinks": [
                        {
                            "type": {"name": "Follow-up", "inward": "has follow-up", "outward": "is follow-up of "},
                            "outwardIssue": {"key": "ATT-9002", "fields": {"issuetype": {"name": "Bug"}}},
                        }
                    ],
                    "comment": {"comments": [{"body": "PO Review (2026-12-02, FixVersion V5.0.0): Verified."}]},
                },
            },
        ]

        # With explicit followup_types dict (containing only legacy Relates key ATT-9015)
        split = classify_po_acceptance_buckets(issues, followup_issue_types_by_key={"ATT-9015": "Feature"})
        self.assertEqual(split, {
            "total_accepted": 6,
            "clean_accepted": 3,
            "accepted_with_refinement": 2,
            "accepted_with_bug_escape": 1,
            "with_po_comment": 6,
            "po_comment_coverage_percent": 100.0,
        })

        # Even with followup_issue_types_by_key=None, Beifang & review-beifang-only MUST still be ignored!
        split_no_map = classify_po_acceptance_buckets(issues, followup_issue_types_by_key=None)
        self.assertEqual(split_no_map["clean_accepted"], 3)
        self.assertEqual(split_no_map["accepted_with_refinement"], 2)
        self.assertEqual(split_no_map["accepted_with_bug_escape"], 1)

    @tst("TST-PRO-038.1")
    @tst("TST-PRO-122.3")
    def test_retired_gates_excluded_from_swiss_cheese_and_gate3_separated_from_overall_ftpr(self):
        """ATT-10128 / C49-08: Retired null-sample gates emit None escape_rate_p, never duplicate gate_4==gate_5, do not zero out Swiss Cheese, and separate gate_3_ftpr from active-gate overall_ftpr."""
        from sprint_metrics import recompute_process_metrics_record

        # Reproduce KW49 row 72 (2026-12-05_01_Früh): Gate 3 has 0/2 PASS (0.0%), Gate 6 has 11/14 PASS (78.6%, 4 bounces),
        # while Gates 1, 2, 4, 5 are retired (0 subtasks).
        parent_issues = []
        for idx in range(14):
            comments = (
                [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Stage 6 Final Review (Agent) BOUNCE (1/5): Fix."}]
                if idx < 3
                else [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Stage 6 Final Review (Agent) PASS: OK."}]
            )
            if idx == 0:
                comments.append({"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] Stage 6 Final Review (Agent) BOUNCE (2/5): Fix 2."})
            subtasks = []
            if idx < 2:
                subtasks = [
                    {
                        "fields": {"summary": f"[Impl-Plan] T{idx}", "status": {"name": "Erledigt"}},
                        "comments": [
                            {"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] GATE_VERDICT: REVISION"},
                            {"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] GATE_VERDICT: PASS"},
                        ],
                    }
                ]
            parent_issues.append({
                "key": f"ATT-100{idx:02d}",
                "fields": {
                    "summary": f"Ticket {idx}",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "Medium"},
                    "customfield_10016": 2.0,
                    "comment": {"comments": comments},
                    "subtasks": subtasks,
                },
            })

        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 510, "name": "2026-12-05_01_Früh"})
        qg = metrics["quality_gates"]
        gates = qg["gates"]
        sc = qg["swiss_cheese"]

        # Retired gates (1, 2, 4, 5) are inactive with None FTPR & None escape_rate_p (no gate_4 == gate_5 duplication)
        for gk in ("gate_1", "gate_2", "gate_4", "gate_5"):
            self.assertFalse(gates[gk]["active"])
            self.assertIsNone(gates[gk]["ftpr_percent"])
            self.assertIsNone(gates[gk]["escape_rate_p"])
        self.assertTrue(gates["gate_3"]["active"])
        self.assertTrue(gates["gate_6"]["active"])

        # Swiss Cheese excludes retired gates and produces non-zero cumulative escape product
        self.assertIsNone(sc["p1_analysis_escape"])
        self.assertIsNone(sc["p2_req_test_spec_escape"])
        self.assertEqual(sc["p3_impl_plan_escape"], 1.0)
        self.assertIsNone(sc["p4_implementation_escape"])
        self.assertIsNone(sc["p5_test_verification_escape"])
        self.assertEqual(sc["p6_final_review_agent_escape"], 0.214)
        self.assertEqual(sc["active_layers"], ["gate_3", "gate_6"])
        self.assertEqual(sc["retired_or_inactive_layers"], ["gate_1", "gate_2", "gate_4", "gate_5"])
        self.assertEqual(sc["theoretical_cumulative_escape_prob"], 0.214)

        # gate_3_ftpr_percent is cleanly separated from overall_ftpr_percent (11/16 = 68.8%)
        self.assertEqual(qg["gate_3_ftpr_percent"], 0.0)
        self.assertEqual(qg["gates_1_to_5_ftpr_percent"], 0.0)
        self.assertEqual(qg["overall_ftpr_percent"], 68.8)
        self.assertEqual(qg["overall_ftpr_scope"], "active_gates_e2e")
        self.assertEqual(qg["end_to_end_ftpr_percent"], 68.8)

        # Markdown separates Gate 3 FTPR from Overall Gate FTPR and displays N/A for retired layers
        md = format_metrics_markdown(metrics)
        self.assertIn("* *Overall Gate FTPR*: *68.8%* (evaluated across 16 active gate checks)", md)
        self.assertIn("* *Gate 3 FTPR (Tier-A Impl-Plan)*: *0.0%* (evaluated across 2 sub-tasks)", md)
        self.assertIn("| Implementation (Gate 4) | 0 | 0 | 0 | *N/A* | N/A |", md)
        self.assertIn("active layers: gate_3, gate_6", md)

        # SPC uses total_e2e_evaluated (n=16 >= 8) for active_gates_e2e overall_ftpr (not n=2 small_sample)
        hist = [
            {
                "process_version": "aaa-v2",
                "quality_gates": {
                    "overall_ftpr_percent": 72.0,
                    "overall_ftpr_scope": "active_gates_e2e",
                    "end_to_end_ftpr_percent": 72.0,
                    "total_subtasks_evaluated": 2,
                    "total_e2e_evaluated": 16,
                    "human_acceptance_rate_percent": 100.0,
                },
                "throughput": {"total_tickets": 14, "completed_tickets": 14, "completed_story_points": 28.0},
            }
        ]
        spc = calculate_spc_limits(hist, current_metrics=metrics)
        self.assertFalse(spc["limits"]["overall_ftpr"].get("small_sample", False))

        # recompute_process_metrics_record repairs an old degenerate record identically
        stale_rec = {
            "sprint_id": 510,
            "sprint_name": "2026-12-05_01_Früh",
            "quality_gates": {
                "overall_ftpr_percent": 0.0,
                "end_to_end_ftpr_percent": 68.8,
                "gates": {
                    "gate_1": {"total_subtasks": 0, "passed_first_time": 0, "revisions": 0, "escape_rate_p": 0.0},
                    "gate_2": {"total_subtasks": 0, "passed_first_time": 0, "revisions": 0, "escape_rate_p": 0.0},
                    "gate_3": {"total_subtasks": 2, "passed_first_time": 0, "revisions": 2, "escape_rate_p": 1.0},
                    "gate_4": {"total_subtasks": 0, "passed_first_time": 0, "revisions": 0, "escape_rate_p": 0.0952},
                    "gate_5": {"total_subtasks": 0, "passed_first_time": 0, "revisions": 0, "escape_rate_p": 0.0952},
                    "gate_6": {"total_tickets": 14, "total_subtasks": 14, "passed_first_time": 11, "revisions": 3, "bounces": 4, "escape_rate_p": 0.214},
                },
                "swiss_cheese": {"theoretical_cumulative_escape_prob": 0.0},
            },
        }
        recomputed = recompute_process_metrics_record(stale_rec)
        self.assertEqual(recomputed["quality_gates"]["overall_ftpr_percent"], 68.8)
        self.assertEqual(recomputed["quality_gates"]["gate_3_ftpr_percent"], 0.0)
        self.assertIsNone(recomputed["quality_gates"]["gates"]["gate_4"]["escape_rate_p"])
        self.assertIsNone(recomputed["quality_gates"]["gates"]["gate_5"]["escape_rate_p"])
        self.assertEqual(recomputed["quality_gates"]["swiss_cheese"]["theoretical_cumulative_escape_prob"], 0.214)

    def test_man3_bp8_schicht_timebox_overrun_detection_and_rendering(self):
        """ATT-10127 (G49-02): Auto-detect >30m MAN.3.BP8 Schicht timebox overruns across CET/CEST and render in scorecard."""
        import io
        from contextlib import redirect_stdout

        # 1. Exact KW49 audit overrun Schichten (CET = UTC+1)
        tb_f1 = evaluate_schicht_timebox("2026-11-30_01_Früh", "2026-11-30T14:33:06.856397+00:00")
        self.assertIsNotNone(tb_f1)
        self.assertTrue(tb_f1["is_overrun"])
        self.assertEqual(tb_f1["status"], "DEVIATION")
        self.assertEqual(tb_f1["overrun_minutes"], 33.1)
        self.assertEqual(tb_f1["schicht_slot"], "01_Früh")

        tb_s1 = evaluate_schicht_timebox("2026-11-30_02_Spät", "2026-11-30T21:32:51.702216+00:00")
        self.assertTrue(tb_s1["is_overrun"])
        self.assertEqual(tb_s1["overrun_minutes"], 32.9)

        tb_f2 = evaluate_schicht_timebox("2026-12-02_01_Früh", "2026-12-02T14:36:13.334152+00:00")
        self.assertTrue(tb_f2["is_overrun"])
        self.assertEqual(tb_f2["overrun_minutes"], 36.2)

        # 2. Boundary: exactly +30.0m is WITHIN_TIMEBOX; +30.1m is DEVIATION
        tb_exact = evaluate_schicht_timebox("2026-12-03_03_Nacht", "2026-12-04T04:30:00+00:00")
        self.assertFalse(tb_exact["is_overrun"])
        self.assertEqual(tb_exact["status"], "WITHIN_TIMEBOX")
        self.assertEqual(tb_exact["overrun_minutes"], 30.0)

        tb_over = evaluate_schicht_timebox("2026-12-03_03_Nacht", "2026-12-04T04:30:06+00:00")
        self.assertTrue(tb_over["is_overrun"])
        self.assertEqual(tb_over["overrun_minutes"], 30.1)

        # 3. Summer DST (CEST = UTC+2): 15:00 CEST = 13:00 UTC -> 13:35 UTC = +35.0m
        tb_cest = evaluate_schicht_timebox("2026-07-15_01_Früh", "2026-07-15T13:35:00+00:00")
        self.assertTrue(tb_cest["is_overrun"])
        self.assertEqual(tb_cest["overrun_minutes"], 35.0)

        # 3b. Cross-DST transitions for 03_Nacht (exact elapsed UTC minutes, not naive wall-clock delta)
        # Spring forward (2026-03-29 02:00 CET -> 03:00 CEST): nominal end 05:00 CEST = 03:00 UTC; 00:30 UTC is -150.0m
        tb_spring = evaluate_schicht_timebox("2026-03-28_03_Nacht", "2026-03-29T00:30:00+00:00")
        self.assertFalse(tb_spring["is_overrun"])
        self.assertEqual(tb_spring["overrun_minutes"], -150.0)
        # Fall back (2026-10-25 03:00 CEST -> 02:00 CET): nominal end 05:00 CET = 04:00 UTC; 00:30 UTC is -210.0m
        tb_fall = evaluate_schicht_timebox("2026-10-24_03_Nacht", "2026-10-25T00:30:00+00:00")
        self.assertFalse(tb_fall["is_overrun"])
        self.assertEqual(tb_fall["overrun_minutes"], -210.0)

        # 3c. Sub-3s early close normalizes -0.0 to 0.0 (never '-0.0m')
        tb_zero = evaluate_schicht_timebox("2026-12-06_01_Früh", "2026-12-06T13:59:58+00:00")
        self.assertFalse(tb_zero["is_overrun"])
        self.assertEqual(tb_zero["overrun_minutes"], 0.0)
        self.assertFalse(math.copysign(1.0, tb_zero["overrun_minutes"]) < 0)
        md_zero = format_metrics_markdown({"sprint_name": "2026-12-06_01_Früh", "schedule_timebox": tb_zero})
        self.assertNotIn("-0.0m", md_zero)
        self.assertIn("0.0m", md_zero)

        # 4. Non-Schicht sprint name returns None cleanly
        self.assertIsNone(evaluate_schicht_timebox("2026-46.1", "2026-11-10T14:00:00+00:00"))

        # 5. End-to-end parse_sprint_gate_metrics -> format_metrics_markdown -> record_sprint_metrics
        overrun_dt = datetime.datetime(2026, 12, 2, 14, 36, 13, tzinfo=datetime.timezone.utc)
        m_over = parse_sprint_gate_metrics([], {"id": 502, "name": "2026-12-02_01_Früh"}, now=overrun_dt)
        self.assertIn("schedule_timebox", m_over)
        self.assertTrue(m_over["schedule_timebox"]["is_overrun"])
        md_over = format_metrics_markdown(m_over)
        self.assertIn("MAN.3.BP8 Schedule Timebox Deviation", md_over)
        self.assertIn("+36.2m", md_over)

        buf = io.StringIO()
        with redirect_stdout(buf):
            record_sprint_metrics(m_over, filepath=self.metrics_file)
        self.assertIn("MAN.3.BP8 Schedule Timebox Deviation", buf.getvalue())
        loaded = load_historical_metrics(filepath=self.metrics_file)
        self.assertEqual(len(loaded), 1)
        self.assertTrue(loaded[0]["schedule_timebox"]["is_overrun"])

        # 6. Within-timebox Schicht does not trigger deviation alert
        ok_dt = datetime.datetime(2026, 12, 6, 4, 15, 0, tzinfo=datetime.timezone.utc)
        m_ok = parse_sprint_gate_metrics([], {"id": 512, "name": "2026-12-05_03_Nacht"}, now=ok_dt)
        self.assertFalse(m_ok["schedule_timebox"]["is_overrun"])
        md_ok = format_metrics_markdown(m_ok)
        self.assertIn("Within timebox", md_ok)
        self.assertNotIn("Schedule Timebox Deviation", md_ok)


class TestAtt10666SprintMetricsAdvisorySignals(unittest.TestCase):
    """ATT-10666 / TST-PRO-176.3: Non-blocking advisory efficiency signals in sprint_metrics.py & jira_util.py."""

    @tst("TST-PRO-176.3")
    def test_advisory_efficiency_signals_for_gate3_revision_and_commit_prod(self):
        """ATT-10666 AC3: Emit non-blocking advisory warning when Gate 3 revision rate >= 35% or CommitProd% < 65%."""
        import jira_util
        from sprint_metrics import evaluate_advisory_efficiency_signals

        # High Gate 3 revision rate (1/2 = 50% >= 35%) + low CommitProd% (40% < 65%)
        parent_issues = [
            {
                "key": f"ATT-1090{idx}",
                "fields": {
                    "summary": f"Tier-A {idx}",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "High"},
                    "customfield_10016": 3.0,
                    "comment": {"comments": []},
                    "subtasks": [
                        {
                            "key": f"ATT-1091{idx}",
                            "fields": {
                                "summary": "[Impl-Plan] Gate 3",
                                "status": {"name": "Erledigt"},
                                "comment": {
                                    "comments": [
                                        {
                                            "author": {"displayName": "Agent 2"},
                                            "body": f"[ROLE: agent2] GATE_VERDICT: {'REVISION' if idx == 0 else 'PASS'}",
                                        }
                                    ]
                                },
                            },
                        }
                    ],
                },
            }
            for idx in range(2)
        ]
        metrics = parse_sprint_gate_metrics(parent_issues, {"id": 602, "name": "2026-12-25_01_Früh"})
        metrics["commit_prod_percent"] = 40.0
        sig = evaluate_advisory_efficiency_signals(metrics)
        self.assertTrue(sig["non_blocking"])
        self.assertEqual(sig["gate3_revision_rate_percent"], 50.0)
        self.assertTrue(sig["gate3_revision_rate_above_target"])
        self.assertTrue(sig["commit_prod_below_target"])

        md = format_metrics_markdown(metrics)
        self.assertIn("Advisory Efficiency Health Signals (Non-Blocking", md)
        self.assertIn("Tier-A Gate 3 first-pass revision rate is 50.0% (>= 35.0% target", md)

        rollup_md = jira_util.format_weekly_metrics_rollup(metrics)
        self.assertIn("Advisory Efficiency Warning (Non-Blocking)", rollup_md)

        # Healthy Gate 3 revision rate (0/2 = 0% < 35%) + healthy CommitProd% (70% >= 65%) -> no warning
        parent_ok = [
            {
                "key": f"ATT-1092{idx}",
                "fields": {
                    "summary": f"Tier-A OK {idx}",
                    "status": {"name": "Final Review (Human)"},
                    "priority": {"name": "High"},
                    "customfield_10016": 3.0,
                    "comment": {"comments": []},
                    "subtasks": [
                        {
                            "key": f"ATT-1093{idx}",
                            "fields": {
                                "summary": "[Impl-Plan] Gate 3",
                                "status": {"name": "Erledigt"},
                                "comment": {
                                    "comments": [{"author": {"displayName": "Agent 2"}, "body": "[ROLE: agent2] GATE_VERDICT: PASS"}]
                                },
                            },
                        }
                    ],
                },
            }
            for idx in range(2)
        ]
        metrics_ok = parse_sprint_gate_metrics(parent_ok, {"id": 602, "name": "2026-12-25_01_Früh"})
        metrics_ok["commit_prod_percent"] = 70.0
        md_ok = format_metrics_markdown(metrics_ok)
        self.assertNotIn("Advisory Efficiency Warning", md_ok)


class TestAtt10307SprintMetricsBeifangAndContinuousPoReviews(unittest.TestCase):
    """ATT-10307: Beifang yield reporting, outright rejections, and continuous PO reviews in sprint_metrics.py."""

    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.metrics_file = os.path.join(self.temp_dir.name, "process_metrics.jsonl")

    def tearDown(self):
        self.temp_dir.cleanup()

    def test_sprint_metrics_reports_beifang_yield_rejections_and_continuous_reviews_preserving_isolation(self):
        from sprint_metrics import refresh_human_acceptance_rates

        followup_types = {"ATT-1012": "Verbesserung", "ATT-1014": "Bug"}
        parent_issues = [
            {
                "key": "ATT-1001",
                "fields": {
                    "summary": "Clean accepted despite Beifang Bug link",
                    "status": {"name": "Erledigt"},
                    "issuelinks": [
                        {
                            "type": {"name": "Beifang", "inward": "has unrelated sighting", "outward": "spotted during review of"},
                            "inwardIssue": {"key": "ATT-1011", "fields": {"issuetype": {"name": "Bug"}, "labels": ["review-beifang"]}},
                        }
                    ],
                    "comment": {"comments": [{"body": "PO Review (2026-12-03, FixVersion V5.0.0): Clean."}]},
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-1002",
                "fields": {
                    "summary": "Accepted with refinement and Beifang Feature",
                    "status": {"name": "Erledigt"},
                    "issuelinks": [
                        {
                            "type": {"name": "Follow-up", "inward": "has follow-up", "outward": "is follow-up of"},
                            "inwardIssue": {"key": "ATT-1012", "fields": {"issuetype": {"name": "Verbesserung"}}},
                        },
                        {
                            "type": {"name": "Beifang", "inward": "has unrelated sighting", "outward": "spotted during review of"},
                            "inwardIssue": {"key": "ATT-1013", "fields": {"issuetype": {"name": "Feature"}, "labels": ["review-beifang"]}},
                        },
                    ],
                    "comment": {"comments": [{"body": "PO Review (2026-12-03, FixVersion V5.0.0): Refinement."}]},
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-1003",
                "fields": {
                    "summary": "Accepted with PO bug follow-up",
                    "status": {"name": "Erledigt"},
                    "issuelinks": [
                        {
                            "type": {"name": "Follow-up", "inward": "has follow-up", "outward": "is follow-up of"},
                            "inwardIssue": {"key": "ATT-1014", "fields": {"issuetype": {"name": "Bug"}}},
                        }
                    ],
                    "comment": {"comments": [{"body": "PO Review (2026-12-03, FixVersion V5.0.0): Bug follow-up."}]},
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-1004",
                "fields": {
                    "summary": "Deferred field test",
                    "status": {"name": "Final Review (Human)"},
                    "issuelinks": [],
                    "comment": {"comments": [{"body": "PO Review (2026-12-04): Deferred to Pixel 10."}]},
                    "subtasks": [],
                },
            },
            {
                "key": "ATT-1005",
                "fields": {
                    "summary": "Rejected outright in PO review",
                    "status": {"name": "Analysis"},
                    "issuelinks": [],
                    "comment": {"comments": [{"body": "PO Review (2026-12-04): n.i.O. Crash on resume."}]},
                    "subtasks": [],
                },
            },
        ]
        extra_beifang = [
            {
                "key": "ATT-1015",
                "fields": {
                    "issuetype": {"name": "Verbesserung"},
                    "labels": ["review-beifang"],
                },
            }
        ]

        m = parse_sprint_gate_metrics(
            parent_issues,
            {"id": 602, "name": "2026-12-25_01_Früh"},
            followup_issue_types_by_key=followup_types,
            beifang_issues=extra_beifang,
        )
        qg = m["quality_gates"]

        # Rule 3.1.4 invariant: Beifang MUST remain excluded from single-ticket acceptance buckets
        self.assertEqual(qg["po_acceptance_split"], {
            "total_accepted": 3,
            "clean_accepted": 1,
            "accepted_with_refinement": 1,
            "accepted_with_bug_escape": 1,
            "with_po_comment": 3,
            "po_comment_coverage_percent": 100.0,
        })

        # PO Review Yield (Follow-Ups + Beifang + Rejections)
        y = qg["po_review_yield"]
        self.assertEqual(y["direct_followups"]["total"], 2)
        self.assertEqual(y["direct_followups"]["bug_keys"], ["ATT-1014"])
        self.assertEqual(y["direct_followups"]["refinement_keys"], ["ATT-1012"])

        bf = y["beifang"]
        self.assertTrue(bf["excluded_from_single_ticket_escape_buckets"])
        self.assertEqual(bf["total"], 3)
        self.assertEqual(bf["bugs_count"], 1)
        self.assertEqual(bf["bug_keys"], ["ATT-1011"])
        self.assertEqual(bf["refinements_count"], 2)
        self.assertEqual(bf["refinement_keys"], ["ATT-1015", "ATT-1013"])

        self.assertEqual(y["outright_rejections"]["count"], 1)
        self.assertEqual(y["outright_rejections"]["issue_keys"], ["ATT-1005"])

        # Continuous per-ticket PO reviews
        cont = qg["continuous_po_reviews"]
        self.assertEqual(cont["individually_reviewed_tickets_count"], 5)
        self.assertEqual(cont["accepted_with_po_comment_count"], 3)
        self.assertEqual(cont["non_accepted_with_po_comment_count"], 2)

        md = format_metrics_markdown(m)
        self.assertIn("PO Review Yield (Follow-Ups, Beifang & Rejections)", md)
        self.assertIn("Beifang (`review-beifang`, excluded from single-ticket escape buckets)=3 [Bug=1 (ATT-1011), Verbesserung/Feature=2 (ATT-1015, ATT-1013)]", md)
        self.assertIn("Outright Rejections=1 (ATT-1005)", md)
        self.assertIn("Continuous Per-Ticket PO Reviews*: 5 individually PO-reviewed/commented ticket(s) (3 accepted, 2 deferred/rejected/in-flight)", md)
        self.assertIn("Weekly PO Decision Session minutes (`po_sessions.jsonl`)", md)

        # Verify refresh_human_acceptance_rates persists po_review_yield & continuous_po_reviews
        record_sprint_metrics(m, filepath=self.metrics_file)
        updated = refresh_human_acceptance_rates(
            lambda sid, sname: parent_issues,
            filepath=self.metrics_file,
            followup_issue_types_by_key=followup_types,
            beifang_issues=extra_beifang,
        )
        self.assertEqual(updated[0]["po_review_yield"]["beifang"]["total"], 3)
        self.assertEqual(updated[0]["continuous_po_reviews"]["individually_reviewed_tickets_count"], 5)
        reloaded = load_historical_metrics(filepath=self.metrics_file)[0]
        self.assertEqual(reloaded["quality_gates"]["po_review_yield"]["beifang"]["bug_keys"], ["ATT-1011"])
        self.assertEqual(reloaded["quality_gates"]["continuous_po_reviews"]["individually_reviewed_tickets_count"], 5)


class TestAtt10279AtomicJsonlPersistence(unittest.TestCase):
    """ATT-10279 / TST-PRO-181.4: Atomic temp-file + fsync + os.replace JSONL rewrites & corrupt-line preservation."""

    @tst("TST-PRO-181.4")
    def test_record_and_refresh_atomic_fsync_replace_warn_and_preserve_corrupt_lines(self):
        import io
        import json
        from pathlib import Path
        from unittest.mock import patch
        import sprint_metrics as sm

        with tempfile.TemporaryDirectory() as tmpdir:
            metrics_path = os.path.join(tmpdir, "process_metrics.jsonl")
            corrupt_line = "{corrupt-jsonl-line-must-not-be-silently-dropped"
            rec1 = {"sprint_id": 601, "sprint_name": "2026-12-24_03_Nacht", "quality_gates": {}}
            with open(metrics_path, "w", encoding="utf-8") as fh:
                fh.write(json.dumps(rec1) + "\n" + corrupt_line + "\n")

            fsync_calls = []
            replace_calls = []
            real_fsync = os.fsync
            real_replace = os.replace

            def spy_fsync(fd):
                fsync_calls.append(fd)
                return real_fsync(fd)

            def spy_replace(src, dst):
                replace_calls.append((src, dst))
                return real_replace(src, dst)

            stderr_buf = io.StringIO()
            rec2 = {"sprint_id": 602, "sprint_name": "2026-12-25_01_Früh", "quality_gates": {}}
            with patch("sprint_metrics.os.fsync", side_effect=spy_fsync), \
                 patch("sprint_metrics.os.replace", side_effect=spy_replace), \
                 patch("sys.stderr", stderr_buf):
                sm.record_sprint_metrics(rec2, filepath=metrics_path)

            self.assertEqual(len(fsync_calls), 1)
            self.assertEqual(len(replace_calls), 1)
            self.assertIn("Warning: Malformed JSONL line 2", stderr_buf.getvalue())
            raw_after = Path(metrics_path).read_text(encoding="utf-8").splitlines()
            self.assertIn(corrupt_line, raw_after)
            self.assertEqual(len(raw_after), 3)

            # refresh_human_acceptance_rates also preserves corrupt lines atomically
            def fake_fetch(_sid, _sname):
                return [{
                    "key": "ATT-9001",
                    "fields": {"issuetype": {"name": "Bug", "subtask": False}, "status": {"name": "Erledigt"}},
                }]

            stderr_ref = io.StringIO()
            with patch("sprint_metrics.os.fsync", side_effect=spy_fsync), \
                 patch("sprint_metrics.os.replace", side_effect=spy_replace), \
                 patch("sys.stderr", stderr_ref):
                updated = sm.refresh_human_acceptance_rates(fake_fetch, filepath=metrics_path)
            self.assertEqual(len(updated), 2)
            self.assertEqual(len(fsync_calls), 2)
            self.assertEqual(len(replace_calls), 2)
            self.assertIn("Warning: Malformed JSONL line 2", stderr_ref.getvalue())
            raw_ref = Path(metrics_path).read_text(encoding="utf-8").splitlines()
            self.assertIn(corrupt_line, raw_ref)

            # Simulated crash during fsync leaves original file intact and cleans up temp file
            before_crash = Path(metrics_path).read_text(encoding="utf-8")
            with patch("sprint_metrics.os.fsync", side_effect=OSError("disk full")):
                with self.assertRaises(OSError):
                    sm.record_sprint_metrics({"sprint_id": 603, "sprint_name": "2026-12-25_02_Spät"}, filepath=metrics_path)
            self.assertEqual(Path(metrics_path).read_text(encoding="utf-8"), before_crash)
            leftovers = [n for n in os.listdir(tmpdir) if n.endswith(".tmp")]
            self.assertEqual(leftovers, [])

    @tst("TST-PRO-190.1")
    def test_sprint_metrics_async_po_acceptance_suppresses_not_performed_deviation(self):
        """TST-PRO-190.1 / ATT-10665: Async PO ticket acceptance (Erledigt + PO comment) clears NOT_PERFORMED deviation in sprint_metrics."""
        import datetime
        import json
        import sprint_metrics as sm

        with tempfile.TemporaryDirectory() as tmp:
            rev_dir = os.path.join(tmp, "docs", "engineering", "reviews")
            os.makedirs(rev_dir, exist_ok=True)
            with open(os.path.join(rev_dir, "po_sessions.jsonl"), "w", encoding="utf-8") as fh:
                fh.write(json.dumps({"iso_week": "2026-KW51", "status": "NOT_PERFORMED", "deviation": "PO session not performed"}) + "\n")
            issues = [{
                "key": "ATT-9901",
                "fields": {
                    "summary": "Async accepted feature",
                    "issuetype": {"name": "Feature", "subtask": False},
                    "status": {"name": "Erledigt"},
                    "labels": ["tier-b"],
                    "comment": {"comments": [{"body": "PO Review (2026-12-18, FixVersion V5.0.0): i.O.", "created": "2026-12-18T10:00:00+0000"}]},
                },
            }]
            metrics = sm.parse_sprint_gate_metrics(
                issues,
                {"id": 600, "name": "2026-12-18_01_Früh"},
                repo_root=tmp,
                now=datetime.datetime(2026, 12, 18, 14, 0, tzinfo=datetime.timezone.utc),
            )
            self.assertNotIn("open_po_deviations", metrics)
            self.assertEqual(metrics.get("po_oversight_status"), "ASYNC_ACTIVE")
            self.assertTrue(metrics["quality_gates"]["continuous_po_reviews"]["sup10_oversight_active"])
            md = sm.format_metrics_markdown(metrics)
            self.assertIn("ASYNC_ACTIVE", md)
            self.assertNotIn("OPEN DEVIATION", md)

    @tst("TST-PRO-190.2")
    def test_sprint_metrics_po_away_logs_planned_absence_without_deviations(self):
        """TST-PRO-190.2 / ATT-10665: Active PO_AWAY window logs PLANNED_ABSENCE with zero open_po_deviations."""
        import datetime
        import po_weekly_session
        import sprint_metrics as sm

        with tempfile.TemporaryDirectory() as tmp:
            rev_dir = os.path.join(tmp, "docs", "engineering", "reviews")
            os.makedirs(rev_dir, exist_ok=True)
            po_weekly_session.set_po_away_window(
                "2026-12-28", "2027-01-10", note="Holiday",
                po_sessions_path=os.path.join(rev_dir, "po_sessions.jsonl"),
            )
            metrics = sm.parse_sprint_gate_metrics(
                [],
                {"id": 617, "name": "2026-12-30_01_Früh"},
                repo_root=tmp,
                now=datetime.datetime(2026, 12, 30, 14, 0, tzinfo=datetime.timezone.utc),
            )
            self.assertNotIn("open_po_deviations", metrics)
            self.assertEqual(metrics.get("po_oversight_status"), "PLANNED_ABSENCE")
            self.assertEqual(metrics["po_absence"]["start_date"], "2026-12-28")
            md = sm.format_metrics_markdown(metrics)
            self.assertIn("PLANNED_ABSENCE", md)
            self.assertNotIn("OPEN DEVIATION", md)

    @tst("TST-PRO-197.1")
    def test_lightweight_schicht_metrics_cache_record_and_atomic_upsert(self):
        """TST-PRO-197.1 / ATT-11007: Lightweight Schicht telemetry builder + atomic host-local JSONL cache upsert."""
        import sprint_metrics as sm

        with tempfile.TemporaryDirectory() as tmp:
            cache_file = os.path.join(tmp, "schicht_metrics_cache.jsonl")
            rec1 = sm.build_lightweight_schicht_metrics_record(
                schicht_name="2026-12-25_02_Spät",
                delivered=["ATT-1", "ATT-2"],
                delivered_sp="5.0",
                wip=["ATT-3"],
                develop_sha="abcdef1234567890",
                tier2_mode="daily",
                tier2_status="PASS",
                archived_453=2,
                sprint_id=603,
                recorded_at="2026-12-25T21:59:25Z",
            )
            self.assertEqual(rec1["telemetry_mode"], "lightweight_handoff")
            self.assertEqual(rec1["throughput"]["completed_tickets"], 2)
            self.assertEqual(rec1["throughput"]["total_tickets"], 3)
            self.assertEqual(rec1["throughput"]["completed_story_points"], 5.0)
            self.assertEqual(rec1["schedule_timebox"]["status"], "DEVIATION")
            self.assertAlmostEqual(rec1["schedule_timebox"]["overrun_minutes"], 59.4, places=1)

            sm.record_lightweight_schicht_metrics(rec1, cache_path=cache_file)
            # Re-recording same sprint_name updates idempotently (no duplicate row)
            rec1_upd = sm.build_lightweight_schicht_metrics_record(
                schicht_name="2026-12-25_02_Spät",
                delivered=["ATT-1", "ATT-2", "ATT-4"],
                delivered_sp="8.0",
                recorded_at="2026-12-25T21:20:00Z",
            )
            sm.record_lightweight_schicht_metrics(rec1_upd, cache_path=cache_file)
            loaded = sm.load_schicht_metrics_cache(cache_path=cache_file)
            self.assertEqual(len(loaded), 1)
            self.assertEqual(loaded[0]["throughput"]["completed_tickets"], 3)
            self.assertEqual(loaded[0]["schedule_timebox"]["status"], "WITHIN_TIMEBOX")


if __name__ == "__main__":
    unittest.main()
