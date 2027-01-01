#!/usr/bin/env python3
"""
tools/generate_test_evidence.py
ASPICE SWE.4 BP5 / SWE.5 BP7 / SWE.6 BP5 / SUP.8 / REQ-PRO-100 / TST-PRO-100

Generates persistent, baseline-controlled test and coverage evidence in git
(docs/engineering/test_evidence/<target>.md and .json) per sprint completion
and production release or beta build tag.

Ingests:
1. Machine-readable JUnit XML test results (app/build/test-results/**/TEST-*.xml
   or junit-test-results-*.zip).
2. TST-XXX correlation mapping via verify_requirement_governance.
3. Kover XML code coverage report (app/build/reports/kover/reportDebug.xml),
   extracting project-wide and critical package line/branch percentages.
"""

import argparse
import datetime
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from typing import Any, Dict, List, Optional, Tuple

DEFAULT_MIN_TIER2_TESTS = 100
DEFAULT_PYTHON_SUMMARY_REL_PATHS = (
    os.path.join("app", "build", "test-results", "python", "python_junit_summary.json"),
    os.path.join("app", "build", "reports", "python", "python_junit_summary.json"),
)

OVERALL_RESULT_PASS = "PASS"
OVERALL_RESULT_PASS_RECONCILED = "PASS (reconciled)"
OVERALL_RESULT_FAIL = "FAIL"
OVERALL_RESULT_UNKNOWN = "UNKNOWN"
VALID_OVERALL_RESULTS = frozenset({
    OVERALL_RESULT_PASS,
    OVERALL_RESULT_PASS_RECONCILED,
    OVERALL_RESULT_FAIL,
    OVERALL_RESULT_UNKNOWN,
})

LINT_STATUS_PASS = "PASS"
LINT_STATUS_FAIL = "FAIL"
LINT_STATUS_SKIPPED = "SKIPPED"
LINT_STATUS_NOT_RUN = "NOT_RUN"
VALID_LINT_STATUSES = frozenset({
    LINT_STATUS_PASS,
    LINT_STATUS_FAIL,
    LINT_STATUS_SKIPPED,
    LINT_STATUS_NOT_RUN,
})
DEFAULT_LINT_REPORTS_REL_DIR = os.path.join("app", "build", "reports")
DEFAULT_LINT_BASELINE_REL_PATH = os.path.join("app", "lint-baseline.xml")


def _normalize_lint_rel_path(path: Optional[str], repo_root: Optional[str] = None) -> str:
    """Normalizes an Android Lint XML location path to repo-relative POSIX form."""
    raw = str(path or "").strip().replace("\\", "/")
    if not raw:
        return ""
    if repo_root and os.path.isabs(raw):
        try:
            rel = os.path.relpath(raw, os.path.abspath(repo_root)).replace("\\", "/")
            if not rel.startswith("../"):
                raw = rel
        except ValueError:
            pass
    while raw.startswith("./"):
        raw = raw[2:]
    if raw.startswith("src/"):
        return f"app/{raw}"
    return raw


def load_lint_baseline_signatures(
    baseline_path: Optional[str],
    repo_root: Optional[str] = None,
) -> set:
    """Extracts (issue_id, norm_file, line) tuples from app/lint-baseline.xml."""
    signatures = set()
    if not baseline_path or not os.path.isfile(baseline_path):
        return signatures
    try:
        root = ET.parse(baseline_path).getroot()
    except (OSError, ET.ParseError):
        return signatures
    for issue_el in root.findall("issue"):
        issue_id = (issue_el.attrib.get("id") or "").strip()
        if not issue_id:
            continue
        for loc in issue_el.findall("location"):
            norm_file = _normalize_lint_rel_path(loc.attrib.get("file"), repo_root=repo_root)
            line_str = (loc.attrib.get("line") or "").strip()
            if norm_file:
                signatures.add((issue_id, norm_file, line_str))
    return signatures


def discover_lint_xml_files(
    repo_root: str,
    lint_xml_path: Optional[str] = None,
    lint_xml_paths: Optional[List[str]] = None,
) -> List[str]:
    """
    Discovers Android Lint XML reports (explicit paths or app/build/reports/lint-results-*.xml),
    deduplicating byte-identical variant mirrors (e.g., lint-results-playDebug.xml vs lint-results-debug.xml).
    """
    explicit: List[str] = []
    for raw in ([lint_xml_path] if lint_xml_path else []) + list(lint_xml_paths or []):
        cand_raw = str(raw or "").strip()
        if not cand_raw:
            continue
        resolved = cand_raw if os.path.isabs(cand_raw) else os.path.join(repo_root, cand_raw)
        if not os.path.isfile(resolved):
            raise ValueError(f"Android Lint XML report not found: {resolved}")
        norm_abs = os.path.abspath(resolved)
        if norm_abs not in explicit:
            explicit.append(norm_abs)
    if explicit:
        return explicit

    reports_dir = os.path.join(repo_root, DEFAULT_LINT_REPORTS_REL_DIR)
    if not os.path.isdir(reports_dir):
        return []
    candidates = [
        fn for fn in sorted(os.listdir(reports_dir))
        if fn.startswith("lint-results-") and fn.endswith(".xml")
        and os.path.isfile(os.path.join(reports_dir, fn))
    ]
    if not candidates:
        return []

    # Exclude stale variant reports left behind from earlier runs (>60s older than freshest XML).
    mtimes: Dict[str, float] = {}
    for fn in candidates:
        try:
            mtimes[fn] = os.path.getmtime(os.path.join(reports_dir, fn))
        except OSError:
            mtimes[fn] = 0.0
    newest_mtime = max(mtimes.values())
    fresh_candidates = [fn for fn in candidates if (newest_mtime - mtimes.get(fn, 0.0)) <= 60.0]
    if "lint-results-playDebug.xml" in fresh_candidates and "lint-results-debug.xml" in fresh_candidates:
        fresh_candidates = [fn for fn in fresh_candidates if fn != "lint-results-debug.xml"]

    def _priority(fn: str) -> Tuple[int, str]:
        if fn == "lint-results-playDebug.xml":
            return (0, fn)
        if fn == "lint-results-debug.xml":
            return (1, fn)
        return (2, fn)

    selected: List[str] = []
    seen_hashes = set()
    for fn in sorted(fresh_candidates, key=_priority):
        full_p = os.path.abspath(os.path.join(reports_dir, fn))
        try:
            digest = _sha256_file(full_p)
        except OSError:
            digest = full_p
        if digest in seen_hashes:
            continue
        seen_hashes.add(digest)
        selected.append(full_p)
    return selected


def parse_lint_results_xml(
    xml_paths: List[str],
    repo_root: Optional[str] = None,
    baseline_xml_path: Optional[str] = None,
) -> Dict[str, Any]:
    """
    Parses Android Lint lint-results-*.xml report(s), counting non-baseline Error/Fatal issues.
    Issues matching (id, file, line) in app/lint-baseline.xml are excluded.
    """
    eff_baseline = baseline_xml_path or (
        os.path.join(repo_root, DEFAULT_LINT_BASELINE_REL_PATH) if repo_root else None
    )
    baseline_sigs = load_lint_baseline_signatures(eff_baseline, repo_root=repo_root)

    error_findings: List[str] = []
    lint_warnings = 0
    baselined_filtered = 0
    seen_issues = set()
    rel_xml_files: List[str] = []

    for xml_path in xml_paths:
        try:
            root = ET.parse(xml_path).getroot()
        except (OSError, ET.ParseError) as exc:
            raise ValueError(f"Failed to parse Android Lint XML '{xml_path}': {exc}") from exc

        if repo_root:
            try:
                rel_p = os.path.relpath(xml_path, os.path.abspath(repo_root)).replace("\\", "/")
                rel_xml_files.append(xml_path if rel_p.startswith("../") else rel_p)
            except ValueError:
                rel_xml_files.append(xml_path)
        else:
            rel_xml_files.append(xml_path)

        for issue_el in root.findall("issue"):
            issue_id = (issue_el.attrib.get("id") or "Lint").strip()
            severity = (issue_el.attrib.get("severity") or "Warning").strip()
            message = " ".join((issue_el.attrib.get("message") or "").split())

            locs = issue_el.findall("location")
            parsed_locs: List[Tuple[str, str]] = []
            for loc in locs:
                norm_file = _normalize_lint_rel_path(loc.attrib.get("file"), repo_root=repo_root)
                line_str = (loc.attrib.get("line") or "").strip()
                if norm_file or line_str:
                    parsed_locs.append((norm_file, line_str))

            non_baselined_locs: List[Tuple[str, str]] = []
            for norm_file, line_str in parsed_locs:
                is_baselined = bool(
                    norm_file
                    and (
                        (issue_id, norm_file, line_str) in baseline_sigs
                        or (issue_id, norm_file, "") in baseline_sigs
                    )
                )
                if not is_baselined:
                    non_baselined_locs.append((norm_file, line_str))

            if parsed_locs and not non_baselined_locs:
                baselined_filtered += 1
                continue

            primary_file = next((nf for nf, _ in non_baselined_locs if nf), "app")
            first_line = next((ln for _, ln in non_baselined_locs if ln), "?")
            dedup_key = (issue_id, primary_file, first_line, severity.lower(), message)
            if dedup_key in seen_issues:
                continue
            seen_issues.add(dedup_key)

            if severity.lower() in ("error", "fatal"):
                error_findings.append(f"{primary_file}:{first_line} [{issue_id}/{severity}] {message}")
            else:
                lint_warnings += 1

    return {
        "xml_files": rel_xml_files,
        "lint_errors": len(error_findings),
        "lint_warnings": lint_warnings,
        "error_findings": error_findings,
        "baselined_filtered": baselined_filtered,
    }


def resolve_lint_evidence(
    repo_root: str,
    lint_status: Optional[str] = None,
    lint_errors: Optional[int] = None,
    lint_seconds: Optional[float] = None,
    lint_xml_path: Optional[str] = None,
    lint_xml_paths: Optional[List[str]] = None,
    baseline_xml_path: Optional[str] = None,
) -> Dict[str, Any]:
    """
    Resolves structured lint_status (PASS/FAIL/SKIPPED/NOT_RUN), lint_errors (int),
    and lint_seconds (float|None) from explicit CLI args and/or app/build/reports/lint-results-*.xml.
    """
    norm_status: Optional[str] = None
    if lint_status is not None and str(lint_status).strip():
        norm_status = str(lint_status).strip().upper().replace("-", "_")
        if norm_status not in VALID_LINT_STATUSES:
            raise ValueError(
                f"Invalid --lint-status '{lint_status}' (expected one of {', '.join(sorted(VALID_LINT_STATUSES))})."
            )

    norm_errors: Optional[int] = None
    if lint_errors is not None:
        try:
            norm_errors = int(lint_errors)
        except (TypeError, ValueError) as exc:
            raise ValueError(f"Invalid --lint-errors '{lint_errors}': must be an integer >= 0.") from exc
        if norm_errors < 0:
            raise ValueError(f"--lint-errors must be >= 0 (got {norm_errors}).")

    norm_seconds: Optional[float] = None
    if lint_seconds is not None:
        try:
            norm_seconds = round(float(lint_seconds), 3)
        except (TypeError, ValueError) as exc:
            raise ValueError(f"Invalid --lint-seconds '{lint_seconds}': must be a number >= 0.") from exc
        if norm_seconds < 0:
            raise ValueError(f"--lint-seconds must be >= 0 (got {norm_seconds}).")

    has_explicit_xml = bool(lint_xml_path or lint_xml_paths)
    should_discover_xml = has_explicit_xml or norm_status not in (
        LINT_STATUS_SKIPPED,
        LINT_STATUS_NOT_RUN,
    )
    xml_files = (
        discover_lint_xml_files(repo_root, lint_xml_path=lint_xml_path, lint_xml_paths=lint_xml_paths)
        if should_discover_xml
        else []
    )

    parsed: Optional[Dict[str, Any]] = None
    if xml_files:
        parsed = parse_lint_results_xml(xml_files, repo_root=repo_root, baseline_xml_path=baseline_xml_path)

    parsed_errors = int(parsed["lint_errors"]) if parsed else 0
    eff_errors = max(parsed_errors, norm_errors) if norm_errors is not None else parsed_errors

    if eff_errors > 0:
        eff_status = LINT_STATUS_FAIL
    elif norm_status is not None:
        eff_status = norm_status
    elif xml_files:
        eff_status = LINT_STATUS_PASS
    else:
        eff_status = LINT_STATUS_NOT_RUN

    return {
        "lint_status": eff_status,
        "lint_errors": int(eff_errors),
        "lint_seconds": norm_seconds,
        "lint_warnings": int(parsed["lint_warnings"]) if parsed else 0,
        "xml_files": list(parsed["xml_files"]) if parsed else [],
        "error_findings": list(parsed["error_findings"]) if parsed else [],
        "baselined_filtered": int(parsed["baselined_filtered"]) if parsed else 0,
    }


def derive_overall_test_result(
    test_summary: Dict[str, Any],
    rerun_provenance: Optional[Dict[str, Any]] = None,
    single_full_green_run: bool = False,
    lint_summary: Optional[Dict[str, Any]] = None,
    coverage_summary: Optional[Dict[str, Any]] = None,
) -> str:
    """
    Derives the machine-readable Overall Test Result enum (AC 4 / ATT-10512 / C50-08 / ATT-11008):
      - 'FAIL' when failures > 0 or errors > 0 (or lint_status == 'FAIL' / lint_errors > 0,
        or measured critical_floors_status == 'FAIL')
      - 'UNKNOWN' when total <= 0
      - 'PASS (reconciled)' when first_run_failures > 0 (or had_first_run_failures is True)
        unless single_full_green_run=True certifies a full green run on the integrated SHA
      - 'PASS' otherwise.
    """
    failures = int((test_summary or {}).get("failures", 0) or 0)
    errors = int((test_summary or {}).get("errors", 0) or 0)
    total = int((test_summary or {}).get("total", 0) or 0)
    if failures > 0 or errors > 0:
        return OVERALL_RESULT_FAIL
    if lint_summary is not None:
        l_status = str(lint_summary.get("lint_status") or "").strip().upper()
        l_errors = int(lint_summary.get("lint_errors", 0) or 0)
        if l_status == LINT_STATUS_FAIL or l_errors > 0:
            return OVERALL_RESULT_FAIL
    if coverage_summary is not None and coverage_summary.get("measured", False):
        if str(coverage_summary.get("critical_floors_status") or "").strip().upper() == "FAIL":
            return OVERALL_RESULT_FAIL
    if total <= 0:
        return OVERALL_RESULT_UNKNOWN
    rp = rerun_provenance or {}
    fr_failures = int(rp.get("first_run_failures") or 0)
    had_fr = bool(rp.get("had_first_run_failures")) or fr_failures > 0
    if had_fr and not single_full_green_run:
        return OVERALL_RESULT_PASS_RECONCILED
    return OVERALL_RESULT_PASS


def _load_sibling_baseline_manager():
    """Loads sibling tools/baseline_manager.py without colliding with unrelated cached sys.modules entries (ATT-10562)."""
    import importlib.util
    sibling_path = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "baseline_manager.py"))
    for mod_name in ("baseline_manager", "tools.baseline_manager"):
        cached = sys.modules.get(mod_name)
        if cached is not None and os.path.abspath(getattr(cached, "__file__", "") or "") == sibling_path:
            return cached
    try:
        from tools import baseline_manager as _pkg_bm
        if os.path.abspath(getattr(_pkg_bm, "__file__", "") or "") == sibling_path:
            return _pkg_bm
    except ImportError:
        pass
    spec = importlib.util.spec_from_file_location("_att_sibling_baseline_manager", sibling_path)
    if spec is None or spec.loader is None:
        return None
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def _load_sibling_auto_gate():
    """Loads sibling tools/auto_gate.py without colliding with unrelated cached sys.modules entries."""
    import importlib.util
    sibling_path = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "auto_gate.py"))
    cached = sys.modules.get("auto_gate")
    if cached is not None and os.path.abspath(getattr(cached, "__file__", "") or "") == sibling_path:
        return cached
    try:
        from tools import auto_gate as _pkg_ag
        if os.path.abspath(getattr(_pkg_ag, "__file__", "") or "") == sibling_path:
            return _pkg_ag
    except ImportError:
        pass
    spec = importlib.util.spec_from_file_location("_att_sibling_auto_gate", sibling_path)
    if spec is None or spec.loader is None:
        return None
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def discover_python_test_files(repo_root: str) -> List[str]:
    """Returns sorted repo-relative paths for tools/test_*.py and device_testing/test_*.py suites."""
    found = []
    for sub_dir in ("tools", "device_testing"):
        abs_dir = os.path.join(repo_root, sub_dir)
        if not os.path.isdir(abs_dir):
            continue
        for fname in sorted(os.listdir(abs_dir)):
            if fname.startswith("test_") and fname.endswith(".py") and os.path.isfile(os.path.join(abs_dir, fname)):
                found.append(os.path.join(sub_dir, fname).replace(os.sep, "/"))
    return sorted(found)


