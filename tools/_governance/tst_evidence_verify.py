"""Modularized governance subsystem `tst_evidence_verify` behind `tools/verify_requirement_governance.py`."""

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

def compute_verified_tst_rebaseline_report(
    repo_root=None,
    tst_shards=None,
    test_sources=None,
    results_dir=None,
    archive_path=None,
    test_results=None,
    baseline_json_path=None,
):
    """
    Computes the complete, truthful ATT-9515 / Finding C-01 re-baseline audit across all [Verified] TSTs:
      - method_level_linked: TSTs with >= 1 concrete method-level link (@Tst / @tst / method name)
      - method_level_passing: method-level linked AND passing in live JUnit XML or baseline archive
      - method_level_failing: method-level linked AND failing/erroring
      - method_level_skipped: method-level linked AND skipped (0 passing)
      - method_level_pending_baseline: method-level linked, 0 failures/skips, absent from available baseline
      - doc_lint_only_excluded: behavioral SW TST-* referenced ONLY by doc-lint contract tests (AC 3)
      - legacy_comment_only: referenced ONLY via legacy comments/KDoc/'// Linked test specs:' (no method link)
      - completely_unlinked: no method-level link and no legacy text reference
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    preloaded = gov._collect_test_files_for_scanning(test_sources=test_sources, repo_root=repo_root)
    details = gov.extract_method_level_tst_details(
        test_sources=test_sources,
        repo_root=repo_root,
        exclude_doc_lint_for_sw=True,
        _preloaded_files=preloaded,
    )
    by_method = details["by_method"]
    method_by_tst = details["by_tst"]
    doc_lint_excluded_method = details["doc_lint_excluded"]
    legacy_tags = gov.extract_legacy_comment_tst_tags(
        test_sources=test_sources,
        repo_root=repo_root,
        _preloaded_files=preloaded,
    )

    # Load execution evidence: overlay live JUnit XML onto archived weekly baseline JSON (ATT-9515 Bounce 1)
    baseline_info = None
    effective_results = test_results
    if effective_results is None:
        parsed_live = gov.parse_junit_xml_results(
            results_dir=results_dir,
            archive_path=archive_path,
            repo_root=repo_root,
        )
        if results_dir is None and archive_path is None:
            baseline_info = gov.load_archived_baseline_test_results(
                repo_root=repo_root,
                baseline_json_path=baseline_json_path,
            )
        effective_results = gov._overlay_live_junit_onto_baseline(parsed_live, baseline_info)

    gov.correlate_test_results_to_tsts(
        effective_results,
        method_links=by_method,
        exclude_doc_lint_for_sw=True,
    )
    by_tst_exec = effective_results.get("by_tst", {}) if effective_results else {}

    # For pre-ATT-9515 weekly baseline JSON (lacks per-method passed_methods), track archive PASS overlap
    legacy_weekly_pass_tsts = set()
    if baseline_info and not baseline_info.get("has_method_granularity"):
        for tid, tdata in baseline_info.get("tst_results", {}).items():
            if tdata.get("status") == "PASS" and int(tdata.get("passing_cases_count", 0) or 0) > 0:
                legacy_weekly_pass_tsts.add(tid)

    loaded_tsts = gov._load_shard_sources(tst_shards, "docs/tests", repo_root)
    heading_pattern = re.compile(r"^###\s+(TST-[A-Z]+-[0-9]+(?:\.[0-9]+)?)[^:\n]*:\s*([^\n]+)")
    verified_tsts = {}
    all_base_tsts = set()
    for rel_path, lines in loaded_tsts:
        for lno, line in enumerate(lines, 1):
            m = heading_pattern.match(line.strip())
            if m:
                tid = m.group(1)
                base_tid = tid.split(".")[0]
                all_base_tsts.add(base_tid)
                rest = m.group(2)
                if "[Verified]" in rest or "Verified" in rest:
                    verified_tsts[base_tid] = {
                        "raw_id": tid,
                        "file": rel_path,
                        "line": lno,
                    }

    method_level_passing = []
    method_level_failing = []
    method_level_skipped = []
    method_level_pending_baseline = []
    doc_lint_only_excluded = []
    legacy_comment_only = []
    completely_unlinked = []

    for base_tid in sorted(verified_tsts.keys()):
        has_method_link = base_tid in method_by_tst
        exec_rec = by_tst_exec.get(base_tid)

        if has_method_link:
            if exec_rec and exec_rec.get("status") in ("FAIL", "ERROR"):
                method_level_failing.append(base_tid)
            elif exec_rec and len(exec_rec.get("passing_cases", [])) > 0:
                method_level_passing.append(base_tid)
            elif exec_rec and len(exec_rec.get("skipped_cases", [])) > 0:
                method_level_skipped.append(base_tid)
            elif base_tid in legacy_weekly_pass_tsts:
                method_level_passing.append(base_tid)
            else:
                method_level_pending_baseline.append(base_tid)
        else:
            # Check whether failing directly in JUnit despite missing static link
            if exec_rec and exec_rec.get("status") in ("FAIL", "ERROR"):
                method_level_failing.append(base_tid)
                continue
            # Classify why it lacks a method-level link
            leg_locs = legacy_tags.get(base_tid, [])
            if base_tid in doc_lint_excluded_method:
                # Was linked at method level ONLY inside a doc-lint contract test for a SW TST
                non_dl_leg = [
                    loc for loc in leg_locs
                    if not gov.is_doc_lint_contract_test(loc.get("file", "")) or base_tid.startswith("TST-PRO-")
                ]
                if not non_dl_leg:
                    doc_lint_only_excluded.append(base_tid)
                else:
                    legacy_comment_only.append(base_tid)
            elif not leg_locs:
                completely_unlinked.append(base_tid)
            else:
                non_dl_leg = [
                    loc for loc in leg_locs
                    if not gov.is_doc_lint_contract_test(loc.get("file", "")) or base_tid.startswith("TST-PRO-")
                ]
                if not non_dl_leg:
                    doc_lint_only_excluded.append(base_tid)
                else:
                    legacy_comment_only.append(base_tid)

    total_verified = len(verified_tsts)
    method_linked_total = (
        len(method_level_passing)
        + len(method_level_failing)
        + len(method_level_skipped)
        + len(method_level_pending_baseline)
    )

    return {
        "total_tsts": len(all_base_tsts),
        "total_verified_tsts": total_verified,
        "method_level_linked_count": method_linked_total,
        "method_level_linked_pct": round((method_linked_total / total_verified) * 100.0, 1) if total_verified else 100.0,
        "method_level_passing": method_level_passing,
        "method_level_failing": method_level_failing,
        "method_level_skipped": method_level_skipped,
        "method_level_pending_baseline": method_level_pending_baseline,
        "doc_lint_only_excluded": doc_lint_only_excluded,
        "legacy_comment_only": legacy_comment_only,
        "completely_unlinked": completely_unlinked,
        "verified_tsts": verified_tsts,
        "by_tst_exec": by_tst_exec,
        "baseline_target": baseline_info["target"] if baseline_info else ("live_junit_xml" if effective_results and effective_results.get("testcases") else "none"),
        "baseline_commit": baseline_info["commit"] if baseline_info else "",
        "baseline_has_method_granularity": bool(
            (effective_results and effective_results.get("testcases"))
            or (baseline_info and baseline_info.get("has_method_granularity"))
        ),
    }


def format_verified_tst_rebaseline_markdown(report):
    """Formats the ATT-9515 method-level [Verified] TST re-baseline delta as a Markdown table."""
    total = report["total_verified_tsts"]
    def _pct(n):
        return f"{(n / total * 100.0):.1f}%" if total else "0.0%"

    passing = len(report["method_level_passing"])
    pending = len(report["method_level_pending_baseline"])
    failing = len(report["method_level_failing"])
    skipped = len(report["method_level_skipped"])
    linked = report["method_level_linked_count"]
    doc_lint = len(report["doc_lint_only_excluded"])
    legacy = len(report["legacy_comment_only"])
    unlinked = len(report["completely_unlinked"])

    lines = [
        "# [Verified] TST Method-Level Re-Baseline Delta Report (ATT-9515 / Finding C-01)",
        "",
        f"- **Baseline Evidence Source**: `{report['baseline_target']}`"
        + (f" (`{report['baseline_commit'][:12]}`)" if report.get("baseline_commit") else ""),
        f"- **Total Base TST Specifications**: `{report['total_tsts']}` (`{total}` currently marked `[Verified]`)",
        "",
        "| Category | Count | % of `[Verified]` | Verification Disposition |",
        "| :--- | ---: | ---: | :--- |",
        f"| **Method-Level Linked & Passing in Baseline** | {passing} | {_pct(passing)} | Authentically `[Verified]` eligible |",
        f"| **Method-Level Linked (Pending Baseline Run)** | {pending} | {_pct(pending)} | Linked via `@Tst`/`@tst`/method name; awaiting full baseline execution |",
        f"| **Method-Level Linked & Failing / Skipped** | {failing + skipped} | {_pct(failing + skipped)} | Disqualified (`{failing}` fail, `{skipped}` skipped) |",
        f"| **Subtotal: Method-Level Linked** | **{linked}** | **{_pct(linked)}** | Real method-level coverage (replaces inflated string-presence claim) |",
        f"| **Doc-Lint-Only Excluded (SW `TST-*`)** | {doc_lint} | {_pct(doc_lint)} | Excluded from SW verification (AC 3; `TST-PRO-*` only) |",
        f"| **Legacy Comment/KDoc/File-Level Only** | {legacy} | {_pct(legacy)} | Shrinking ratchet pending `@Tst`/`@tst` migration |",
        f"| **Completely Unlinked** | {unlinked} | {_pct(unlinked)} | Hard FAIL (outside ratchet) |",
        f"| **Total `[Verified]` Base TSTs** | **{total}** | **100.0%** | — |",
    ]
    return "\n".join(lines)


def _count_tst_domains(tst_ids):
    """Returns {domain_prefix: count} sorted by (-count, domain_prefix)."""
    counts = {}
    for tid in tst_ids or ():
        parts = str(tid).split("-")
        dom = parts[1] if len(parts) >= 3 and parts[0] == "TST" else "OTHER"
        counts[dom] = counts.get(dom, 0) + 1
    return dict(sorted(counts.items(), key=lambda kv: (-kv[1], kv[0])))


def compute_verified_tst_ratchet_burndown(
    repo_root=None,
    ratchet_path=None,
    tst_shards=None,
    test_sources=None,
    rebaseline_report=None,
):
    """
    Computes live legacy [Verified] TST ratchet burn-down progress by domain against
    tools/verified_tst_ratchet_baseline.json and its burn_down_milestones (ATT-10106 / Q49-05).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    ratchet_data = gov.load_verified_tst_ratchet_baseline(repo_root=repo_root, ratchet_path=ratchet_path)
    meta = ratchet_data.get("metadata") or {}
    ratchet_legacy = ratchet_data.get("legacy_comment_only") or frozenset()
    ratchet_doc_lint = ratchet_data.get("doc_lint_only_excluded") or frozenset()
    ratchet_pending = ratchet_data.get("method_linked_pending_weekly_rerun") or frozenset()

    rb = rebaseline_report
    if rb is None:
        rb = compute_verified_tst_rebaseline_report(
            repo_root=repo_root,
            tst_shards=tst_shards,
            test_sources=test_sources,
        )

    live_legacy = list(rb.get("legacy_comment_only") or [])
    live_doc_lint = list(rb.get("doc_lint_only_excluded") or [])
    live_pending = list(rb.get("method_level_pending_baseline") or [])

    initial_legacy_count = int(meta.get("initial_legacy_comment_only_count") or len(ratchet_legacy))
    live_legacy_count = len(live_legacy)
    burned_down_since_initial = initial_legacy_count - live_legacy_count
    burned_down_pct = round((burned_down_since_initial / initial_legacy_count) * 100.0, 1) if initial_legacy_count > 0 else 100.0

    baseline_dom_map = meta.get("domain_breakdown") or {}
    ratchet_dom_counts = _count_tst_domains(ratchet_legacy)
    live_dom_counts = _count_tst_domains(live_legacy)
    all_doms = sorted(
        set(baseline_dom_map.keys()) | set(ratchet_dom_counts.keys()) | set(live_dom_counts.keys()),
        key=lambda d: (-live_dom_counts.get(d, 0), -ratchet_dom_counts.get(d, 0), d),
    )
    by_domain = []
    for dom in all_doms:
        entry = baseline_dom_map.get(dom)
        if isinstance(entry, dict):
            init_c = int(entry.get("baseline_att9515", ratchet_dom_counts.get(dom, 0)) or 0)
        elif isinstance(entry, int):
            init_c = entry
        else:
            init_c = ratchet_dom_counts.get(dom, 0)
        live_c = live_dom_counts.get(dom, 0)
        by_domain.append({
            "domain": dom,
            "baseline_att9515": init_c,
            "ratchet_file": ratchet_dom_counts.get(dom, 0),
            "live_remaining": live_c,
            "burned_down": init_c - live_c,
        })

    return {
        "exists": ratchet_data.get("exists", False),
        "baseline_ticket": meta.get("ticket", "ATT-9515"),
        "initial_legacy_count": initial_legacy_count,
        "ratchet_file_legacy_count": len(ratchet_legacy),
        "live_legacy_count": live_legacy_count,
        "burned_down_since_initial": burned_down_since_initial,
        "burned_down_pct": burned_down_pct,
        "doc_lint_only_count": len(live_doc_lint),
        "ratchet_file_doc_lint_count": len(ratchet_doc_lint),
        "pending_baseline_count": len(live_pending),
        "ratchet_file_pending_count": len(ratchet_pending),
        "total_verified_tsts": int(rb.get("total_verified_tsts", 0) or 0),
        "method_level_linked_count": int(rb.get("method_level_linked_count", 0) or 0),
        "method_level_linked_pct": float(rb.get("method_level_linked_pct", 0.0) or 0.0),
        "by_domain": by_domain,
        "milestones": list(meta.get("burn_down_milestones") or []),
    }


