#!/usr/bin/env python3
"""
tools/generate_release_verification_summary.py
ASPICE SWE.6 BP5 / SUP.8 / REQ-PRO-074 / TST-PRO-074 (Remediation ID: A-11)

Generates an authoritative, baseline-controlled release verification summary
Markdown file per production release or beta build tag (docs/releases/<tag>/verification_summary.md).

Aggregates:
1. Unit & regression test count, pass/fail status, execution time, and link to
   versioned JUnit test archive (per ATT-6137).
2. Bidirectional requirement-to-test coverage matrix via
   tools/verify_requirement_governance.py --coverage-json (per ATT-6122).
3. Optional non-blocking legacy simulator self-test record from
   docs/releases/<tag>/system_integration_results.json (when present, informational only per ATT-8157 / REQ-PRO-112).
4. SYS.5 System Verification Protocol sign-off record status from
   docs/releases/<tag>/sys_verification_record.md (per ATT-6167).
5. Open deviations section explicitly enumerating any failing unit/integration test, sub-threshold
   coverage, or missing SYS.5 evidence under "Deviations Requiring Human Approval".
"""

import argparse
import datetime
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile
from typing import Any, Dict, List, Optional, Tuple

try:
    from verify_requirement_governance import (
        calculate_traceability_coverage,
        verify_coverage_thresholds,
    )
except ImportError:
    try:
        from tools.verify_requirement_governance import (
            calculate_traceability_coverage,
            verify_coverage_thresholds,
        )
    except ImportError:
        calculate_traceability_coverage = None  # type: ignore
        verify_coverage_thresholds = None  # type: ignore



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


def normalize_release_tag(
    tag: str,
    repo_root: Optional[str] = None,
) -> Tuple[str, str, Optional[str]]:
    """
    Normalizes canonical Git release tags (e.g. 'V5.0.0__273' -> 'V5.0.0') for
    docs/releases/<dossier_tag>/ resolution per cm_plan.md, preferring an existing
    docs/releases/<raw_tag>/ directory if present.
    Returns (raw_tag, dossier_tag, version_code).
    """
    raw_tag = tag.strip()
    match = re.match(r"^(.+?)__(\d+)$", raw_tag)
    if match:
        base_tag, version_code = match.group(1), match.group(2)
    else:
        base_tag, version_code = raw_tag, None

    if repo_root and os.path.isdir(os.path.join(repo_root, "docs", "releases", raw_tag)):
        dossier_tag = raw_tag
    else:
        dossier_tag = base_tag

    return raw_tag, dossier_tag, version_code


_WEEKLY_EVIDENCE_JSON_RE = re.compile(r"^weekly_(\d{4})_KW(\d+)\.json$")


def _resolve_committed_test_evidence_json(
    repo_root: str,
    tag: str,
    dossier_tag: Optional[str] = None,
) -> Optional[str]:
    """
    Resolves committed JSON unit-test evidence under docs/engineering/test_evidence/
    in priority order: <raw_tag>.json -> <dossier_tag>.json -> latest weekly_YYYY_KWww.json.
    """
    evidence_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence")
    if not os.path.isdir(evidence_dir):
        return None
    candidates: List[str] = [os.path.join(evidence_dir, f"{tag}.json")]
    if dossier_tag and dossier_tag != tag:
        candidates.append(os.path.join(evidence_dir, f"{dossier_tag}.json"))
    for cand in candidates:
        if os.path.isfile(cand):
            return cand

    weekly_matches: List[Tuple[int, int, str]] = []
    for fname in os.listdir(evidence_dir):
        m = _WEEKLY_EVIDENCE_JSON_RE.match(fname)
        if m:
            fpath = os.path.join(evidence_dir, fname)
            if os.path.isfile(fpath):
                weekly_matches.append((int(m.group(1)), int(m.group(2)), fpath))
    if weekly_matches:
        weekly_matches.sort(key=lambda item: (item[0], item[1]), reverse=True)
        return weekly_matches[0][2]
    return None


def _parse_junit_tree(
    tree: ET.ElementTree,
    totals: Dict[str, Any],
    failed_cases: List[Dict[str, str]],
) -> None:
    root = tree.getroot()
    suites = [root] if root.tag == "testsuite" else root.findall("testsuite")
    for suite in suites:
        totals["total"] += int(suite.attrib.get("tests", 0))
        totals["failures"] += int(suite.attrib.get("failures", 0))
        totals["errors"] += int(suite.attrib.get("errors", 0))
        totals["skipped"] += int(suite.attrib.get("skipped", 0))
        totals["time"] += float(suite.attrib.get("time", 0.0))

        for tc in suite.findall("testcase"):
            failure_elem = tc.find("failure")
            error_elem = tc.find("error")
            if failure_elem is not None or error_elem is not None:
                elem = failure_elem if failure_elem is not None else error_elem
                failed_cases.append(
                    {
                        "classname": tc.attrib.get("classname", "UnknownClass"),
                        "name": tc.attrib.get("name", "UnknownTest"),
                        "message": elem.attrib.get("message", "Test assertion failed") if elem is not None else "",
                    }
                )


