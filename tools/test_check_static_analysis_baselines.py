#!/usr/bin/env python3
"""
tools/test_check_static_analysis_baselines.py

Offline unit tests for tools/check_static_analysis_baselines.py (REQ-PRO-123.2 / TST-PRO-123.2).
Uses temporary Git repositories and synthetic XML baselines (zero network/Jira mutations).
"""

import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, os.path.abspath(os.path.dirname(__file__)))

from verify_requirement_governance import tst

from check_static_analysis_baselines import (
    DEFAULT_DETEKT_CEILING,
    DEFAULT_LINT_CEILING,
    DEFAULT_PMD_CEILING,
    check_baseline_ratchet,
    collect_baseline_metrics,
    count_detekt_baseline_entries,
    count_lint_baseline_entries,
    count_lint_recycle_entries,
    count_pmd_baseline_entries,
    format_static_analysis_lines,
    main,
)


def _detekt_xml(count):
    ids = "\n".join(f"    <ID>Rule:File{i}.kt</ID>" for i in range(count))
    return f"<SmellBaseline>\n  <CurrentIssues>\n{ids}\n  </CurrentIssues>\n</SmellBaseline>\n"


def _pmd_xml(count):
    ids = "\n".join(f"    <ID>EmptyCatchBlock:Foo{i}.java#Foo{i}#bar#</ID>" for i in range(count))
    return f"<PmdBaseline>\n  <CurrentViolations>\n{ids}\n  </CurrentViolations>\n</PmdBaseline>\n"


def _lint_xml(count):
    issues = "\n".join(f'  <issue id="Sample{i}" message="msg"/>' for i in range(count))
    return f'<?xml version="1.0" encoding="UTF-8"?>\n<issues format="6">\n{issues}\n</issues>\n'


def _git(cwd, *args):
    subprocess.run(["git", "-C", str(cwd), *args], check=True, capture_output=True, text=True)