def _normalize_python_testcases(raw_cases: List[Dict[str, Any]], source_label: str) -> Tuple[List[Dict[str, Any]], Dict[str, Any]]:
    """Converts structured Python testcases (from python_junit_summary.json or run_python_tests) into verify_requirement_governance format."""
    normalized: List[Dict[str, Any]] = []
    summary = {"total": 0, "passed": 0, "failures": 0, "errors": 0, "skipped": 0, "time": 0.0, "source": source_label}
    for tc in raw_cases or []:
        if not isinstance(tc, dict):
            continue
        raw_status = str(tc.get("status", "PASS")).strip().upper()
        if raw_status == "SKIP":
            status = "SKIPPED"
        elif raw_status in ("PASS", "FAIL", "ERROR", "SKIPPED"):
            status = raw_status
        else:
            status = "ERROR"
        dur = float(tc.get("duration_s", tc.get("time", 0.0)) or 0.0)
        cls_name = str(tc.get("classname") or "").strip()
        m_name = str(tc.get("name") or "").strip()
        src = str(tc.get("source_file") or tc.get("source") or source_label).strip()
        msg = str(tc.get("message") or "")
        normalized.append({
            "source": src,
            "classname": cls_name,
            "name": m_name,
            "time": dur,
            "status": status,
            "message": msg,
            "tst_ids": [],
        })
        summary["total"] += 1
        summary["time"] += dur
        if status == "PASS":
            summary["passed"] += 1
        elif status == "FAIL":
            summary["failures"] += 1
        elif status == "ERROR":
            summary["errors"] += 1
        elif status == "SKIPPED":
            summary["skipped"] += 1
    summary["time"] = round(summary["time"], 6)
    return normalized, summary


def parse_python_results_json(json_paths: List[str]) -> Tuple[List[Dict[str, Any]], Dict[str, Any]]:
    """Parses one or more python_junit_summary.json files into normalized testcases and summary totals."""
    all_raw: List[Dict[str, Any]] = []
    sources: List[str] = []
    for jp in json_paths or []:
        if not jp or not os.path.isfile(jp):
            continue
        with open(jp, "r", encoding="utf-8") as fh:
            data = json.load(fh)
        if isinstance(data, list):
            all_raw.extend(data)
            sources.append(jp)
        elif isinstance(data, dict):
            tcs = data.get("testcases")
            if isinstance(tcs, list):
                all_raw.extend(tcs)
                sources.append(jp)
    return _normalize_python_testcases(all_raw, ", ".join(sources) if sources else "python_junit_summary.json")

try:
    from tools.verify_requirement_governance import (
        compute_verified_tst_rebaseline_report,
        correlate_test_results_to_tsts,
        extract_method_level_tst_links,
        extract_test_code_tags,
        parse_junit_xml_results,
    )
except ImportError:
    try:
        from verify_requirement_governance import (  # type: ignore
            compute_verified_tst_rebaseline_report,
            correlate_test_results_to_tsts,
            extract_method_level_tst_links,
            extract_test_code_tags,
            parse_junit_xml_results,
        )
    except ImportError:
        compute_verified_tst_rebaseline_report = None  # type: ignore
        correlate_test_results_to_tsts = None  # type: ignore
        extract_method_level_tst_links = None  # type: ignore
        extract_test_code_tags = None  # type: ignore
        parse_junit_xml_results = None  # type: ignore


CRITICAL_SUBSYSTEMS = {
    "tracking": {
        "name": "Critical Tracking",
        "packages": ["com.atrainingtracker.trainingtracker.tracker"],
        "line_floor": 55.0,
        "branch_floor": 45.0,
    },
    "filters": {
        "name": "Critical Filters",
        "packages": ["com.atrainingtracker.banalservice.filters"],
        "line_floor": 70.0,
        "branch_floor": 50.0,
    },
    "sensors": {
        "name": "Critical Sensors & Protocols",
        "packages": [
            "com.atrainingtracker.banalservice.devices",
            "com.atrainingtracker.banalservice.sensor",
        ],
        "line_floor": 60.0,
        "branch_floor": 50.0,
    },
    "physiology": {
        "name": "Critical Physiology Engines",
        "packages": ["com.atrainingtracker.trainingtracker.physiology"],
        "line_floor": 70.0,
        "branch_floor": 55.0,
    },
    "geo": {
        "name": "Critical Geospatial & Polyline Math",
        "packages": ["com.atrainingtracker.trainingtracker.geo"],
        "line_floor": 70.0,
        "branch_floor": 55.0,
    },
    "elevation": {
        "name": "Critical Elevation & DEM Services",
        "packages": ["com.atrainingtracker.trainingtracker.elevation"],
        "line_floor": 65.0,
        "branch_floor": 50.0,
    },
    "segments": {
        "name": "Critical Strava Segments & Live Tracking",
        "packages": ["com.atrainingtracker.trainingtracker.segments"],
        "line_floor": 65.0,
        "branch_floor": 50.0,
    },
    "climbs": {
        "name": "Critical Climb Detection, Deduplication & Live Tracking",
        "packages": ["com.atrainingtracker.trainingtracker.climbs"],
        "line_floor": 70.0,
        "branch_floor": 55.0,
    },
    "ui_map": {
        "name": "Critical Map & Telemetry UI",
        "packages": ["com.atrainingtracker.trainingtracker.ui.map"],
        "line_floor": 60.0,
        "branch_floor": 45.0,
    },
    "database": {
        "name": "Critical Database & Persistence",
        "packages": [
            "com.atrainingtracker.trainingtracker.database",
            "com.atrainingtracker.trainingtracker.database.hrv",
        ],
        "line_floor": 65.0,
        "branch_floor": 50.0,
    },
    "repositories": {
        "name": "Critical Domain Repositories",
        "packages": ["com.atrainingtracker.trainingtracker.repositories"],
        "line_floor": 65.0,
        "branch_floor": 50.0,
    },
}

GROUP_B_MANUAL_NFRS = [
    {"req_id": "REQ-NFR-004", "tst_id": "TST-NFR-004", "name": "CPU Consumption Ceiling", "budget": "< 5.0% single-core"},
    {"req_id": "REQ-NFR-006", "tst_id": "TST-NFR-006", "name": "Tracking Battery Drain Ceiling", "budget": "<= 5.0%/h bg / <= 12.0%/h fg"},
    {"req_id": "REQ-NFR-012", "tst_id": "TST-NFR-012", "name": "Cockpit Frame Render Budget", "budget": "< 16.6 ms p95 (60 FPS)"},
    {"req_id": "REQ-NFR-015", "tst_id": "TST-NFR-015", "name": "Cold Start Startup Latency Budget", "budget": "TTID <= 1200 ms / TTFD <= 1500 ms"},
    {"req_id": "REQ-NFR-016", "tst_id": "TST-NFR-016", "name": "GNSS Horizontal Trajectory Accuracy", "budget": "p95 <= 5.0 m / RMSE <= 3.0 m"},
    {"req_id": "REQ-NFR-017", "tst_id": "TST-NFR-017", "name": "Production Crash-Free Session Stability", "budget": ">= 99.5% prod / >= 99.0% staging"},
    {"req_id": "REQ-NFR-018", "tst_id": "TST-NFR-018", "name": "Application Not Responding (ANR) Rate Ceiling", "budget": "<= 0.05% ANR / < 100 ms main thread"},
]


def _sha256_file(path: str) -> str:
    """Computes lowercase hex SHA-256 digest of a file."""
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def is_git_worktree(repo_root: str) -> bool:
    """Returns True if repo_root is inside a Git working tree."""
    try:
        res = subprocess.run(
            ["git", "rev-parse", "--is-inside-work-tree"],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
        )
        return res.returncode == 0 and res.stdout.strip().lower() == "true"
    except Exception:
        return False


def check_git_clean_tree(repo_root: str) -> Tuple[Optional[bool], List[str]]:
    """
    Checks git status --porcelain in repo_root.
    Returns (is_clean, dirty_entries). Returns (None, []) when repo_root is not a git worktree.
    """
    if not is_git_worktree(repo_root):
        return None, []
    try:
        res = subprocess.run(
            ["git", "status", "--porcelain"],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
        )
        if res.returncode != 0:
            err = (res.stderr or res.stdout or "git status failed").strip()
            return False, [err]
        dirty = [line.rstrip("\r\n") for line in res.stdout.splitlines() if line.strip()]
        return len(dirty) == 0, dirty
    except Exception as exc:
        return False, [str(exc)]


def get_git_commit(repo_root: str) -> str:
    """Retrieves current Git commit SHA from repo_root."""
    try:
        res = subprocess.run(
            ["git", "rev-parse", "HEAD"],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=True,
        )
        return res.stdout.strip()
    except Exception:
        return "UNKNOWN_COMMIT"


def get_git_commit_metadata(repo_root: str, commit_sha: Optional[str] = None) -> Dict[str, Any]:
    """
    Captures exact HEAD commit SHA, branch name, detached status, and branch reachability
    metadata (C49-03 / ATT-10124) so dangling/unintegrated commits are never silently masked.
    """
    in_git = is_git_worktree(repo_root)
    head_sha = get_git_commit(repo_root) if in_git else (commit_sha or "UNKNOWN_COMMIT")
    effective_sha = commit_sha or head_sha
    branch = None
    is_detached = False
    reachable_branches: List[str] = []

    if in_git and effective_sha and effective_sha != "UNKNOWN_COMMIT":
        try:
            br = subprocess.run(
                ["git", "rev-parse", "--abbrev-ref", "HEAD"],
                cwd=repo_root,
                capture_output=True,
                text=True,
                check=False,
            )
            if br.returncode == 0:
                branch_out = br.stdout.strip()
                if branch_out == "HEAD":
                    is_detached = True
                    branch = "HEAD (detached)"
                else:
                    branch = branch_out
        except Exception:
            pass

        try:
            contains = subprocess.run(
                ["git", "branch", "--format=%(refname:short)", "--contains", effective_sha],
                cwd=repo_root,
                capture_output=True,
                text=True,
                check=False,
            )
            if contains.returncode == 0:
                reachable_branches = sorted(
                    {
                        line.strip()
                        for line in contains.stdout.splitlines()
                        if line.strip() and not line.strip().startswith("(")
                    }
                )
        except Exception:
            pass

    return {
        "in_git_worktree": in_git,
        "commit": effective_sha,
        "head_commit": head_sha,
        "branch": branch,
        "is_detached": is_detached,
        "reachable_branches": reachable_branches,
        "is_reachable_on_branch": len(reachable_branches) > 0 if in_git else None,
    }


def _is_valid_git_commit(repo_root: str, sha: Optional[str]) -> bool:
    """Returns True if sha resolves to a valid git commit object inside repo_root."""
    if not sha or sha == "UNKNOWN_COMMIT" or not is_git_worktree(repo_root):
        return False
    try:
        res = subprocess.run(
            ["git", "cat-file", "-t", str(sha).strip()],
            cwd=repo_root,
            capture_output=True,
            text=True,
            check=False,
        )
        return res.returncode == 0 and res.stdout.strip() == "commit"
    except Exception:
        return False


def compute_baseline_drift(
    repo_root: str,
    baseline_commit: Optional[str],
    target_ref: str = "HEAD",
    baseline_target: Optional[str] = None,
    cached: bool = False,
) -> Dict[str, Any]:
    """
    Computes 'drift since baseline' (app/src/main and app/src/test files changed)
    between baseline_commit and target_ref (or the staged index when cached=True) (AC 3 / ATT-10512).
    """
    empty = {
        "available": False,
        "baseline_commit": baseline_commit,
        "baseline_target": baseline_target,
        "target_ref": target_ref,
        "app_src_main_changed_count": 0,
        "app_src_test_changed_count": 0,
        "app_src_main_changed": [],
        "app_src_test_changed": [],
    }
    if not baseline_commit or not _is_valid_git_commit(repo_root, baseline_commit):
        empty["reason"] = "Baseline commit unavailable or unreachable in git object database."
        return empty
    if not cached and target_ref != "HEAD" and not _is_valid_git_commit(repo_root, target_ref):
        empty["reason"] = f"Target ref '{target_ref}' unavailable in git object database."
        return empty

    cmd = ["git", "-c", "core.quotePath=false", "diff"]
    if cached:
        cmd.extend(["--cached", "--name-only", str(baseline_commit).strip()])
    else:
        cmd.extend(["--name-only", str(baseline_commit).strip(), str(target_ref).strip()])
    cmd.extend(["--", "app/src/main", "app/src/test"])

    res = subprocess.run(cmd, cwd=repo_root, capture_output=True, text=True, check=False)
    if res.returncode != 0:
        empty["reason"] = (res.stderr or res.stdout or "git diff failed").strip()
        return empty

    main_files: List[str] = []
    test_files: List[str] = []
    for raw_line in res.stdout.splitlines():
        rel = raw_line.strip().replace("\\", "/")
        if not rel:
            continue
        if rel.startswith("app/src/main/"):
            main_files.append(rel)
        elif rel.startswith("app/src/test/"):
            test_files.append(rel)

    main_files = sorted(set(main_files))
    test_files = sorted(set(test_files))
    return {
        "available": True,
        "baseline_commit": str(baseline_commit).strip(),
        "baseline_target": baseline_target,
        "target_ref": str(target_ref).strip(),
        "app_src_main_changed_count": len(main_files),
        "app_src_test_changed_count": len(test_files),
        "app_src_main_changed": main_files,
        "app_src_test_changed": test_files,
    }


def _find_prior_weekly_baseline(
    output_directory: str,
    current_file_stem: str,
    repo_root: Optional[str] = None,
) -> Optional[Tuple[str, str]]:
    """
    Finds the latest prior weekly_*.json (excluding *.manifest.json) and returns (target_id, commit_sha).
    Prefers integrated_commit (top-level or commit_metadata.integrated_commit) when present, falling back
    to commit only when integrated_commit is absent/empty (and resolving orphaned pre-squash commits via git
    history when repo_root is available) (ATT-10799 / C51-13).
    """
    if not output_directory or not os.path.isdir(output_directory):
        return None
    current_json = f"{current_file_stem}.json"
    candidates = sorted(
        (
            fn
            for fn in os.listdir(output_directory)
            if fn.startswith("weekly_")
            and fn.endswith(".json")
            and not fn.endswith(".manifest.json")
            and fn != current_json
        ),
        reverse=True,
    )
    for fn in candidates:
        fp = os.path.join(output_directory, fn)
        try:
            with open(fp, "r", encoding="utf-8") as fh:
                data = json.load(fh)
            if not isinstance(data, dict):
                continue
            target_label = str(data.get("target") or fn[:-5])
            commit_meta = data.get("commit_metadata") if isinstance(data.get("commit_metadata"), dict) else {}
            integrated_sha = str(
                data.get("integrated_commit") or commit_meta.get("integrated_commit") or ""
            ).strip()
            if integrated_sha and integrated_sha != "UNKNOWN_COMMIT":
                return target_label, integrated_sha

            fallback_sha = str(data.get("commit") or "").strip()
            if fallback_sha and fallback_sha != "UNKNOWN_COMMIT":
                if repo_root and is_git_worktree(repo_root):
                    is_anc = subprocess.run(
                        ["git", "merge-base", "--is-ancestor", fallback_sha, "HEAD"],
                        cwd=repo_root,
                        capture_output=True,
                        text=True,
                        check=False,
                    )
                    if is_anc.returncode != 0:
                        rel_fp = os.path.relpath(fp, repo_root)
                        for log_args in (
                            ["git", "log", "-n", "1", "--diff-filter=A", "--format=%H", "--", rel_fp],
                            ["git", "log", "-n", "1", "--format=%H", "--", rel_fp],
                        ):
                            landed = subprocess.run(
                                log_args,
                                cwd=repo_root,
                                capture_output=True,
                                text=True,
                                check=False,
                            )
                            landed_sha = (landed.stdout or "").strip()
                            if landed.returncode == 0 and landed_sha and _is_valid_git_commit(repo_root, landed_sha):
                                return target_label, landed_sha
                return target_label, fallback_sha
        except Exception:
            continue
    return None