def format_verified_tst_ratchet_burndown_markdown(burndown):
    """Formats legacy [Verified] TST ratchet burn-down progress by domain and milestone."""
    lines = [
        "# Legacy `[Verified]` TST Ratchet Burn-Down Summary (ATT-10106 / Q49-05)",
        "",
        f"- **Baseline (`{burndown['baseline_ticket']}`)**: `{burndown['initial_legacy_count']}` legacy comment-only (`{burndown['ratchet_file_legacy_count']}` in ratchet allowlist)",
        f"- **Live Remaining**: `{burndown['live_legacy_count']}` legacy comment-only (`-{burndown['burned_down_since_initial']}` / `{burndown['burned_down_pct']:.1f}%` burned down) + `{burndown['doc_lint_only_count']}` doc-lint-only (`{burndown['pending_baseline_count']}` method-linked pending baseline)",
        f"- **Method-Level Coverage**: `{burndown['method_level_linked_count']}/{burndown['total_verified_tsts']}` (`{burndown['method_level_linked_pct']:.1f}%`)",
        "",
        "| Domain | Baseline (`ATT-9515`) | Ratchet File | Live Remaining | Burned Down |",
        "| :--- | ---: | ---: | ---: | ---: |",
    ]
    for row in burndown.get("by_domain", []):
        lines.append(
            f"| `{row['domain']}` | {row['baseline_att9515']} | {row['ratchet_file']} | {row['live_remaining']} | {row['burned_down']} |"
        )
    milestones = burndown.get("milestones") or []
    if milestones:
        lines.extend([
            "",
            "| Milestone | Target Release / Date | Domain Scope | Target Remaining Ceiling |",
            "| :--- | :--- | :--- | ---: |",
        ])
        for ms in milestones:
            doms = ", ".join(ms.get("domains") or [])
            lines.append(
                f"| `{ms.get('id', '?')}` | {ms.get('target_release', '')} ({ms.get('target_date', '')}) | {doms} | <= {ms.get('target_remaining_max', '?')} |"
            )
    return "\n".join(lines)