class TestCheckStaticAnalysisBaselines(unittest.TestCase):
    def setUp(self):
        self.tmpdir = Path(tempfile.mkdtemp(prefix="att_baseline_ratchet_"))
        (self.tmpdir / "app").mkdir(parents=True)

    def tearDown(self):
        shutil.rmtree(self.tmpdir, ignore_errors=True)

    def _init_git_repo(self, detekt_n, lint_n):
        _git(self.tmpdir, "init")
        _git(self.tmpdir, "config", "user.email", "ci@example.com")
        _git(self.tmpdir, "config", "user.name", "CI")
        (self.tmpdir / "app" / "detekt-baseline.xml").write_text(_detekt_xml(detekt_n), encoding="utf-8")
        (self.tmpdir / "app" / "lint-baseline.xml").write_text(_lint_xml(lint_n), encoding="utf-8")
        _git(self.tmpdir, "add", ".")
        _git(self.tmpdir, "commit", "-m", "ATT-0: base")
        _git(self.tmpdir, "branch", "-M", "develop")
        _git(self.tmpdir, "checkout", "-b", "feature/test")

    def test_xml_counters_and_live_repo_baselines(self):
        self.assertEqual(count_detekt_baseline_entries(_detekt_xml(3)), 3)
        self.assertEqual(count_lint_baseline_entries(_lint_xml(4)), 4)

        passed, details, _ = check_baseline_ratchet()
        self.assertTrue(passed)
        self.assertLessEqual(details["detekt_baseline_count"], DEFAULT_DETEKT_CEILING)
        self.assertEqual(details["lint_baseline_count"], DEFAULT_LINT_CEILING)
        self.assertEqual(details["lint_recycle_count"], 0)
        self.assertLessEqual(DEFAULT_DETEKT_CEILING, 4989)
        self.assertLessEqual(DEFAULT_LINT_CEILING, 128)
        self.assertLessEqual(DEFAULT_PMD_CEILING, 50)

    @tst("TST-PRO-149.3")
    def test_ratcheted_detekt_and_pruned_lint_ceilings_c49_09(self):
        """TST-PRO-149.3 (ATT-10125 / C49-09, ratcheted ATT-10152): Ratcheted Detekt (<=4989), Lint (128) and PMD (50) ceilings hold on live repo."""
        self.assertLessEqual(DEFAULT_DETEKT_CEILING, 4989)
        self.assertEqual(DEFAULT_LINT_CEILING, 128)
        self.assertEqual(DEFAULT_PMD_CEILING, 50)
        passed, details, messages = check_baseline_ratchet(require_pmd=True)
        self.assertTrue(passed, messages)
        self.assertLessEqual(details["detekt_baseline_count"], DEFAULT_DETEKT_CEILING)
        self.assertEqual(details["lint_baseline_count"], 128)
        self.assertEqual(details["lint_recycle_count"], 0)
        self.assertEqual(details["pmd_baseline_count"], 50)

    def test_ratchet_fails_when_recycle_issue_present(self):
        """TST-PRO-133.4: Any Recycle suppression in app/lint-baseline.xml must fail ratchet."""
        (self.tmpdir / "app" / "detekt-baseline.xml").write_text(_detekt_xml(10), encoding="utf-8")
        recycle_xml = (
            '<?xml version="1.0" encoding="UTF-8"?>\n'
            '<issues format="6">\n'
            '  <issue id="Recycle" message="This Cursor should be freed up after use with #close()"/>\n'
            '</issues>\n'
        )
        (self.tmpdir / "app" / "lint-baseline.xml").write_text(recycle_xml, encoding="utf-8")
        self.assertEqual(count_lint_recycle_entries(recycle_xml), 1)
        passed, details, messages = check_baseline_ratchet(
            repo_root=self.tmpdir, max_detekt=100, max_lint=216
        )
        self.assertFalse(passed)
        self.assertEqual(details["lint_recycle_count"], 1)
        self.assertTrue(any("Recycle" in m and "FAIL" in m for m in messages))

    def test_ratchet_passes_on_equal_or_reduced_vs_base_ref(self):
        self._init_git_repo(detekt_n=100, lint_n=20)
        passed, details, _ = check_baseline_ratchet(
            repo_root=self.tmpdir, base_ref="develop", max_detekt=200, max_lint=50
        )
        self.assertTrue(passed)
        self.assertEqual(details["detekt_base_count"], 100)
        self.assertEqual(details["lint_base_count"], 20)

        # Reduced baselines pass
        (self.tmpdir / "app" / "detekt-baseline.xml").write_text(_detekt_xml(95), encoding="utf-8")
        (self.tmpdir / "app" / "lint-baseline.xml").write_text(_lint_xml(18), encoding="utf-8")
        self.assertEqual(
            main(["--repo-root", str(self.tmpdir), "--base-ref", "develop", "--max-detekt", "200", "--max-lint", "50"]),
            0,
        )

    def test_ratchet_fails_when_detekt_or_lint_grows_above_base_ref(self):
        self._init_git_repo(detekt_n=100, lint_n=20)
        (self.tmpdir / "app" / "detekt-baseline.xml").write_text(_detekt_xml(101), encoding="utf-8")
        self.assertEqual(
            main(["--repo-root", str(self.tmpdir), "--base-ref", "develop", "--max-detekt", "200", "--max-lint", "50"]),
            1,
        )

        (self.tmpdir / "app" / "detekt-baseline.xml").write_text(_detekt_xml(100), encoding="utf-8")
        (self.tmpdir / "app" / "lint-baseline.xml").write_text(_lint_xml(21), encoding="utf-8")
        self.assertEqual(
            main(["--repo-root", str(self.tmpdir), "--base-ref", "develop", "--max-detekt", "200", "--max-lint", "50"]),
            1,
        )

    def test_shallow_clone_missing_base_ref_falls_back_to_ceiling(self):
        (self.tmpdir / "app" / "detekt-baseline.xml").write_text(_detekt_xml(50), encoding="utf-8")
        (self.tmpdir / "app" / "lint-baseline.xml").write_text(_lint_xml(10), encoding="utf-8")

        passed, details, messages = check_baseline_ratchet(
            repo_root=self.tmpdir, base_ref="origin/nonexistent", max_detekt=50, max_lint=10
        )
        self.assertTrue(passed)
        self.assertTrue(details["fallback_used"])
        self.assertTrue(any("falling back to ceiling" in m for m in messages))

        passed_over, _, _ = check_baseline_ratchet(
            repo_root=self.tmpdir, base_ref="origin/nonexistent", max_detekt=49, max_lint=10
        )
        self.assertFalse(passed_over)

    def test_collect_baseline_metrics_and_markdown_deltas(self):
        (self.tmpdir / "app" / "detekt-baseline.xml").write_text(_detekt_xml(9500), encoding="utf-8")
        (self.tmpdir / "app" / "lint-baseline.xml").write_text(_lint_xml(230), encoding="utf-8")
        history = [{"static_analysis": {"detekt_baseline_count": 9516, "lint_baseline_count": 238}}]

        sa = collect_baseline_metrics(repo_root=self.tmpdir, history=history)
        self.assertEqual(sa["detekt_baseline_count"], 9500)
        self.assertEqual(sa["lint_baseline_count"], 230)
        self.assertEqual(sa["detekt_delta"], -16)
        self.assertEqual(sa["lint_delta"], -8)

        md = "\n".join(format_static_analysis_lines(sa, 5))
        self.assertIn("Static Analysis Baseline Ratchet", md)
        self.assertIn("9500", md)
        self.assertIn("-16", md)
        self.assertIn("-8", md)

    def test_pmd_baseline_ratchet_and_metrics(self):
        """TST-PRO-123.2 (ATT-9503): PMD baseline XML ratchet, --require-pmd enforcement, and metrics."""
        self.assertEqual(count_pmd_baseline_entries(_pmd_xml(5)), 5)
        self._init_git_repo(detekt_n=100, lint_n=20)
        # Missing app/pmd-baseline.xml fails when --require-pmd is specified
        self.assertEqual(
            main(["--repo-root", str(self.tmpdir), "--require-pmd", "--max-detekt", "200", "--max-lint", "50"]),
            1,
        )

        # Add baseline at 12 entries and commit on base branch to test growth failure
        (self.tmpdir / "app" / "pmd-baseline.xml").write_text(_pmd_xml(12), encoding="utf-8")
        _git(self.tmpdir, "add", "app/pmd-baseline.xml")
        _git(self.tmpdir, "commit", "-m", "ATT-9503: baseline pmd")
        _git(self.tmpdir, "branch", "-f", "develop")

        # Equal passes
        self.assertEqual(
            main([
                "--repo-root", str(self.tmpdir), "--base-ref", "develop",
                "--require-pmd", "--max-detekt", "200", "--max-lint", "50", "--max-pmd", "20",
            ]),
            0,
        )
        # Growth fails
        (self.tmpdir / "app" / "pmd-baseline.xml").write_text(_pmd_xml(13), encoding="utf-8")
        self.assertEqual(
            main([
                "--repo-root", str(self.tmpdir), "--base-ref", "develop",
                "--require-pmd", "--max-detekt", "200", "--max-lint", "50", "--max-pmd", "20",
            ]),
            1,
        )
        # Reduction passes + metrics include PMD row
        (self.tmpdir / "app" / "pmd-baseline.xml").write_text(_pmd_xml(10), encoding="utf-8")
        sa = collect_baseline_metrics(
            repo_root=self.tmpdir,
            history=[{"static_analysis": {"detekt_baseline_count": 100, "lint_baseline_count": 20, "pmd_baseline_count": 12}}],
        )
        self.assertEqual(sa["pmd_baseline_count"], 10)
        self.assertEqual(sa["pmd_ceiling"], DEFAULT_PMD_CEILING)
        self.assertEqual(sa["pmd_delta"], -2)
        md = "\n".join(format_static_analysis_lines(sa, 5))
        self.assertIn("PMD (Legacy Java)", md)
        self.assertIn("-2", md)