def format_drift_since_baseline_line(drift_summary: Dict[str, Any]) -> str:
    """Formats a concise Markdown summary line for weekly drift since baseline (AC 3 / ATT-10512)."""
    main_cnt = int(drift_summary.get("app_src_main_changed_count") or 0)
    test_cnt = int(drift_summary.get("app_src_test_changed_count") or 0)
    base_target = drift_summary.get("baseline_target")
    base_sha = str(drift_summary.get("baseline_commit") or "")
    target_ref = str(drift_summary.get("target_ref") or "HEAD")
    if not drift_summary.get("available"):
        reason = drift_summary.get("reason") or "Baseline unavailable"
        return f"- **Drift Since Baseline**: Not computed ({reason})"
    base_label = f"`{base_target}` (`{base_sha[:8]}`)" if base_target and base_sha else f"`{base_sha[:8]}`"
    target_label = f"`{target_ref[:8]}`" if len(target_ref) >= 8 and target_ref != "STAGED_INDEX" else f"`{target_ref}`"
    return (
        f"- **Drift Since Baseline**: `{main_cnt}` `app/src/main` file(s), "
        f"`{test_cnt}` `app/src/test` file(s) changed ({base_label} -> {target_label})"
    )


def _normalize_targeted_rerun_suites(suites: Optional[List[str]]) -> List[str]:
    """Normalizes repeatable/comma-separated suite names while preserving order."""
    normalized: List[str] = []
    seen = set()
    for entry in suites or []:
        for part in str(entry or "").split(","):
            item = part.strip()
            if item and item not in seen:
                seen.add(item)
                normalized.append(item)
    return normalized


def verify_weekly_evidence_manifest(manifest_path: str) -> Tuple[bool, List[str]]:
    """
    Verifies a companion weekly_YYYY_KWww.manifest.json against its sibling .json and .md files.
    Returns (ok, messages).
    """
    if not manifest_path or not os.path.isfile(manifest_path):
        return False, [f"Manifest file not found: {manifest_path}"]
    try:
        with open(manifest_path, "r", encoding="utf-8") as fh:
            manifest = json.load(fh)
    except Exception as exc:
        return False, [f"Failed to parse manifest JSON ({manifest_path}): {exc}"]

    if not isinstance(manifest, dict):
        return False, ["Manifest payload must be a JSON object."]

    errors: List[str] = []
    if not str(manifest.get("commit_sha") or "").strip():
        errors.append("Manifest missing non-empty commit_sha.")
    if not str(manifest.get("timestamp_utc") or "").strip():
        errors.append("Manifest missing non-empty timestamp_utc.")

    files_map = manifest.get("files")
    if not isinstance(files_map, dict) or not files_map:
        errors.append("Manifest missing non-empty files hash map.")
        return False, errors

    manifest_dir = os.path.dirname(os.path.abspath(manifest_path))
    for rel_name, expected_sha in sorted(files_map.items()):
        target_file = os.path.join(manifest_dir, rel_name)
        if not os.path.isfile(target_file):
            errors.append(f"Referenced artifact missing: {rel_name}")
            continue
        actual_sha = _sha256_file(target_file)
        if actual_sha != expected_sha:
            errors.append(
                f"SHA-256 mismatch for {rel_name}: expected {expected_sha}, got {actual_sha}"
            )

    if errors:
        return False, errors
    return True, [f"Verified {len(files_map)} artifact SHA-256 digest(s) in {os.path.basename(manifest_path)}."]


_KOVER_OOM_RE = re.compile(r"OutOfMemoryError|Out of memory error", re.IGNORECASE)
_KOVER_FATAL_RE = re.compile(
    r"\(Coverage\s+(?:ERROR|WARN)\)|Exception|Error\b|Throwable|Unexpected error|failed|fatal",
    re.IGNORECASE,
)
_KOVER_BENIGN_LOG_RE = re.compile(r"^\[[^\]]+\]\s*\(Coverage\s+(?:INFO|DEBUG)\):")


def inspect_kover_error_log(kover_error_log_path: Optional[str]) -> Dict[str, Any]:
    """
    Inspects Kover's coverage-error.log for worker OutOfMemoryError or fatal coverage errors
    (ATT-9890 / KW48 Claude E-02) so corrupted partial .ic coverage is never published as Measured.
    """
    if not kover_error_log_path or not os.path.isfile(kover_error_log_path):
        return {
            "present": False,
            "has_error": False,
            "is_oom": False,
            "status": None,
            "summary": None,
            "matched_lines": [],
            "path": kover_error_log_path,
        }

    try:
        with open(kover_error_log_path, "r", encoding="utf-8", errors="replace") as f:
            lines = [line.strip() for line in f if line.strip()]
    except OSError as exc:
        summary = f"Failed to read Kover error log ({kover_error_log_path}): {exc}"
        return {
            "present": True,
            "has_error": True,
            "is_oom": False,
            "status": "INVALID (coverage error)",
            "summary": summary,
            "matched_lines": [summary],
            "path": kover_error_log_path,
        }

    if not lines:
        return {
            "present": True,
            "has_error": False,
            "is_oom": False,
            "status": None,
            "summary": None,
            "matched_lines": [],
            "path": kover_error_log_path,
        }

    full_text = "\n".join(lines)
    if _KOVER_OOM_RE.search(full_text):
        oom_lines = [ln for ln in lines if _KOVER_OOM_RE.search(ln) or "CoverageReport" in ln or "ClassData" in ln]
        selected = (oom_lines or lines)[:3]
        return {
            "present": True,
            "has_error": True,
            "is_oom": True,
            "status": "INVALID (worker OOM)",
            "summary": " | ".join(selected),
            "matched_lines": selected,
            "path": kover_error_log_path,
        }

    fatal_lines = [
        ln for ln in lines
        if _KOVER_FATAL_RE.search(ln) or not _KOVER_BENIGN_LOG_RE.match(ln)
    ]
    if fatal_lines:
        selected = fatal_lines[:3]
        return {
            "present": True,
            "has_error": True,
            "is_oom": False,
            "status": "INVALID (coverage error)",
            "summary": " | ".join(selected),
            "matched_lines": selected,
            "path": kover_error_log_path,
        }

    return {
        "present": True,
        "has_error": False,
        "is_oom": False,
        "status": None,
        "summary": None,
        "matched_lines": [],
        "path": kover_error_log_path,
    }


def parse_kover_xml_report(
    kover_xml_path: str,
    kover_error_log_path: Optional[str] = None,
    exempt_subsystems: Optional[Dict[str, str]] = None,
) -> Dict[str, Any]:
    """
    Parses JaCoCo-compatible Kover XML report (reportDebug.xml) for global
    and package-level line/branch coverage metrics (REQ-PRO-100.3, REQ-PRO-196).
    Invalidates partial coverage if coverage-error.log indicates worker OOM or fatal errors (ATT-9890).
    Unmatched declared critical_packages floors fail closed (status='FAIL') unless explicitly
    exempted with a non-empty documented reason (ATT-11008).
    """
    error_info = inspect_kover_error_log(kover_error_log_path)
    if error_info["has_error"]:
        return {
            "measured": False,
            "status": error_info["status"],
            "reason": f"Kover coverage invalidated by {error_info['path']}: {error_info['summary']}",
            "error_summary": error_info["summary"],
            "error_log": error_info,
            "global": {"line_percent": None, "branch_percent": None},
            "critical_packages": {},
        }

    if not os.path.isfile(kover_xml_path):
        return {
            "measured": False,
            "status": "Not Measured",
            "reason": f"Kover XML report not found at {kover_xml_path} (e.g. only unit tests executed without koverXmlReport)",
            "error_log": error_info,
            "global": {"line_percent": None, "branch_percent": None},
            "critical_packages": {},
        }

    try:
        tree = ET.parse(kover_xml_path)
        root = tree.getroot()

        # 1. Global counters (direct children of <report>)
        global_counters = {}
        for c in root.findall("counter"):
            c_type = c.attrib.get("type", "")
            missed = int(c.attrib.get("missed", 0))
            covered = int(c.attrib.get("covered", 0))
            global_counters[c_type] = {"missed": missed, "covered": covered}

        def calc_pct(c_dict: Dict[str, Any], c_type: str) -> Optional[float]:
            if c_type in c_dict:
                tot = c_dict[c_type]["covered"] + c_dict[c_type]["missed"]
                if tot > 0:
                    return round((c_dict[c_type]["covered"] / tot) * 100.0, 2)
            return None

        global_line_pct = calc_pct(global_counters, "LINE")
        global_branch_pct = calc_pct(global_counters, "BRANCH")

        # 2. Package-level counters
        # Map package name (slashes or dots, top-level or nested under <group>) to accumulated counters
        package_counters: Dict[str, Dict[str, Dict[str, int]]] = {}
        for pkg in root.findall(".//package"):
            pkg_name = (pkg.attrib.get("name") or "").strip().strip("/.").replace("/", ".")
            counters = package_counters.setdefault(pkg_name, {})
            for c in pkg.findall("counter"):
                c_type = c.attrib.get("type", "")
                missed = int(c.attrib.get("missed", 0))
                covered = int(c.attrib.get("covered", 0))
                bucket = counters.setdefault(c_type, {"missed": 0, "covered": 0})
                bucket["missed"] += missed
                bucket["covered"] += covered

        # 3. Aggregate critical subsystems (fail-closed on unmatched unless explicitly exempted)
        exempt_map = exempt_subsystems if isinstance(exempt_subsystems, dict) else {}
        critical_results: Dict[str, Any] = {}
        failed_critical_subsystems: List[str] = []
        unmatched_critical_subsystems: List[str] = []
        for sub_id, sub_info in CRITICAL_SUBSYSTEMS.items():
            tot_line_cov = 0
            tot_line_mis = 0
            tot_branch_cov = 0
            tot_branch_mis = 0
            matched_any = False

            for pkg_name, counters in package_counters.items():
                if any(pkg_name == pat or pkg_name.startswith(pat + ".") for pat in sub_info["packages"]):
                    matched_any = True
                    if "LINE" in counters:
                        tot_line_cov += counters["LINE"]["covered"]
                        tot_line_mis += counters["LINE"]["missed"]
                    if "BRANCH" in counters:
                        tot_branch_cov += counters["BRANCH"]["covered"]
                        tot_branch_mis += counters["BRANCH"]["missed"]

            sub_line_tot = tot_line_cov + tot_line_mis
            sub_branch_tot = tot_branch_cov + tot_branch_mis
            line_pct = (
                round((tot_line_cov / sub_line_tot) * 100.0, 2)
                if sub_line_tot > 0
                else None
            )
            branch_pct = (
                round((tot_branch_cov / sub_branch_tot) * 100.0, 2)
                if sub_branch_tot > 0
                else None
            )

            raw_exempt = exempt_map.get(sub_id)
            if raw_exempt is None:
                raw_exempt = sub_info.get("exempt_reason")
            exempt_reason = str(raw_exempt).strip() if raw_exempt is not None else ""
            is_exempt = (not matched_any) and bool(exempt_reason)

            if not matched_any:
                if is_exempt:
                    line_status = "EXEMPT"
                    branch_status = "EXEMPT"
                    sub_status = "EXEMPT"
                else:
                    line_status = "FAIL"
                    branch_status = "FAIL"
                    sub_status = "FAIL"
                    unmatched_critical_subsystems.append(sub_id)
                    failed_critical_subsystems.append(sub_id)
            else:
                line_status = (
                    "PASS"
                    if line_pct is not None and line_pct >= sub_info["line_floor"]
                    else "FAIL"
                )
                branch_status = (
                    "PASS"
                    if branch_pct is not None and branch_pct >= sub_info["branch_floor"]
                    else ("FAIL" if branch_pct is not None else "N/A")
                )
                sub_status = "FAIL" if (line_status == "FAIL" or branch_status == "FAIL") else "PASS"
                if sub_status == "FAIL":
                    failed_critical_subsystems.append(sub_id)

            entry: Dict[str, Any] = {
                "name": sub_info["name"],
                "packages": sub_info["packages"],
                "line_percent": line_pct,
                "line_floor": sub_info["line_floor"],
                "line_status": line_status,
                "branch_percent": branch_pct,
                "branch_floor": sub_info["branch_floor"],
                "branch_status": branch_status,
                "status": sub_status,
                "matched": matched_any,
            }
            if is_exempt:
                entry["exempt"] = True
                entry["exempt_reason"] = exempt_reason
            elif not matched_any:
                entry["unmatched_reason"] = "No matching package(s) found in Kover XML report"
            critical_results[sub_id] = entry

        critical_floors_status = "FAIL" if failed_critical_subsystems else "PASS"

        return {
            "measured": True,
            "status": "Measured",
            "error_log": error_info,
            "global": {
                "line_percent": global_line_pct,
                "branch_percent": global_branch_pct,
            },
            "critical_floors_status": critical_floors_status,
            "critical_floors_passed": len(failed_critical_subsystems) == 0,
            "failed_critical_subsystems": failed_critical_subsystems,
            "unmatched_critical_subsystems": unmatched_critical_subsystems,
            "critical_packages": critical_results,
        }

    except Exception as e:
        return {
            "measured": False,
            "status": "Not Measured",
            "reason": f"Failed to parse Kover XML report ({kover_xml_path}): {e}",
            "error_log": error_info,
            "global": {"line_percent": None, "branch_percent": None},
            "critical_packages": {},
        }


def _strip_md_cell(text: str) -> str:
    """Strips Markdown backticks and bold/italic markers from a table cell."""
    return text.strip().strip("*").strip("`").strip()


def _parse_manual_protocol_ledger(manual_protocol_path: Optional[str]) -> Tuple[bool, List[Dict[str, Any]]]:
    """
    Parses attested Group B manual protocol rows from nfr_manual_protocol_template.md.
    Never fabricates PASS/Verified status: reports MISSING PROTOCOL if file absent,
    or the actual table verdict (e.g. PENDING MANUAL, PASS, FAIL) per REQ-NFR row.
    """
    manual_exists = bool(manual_protocol_path and os.path.isfile(manual_protocol_path))
    parsed_rows: Dict[str, Dict[str, str]] = {}

    if manual_exists and manual_protocol_path:
        try:
            with open(manual_protocol_path, "r", encoding="utf-8") as f:
                for line in f:
                    stripped = line.strip()
                    if not stripped.startswith("|"):
                        continue
                    cells = [c.strip() for c in stripped.strip("|").split("|")]
                    if len(cells) < 8:
                        continue
                    req_match = re.search(r"REQ-NFR-\d{3}", cells[0])
                    if not req_match:
                        continue
                    req_id = req_match.group(0)
                    parsed_rows[req_id] = {
                        "device_build": _strip_md_cell(cells[3]),
                        "date": _strip_md_cell(cells[4]),
                        "operator": _strip_md_cell(cells[5]),
                        "measured_value": _strip_md_cell(cells[6]),
                        "status": _strip_md_cell(cells[7]) or "PENDING MANUAL",
                    }
        except OSError:
            manual_exists = False

    entries: List[Dict[str, Any]] = []
    for item in GROUP_B_MANUAL_NFRS:
        row = parsed_rows.get(item["req_id"])
        if not manual_exists:
            status = "MISSING PROTOCOL"
            device_build = "<MISSING>"
            date = "<MISSING>"
            operator = "<MISSING>"
            measured_val = "<NOT MEASURED>"
        elif row is None:
            status = "PENDING MANUAL"
            device_build = "<TBD>"
            date = "<TBD>"
            operator = "<TBD>"
            measured_val = "<NOT MEASURED>"
        else:
            status = row["status"]
            device_build = row["device_build"]
            date = row["date"]
            operator = row["operator"]
            measured_val = row["measured_value"]

        entries.append(
            {
                **item,
                "verification_method": "On-Device Manual",
                "device_build": device_build,
                "date": date,
                "operator": operator,
                "measured_value": measured_val,
                "status": status,
                "note": "MANUAL PROTOCOL — NOT EXECUTED IN JVM"
                if status in ("PENDING MANUAL", "MISSING PROTOCOL")
                else f"ATTESTED ON-DEVICE ({device_build}, {date})",
            }
        )
    return manual_exists, entries


