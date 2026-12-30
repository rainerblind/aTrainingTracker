#!/usr/bin/env python3
"""
Unit tests for tools/po_weekly_session.py (ATT-9545 Weekly PO Decision Session & Signed Baseline).
"""

import json
import os
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
TOOLS_DIR = os.path.join(REPO_ROOT, "tools")
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import method_scorecard
import po_weekly_session
from verify_requirement_governance import tst


class TestPoWeeklySession(unittest.TestCase):
    @staticmethod
    def _init_git_repo(tmp):
        git_env = dict(os.environ)
        git_env.update({
            "GIT_AUTHOR_NAME": "Rainer Blind",
            "GIT_AUTHOR_EMAIL": "rainer.blind@gmail.com",
            "GIT_COMMITTER_NAME": "Rainer Blind",
            "GIT_COMMITTER_EMAIL": "rainer.blind@gmail.com",
        })
        subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
        with open(os.path.join(tmp, "README.md"), "w", encoding="utf-8") as fh:
            fh.write("seed\n")
        subprocess.run(["git", "add", "."], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
        subprocess.run(["git", "commit", "-m", "ATT-10506: seed"], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
        sha = subprocess.check_output(["git", "rev-parse", "--short", "HEAD"], cwd=tmp, text=True).strip()
        return git_env, sha

    def test_record_approved_session_and_scorecard_reads_minutes(self):
        """ATT-9545 Criterion 1: Approved session writes Human-Approved record referencing baseline commit."""
        with tempfile.TemporaryDirectory() as tmp:
            _, real_sha = self._init_git_repo(tmp)
            jsonl = os.path.join(tmp, "po_sessions.jsonl")
            reviews = os.path.join(tmp, "reviews")
            rec = po_weekly_session.record_po_session(
                iso_week="2026-KW48",
                performed=True,
                baseline_sha=real_sha,
                minutes=42.5,
                approver="Rainer",
                notes="Approved KW48 baseline and Lean AAA v2 rules.",
                po_sessions_path=jsonl,
                reviews_dir=reviews,
                repo_root=tmp,
            )
            self.assertEqual(rec["status"], "APPROVED")
            self.assertIn("Human-Approved: Rainer", rec["human_approved_trailer"])
            self.assertIn(f"baseline={real_sha}", rec["human_approved_trailer"])
            self.assertIsNone(rec["deviation"])
            self.assertEqual(po_weekly_session.get_last_approved_baseline_sha(jsonl), real_sha)
            self.assertEqual(method_scorecard.read_po_minutes(jsonl, "2026-KW48"), 42.5)

    def test_unperformed_session_records_truthful_deviation_never_synthetic_approval(self):
        """ATT-9545 Criterion 2: Missed week records 'PO session not performed' and never synthetic approval."""
        with tempfile.TemporaryDirectory() as tmp:
            jsonl = os.path.join(tmp, "po_sessions.jsonl")
            reviews = os.path.join(tmp, "reviews")
            rec = po_weekly_session.ensure_weekly_session_truthfulness(
                "2026-KW49", po_sessions_path=jsonl, reviews_dir=reviews
            )
            self.assertEqual(rec["status"], "NOT_PERFORMED")
            self.assertEqual(rec["deviation"], "PO session not performed")
            self.assertIsNone(rec["human_approved_trailer"])
            self.assertIsNone(rec["minutes"])
            self.assertIsNone(method_scorecard.read_po_minutes(jsonl, "2026-KW49"))
            dev_file = os.path.join(reviews, "po_deviation_2026-KW49.md")
            self.assertTrue(os.path.isfile(dev_file))
            with open(dev_file, "r", encoding="utf-8") as f:
                self.assertIn("PO session not performed", f.read())

    def test_generate_weekly_digest_contains_all_required_sections(self):
        with tempfile.TemporaryDirectory() as tmp:
            jsonl = os.path.join(tmp, "po_sessions.jsonl")
            out_dir = os.path.join(tmp, "reviews")
            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n50\t0\tapp/src/main/A.kt\n")
            with patch("po_weekly_session.collect_req_diff_headings", return_value=["REQ-PRO-200: Lean Gate"]), \
                 patch("po_weekly_session.collect_release_plan_diff", return_value="release_plan.md | 2 +-"), \
                 patch("po_weekly_session.sample_accepted_tickets", return_value=[
                     {"key": "ATT-9540", "commit_sha": "45f1ca4b", "summary": "Risk tiers", "evidence_bundle": "docs/engineering/test_evidence/tickets/ATT-9540", "ticket_doc": None},
                     {"key": "ATT-9541", "commit_sha": "f14ffa73", "summary": "Tier B doc", "evidence_bundle": None, "ticket_doc": "docs/engineering/tickets/ATT-9541.md"},
                 ]), \
                 patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                digest_path, _ = po_weekly_session.generate_weekly_digest(
                    iso_week="2026-KW48",
                    repo_root=REPO_ROOT,
                    po_sessions_path=jsonl,
                    out_dir=out_dir,
                    query_jira=False,
                    seed=1,
                )
            with open(digest_path, "r", encoding="utf-8") as f:
                text = f.read()
            self.assertIn("REQ-PRO-200: Lean Gate", text)
            self.assertIn("ATT-9540", text)
            self.assertIn("ATT-9541", text)
            self.assertIn("Weekly Method Scorecard", text)
            self.assertIn("record-session", text)

    def test_record_session_stamps_last_approved_baseline_and_resets_clean(self):
        """ATT-9901 AC 1 & AC 2: record_po_session stamps Last-Approved-Baseline & Working-Tip-State: Clean and rejects non-human/unanchored stamping."""
        with tempfile.TemporaryDirectory() as tmp:
            git_env, _ = self._init_git_repo(tmp)
            jsonl = os.path.join(tmp, "docs", "engineering", "reviews", "po_sessions.jsonl")
            reviews = os.path.join(tmp, "docs", "engineering", "reviews")
            os.makedirs(os.path.join(tmp, "docs", "management"), exist_ok=True)
            os.makedirs(os.path.join(tmp, "docs", "architecture"), exist_ok=True)

            std_doc = os.path.join(tmp, "docs", "coding_standards.md")
            pipe_doc = os.path.join(tmp, "docs", "management", "cm_plan.md")
            bullet_doc = os.path.join(tmp, "docs", "architecture", "adr_001.md")

            with open(std_doc, "w", encoding="utf-8") as f:
                f.write(
                    "# Coding Standards\n\n"
                    "**Document ID**: `DOC-STD-CODING`  \n"
                    "**Version**: 1.0.3  \n"
                    "**Status**: Approved  \n"
                    "**Approver**: Rainer Blind (PO)  \n"
                    "**Last-Approved-Baseline**: 2026-KW47 @ 15917fac  \n"
                    "**Working-Tip-State**: Reviewed (delta since 15917fac)  \n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.0.3` |\n"
                )
            with open(pipe_doc, "w", encoding="utf-8") as f:
                f.write(
                    "# CM Plan\n\n"
                    "**Document ID**: `DOC-MGT-CM`  \n"
                    "**Version**: 1.2.2  \n"
                    "**Status**: Reviewed | **Approver**: Pending PO Sign-Off | **Date**: 2026-11-20  \n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.2.2` |\n"
                )
            with open(bullet_doc, "w", encoding="utf-8") as f:
                f.write(
                    "# ADR-001\n\n"
                    "- **Document ID**: `DOC-ARC-ADR001`\n"
                    "- **Version**: 1.2.0\n"
                    "- **Status**: Reviewed\n"
                    "- **Approver**: Pending PO Sign-Off\n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.2.0` |\n"
                )

            subprocess.run(["git", "add", "."], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: track docs"], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
            real_sha = subprocess.check_output(["git", "rev-parse", "--short", "HEAD"], cwd=tmp, text=True).strip()

            rec = po_weekly_session.record_po_session(
                iso_week="2026-KW48",
                performed=True,
                baseline_sha=real_sha,
                minutes=35.0,
                approver="Rainer Blind (PO)",
                notes="KW48 PO baseline sign-off.",
                po_sessions_path=jsonl,
                reviews_dir=reviews,
                repo_root=tmp,
                stamp_all=True,
            )
            self.assertEqual(rec["status"], "APPROVED")

            import verify_requirement_governance as vrg
            for path in (std_doc, pipe_doc, bullet_doc):
                with open(path, "r", encoding="utf-8") as f:
                    hdr = vrg.parse_work_product_header(f.read())
                self.assertEqual(hdr["status"], "Approved", path)
                self.assertEqual(hdr["approver"], "Rainer Blind (PO)", path)
                self.assertEqual(hdr["last_approved_baseline"], f"2026-KW48 @ {real_sha[:8]}", path)
                self.assertEqual(hdr["working_tip_state"], "Clean", path)

            # Reject non-human approver & unanchored baseline
            with self.assertRaises(ValueError):
                po_weekly_session.record_po_session(
                    iso_week="2026-KW49",
                    performed=True,
                    baseline_sha=real_sha,
                    minutes=15.0,
                    approver="AI Agent",
                    po_sessions_path=jsonl,
                    reviews_dir=reviews,
                    repo_root=tmp,
                )
            with self.assertRaises(ValueError):
                po_weekly_session.stamp_approved_baseline_in_docs(
                    iso_week="2026-KW49",
                    baseline_sha="99998888",
                    approver="Rainer Blind (PO)",
                    doc_paths=["docs/coding_standards.md"],
                    repo_root=tmp,
                    po_sessions_path=jsonl,
                )

    def test_generate_weekly_digest_reports_working_tip_deltas(self):
        """ATT-9901 AC 1: generate-digest surfaces governed DOC-* working-tip deltas."""
        with tempfile.TemporaryDirectory() as tmp:
            git_env = dict(os.environ)
            git_env.update({
                "GIT_AUTHOR_NAME": "Test Runner",
                "GIT_AUTHOR_EMAIL": "runner@example.com",
                "GIT_COMMITTER_NAME": "Test Runner",
                "GIT_COMMITTER_EMAIL": "runner@example.com",
            })
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
            os.makedirs(os.path.join(tmp, "docs", "engineering", "reviews"), exist_ok=True)
            jsonl = os.path.join(tmp, "docs", "engineering", "reviews", "po_sessions.jsonl")
            doc_path = os.path.join(tmp, "docs", "coding_standards.md")

            with open(doc_path, "w", encoding="utf-8") as f:
                f.write(
                    "# Coding Standards\n\n"
                    "**Document ID**: `DOC-STD-CODING`  \n"
                    "**Version**: 1.0.2  \n"
                    "**Status**: Approved  \n"
                    "**Approver**: Rainer Blind (PO)  \n\n"
                    "## 1. Principles\nInitial.\n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.0.2` |\n"
                )
            subprocess.run(["git", "add", "."], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9501: baseline"], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
            base_sha = subprocess.check_output(["git", "rev-parse", "--short", "HEAD"], cwd=tmp, text=True).strip()

            po_weekly_session.record_po_session(
                iso_week="2026-KW47",
                performed=True,
                baseline_sha=base_sha,
                minutes=20.0,
                approver="Rainer Blind (PO)",
                po_sessions_path=jsonl,
                reviews_dir=os.path.join(tmp, "docs", "engineering", "reviews"),
                repo_root=tmp,
                stamp_all=True,
            )
            subprocess.run(["git", "add", "."], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9501: record KW47\n\nHuman-Approved: Rainer Blind (PO)"], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)

            # Working-tip edit preserving Status: Approved + delta state
            with open(doc_path, "w", encoding="utf-8") as f:
                f.write(
                    "# Coding Standards\n\n"
                    "**Document ID**: `DOC-STD-CODING`  \n"
                    "**Version**: 1.0.3  \n"
                    "**Status**: Approved  \n"
                    "**Approver**: Rainer Blind (PO)  \n"
                    f"**Last-Approved-Baseline**: 2026-KW47 @ {base_sha}  \n"
                    f"**Working-Tip-State**: Reviewed (delta since {base_sha})  \n\n"
                    "## 1. Principles\nInitial plus working-tip update.\n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.0.3` |\n"
                )
            subprocess.run(["git", "add", "."], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-9901: working-tip edit"], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)

            fake_git = method_scorecard.parse_git_numstat_output("COMMIT:1\n10\t0\ttools/verify_requirement_governance.py\n")
            with patch("method_scorecard.collect_git_metrics", return_value=fake_git):
                digest_path, _ = po_weekly_session.generate_weekly_digest(
                    iso_week="2026-KW48",
                    repo_root=tmp,
                    target_ref="develop",
                    po_sessions_path=jsonl,
                    out_dir=os.path.join(tmp, "docs", "engineering", "reviews"),
                    query_jira=False,
                    seed=1,
                )
            with open(digest_path, "r", encoding="utf-8") as f:
                digest = f.read()
            self.assertIn("Governed Work-Product Working-Tip Deltas", digest)
            self.assertIn("DOC-STD-CODING", digest)
            self.assertIn("docs/coding_standards.md", digest)
            self.assertIn(f"Reviewed (delta since {base_sha})", digest)
            self.assertIn("--stamp-all", digest)

    @tst("TST-PRO-141.3")
    def test_tst_pro_141_3_collect_open_review_deviations_and_digest_surfacing(self):
        """TST-PRO-141.3 / ATT-9516: Surface NOT_PERFORMED and missing prior weeks as open deviations."""
        import datetime as dt

        with tempfile.TemporaryDirectory() as tmp:
            _, real_sha = self._init_git_repo(tmp)
            jsonl = os.path.join(tmp, "docs", "engineering", "reviews", "po_sessions.jsonl")
            reviews = os.path.join(tmp, "docs", "engineering", "reviews")
            os.makedirs(reviews, exist_ok=True)
            po_weekly_session.record_po_session(
                iso_week="2026-KW46",
                performed=True,
                baseline_sha=real_sha,
                minutes=30.0,
                approver="Rainer Blind (PO)",
                po_sessions_path=jsonl,
                reviews_dir=reviews,
                repo_root=tmp,
            )
            po_weekly_session.record_po_session(
                iso_week="2026-KW48",
                performed=False,
                notes="PO traveling",
                po_sessions_path=jsonl,
                reviews_dir=reviews,
                repo_root=tmp,
            )

            devs = po_weekly_session.collect_open_review_deviations(
                po_sessions_path=jsonl,
                reviews_dir=reviews,
                today=dt.date(2026, 11, 30),  # 2026-KW49
            )
            weeks = {d["iso_week"]: d for d in devs}
            self.assertIn("2026-KW47", weeks)
            self.assertEqual(weeks["2026-KW47"]["source"], "missing_prior_week")
            self.assertIn("2026-KW48", weeks)
            self.assertEqual(weeks["2026-KW48"]["status"], "NOT_PERFORMED")

    def test_att_10108_kw48_truthfulness_recorded_and_skills_wired(self):
        """ATT-10108 (Q49-08) / ATT-10133: 2026-KW48 is persisted cleanly (APPROVED with authentic PO baseline or NOT_PERFORMED deviation) and skills wire ensure-truthfulness."""
        rows = {
            r["iso_week"]: r
            for r in po_weekly_session.load_po_sessions(po_weekly_session.DEFAULT_PO_SESSIONS_PATH)
        }
        self.assertIn("2026-KW48", rows)
        kw48 = rows["2026-KW48"]
        dev_md = os.path.join(po_weekly_session.DEFAULT_REVIEWS_DIR, "po_deviation_2026-KW48.md")
        self.assertIn(kw48["status"], ("APPROVED", "NOT_PERFORMED"))
        if kw48["status"] == "APPROVED":
            import verify_requirement_governance as vrg

            self.assertTrue(
                vrg._is_authentic_po_session_record(kw48),
                f"2026-KW48 APPROVED record failed authenticity invariants: {kw48}",
            )
            self.assertIsNone(kw48.get("deviation"))
            self.assertEqual(kw48.get("schema_version"), "1.0.0")
            self.assertFalse(
                os.path.exists(dev_md),
                f"Approved 2026-KW48 session should not retain stale deviation file {dev_md}",
            )
        else:
            self.assertEqual(kw48["deviation"], "PO session not performed")
            self.assertIsNone(kw48["human_approved_trailer"])
            self.assertTrue(os.path.isfile(dev_md), f"Missing {dev_md}")

        for rel in (
            os.path.join(".agents", "skills", "sprint-planner", "SKILL.md"),
            os.path.join(".agents", "skills", "schicht-orchestrator", "SKILL.md"),
        ):
            with open(os.path.join(REPO_ROOT, rel), "r", encoding="utf-8") as fh:
                content = fh.read()
            self.assertIn(
                "po_weekly_session.py ensure-truthfulness --week <prev_iso_week>",
                content,
                f"Expected ensure-truthfulness wiring in {rel}",
            )

    @tst("TST-PRO-145.3")
    def test_record_session_post_jira_targets_explicit_prior_week(self):
        """TST-PRO-145.3 / ATT-10163: --post-jira posts onto Wochen Review & Retro - <YYYY>-KW<prev> even when run in KW<current>."""
        import jira_util

        with tempfile.TemporaryDirectory() as tmp:
            _, real_sha = self._init_git_repo(tmp)
            jsonl = os.path.join(tmp, "po_sessions.jsonl")
            reviews = os.path.join(tmp, "reviews")
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", return_value=[
                     {"key": "ATT-10510", "fields": {"summary": "Wochen Review & Retro - 2026-KW50", "status": {"name": "Zu erledigen"}, "labels": ["weekly-retro"]}},
                     {"key": "ATT-10500", "fields": {"summary": "Wochen Review & Retro - 2026-KW49", "status": {"name": "Zu erledigen"}, "labels": ["weekly-retro", "weekly-po-session", "human-execution"]}},
                 ]), \
                 patch("jira_util.add_comment") as mock_comment:
                rec = po_weekly_session.record_po_session(
                    iso_week="2026-KW49",
                    performed=True,
                    baseline_sha=real_sha,
                    minutes=35.0,
                    approver="Rainer Blind (PO)",
                    notes="Monday unified session.",
                    po_sessions_path=jsonl,
                    reviews_dir=reviews,
                    repo_root=tmp,
                    post_jira=True,
                    role="coordinator",
                )
            self.assertEqual(rec["iso_week"], "2026-KW49")
            mock_comment.assert_called_once()
            self.assertEqual(mock_comment.call_args.args[0], "ATT-10500")
            self.assertIn("Weekly PO Decision Session Approved (2026-KW49)", mock_comment.call_args.args[1])

            # Also resolves already-closed matching KW49 ticket without recreating a new ticket
            with patch("jira_util.get_config", return_value={"JIRA_URL": "https://example.atlassian.net"}), \
                 patch("jira_util.paged_jql_search", side_effect=[
                     [],
                     [{"key": "ATT-10500", "fields": {"summary": "Wochen Review & Retro - 2026-KW49", "status": {"name": "Erledigt"}, "labels": ["weekly-retro"]}}],
                 ]), \
                 patch("jira_util.ensure_weekly_retro_ticket") as mock_ensure, \
                 patch("jira_util.add_comment") as mock_comment2:
                po_weekly_session.record_po_session(
                    iso_week="2026-KW49",
                    performed=True,
                    baseline_sha=real_sha,
                    minutes=35.0,
                    approver="Rainer Blind (PO)",
                    po_sessions_path=jsonl,
                    reviews_dir=reviews,
                    repo_root=tmp,
                    post_jira=True,
                    role="coordinator",
                )
            mock_ensure.assert_not_called()
            mock_comment2.assert_called_once()
            self.assertEqual(mock_comment2.call_args.args[0], "ATT-10500")


class TestPoWeeklySessionAppendOnlyLedger(unittest.TestCase):
    """ATT-10506 (Q50-07 / TST-PRO-165.2 & TST-PRO-165.3): Append-only po_sessions.jsonl & latest-row readers."""

    @staticmethod
    def _init_git_repo(tmp):
        return TestPoWeeklySession._init_git_repo(tmp)

    @tst("TST-PRO-165.2")
    def test_tst_pro_165_2_append_only_supersession_unbacked_sha_and_bare_filename(self):
        """TST-PRO-165.2 / ATT-10506: save_po_session_record preserves prior bytes verbatim, supersedes NOT_PERFORMED, handles bare relative filenames, rejects unbacked SHAs, and keeps ensure-truthfulness idempotent."""
        with tempfile.TemporaryDirectory() as tmp:
            _, real_sha = self._init_git_repo(tmp)
            jsonl = os.path.join(tmp, "docs", "engineering", "reviews", "po_sessions.jsonl")
            reviews = os.path.join(tmp, "docs", "engineering", "reviews")

            # Reject nonexistent SHA deadbeefdeadbeef and non-finite minutes
            with self.assertRaises(ValueError):
                po_weekly_session.record_po_session(
                    iso_week="2026-KW50", performed=True, baseline_sha="deadbeefdeadbeef",
                    minutes=30.0, approver="Rainer Blind (PO)", po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp,
                )
            with self.assertRaises(ValueError):
                po_weekly_session.record_po_session(
                    iso_week="2026-KW50", performed=True, baseline_sha=real_sha,
                    minutes=float("nan"), approver="Rainer Blind (PO)", po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp,
                )

            # 1. Record NOT_PERFORMED, then verify ensure_weekly_session_truthfulness is idempotent (still 1 line)
            r1 = po_weekly_session.ensure_weekly_session_truthfulness("2026-KW50", po_sessions_path=jsonl, reviews_dir=reviews)
            with open(jsonl, "rb") as fh:
                raw_after_np = fh.read()
            r1_again = po_weekly_session.ensure_weekly_session_truthfulness("2026-KW50", po_sessions_path=jsonl, reviews_dir=reviews)
            self.assertEqual(r1_again["recorded_at"], r1["recorded_at"])
            with open(jsonl, "rb") as fh:
                self.assertEqual(fh.read(), raw_after_np)

            # 2. Supersede NOT_PERFORMED with APPROVED -> prior bytes preserved verbatim + supersedes metadata added
            r2 = po_weekly_session.record_po_session(
                iso_week="2026-KW50", performed=True, baseline_sha=real_sha, minutes=30.0,
                approver="Rainer Blind (PO)", po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp,
            )
            self.assertEqual(r2.get("supersedes_status"), "NOT_PERFORMED")
            self.assertEqual(r2.get("supersedes_recorded_at"), r1["recorded_at"])
            with open(jsonl, "rb") as fh:
                raw_after_app = fh.read()
            self.assertTrue(raw_after_app.startswith(raw_after_np), "Prior NOT_PERFORMED line bytes must be preserved verbatim")
            self.assertEqual(len(po_weekly_session.load_po_sessions(jsonl)), 2)

            # 3. Bare relative filename works cleanly without FileNotFoundError on os.makedirs("")
            old_cwd = os.getcwd()
            try:
                os.chdir(tmp)
                po_weekly_session.save_po_session_record(
                    {"iso_week": "2026-KW50", "status": "NOT_PERFORMED", "recorded_at": "2026-12-13T00:00:00+00:00"},
                    jsonl_path="bare_po_sessions.jsonl",
                )
                self.assertTrue(os.path.isfile(os.path.join(tmp, "bare_po_sessions.jsonl")))
            finally:
                os.chdir(old_cwd)

    @tst("TST-PRO-165.3")
    def test_tst_pro_165_3_latest_row_per_week_baseline_and_deviation_resolution(self):
        """TST-PRO-165.3 / ATT-10506: get_last_approved_baseline_sha and collect_open_review_deviations resolve latest row per iso_week."""
        import datetime as dt

        with tempfile.TemporaryDirectory() as tmp:
            git_env, sha1 = self._init_git_repo(tmp)
            with open(os.path.join(tmp, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("v2\n")
            subprocess.run(["git", "add", "."], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10506: v2"], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
            sha2 = subprocess.check_output(["git", "rev-parse", "--short", "HEAD"], cwd=tmp, text=True).strip()

            jsonl = os.path.join(tmp, "po_sessions.jsonl")
            reviews = os.path.join(tmp, "reviews")
            po_weekly_session.record_po_session("2026-KW50", performed=False, po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp)
            po_weekly_session.record_po_session("2026-KW50", performed=True, baseline_sha=sha1, minutes=20.0, approver="Rainer Blind (PO)", po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp)
            po_weekly_session.record_po_session("2026-KW50", performed=True, baseline_sha=sha2, minutes=35.0, approver="Rainer Blind (PO)", po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp)

            self.assertEqual(len(po_weekly_session.load_po_sessions(jsonl)), 3)
            self.assertEqual(po_weekly_session.get_last_approved_baseline_sha(jsonl), sha2)
            self.assertEqual(method_scorecard.read_po_minutes(jsonl, "2026-KW50"), 35.0)
            devs = po_weekly_session.collect_open_review_deviations(
                po_sessions_path=jsonl,
                reviews_dir=reviews,
                today=dt.date(2026, 12, 14),  # 2026-KW51: 2026-KW50 is APPROVED with zero missing prior weeks
            )
            self.assertEqual(devs, [])


class TestInteractivePoCommitHelper(unittest.TestCase):
    """ATT-10795 (C51-05): REQ-PRO-171.3 / TST-PRO-171.3 Interactive-PO template & helper."""

    @staticmethod
    def _init_git_repo(tmp):
        return TestPoWeeklySession._init_git_repo(tmp)

    @tst("TST-PRO-171.3")
    def test_tst_pro_171_3_interactive_po_template_and_po_commit_helper(self):
        """TST-PRO-171.3: .gitmessage-interactive-po and po_weekly_session.py po-commit emit Rule 1.5 trailers and reject invalid PO/model."""
        import verify_requirement_governance as vrg

        tpl_path = os.path.join(REPO_ROOT, ".gitmessage-interactive-po")
        self.assertTrue(os.path.isfile(tpl_path), "Missing repo-root .gitmessage-interactive-po template")
        with open(tpl_path, "r", encoding="utf-8") as fh:
            tpl_txt = fh.read()
        self.assertIn("Interactive-PO:", tpl_txt)
        self.assertIn("Agent-Model:", tpl_txt)

        # Reject invalid ticket, synthetic PO identity, and unspecified model
        with self.assertRaises(ValueError):
            po_weekly_session.build_interactive_po_commit_message("BADKEY", "fix readme")
        with self.assertRaises(ValueError):
            po_weekly_session.build_interactive_po_commit_message("ATT-9882", "fix readme", po_name="agent1")
        with self.assertRaises(ValueError):
            po_weekly_session.build_interactive_po_commit_message("ATT-9882", "fix readme", agent_model="unspecified")

        # Dry-run CLI emits valid Rule 1.5 trailers
        out = po_weekly_session.build_interactive_po_commit_message(
            "ATT-9882",
            "Update GitHub Sponsors README note",
            po_name="Rainer Blind (PO)",
            agent_model="human-only",
            verification="python3 tools/verify_requirement_governance.py -> exit 0",
        )
        self.assertIn("ATT-9882: Update GitHub Sponsors README note", out)
        self.assertIn("Interactive-PO: Rainer Blind (PO)", out)
        self.assertIn("Agent-Model: human-only", out)
        self.assertIn("Verification: python3 tools/verify_requirement_governance.py -> exit 0", out)

        # Real commit via CLI po-commit passes verify_commit_hygiene(require_trailers=True) & bundle exemption
        with tempfile.TemporaryDirectory() as tmp:
            git_env, _ = self._init_git_repo(tmp)
            with open(os.path.join(tmp, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("updated sponsors\n")
            subprocess.run(["git", "add", "README.md"], cwd=tmp, env=git_env, check=True, stdout=subprocess.DEVNULL)
            old_cwd = os.getcwd()
            try:
                os.chdir(tmp)
                rc = po_weekly_session.main([
                    "po-commit",
                    "--repo-root", tmp,
                    "--ticket", "ATT-9882",
                    "-m", "Update Sponsors README",
                    "--po-name", "Rainer Blind (PO)",
                    "--model", "human-only",
                ])
            finally:
                os.chdir(old_cwd)
            self.assertEqual(rc, 0)
            ok_ch, msgs_ch = vrg.verify_commit_hygiene(repo_root=tmp, base_ref="HEAD~1", require_trailers=True)
            self.assertTrue(ok_ch, f"po-commit message must pass strict commit hygiene: {msgs_ch}")
            ok_eb, msgs_eb = vrg.verify_post_cutoff_ticket_evidence_bundles(repo_root=tmp, base_ref="HEAD~1")
            self.assertTrue(ok_eb, f"non-gated Interactive-PO commit must exempt missing manifest.json: {msgs_eb}")


    @tst("TST-PRO-180.3")
    def test_tst_pro_180_3_po_weekly_session_blocks_agents_generic_approvers_and_unconfirmed_cli(self):
        """TST-PRO-180.3 / ATT-10278 (G-03): Block agent roles, JIRA_ACTOR, generic approvers, and unconfirmed CLI record-session/stamp-baseline."""
        with tempfile.TemporaryDirectory() as tmp:
            _, real_sha = self._init_git_repo(tmp)
            jsonl = os.path.join(tmp, "po_sessions.jsonl")
            reviews = os.path.join(tmp, "reviews")

            # 1. Agent roles rejected directly
            for bad_role in ("agent1", "agent2", "qa"):
                with self.assertRaises(ValueError):
                    po_weekly_session.record_po_session(
                        iso_week="2026-KW52", performed=True, baseline_sha=real_sha,
                        minutes=30.0, approver="Rainer Blind (PO)", role=bad_role,
                        po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp,
                    )

            # 2. JIRA_ACTOR agent env var rejected
            with patch.dict(os.environ, {"JIRA_ACTOR": "agent1"}):
                with self.assertRaises(ValueError):
                    po_weekly_session.record_po_session(
                        iso_week="2026-KW52", performed=True, baseline_sha=real_sha,
                        minutes=30.0, approver="Rainer Blind (PO)",
                        po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp,
                    )

            # 3. Generic placeholder approvers rejected (case-insensitive)
            for generic in ("Human PO", "human po", "PO", "Product Owner", ""):
                with self.assertRaises(ValueError):
                    po_weekly_session.record_po_session(
                        iso_week="2026-KW52", performed=True, baseline_sha=real_sha,
                        minutes=30.0, approver=generic,
                        po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp,
                    )

            # 4. CLI record-session and stamp-baseline require --confirm-human-po and exit 1 cleanly on rejection
            clean_env = {k: v for k, v in os.environ.items() if k not in ("JIRA_ACTOR", "ATT_HUMAN_PO_SESSION")}
            with patch.dict(os.environ, clean_env, clear=True):
                rc_no_confirm = po_weekly_session.main([
                    "record-session", "--week", "2026-KW52", "--baseline-sha", real_sha,
                    "--minutes", "30", "--approver", "Rainer Blind (PO)",
                ])
                self.assertEqual(rc_no_confirm, 1)
                rc_stamp_no_confirm = po_weekly_session.main([
                    "stamp-baseline", "--week", "2026-KW52", "--baseline-sha", real_sha,
                    "--approver", "Rainer Blind (PO)", "--all",
                ])
                self.assertEqual(rc_stamp_no_confirm, 1)
                rc_stamp_agent = po_weekly_session.main([
                    "stamp-baseline", "--week", "2026-KW52", "--baseline-sha", real_sha,
                    "--approver", "Rainer Blind (PO)", "--all", "--confirm-human-po", "--as", "agent1",
                ])
                self.assertEqual(rc_stamp_agent, 1)

            # 5. --not-performed remains ungated for autonomous Ceremony 2 truthfulness logging
            with patch("po_weekly_session.DEFAULT_PO_SESSIONS_PATH", jsonl), \
                 patch("po_weekly_session.DEFAULT_REVIEWS_DIR", reviews), \
                 patch("po_weekly_session.record_po_session", wraps=po_weekly_session.record_po_session) as spy_rec:
                rec_np = po_weekly_session.record_po_session(
                    iso_week="2026-KW52", performed=False, po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp,
                )
                self.assertEqual(rec_np["status"], "NOT_PERFORMED")
                self.assertTrue(spy_rec.called)

    def test_extract_po_agenda_items_ignores_rollups_and_picks_canonical_marker(self):
        comments = [
            {"created": "2026-12-21T15:20:00Z", "body": "[Automated comment]\n\nh3. [Schicht-Scorecard-Rollup: 2026-12-21_01_Früh]"},
            {"created": "2026-12-22T09:00:00Z", "body": "[PO-AGENDA] Enforce banalservice tier-a gate\n- Context: ATT-10833"},
            {"created": "2026-12-23T06:25:00Z", "body": "PO Session Agenda Note (2026-12-23):\nPull Pixel 10 raw sidecars automatically."},
            {"created": "2026-12-28T21:19:00Z", "body": "*Weekly PO Decision Session Approved (2026-KW52)*"},
        ]
        items = po_weekly_session.extract_po_agenda_items_from_comments(comments)
        self.assertEqual(len(items), 2)
        self.assertIn("Enforce banalservice tier-a gate", items[0]["title"])
        self.assertIn("PO Session Agenda Note", items[1]["title"])

    @tst("TST-PRO-190.1")
    def test_async_first_po_oversight_suppresses_deviations_and_preserves_approved_precedence(self):
        """TST-PRO-190.1 / ATT-10665: Async PO acceptances record ASYNC_ACTIVE without deviations or synthetic approvals, never overwriting APPROVED."""
        import datetime as dt

        with tempfile.TemporaryDirectory() as tmp:
            _, real_sha = self._init_git_repo(tmp)
            jsonl = os.path.join(tmp, "po_sessions.jsonl")
            reviews = os.path.join(tmp, "reviews")
            rec = po_weekly_session.ensure_weekly_session_truthfulness(
                "2026-KW51",
                po_sessions_path=jsonl,
                reviews_dir=reviews,
                async_accepted_count=3,
                async_ticket_keys=["ATT-1001", "ATT-1002", "ATT-1003"],
            )
            self.assertEqual(rec["status"], "ASYNC_ACTIVE")
            self.assertEqual(rec["async_accepted_count"], 3)
            self.assertIsNone(rec["approver"])
            self.assertIsNone(rec["baseline_sha"])
            self.assertIsNone(rec["human_approved_trailer"])
            self.assertIsNone(rec["deviation"])
            self.assertFalse(os.path.exists(os.path.join(reviews, "po_deviation_2026-KW51.md")))

            devs = po_weekly_session.collect_open_review_deviations(
                po_sessions_path=jsonl, reviews_dir=reviews, today=dt.date(2026, 12, 22),
            )
            self.assertEqual(devs, [])

            # Precedence: APPROVED wins over ASYNC_ACTIVE, and record_async_po_oversight refuses overwriting APPROVED
            app = po_weekly_session.record_po_session(
                iso_week="2026-KW51",
                performed=True,
                baseline_sha=real_sha,
                minutes=25.0,
                approver="Rainer Blind (PO)",
                po_sessions_path=jsonl,
                reviews_dir=reviews,
                repo_root=tmp,
            )
            self.assertEqual(app["status"], "APPROVED")
            with self.assertRaises(ValueError):
                po_weekly_session.record_async_po_oversight("2026-KW51", accepted_count=2, po_sessions_path=jsonl)
            kept = po_weekly_session.ensure_weekly_session_truthfulness(
                "2026-KW51", po_sessions_path=jsonl, reviews_dir=reviews, async_accepted_count=5,
            )
            self.assertEqual(kept["status"], "APPROVED")

            # Advisory 3: generate_weekly_digest Section 5 matches card['open_po_deviations'] when async PO acceptance occurs
            with open(jsonl, "a", encoding="utf-8") as fh:
                fh.write(json.dumps({"iso_week": "2026-KW52", "status": "NOT_PERFORMED", "deviation": "PO session not performed"}) + "\n")
            fake_card = {
                "iso_week": "2026-KW52",
                "continuous_po_reviews": {"accepted_with_po_comment_count": 2},
                "open_po_deviations": [],
            }
            with patch("po_weekly_session.collect_req_diff_headings", return_value=[]), \
                 patch("po_weekly_session.collect_release_plan_diff", return_value=""), \
                 patch("po_weekly_session.sample_accepted_tickets", return_value=[]), \
                 patch("method_scorecard.compute_scorecard", return_value=fake_card), \
                 patch("method_scorecard.render_scorecard_markdown", return_value="SCORECARD"):
                dpath, _ = po_weekly_session.generate_weekly_digest(
                    iso_week="2026-KW52", repo_root=tmp, target_ref="HEAD", base_sha=real_sha,
                    po_sessions_path=jsonl, out_dir=reviews, query_jira=True,
                )
            with open(dpath, "r", encoding="utf-8") as fh:
                dtext = fh.read()
            self.assertIn("## 5. Open Deviations\n* None.", dtext)
            self.assertIn("--milestone <V-MILESTONE>", dtext)

    @tst("TST-PRO-190.2")
    def test_po_away_window_append_only_early_clear_and_truthfulness(self):
        """TST-PRO-190.2 / ATT-10665: PO_AWAY records PLANNED_ABSENCE append-only, suppresses deviations, and preserves completed weeks on early clear."""
        import datetime as dt

        with tempfile.TemporaryDirectory() as tmp:
            jsonl = os.path.join(tmp, "po_sessions.jsonl")
            reviews = os.path.join(tmp, "reviews")
            with self.assertRaises(ValueError):
                po_weekly_session.set_po_away_window("2027-01-10", "2027-01-01", note="bad", po_sessions_path=jsonl)

            w_rec = po_weekly_session.set_po_away_window(
                "2026-12-28", "2027-01-10", note="Winter vacation", po_sessions_path=jsonl,
            )
            self.assertEqual(w_rec["status"], "PLANNED_ABSENCE")
            self.assertIsNone(w_rec["iso_week"])
            self.assertIsNone(w_rec["approver"])
            self.assertIsNone(w_rec["human_approved_trailer"])
            self.assertIn("2026-KW53", w_rec["iso_weeks"])
            self.assertIn("2027-KW01", w_rec["iso_weeks"])
            with open(jsonl, "rb") as fh_b:
                raw_before = fh_b.read()

            self.assertIsNotNone(po_weekly_session.get_active_po_absence("2026-12-30", po_sessions_path=jsonl))
            self.assertIsNone(po_weekly_session.get_active_po_absence("2027-01-11", po_sessions_path=jsonl))

            # Truthfulness during PO_AWAY records PLANNED_ABSENCE (zero po_deviation_*.md)
            t_rec = po_weekly_session.ensure_weekly_session_truthfulness(
                "2026-KW53", po_sessions_path=jsonl, reviews_dir=reviews,
            )
            self.assertEqual(t_rec["status"], "PLANNED_ABSENCE")
            self.assertFalse(os.path.exists(os.path.join(reviews, "po_deviation_2026-KW53.md")))
            self.assertEqual(
                po_weekly_session.collect_open_review_deviations(
                    po_sessions_path=jsonl, reviews_dir=reviews, today=dt.date(2027, 1, 8),
                ),
                [],
            )

            # Early return on 2027-01-05 clears active PO_AWAY immediately while preserving completed 2026-KW53
            po_weekly_session.clear_po_away_window("2027-01-05", note="Returned early", po_sessions_path=jsonl)
            with open(jsonl, "rb") as fh_a:
                raw_after = fh_a.read()
            self.assertTrue(raw_after.startswith(raw_before), "po_sessions.jsonl must remain strictly append-only")
            self.assertIsNone(po_weekly_session.get_active_po_absence("2027-01-05", po_sessions_path=jsonl))
            self.assertIsNotNone(po_weekly_session.get_po_absence_for_iso_week("2026-KW53", po_sessions_path=jsonl))

    @tst("TST-PRO-190.3")
    def test_milestone_scoped_baseline_stamping_and_human_only_guard(self):
        """TST-PRO-190.3 / ATT-10665: record_po_session & stamp_approved_baseline_in_docs support V* milestones while failing closed on invalid/agent attempts."""
        with tempfile.TemporaryDirectory() as tmp:
            _, real_sha = self._init_git_repo(tmp)
            jsonl = os.path.join(tmp, "docs", "engineering", "reviews", "po_sessions.jsonl")
            reviews = os.path.join(tmp, "docs", "engineering", "reviews")
            doc_path = os.path.join(tmp, "docs", "coding_standards.md")
            os.makedirs(os.path.dirname(doc_path), exist_ok=True)
            with open(doc_path, "w", encoding="utf-8") as fh:
                fh.write(
                    "# Coding Standards\n\n"
                    "**Document ID**: `DOC-STD-CODING`  \n"
                    "**Version**: 1.0.7  \n"
                    "**Status**: Reviewed  \n"
                    "**Approver**: Pending PO Sign-Off  \n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.0.7` |\n"
                )
            with self.assertRaises(ValueError):
                po_weekly_session.record_po_session(
                    iso_week="2026-KW53", performed=True, baseline_sha=real_sha, minutes=20.0,
                    approver="Rainer Blind (PO)", milestone="bad-milestone",
                    po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp,
                )
            rec = po_weekly_session.record_po_session(
                iso_week="2026-KW53", performed=True, baseline_sha=real_sha, minutes=25.0,
                approver="Rainer Blind (PO)", milestone="V5.0.0-rc1",
                po_sessions_path=jsonl, reviews_dir=reviews, repo_root=tmp,
                stamp_docs=[doc_path], role="human", confirm_human_po=True, require_explicit_confirm=True,
            )
            self.assertEqual(rec["milestone"], "V5.0.0-rc1")
            with open(doc_path, "r", encoding="utf-8") as fh:
                stamped_txt = fh.read()
            self.assertIn(f"**Last-Approved-Baseline**: V5.0.0-rc1 @ {real_sha}", stamped_txt)
            self.assertIn("**Working-Tip-State**: Clean", stamped_txt)
            with self.assertRaises(ValueError):
                po_weekly_session.stamp_approved_baseline_in_docs(
                    milestone="V5.0.0-rc1", baseline_sha=real_sha, approver="Rainer Blind (PO)",
                    doc_paths=[doc_path], repo_root=tmp, po_sessions_path=jsonl,
                    require_trailer_commit=False, role="agent1", confirm_human_po=True, require_explicit_confirm=True,
                )


if __name__ == "__main__":
    unittest.main()