def _classify_test_runner_domain(file_path, class_name=""):
    """
    Classifies a method-level test link into its execution runner domain (ATT-9515 Bounce 2):
      - 'python_unittest': tools/test_*.py (or *.py)
      - 'android_instrumented': app/src/androidTest/** (or */src/androidTest/**)
      - 'gradle_unit': app/src/test/** (Gradle :app:testDebugUnitTest JVM/Robolectric)
    """
    norm_fp = (file_path or "").replace("\\", "/").lstrip("./")
    if norm_fp:
        if norm_fp.startswith("tools/") or norm_fp.endswith(".py"):
            return "python_unittest"
        if (
            norm_fp.startswith("app/src/androidTest/")
            or "/src/androidTest/" in norm_fp
            or norm_fp.startswith("src/androidTest/")
        ):
            return "android_instrumented"
        return "gradle_unit"
    cls = (class_name or "").strip()
    if cls.startswith("test_"):
        return "python_unittest"
    return "gradle_unit"


def _build_executed_class_sets(test_results):
    """Builds executed class name sets from testcase records (archived weekly baseline + live XMLs)."""
    fqcn_set = set()
    leaf_set = set()
    unqualified_set = set()
    for tc in (test_results or {}).get("testcases", []):
        cname = (tc.get("classname") or "").strip()
        if not cname:
            continue
        fqcn_set.add(cname)
        leaf = cname.split(".")[-1]
        if leaf:
            leaf_set.add(leaf)
            if "$" in leaf:
                leaf_set.add(leaf.split("$")[-1])
                leaf_set.add(leaf.split("$")[0])
        if "." not in cname:
            unqualified_set.add(cname)
    return fqcn_set, leaf_set, unqualified_set


def _is_loc_class_executed(loc, fqcn_set, leaf_set, unqualified_set):
    """Returns True if the test class of `loc` appears in the executed testcase class sets."""
    cls_name = (loc.get("class") or "").strip()
    if cls_name:
        if cls_name in fqcn_set:
            return True
        if "." not in cls_name and cls_name in leaf_set:
            return True
        leaf = cls_name.split(".")[-1]
        if leaf and leaf in unqualified_set:
            return True
        if "$" in leaf and leaf.split("$")[-1] in unqualified_set:
            return True
        if "$" in cls_name and cls_name.split("$")[0] in fqcn_set:
            return True
    else:
        fp = (loc.get("file") or "").strip()
        if fp:
            stem = os.path.splitext(os.path.basename(fp))[0]
            if stem and stem in leaf_set:
                return True
    return False