def classify_nfr_measurement_sanity(entry: Dict[str, Any]) -> Tuple[bool, str]:
    """
    Discriminating sanity guard for Group A NFR measurements (ATT-10518 / C50-11).
    Flags tautological measurements that equal their budget threshold by construction
    or report an exact 0.0 value without discriminating separation.
    """
    val = entry.get("measured_value")
    budget_str = str(entry.get("budget") or "").strip()
    unit_str = str(entry.get("unit") or "").strip().lower()
    verification_mode = str(entry.get("verification_mode") or "").strip()
    explicit_disc = entry.get("discriminating")
    explicit_status = str(entry.get("sanity_status") or "").strip()

    if isinstance(val, (int, float)) and not isinstance(val, bool):
        fval = float(val)
        if abs(fval) < 1e-12:
            return False, explicit_status or "NOT DISCRIMINATING (exact 0.0)"
        m_budget = re.match(r"^(?:<=|>=|<|>|==|=)\s*([0-9]+(?:\.[0-9]+)?)", budget_str)
        if m_budget:
            bval = float(m_budget.group(1))
            if abs(fval - bval) < 1e-9 and (
                verification_mode == "design_constant_and_virtual_clock" or unit_str != "emissions"
            ):
                return False, explicit_status or "NOT DISCRIMINATING (equals budget)"

    if explicit_disc is False:
        return False, explicit_status or "NOT DISCRIMINATING"

    return True, explicit_status or "DISCRIMINATING"


def parse_nfr_measurements(
    nfr_json_path: str,
    manual_protocol_path: Optional[str] = None,
) -> Dict[str, Any]:
    """
    Parses measured JVM/Robolectric NFR benchmark results (nfr_measurements.json and/or
    atomic per-NFR REQ-NFR-*.json files) and parses Group B On-Device Manual protocol
    status from nfr_manual_protocol_template.md (REQ-PRO-113.3 / ATT-8158).
    """
    manual_exists, manual_entries = _parse_manual_protocol_ledger(manual_protocol_path)

    nfr_dir = os.path.dirname(nfr_json_path)
    per_nfr_files = (
        sorted(
            os.path.join(nfr_dir, fn)
            for fn in os.listdir(nfr_dir)
            if fn.startswith("REQ-NFR-") and fn.endswith(".json") and os.path.isfile(os.path.join(nfr_dir, fn))
        )
        if nfr_dir and os.path.isdir(nfr_dir)
        else []
    )

    if not os.path.isfile(nfr_json_path) and not per_nfr_files:
        return {
            "measured": False,
            "reason": f"NFR measurement report not found at {nfr_json_path}",
            "measured_count": 0,
            "passed_count": 0,
            "failed_count": 0,
            "measurements": [],
            "manual_protocol_present": manual_exists,
            "manual_protocols": manual_entries,
        }

    try:
        items_by_req: Dict[str, Dict[str, Any]] = {}
        suite_name = "MeasuredNfrBenchmarkTest"

        if os.path.isfile(nfr_json_path):
            with open(nfr_json_path, "r", encoding="utf-8") as f:
                raw = json.load(f)
            suite_name = raw.get("suite", suite_name)
            items = raw.get("measurements", [])
            if not isinstance(items, list):
                raise ValueError("'measurements' field must be a list")
            for entry in items:
                if isinstance(entry, dict) and entry.get("req_id"):
                    items_by_req[str(entry["req_id"])] = entry

        for per_path in per_nfr_files:
            with open(per_path, "r", encoding="utf-8") as pf:
                per_entry = json.load(pf)
            if isinstance(per_entry, dict) and per_entry.get("req_id"):
                items_by_req[str(per_entry["req_id"])] = per_entry

        cleaned: List[Dict[str, Any]] = []
        passed_count = 0
        failed_count = 0
        non_discriminating_reqs: List[str] = []
        for req_key in sorted(items_by_req.keys()):
            entry = items_by_req[req_key]
            passed = bool(entry.get("passed", False))
            if passed:
                passed_count += 1
            else:
                failed_count += 1
            is_discriminating, sanity_status = classify_nfr_measurement_sanity(entry)
            if not is_discriminating:
                non_discriminating_reqs.append(str(entry.get("req_id", req_key)))
            item_dict = {
                "req_id": entry.get("req_id", ""),
                "tst_id": entry.get("tst_id", ""),
                "name": entry.get("name", ""),
                "metric": entry.get("metric", ""),
                "measured_value": entry.get("measured_value"),
                "unit": entry.get("unit", ""),
                "budget": entry.get("budget", ""),
                "passed": passed,
                "discriminating": is_discriminating,
                "sanity_status": sanity_status,
                "warmup_iterations": entry.get("warmup_iterations", 0),
                "measured_iterations": entry.get("measured_iterations", 0),
                "details": entry.get("details", ""),
            }
            if entry.get("verification_mode"):
                item_dict["verification_mode"] = entry.get("verification_mode")
            if entry.get("baseline_allocated_mb") is not None:
                item_dict["baseline_allocated_mb"] = entry.get("baseline_allocated_mb")
            cleaned.append(item_dict)

        return {
            "measured": len(cleaned) > 0,
            "suite": suite_name,
            "measured_count": len(cleaned),
            "passed_count": passed_count,
            "failed_count": failed_count,
            "non_discriminating_count": len(non_discriminating_reqs),
            "non_discriminating_reqs": non_discriminating_reqs,
            "measurements": cleaned,
            "manual_protocol_present": manual_exists,
            "manual_protocols": manual_entries,
        }
    except Exception as e:
        return {
            "measured": False,
            "reason": f"Failed to parse NFR measurement report ({nfr_json_path}): {e}",
            "measured_count": 0,
            "passed_count": 0,
            "failed_count": 0,
            "measurements": [],
            "manual_protocol_present": manual_exists,
            "manual_protocols": manual_entries,
        }


def render_markdown_evidence(
    target_id: str,
    target_type: str,
    commit_sha: str,
    timestamp: str,
    test_summary: Dict[str, Any],
    tst_results: Dict[str, Any],
    coverage_summary: Dict[str, Any],
    nfr_summary: Optional[Dict[str, Any]] = None,
    rebaseline_summary: Optional[Dict[str, Any]] = None,
    python_summary: Optional[Dict[str, Any]] = None,
    commit_metadata: Optional[Dict[str, Any]] = None,
    non_baseline_dirty_tree: bool = False,
    rerun_provenance: Optional[Dict[str, Any]] = None,
    integrated_commit: Optional[str] = None,
    drift_since_baseline: Optional[Dict[str, Any]] = None,
    single_full_green_run: bool = False,
    android_summary: Optional[Dict[str, Any]] = None,
    lint_summary: Optional[Dict[str, Any]] = None,
) -> str:
    """Renders structured Markdown test evidence deliverable (REQ-PRO-100.1)."""
    failures = test_summary.get("failures", 0)
    errors = test_summary.get("errors", 0)
    total = test_summary.get("total", 0)
    passed = test_summary.get("passed", 0)
    skipped = test_summary.get("skipped", 0)
    time_sec = test_summary.get("time", 0.0)
    is_weekly_target = str(target_id or "").startswith("weekly_")

    overall_result = derive_overall_test_result(
        test_summary,
        rerun_provenance=rerun_provenance,
        single_full_green_run=single_full_green_run,
        lint_summary=lint_summary,
        coverage_summary=coverage_summary,
    )

    md = [
        f"# Test & Coverage Evidence: {target_id}",
        "",
        f"- **Target**: `{target_id}` (Type: `{target_type}`)",
        f"- **Git Commit**: `{commit_sha}`",
    ]
    if integrated_commit:
        md.append(f"- **Integrated Commit**: `{integrated_commit}`")
    if commit_metadata:
        branch_label = commit_metadata.get("branch") or "N/A"
        reachable = commit_metadata.get("reachable_branches") or []
        reach_str = ", ".join(f"`{b}`" for b in reachable) if reachable else "None (unreachable/detached)"
        if commit_metadata.get("in_git_worktree"):
            md.append(
                f"- **Branch / Reachability**: `{branch_label}` | Reachable on: {reach_str} | "
                f"Clean Tree: `{commit_metadata.get('clean_tree')}`"
            )
    if non_baseline_dirty_tree:
        md.append(
            "- **Baseline Status**: **NON-BASELINE (DIRTY WORKING TREE OVERRIDE via `--allow-dirty-non-baseline`)**"
        )
    first_run_note = ""
    if rerun_provenance and int(rerun_provenance.get("first_run_failures") or 0) > 0:
        if single_full_green_run:
            first_run_note = (
                f"; prior run had {int(rerun_provenance['first_run_failures'])} failure(s), "
                "superseded by single full green run on integrated SHA"
            )
        else:
            first_run_note = f"; first-run had {int(rerun_provenance['first_run_failures'])} failure(s) before targeted re-run"
    md.append(f"- **Timestamp**: `{timestamp}`")
    if is_weekly_target:
        as_of_sha = integrated_commit or commit_sha
        short_as_of = as_of_sha[:8] if as_of_sha and as_of_sha != "UNKNOWN_COMMIT" else as_of_sha
        md.append(
            f"- **Evidence As-Of**: `{timestamp}` @ `{as_of_sha}` "
            f"(snapshot as of `{short_as_of}`; commits landed later are outside this run)"
        )
    md.append(f"- **Overall Test Result**: **{overall_result}** ({failures} failure(s), {errors} error(s){first_run_note})")
    if drift_since_baseline is not None:
        md.append(format_drift_since_baseline_line(drift_since_baseline))
    md.extend([
        "",
        "---",
        "",
        "## 1. Unit Test Metrics",
    ])
    has_python = bool(python_summary and int(python_summary.get("total", 0) or 0) > 0)
    if has_python:
        py_total = int(python_summary.get("total", 0) or 0)
        py_passed = int(python_summary.get("passed", 0) or 0)
        py_fail = int(python_summary.get("failures", 0) or 0)
        py_err = int(python_summary.get("errors", 0) or 0)
        py_skip = int(python_summary.get("skipped", 0) or 0)
        if android_summary is not None:
            and_total = int(android_summary.get("total", 0) or 0)
            and_passed = int(android_summary.get("passed", 0) or 0)
            and_fail = int(android_summary.get("failures", 0) or 0)
            and_err = int(android_summary.get("errors", 0) or 0)
            and_skip = int(android_summary.get("skipped", 0) or 0)
        else:
            and_total = max(0, int(total) - py_total)
            and_passed = max(0, int(passed) - py_passed)
            and_fail = max(0, int(failures) - py_fail)
            and_err = max(0, int(errors) - py_err)
            and_skip = max(0, int(skipped) - py_skip)
        md.extend([
            f"- **Combined Total Tests Executed (Android + Python)**: {total:,} ({and_total:,} Android + {py_total:,} Python)",
            f"- **Android-Only Unit Tests**: {and_passed:,}/{and_total:,} passed ({and_fail} fail, {and_err} err, {and_skip} skipped)",
            f"- **Python Tooling Tests Included**: {py_passed:,}/{py_total:,} passed ({py_fail} fail, {py_err} err, {py_skip} skipped)",
            f"- **Passed (Combined)**: {passed:,}",
            f"- **Failures (Combined)**: {failures:,}",
            f"- **Errors (Combined)**: {errors:,}",
            f"- **Skipped (Combined)**: {skipped:,}",
            f"- **Execution Duration**: {time_sec:.2f}s",
        ])
    else:
        md.extend([
            f"- **Total Tests Executed**: {total:,}",
            f"- **Passed**: {passed:,}",
            f"- **Failures**: {failures:,}",
            f"- **Errors**: {errors:,}",
            f"- **Skipped**: {skipped:,}",
            f"- **Execution Duration**: {time_sec:.2f}s",
        ])
    if rerun_provenance:
        fr_fail = int(rerun_provenance.get("first_run_failures") or 0)
        suites = rerun_provenance.get("targeted_rerun_suites") or []
        suites_str = ", ".join(f"`{s}`" for s in suites) if suites else "None"
        md.append(f"- **First-Run Failures (Pre-Rerun)**: {fr_fail:,}")
        md.append(f"- **Targeted Re-Run Suites**: {suites_str}")
        if rerun_provenance.get("first_run_failed_tests"):
            fr_tests_str = ", ".join(f"`{t}`" for t in rerun_provenance["first_run_failed_tests"])
            md.append(f"- **First-Run Failed Tests Logged to Flake Register**: {fr_tests_str}")
        if rerun_provenance.get("rerun_note"):
            md.append(f"- **Re-Run Provenance Note**: {rerun_provenance['rerun_note']}")
    md.extend([
        "",
        "---",
        "",
        "## 2. Code Coverage Metrics (Kover)",
    ])

    if coverage_summary.get("measured", False):
        glob = coverage_summary.get("global", {})
        line_p = glob.get("line_percent")
        branch_p = glob.get("branch_percent")
        status_label = coverage_summary.get("status", "Measured")
        md.append(f"- **Status**: {status_label}")
        md.append(f"- **Global Line Coverage**: `{line_p}%`" if line_p is not None else "- **Global Line Coverage**: `N/A`")
        md.append(f"- **Global Branch Coverage**: `{branch_p}%`" if branch_p is not None else "- **Global Branch Coverage**: `N/A`")
        crit_floor_st = coverage_summary.get("critical_floors_status")
        if crit_floor_st:
            failed_subs = coverage_summary.get("failed_critical_subsystems") or []
            detail = f" (failed: {', '.join(f'`{s}`' for s in failed_subs)})" if failed_subs else ""
            md.append(f"- **Critical Coverage Floors**: **{crit_floor_st}**{detail}")
        md.append("")
        md.append("### Critical Subsystem Coverage")
        md.append("| Subsystem | Line Coverage | Floor | Line Verdict | Branch Coverage | Floor | Branch Verdict |")
        md.append("| :--- | :---: | :---: | :---: | :---: | :---: | :---: |")
        for sub_id, sub in coverage_summary.get("critical_packages", {}).items():
            l_val = f"{sub['line_percent']}%" if sub['line_percent'] is not None else "N/A"
            b_val = f"{sub['branch_percent']}%" if sub['branch_percent'] is not None else "N/A"
            l_verdict = sub["line_status"]
            b_verdict = sub["branch_status"]
            if sub.get("exempt"):
                reason = sub.get("exempt_reason") or "documented exemption"
                l_verdict = f"EXEMPT ({reason})"
                b_verdict = f"EXEMPT ({reason})"
            elif sub.get("matched") is False:
                l_verdict = "FAIL (unmatched)"
                b_verdict = "FAIL (unmatched)"
            md.append(
                f"| **{sub['name']}** | {l_val} | {sub['line_floor']}% | {l_verdict} | "
                f"{b_val} | {sub['branch_floor']}% | {b_verdict} |"
            )
    else:
        status_label = coverage_summary.get("status", "Not Measured")
        md.append(f"- **Status**: {status_label} ({coverage_summary.get('reason', 'N/A')})")
        if coverage_summary.get("error_summary"):
            md.append(f"- **Kover Error Summary**: `{coverage_summary['error_summary']}`")

    eff_lint = lint_summary or {
        "lint_status": LINT_STATUS_NOT_RUN,
        "lint_errors": 0,
        "lint_seconds": None,
    }
    l_status = eff_lint.get("lint_status", LINT_STATUS_NOT_RUN)
    l_errors = int(eff_lint.get("lint_errors", 0) or 0)
    l_secs = eff_lint.get("lint_seconds")
    l_secs_str = f"{float(l_secs):.2f}" if l_secs is not None else "N/A"
    md.extend([
        "",
        "---",
        "",
        "## Static Analysis (Android Lint)",
        f"- **lint_status**: `{l_status}`",
        f"- **lint_errors**: `{l_errors}`",
        f"- **lint_seconds**: `{l_secs_str}`",
    ])
    if eff_lint.get("xml_files"):
        xml_str = ", ".join(f"`{p}`" for p in eff_lint["xml_files"])
        md.append(
            f"- **Lint Report(s)**: {xml_str} "
            f"(warnings: `{int(eff_lint.get('lint_warnings', 0) or 0)}`)"
        )
    if eff_lint.get("error_findings"):
        md.append("- **Lint Error Findings**:")
        for finding in eff_lint["error_findings"][:20]:
            md.append(f"  - `{finding}`")
        if len(eff_lint["error_findings"]) > 20:
            md.append(
                f"  - *({len(eff_lint['error_findings']) - 20} additional lint error(s) in companion JSON)*"
            )

    md.extend([
        "",
        "---",
        "",
        "## 3. Evaluated TST Specifications (Method-Level Correlation)",
        f"- **Correlation Mode**: `method_level` (ATT-9515 / Finding C-01; zero comment-only or class-level inflation)",
        f"- **Total Correlated TSTs**: {len(tst_results):,}",
    ])
    if rebaseline_summary:
        md.append(
            f"- **Method-Level `[Verified]` Re-Baseline**: "
            f"{rebaseline_summary.get('method_level_linked_count', 0)}/{rebaseline_summary.get('total_verified_tsts', 0)} "
            f"({rebaseline_summary.get('method_level_linked_pct', 0.0):.1f}%) method-level linked "
            f"({rebaseline_summary.get('method_level_passing_count', 0)} passing, "
            f"{rebaseline_summary.get('doc_lint_only_excluded_count', 0)} doc-lint-only excluded, "
            f"{rebaseline_summary.get('legacy_comment_only_count', 0)} legacy comment-only pending `@Tst` migration)"
        )
    md.extend([
        "",
        "| TST ID | Status | Passing Cases | Failing Cases | Skipped Cases |",
        "| :--- | :---: | :---: | :---: | :---: |",
    ])

    sorted_tsts = sorted(tst_results.items())
    for tid, tdata in sorted_tsts[:50]:  # Show top 50 in MD, full list in JSON
        p_count = len(tdata.get("passing_cases", []))
        f_count = len(tdata.get("failing_cases", []))
        s_count = len(tdata.get("skipped_cases", []))
        md.append(f"| `{tid}` | **{tdata.get('status', 'UNKNOWN')}** | {p_count} | {f_count} | {s_count} |")

    if len(sorted_tsts) > 50:
        md.append(f"\n*(Remaining {len(sorted_tsts) - 50} TST specifications recorded in companion JSON)*")

    if nfr_summary is not None:
        md.extend([
            "",
            "---",
            "",
            "## 4. Non-Functional Requirements (NFR) Verification Summary",
        ])
        if nfr_summary.get("measured", False):
            non_disc_count = int(nfr_summary.get("non_discriminating_count") or 0)
            non_disc_note = (
                f"; {non_disc_count} non-discriminating/tautological flagged"
                if non_disc_count > 0
                else "; 0 tautological"
            )
            md.append(
                f"- **Group A (JVM/Robolectric Measured)**: {nfr_summary.get('passed_count', 0)}/"
                f"{nfr_summary.get('measured_count', 0)} passed "
                f"({nfr_summary.get('failed_count', 0)} failed{non_disc_note})"
            )
            md.append("")
            md.append("| REQ ID | TST ID | Metric | Measured Value | Budget | Verdict |")
            md.append("| :--- | :--- | :--- | :---: | :---: | :---: |")
            for item in nfr_summary.get("measurements", []):
                verdict = "PASS" if item.get("passed") else "FAIL"
                if not item.get("discriminating", True):
                    verdict_cell = f"**{verdict}** *(NOT DISCRIMINATING)*"
                else:
                    verdict_cell = f"**{verdict}**"
                val = item.get("measured_value")
                unit = item.get("unit", "")
                val_str = f"`{val:.4f} {unit}`" if isinstance(val, (int, float)) else f"`{val} {unit}`"
                md.append(
                    f"| `{item.get('req_id')}` | `{item.get('tst_id')}` | `{item.get('metric')}` | "
                    f"{val_str} | `{item.get('budget')}` | {verdict_cell} |"
                )
        else:
            md.append(
                f"- **Group A (JVM/Robolectric Measured)**: Not Measured ({nfr_summary.get('reason', 'N/A')})"
            )

        manual_items = nfr_summary.get("manual_protocols", [])
        if manual_items:
            md.extend([
                "",
                "### Group B — On-Device Manual Protocols (`[MANUAL PROTOCOL — NOT EXECUTED IN JVM]`)",
                "| REQ ID | TST ID | Budget | Method | Device / Build | Measured | Verdict |",
                "| :--- | :--- | :---: | :--- | :--- | :---: | :---: |",
            ])
            for m in manual_items:
                md.append(
                    f"| `{m.get('req_id')}` | `{m.get('tst_id')}` | `{m.get('budget')}` | "
                    f"{m.get('verification_method')} | `{m.get('device_build', '<TBD>')}` | "
                    f"`{m.get('measured_value', '<NOT MEASURED>')}` | **{m.get('status')}** |"
                )

    md.append("")
    return "\n".join(md)