def collect_unit_test_summary(
    repo_root: str,
    tag: str,
    results_dir: Optional[str] = None,
    archive_path: Optional[str] = None,
    dossier_tag: Optional[str] = None,
) -> Dict[str, Any]:
    """
    Parses JUnit XML files, versioned zip archive, or committed docs/engineering/test_evidence/
    JSON evidence to extract unit test metrics.
    Checks app/build/test-results/{testDebugUnitTest,testPlayDebugUnitTest} first, then
    raw-tag archive (junit-test-results-<tag>.zip) with fallback to normalized dossier_tag
    archive, and finally committed docs/engineering/test_evidence/ JSON when neither
    directory XMLs nor zip archives are present and results_dir/archive_path were not overridden.
    """
    default_results_dirs = [
        os.path.join(repo_root, "app", "build", "test-results", "testDebugUnitTest"),
        os.path.join(repo_root, "app", "build", "test-results", "testPlayDebugUnitTest"),
    ]
    candidate_results_dirs = [results_dir] if results_dir else default_results_dirs
    effective_results_dir = results_dir or default_results_dirs[0]

    if archive_path:
        effective_archive = archive_path
    else:
        raw_archive = os.path.join(
            repo_root, "build-evidence", f"junit-test-results-{tag}.zip"
        )
        effective_archive = raw_archive
        if dossier_tag and dossier_tag != tag and not os.path.isfile(raw_archive):
            fallback_archive = os.path.join(
                repo_root, "build-evidence", f"junit-test-results-{dossier_tag}.zip"
            )
            if os.path.isfile(fallback_archive):
                effective_archive = fallback_archive

    totals: Dict[str, Any] = {"total": 0, "failures": 0, "errors": 0, "skipped": 0, "time": 0.0}
    failed_cases: List[Dict[str, str]] = []
    xml_sources_found = False
    passed_override: Optional[int] = None
    evidence_commit: Optional[str] = None
    evidence_timestamp: Optional[str] = None
    evidence_overall_result: Optional[str] = None
    json_overall_failed = False
    non_junit_causes: List[str] = []

    # 1. Try parsing directly from test-results directory (single-flavor or play-flavor)
    for cand_dir in candidate_results_dirs:
        if os.path.isdir(cand_dir):
            xml_files = sorted(
                os.path.join(cand_dir, f)
                for f in os.listdir(cand_dir)
                if f.endswith(".xml")
            )
            if xml_files:
                effective_results_dir = cand_dir
                xml_sources_found = True
                for xf in xml_files:
                    try:
                        _parse_junit_tree(ET.parse(xf), totals, failed_cases)
                    except Exception as e:
                        print(f"Warning: Failed to parse XML file {xf}: {e}", file=sys.stderr)
                break

    # 2. If no directory XMLs found, check versioned zip archive
    if not xml_sources_found and os.path.isfile(effective_archive):
        try:
            with zipfile.ZipFile(effective_archive, "r") as z:
                xml_names = [n for n in z.namelist() if n.endswith(".xml")]
                if xml_names:
                    xml_sources_found = True
                    for xn in xml_names:
                        with z.open(xn) as zf:
                            _parse_junit_tree(ET.parse(zf), totals, failed_cases)
        except Exception as e:
            print(f"Warning: Failed to read archive {effective_archive}: {e}", file=sys.stderr)

    # 3. Fallback to committed docs/engineering/test_evidence/ JSON when no live XMLs or zip exist
    if not xml_sources_found and results_dir is None and archive_path is None:
        json_evidence = _resolve_committed_test_evidence_json(
            repo_root=repo_root, tag=tag, dossier_tag=dossier_tag
        )
        if json_evidence:
            try:
                with open(json_evidence, "r", encoding="utf-8") as jf:
                    ev_data = json.load(jf)
                ut = ev_data.get("unit_tests") if isinstance(ev_data, dict) else None
                if isinstance(ut, dict) and int(ut.get("total", 0) or 0) > 0:
                    totals["total"] = int(ut.get("total", 0) or 0)
                    totals["failures"] = int(ut.get("failures", 0) or 0)
                    totals["errors"] = int(ut.get("errors", 0) or 0)
                    totals["skipped"] = int(ut.get("skipped", 0) or 0)
                    totals["time"] = float(ut.get("time", 0.0) or 0.0)
                    if "passed" in ut and ut["passed"] is not None:
                        passed_override = int(ut["passed"])
                    evidence_commit = str(
                        (ev_data.get("commit_metadata") or {}).get("integrated_commit")
                        or ev_data.get("commit")
                        or ""
                    ).strip() or None
                    evidence_timestamp = str(ev_data.get("timestamp") or "").strip() or None
                    evidence_overall_result = str(ev_data.get("overall_result") or "").strip() or None
                    if evidence_overall_result and evidence_overall_result.upper() == "FAIL":
                        json_overall_failed = True
                        lint_obj = ev_data.get("lint") if isinstance(ev_data.get("lint"), dict) else {}
                        lint_st = str(ev_data.get("lint_status") or lint_obj.get("lint_status") or "").strip().upper()
                        lint_err = ev_data.get("lint_errors") if ev_data.get("lint_errors") is not None else lint_obj.get("lint_errors")
                        if lint_st == "FAIL":
                            non_junit_causes.append("lint_status=FAIL")
                        if isinstance(lint_err, (int, float)) and not isinstance(lint_err, bool) and int(lint_err) > 0:
                            non_junit_causes.append(f"lint_errors={int(lint_err)}")
                        cov_obj = ev_data.get("coverage") if isinstance(ev_data.get("coverage"), dict) else {}
                        cf_st = str(ev_data.get("critical_floors_status") or cov_obj.get("critical_floors_status") or "").strip().upper()
                        if cf_st == "FAIL" or ev_data.get("critical_floors_passed") is False or cov_obj.get("critical_floors_passed") is False:
                            non_junit_causes.append("critical_floors_status=FAIL")
                        if str(ev_data.get("instrumented_status") or "").strip().upper() == "FAIL":
                            non_junit_causes.append("instrumented_status=FAIL")
                        inst_fail = ev_data.get("instrumented_failures")
                        if isinstance(inst_fail, (int, float)) and not isinstance(inst_fail, bool) and int(inst_fail) > 0:
                            non_junit_causes.append(f"instrumented_failures={int(inst_fail)}")
                        for ikey in ("instrumented_tests", "connected_android_test_summary", "android_instrumented_tests"):
                            iobj = ev_data.get(ikey)
                            if isinstance(iobj, dict):
                                icnt = int(iobj.get("failures", 0) or 0) + int(iobj.get("errors", 0) or 0)
                                if icnt > 0:
                                    non_junit_causes.append(f"{ikey}_failures={icnt}")
                                elif str(iobj.get("status") or "").strip().upper() == "FAIL" or iobj.get("passed") is False:
                                    non_junit_causes.append(f"{ikey}=FAIL")
                    effective_archive = json_evidence
                    xml_sources_found = True
            except Exception as e:
                print(f"Warning: Failed to read committed test evidence {json_evidence}: {e}", file=sys.stderr)

    total_tests = int(totals["total"])
    failures = int(totals["failures"])
    errors = int(totals["errors"])
    skipped = int(totals["skipped"])
    total_time = float(totals["time"])

    archive_exists = os.path.isfile(effective_archive)
    passed_tests = (
        passed_override
        if passed_override is not None
        else max(0, total_tests - (failures + errors + skipped))
    )

    deviations: List[str] = []
    if not xml_sources_found:
        deviations.append(
            f"Unit test evidence missing: No JUnit test reports found in {os.path.relpath(effective_results_dir, repo_root)} or {os.path.relpath(effective_archive, repo_root)}."
        )
    elif (failures + errors) > 0:
        deviations.append(
            f"Unit test failures: {failures + errors} test(s) failed out of {total_tests} executed."
        )
    elif json_overall_failed:
        cause_suffix = f" ({'; '.join(non_junit_causes)})" if non_junit_causes else ""
        deviations.append(
            f"Committed test evidence reported overall_result='FAIL' despite 0 JUnit failures "
            f"({passed_tests}/{total_tests} unit tests passed) in {os.path.relpath(effective_archive, repo_root)}{cause_suffix}."
        )

    return {
        "available": xml_sources_found,
        "total_tests": total_tests,
        "passed_tests": passed_tests,
        "failed_tests": failures + errors,
        "skipped_tests": skipped,
        "execution_time_sec": round(total_time, 2),
        "failed_cases": failed_cases,
        "archive_path": os.path.relpath(effective_archive, repo_root),
        "archive_exists": archive_exists,
        "evidence_commit": evidence_commit,
        "evidence_timestamp": evidence_timestamp,
        "evidence_overall_result": evidence_overall_result,
        "deviations": deviations,
    }