def _get_git_head_commit(repo_root):
    """Returns current HEAD commit SHA strictly if repo_root is itself a git worktree root, else ''."""
    if not repo_root or not os.path.isdir(repo_root):
        return ""
    try:
        top = subprocess.check_output(
            ["git", "rev-parse", "--show-toplevel"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8").strip()
        if not top or os.path.realpath(top) != os.path.realpath(repo_root):
            return ""
        return subprocess.check_output(
            ["git", "rev-parse", "HEAD"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8").strip()
    except Exception:
        return ""


def _commits_match(commit_a, commit_b):
    """Returns True if two non-empty git commit SHAs match (exact or >=7-char prefix)."""
    a = (commit_a or "").strip().lower()
    b = (commit_b or "").strip().lower()
    if not a or not b:
        return False
    if a == b:
        return True
    if len(a) >= 7 and len(b) >= 7:
        return a.startswith(b) or b.startswith(a)
    return False


def _get_git_changed_files_since_commit(repo_root, baseline_commit, target_paths=None):
    """
    Returns the set of normalized repo-relative paths modified between `baseline_commit` and the
    current working tree strictly when `repo_root` is a git worktree root and `baseline_commit`
    resolves as a valid commit object (ATT-9515 Bounce 3).
    Returns an empty set if `baseline_commit` is empty, unresolvable, or outside a git repo.
    """
    commit_ref = (baseline_commit or "").strip()
    if not repo_root or not commit_ref or not os.path.isdir(repo_root):
        return set()
    try:
        top = subprocess.check_output(
            ["git", "rev-parse", "--show-toplevel"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8").strip()
        if not top or os.path.realpath(top) != os.path.realpath(repo_root):
            return set()
        ret = subprocess.call(
            ["git", "cat-file", "-e", f"{commit_ref}^{{commit}}"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        )
        if ret != 0:
            return set()
        cmd = ["git", "-c", "core.quotepath=false", "diff", "--name-only", commit_ref]
        if target_paths:
            paths = [target_paths] if isinstance(target_paths, str) else list(target_paths)
            cmd.extend(["--"] + paths)
        out = subprocess.check_output(
            cmd,
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8")
        changed = set()
        for line in out.splitlines():
            norm = line.strip().replace("\\", "/").lstrip("./")
            if norm:
                changed.add(norm)
        return changed
    except Exception:
        return set()


def verify_verified_test_evidence(
    repo_root=None,
    results_dir=None,
    archive_path=None,
    test_results=None,
    code_tags=None,
    method_links=None,
    baseline_allowlist=None,
    tst_shards=None,
    diff_text=None,
    base_ref=None,
    ratchet_path=None,
    baseline_json_path=None,
    weekly=False,
):
    """
    Enforces that all [Verified] TST specifications are backed by method-level test linkage and
    passing baseline test evidence (REQ-PRO-099 / ATT-9515 Finding C-01).

    - Rejects any [Verified] TST whose linked testcase reports FAIL or ERROR (never ratcheted).
    - Rejects any [Verified] TST whose linked testcase(s) are all SKIPPED (0 passing).
    - Rejects any net-new or diff-modified [Verified] TST lacking method-level linkage or
      relying solely on a doc-lint contract test for a SW TST-* (even if previously ratcheted).
    - Scopes default-mode AC 2 missing-passing-baseline enforcement by runner domain
      (app/src/test/ Gradle JVM unit tests vs non-Gradle tools/test_*.py & app/src/androidTest/)
      and executed-class/same-commit coverage, while preserving strict full enforcement on
      explicit --test-results-dir / --test-archive-path / injected test_results.
    - Tolerates pre-ATT-9515 legacy comment-only / doc-lint-only entries explicitly listed in
      baseline_allowlist or tools/verified_tst_ratchet_baseline.json, reporting truthful non-inflated counts.
    Returns (success: bool, diagnostics: list[str]).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    ratchet_data = gov.load_verified_tst_ratchet_baseline(repo_root=repo_root, ratchet_path=ratchet_path)
    if baseline_allowlist is not None:
        effective_allowlist = frozenset(baseline_allowlist)
        doc_lint_ratchet = frozenset()
        pending_ratchet = frozenset()
    else:
        effective_allowlist = (
            gov.LEGACY_UNBACKED_VERIFIED_TSTS
            | ratchet_data["legacy_comment_only"]
            | ratchet_data["doc_lint_only_excluded"]
        )
        doc_lint_ratchet = ratchet_data["doc_lint_only_excluded"]
        pending_ratchet = ratchet_data["method_linked_pending_weekly_rerun"]

    # Extract method-level links unless caller explicitly injected code_tags / method_links
    doc_lint_excluded_method = {}
    if method_links is None and code_tags is None:
        details = gov.extract_method_level_tst_details(repo_root=repo_root, exclude_doc_lint_for_sw=True)
        method_links = details["by_method"]
        code_tags = details["by_tst"]
        doc_lint_excluded_method = details["doc_lint_excluded"]
    elif code_tags is None and method_links is not None:
        code_tags = {}
        for (fp, cls_name, m_name), tids in method_links.items():
            for tid in tids:
                code_tags.setdefault(tid, []).append({
                    "file": fp,
                    "class": cls_name,
                    "method": m_name,
                    "link_kind": "method_link",
                })

    # Load test results: overlay live JUnit XML ON TOP OF archived weekly baseline JSON (ATT-9515 Bounce 1)
    baseline_info = None
    parsed_live = None
    has_explicit_results = test_results is not None
    explicit_cli_results = results_dir is not None or archive_path is not None
    live_xml_count = 0
    if test_results is None:
        parsed_live = gov.parse_junit_xml_results(
            results_dir=results_dir,
            archive_path=archive_path,
            repo_root=repo_root,
        )
        live_xml_count = len(parsed_live.get("testcases", []))
        if not explicit_cli_results:
            baseline_info = gov.load_archived_baseline_test_results(
                repo_root=repo_root,
                baseline_json_path=baseline_json_path,
            )
        test_results = gov._overlay_live_junit_onto_baseline(parsed_live, baseline_info)

    gov.correlate_test_results_to_tsts(
        test_results,
        code_tags=code_tags,
        method_links=method_links,
        exclude_doc_lint_for_sw=True,
    )
    by_tst = test_results.get("by_tst", {}) if test_results else {}
    has_method_execution_results = bool(test_results and test_results.get("testcases"))
    baseline_has_method_granularity = bool(baseline_info and baseline_info.get("has_method_granularity"))
    is_explicit_evidence_mode = has_explicit_results or explicit_cli_results
    head_commit = _get_git_head_commit(repo_root) if baseline_has_method_granularity else ""
    baseline_commit = (baseline_info.get("commit") or "").strip() if baseline_info else ""
    baseline_matches_head = baseline_has_method_granularity and _commits_match(baseline_commit, head_commit)
    exec_fqcn_set, exec_leaf_set, exec_unqualified_set = _build_executed_class_sets(test_results)
    baseline_exec_fqcn, baseline_exec_leaf, baseline_exec_unqual = _build_executed_class_sets(baseline_info)
    live_exec_fqcn, live_exec_leaf, live_exec_unqual = (
        _build_executed_class_sets(parsed_live) if (parsed_live and live_xml_count > 0) else (set(), set(), set())
    )
    changed_since_baseline = (
        _get_git_changed_files_since_commit(repo_root, baseline_commit, target_paths=["app/src/test", "app/src/testPlay", "app/src/testOpensource"])
        if (baseline_has_method_granularity and not baseline_matches_head and baseline_commit)
        else set()
    )

    legacy_weekly_pass_tsts = set()
    if baseline_info and not baseline_info.get("has_method_granularity"):
        for tid, tdata in baseline_info.get("tst_results", {}).items():
            if tdata.get("status") == "PASS" and int(tdata.get("passing_cases_count", 0) or 0) > 0:
                legacy_weekly_pass_tsts.add(tid)

    # Identify any newly added or modified [Verified] TSTs in diff_text
    if diff_text is None and base_ref:
        try:
            diff_text = gov.get_git_diff(
                base_ref=base_ref,
                target_paths=["docs/tests.md", "docs/tests/"],
                repo_root=repo_root,
            )
        except Exception:
            diff_text = ""
    diff_verified_tsts = gov._extract_diff_verified_tsts(diff_text)

    loaded_tsts = gov._load_shard_sources(tst_shards, "docs/tests", repo_root)
    heading_pattern = re.compile(r"^###\s+(TST-[A-Z]+-[0-9]+(?:\.[0-9]+)?)[^:\n]*:\s*([^\n]+)")

    verified_tsts = {}
    for rel_path, lines in loaded_tsts:
        for lno, line in enumerate(lines, 1):
            m = heading_pattern.match(line.strip())
            if m:
                tid = m.group(1)
                base_tid = tid.split(".")[0]
                rest = m.group(2)
                if "[Verified]" in rest or "Verified" in rest:
                    verified_tsts[base_tid] = {
                        "raw_id": tid,
                        "file": rel_path,
                        "line": lno,
                    }

    errors = []
    warnings = []
    method_linked_passing_count = 0
    method_linked_pending_count = 0
    ratcheted_legacy_count = 0
    ratcheted_doc_lint_count = 0

    for base_tid in sorted(verified_tsts.keys()):
        info = verified_tsts[base_tid]
        raw_id = info["raw_id"]
        rel_p = info["file"]
        lno = info["line"]
        is_modified_in_diff = base_tid in diff_verified_tsts

        # 1. Hard FAIL on any failing/errored testcase (never ratcheted)
        if base_tid in by_tst:
            tst_data = by_tst[base_tid]
            if tst_data.get("status") in ("FAIL", "ERROR"):
                failing_names = [f"{c['classname']}.{c['name']}: {c['message']}" for c in tst_data["failing_cases"][:3]]
                errors.append(
                    f"{rel_p}:{lno} [{raw_id}] claims [Verified] but associated testcase failed: {', '.join(failing_names)}"
                )
                continue

        # 2. Check authentic method-level linkage (rejecting comment-only & doc-lint-for-SW)
        code_locs = [
            loc for loc in (code_tags.get(base_tid, []) if code_tags else [])
            if loc.get("method")
        ]
        has_method_link = len(code_locs) > 0
        has_passing_exec = base_tid in by_tst and len(by_tst[base_tid].get("passing_cases", [])) > 0
        has_only_skipped_exec = (
            base_tid in by_tst
            and len(by_tst[base_tid].get("passing_cases", [])) == 0
            and len(by_tst[base_tid].get("skipped_cases", [])) > 0
        )

        # Direct passing JUnit testcase with TST ID in method name also counts as method-level passing
        if has_only_skipped_exec:
            errors.append(
                f"{rel_p}:{lno} [{raw_id}] claims [Verified] but linked test method(s) were SKIPPED (0 passing, ATT-9515)."
            )
            continue

        if has_passing_exec:
            method_linked_passing_count += 1
            continue

        if has_method_link:
            # Classify runner domains of all linked methods (ATT-9515 Bounce 2):
            # Gradle JVM unit tests ('gradle_unit') vs Python ('python_unittest') / AndroidTest ('android_instrumented').
            gradle_locs = [
                loc for loc in code_locs
                if _classify_test_runner_domain(loc.get("file", ""), loc.get("class", "")) == "gradle_unit"
            ]
            has_gradle_unit_link = len(gradle_locs) > 0
            any_linked_class_executed = any(
                _is_loc_class_executed(loc, exec_fqcn_set, exec_leaf_set, exec_unqualified_set)
                for loc in code_locs
            )
            any_unchanged_gradle_class_executed_in_baseline = any(
                _is_loc_class_executed(loc, baseline_exec_fqcn, baseline_exec_leaf, baseline_exec_unqual)
                and (loc.get("file") or "").replace("\\", "/").lstrip("./") not in changed_since_baseline
                for loc in gradle_locs
            )

            should_enforce_missing_pass = False
            if has_method_execution_results:
                if is_explicit_evidence_mode:
                    # Explicit --test-results-dir / --test-archive-path / injected test_results:
                    # strict full AC 2 enforcement across all domains (modulo untouched pending_ratchet).
                    should_enforce_missing_pass = True
                elif not has_gradle_unit_link:
                    # Strictly non-Gradle links (tools/test_*.py or app/src/androidTest/) in default
                    # Gradle-XML / Android-weekly-baseline mode: Gradle testDebugUnitTest does NOT run
                    # Python unittest or instrumentation suites, so only enforce if results actually
                    # executed one of its linked classes.
                    should_enforce_missing_pass = any_linked_class_executed
                else:
                    # Gradle JVM unit-test links (app/src/test/) in default mode (ATT-9515 Bounce 2 & 3):
                    # Enforce AC 2 strictly when:
                    #   (a) TST is added/modified in current diff AND live Gradle XMLs are present
                    #       (in --weekly mode, only when a linked class actually executed in live XMLs so
                    #       post-baseline [Verified] TSTs mirror default 'pending baseline rerun'
                    #       tolerance when unrelated single-ticket XMLs sit on disk — ATT-10795), OR
                    #   (b) archived method-granularity baseline matches current HEAD commit, OR
                    #   (c) any linked Gradle test class in an UNMODIFIED file (since baseline_commit) was
                    #       executed in baseline_info (catching unexecuted @Tst helpers in unmodified classes
                    #       without deadlocking post-baseline new methods added to existing test files or
                    #       polluting with stale --verify-warm auto_gate_batches/ XMLs).
                    any_linked_gradle_class_in_live = (
                        live_xml_count > 0
                        and any(
                            _is_loc_class_executed(loc, live_exec_fqcn, live_exec_leaf, live_exec_unqual)
                            for loc in gradle_locs
                        )
                    )
                    if is_modified_in_diff and live_xml_count > 0 and (
                        not weekly or any_linked_gradle_class_in_live
                    ):
                        should_enforce_missing_pass = True
                    elif baseline_has_method_granularity and (
                        baseline_matches_head or any_unchanged_gradle_class_executed_in_baseline
                    ):
                        should_enforce_missing_pass = True

            if should_enforce_missing_pass:
                if is_modified_in_diff or base_tid not in pending_ratchet:
                    errors.append(
                        f"{rel_p}:{lno} [{raw_id}] claims [Verified] with method-level link but 0 passing "
                        f"baseline testcases found (ATT-9515 AC 2)."
                    )
                    continue
            if base_tid in legacy_weekly_pass_tsts:
                method_linked_passing_count += 1
            else:
                method_linked_pending_count += 1
            continue

        # 3. No method-level link (either doc-lint-only, legacy comment-only, or completely unlinked)
        is_doc_lint_only = base_tid in doc_lint_excluded_method or base_tid in doc_lint_ratchet
        if not is_modified_in_diff and base_tid in effective_allowlist:
            if is_doc_lint_only:
                ratcheted_doc_lint_count += 1
            else:
                ratcheted_legacy_count += 1
            if baseline_allowlist is not None:
                # Preserve explicit per-item WARNING when caller passes explicit baseline_allowlist
                warnings.append(
                    f"WARNING (Legacy unbacked TST): {rel_p}:{lno} [{raw_id}] claims [Verified] without method-level "
                    f"test linkage or passing baseline evidence (tolerated in ratchet baseline)."
                )
        else:
            reason = (
                "only referenced by a doc-lint contract test (excluded for SW TST-*, AC 3)"
                if is_doc_lint_only
                else "missing method-level test linkage (@Tst/@tst/method name) or passing baseline evidence"
            )
            scope_note = (
                "modified/added in current diff (ratchet exemption prohibited post-ATT-9515)"
                if is_modified_in_diff
                else "outside ratchet baseline, REQ-PRO-099.3 / ATT-9515"
            )
            errors.append(f"{rel_p}:{lno} [{raw_id}] claims [Verified] but is {reason} ({scope_note}).")

    diagnostics = []
    if errors:
        for err in errors:
            diagnostics.append(f"ERROR: {err}")
        return False, diagnostics

    for warn in warnings:
        diagnostics.append(warn)

    total_v = len(verified_tsts)
    total_method = method_linked_passing_count + method_linked_pending_count
    pct_method = (total_method / total_v * 100.0) if total_v else 100.0
    if baseline_info and live_xml_count > 0:
        baseline_lbl = f"{baseline_info['target']}+live({live_xml_count})"
    elif baseline_info:
        baseline_lbl = baseline_info["target"]
    elif has_method_execution_results:
        baseline_lbl = "live JUnit XML"
    else:
        baseline_lbl = "clean worktree"
    diagnostics.append(
        f"PASS: [Verified] TST method-level evidence gate passed "
        f"(ATT-9515 re-baseline [{baseline_lbl}]: {total_method}/{total_v} [{pct_method:.1f}%] method-level linked "
        f"[{method_linked_passing_count} passing in baseline, {method_linked_pending_count} pending baseline rerun], "
        f"{ratcheted_doc_lint_count} doc-lint-only excluded, {ratcheted_legacy_count} legacy comment-only in shrinking ratchet, "
        f"0 novel violations)."
    )
    return True, diagnostics


def has_verified_test_evidence(
    tst_id,
    repo_root=None,
    test_results=None,
    code_tags=None,
    method_links=None,
    baseline_allowlist=None,
    require_passing_baseline=True,
    baseline_json_path=None,
):
    """
    Checks if a given TST ID is eligible for [Verified] status (REQ-PRO-099.4 / ATT-9515 Finding C-01):
      1. Must have at least one method-level linked test method (@Tst / @tst / canonical method name),
         strictly rejecting comment-only / KDoc / file-level tags and excluding doc-lint contract tests
         from backing behavioral SW TST-*.
      2. When require_passing_baseline=True (default), at least one linked (class_name, method_name)
         must have PASSED (failures == 0, errors == 0, skipped == 0) in test_results or archived baseline.
    Returns (ok: bool, reason: str).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    if baseline_allowlist is None:
        baseline_allowlist = gov.LEGACY_UNBACKED_VERIFIED_TSTS

    base_tid = tst_id.split(".")[0] if "." in tst_id else tst_id

    doc_lint_excluded = {}
    if method_links is None and code_tags is None:
        details = gov.extract_method_level_tst_details(repo_root=repo_root, exclude_doc_lint_for_sw=True)
        method_links = details["by_method"]
        code_tags = details["by_tst"]
        doc_lint_excluded = details["doc_lint_excluded"]

    if test_results is None:
        parsed_live = gov.parse_junit_xml_results(repo_root=repo_root)
        archived = gov.load_archived_baseline_test_results(
            repo_root=repo_root,
            baseline_json_path=baseline_json_path,
        )
        test_results = gov._overlay_live_junit_onto_baseline(parsed_live, archived)

    gov.correlate_test_results_to_tsts(
        test_results,
        code_tags=code_tags,
        method_links=method_links,
        exclude_doc_lint_for_sw=True,
    )
    by_tst = test_results.get("by_tst", {}) if test_results else {}

    # 1. Check execution failures / passes / skips first
    if base_tid in by_tst:
        tst_data = by_tst[base_tid]
        if tst_data.get("status") in ("FAIL", "ERROR"):
            return False, f"Associated linked test method failed ({len(tst_data['failing_cases'])} failure(s))"
        if len(tst_data.get("passing_cases", [])) > 0:
            return True, f"Verified by {len(tst_data['passing_cases'])} passing linked test method(s)"
        if len(tst_data.get("skipped_cases", [])) > 0:
            return False, f"Linked test method(s) were SKIPPED ({len(tst_data['skipped_cases'])} skipped, 0 passing)"

    # 2. Check static method-level linkage
    has_method_link = False
    if method_links:
        has_method_link = any(base_tid in tids for tids in method_links.values())
    elif code_tags and base_tid in code_tags:
        has_method_link = any(bool(loc.get("method")) for loc in code_tags[base_tid])

    if not has_method_link:
        if base_tid in doc_lint_excluded:
            return False, "Excluded: only referenced by doc-lint contract test (TST-PRO-* only, ATT-9515 AC 3)"
        if base_tid in baseline_allowlist:
            return True, "Tolerated in ratchet baseline (legacy unbacked TST)"
        return False, "No method-level linked test method found (comment-only / file-level tags are rejected)"

    if require_passing_baseline:
        return False, "Method-level linked test exists, but no passing baseline test result found for linked method(s)"

    return True, "Method-level linked test method found (baseline execution check disabled)"


def _collect_test_file_index(repo_root, test_sources=None):
    """Indexes test source files under app/src/test, app/src/androidTest, and tools/."""
    test_files = {}
    if isinstance(test_sources, dict):
        for rel_p, content in test_sources.items():
            test_files[rel_p] = content if isinstance(content, str) else "".join(content)
    else:
        for base in ("app/src/test", "app/src/testPlay", "app/src/testOpensource", "app/src/androidTest", "tools", "device_testing"):
            abs_base = os.path.join(repo_root, base)
            if not os.path.isdir(abs_base):
                continue
            for root, _, files in os.walk(abs_base):
                if "hoechstmass" in root:
                    continue
                for fn in sorted(files):
                    if base in ("tools", "device_testing"):
                        if not (fn.startswith("test_") and fn.endswith(".py")):
                            continue
                    elif not (fn.endswith(".kt") or fn.endswith(".java")):
                        continue
                    abs_p = os.path.join(root, fn)
                    rel_p = os.path.relpath(abs_p, repo_root)
                    with open(abs_p, "r", encoding="utf-8", errors="ignore") as fh:
                        test_files[rel_p] = fh.read()
    by_basename = {}
    req_in_tests = {}
    doc_tools_tests = {
        "test_verify_requirement_governance.py",
        "test_generate_test_evidence.py",
        "test_jira_accounts.py",
        "test_shard_living_docs.py",
        "test_extract_pixel_field_evidence.py",
        "test_generate_release_verification_summary.py",
    }
    for rel_p, txt in test_files.items():
        bn = os.path.basename(rel_p)
        by_basename.setdefault(bn, []).append(rel_p)
        for m in re.finditer(r"(?<![A-Za-z0-9_-])REQ-[A-Z]+-[0-9]+(?![A-Za-z0-9_-])", txt):
            req_id = m.group(0)
            if bn in doc_tools_tests and not req_id.startswith("REQ-PRO-"):
                continue
            req_in_tests.setdefault(req_id, set()).add(rel_p)
    return by_basename, req_in_tests


def triage_unbacked_verified_tsts(
    repo_root=None,
    out_csv=None,
    tst_shards=None,
    req_shards=None,
    test_sources=None,
    code_tags=None,
    baseline_allowlist=None,
):
    """
    Classifies all unbacked [Verified] TST specifications across living-doc shards into deterministic
    triage categories ('unit-test-backed', 'UI/manual-only', 'obsolete/duplicate', 'missing test code'),
    flags stale already-backed entries in LEGACY_UNBACKED_VERIFIED_TSTS, and optionally writes a CSV ledger.
    Returns (report: dict, diagnostics: list[str]).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    if baseline_allowlist is None:
        ratchet_data = gov.load_verified_tst_ratchet_baseline(repo_root=repo_root)
        baseline_allowlist = (
            gov.LEGACY_UNBACKED_VERIFIED_TSTS
            | ratchet_data["legacy_comment_only"]
            | ratchet_data["doc_lint_only_excluded"]
        )
    if code_tags is None:
        code_tags = gov.extract_test_code_tags(test_sources=test_sources, repo_root=repo_root)

    by_basename, req_in_tests = _collect_test_file_index(repo_root, test_sources=test_sources)
    loaded_reqs = gov._load_shard_sources(req_shards, "docs/requirements", repo_root)
    loaded_tsts = gov._load_shard_sources(tst_shards, "docs/tests", repo_root)

    req_meta = {}
    for rel_path, lines in loaded_reqs:
        cur = None
        for line in lines:
            m = re.match(r"^###\s+(REQ-[A-Z0-9_-]+):?\s*(.*)$", line.strip())
            if m:
                cur = m.group(1)
                req_meta[cur] = {"vm": "", "tests": "", "verified": "[Verified]" in m.group(2)}
            elif cur:
                if "**Verification Method**:" in line:
                    req_meta[cur]["vm"] = line.split(":", 1)[1].strip()
                elif "**Tests**:" in line:
                    req_meta[cur]["tests"] = line.split(":", 1)[1].strip()

    heading_pat = re.compile(r"^###\s+(TST-[A-Z]+-[0-9]+(?:\.[0-9]+)?)[^:\n]*:\s*([^\n]+)")
    generic_contracts = {
        "TranslationParityTest.kt",
        "test_aspice_swe_audit.py",
        "test_doc_and_system_contracts.py",
        "SystemArchitectureDesignContractTest.kt",
        "SystemLiveTrackingRequirementsContractTest.kt",
        "SystemVerificationProtocolContractTest.kt",
        "ReleaseCiAndLintConfigContractTest.kt",
    }
    generic_kw_pat = re.compile(
        r"translat|format\s+string|locali|parity|aspice|governance|hoechstmass|shard|backfill|sprint\s+metrics",
        re.IGNORECASE,
    )
    manual_ui_pat = re.compile(
        r"(?:\b(?:Tap|Navigate\s+to|Open\s+the|Swipe|Visually|Clear\s+application\s+data|Inspect\s+the|Install|Restart\s+app|Click\s+a|On-Device|Physical\s+device|Screenshot)\b)",
        re.IGNORECASE,
    )

    entries = []
    seen_tst_ids = set()
    duplicate_tst_ids = set()
    parsed_tsts = []

    for rel_path, lines in loaded_tsts:
        cur = None
        block = []
        for lno, line in enumerate(lines, 1):
            m = heading_pat.match(line.strip())
            if m:
                if cur is not None:
                    cur["block"] = "".join(block)
                    parsed_tsts.append(cur)
                tid = m.group(1)
                base_tid = tid.split(".")[0]
                if base_tid in seen_tst_ids:
                    duplicate_tst_ids.add(base_tid)
                seen_tst_ids.add(base_tid)
                rest = m.group(2)
                cur = (
                    {
                        "base_id": base_tid,
                        "raw_id": tid,
                        "file": rel_path,
                        "line": lno,
                        "title": rest.strip(),
                    }
                    if ("[Verified]" in rest or "Verified" in rest)
                    else None
                )
                block = []
            elif cur is not None:
                block.append(line)
        if cur is not None:
            cur["block"] = "".join(block)
            parsed_tsts.append(cur)

    for item in parsed_tsts:
        base_tid = item["base_id"]
        if base_tid in code_tags:
            continue
        block = item["block"]
        title = item["title"]
        reqs = sorted(set(re.findall(r"(?<![A-Za-z0-9_-])REQ-[A-Z]+-[0-9]+(?![A-Za-z0-9_-])", block)))
        vms = sorted({req_meta[r]["vm"] for r in reqs if r in req_meta and req_meta[r]["vm"]})
        vm_str = "; ".join(vms) if vms else "Unspecified"
        comp_m = re.search(r"\*\*Component\*\*:\s*([^\n]+)", block)
        comp = comp_m.group(1) if comp_m else ""
        is_generic_topic = bool(generic_kw_pat.search(title + " " + block))

        explicit_files = [
            p
            for fn in re.findall(r"([A-Za-z0-9_]+Test\.(?:kt|java)|test_[a-z0-9_]+\.py)", block)
            for p in by_basename.get(fn, [])
            if os.path.basename(p) not in generic_contracts or is_generic_topic
        ]
        comp_files = [
            p
            for tok in re.findall(r"\b([A-Za-z0-9_]+)\b", comp)
            for cand in (f"{tok}Test.kt", f"{tok}Test.java", f"test_{tok}.py")
            for p in by_basename.get(cand, [])
        ]
        req_files = [
            p
            for r in reqs
            for p in req_in_tests.get(r, ())
            if os.path.basename(p) not in generic_contracts or is_generic_topic
        ]
        req_tfield_files = [
            p
            for r in reqs
            if r in req_meta
            for fn in re.findall(r"([A-Za-z0-9_]+Test\.(?:kt|java)|test_[a-z0-9_]+\.py)", req_meta[r]["tests"])
            for p in by_basename.get(fn, [])
            if os.path.basename(p) not in generic_contracts or is_generic_topic
        ]
        matched_files = sorted(set(explicit_files or comp_files or req_files or req_tfield_files))

        is_obsolete = (
            base_tid in duplicate_tst_ids
            or bool(re.search(r"\b(?:superseded|obsolete|deprecated|removed\s+by)\b", title, re.IGNORECASE))
            or bool(re.search(r"\*\*Test Description\*\*:\s*(?:\*\*)?(?:SUPERSEDED|OBSOLETE|DEPRECATED)", block, re.IGNORECASE))
        )
        is_manual_vm = ("On-Device Manual" in vm_str and "Unit" not in vm_str) or vm_str == "Review"

        if is_obsolete:
            category = "obsolete/duplicate"
            rec_status = "[Implemented]"
            rec_action = "Downgrade superseded/duplicate spec to [Implemented]"
        elif matched_files and not is_manual_vm:
            category = "unit-test-backed"
            rec_status = "[Verified]"
            rec_action = "Tag existing test file(s) with TST-* ID"
        elif is_manual_vm or (manual_ui_pat.search(block) and not matched_files):
            category = "UI/manual-only"
            rec_status = "[Implemented]"
            rec_action = "Downgrade to [Implemented] pending attested manual protocol"
        else:
            category = "missing test code"
            rec_status = "[Implemented]"
            rec_action = "Downgrade to [Implemented] and file domain test follow-up ticket"

        entries.append({
            "tst_id": base_tid,
            "shard": item["file"],
            "line": item["line"],
            "category": category,
            "recommended_status": rec_status,
            "recommended_action": rec_action,
            "matched_test_files": ";".join(matched_files),
            "linked_reqs": ";".join(reqs),
            "verification_method": vm_str,
            "title": title,
        })

    unbacked_ids = {e["tst_id"] for e in entries}
    stale_baseline = sorted(set(baseline_allowlist) - unbacked_ids)
    by_category = {}
    by_shard = {}
    for e in entries:
        by_category[e["category"]] = by_category.get(e["category"], 0) + 1
        shard_name = os.path.basename(e["shard"])
        by_shard[shard_name] = by_shard.get(shard_name, 0) + 1

    if out_csv:
        abs_csv = out_csv if os.path.isabs(out_csv) else os.path.join(repo_root, out_csv)
        os.makedirs(os.path.dirname(abs_csv), exist_ok=True)
        fieldnames = [
            "tst_id",
            "shard",
            "line",
            "category",
            "recommended_status",
            "recommended_action",
            "matched_test_files",
            "linked_reqs",
            "verification_method",
            "title",
        ]
        with open(abs_csv, "w", encoding="utf-8", newline="") as fh:
            writer = csv.DictWriter(fh, fieldnames=fieldnames)
            writer.writeheader()
            for e in sorted(entries, key=lambda x: (x["shard"], x["line"], x["tst_id"])):
                writer.writerow(e)

    report = {
        "total_unbacked_verified_tsts": len(entries),
        "stale_baseline_count": len(stale_baseline),
        "stale_baseline_ids": stale_baseline,
        "by_category": by_category,
        "by_shard": by_shard,
        "entries": entries,
    }
    diagnostics = [
        f"Unbacked [Verified] TSTs: {len(entries)} | Stale baseline entries: {len(stale_baseline)}",
        "Categories: " + ", ".join(f"{k}={v}" for k, v in sorted(by_category.items())),
        "Shards: " + ", ".join(f"{k}={v}" for k, v in sorted(by_shard.items())),
    ]
    if out_csv:
        diagnostics.append(f"Exported triage CSV ledger to {out_csv}")
    return report, diagnostics