def should_skip_kover(
    target_id: str,
    target_type: str = "sprint",
    kover_xml_path: Optional[str] = None,
    skip_kover: bool = False,
) -> bool:
    """Skip Kover for regular Schicht sprints; Kover runs in weekly Code Review / ASPICE Audit and releases."""
    if skip_kover:
        return True
    if kover_xml_path:
        return False
    if target_type == "sprint" and target_id:
        lowered = target_id.lower()
        if any(tag in lowered for tag in ("01_früh", "01_frueh", "02_spät", "02_spaet", "03_nacht")):
            return True
    return False


def snapshot_junit_results(source_dir: str, snapshot_dir: str) -> int:
    """Copies all JUnit TEST-*.xml files from source_dir into snapshot_dir before targeted re-runs (ATT-9497)."""
    if not source_dir or not os.path.isdir(source_dir):
        raise ValueError(f"JUnit source directory does not exist: {source_dir}")
    os.makedirs(snapshot_dir, exist_ok=True)
    copied = 0
    for dirpath, _, filenames in os.walk(source_dir):
        for fname in filenames:
            if fname.startswith("TEST-") and fname.endswith(".xml"):
                src = os.path.join(dirpath, fname)
                rel = os.path.relpath(src, source_dir)
                dst = os.path.join(snapshot_dir, rel)
                os.makedirs(os.path.dirname(dst), exist_ok=True)
                shutil.copy2(src, dst)
                copied += 1
    return copied


def merge_junit_xml_directories(source_dirs: List[str], staging_dir: str) -> int:
    """
    Merges JUnit TEST-*.xml files across multiple directories in chronological order into staging_dir (ATT-9497).
    Later directories (e.g. targeted re-runs) update only matching suite filenames while preserving all other
    suites from earlier full Tier-2 snapshots.
    """
    os.makedirs(staging_dir, exist_ok=True)
    merged_by_name: Dict[str, str] = {}
    for sdir in source_dirs:
        if not sdir or not os.path.isdir(sdir):
            continue
        for dirpath, _, filenames in os.walk(sdir):
            for fname in sorted(filenames):
                if fname.startswith("TEST-") and fname.endswith(".xml"):
                    merged_by_name[fname] = os.path.join(dirpath, fname)
    for fname, src_path in sorted(merged_by_name.items()):
        shutil.copy2(src_path, os.path.join(staging_dir, fname))
    return len(merged_by_name)


def _has_junit_xmls(directory: str) -> bool:
    if not directory or not os.path.isdir(directory):
        return False
    for _, _, filenames in os.walk(directory):
        if any(fn.startswith("TEST-") and fn.endswith(".xml") for fn in filenames):
            return True
    return False


def resolve_batch_archive_dir(repo_root: str, target_id: str, commit_sha: str) -> str:
    """
    Returns a gitignored per-(target_id, commit) batch staging directory under .gradle/test-evidence-batches/
    so sequential Tier-2 batches preserve Batch 1 XMLs across Gradle cleanups and test overwrites (ATT-9900).
    """
    file_stem = re.sub(r"[^A-Za-z0-9_.-]", "_", (target_id or "default").replace("/", "_"))
    commit_key = re.sub(r"[^A-Za-z0-9_.-]", "_", (commit_sha or "HEAD").strip()[:16]) or "HEAD"
    return os.path.join(repo_root, ".gradle", "test-evidence-batches", file_stem, commit_key)


def clear_batch_archive(repo_root: str, target_id: str, commit_sha: str) -> None:
    archive_dir = resolve_batch_archive_dir(repo_root, target_id, commit_sha)
    if os.path.isdir(archive_dir):
        shutil.rmtree(archive_dir, ignore_errors=True)


def _sync_staging_to_archive(staging_dir: str, archive_dir: str) -> int:
    """Atomically replaces archive_dir XML contents with the merged TEST-*.xml files in staging_dir."""
    if not staging_dir or not os.path.isdir(staging_dir):
        return 0
    parent_dir = os.path.dirname(archive_dir)
    os.makedirs(parent_dir, exist_ok=True)
    tmp_dst = tempfile.mkdtemp(prefix="att_batch_sync_", dir=parent_dir)
    count = 0
    try:
        for fn in sorted(os.listdir(staging_dir)):
            if fn.startswith("TEST-") and fn.endswith(".xml"):
                src = os.path.join(staging_dir, fn)
                if os.path.isfile(src):
                    shutil.copy2(src, os.path.join(tmp_dst, fn))
                    count += 1
        if os.path.isdir(archive_dir):
            shutil.rmtree(archive_dir, ignore_errors=True)
        os.replace(tmp_dst, archive_dir)
    except Exception:
        shutil.rmtree(tmp_dst, ignore_errors=True)
        raise
    return count


def archive_batch_results(
    target_id: str,
    repo_root: Optional[str] = None,
    results_dir: Optional[str] = None,
    commit_sha: Optional[str] = None,
    merge_results_dirs: Optional[List[str]] = None,
    fresh_batches: bool = False,
) -> Tuple[str, int]:
    """
    Preserves current batch JUnit TEST-*.xml files into the per-(target_id, commit) batch archive
    before subsequent Gradle batch runs wipe app/build/test-results/ (ATT-9900).
    """
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    commit = commit_sha or get_git_commit(root)
    if fresh_batches:
        clear_batch_archive(root, target_id, commit)
    archive_dir = resolve_batch_archive_dir(root, target_id, commit)

    ordered_dirs: List[str] = []
    if _has_junit_xmls(archive_dir):
        ordered_dirs.append(archive_dir)
    if merge_results_dirs:
        for d in merge_results_dirs:
            if d and os.path.isdir(d) and d not in ordered_dirs:
                ordered_dirs.append(d)
    src_dir = results_dir or os.path.join(root, "app", "build", "test-results")
    if not src_dir or not os.path.isdir(src_dir):
        raise ValueError(f"JUnit source directory does not exist: {src_dir}")
    if src_dir not in ordered_dirs:
        ordered_dirs.append(src_dir)

    tmp_stage = tempfile.mkdtemp(prefix="att_batch_archive_")
    try:
        merged_count = merge_junit_xml_directories(ordered_dirs, tmp_stage)
        if merged_count == 0:
            raise ValueError(f"No JUnit TEST-*.xml files found in {src_dir} to archive.")
        synced = _sync_staging_to_archive(tmp_stage, archive_dir)
    finally:
        shutil.rmtree(tmp_stage, ignore_errors=True)
    return archive_dir, synced


DEFAULT_FLAKE_REGISTER_REL_PATH = os.path.join("docs", "engineering", "metrics", "flake_register.jsonl")
_WEEKLY_TARGET_ISO_RE = re.compile(r"^weekly_(\d{4})_(?:KW|W)(\d{2})$", re.IGNORECASE)
_TICKET_KEY_RE = re.compile(r"\b(ATT-\d+)\b", re.IGNORECASE)


def _normalize_first_run_failed_tests(items: Optional[List[str]]) -> List[str]:
    """Normalizes repeatable/comma-separated failing test IDs while preserving order."""
    return _normalize_targeted_rerun_suites(items)


def _iso_week_for_weekly_target(target_id: str, timestamp: str) -> str:
    """Resolves canonical YYYY-KWww from target_id (preferred) or UTC timestamp."""
    m = _WEEKLY_TARGET_ISO_RE.match(str(target_id or "").strip())
    if m:
        return f"{m.group(1)}-KW{int(m.group(2)):02d}"
    try:
        parsed = datetime.datetime.fromisoformat(str(timestamp).replace("Z", "+00:00"))
        iso = parsed.date().isocalendar()
        return f"{iso.year}-KW{iso.week:02d}"
    except Exception:
        iso = datetime.date.today().isocalendar()
        return f"{iso.year}-KW{iso.week:02d}"


def _resolve_ticket_key_for_flake(
    repo_root: str,
    commit_sha: str,
    commit_metadata: Optional[Dict[str, Any]],
    explicit_ticket: Optional[str] = None,
) -> Optional[str]:
    """Resolves governing ATT-xxxx key from explicit arg, branch name, or commit subject."""
    if explicit_ticket and str(explicit_ticket).strip():
        return str(explicit_ticket).strip().upper()
    branch = str((commit_metadata or {}).get("branch") or "")
    m = _TICKET_KEY_RE.search(branch)
    if m:
        return m.group(1).upper()
    if repo_root and commit_sha and commit_sha != "UNKNOWN_COMMIT" and is_git_worktree(repo_root):
        try:
            res = subprocess.run(
                ["git", "log", "-1", "--format=%s", commit_sha],
                cwd=repo_root,
                capture_output=True,
                text=True,
                check=False,
            )
            if res.returncode == 0:
                m_subj = _TICKET_KEY_RE.search(res.stdout or "")
                if m_subj:
                    return m_subj.group(1).upper()
        except Exception:
            pass
    return None


def _collect_prior_junit_failures(source_dirs: List[str]) -> List[Dict[str, Any]]:
    """
    Scans JUnit TEST-*.xml files in source_dirs BEFORE merge overwrites earlier failing XMLs,
    returning failing testcases with XML mtime UTC timestamps (ATT-10799 / C51-10).
    """
    found: List[Dict[str, Any]] = []
    seen = set()
    for sdir in source_dirs:
        if not sdir or not os.path.isdir(sdir):
            continue
        for dirpath, _, filenames in os.walk(sdir):
            for fname in sorted(filenames):
                if not (fname.startswith("TEST-") and fname.endswith(".xml")):
                    continue
                xml_path = os.path.join(dirpath, fname)
                try:
                    mtime_ts = datetime.datetime.fromtimestamp(
                        os.path.getmtime(xml_path), tz=datetime.timezone.utc
                    ).isoformat()
                except OSError:
                    mtime_ts = None
                try:
                    tree = ET.parse(xml_path)
                    root_el = tree.getroot()
                except Exception:
                    continue
                suites = [root_el] if root_el.tag == "testsuite" else list(root_el.findall(".//testsuite"))
                for suite in suites:
                    suite_cls = (suite.attrib.get("name") or "").strip()
                    for tc in suite.findall("testcase"):
                        fail_el = tc.find("failure")
                        err_el = tc.find("error")
                        if fail_el is None and err_el is None:
                            continue
                        cls_name = (tc.attrib.get("classname") or suite_cls).strip()
                        m_name = (tc.attrib.get("name") or "").strip()
                        if not cls_name or not m_name:
                            continue
                        test_id = f"{cls_name}.{m_name}"
                        key = (test_id, mtime_ts)
                        if key in seen:
                            continue
                        seen.add(key)
                        found.append({
                            "domain": "android",
                            "test_id": test_id,
                            "test_class": cls_name,
                            "test_method": m_name,
                            "failed_at_utc": mtime_ts,
                        })
    return found