def collect_coverage_summary(
    repo_root: str,
    min_req_tst_coverage: Optional[float] = None,
    min_tst_code_coverage: Optional[float] = None,
    min_bidirectional_coverage: Optional[float] = None,
    max_code_without_spec: Optional[int] = None,
) -> Dict[str, Any]:
    """
    Invokes or imports verify_requirement_governance.py to extract coverage JSON.
    """
    report: Dict[str, Any] = {}
    gate_ok = True
    diag: List[str] = []

    invoked_directly = False
    if calculate_traceability_coverage is not None and verify_coverage_thresholds is not None:
        try:
            report = calculate_traceability_coverage(repo_root=repo_root)
            gate_ok, diag = verify_coverage_thresholds(
                report,
                min_req_tst_coverage=min_req_tst_coverage,
                min_tst_code_coverage=min_tst_code_coverage,
                max_code_without_spec=max_code_without_spec,
                min_bidirectional_coverage=min_bidirectional_coverage,
            )
            invoked_directly = True
        except Exception:
            invoked_directly = False

    if not invoked_directly:
        try:
            cmd = [
                sys.executable,
                os.path.join(repo_root, "tools", "verify_requirement_governance.py"),
                "--coverage-json",
            ]
            if min_req_tst_coverage is not None:
                cmd.extend(["--min-req-tst-coverage", str(min_req_tst_coverage)])
            if min_tst_code_coverage is not None:
                cmd.extend(["--min-tst-code-coverage", str(min_tst_code_coverage)])
            if min_bidirectional_coverage is not None:
                cmd.extend(["--min-bidirectional-coverage", str(min_bidirectional_coverage)])
            if max_code_without_spec is not None:
                cmd.extend(["--max-code-without-spec", str(max_code_without_spec)])

            proc = subprocess.run(cmd, cwd=repo_root, capture_output=True, text=True, check=False)
            stdout_text = (proc.stdout or "").strip()
            if not stdout_text:
                stderr_msg = (proc.stderr or "").strip()
                raise RuntimeError(
                    f"Command exited with status {proc.returncode} and empty stdout"
                    + (f": {stderr_msg}" if stderr_msg else "")
                )
            report = json.loads(stdout_text)
            rc = getattr(proc, "returncode", 0)
            is_nonzero_int = isinstance(rc, int) and rc != 0
            gate_ok = report.get("gate_result", {}).get("passed", not is_nonzero_int)
            diag = report.get("gate_result", {}).get("diagnostics", [])
            if is_nonzero_int and gate_ok:
                gate_ok = False
        except Exception as sub_err:
            return {
                "available": False,
                "error": f"Failed to compute coverage report: {sub_err}",
                "deviations": [f"Traceability coverage calculation error: {sub_err}"],
            }

    deviations: List[str] = []
    if not gate_ok:
        for d in diag:
            if d.startswith(("FAIL:", "ERROR:")):
                deviations.append(f"Traceability threshold violation: {d}")
        if not deviations:
            detail = "; ".join(diag) if diag else "coverage gate returned failed status without diagnostics"
            deviations.append(f"Traceability threshold violation: {detail}")

    summary = report.get("summary", {})
    return {
        "available": True,
        "summary": summary,
        "categories": {
            "cat1": report.get("category_1_reqs_without_tst", {}),
            "cat2": report.get("category_2_tsts_without_code", {}),
            "cat3": report.get("category_3_code_tags_without_spec", {}),
            "cat4": report.get("category_4_tsts_not_cited_back", {}),
        },
        "gate_passed": gate_ok,
        "diagnostics": diag,
        "deviations": deviations,
    }


def collect_sys4_summary(repo_root: str, tag: str) -> Dict[str, Any]:
    """
    Optionally reads docs/releases/<dossier_tag>/system_integration_results.json as informational
    legacy simulator telemetry ONLY (non-blocking release gate per REQ-PRO-112 / ATT-8157).
    """
    _, dossier_tag, _ = normalize_release_tag(tag, repo_root=repo_root)
    sys4_rel_path = os.path.join("docs", "releases", dossier_tag, "system_integration_results.json")
    sys4_path = os.path.join(repo_root, sys4_rel_path)

    if not os.path.isfile(sys4_path):
        return {
            "available": False,
            "blocking": False,
            "path": sys4_rel_path,
            "deviations": [],
            "note": (
                "No legacy system_integration_results.json present (not required: "
                "simulator self-tests are non-gating per REQ-PRO-112; app integration "
                "is verified via INT-SWE-01..08 and AppSmokeAndroidTest)."
            ),
        }

    try:
        with open(sys4_path, "r", encoding="utf-8") as f:
            data = json.load(f)
    except Exception as e:
        return {
            "available": False,
            "blocking": False,
            "path": sys4_rel_path,
            "deviations": [],
            "note": f"Optional legacy simulator JSON unreadable ('{sys4_rel_path}': {e}); ignored as non-gating.",
        }

    overall_status = data.get("overall_status", "UNKNOWN")
    total_cases = data.get("total_test_cases", 0)
    passed_cases = data.get("passed_test_cases", 0)
    failed_cases = data.get("failed_test_cases", 0)
    test_results = data.get("test_results", {})
    timestamp = data.get("timestamp_utc") or data.get("timestamp", "UNKNOWN")
    git_commit = data.get("git_commit", "UNKNOWN")
    executes_android_app = bool(data.get("executes_android_app", False))

    if executes_android_app:
        note = (
            "Real APK SYS.4 system interface integration verification (SYS-INT-001..006) "
            "executed on emulator via SystemInterfaceIntegrationAndroidTest (REQ-PRO-140)."
        )
    else:
        note = (
            "Legacy pure-Python simulator output (informational/non-gating only; "
            "does not verify Android APK execution per REQ-PRO-112)."
        )

    return {
        "available": True,
        "blocking": False,
        "executes_android_app": executes_android_app,
        "path": sys4_rel_path,
        "overall_status": overall_status,
        "total_cases": total_cases,
        "passed_cases": passed_cases,
        "failed_cases": failed_cases,
        "timestamp": timestamp,
        "git_commit": git_commit,
        "target_device": data.get("target_device"),
        "logcat_clean": data.get("logcat_clean"),
        "test_results": test_results,
        "deviations": [],
        "note": note,
    }


