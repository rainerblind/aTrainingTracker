"""Modularized governance subsystem `cli` behind `tools/verify_requirement_governance.py`."""

import argparse
import ast
import bisect
import csv
import datetime
import hashlib
import json
import math
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile
from _governance.diagnostics import _facade_file, _log_swallowed_exception, gov

def _classify_governance_error(msg):
    """Maps a governance ERROR/FAIL message to a canonical error class label."""
    text = str(msg or "")
    if "(REQ-PRO-120" in text or "Last-Approved-Baseline" in text or "Working-Tip-State" in text or "Status 'Approved'" in text:
        return "REQ-PRO-120.2 (Work-Product Headers & Sign-Off)"
    if "Requirement quality check (REQ-PRO-161" in text or re.search(r"\bQ[1-5]\s+\[REQ-", text):
        return "REQ-PRO-161 (Requirement Quality Q1-Q5)"
    if "Ungrounded architecture/system symbol" in text or "sysreq" in text.lower() or "architecture" in text.lower():
        return "Architecture / System Spec Grounding"
    if "Per-ticket evidence" in text or "evidence_summary" in text or "manifest.json" in text:
        return "Ticket Evidence Bundles"
    if "Commit " in text or "Interactive-PO" in text or "ATT-\\d+" in text or "chore(" in text:
        return "Commit Hygiene (REQ-PRO-121.3 / REQ-PRO-151.2)"
    if "Engineering PNG" in text or "KB cap" in text:
        return "PNG Size Cap (ATT-10129 / ATT-10517)"
    if "allowlist" in text.lower() or "Ceremony 2" in text or "REQ-PRO-117" in text:
        return "Retro Write-Allowlist (REQ-PRO-117)"
    if "conflict marker" in text.lower():
        return "Git Conflict Markers"
    if "SensorType" in text:
        return "SensorType Javadocs & Units"
    if "rereview" in text.lower() or "re-review queue" in text.lower() or "post_hoc_claude_rereview_queue" in text:
        return "Post-Hoc Claude Re-Review Queue (ATT-10501)"
    if "sys_verification_record.md" in text or "Q51-05" in text:
        return "SYS.5 Verification Record Jira Sync (ATT-10792)"
    if "release dossier" in text.lower() or "ATT-11011" in text:
        return "Release Dossier Freshness (ATT-11011)"
    if "archaeology" in text.lower() or "deliverable text" in text.lower():
        return "Requirement Archaeology (REQ-PRO-022)"
    if "Composable" in text or "island" in text.lower():
        return "Composable Island Tripwire (Rule 81)"
    if "encapsulation" in text.lower() or "DatabaseManager" in text:
        return "Repository Encapsulation (Rule 81)"
    if (
        "Master table" in text
        or "shard" in text.lower()
        or "directory" in text.lower()
        or "grand total mismatch" in text.lower()
        or "count mismatch" in text.lower()
    ):
        return "Living Doc Structure & Parity"
    if "orphan" in text.lower() or "dangling" in text.lower() or "duplicate" in text.lower() or "unbacked" in text.lower():
        return "REQ/TST Traceability & Evidence"
    return "Other Governance Errors"


def summarize_governance_errors(diagnostics):
    """
    Aggregates ERROR/FAIL lines from `diagnostics` by canonical error class.
    Skips the aggregate REQ-PRO-161 summary banner line when individual Q1-Q5 violation lines exist.
    Returns dict {error_class: count}.
    """
    err_lines = [
        str(m) for m in (diagnostics or [])
        if str(m).startswith("ERROR") or str(m).startswith("FAIL")
    ]
    has_granular_q = any(re.search(r"\bQ[1-5]\s+\[REQ-", m) for m in err_lines)
    counts = {}
    for line in err_lines:
        if has_granular_q and (
            line.startswith("ERROR: Requirement quality check (REQ-PRO-161 / Q1-Q5) failed with")
            or line.startswith("ERROR: Full-repository requirement quality check (REQ-PRO-161 / Q1-Q5) failed with")
        ):
            continue
        cls = _classify_governance_error(line)
        counts[cls] = counts.get(cls, 0) + 1
    return dict(sorted(counts.items(), key=lambda kv: (-kv[1], kv[0])))


def format_weekly_summary_table(diagnostics):
    """Formats a grouped Error Class -> Count summary table for `--weekly` stdout output."""
    counts = summarize_governance_errors(diagnostics)
    total = sum(counts.values())
    lines = [
        "",
        "=== Weekly Governance Summary ===",
        "| Error Class | Count |",
        "| :--- | ---: |",
    ]
    if counts:
        for cls, cnt in counts.items():
            lines.append(f"| {cls} | {cnt} |")
    else:
        lines.append("| *(None)* | 0 |")
    lines.append(f"| **Total Errors** | **{total}** |")
    return "\n".join(lines)