def _extract_test_ids_from_rerun_note(
    rerun_note: Optional[str],
    passed_methods_by_class: Dict[str, List[str]],
) -> List[Dict[str, str]]:
    """
    Safely extracts canonical test IDs from rerun_note ONLY when they match a passing
    testcase in passed_methods_by_class, avoiding false positives on free prose.
    """
    if not rerun_note or not passed_methods_by_class:
        return []
    simple_to_fqcns: Dict[str, List[str]] = {}
    for fqcn in passed_methods_by_class:
        simple = fqcn.rsplit(".", 1)[-1]
        simple_to_fqcns.setdefault(simple, []).append(fqcn)

    matched: List[Dict[str, str]] = []
    seen = set()
    # Match Python tools/test_*.py::Class.method or Android Class.method / Class#method
    for m in re.finditer(r"([A-Za-z0-9_./-]+\.py::[A-Za-z0-9_.]+)", rerun_note):
        raw_tid = m.group(1).strip()
        if raw_tid not in seen:
            seen.add(raw_tid)
            matched.append({"domain": "python", "test_id": raw_tid})
    for m in re.finditer(r"([A-Za-z_][A-Za-z0-9_.$]*)[.#]([A-Za-z_][A-Za-z0-9_]*)", rerun_note):
        cls_tok, meth_tok = m.group(1), m.group(2)
        if cls_tok in passed_methods_by_class and meth_tok in passed_methods_by_class[cls_tok]:
            tid = f"{cls_tok}.{meth_tok}"
            if tid not in seen:
                seen.add(tid)
                matched.append({"domain": "android", "test_id": tid})
        else:
            cand_fqcns = simple_to_fqcns.get(cls_tok) or []
            if len(cand_fqcns) == 1 and meth_tok in passed_methods_by_class.get(cand_fqcns[0], []):
                tid = f"{cand_fqcns[0]}.{meth_tok}"
                if tid not in seen:
                    seen.add(tid)
                    matched.append({"domain": "android", "test_id": tid})
    return matched


def _fallback_split_and_validate_flake(test_id: str, domain: str) -> Tuple[Optional[str], Optional[str], bool]:
    """Splits and validates a test_id using auto_gate helpers when available (DRY), with clean fallback."""
    ag_mod = _load_sibling_auto_gate()
    if ag_mod is not None and hasattr(ag_mod, "is_authentic_flake_test_id") and hasattr(ag_mod, "_split_test_id"):
        if not ag_mod.is_authentic_flake_test_id(test_id, domain=domain):
            return None, None, False
        cls_name, m_name = ag_mod._split_test_id(test_id, domain=domain)
        return cls_name, m_name, bool(cls_name and m_name)
    raw = str(test_id or "").strip()
    if not raw or "exited non-zero" in raw:
        return None, None, False
    if "::" in raw:
        cls_name, m_name = raw.split("::", 1)
        return cls_name.strip(), m_name.strip(), bool(cls_name.strip() and m_name.strip())
    if "#" in raw:
        cls_name, m_name = raw.split("#", 1)
        return cls_name.strip(), m_name.strip(), bool(cls_name.strip() and m_name.strip())
    if "." in raw:
        cls_name, m_name = raw.rsplit(".", 1)
        return cls_name.strip(), m_name.strip(), bool(cls_name.strip() and m_name.strip())
    return None, None, False


def _resolve_tst_id_for_test(
    test_class: str,
    test_method: str,
    method_links: Optional[Dict[str, Any]],
) -> Optional[str]:
    """Looks up TST-XXX ID from method_links when available."""
    if not method_links or not test_class or not test_method:
        return None
    full_hash = f"{test_class}#{test_method}"
    full_dot = f"{test_class}.{test_method}"
    for tid, links in sorted(method_links.items()):
        if isinstance(links, (list, tuple, set)):
            for item in links:
                item_s = str(item)
                if item_s in (full_hash, full_dot, test_method):
                    return tid
        elif isinstance(links, dict):
            methods = links.get("methods") or links.get("testcases") or []
            for item in methods:
                if str(item) in (full_hash, full_dot, test_method):
                    return tid
    return None


def append_weekly_flake_register_entries(
    candidates: List[Dict[str, Any]],
    flake_register_path: str,
    target_id: str,
    commit_sha: str,
    passed_at_utc: str,
    ticket_key: Optional[str] = None,
    method_links: Optional[Dict[str, Any]] = None,
) -> List[Dict[str, Any]]:
    """
    Idempotently records weekly full-suite first-run failures in flake_register.jsonl with
    detection_mode='weekly_first_run' (ATT-10799 / C51-10).
    Deduplicates on both (detection_mode, iso_week, commit_sha, test_id) and
    (ticket_key, commit_sha, test_id, failed_at_utc).
    """
    if not candidates or not flake_register_path:
        return []
    iso_week = _iso_week_for_weekly_target(target_id, passed_at_utc)

    prepared: List[Dict[str, Any]] = []
    batch_seen = set()
    for cand in candidates:
        raw_tid = str(cand.get("test_id") or "").strip()
        if not raw_tid:
            continue
        domain = cand.get("domain") or (
            "python" if ("::" in raw_tid or raw_tid.endswith(".py") or raw_tid.startswith(("tools/", "device_testing/"))) else "android"
        )
        norm_tid = raw_tid.replace("#", ".") if (domain == "android" and "#" in raw_tid) else raw_tid
        cls_name, m_name, is_valid = _fallback_split_and_validate_flake(norm_tid, domain=domain)
        if not is_valid or not cls_name or not m_name:
            continue
        if norm_tid in batch_seen:
            continue
        batch_seen.add(norm_tid)
        fail_ts = cand.get("failed_at_utc") or passed_at_utc
        tst_id = cand.get("tst_id") or _resolve_tst_id_for_test(cls_name, m_name, method_links)
        short_sha = commit_sha[:12] if commit_sha and commit_sha != "UNKNOWN_COMMIT" else commit_sha
        ticket_note = f" ({ticket_key})" if ticket_key else ""
        prepared.append({
            "schema_version": "1.0.0",
            "ticket_key": ticket_key,
            "commit_sha": commit_sha,
            "domain": domain,
            "test_id": norm_tid,
            "test_class": cls_name,
            "test_method": m_name,
            "tst_id": tst_id,
            "transition": "FULL_RUN_FAIL->TARGETED_PASS",
            "detection_mode": "weekly_first_run",
            "failed_at_utc": fail_ts,
            "passed_at_utc": passed_at_utc,
            "iso_week": iso_week,
            "root_cause_status": "open",
            "notes": (
                f"Detected by generate_test_evidence.py (weekly_first_run) on {target_id}{ticket_note} "
                f"@ {short_sha}; failed in initial full-suite run and passed on targeted rerun."
            ),
        })

    if not prepared:
        return []

    os.makedirs(os.path.dirname(os.path.abspath(flake_register_path)), exist_ok=True)
    seen_exact = set()
    seen_weekly = set()
    if os.path.isfile(flake_register_path):
        with open(flake_register_path, "r", encoding="utf-8", errors="replace") as fh:
            for line in fh:
                s = line.strip()
                if not s:
                    continue
                try:
                    rec = json.loads(s)
                except json.JSONDecodeError:
                    continue
                seen_exact.add((
                    rec.get("ticket_key"),
                    rec.get("commit_sha"),
                    rec.get("test_id"),
                    rec.get("failed_at_utc"),
                ))
                if rec.get("detection_mode") == "weekly_first_run":
                    seen_weekly.add((
                        rec.get("detection_mode"),
                        rec.get("iso_week"),
                        rec.get("commit_sha"),
                        rec.get("test_id"),
                    ))

    appended: List[Dict[str, Any]] = []
    with open(flake_register_path, "a", encoding="utf-8") as fh:
        for item in prepared:
            exact_key = (
                item.get("ticket_key"),
                item.get("commit_sha"),
                item.get("test_id"),
                item.get("failed_at_utc"),
            )
            weekly_key = (
                item.get("detection_mode"),
                item.get("iso_week"),
                item.get("commit_sha"),
                item.get("test_id"),
            )
            if exact_key in seen_exact or weekly_key in seen_weekly:
                continue
            seen_exact.add(exact_key)
            seen_weekly.add(weekly_key)
            fh.write(json.dumps(item, sort_keys=True) + "\n")
            appended.append(item)
    return appended