def collect_sys5_summary(repo_root: str, tag: str) -> Dict[str, Any]:
    """
    Parses docs/releases/<dossier_tag>/sys_verification_record.md (ASPICE SYS.5).
    """
    _, dossier_tag, _ = normalize_release_tag(tag, repo_root=repo_root)
    sys5_rel_path = os.path.join("docs", "releases", dossier_tag, "sys_verification_record.md")
    sys5_path = os.path.join(repo_root, sys5_rel_path)

    if not os.path.isfile(sys5_path):
        return {
            "available": False,
            "path": sys5_rel_path,
            "deviations": [
                f"SYS.5 evidence missing: '{sys5_rel_path}' does not exist (mandatory gate per REQ-PRO-072)."
            ],
        }

    try:
        with open(sys5_path, "r", encoding="utf-8") as f:
            content = f.read()
    except Exception as e:
        return {
            "available": False,
            "path": sys5_rel_path,
            "deviations": [f"SYS.5 evidence read error: Could not read '{sys5_rel_path}': {e}"],
        }

    deviations: List[str] = []

    # 1. Parse Overall Verdict
    verdict_match = re.search(r"\*\*Overall Verdict\*\*:\s*(\*\*\[.*?\]\*\*|\*\*.*?\*\*|\[.*?\]|[A-Z]+)", content)
    overall_verdict = "UNKNOWN"
    if verdict_match:
        raw_verdict = verdict_match.group(1).replace("*", "").strip()
        overall_verdict = raw_verdict

    if overall_verdict != "PASS":
        if "[ PASS / REVISION / FAIL ]" in content or "REVISION" in overall_verdict:
            deviations.append(
                f"SYS.5 overall verdict unapproved: Found '{overall_verdict}' in {sys5_rel_path} (must be 'PASS')."
            )
        else:
            deviations.append(
                f"SYS.5 overall verdict not PASS: Found '{overall_verdict}' in {sys5_rel_path}."
            )

    # 2. Parse Verification Test Results Matrix (SYS-VRF-001..008)
    cases_found: Dict[str, str] = {}
    for line in content.splitlines():
        line = line.strip()
        if line.startswith("|") and "`SYS-VRF-" in line:
            parts = [p.strip() for p in line.split("|")]
            # Table format: | Test ID | Title | Traced Requirements | Environment | Result | Notes |
            if len(parts) >= 6:
                id_match = re.search(r"`(SYS-VRF-\d+)`", parts[1])
                if id_match:
                    case_id = id_match.group(1)
                    raw_res = parts[5].replace("*", "").strip()
                    cases_found[case_id] = raw_res

    expected_cases = [f"SYS-VRF-00{i}" for i in range(1, 9)]
    for ec in expected_cases:
        if ec not in cases_found:
            deviations.append(f"SYS.5 test case missing: '{ec}' not found in verification matrix.")
        else:
            res = cases_found[ec]
            if res != "PASS":
                deviations.append(f"SYS.5 test case non-pass: '{ec}' has result '{res}' (expected PASS).")

    # 3. Check Formal Sign-Off (both distinct roles with valid signer + YYYY-MM-DD date)
    has_signoff = False
    sve_lines = [
        l for l in content.splitlines()
        if re.search(r"\*\*[^*]*System Verification Engineer[^*]*\*\*:", l, re.IGNORECASE)
    ]
    gk_lines = [
        l for l in content.splitlines()
        if re.search(r"\*\*[^*]*Quality Gatekeeper[^*]*\*\*:", l, re.IGNORECASE)
    ]
    if sve_lines and gk_lines:
        sve_signed = all(_is_signed_authorization_line(l) for l in sve_lines)
        gk_signed = all(_is_signed_authorization_line(l) for l in gk_lines)
        if not (sve_signed and gk_signed):
            deviations.append(
                "SYS.5 formal sign-off incomplete: Protocol contains blank, template, or awaiting/pending signature/date placeholders."
            )
        else:
            has_signoff = True
    else:
        deviations.append("SYS.5 formal sign-off section missing or incomplete.")

    # 4. Check for Synthetic Placeholder Serials (REQ-PRO-098 / Finding K1)
    # Scan hardware log and matrix for synthetic placeholder serials
    hw_match = re.search(r"##\s*1\.\s*Hardware.*?(?=##\s*2\.|\Z)", content, re.DOTALL | re.IGNORECASE)
    matrix_match = re.search(r"##\s*2\.\s*Verification.*?(?=##\s*3\.|\Z)", content, re.DOTALL | re.IGNORECASE)
    active_scope = ""
    if hw_match:
        active_scope += hw_match.group(0)
    if matrix_match:
        active_scope += matrix_match.group(0)
    if not active_scope:
        active_scope = content

    placeholder_matches = re.findall(r"\b[A-Za-z0-9_-]*REF-[A-Za-z0-9_-]+\b", active_scope)
    if placeholder_matches:
        unique_placeholders = sorted(set(placeholder_matches))
        deviations.append(
            f"SYS.5 contains synthetic placeholder serial numbers ({', '.join(unique_placeholders)}): "
            f"Real reference hardware evidence required (Finding K1 / REQ-PRO-098)."
        )

    # 5. Check Human PO Physical Field Attestation (REQ-PRO-098 / Finding K1)
    has_po_attestation = False
    po_lines = [
        l for l in content.splitlines()
        if re.search(r"(Product\s+Owner|PO\s+Attestation)", l, re.IGNORECASE)
    ]
    if po_lines:
        has_po_pending = any(
            re.search(r"(\[AWAITING|\[PENDING|______)", l, re.IGNORECASE)
            for l in po_lines
        ) or "[AWAITING PO SIGN-OFF]" in content
        if has_po_pending:
            deviations.append(
                "SYS.5 human PO attestation pending: Field verification requires authentic Product Owner sign-off "
                "and reference device serial (Finding K1 / REQ-PRO-098)."
            )
        else:
            has_po_attestation = True
    else:
        deviations.append(
            "SYS.5 human PO attestation section missing: Physical field verification requires authentic Product Owner sign-off "
            "and reference device serial (Finding K1 / REQ-PRO-098)."
        )

    return {
        "available": True,
        "path": sys5_rel_path,
        "overall_verdict": overall_verdict,
        "cases_found": cases_found,
        "has_signoff": has_signoff,
        "has_po_attestation": has_po_attestation,
        "deviations": deviations,
    }


def compile_deviations(
    unit_summary: Dict[str, Any],
    coverage_summary: Dict[str, Any],
    sys4_summary: Dict[str, Any],
    sys5_summary: Dict[str, Any],
) -> Tuple[List[str], str]:
    """
    Compiles all open deviations requiring human approval across the 4 verification domains.
    Returns (deviations_list, overall_release_status).
    """
    all_deviations: List[str] = []
    all_deviations.extend(unit_summary.get("deviations", []))
    all_deviations.extend(coverage_summary.get("deviations", []))
    all_deviations.extend(sys4_summary.get("deviations", []))
    all_deviations.extend(sys5_summary.get("deviations", []))

    if not all_deviations:
        status = "PASS (READY FOR RELEASE)"
    else:
        status = "BLOCKED / REQUIRES HUMAN APPROVAL"

    return all_deviations, status