def main(argv=None):
    """CLI interface for verify_requirement_governance.py."""
    import argparse

    parser = argparse.ArgumentParser(
        description="Verify Requirement Archaeology & Chesterton's Fence Governance (REQ-PRO-022)."
    )
    parser.add_argument(
        "--text-file",
        help="Path to file containing deliverable / sub-task description text.",
    )
    parser.add_argument(
        "--diff-file",
        help="Path to file containing git diff of docs/requirements.md (defaults to live git diff).",
    )
    parser.add_argument(
        "--base-ref",
        default=None,
        help="Git base ref to diff against (default: develop).",
    )
    parser.add_argument(
        "--weekly",
        action="store_true",
        help="Enable weekly multi-commit governance mode; resolves --base-ref to the target ISO-week start commit (with Monday <24h prior-week lookback) unless explicit --base-ref or --week is provided.",
    )
    parser.add_argument(
        "--week",
        default=None,
        help="Target ISO week in YYYY-KWww format (e.g. 2026-KW52); resolves --base-ref to the latest commit strictly before Monday 00:00:00 of that week unless explicit --base-ref is provided.",
    )
    parser.add_argument(
        "--offline",
        action="store_true",
        help="Skip live Jira API checks (e.g. sys_verification_record.md Jira sync) when offline.",
    )
    parser.add_argument(
        "--repo-root",
        default=None,
        help="Optional repository root override for standalone governance checks.",
    )
    parser.add_argument(
        "--sync-indexes",
        "--recalc-docs",
        dest="sync_indexes",
        action="store_true",
        help="Recalculate and synchronize master index tables in docs/requirements.md and docs/tests.md.",
    )
    parser.add_argument(
        "--check-text-only",
        action="store_true",
        help="Validate the archaeology section template directly without diff checks.",
    )
    parser.add_argument(
        "--check-composable-islands",
        action="store_true",
        help="Run zero-caller Composable island check only.",
    )
    parser.add_argument(
        "--check-repo-encapsulation",
        action="store_true",
        help="Run repository encapsulation guard check only.",
    )
    parser.add_argument(
        "--check-specs",
        action="store_true",
        help="Run architecture and system spec grounding & SYSREQ parity check only.",
    )
    parser.add_argument(
        "--check-doc-headers",
        action="store_true",
        help="Verify standardized work-product headers, version bumps, and human-only Approved enforcement (REQ-PRO-120).",
    )
    parser.add_argument(
        "--check-living-doc-layout",
        action="store_true",
        help="Verify docs/requirements/ contains only req_*.md and docs/tests/ contains only tst_*.md (REQ-PRO-129.3).",
    )
    parser.add_argument(
        "--check-conflict-markers",
        action="store_true",
        help="Scan tracked files for unresolved Git conflict markers (REQ-PRO-121.3).",
    )
    parser.add_argument(
        "--check-commit-hygiene",
        action="store_true",
        help="Verify post-cutoff commits reference a Jira ATT-\\d+ ticket key (REQ-PRO-121.3).",
    )
    parser.add_argument(
        "--check-develop-since-baseline",
        action="store_true",
        help="Audit first-parent develop commits since the prior sprint/* baseline tag (ATT-10517 / C50-09).",
    )
    parser.add_argument(
        "--exclude-baseline",
        default=None,
        help="Optional sprint/* tag name to exclude when resolving the prior baseline on develop.",
    )
    parser.add_argument(
        "--check-png-caps",
        action="store_true",
        help="Verify new/modified PNGs in walkthroughs/img, emulator_sweeps/img, and ticket screenshots obey <= 250 KB cap (ATT-10129 / ATT-10517).",
    )
    parser.add_argument(
        "--check-sensor-javadocs",
        action="store_true",
        help="Verify every SensorType.java enum constant has a preceding Javadoc with 'Internal unit:' metadata (REQ-PRO-126.2).",
    )
    parser.add_argument(
        "--skip-tripwires",
        action="store_true",
        help="Skip the 3 deterministic Python tripwires.",
    )
    parser.add_argument(
        "--check-gates",
        nargs="?",
        const="",
        default=None,
        help="Verify sprint quality gate records export in docs/engineering/gates/ (optionally specify sprint name).",
    )
    parser.add_argument(
        "--check-metrics",
        nargs="?",
        const="",
        default=None,
        help="Verify sprint process metrics in docs/engineering/metrics/process_metrics.jsonl (optionally specify sprint name).",
    )
    parser.add_argument(
        "--check-qa-audits",
        nargs="?",
        const="",
        default=None,
        help="Verify sprint QA process-compliance audit reports in docs/engineering/qa_audits/ (optionally specify sprint name).",
    )
    parser.add_argument(
        "--check-reviews",
        nargs="?",
        const="",
        default=None,
        help="Verify independent QA review records in docs/engineering/reviews/ (optionally specify sprint name).",
    )
    parser.add_argument(
        "--fail-on-review-deviations",
        action="store_true",
        help="With --check-reviews, fail non-zero if any NOT PERFORMED / SKIPPED weekly or sprint review open deviation exists.",
    )
    parser.add_argument(
        "--require-signed-po-commits",
        action="store_true",
        help="Require cryptographic git commit signatures (%%G? in G/U) on backing Human-Approved PO session commits (REQ-PRO-165.4).",
    )
    parser.add_argument(
        "--revert-for-ticket",
        default=None,
        help="Revert [Verified] REQ/TST specifications linked to a rejected/defective Jira ticket back to [Implemented].",
    )
    parser.add_argument(
        "--defect",
        default=None,
        help="Optional defect Jira key (e.g. ATT-8958) to link when running --revert-for-ticket.",
    )
    parser.add_argument(
        "--check-retro-allowlist",
        nargs="?",
        const="",
        default=None,
        help="Verify autonomous chore(ceremony2) commits obey the evidence/log write-allowlist (REQ-PRO-117.3).",
    )
    parser.add_argument(
        "--check-ticket-evidence",
        nargs="?",
        const="",
        default=None,
        help="Verify per-ticket evidence bundle existence, SHA-256 manifest, JUnit cross-check, and provenance (ATT-9896).",
    )
    parser.add_argument(
        "--check-impact",
        nargs="?",
        const="",
        default=None,
        help="Verify Change-Request Impact Analysis in Stage 1 deliverable (optionally specify analysis file path).",
    )
    parser.add_argument(
        "--enforce-unique",
        "--fail-on-duplicates",
        dest="enforce_unique",
        action="store_true",
        help="Strictly fail if any duplicate REQ/TST heading IDs exist, including legacy duplicates (REQ-PRO-066.3).",
    )
    parser.add_argument(
        "--check-unique-ids",
        action="store_true",
        help="Check living documentation shards for duplicate REQ and TST heading IDs (REQ-PRO-066.1).",
    )
    parser.add_argument(
        "--enforce-links",
        "--fail-on-dangling",
        dest="enforce_links",
        action="store_true",
        help="Strictly fail if any dangling REQ or TST references exist, including legacy references (REQ-PRO-070.4).",
    )
    parser.add_argument(
        "--check-links",
        "--check-dangling-references",
        action="store_true",
        help="Check living documentation shards for dangling REQ and TST citations (REQ-PRO-070.1, REQ-PRO-070.2).",
    )
    parser.add_argument(
        "--coverage",
        action="store_true",
        help="Report bidirectional REQ-TST coverage and TST-to-test-code existence matrix (REQ-PRO-071).",
    )
    parser.add_argument(
        "--coverage-json",
        action="store_true",
        help="Output coverage report in structured JSON format (REQ-PRO-071.5).",
    )
    parser.add_argument(
        "--min-req-tst-coverage",
        type=float,
        default=None,
        help="Minimum required percentage of REQs citing TSTs (0-100).",
    )
    parser.add_argument(
        "--min-tst-code-coverage",
        type=float,
        default=None,
        help="Minimum required percentage of TSTs with test code (0-100).",
    )
    parser.add_argument(
        "--max-code-without-spec",
        type=int,
        default=None,
        help="Maximum allowed count of code tags without specification in living docs.",
    )
    parser.add_argument(
        "--min-bidirectional-coverage",
        type=float,
        default=None,
        help="Minimum required percentage of TSTs cited back by their REQ (0-100).",
    )
    parser.add_argument(
        "--check-evidence",
        action="store_true",
        help="Check living documentation shards for evidence-based requirement status compliance (REQ-PRO-073.4).",
    )
    parser.add_argument(
        "--check-verified-evidence",
        action="store_true",
        help="Verify that all [Verified] TST specifications are backed by method-level test linkage and passing baseline evidence (REQ-PRO-099 / ATT-9515).",
    )
    parser.add_argument(
        "--rebaseline-report",
        action="store_true",
        help="Print the complete ATT-9515 method-level [Verified] TST re-baseline delta report across the repository.",
    )
    parser.add_argument(
        "--ratchet-burndown",
        action="store_true",
        help="Print domain-level legacy [Verified] TST ratchet burn-down progress and milestones (ATT-10106 / Q49-05).",
    )
    parser.add_argument(
        "--triage-unbacked",
        action="store_true",
        help="Classify all unbacked [Verified] TSTs across living-doc shards and report stale ratchet baseline entries (REQ-PRO-101.1).",
    )
    parser.add_argument(
        "--triage-csv",
        type=str,
        default=None,
        help="Optional CSV output path for --triage-unbacked (e.g. docs/engineering/test_evidence/ATT-8145_unbacked_triage.csv).",
    )
    parser.add_argument(
        "--check-test-evidence",
        nargs="?",
        const="",
        default=None,
        help="Verify persistent sprint and release test evidence in docs/engineering/test_evidence/ (REQ-PRO-100.4).",
    )
    parser.add_argument(
        "--test-results-dir",
        type=str,
        default=None,
        help="Path to JUnit XML test results directory (default: app/build/test-results/**).",
    )
    parser.add_argument(
        "--test-archive-path",
        type=str,
        default=None,
        help="Path to JUnit XML test results zip archive.",
    )
    parser.add_argument(
        "--enforce-evidence",
        action="store_true",
        help="Fail if ANY requirement claiming [Verified] lacks an existing TST ID, including legacy items.",
    )
    parser.add_argument(
        "--verify-sys-trace",
        action="store_true",
        help="Verify system-to-software requirement traceability and prefix tailoring (REQ-PRO-076).",
    )
    parser.add_argument(
        "--check-reverse-sys-trace",
        action="store_true",
        help="Fail if any System-Refinement SWE requirement lacks a SYSREQ-* link or Derived (SW-only) rationale (REQ-PRO-103.3).",
    )
    parser.add_argument(
        "--report-sys-coverage",
        action="store_true",
        help="Report detailed SYSREQ-to-SWE coverage matrix (REQ-PRO-076).",
    )
    parser.add_argument(
        "--check-tests-format",
        action="store_true",
        help="Verify that all Tests fields in requirement shards conform to valid TST ID and placeholder syntax (REQ-PRO-075).",
    )
    parser.add_argument(
        "--check-rereview-queue",
        action="store_true",
        help="Verify every tier-a [STAGE6-PROVENANCE] independent=false ticket since 2026-11-29 is queued in post_hoc_claude_rereview_queue.md (ATT-10501).",
    )
    parser.add_argument(
        "--check-release-freshness",
        nargs="?",
        const="",
        default=None,
        help="Check release dossier freshness (>7d / lagging SHA) under docs/releases/V*/ (optionally pass a specific release tag) (ATT-11011).",
    )
    parser.add_argument(
        "--max-dossier-age-days",
        type=float,
        default=7.0,
        help="Maximum allowed age in days for release dossier artifacts (default: 7.0) (ATT-11011).",
    )
    parser.add_argument(
        "--fail-on-stale-dossier",
        action="store_true",
        help="With --check-release-freshness, exit non-zero when any evaluated release dossier is stale (ATT-11011).",
    )
    parser.add_argument(
        "--enforce-attributes",
        "--fail-on-missing-attributes",
        dest="enforce_attributes",
        action="store_true",
        default=True,
        help="Fail verification if any requirement lacks Priority, Type, or Verification Method attributes (REQ-PRO-077, REQ-PRO-094; strict by default).",
    )
    parser.add_argument(
        "--no-enforce-attributes",
        dest="enforce_attributes",
        action="store_false",
        help="Allow legacy requirements to lack attributes with warnings instead of fatal errors.",
    )
    parser.add_argument(
        "--check-attributes",
        action="store_true",
        help="Check living documentation shards for requirement attributes (Priority, Type, Verification Method) (REQ-PRO-077).",
    )
    parser.add_argument(
        "--check-orphans",
        action="store_true",
        help="Verify bidirectional requirement-to-test traceability and ratchet baseline (REQ-PRO-087).",
    )
    parser.add_argument(
        "--traceability-baseline",
        default=None,
        help="Path to traceability baseline JSON file (default: tools/traceability_baseline.json).",
    )
    parser.add_argument(
        "--fail-on-orphans",
        action="store_true",
        default=True,
        help="Fail if unbaselined orphans or ratchet violations are detected (default: True).",
    )
    parser.add_argument(
        "--no-fail-on-orphans",
        dest="fail_on_orphans",
        action="store_false",
        help="Do not fail on unbaselined orphans (warning only).",
    )
    parser.add_argument(
        "--check-code-orphans",
        action="store_true",
        help="Verify that all REQ and TST citations in codebase resolve to authentic living documentation headings (REQ-PRO-104.1).",
    )
    parser.add_argument(
        "--check-shard-headers",
        action="store_true",
        help="Verify that all living documentation domain shard headers match parsed section counts with 100%% parity (REQ-PRO-104.2).",
    )
    parser.add_argument(
        "--check-size",
        action="store_true",
        help="Verify all living documentation shards do not exceed max line limit (REQ-PRO-093.3, REQ-PRO-127.4).",
    )
    parser.add_argument(
        "--max-lines",
        type=int,
        default=4000,
        help="Maximum allowed line count per living documentation shard (default: 4000).",
    )
    parser.add_argument(
        "--check-req-description",
        action="store_true",
        help="Enforce that all newly added living requirements declare a non-empty - **Description**: field against legacy ratchet baseline (REQ-PRO-104.3).",
    )
    parser.add_argument(
        "--check-req-quality",
        action="store_true",
        help="Enforce SWE.1 requirement quality rules (Q1-Q5: status, description, single-SHALL atomicity, solution-free phrasing, verifiability, retirement lifecycle) repo-wide by default (or diff-scoped when --base-ref / --diff-file is supplied without --all) (REQ-PRO-161 / ATT-10447).",
    )
    parser.add_argument(
        "--all",
        action="store_true",
        help="With --check-req-quality, enforce Q1-Q5 across all requirements in all docs/requirements/req_*.md shards (full-repository mode, ATT-10447).",
    )
    parser.add_argument(
        "--report-req-field-coverage",
        action="store_true",
        help="Report field completion coverage percentages (Description, Given-When-Then, Allocation) across all living requirements (REQ-PRO-104.3).",
    )

    args = parser.parse_args(argv)
    base_ref_explicit = args.base_ref is not None
    week_explicit = args.week is not None
    if week_explicit:
        try:
            gov.parse_iso_week(args.week)
        except ValueError as exc:
            parser.error(str(exc))

    if base_ref_explicit:
        if (args.weekly or week_explicit) and not getattr(args, "coverage_json", False):
            if week_explicit:
                print(f"INFO: Explicit --base-ref '{args.base_ref}' takes precedence over --week '{args.week}'.")
            else:
                print(f"INFO: --weekly honoring explicit --base-ref '{args.base_ref}'.")
    elif week_explicit:
        weekly_ref, weekly_desc = gov.resolve_weekly_base_ref(repo_root=args.repo_root, week=args.week)
        args.base_ref = weekly_ref
        if not getattr(args, "coverage_json", False):
            prefix = "--weekly" if args.weekly else f"--week {args.week}"
            print(f"INFO: {prefix} resolved base-ref to {weekly_desc}.")
    elif args.weekly:
        weekly_ref, weekly_desc = gov.resolve_weekly_base_ref(repo_root=args.repo_root)
        args.base_ref = weekly_ref
        if not getattr(args, "coverage_json", False):
            print(f"INFO: --weekly resolved base-ref to {weekly_desc}.")
    else:
        args.base_ref = "develop"

    if args.sync_indexes:
        gov.recalculate_master_index_tables()
        parity_ok, parity_errors = gov.verify_master_table_parity()
        if not parity_ok:
            for e in parity_errors:
                print(f"ERROR: {e}", file=sys.stderr)
            sys.exit(1)
        unique_ok, unique_diag = gov.verify_unique_ids(fail_on_duplicates=args.enforce_unique)
        if not unique_ok:
            for d in unique_diag:
                print(d, file=sys.stderr)
            sys.exit(1)
        links_ok, links_diag = gov.verify_dangling_references(fail_on_dangling=args.enforce_links)
        if not links_ok:
            for d in links_diag:
                print(d, file=sys.stderr)
            sys.exit(1)
        evidence_ok, evidence_diag = gov.verify_requirement_evidence_status(fail_on_unverified=args.enforce_evidence)
        if not evidence_ok:
            for d in evidence_diag:
                print(d, file=sys.stderr)
            sys.exit(1)
        tests_ok, tests_diag = gov.verify_tests_field_format()
        if not tests_ok:
            for d in tests_diag:
                print(d, file=sys.stderr)
            sys.exit(1)
        print("PASS: Master index tables successfully synchronized with 100% parity.")
        sys.exit(0)

    diff_content = None
    if args.diff_file:
        if not os.path.exists(args.diff_file):
            print(f"Error: File {args.diff_file} not found.", file=sys.stderr)
            sys.exit(1)
        with open(args.diff_file, "r", encoding="utf-8") as f:
            diff_content = f.read()

    ran_checks = False
    all_ok = True
    collected_diagnostics = []

    def _record_check(ok, diag, err_only_on_error=False, error_prefix_only=False):
        nonlocal ran_checks, all_ok
        ran_checks = True
        if not ok:
            all_ok = False
        collected_diagnostics.extend(diag)
        for msg in diag:
            if error_prefix_only:
                is_err = not ok and msg.startswith("ERROR")
            elif err_only_on_error:
                is_err = not ok and "ERROR" in msg
            else:
                is_err = not ok
            print(msg, file=sys.stderr if is_err else sys.stdout)

    if args.check_orphans:
        ok, diag, _ = gov.verify_traceability_orphans(
            repo_root=args.repo_root,
            baseline_path=args.traceability_baseline,
            fail_on_orphans=args.fail_on_orphans,
        )
        _record_check(ok, diag, err_only_on_error=True)

    if args.check_code_orphans:
        ok, diag, _ = gov.verify_code_traceability_orphans(
            repo_root=args.repo_root,
            fail_on_orphans=args.fail_on_orphans,
        )
        _record_check(ok, diag, err_only_on_error=True)

    if args.check_shard_headers:
        ok, diag = gov.verify_shard_header_counts(repo_root=args.repo_root)
        _record_check(ok, diag, err_only_on_error=True)

    if args.check_size:
        ok, diag = gov.verify_shard_sizes(repo_root=args.repo_root, max_lines=args.max_lines)
        _record_check(ok, diag, err_only_on_error=True)

    if args.check_req_description:
        ok, diag, _ = gov.verify_req_descriptions(repo_root=args.repo_root, fail_on_missing=True)
        _record_check(ok, diag, err_only_on_error=True)

    if args.check_req_quality:
        run_all_quality = bool(args.all) or (
            diff_content is None and not base_ref_explicit and not week_explicit and not args.weekly
        )
        ok, diag, _ = gov.verify_requirement_quality(
            repo_root=args.repo_root,
            diff_text=diff_content,
            base_ref=args.base_ref,
            weekly=args.weekly,
            check_all=run_all_quality,
        )
        _record_check(ok, diag, err_only_on_error=True)

    if args.report_req_field_coverage:
        cov = gov.calculate_req_field_coverage()
        print(gov.format_req_field_coverage(cov))
        ran_checks = True

    if args.check_evidence:
        ok, diag = gov.verify_requirement_evidence_status(
            repo_root=args.repo_root,
            fail_on_unverified=args.enforce_evidence,
        )
        _record_check(ok, diag)

    if args.verify_sys_trace or args.check_reverse_sys_trace or args.report_sys_coverage:
        ok, diag, report = gov.verify_system_software_traceability(
            repo_root=args.repo_root,
            fail_on_unclassified_swe=args.check_reverse_sys_trace,
        )
        _record_check(ok, diag, err_only_on_error=True)
        if args.report_sys_coverage:
            print("\nSYSREQ-to-SWE Requirement Coverage Report:")
            print(f"Forward Coverage (SYSREQ -> Product REQ): {report['covered_count']}/{report['sysreq_count']} ({report['coverage_pct']}%)")
            for sys_id, reqs in sorted(report["sys_to_swe_map"].items()):
                print(f"  {sys_id} ({len(reqs)} REQs): {', '.join(sorted(reqs))}")
            print(
                f"\nReverse Coverage (Product REQ [System-Refinement] -> SYSREQ): "
                f"{report['swe_refinement_covered_count']}/{report['swe_refinement_total_count']} "
                f"({report['swe_refinement_coverage_pct']}%)"
            )
            print(
                f"Derived (SW-only) System-Refinement REQs: {report['swe_derived_sw_only_count']}"
            )
            print(
                f"Total Classified System-Refinement REQs: "
                f"{report['reverse_classified_count']}/{report['swe_refinement_total_count']} "
                f"({report['reverse_classified_pct']}%)"
            )
            print(f"Unclassified System-Refinement SWE REQs: {len(report['unclassified_swe_refinement_reqs'])}")

    if args.check_verified_evidence:
        ok, diag = gov.verify_verified_test_evidence(
            repo_root=args.repo_root,
            results_dir=args.test_results_dir,
            archive_path=args.test_archive_path,
            diff_text=diff_content,
            base_ref=args.base_ref,
            weekly=args.weekly,
        )
        _record_check(ok, diag, error_prefix_only=True)

    if args.rebaseline_report:
        rb_report = gov.compute_verified_tst_rebaseline_report(
            repo_root=args.repo_root,
            results_dir=args.test_results_dir,
            archive_path=args.test_archive_path,
        )
        print(gov.format_verified_tst_rebaseline_markdown(rb_report))
        bd_report = gov.compute_verified_tst_ratchet_burndown(
            repo_root=args.repo_root,
            rebaseline_report=rb_report,
        )
        print("")
        print(gov.format_verified_tst_ratchet_burndown_markdown(bd_report))
        ran_checks = True

    if args.ratchet_burndown and not args.rebaseline_report:
        bd_report = gov.compute_verified_tst_ratchet_burndown(repo_root=args.repo_root)
        print(gov.format_verified_tst_ratchet_burndown_markdown(bd_report))
        ran_checks = True

    if args.triage_unbacked:
        _, diag = gov.triage_unbacked_verified_tsts(out_csv=args.triage_csv)
        for msg in diag:
            print(msg)
        ran_checks = True

    if args.check_test_evidence is not None:
        target_sprint = args.check_test_evidence if args.check_test_evidence != "" else None
        ok, diag = gov.verify_test_evidence(target_id=target_sprint, repo_root=args.repo_root)
        _record_check(ok, diag, error_prefix_only=True)

    if args.check_tests_format:
        ok, diag = gov.verify_tests_field_format(repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_rereview_queue:
        ok, diag = gov.verify_post_hoc_rereview_queue_completeness(repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_release_freshness is not None:
        if not math.isfinite(args.max_dossier_age_days) or args.max_dossier_age_days <= 0:
            parser.error("--max-dossier-age-days must be a positive finite number.")
        target_tag = args.check_release_freshness.strip() or None
        ok, diag = gov.verify_release_dossier_freshness(
            repo_root=args.repo_root,
            release_tag=target_tag,
            target_ref=(args.base_ref if base_ref_explicit else None),
            max_age_days=args.max_dossier_age_days,
            fail_on_stale=args.fail_on_stale_dossier,
            include_released=(target_tag is not None),
        )
        _record_check(ok, diag)

    if args.check_attributes:
        ok, diag = gov.verify_requirement_attributes(
            repo_root=args.repo_root,
            enforce_attributes=args.enforce_attributes,
            diff_text=diff_content,
            base_ref=args.base_ref,
        )
        _record_check(ok, diag, error_prefix_only=True)

    if (
        args.coverage
        or args.coverage_json
        or args.min_req_tst_coverage is not None
        or args.min_tst_code_coverage is not None
        or args.max_code_without_spec is not None
        or args.min_bidirectional_coverage is not None
    ):
        report = gov.calculate_traceability_coverage()
        ok, diag = gov.verify_coverage_thresholds(
            report,
            min_req_tst_coverage=args.min_req_tst_coverage,
            min_tst_code_coverage=args.min_tst_code_coverage,
            max_code_without_spec=args.max_code_without_spec,
            min_bidirectional_coverage=args.min_bidirectional_coverage,
        )
        ran_checks = True
        if not ok:
            all_ok = False
        if args.coverage_json:
            out_dict = report.to_dict()
            out_dict["gate_result"] = {"passed": ok, "diagnostics": diag}
            print(json.dumps(out_dict, indent=2))
        else:
            print(gov.format_coverage_markdown(report))
            print("")
            for msg in diag:
                print(msg, file=sys.stderr if not ok else sys.stdout)

    if args.check_links:
        ok, diag = gov.verify_dangling_references(repo_root=args.repo_root, fail_on_dangling=args.enforce_links)
        _record_check(ok, diag)

    if args.check_unique_ids:
        ok, diag = gov.verify_unique_ids(repo_root=args.repo_root, fail_on_duplicates=args.enforce_unique)
        _record_check(ok, diag)

    if args.check_impact is not None:
        target_file = args.check_impact.strip() if args.check_impact.strip() else None
        ok, diag = gov.verify_stage1_impact_analysis(analysis_file=target_file, repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_gates is not None:
        target_sprint = args.check_gates if args.check_gates != "" else None
        ok, diag = gov.verify_gate_records(sprint_name=target_sprint, repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_metrics is not None:
        target_sprint = args.check_metrics if args.check_metrics != "" else None
        ok, diag = gov.verify_sprint_metrics(sprint_name=target_sprint, repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_qa_audits is not None:
        target_sprint = args.check_qa_audits if args.check_qa_audits != "" else None
        ok, diag = gov.verify_qa_audits(sprint_name=target_sprint, repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_reviews is not None:
        target_sprint = args.check_reviews if args.check_reviews != "" else None
        ok, diag = gov.verify_independent_reviews(
            sprint_name=target_sprint,
            repo_root=args.repo_root,
            fail_on_open_deviations=args.fail_on_review_deviations,
            require_signed=(True if args.require_signed_po_commits else None),
        )
        _record_check(ok, diag)

    if args.revert_for_ticket:
        res = gov.revert_verified_specs_for_ticket(
            args.revert_for_ticket,
            defect_key=args.defect,
            repo_root=args.repo_root,
            sync_indexes=True,
        )
        print(json.dumps(res, indent=2, ensure_ascii=False))
        sys.exit(0)

    if args.check_retro_allowlist is not None:
        target_ref = args.check_retro_allowlist if args.check_retro_allowlist != "" else None
        ok, diag = gov.verify_retro_write_allowlist(
            commit_ref=target_ref,
            base_ref=args.base_ref,
            repo_root=args.repo_root,
        )
        _record_check(ok, diag)

    if args.check_ticket_evidence is not None:
        target_ticket = args.check_ticket_evidence.strip()
        if target_ticket:
            ok, diag = gov.verify_ticket_evidence_bundle(
                target_ticket, repo_root=args.repo_root, base_ref=args.base_ref
            )
        else:
            ok, diag = gov.verify_post_cutoff_ticket_evidence_bundles(repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_composable_islands:
        ok, diag = gov.verify_composable_islands(diff_text=diff_content, repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_repo_encapsulation:
        ok, diag = gov.verify_repository_encapsulation(diff_text=diff_content, repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_specs:
        ok, diag = gov.verify_architecture_and_system_specs(diff_text=diff_content, repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_doc_headers:
        ok, diag = gov.verify_work_product_headers(
            repo_root=args.repo_root,
            base_ref=args.base_ref,
            check_diff=True,
            require_signed=(True if args.require_signed_po_commits else None),
        )
        _record_check(ok, diag)

    if args.check_living_doc_layout:
        ok, diag = gov.verify_living_doc_directory_layout(repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_conflict_markers:
        ok, diag = gov.verify_conflict_markers(repo_root=args.repo_root)
        _record_check(ok, diag)

    if args.check_commit_hygiene:
        ok, diag = gov.verify_commit_hygiene(repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_develop_since_baseline:
        ok, diag = gov.verify_develop_direct_commits_since_baseline(
            repo_root=args.repo_root,
            exclude_baseline=args.exclude_baseline,
        )
        _record_check(ok, diag)

    if args.check_png_caps:
        ok, diag = gov.verify_engineering_png_caps(repo_root=args.repo_root, base_ref=args.base_ref)
        _record_check(ok, diag)

    if args.check_sensor_javadocs:
        ok, diag = gov.verify_sensor_type_javadocs(repo_root=args.repo_root, require_file=True)
        _record_check(ok, diag)

    if ran_checks and not args.check_text_only:
        if args.weekly and not getattr(args, "coverage_json", False):
            print(format_weekly_summary_table(collected_diagnostics))
        sys.exit(0 if all_ok else 1)

    text_content = ""
    if args.text_file:
        if not os.path.exists(args.text_file):
            print(f"Error: File {args.text_file} not found.", file=sys.stderr)
            sys.exit(1)
        with open(args.text_file, "r", encoding="utf-8") as f:
            text_content = f.read()
    elif not sys.stdin.isatty():
        text_content = sys.stdin.read()

    if not text_content and not args.weekly:
        # Attempt auto-discovery based on current branch or engineering docs
        try:
            git_cwd = args.repo_root if args.repo_root else None
            branch = subprocess.check_output(
                ["git", "rev-parse", "--abbrev-ref", "HEAD"],
                cwd=git_cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8").strip()
            ticket_m = re.search(r"([A-Z]+-\d+)", branch)
            ticket_key = ticket_m.group(1) if ticket_m else None
            if not ticket_key:
                try:
                    for cmd in [["git", "branch", "--contains", "HEAD"], ["git", "log", "-1", "--pretty=%B"], ["git", "status"]]:
                        out = subprocess.check_output(cmd, cwd=git_cwd, stderr=subprocess.DEVNULL, timeout=30).decode("utf-8")
                        m = re.search(r"([A-Z]+-\d+)", out)
                        if m:
                            ticket_key = m.group(1)
                            break
                except Exception as _exc:
                    _log_swallowed_exception("cli.main:869", _exc)
            if ticket_key:
                candidates = [
                    f"docs/engineering/tickets/{ticket_key}.md",
                    f"docs/engineering/test_specs/{ticket_key}_test_spec.md",
                    f"docs/engineering/plans/{ticket_key}_plan.md",
                    f"docs/engineering/walkthroughs/{ticket_key}_walkthrough.md",
                    f"docs/engineering/analysis/{ticket_key}_analysis.md",
                ]
                base_dir = args.repo_root if args.repo_root else "."
                for cand in candidates:
                    cand_path = os.path.join(base_dir, cand)
                    if os.path.exists(cand_path):
                        with open(cand_path, "r", encoding="utf-8") as f:
                            text_content = f.read()
                        break
        except Exception as _exc:
            _log_swallowed_exception("cli.main:886", _exc)

    if args.check_text_only:
        valid, errors = gov.validate_archaeology_section(text_content)
        if valid:
            print("PASS: Archaeology section is structurally valid.")
            sys.exit(0 if all_ok else 1)
        else:
            print("FAIL: Archaeology section validation errors:", file=sys.stderr)
            for err in errors:
                print(f"  - {err}", file=sys.stderr)
            sys.exit(1)

    success, diagnostics = gov.verify_governance(
        deliverable_text=text_content,
        diff_text=diff_content,
        base_ref=args.base_ref,
        skip_tripwires=args.skip_tripwires,
        fail_on_duplicates=args.enforce_unique,
        fail_on_dangling=args.enforce_links,
        fail_on_unverified=args.enforce_evidence,
        enforce_attributes=args.enforce_attributes,
        min_req_tst_coverage=args.min_req_tst_coverage,
        min_tst_code_coverage=args.min_tst_code_coverage,
        max_code_without_spec=args.max_code_without_spec,
        min_bidirectional_coverage=args.min_bidirectional_coverage,
        baseline_path=args.traceability_baseline,
        fail_on_orphans=args.fail_on_orphans,
        repo_root=args.repo_root,
        weekly=args.weekly,
        require_signed=(True if args.require_signed_po_commits else None),
        offline=args.offline,
    )

    for msg in diagnostics:
        if msg.startswith("ERROR") or msg.startswith("FAIL"):
            print(msg, file=sys.stderr)
        else:
            print(msg)

    if args.weekly:
        print(format_weekly_summary_table(diagnostics))

    sys.exit(0 if success else 1)