def generate_test_evidence(
    target_id: str,
    target_type: str = "sprint",
    repo_root: Optional[str] = None,
    results_dir: Optional[str] = None,
    archive_path: Optional[str] = None,
    kover_xml_path: Optional[str] = None,
    kover_error_log_path: Optional[str] = None,
    out_dir: Optional[str] = None,
    commit_sha: Optional[str] = None,
    timestamp: Optional[str] = None,
    skip_kover: bool = False,
    nfr_json_path: Optional[str] = None,
    merge_results_dirs: Optional[List[str]] = None,
    min_tests: Optional[int] = None,
    allow_failure: bool = False,
    preserve_batches: bool = True,
    fresh_batches: bool = False,
    python_results_json_path: Optional[str] = None,
    python_results_json_paths: Optional[List[str]] = None,
    run_python_tests: Optional[bool] = None,
    allow_dirty_non_baseline: bool = False,
    first_run_failures: Optional[int] = None,
    targeted_rerun_suites: Optional[List[str]] = None,
    rerun_note: Optional[str] = None,
    integrated_commit: Optional[str] = None,
    baseline_commit: Optional[str] = None,
    single_full_green_run: bool = False,
    flake_register_path: Optional[str] = None,
    first_run_failed_tests: Optional[List[str]] = None,
    ticket_key: Optional[str] = None,
    lint_status: Optional[str] = None,
    lint_errors: Optional[int] = None,
    lint_seconds: Optional[float] = None,
    lint_xml_path: Optional[str] = None,
    lint_xml_paths: Optional[List[str]] = None,
    lint_baseline_path: Optional[str] = None,
    exempt_subsystems: Optional[Dict[str, str]] = None,
) -> Tuple[str, str, Dict[str, Any]]:
    """
    Main test evidence generator function (REQ-PRO-100 / ATT-9497 / ATT-9900 / ATT-10124 / ATT-10512).
    Produces:
      docs/engineering/test_evidence/<target_id>.md
      docs/engineering/test_evidence/<target_id>.json
      docs/engineering/test_evidence/<target_id>.manifest.json (for weekly_* baselines)
    Returns (md_path, json_path, payload_dict).
    Raises ValueError if weekly_* runs on a dirty git tree without allow_dirty_non_baseline,
    if total tests < min_tests, if failures/errors > 0 without allow_failure=True,
    or if Android Lint errors > 0 / lint_status == 'FAIL' without allow_failure=True.
    """
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    is_weekly_target = str(target_id or "").startswith("weekly_")

    lint_summary = resolve_lint_evidence(
        repo_root=root,
        lint_status=lint_status,
        lint_errors=lint_errors,
        lint_seconds=lint_seconds,
        lint_xml_path=lint_xml_path,
        lint_xml_paths=lint_xml_paths,
        baseline_xml_path=lint_baseline_path,
    )
    if (lint_summary["lint_errors"] > 0 or lint_summary["lint_status"] == LINT_STATUS_FAIL) and not allow_failure:
        raise ValueError(
            f"Refusing to archive test evidence for '{target_id}': Android Lint failed "
            f"(lint_status={lint_summary['lint_status']}, lint_errors={lint_summary['lint_errors']}). "
            "Fix Android Lint errors first or pass --allow-failure to record an explicit deviation."
        )

    if first_run_failures is not None and int(first_run_failures) < 0:
        raise ValueError(f"--first-run-failures must be >= 0 (got {first_run_failures}).")

    is_clean_tree, dirty_entries = check_git_clean_tree(root)
    if is_weekly_target:
        if is_clean_tree is None and commit_sha is None and not allow_dirty_non_baseline:
            raise ValueError(
                f"Refusing to generate weekly baseline '{target_id}' outside a git repository without "
                "explicit --commit or --allow-dirty-non-baseline (C49-03 / ATT-10124)."
            )
        if is_clean_tree is False and not allow_dirty_non_baseline:
            preview = "; ".join(dirty_entries[:5])
            extra = f" (+{len(dirty_entries) - 5} more)" if len(dirty_entries) > 5 else ""
            raise ValueError(
                f"Refusing to generate weekly baseline '{target_id}' on a dirty working tree "
                f"({len(dirty_entries)} uncommitted/untracked path(s): {preview}{extra}). "
                "Commit/integrate all changes first so git rev-parse HEAD binds the final state, "
                "or pass --allow-dirty-non-baseline for non-baseline runs (C49-03 / ATT-10124)."
            )

    head_commit = get_git_commit(root) if is_clean_tree is not None else None
    if is_weekly_target and is_clean_tree is not None and commit_sha and head_commit and commit_sha != head_commit and not allow_dirty_non_baseline:
        raise ValueError(
            f"Refusing to bind stale/mismatched commit '{commit_sha}' for weekly baseline '{target_id}' "
            f"(current HEAD is '{head_commit}'). Run without --commit or commit cleanly first (C49-03)."
        )

    commit = commit_sha or head_commit or get_git_commit(root)
    commit_metadata = get_git_commit_metadata(root, commit_sha=commit)
    commit_metadata["clean_tree"] = is_clean_tree
    commit_metadata["dirty_paths_count"] = len(dirty_entries)
    non_baseline_dirty = bool(allow_dirty_non_baseline and is_clean_tree is False)
    commit_metadata["non_baseline_dirty_tree"] = non_baseline_dirty

    cur_br = str(commit_metadata.get("branch") or "")
    reach = commit_metadata.get("reachable_branches") or []
    on_integrated_ref = bool(
        commit_metadata.get("in_git_worktree")
        and not cur_br.startswith(("feature/", "feat/"))
        and (
            cur_br == "develop"
            or cur_br.startswith("sprint/")
            or (cur_br == "HEAD (detached)" and any(b == "develop" or b.startswith("sprint/") for b in reach))
        )
    )
    resolved_integrated_commit = str(integrated_commit).strip() if integrated_commit else None
    if not resolved_integrated_commit and on_integrated_ref and commit == head_commit:
        resolved_integrated_commit = commit
    if resolved_integrated_commit:
        commit_metadata["integrated_commit"] = resolved_integrated_commit

    normalized_rerun_suites = _normalize_targeted_rerun_suites(targeted_rerun_suites)
    if single_full_green_run:
        if is_clean_tree is not True:
            raise ValueError(
                "--single-full-green-run requires a strictly clean git working tree (got clean_tree="
                f"{is_clean_tree!r})."
            )
        if not resolved_integrated_commit or not on_integrated_ref or resolved_integrated_commit != commit:
            raise ValueError(
                "--single-full-green-run requires an integrated sprint/* or develop SHA matching HEAD "
                "(refusing feature/* or unintegrated SHAs)."
            )
        if normalized_rerun_suites:
            raise ValueError(
                "--single-full-green-run cannot be combined with --targeted-rerun-suites."
            )
    rerun_provenance: Optional[Dict[str, Any]] = None
    if first_run_failures is not None or normalized_rerun_suites or (rerun_note and str(rerun_note).strip()) or single_full_green_run:
        fr_count = int(first_run_failures) if first_run_failures is not None else 0
        rerun_provenance = {
            "had_first_run_failures": fr_count > 0,
            "first_run_failures": fr_count,
            "targeted_rerun_suites": normalized_rerun_suites,
            "rerun_note": str(rerun_note).strip() if rerun_note and str(rerun_note).strip() else None,
            "single_full_green_run": bool(single_full_green_run),
        }

    ts = timestamp or datetime.datetime.now(datetime.timezone.utc).isoformat()
    output_directory = out_dir or os.path.join(root, "docs", "engineering", "test_evidence")
    os.makedirs(output_directory, exist_ok=True)

    # 1. Parse JUnit XML Results (merging prior preserved batches + explicit merge dirs + current results)
    parsed_junit: Dict[str, Any] = {"summary": {}, "by_tst": {}}
    temp_merge_dir: Optional[str] = None
    effective_results_dir = results_dir
    batch_archive_dir: Optional[str] = None
    if preserve_batches and archive_path is None:
        if fresh_batches:
            clear_batch_archive(root, target_id, commit)
        batch_archive_dir = resolve_batch_archive_dir(root, target_id, commit)

    prior_junit_failures: List[Dict[str, Any]] = []
    try:
        ordered_dirs: List[str] = []
        prior_archived = bool(batch_archive_dir and _has_junit_xmls(batch_archive_dir))
        if prior_archived and batch_archive_dir:
            ordered_dirs.append(batch_archive_dir)
        if merge_results_dirs:
            for d in merge_results_dirs:
                if d and d not in ordered_dirs:
                    ordered_dirs.append(d)

        if ordered_dirs or batch_archive_dir:
            default_dir = results_dir or os.path.join(root, "app", "build", "test-results")
            if default_dir and os.path.isdir(default_dir) and default_dir not in ordered_dirs:
                ordered_dirs.append(default_dir)
            if ordered_dirs:
                if is_weekly_target and len(ordered_dirs) > 1:
                    prior_junit_failures = _collect_prior_junit_failures(ordered_dirs[:-1])
                temp_merge_dir = tempfile.mkdtemp(prefix="att_junit_merge_")
                merged_suites = merge_junit_xml_directories(ordered_dirs, temp_merge_dir)
                if prior_archived:
                    print(
                        f"Merged multi-batch JUnit XMLs with prior batch archive ({merged_suites} suite(s) total)."
                    )
                effective_results_dir = temp_merge_dir

        if parse_junit_xml_results:
            parsed_junit = parse_junit_xml_results(
                results_dir=effective_results_dir,
                archive_path=archive_path,
                repo_root=root,
            )

        pre_py_sum = parsed_junit.get("summary") or {}
        android_summary: Dict[str, Any] = {
            "total": int(pre_py_sum.get("total", 0) or 0),
            "passed": int(pre_py_sum.get("passed", 0) or 0),
            "failures": int(pre_py_sum.get("failures", 0) or 0),
            "errors": int(pre_py_sum.get("errors", 0) or 0),
            "skipped": int(pre_py_sum.get("skipped", 0) or 0),
            "time": round(float(pre_py_sum.get("time", 0.0) or 0.0), 6),
        }

        # 1b. Ingest structured Python unittest results (ATT-10106 / Q49-04)
        explicit_py_paths: List[str] = []
        if python_results_json_path:
            explicit_py_paths.append(python_results_json_path)
        if python_results_json_paths:
            for jp in python_results_json_paths:
                if jp and jp not in explicit_py_paths:
                    explicit_py_paths.append(jp)
        discovered_py_paths: List[str] = []
        if not explicit_py_paths:
            for rel_p in DEFAULT_PYTHON_SUMMARY_REL_PATHS:
                cand_p = os.path.join(root, rel_p)
                if os.path.isfile(cand_p):
                    discovered_py_paths.append(cand_p)
            if results_dir and os.path.isdir(results_dir):
                res_py = os.path.join(results_dir, "python_junit_summary.json")
                if os.path.isfile(res_py) and res_py not in discovered_py_paths:
                    discovered_py_paths.append(res_py)

        py_json_sources = explicit_py_paths or discovered_py_paths
        python_cases: List[Dict[str, Any]] = []
        python_summary: Optional[Dict[str, Any]] = None
        if py_json_sources:
            python_cases, python_summary = parse_python_results_json(py_json_sources)
        elif run_python_tests is True or (
            run_python_tests is None and (str(target_id).startswith("weekly_") or target_type == "release")
        ):
            py_files = discover_python_test_files(root)
            if py_files:
                ag_mod = _load_sibling_auto_gate()
                if ag_mod is not None and hasattr(ag_mod, "run_python_tests"):
                    py_run = ag_mod.run_python_tests(py_files, repo_root=root)
                    python_cases, python_summary = _normalize_python_testcases(
                        py_run.get("testcases") or [],
                        "tools/test_*.py",
                    )

        if python_cases:
            parsed_junit.setdefault("testcases", []).extend(python_cases)
            base_sum = parsed_junit.setdefault("summary", {
                "total": 0, "passed": 0, "failures": 0, "errors": 0, "skipped": 0, "time": 0.0
            })
            base_sum["total"] = int(base_sum.get("total", 0) or 0) + int(python_summary["total"])
            base_sum["passed"] = int(base_sum.get("passed", 0) or 0) + int(python_summary["passed"])
            base_sum["failures"] = int(base_sum.get("failures", 0) or 0) + int(python_summary["failures"])
            base_sum["errors"] = int(base_sum.get("errors", 0) or 0) + int(python_summary["errors"])
            base_sum["skipped"] = int(base_sum.get("skipped", 0) or 0) + int(python_summary["skipped"])
            base_sum["time"] = round(float(base_sum.get("time", 0.0) or 0.0) + float(python_summary["time"]), 6)

        # Correlate strictly at method level (@Tst/@tst/method name) excluding doc-lint for SW TSTs (ATT-9515)
        method_links = (
            extract_method_level_tst_links(repo_root=root, exclude_doc_lint_for_sw=True)
            if extract_method_level_tst_links
            else None
        )
        code_tags = (
            extract_test_code_tags(repo_root=root, include_legacy_comments=False, exclude_doc_lint_for_sw=True)
            if (method_links is None and extract_test_code_tags)
            else None
        )
        if correlate_test_results_to_tsts:
            correlate_test_results_to_tsts(
                parsed_junit,
                code_tags=code_tags,
                method_links=method_links,
                exclude_doc_lint_for_sw=True,
            )

        test_summary = parsed_junit.get("summary", {
            "total": 0, "passed": 0, "failures": 0, "errors": 0, "skipped": 0, "time": 0.0
        })
        tst_results = parsed_junit.get("by_tst", {})

        # ATT-9497 / Finding K3 Guardrails: Refuse truncated/overwritten or failing evidence unless overridden
        total_tests = int(test_summary.get("total", 0) or 0)
        total_failures = int(test_summary.get("failures", 0) or 0)
        total_errors = int(test_summary.get("errors", 0) or 0)

        if min_tests is not None and min_tests > 0 and total_tests < min_tests:
            raise ValueError(
                f"Refusing to archive test evidence for '{target_id}': executed only {total_tests} test(s), "
                f"below minimum Tier-2 threshold ({min_tests}) (ATT-9497 / Finding K3). "
                "Preserve full Tier-2 XMLs with --archive-batch / --snapshot-to / --merge-results-dir before "
                "targeted re-runs, or pass --min-tests 0 only for intentional synthetic runs."
            )
        if (total_failures > 0 or total_errors > 0) and not allow_failure:
            raise ValueError(
                f"Refusing to archive failing test evidence for '{target_id}': "
                f"{total_failures} failure(s), {total_errors} error(s) (ATT-9497 / Finding K3). "
                "Fix failing tests first or pass --allow-failure to record an explicit deviation."
            )

        # Persist merged JUnit XMLs to batch_archive_dir after validation so subsequent batches never lose Batch 1
        if batch_archive_dir and temp_merge_dir and _has_junit_xmls(temp_merge_dir):
            _sync_staging_to_archive(temp_merge_dir, batch_archive_dir)
    finally:
        if temp_merge_dir and os.path.isdir(temp_merge_dir):
            shutil.rmtree(temp_merge_dir, ignore_errors=True)

    # 2. Parse Kover XML Report (skipped on regular Schichten; run in weekly reviews/audits & releases)
    if should_skip_kover(target_id=target_id, target_type=target_type, kover_xml_path=kover_xml_path, skip_kover=skip_kover):
        coverage_summary = {
            "measured": False,
            "status": "Not Measured",
            "reason": "Kover skipped for regular Schicht (executed in weekly Code Review / ASPICE Audit and releases)",
            "global": {"line_percent": None, "branch_percent": None},
            "critical_packages": {},
        }
    else:
        effective_kover_xml = kover_xml_path or os.path.join(root, "app", "build", "reports", "kover", "reportDebug.xml")
        effective_kover_error_log = kover_error_log_path or os.path.join(
            root, "app", "build", "kover", "bin-reports", "coverage-error.log"
        )
        coverage_summary = parse_kover_xml_report(
            effective_kover_xml,
            kover_error_log_path=effective_kover_error_log,
            exempt_subsystems=exempt_subsystems,
        )

    # 2b. Parse NFR Benchmark Measurements & Manual Protocol Status (REQ-PRO-113.3)
    effective_nfr_json = nfr_json_path or os.path.join(root, "app", "build", "reports", "nfr", "nfr_measurements.json")
    manual_protocol_path = os.path.join(root, "docs", "engineering", "test_evidence", "nfr_manual_protocol_template.md")
    nfr_summary = parse_nfr_measurements(effective_nfr_json, manual_protocol_path=manual_protocol_path)

    # 3. Assemble JSON Payload (ATT-9515: method-level correlation + per-method pass index)
    tst_clean_results: Dict[str, Any] = {}
    for tid, tdata in sorted(tst_results.items()):
        passing_cases = tdata.get("passing_cases", [])
        failing_cases = tdata.get("failing_cases", [])
        skipped_cases = tdata.get("skipped_cases", [])
        tst_clean_results[tid] = {
            "status": tdata.get("status", "UNKNOWN"),
            "passing_cases_count": len(passing_cases),
            "failing_cases_count": len(failing_cases),
            "skipped_cases_count": len(skipped_cases),
            "passing_methods": sorted(
                {f"{c.get('classname', '')}#{c.get('name', '')}" for c in passing_cases}
            ),
            "failing_cases": [
                {
                    "name": c.get("name"),
                    "classname": c.get("classname"),
                    "failure_message": c.get("failure_message") or c.get("message") or "",
                }
                for c in failing_cases
            ],
        }

    passed_methods_by_class: Dict[str, List[str]] = {}
    failed_methods_by_class: Dict[str, List[str]] = {}
    skipped_methods_by_class: Dict[str, List[str]] = {}
    for tc in parsed_junit.get("testcases", []):
        cls_name = tc.get("classname", "") or ""
        m_name = tc.get("name", "") or ""
        st = tc.get("status", "")
        if not cls_name or not m_name:
            continue
        if st == "PASS":
            passed_methods_by_class.setdefault(cls_name, []).append(m_name)
        elif st in ("FAIL", "ERROR"):
            failed_methods_by_class.setdefault(cls_name, []).append(m_name)
        elif st == "SKIPPED":
            skipped_methods_by_class.setdefault(cls_name, []).append(m_name)

    for bucket in (passed_methods_by_class, failed_methods_by_class, skipped_methods_by_class):
        for cls_name in list(bucket.keys()):
            bucket[cls_name] = sorted(set(bucket[cls_name]))

    rebaseline_summary: Optional[Dict[str, Any]] = None
    docs_tests_dir = os.path.join(root, "docs", "tests")
    if compute_verified_tst_rebaseline_report and os.path.isdir(docs_tests_dir):
        try:
            rb = compute_verified_tst_rebaseline_report(
                repo_root=root,
                test_results=parsed_junit,
            )
            rebaseline_summary = {
                "total_tsts": rb["total_tsts"],
                "total_verified_tsts": rb["total_verified_tsts"],
                "method_level_linked_count": rb["method_level_linked_count"],
                "method_level_linked_pct": rb["method_level_linked_pct"],
                "method_level_passing_count": len(rb["method_level_passing"]),
                "method_level_failing_count": len(rb["method_level_failing"]),
                "method_level_skipped_count": len(rb["method_level_skipped"]),
                "method_level_pending_baseline_count": len(rb["method_level_pending_baseline"]),
                "doc_lint_only_excluded_count": len(rb["doc_lint_only_excluded"]),
                "legacy_comment_only_count": len(rb["legacy_comment_only"]),
                "completely_unlinked_count": len(rb["completely_unlinked"]),
            }
        except Exception:
            rebaseline_summary = None

    file_stem = target_id.replace("/", "_")
    manifest_path = os.path.join(output_directory, f"{file_stem}.manifest.json") if is_weekly_target else None

    overall_result = derive_overall_test_result(
        test_summary,
        rerun_provenance=rerun_provenance,
        single_full_green_run=single_full_green_run,
        lint_summary=lint_summary,
        coverage_summary=coverage_summary,
    )

    drift_since_baseline: Optional[Dict[str, Any]] = None
    if is_weekly_target or baseline_commit:
        eff_base = baseline_commit
        eff_base_target: Optional[str] = None
        eff_target_ref = commit
        if not eff_base and commit_metadata.get("in_git_worktree") and head_commit and commit != head_commit and _is_valid_git_commit(root, commit):
            eff_base = commit
            eff_base_target = target_id
            eff_target_ref = head_commit
        elif not eff_base:
            prior_info = _find_prior_weekly_baseline(output_directory, file_stem, repo_root=root)
            if prior_info:
                eff_base_target, eff_base = prior_info
        drift_since_baseline = compute_baseline_drift(
            repo_root=root,
            baseline_commit=eff_base,
            target_ref=eff_target_ref,
            baseline_target=eff_base_target,
        )

    # 3b. Weekly First-Run Flake Registration (ATT-10799 / C51-10)
    recorded_weekly_flakes: List[Dict[str, Any]] = []
    if is_weekly_target and total_failures == 0 and total_errors == 0:
        flake_candidates: List[Dict[str, Any]] = []
        seen_cand_ids = set()
        for pf in prior_junit_failures:
            p_cls = pf.get("test_class") or ""
            p_meth = pf.get("test_method") or ""
            if p_cls and p_meth and p_meth in passed_methods_by_class.get(p_cls, []):
                tid = pf["test_id"]
                if tid not in seen_cand_ids:
                    seen_cand_ids.add(tid)
                    flake_candidates.append(pf)
        for explicit_tid in _normalize_first_run_failed_tests(first_run_failed_tests):
            norm_explicit = explicit_tid.replace("#", ".") if ("::" not in explicit_tid and "#" in explicit_tid) else explicit_tid
            if norm_explicit not in seen_cand_ids:
                seen_cand_ids.add(norm_explicit)
                flake_candidates.append({"test_id": explicit_tid})
        if int(first_run_failures or 0) > 0 and rerun_note:
            for note_item in _extract_test_ids_from_rerun_note(rerun_note, passed_methods_by_class):
                if note_item["test_id"] not in seen_cand_ids:
                    seen_cand_ids.add(note_item["test_id"])
                    flake_candidates.append(note_item)
        if flake_candidates:
            eff_flake_path = flake_register_path or os.path.join(root, DEFAULT_FLAKE_REGISTER_REL_PATH)
            resolved_ticket = _resolve_ticket_key_for_flake(
                repo_root=root,
                commit_sha=commit,
                commit_metadata=commit_metadata,
                explicit_ticket=ticket_key,
            )
            recorded_weekly_flakes = append_weekly_flake_register_entries(
                candidates=flake_candidates,
                flake_register_path=eff_flake_path,
                target_id=target_id,
                commit_sha=commit,
                passed_at_utc=ts,
                ticket_key=resolved_ticket,
                method_links=method_links,
            )
            if flake_candidates:
                if rerun_provenance is None:
                    rerun_provenance = {
                        "had_first_run_failures": True,
                        "first_run_failures": len(flake_candidates),
                        "targeted_rerun_suites": normalized_rerun_suites,
                        "rerun_note": str(rerun_note).strip() if rerun_note and str(rerun_note).strip() else None,
                        "single_full_green_run": bool(single_full_green_run),
                    }
                    overall_result = derive_overall_test_result(
                        test_summary,
                        rerun_provenance=rerun_provenance,
                        single_full_green_run=single_full_green_run,
                        lint_summary=lint_summary,
                        coverage_summary=coverage_summary,
                    )
                rerun_provenance["first_run_failed_tests"] = [
                    c.get("test_id") for c in flake_candidates if c.get("test_id")
                ]
                rerun_provenance["weekly_flake_register_appended"] = len(recorded_weekly_flakes)

    py_breakdown = (
        dict(python_summary)
        if (python_summary is not None and int(python_summary.get("total", 0) or 0) > 0)
        else {"total": 0, "passed": 0, "failures": 0, "errors": 0, "skipped": 0, "time": 0.0}
    )
    payload = {
        "target": target_id,
        "type": target_type,
        "commit": commit,
        "commit_metadata": commit_metadata,
        "timestamp": ts,
        "overall_result": overall_result,
        "correlation_mode": "method_level",
        "unit_tests": test_summary,
        "android_tests": android_summary,
        "test_totals_breakdown": {
            "android": android_summary,
            "python": py_breakdown,
            "combined": dict(test_summary),
            "unit_tests_is_combined": True,
        },
        "coverage": coverage_summary,
        "lint_status": lint_summary["lint_status"],
        "lint_errors": lint_summary["lint_errors"],
        "lint_seconds": lint_summary["lint_seconds"],
        "lint": lint_summary,
        "tst_results": tst_clean_results,
        "passed_methods": passed_methods_by_class,
        "failed_methods": failed_methods_by_class,
        "skipped_methods": skipped_methods_by_class,
        "nfr_verification": nfr_summary,
    }
    if resolved_integrated_commit:
        payload["integrated_commit"] = resolved_integrated_commit
    if drift_since_baseline is not None:
        payload["drift_since_baseline"] = drift_since_baseline
    if non_baseline_dirty:
        payload["non_baseline_dirty_tree"] = True
    if rerun_provenance is not None:
        payload["rerun_provenance"] = rerun_provenance
    if manifest_path is not None:
        payload["manifest_file"] = os.path.basename(manifest_path)
    if python_summary is not None and int(python_summary.get("total", 0) or 0) > 0:
        payload["python_tests"] = python_summary
    if rebaseline_summary is not None:
        payload["method_level_rebaseline"] = rebaseline_summary

    # 4. Write Files
    # Normalize filename: e.g. sprint/2026-46.8 -> sprint_2026-46.8
    json_path = os.path.join(output_directory, f"{file_stem}.json")
    md_path = os.path.join(output_directory, f"{file_stem}.md")

    with open(json_path, "w", encoding="utf-8") as f:
        json.dump(payload, f, indent=2)

    md_content = render_markdown_evidence(
        target_id=target_id,
        target_type=target_type,
        commit_sha=commit,
        timestamp=ts,
        test_summary=test_summary,
        tst_results=tst_results,
        coverage_summary=coverage_summary,
        nfr_summary=nfr_summary,
        rebaseline_summary=rebaseline_summary,
        python_summary=python_summary,
        commit_metadata=commit_metadata,
        non_baseline_dirty_tree=non_baseline_dirty,
        rerun_provenance=rerun_provenance,
        integrated_commit=resolved_integrated_commit,
        drift_since_baseline=drift_since_baseline,
        single_full_green_run=single_full_green_run,
        android_summary=android_summary,
        lint_summary=lint_summary,
    )
    with open(md_path, "w", encoding="utf-8") as f:
        f.write(md_content)

    if manifest_path is not None:
        manifest_payload = {
            "schema_version": "1.0.0",
            "target": target_id,
            "type": target_type,
            "commit_sha": commit,
            "overall_result": overall_result,
            "lint_status": lint_summary["lint_status"],
            "lint_errors": lint_summary["lint_errors"],
            "lint_seconds": lint_summary["lint_seconds"],
            "timestamp_utc": ts,
            "non_baseline_dirty_tree": non_baseline_dirty,
            "commit_metadata": commit_metadata,
            "generated_by": {
                "tool": "tools/generate_test_evidence.py",
                "script_sha256": _sha256_file(os.path.abspath(__file__)),
            },
            "files": {
                os.path.basename(json_path): _sha256_file(json_path),
                os.path.basename(md_path): _sha256_file(md_path),
            },
        }
        if resolved_integrated_commit:
            manifest_payload["integrated_commit"] = resolved_integrated_commit
        with open(manifest_path, "w", encoding="utf-8") as mf:
            json.dump(manifest_payload, mf, indent=2, sort_keys=True)

    print(f"Generated test evidence files:")
    print(f"  Markdown: {md_path}")
    print(f"  JSON:     {json_path}")
    if manifest_path is not None:
        print(f"  Manifest: {manifest_path}")
    print(f"Summary: {test_summary.get('total', 0)} tests, {test_summary.get('failures', 0)} failures, Kover measured: {coverage_summary.get('measured')}")

    return md_path, json_path, payload