def render_markdown_summary(
    tag: str,
    commit_sha: str,
    unit_summary: Dict[str, Any],
    coverage_summary: Dict[str, Any],
    sys4_summary: Dict[str, Any],
    sys5_summary: Dict[str, Any],
    deviations: List[str],
    overall_status: str,
    dossier_tag: Optional[str] = None,
    version_code: Optional[str] = None,
) -> str:
    """
    Renders the consolidated Markdown verification summary document.
    """
    now_str = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M:%S UTC")
    raw_tag, inferred_dossier, inferred_code = normalize_release_tag(tag)
    effective_dossier = dossier_tag or inferred_dossier
    effective_code = version_code if version_code is not None else inferred_code

    # Determine gate badges
    unit_gate = "PASS" if not unit_summary.get("deviations") and unit_summary.get("available") else "FAIL"
    cov_gate = "PASS" if not coverage_summary.get("deviations") and coverage_summary.get("available") else "FAIL"
    is_real_apk_sys4 = bool(sys4_summary.get("available") and sys4_summary.get("executes_android_app"))
    if is_real_apk_sys4:
        sys4_gate = "PASS — APK SYS.4" if sys4_summary.get("overall_status") == "PASS" else "FAIL — APK SYS.4"
        sys4_dim_label = "**System Interface Integration (SYS.4)**"
        sys4_std_label = "ASPICE SYS.4 BP1–BP5"
        sys4_metric_label = (
            f"{sys4_summary.get('passed_cases', 0)}/{sys4_summary.get('total_cases', 0)} "
            "real APK interface checks (emulator)"
        )
    elif sys4_summary.get("available"):
        sys4_gate = "INFO / SIMULATOR-ONLY"
        sys4_dim_label = "**Legacy Simulator Record (Non-Gating)**"
        sys4_std_label = "Developer Simulators (Informational)"
        sys4_metric_label = (
            f"{sys4_summary.get('passed_cases', 0)}/{sys4_summary.get('total_cases', 0)} "
            "simulator checks (non-gating)"
        )
    else:
        sys4_gate = "INFO / NON-GATING"
        sys4_dim_label = "**Legacy Simulator Record (Non-Gating)**"
        sys4_std_label = "Developer Simulators (Informational)"
        sys4_metric_label = "App integration via INT-SWE-01..08 & AppSmokeAndroidTest"
    sys5_gate = "PASS" if not sys5_summary.get("deviations") and sys5_summary.get("available") else "FAIL"

    # Coverage stats
    cov_stats = coverage_summary.get("summary", {})
    req_tst_pct = cov_stats.get("req_tst_coverage_pct", 0.0)
    tst_code_pct = cov_stats.get("tst_code_coverage_pct", 0.0)
    bidi_pct = cov_stats.get("bidirectional_coverage_pct", 0.0)

    lines = [
        f"# Release Verification Summary: Release {raw_tag} (ASPICE SWE.6 BP5, SUP.8)",
        "",
        f"**Release Tag**: `{raw_tag}`  ",
    ]
    if effective_code:
        lines.append(f"**Version Code**: `{effective_code}`  ")
    lines.extend([
        f"**Release Dossier**: `docs/releases/{effective_dossier}/`  ",
        f"**Baseline Commit**: `{commit_sha}`  ",
        f"**Generation Timestamp**: `{now_str}`  ",
        f"**Overall Verification Status**: **{overall_status}**  ",
        "",
        "---",
        "",
        "## 1. Executive Verification Dashboard & Gating Matrix",
        "",
        "In accordance with **ASPICE SWE.6 BP5** (Work Product Verification), **SUP.8** (Configuration & Release Management), and **REQ-PRO-074**, release qualification requires recorded, verifiable evidence across unit, traceability, and system verification domains prior to candidate tagging and Google Play Store distribution.",
        "",
        "| Verification Dimension | Governed Standard | Evidence Artifact / Source | Status / Metric | Gating Verdict |",
        "| :--- | :--- | :--- | :--- | :--- |",
        f"| **Unit & Regression Tests** | ASPICE SWE.6 BP3, BP4 | `{unit_summary.get('archive_path', 'build-evidence/junit-test-results-' + raw_tag + '.zip')}` | {unit_summary.get('passed_tests', 0)}/{unit_summary.get('total_tests', 0)} passed ({unit_summary.get('failed_tests', 0)} failed) | [ {unit_gate} ] |",
        f"| **Traceability Coverage** | ASPICE SWE.1, SWE.6 | `tools/verify_requirement_governance.py` | REQ-TST: {req_tst_pct:.1f}%, TST-Code: {tst_code_pct:.1f}% | [ {cov_gate} ] |",
        f"| {sys4_dim_label} | {sys4_std_label} | `{sys4_summary.get('path') if sys4_summary.get('available') else 'N/A (Not Required)'}` | {sys4_metric_label} | [ {sys4_gate} ] |",
        f"| **System Protocol (SYS.5)** | ASPICE SYS.5 BP5, BP6 | `{sys5_summary.get('path', 'docs/releases/' + effective_dossier + '/sys_verification_record.md')}` | Verdict: {sys5_summary.get('overall_verdict', 'UNKNOWN')}, Sign-off: {'Signed' if (sys5_summary.get('has_signoff') and sys5_summary.get('has_po_attestation')) else 'Incomplete'} | [ {sys5_gate} ] |",
        "",
        "---",
        "",
        "## 2. Unit & Regression Testing Evidence (SWE.6 BP3, BP4 / ATT-6137)",
        "",
    ])

    if unit_summary.get("available"):
        arc_path = str(unit_summary.get("archive_path") or "")
        lines.extend([
            f"* **Total Tests Executed**: `{unit_summary.get('total_tests', 0)}`",
            f"* **Passed**: `{unit_summary.get('passed_tests', 0)}`",
            f"* **Failed / Errors**: `{unit_summary.get('failed_tests', 0)}`",
            f"* **Skipped**: `{unit_summary.get('skipped_tests', 0)}`",
            f"* **Execution Duration**: `{unit_summary.get('execution_time_sec', 0.0)} s`",
        ])
        if arc_path.endswith(".json"):
            lines.append(
                f"* **Committed Test Evidence**: [`{arc_path}`](../../../{arc_path})"
            )
            if unit_summary.get("evidence_commit"):
                lines.append(f"* **Evidence Baseline Commit**: `{unit_summary['evidence_commit']}`")
            if unit_summary.get("evidence_timestamp"):
                lines.append(f"* **Evidence Timestamp**: `{unit_summary['evidence_timestamp']}`")
            if unit_summary.get("evidence_overall_result"):
                lines.append(f"* **Recorded Evidence Result**: `{unit_summary['evidence_overall_result']}`")
        else:
            lines.append(
                f"* **Versioned JUnit Archive**: [`{arc_path}`](../../../{arc_path}) (Archived per ATT-6137)"
            )
        if unit_summary.get("failed_cases"):
            lines.extend(["", "### Failed Test Cases:"])
            for fc in unit_summary["failed_cases"]:
                lines.append(f"* `{fc['classname']}.{fc['name']}`: {fc['message']}")
    else:
        lines.append(f"> [!WARNING]\n> **Missing Evidence**: Unit test execution reports were not found in expected directory or archive.")

    lines.extend([
        "",
        "---",
        "",
        "## 3. Bidirectional Requirement & Test Traceability Matrix (SWE.1, SWE.6 / ATT-6122)",
        "",
    ])

    if coverage_summary.get("available"):
        lines.extend([
            "| Category | Traceability Dimension | Covered / Total | Coverage % | Status |",
            "| :--- | :--- | :--- | :--- | :--- |",
            f"| **Category 1** | REQs citing at least one TST in living docs | {cov_stats.get('reqs_with_tst', 0)} / {cov_stats.get('total_reqs', 0)} | {req_tst_pct:.2f}% | {'PASS' if req_tst_pct >= 40.0 else 'DEFICIT'} |",
            f"| **Category 2** | TSTs backed by executable test code | {cov_stats.get('tsts_with_code', 0)} / {cov_stats.get('total_tsts', 0)} | {tst_code_pct:.2f}% | {'PASS' if tst_code_pct >= 50.0 else 'DEFICIT'} |",
            f"| **Category 3** | Code test tags matching living doc specification | {cov_stats.get('code_tags_with_spec', 0)} / {cov_stats.get('total_code_tsts', 0)} | {cov_stats.get('code_spec_match_pct', 0.0):.2f}% | {'PASS' if cov_stats.get('code_tags_without_spec', 0) == 0 else 'DEFICIT'} |",
            f"| **Category 4** | Bidirectional citations (TST cited back by REQ) | {cov_stats.get('tsts_cited_back', 0)} / {cov_stats.get('total_tsts', 0)} | {bidi_pct:.2f}% | {'PASS' if bidi_pct >= 30.0 else 'DEFICIT'} |",
            "",
            f"* **Gate Diagnostics**: {'; '.join(coverage_summary.get('diagnostics', ['OK']))}",
        ])
    else:
        lines.append(f"> [!WARNING]\n> Traceability coverage could not be evaluated: {coverage_summary.get('error')}")

    if is_real_apk_sys4:
        lines.extend([
            "",
            "---",
            "",
            "## 4. System Interface Integration Verification Record (ASPICE SYS.4, REQ-PRO-140)",
            "",
            "> [!NOTE]",
            f"> **Real APK SYS.4 Evidence**: {sys4_summary.get('note', 'Executed on real debug APK via AndroidJUnit4 instrumentation.')}",
            "",
            f"* **Artifact**: [`{sys4_summary['path']}`](../../../{sys4_summary['path']})",
            f"* **Execution Timestamp**: `{sys4_summary.get('timestamp')}`",
            f"* **Baseline Commit**: `{sys4_summary.get('git_commit')}`",
        ])
        target_dev = sys4_summary.get("target_device") or {}
        if isinstance(target_dev, dict) and target_dev:
            dev_desc = (
                f"{target_dev.get('serial', 'unknown')} "
                f"(model={target_dev.get('model', 'unknown')}, "
                f"Android {target_dev.get('android_version', 'unknown')} / API {target_dev.get('api_level', 'unknown')})"
            )
            lines.append(f"* **Target Emulator**: `{dev_desc}`")
        if sys4_summary.get("logcat_clean") is not None:
            lines.append(f"* **Logcat Clean**: `{sys4_summary.get('logcat_clean')}`")
        lines.extend([
            f"* **Recorded SYS.4 Status**: **{sys4_summary.get('overall_status')}** ({sys4_summary.get('passed_cases')}/{sys4_summary.get('total_cases')} APK interface measures)",
            "",
            "| Measure ID | Interface | Description | Result |",
            "| :--- | :--- | :--- | :--- |",
        ])
        for cid, cres in sorted(sys4_summary.get("test_results", {}).items()):
            verdict = "PASS" if cres.get("passed") else "FAIL"
            sys_if = cres.get("sys_if", "N/A")
            lines.append(f"| `{cid}` | `{sys_if}` | {cres.get('name', '')} | [ {verdict} ] |")
    else:
        lines.extend([
            "",
            "---",
            "",
            "## 4. Legacy Simulator Self-Test Record (Informational / Non-Gating, REQ-PRO-112)",
            "",
        ])

        if sys4_summary.get("available"):
            lines.extend([
                "> [!NOTE]",
                "> **Informational Simulator Artifact Only**: This legacy artifact reflects pure-Python simulator checks only (zero Android APK/emulator execution) and is **not** an ASPICE SYS.4 release gate.",
                "",
                f"* **Artifact**: [`{sys4_summary['path']}`](../../../{sys4_summary['path']})",
                f"* **Execution Timestamp**: `{sys4_summary.get('timestamp')}`",
                f"* **Baseline Commit**: `{sys4_summary.get('git_commit')}`",
                f"* **Recorded Simulator Status**: **{sys4_summary.get('overall_status')}** ({sys4_summary.get('passed_cases')}/{sys4_summary.get('total_cases')} simulator checks; non-gating)",
                "",
                "| Check ID | Description / Simulator Scope | Recorded Simulator Result |",
                "| :--- | :--- | :--- |",
            ])
            for cid, cres in sorted(sys4_summary.get("test_results", {}).items()):
                verdict = "SIMULATOR PASS" if cres.get("passed") else "SIMULATOR FAIL"
                lines.append(f"| `{cid}` | {cres.get('name', '')} | [ {verdict} ] |")
        else:
            lines.append(
                f"> [!NOTE]\n> **No Simulator Artifact Required**: Developer sensor simulator self-tests (`device_testing/run_simulator_self_tests.py`) are non-gating developer tools. Software integration is verified via `INT-SWE-01..08` (`./gradlew :app:testDebugUnitTest`) and CI `AppSmokeAndroidTest`, while physical sensor/RF integration is gated by hardware-in-the-loop SYS.5 in Section 5."
            )

    lines.extend([
        "",
        "---",
        "",
        "## 5. System Verification Protocol Sign-Off Summary (SYS.5 / ATT-6167)",
        "",
    ])

    if sys5_summary.get("available"):
        lines.extend([
            f"* **Artifact**: [`{sys5_summary['path']}`](../../../{sys5_summary['path']})",
            f"* **Recorded Verdict**: **{sys5_summary.get('overall_verdict')}**",
            f"* **Formal QA Sign-Off**: **{'Verified / Complete' if sys5_summary.get('has_signoff') else 'INCOMPLETE / MISSING'}**",
            f"* **Human PO Attestation**: **{'Verified / Complete' if sys5_summary.get('has_po_attestation') else 'PENDING / MISSING'}**",
            "",
            "| Protocol Test ID | Target Domain / Interface | Protocol Verdict |",
            "| :--- | :--- | :--- |",
        ])
        for cid, cres in sorted(sys5_summary.get("cases_found", {}).items()):
            lines.append(f"| `{cid}` | Formal On-Device Scenario | [ {cres} ] |")
    else:
        lines.append(f"> [!CAUTION]\n> **Missing Evidence**: `{sys5_summary.get('path')}` does not exist. SYS.5 on-device protocol sign-off is required before production release approval.")

    lines.extend([
        "",
        "---",
        "",
        "## 6. Deviations Requiring Human Approval",
        "",
    ])

    if not deviations:
        lines.extend([
            "> [!NOTE]",
            "> **Zero Open Deviations**: All unit/integration tests (`INT-SWE-01..08`), traceability coverage thresholds, and on-device protocol sign-offs (SYS.5) passed without deviations. Production release is approved for distribution.",
        ])
    else:
        lines.extend([
            "> [!CAUTION]",
            "> **RELEASE GATING ALERT**: The following open deviations were detected. Under **REQ-PRO-074** and **REQ-PRO-072**, production release tag creation and Google Play Store distribution are **BLOCKED** until all deviations are remediated or formally approved by the human Quality Gatekeeper.",
            "",
        ])
        for dev in deviations:
            lines.append(f"- [ ] **DEVIATION**: {dev}")

    lines.extend([
        "",
        "---",
        "",
        "## 7. Release Authorization & Audit Sign-Off",
        "",
        "* **Release Manager**: ___________________________ Date: ____________",
        "* **Quality Assurance Gatekeeper**: _______________ Date: ____________",
        "* **Process Owner (ASPICE Lead)**: ________________ Date: ____________",
        "",
    ])

    return "\n".join(lines)