class TestAtt10281StaticAnalysisBaselineXmlDom(unittest.TestCase):
    """TST-PRO-187.6 (ATT-10281): XML DOM baseline parsing ignores commented-out entries."""

    @tst("TST-PRO-187.6")
    def test_xml_dom_counters_ignore_commented_entries(self):
        """TST-PRO-187.6: XML comments containing <ID> or <issue id='Recycle'> must not skew baseline counts."""
        detekt_with_comments = (
            "<SmellBaseline>\n"
            "  <!-- <ID>CommentedOut:Fake1.kt</ID> <ID>CommentedOut:Fake2.kt</ID> -->\n"
            "  <CurrentIssues>\n"
            "    <ID>RealRule:Real.kt</ID>\n"
            "  </CurrentIssues>\n"
            "</SmellBaseline>\n"
        )
        lint_with_comments = (
            '<?xml version="1.0" encoding="UTF-8"?>\n'
            '<issues format="6">\n'
            '  <!-- <issue id="Recycle" message="commented out recycle"/> -->\n'
            '  <!-- <issue id="UnusedResources" message="commented out issue"/> -->\n'
            '  <issue id="Sample0" message="real issue"/>\n'
            '</issues>\n'
        )
        pmd_with_comments = (
            "<PmdBaseline>\n"
            "  <!-- <ID>CommentedOut:Foo.java</ID> -->\n"
            "  <CurrentViolations>\n"
            "    <ID>EmptyCatchBlock:Real.java</ID>\n"
            "  </CurrentViolations>\n"
            "</PmdBaseline>\n"
        )
        self.assertEqual(count_detekt_baseline_entries(detekt_with_comments), 1)
        self.assertEqual(count_lint_baseline_entries(lint_with_comments), 1)
        self.assertEqual(count_lint_recycle_entries(lint_with_comments), 0)
        self.assertEqual(count_pmd_baseline_entries(pmd_with_comments), 1)
        # Rootless XML fragments and single-element lint fixtures remain supported and comment-immune
        self.assertEqual(count_detekt_baseline_entries("<ID>a</ID>\n<!-- <ID>c</ID> -->\n<ID>b</ID>\n"), 2)
        self.assertEqual(count_lint_baseline_entries('<issue id="x"/>\n'), 1)


if __name__ == "__main__":
    unittest.main()