def parse_args(argv: Optional[List[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Generate versioned test and coverage evidence per sprint or release (ASPICE SWE.4/SWE.5/SWE.6/SUP.8 / REQ-PRO-100)."
    )
    parser.add_argument(
        "--sprint",
        type=str,
        default=None,
        help="Sprint identifier or name (e.g. sprint_2026-46.8 or 2026-46.8).",
    )
    parser.add_argument(
        "--release",
        type=str,
        default=None,
        help="Release tag identifier (e.g. V5.0.0 or V5.0.0__2026111201).",
    )
    parser.add_argument(
        "--target",
        type=str,
        default=None,
        help="Generic target name if neither --sprint nor --release is provided.",
    )
    parser.add_argument(
        "--repo-root",
        type=str,
        default=None,
        help="Repository root directory.",
    )
    parser.add_argument(
        "--test-results-dir",
        type=str,
        default=None,
        help="Path to JUnit XML directory (default: app/build/test-results/**).",
    )
    parser.add_argument(
        "--test-archive-path",
        type=str,
        default=None,
        help="Path to JUnit zip archive.",
    )
    parser.add_argument(
        "--kover-xml",
        type=str,
        default=None,
        help="Path to Kover XML report (default: app/build/reports/kover/reportDebug.xml).",
    )
    parser.add_argument(
        "--kover-error-log",
        type=str,
        default=None,
        help="Path to Kover worker error log (default: app/build/kover/bin-reports/coverage-error.log).",
    )
    parser.add_argument(
        "--no-kover",
        action="store_true",
        help="Skip reading Kover XML coverage (auto-skipped for regular Schicht sprints).",
    )
    parser.add_argument(
        "--out-dir",
        type=str,
        default=None,
        help="Output directory (default: docs/engineering/test_evidence).",
    )
    parser.add_argument(
        "--commit",
        type=str,
        default=None,
        help="Commit SHA (defaults to git rev-parse HEAD).",
    )
    parser.add_argument(
        "--nfr-json",
        type=str,
        default=None,
        help="Path to measured NFR benchmark JSON (default: app/build/reports/nfr/nfr_measurements.json).",
    )
    parser.add_argument(
        "--snapshot-to",
        type=str,
        default=None,
        help="Snapshot current JUnit TEST-*.xml files into this directory before targeted re-runs and exit (ATT-9497).",
    )
    parser.add_argument(
        "--archive-batch",
        action="store_true",
        help="Preserve current batch JUnit TEST-*.xml files into per-target batch archive before next batch and exit (ATT-9900).",
    )
    parser.add_argument(
        "--fresh-batches",
        action="store_true",
        help="Clear any prior archived batch JUnit XMLs for this target/commit before processing (ATT-9900).",
    )
    parser.add_argument(
        "--no-preserve-batches",
        action="store_true",
        help="Disable automatic multi-batch JUnit XML preservation/merging for this invocation.",
    )
    parser.add_argument(
        "--merge-results-dir",
        action="append",
        default=None,
        help="Additional JUnit XML snapshot directory to merge chronologically before current results (repeatable, ATT-9497).",
    )
    parser.add_argument(
        "--min-tests",
        type=int,
        default=None,
        help=f"Minimum executed test count required to archive sprint/release evidence (default: {DEFAULT_MIN_TIER2_TESTS} for sprint/release, 0 disables).",
    )
    parser.add_argument(
        "--allow-failure",
        action="store_true",
        help="Explicit deviation flag allowing archival when test failures or errors > 0 (ATT-9497).",
    )
    parser.add_argument(
        "--python-results-json",
        action="append",
        default=None,
        help="Path to structured Python python_junit_summary.json artifact to ingest (repeatable, ATT-10106).",
    )
    parser.add_argument(
        "--run-python-tests",
        dest="run_python_tests",
        action="store_true",
        default=None,
        help="Execute tools/test_*.py via structured runner and include in evidence (auto-enabled on weekly_*/release when JSON absent).",
    )
    parser.add_argument(
        "--no-run-python-tests",
        dest="run_python_tests",
        action="store_false",
        help="Skip automatic tools/test_*.py execution even on weekly_*/release targets.",
    )
    parser.add_argument(
        "--allow-dirty-non-baseline",
        action="store_true",
        help="Override dirty working tree check on weekly_* targets and mark non_baseline_dirty_tree=true (ATT-10124).",
    )
    parser.add_argument(
        "--first-run-failures",
        type=int,
        default=None,
        help="Number of failures/errors observed in the initial full run prior to targeted re-runs (ATT-10124).",
    )
    parser.add_argument(
        "--targeted-rerun-suites",
        action="append",
        default=None,
        help="Targeted re-run suite name(s) (comma-separated or repeatable) recorded in rerun_provenance (ATT-10124).",
    )
    parser.add_argument(
        "--rerun-note",
        type=str,
        default=None,
        help="Explanation of initial failures and targeted re-run resolution recorded in rerun_provenance (ATT-10124).",
    )
    parser.add_argument(
        "--integrated-commit",
        type=str,
        default=None,
        help="Optional integrated sprint/develop commit SHA bound to the baseline (ATT-10512).",
    )
    parser.add_argument(
        "--baseline-commit",
        type=str,
        default=None,
        help="Optional prior baseline commit SHA for drift_since_baseline calculation (ATT-10512).",
    )
    parser.add_argument(
        "--single-full-green-run",
        action="store_true",
        help="Certify a single full green run on the integrated SHA, overriding PASS (reconciled) to PASS (ATT-10512).",
    )
    parser.add_argument(
        "--flake-register",
        type=str,
        default=None,
        help="Custom path to flake_register.jsonl for weekly first-run failure registration (ATT-10799 / C51-10).",
    )
    parser.add_argument(
        "--first-run-failed-tests",
        action="append",
        default=None,
        help="Explicit first-run failing test ID(s) (comma-separated or repeatable) to log with detection_mode='weekly_first_run' (ATT-10799).",
    )
    parser.add_argument(
        "--ticket",
        type=str,
        default=None,
        help="Optional Jira ticket key (e.g. ATT-10755) recorded on weekly_first_run flake_register entries.",
    )
    parser.add_argument(
        "--lint-status",
        type=str,
        default=None,
        help="Explicit Android Lint status (PASS, FAIL, SKIPPED, NOT_RUN; auto-parsed from lint-results-*.xml when absent).",
    )
    parser.add_argument(
        "--lint-errors",
        type=int,
        default=None,
        help="Explicit non-baseline Android Lint error count (auto-parsed from lint-results-*.xml when absent).",
    )
    parser.add_argument(
        "--lint-seconds",
        type=float,
        default=None,
        help="Android Lint execution duration in seconds.",
    )
    parser.add_argument(
        "--lint-xml",
        action="append",
        default=None,
        help="Explicit path to lint-results-*.xml (repeatable; defaults to app/build/reports/lint-results-*.xml).",
    )
    parser.add_argument(
        "--lint-baseline",
        type=str,
        default=None,
        help="Optional path to lint-baseline.xml (defaults to app/lint-baseline.xml).",
    )
    parser.add_argument(
        "--force",
        action="store_true",
        help="Force sprint evidence export even when baseline_manager.check_tier2_mode resolves merge-safety (ATT-10562).",
    )
    return parser.parse_args(argv)


def main(argv: Optional[List[str]] = None) -> int:
    args = parse_args(argv)

    if args.snapshot_to:
        root = args.repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        src_dir = args.test_results_dir or os.path.join(root, "app", "build", "test-results")
        try:
            count = snapshot_junit_results(src_dir, args.snapshot_to)
            print(f"Snapshotted {count} JUnit XML suite file(s) from {src_dir} to {args.snapshot_to}.")
            return 0
        except ValueError as err:
            print(f"Error: {err}", file=sys.stderr)
            return 1

    target_id = args.sprint or args.release or args.target
    if not target_id:
        print("Error: Must specify --sprint, --release, or --target.", file=sys.stderr)
        return 1

    target_type = "sprint" if args.sprint else ("release" if args.release else "generic")
    if target_type == "sprint" and not target_id.startswith("sprint_"):
        target_id = f"sprint_{target_id}"

    if target_type == "sprint" and not args.force:
        bm_mod = _load_sibling_baseline_manager()
        if bm_mod is not None and hasattr(bm_mod, "check_tier2_mode"):
            eff_root = args.repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
            schicht_name = target_id[len("sprint_"):] if target_id.startswith("sprint_") else target_id
            tier2_report = bm_mod.check_tier2_mode(
                schicht_name,
                target_ref="HEAD",
                develop_ref="develop",
                repo_root=eff_root,
            )
            resolved_mode = str((tier2_report or {}).get("mode") or "").strip().lower()
            if resolved_mode in ("merge-safety", "merge_safety"):
                formatter = getattr(bm_mod, "format_merge_safety_fast_exit_message", None)
                if callable(formatter):
                    print(formatter(schicht_name, tier2_report))
                else:
                    print(
                        f"FAST-EXIT (ATT-10562 / REQ-PRO-162): Tier-2 gate mode for '{schicht_name}' resolved to '{resolved_mode}'.\n"
                        "Skipping export-test-evidence (no Gradle test suite execution or synthetic sprint XMLs required).\n"
                        f"Proceed directly to baseline_manager.py --tier2-mode auto "
                        f"(python3 tools/baseline_manager.py manifest sprint/{schicht_name} --tier2-mode auto)."
                    )
                return 0

    if args.archive_batch:
        try:
            arch_dir, count = archive_batch_results(
                target_id=target_id,
                repo_root=args.repo_root,
                results_dir=args.test_results_dir,
                commit_sha=args.commit,
                merge_results_dirs=args.merge_results_dir,
                fresh_batches=args.fresh_batches,
            )
            print(f"Archived {count} JUnit XML suite file(s) for '{target_id}' into {arch_dir}.")
            return 0
        except ValueError as err:
            print(f"Error: {err}", file=sys.stderr)
            return 1

    effective_min_tests = args.min_tests
    if effective_min_tests is None and target_type in ("sprint", "release"):
        effective_min_tests = DEFAULT_MIN_TIER2_TESTS

    try:
        generate_test_evidence(
            target_id=target_id,
            target_type=target_type,
            repo_root=args.repo_root,
            results_dir=args.test_results_dir,
            archive_path=args.test_archive_path,
            kover_xml_path=args.kover_xml,
            kover_error_log_path=args.kover_error_log,
            out_dir=args.out_dir,
            commit_sha=args.commit,
            skip_kover=args.no_kover,
            nfr_json_path=args.nfr_json,
            merge_results_dirs=args.merge_results_dir,
            min_tests=effective_min_tests,
            allow_failure=args.allow_failure,
            preserve_batches=not args.no_preserve_batches,
            fresh_batches=args.fresh_batches,
            python_results_json_paths=args.python_results_json,
            run_python_tests=args.run_python_tests,
            allow_dirty_non_baseline=args.allow_dirty_non_baseline,
            first_run_failures=args.first_run_failures,
            targeted_rerun_suites=args.targeted_rerun_suites,
            rerun_note=args.rerun_note,
            integrated_commit=args.integrated_commit,
            baseline_commit=args.baseline_commit,
            single_full_green_run=args.single_full_green_run,
            flake_register_path=args.flake_register,
            first_run_failed_tests=args.first_run_failed_tests,
            ticket_key=args.ticket,
            lint_status=args.lint_status,
            lint_errors=args.lint_errors,
            lint_seconds=args.lint_seconds,
            lint_xml_paths=args.lint_xml,
            lint_baseline_path=args.lint_baseline,
        )
    except ValueError as err:
        print(f"Error: {err}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