def generate_release_verification_summary(
    tag: str,
    commit_sha: Optional[str] = None,
    out_path: Optional[str] = None,
    repo_root: Optional[str] = None,
    test_results_dir: Optional[str] = None,
    junit_archive: Optional[str] = None,
    min_req_tst_coverage: Optional[float] = None,
    min_tst_code_coverage: Optional[float] = None,
    min_bidirectional_coverage: Optional[float] = None,
    max_code_without_spec: Optional[int] = None,
) -> Tuple[str, bool]:
    """
    Main orchestration routine. Aggregates verification evidence, compiles
    deviations, renders markdown, and writes to disk.
    Returns (output_path, all_passed).
    """
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
    commit = commit_sha or get_git_commit(root)
    raw_tag, dossier_tag, version_code = normalize_release_tag(tag, repo_root=root)
    target_out = out_path or os.path.join(root, "docs", "releases", dossier_tag, "verification_summary.md")

    unit_summary = collect_unit_test_summary(
        root, raw_tag, results_dir=test_results_dir, archive_path=junit_archive, dossier_tag=dossier_tag
    )
    cov_summary = collect_coverage_summary(
        root,
        min_req_tst_coverage=min_req_tst_coverage,
        min_tst_code_coverage=min_tst_code_coverage,
        min_bidirectional_coverage=min_bidirectional_coverage,
        max_code_without_spec=max_code_without_spec,
    )
    sys4_summary = collect_sys4_summary(root, dossier_tag)
    sys5_summary = collect_sys5_summary(root, dossier_tag)

    deviations, overall_status = compile_deviations(
        unit_summary, cov_summary, sys4_summary, sys5_summary
    )

    md_content = render_markdown_summary(
        raw_tag,
        commit,
        unit_summary,
        cov_summary,
        sys4_summary,
        sys5_summary,
        deviations,
        overall_status,
        dossier_tag=dossier_tag,
        version_code=version_code,
    )

    os.makedirs(os.path.dirname(os.path.abspath(target_out)), exist_ok=True)
    with open(target_out, "w", encoding="utf-8") as f:
        f.write(md_content)

    print(f"Generated release verification summary: {target_out}")
    print(f"Overall Status: {overall_status} ({len(deviations)} open deviation(s))")

    return target_out, len(deviations) == 0


def _is_signed_authorization_line(line: str) -> bool:
    """Return True iff a formal sign-off line contains a concrete signer name and YYYY-MM-DD date."""
    if re.search(r"(\[AWAITING|\[PENDING|_{2,}|<[^>]+>|YYYY-MM-DD|\b(?:TBD|TODO)\b)", line, re.IGNORECASE):
        return False
    match = re.search(r"\*\*[^*]+\*\*:\s*(.+?)\s+Date:\s*(.+)$", line, re.IGNORECASE)
    if not match:
        return False
    signer = match.group(1).strip().strip("_*`[] ")
    signed_date = match.group(2).strip().strip("_*`[] ")
    if not signer or not re.search(r"[A-Za-z]", signer):
        return False
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", signed_date):
        return False
    return True


def _extract_deviation_items(text: str) -> Tuple[List[str], List[str]]:
    """Extract normalized unchecked and checked DEVIATION messages from summary markdown."""
    unchecked = [
        " ".join(m.split())
        for m in re.findall(r"^- \[ \]\s*\*\*DEVIATION\*\*:\s*(.+)$", text, re.MULTILINE)
    ]
    checked = [
        " ".join(m.split())
        for m in re.findall(r"^- \[[xX]\]\s*\*\*DEVIATION\*\*:\s*(.+)$", text, re.MULTILINE)
    ]
    return unchecked, checked


def _verify_commit_binding(
    repo_root: str,
    recorded_commit: str,
    expected_commit: str,
    allow_docs_only_ancestor: bool = False,
) -> Tuple[bool, str]:
    """
    Validate >=7-char hex SHA match, or (when allow_docs_only_ancestor is True) verify
    recorded_commit is a Git ancestor of expected_commit with ONLY docs/releases/ changes.
    """
    hex_pat = re.compile(r"^[0-9a-fA-F]{7,40}$")
    rec = recorded_commit.strip().lower()
    exp = expected_commit.strip().lower()
    if not hex_pat.fullmatch(rec) or not hex_pat.fullmatch(exp):
        return False, (
            f"invalid commit SHA format (requires >=7 hex chars): "
            f"recorded='{recorded_commit}', expected='{expected_commit}'"
        )

    if rec == exp or rec.startswith(exp) or exp.startswith(rec):
        return True, ""

    if not allow_docs_only_ancestor:
        return False, f"baseline commit '{recorded_commit}' does not match expected '{expected_commit}'"

    anc_proc = subprocess.run(
        ["git", "merge-base", "--is-ancestor", rec, exp],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
    )
    if anc_proc.returncode != 0:
        return False, f"baseline commit '{recorded_commit}' is not an ancestor of '{expected_commit}'"

    diff_proc = subprocess.run(
        ["git", "diff", "--name-only", rec, exp],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
    )
    if diff_proc.returncode != 0:
        return False, f"unable to inspect git diff between '{recorded_commit}' and '{expected_commit}'"

    changed = [line.strip().replace("\\", "/") for line in diff_proc.stdout.splitlines() if line.strip()]
    non_release = [p for p in changed if not p.startswith("docs/releases/")]
    if non_release:
        return False, (
            f"non-release-dossier changes exist between '{recorded_commit}' and '{expected_commit}': "
            f"{', '.join(non_release[:5])}"
        )
    return True, ""


def check_release_gate(
    repo_root: str,
    tag: str,
    summary_path: Optional[str] = None,
    expected_commit: Optional[str] = None,
    require_signed_deviations: bool = False,
    fresh_summary_path: Optional[str] = None,
) -> Tuple[bool, List[str]]:
    """
    Strictly verifies that docs/releases/<dossier_tag>/verification_summary.md exists
    and reports PASS (READY FOR RELEASE) with zero unapproved deviations, or carries
    explicit human-signed deviation approval (all deviations checked [x] and Section 7
    signed by QA Gatekeeper + second release approver). When require_signed_deviations
    is True, PASS summaries are rejected and committed ancestor sign-offs are accepted
    only if all changes since Baseline Commit are strictly under docs/releases/ and
    every deviation in fresh_summary_path (if supplied) is checked [x].
    Implements SWER-05 / REQ-PRO-074.
    """
    _, dossier_tag, _ = normalize_release_tag(tag, repo_root=repo_root)
    target_summary = summary_path or os.path.join(
        repo_root, "docs", "releases", dossier_tag, "verification_summary.md"
    )
    rel_path = os.path.relpath(target_summary, repo_root)

    if not os.path.isfile(target_summary):
        return False, [
            f"Release gate failed: '{rel_path}' does not exist (SWER-05 / REQ-PRO-074)."
        ]

    try:
        with open(target_summary, "r", encoding="utf-8") as f:
            content = f.read()
    except Exception as e:
        return False, [f"Release gate failed: Could not read '{rel_path}': {e}"]

    if not content.strip():
        return False, [f"Release gate failed: '{rel_path}' is empty."]

    if expected_commit:
        commit_match = re.search(r"\*\*Baseline Commit\*\*:\s*`([^`]+)`", content)
        if not commit_match:
            return False, [
                f"Release gate failed: '{rel_path}' is missing Baseline Commit metadata."
            ]
        recorded_commit = commit_match.group(1).strip()
        commit_ok, commit_err = _verify_commit_binding(
            repo_root=repo_root,
            recorded_commit=recorded_commit,
            expected_commit=expected_commit,
            allow_docs_only_ancestor=require_signed_deviations,
        )
        if not commit_ok:
            return False, [f"Release gate failed: '{rel_path}' {commit_err}."]

    status_match = re.search(r"\*\*Overall Verification Status\*\*:\s*\*\*([^*]+)\*\*", content)
    if not status_match:
        return False, [
            f"Release gate failed: '{rel_path}' is missing Overall Verification Status."
        ]

    overall_status = status_match.group(1).strip()
    unchecked_devs, checked_devs = _extract_deviation_items(content)

    if overall_status == "PASS (READY FOR RELEASE)":
        if require_signed_deviations:
            return False, [
                f"Release gate failed: '{rel_path}' reports PASS, but --require-signed-deviations "
                f"rejects stale/non-deviation PASS summaries after a failed release-commit check."
            ]
        if unchecked_devs:
            return False, [
                f"Release gate failed: '{rel_path}' reports PASS (READY FOR RELEASE) "
                f"but contains {len(unchecked_devs)} unapproved deviation(s)."
            ]
        return True, [f"Release gate passed: '{rel_path}' reports PASS (READY FOR RELEASE)."]

    unapproved_fresh: List[str] = []
    if fresh_summary_path is not None:
        if not os.path.isfile(fresh_summary_path):
            return False, [
                f"Release gate failed: fresh summary '{fresh_summary_path}' does not exist."
            ]
        try:
            with open(fresh_summary_path, "r", encoding="utf-8") as ff:
                fresh_content = ff.read()
        except Exception as e:
            return False, [
                f"Release gate failed: Could not read fresh summary '{fresh_summary_path}': {e}"
            ]
        fresh_unchecked, fresh_checked = _extract_deviation_items(fresh_content)
        live_devs = fresh_unchecked + fresh_checked
        checked_set = set(checked_devs)
        unapproved_fresh = [d for d in live_devs if d not in checked_set]

    sec7_match = re.search(r"##\s*7\.\s*Release Authorization.*$", content, re.DOTALL | re.IGNORECASE)
    signed_roles: List[str] = []
    if sec7_match:
        for line in sec7_match.group(0).splitlines():
            for role in ("Release Manager", "Quality Assurance Gatekeeper", "Process Owner"):
                if re.search(rf"\*\*[^*]*{re.escape(role)}[^*]*\*\*:", line, re.IGNORECASE) and _is_signed_authorization_line(line):
                    signed_roles.append(role)

    qa_signed = "Quality Assurance Gatekeeper" in signed_roles
    has_human_signoff = qa_signed and len(set(signed_roles)) >= 2

    if not unchecked_devs and checked_devs and has_human_signoff and not unapproved_fresh:
        return True, [
            f"Release gate passed via explicit human-signed deviation approval "
            f"({len(checked_devs)} approved deviation(s), signed by {', '.join(sorted(set(signed_roles)))}) in '{rel_path}'."
        ]

    reasons: List[str] = []
    if unchecked_devs:
        reasons.append(f"{len(unchecked_devs)} unapproved deviation(s)")
    elif not checked_devs:
        reasons.append("no human-approved deviation items")
    if unapproved_fresh:
        reasons.append(
            f"{len(unapproved_fresh)} fresh deviation(s) not covered by [x] approval ({'; '.join(unapproved_fresh[:2])})"
        )
    if not has_human_signoff:
        reasons.append(
            "missing Section 7 human authorization sign-off (Quality Assurance Gatekeeper + second approver required)"
        )
    return False, [
        f"Release gate failed: '{rel_path}' status is '{overall_status}' ({'; '.join(reasons)})."
    ]


def parse_args(argv: Optional[List[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Generate release verification summary per release tag (ASPICE SWE.6 BP5 / REQ-PRO-074)."
    )
    parser.add_argument(
        "--tag",
        type=str,
        required=True,
        help="Release tag name (e.g. V5.0.0 or V5.0.0__2026111201).",
    )
    parser.add_argument(
        "--commit",
        type=str,
        default=None,
        help="Git commit SHA baseline (defaults to HEAD).",
    )
    parser.add_argument(
        "--out",
        type=str,
        default=None,
        help="Output Markdown file path (defaults to docs/releases/<tag>/verification_summary.md).",
    )
    parser.add_argument(
        "--repo-root",
        type=str,
        default=None,
        help="Repository root path (defaults to repository root containing tools/).",
    )
    parser.add_argument(
        "--test-results-dir",
        type=str,
        default=None,
        help="Path to JUnit XML test results directory (defaults to app/build/test-results/testDebugUnitTest).",
    )
    parser.add_argument(
        "--junit-archive",
        type=str,
        default=None,
        help="Path to versioned JUnit test results zip archive.",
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
        "--min-bidirectional-coverage",
        type=float,
        default=None,
        help="Minimum required percentage of bidirectional citations (0-100).",
    )
    parser.add_argument(
        "--max-code-without-spec",
        type=int,
        default=None,
        help="Maximum allowed count of code tags without specification in living docs.",
    )
    parser.add_argument(
        "--fail-on-deviations",
        action="store_true",
        help="Exit with non-zero status code if any deviations are detected.",
    )
    parser.add_argument(
        "--check-release-gate",
        action="store_true",
        help="Read-only release gate check: fail unless verification_summary.md exists and is PASS (or has explicit human-signed deviations).",
    )
    parser.add_argument(
        "--require-signed-deviations",
        action="store_true",
        help="With --check-release-gate, reject PASS summaries and require explicit human-signed deviation approval.",
    )
    parser.add_argument(
        "--fresh-summary",
        type=str,
        default=None,
        help="With --check-release-gate, verify every live deviation in this fresh summary is checked [x] in the committed summary.",
    )
    return parser.parse_args(argv)


def main(argv: Optional[List[str]] = None) -> int:
    args = parse_args(argv)
    if args.check_release_gate:
        root = args.repo_root or os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        ok, messages = check_release_gate(
            repo_root=root,
            tag=args.tag,
            summary_path=args.out,
            expected_commit=args.commit,
            require_signed_deviations=args.require_signed_deviations,
            fresh_summary_path=args.fresh_summary,
        )
        for msg in messages:
            print(msg, file=sys.stdout if ok else sys.stderr)
        return 0 if ok else 1

    _, passed = generate_release_verification_summary(
        tag=args.tag,
        commit_sha=args.commit,
        out_path=args.out,
        repo_root=args.repo_root,
        test_results_dir=args.test_results_dir,
        junit_archive=args.junit_archive,
        min_req_tst_coverage=args.min_req_tst_coverage,
        min_tst_code_coverage=args.min_tst_code_coverage,
        min_bidirectional_coverage=args.min_bidirectional_coverage,
        max_code_without_spec=args.max_code_without_spec,
    )
    if args.fail_on_deviations and not passed:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
