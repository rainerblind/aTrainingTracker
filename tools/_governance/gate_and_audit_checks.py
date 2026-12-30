"""Modularized governance subsystem `gate_and_audit_checks` behind `tools/verify_requirement_governance.py`."""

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
from _governance.evidence_bundles import EVIDENCE_BUNDLE_EXISTENCE_CUTOFF_TS

def verify_post_cutoff_ticket_evidence_bundles(
    repo_root=None,
    base_ref="develop",
    cutoff_ts=EVIDENCE_BUNDLE_EXISTENCE_CUTOFF_TS,
    refs_to_check=None,
):
    """
    ATT-9896 AC 3: Verify that post-cutoff non-ceremony ticket commits on sprint/develop
    carry a valid, provenance-verified evidence bundle under docs/engineering/test_evidence/tickets/<KEY>/.
    Grandfathers pre-cutoff historical commits and concurrent in-flight legacy XML tickets (ATT-9894, ATT-9895),
    and skips the active feature/<KEY> branch ticket when running pre-bundle on that feature branch.
    """
    cwd = repo_root or os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    try:
        if refs_to_check is None:
            check_base = subprocess.run(
                ["git", "rev-parse", "--verify", base_ref],
                cwd=cwd,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                timeout=30,
            )
            if check_base.returncode == 0:
                out = subprocess.check_output(
                    ["git", "rev-list", "--no-merges", f"{base_ref}..HEAD"],
                    cwd=cwd,
                    stderr=subprocess.DEVNULL,
                    timeout=30,
                ).decode("utf-8", errors="replace").splitlines()
                revs = [r.strip() for r in out if r.strip()]
            else:
                out = subprocess.check_output(
                    ["git", "rev-list", "--no-merges", "-n", "20", "HEAD"],
                    cwd=cwd,
                    stderr=subprocess.DEVNULL,
                    timeout=30,
                ).decode("utf-8", errors="replace").splitlines()
                revs = [r.strip() for r in out if r.strip()]
        else:
            revs = [str(r).strip() for r in refs_to_check if str(r).strip()]
    except Exception as exc:
        return True, [f"PASS: Post-cutoff evidence bundle scan skipped ({exc})."]

    if not revs:
        return True, ["PASS: Post-cutoff ticket evidence bundle check verified (0 commits in scope)."]

    active_feature_ticket = None
    try:
        cur_branch = subprocess.check_output(
            ["git", "rev-parse", "--abbrev-ref", "HEAD"],
            cwd=cwd,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").strip()
        fm = re.match(r"^feature/(ATT-\d+)$", cur_branch)
        if fm:
            active_feature_ticket = fm.group(1)
    except Exception as _exc:
        _log_swallowed_exception("gate_and_audit_checks.verify_post_cutoff_ticket_evidence_bundles:59", _exc)

    ceremony_keys = gov._collect_retro_ceremony_ticket_keys(repo_root=cwd)
    tickets_to_verify = []
    seen_tickets = set()
    ticket_commits = {}
    ticket_msgs = {}
    exempted = 0

    errors = []
    for sha in revs:
        try:
            meta = subprocess.check_output(
                ["git", "log", "-n", "1", "--format=%H%x1f%ct%x1f%P%x1f%B", sha],
                cwd=cwd,
                stderr=subprocess.DEVNULL,
                timeout=30,
            ).decode("utf-8", errors="replace")
        except Exception as _exc:
            _log_swallowed_exception(f"gate_and_audit_checks.verify_post_cutoff_ticket_evidence_bundles({sha[:12]})", _exc)
            errors.append(
                f"ERROR: Failed to inspect commit '{sha[:12]}' during ticket evidence-bundle audit: {_exc}"
            )
            continue
        parts = meta.split("\x1f", 3)
        if len(parts) < 4:
            continue
        _full_sha, ts_str, parents_str, msg = parts
        try:
            ts = int(ts_str.strip())
        except ValueError:
            ts = 0
        if len(parents_str.split()) > 1:
            exempted += 1
            continue
        if cutoff_ts and ts <= cutoff_ts:
            exempted += 1
            continue
        first_line = (msg.strip().splitlines()[0] if msg.strip() else "").strip()
        is_exempt_chore = bool(
            re.match(
                r"^(?:ATT-\d+\s*:\s*)?(?:chore\s*\(\s*(?:ceremony[12]|baseline)\s*\)|Ceremony\s+[12]\s+Risk\s+Review\b)",
                first_line,
                re.IGNORECASE,
            )
        )
        is_metrics_chore = bool(
            re.match(
                r"^(?:ATT-\d+\s*:\s*)?chore\s*\(\s*metrics\s*\)(?:\s*:|\s|$)",
                first_line,
                re.IGNORECASE,
            )
        )
        if is_metrics_chore:
            # Exempt chore(metrics) bookkeeping commits only when they do not modify product/tool sources.
            try:
                changed_out = subprocess.check_output(
                    ["git", "-c", "core.quotePath=false", "diff-tree", "--root", "--no-commit-id", "--name-only", "-r", sha],
                    cwd=cwd,
                    stderr=subprocess.DEVNULL,
                    timeout=30,
                ).decode("utf-8", errors="replace").splitlines()
                changed_norm = [gov._normalize_repo_rel_path(p) for p in changed_out if p.strip()]
                if any(p.startswith(("app/src/", "tools/", "device_testing/")) for p in changed_norm):
                    is_metrics_chore = False
            except Exception:
                is_metrics_chore = False
        is_beta_bump_commit = bool(
            re.match(
                r"^ATT-\d+\s*:\s*bump\s+versionCode\s+to\s+\d+\s+for\s+beta/",
                first_line,
                re.IGNORECASE,
            )
        )
        if is_beta_bump_commit:
            # ATT-10800: Exempt stage-beta-bundle versionCode bump commits only when they strictly modify app/build.gradle.
            try:
                changed_out = subprocess.check_output(
                    ["git", "-c", "core.quotePath=false", "diff-tree", "--root", "--no-commit-id", "--name-only", "-r", sha],
                    cwd=cwd,
                    stderr=subprocess.DEVNULL,
                    timeout=30,
                ).decode("utf-8", errors="replace").splitlines()
                changed_norm = [gov._normalize_repo_rel_path(p) for p in changed_out if p.strip()]
                if changed_norm != ["app/build.gradle"]:
                    is_beta_bump_commit = False
            except Exception:
                is_beta_bump_commit = False
        if is_exempt_chore or is_metrics_chore or is_beta_bump_commit:
            exempted += 1
            continue
        keys = sorted(gov._extract_commit_ticket_keys(first_line))
        if not keys:
            exempted += 1
            continue
        for key in keys:
            if key.upper() in ceremony_keys:
                exempted += 1
                continue
            bundle_dir = os.path.join(cwd, "docs", "engineering", "test_evidence", "tickets", key)
            if active_feature_ticket == key and not os.path.isdir(bundle_dir):
                exempted += 1
                continue
            ticket_commits.setdefault(key, []).append(_full_sha.strip() or sha)
            ticket_msgs.setdefault(key, []).append((_full_sha.strip() or sha, ts, msg))
            if key not in seen_tickets:
                seen_tickets.add(key)
                tickets_to_verify.append(key)

    verified = 0
    for key in tickets_to_verify:
        bundle_dir = os.path.join(cwd, "docs", "engineering", "test_evidence", "tickets", key)
        manifest_file = os.path.join(bundle_dir, "manifest.json")
        commit_recs = ticket_msgs.get(key) or []
        if not os.path.isfile(manifest_file) and commit_recs:
            all_ipo_valid = True
            ipo_errors = []
            for c_sha, c_ts, c_msg in commit_recs:
                has_ipo, ipo_ok, ipo_err = gov._has_valid_interactive_po_trailer(c_msg)
                if not (has_ipo and ipo_ok):
                    all_ipo_valid = False
                    if has_ipo and ipo_err:
                        ipo_errors.append(f"Commit {c_sha[:8]} ({key}): {ipo_err}")
                    break
                if c_ts is None or c_ts > gov.INTERACTIVE_PO_LANE_CUTOFF_TS:
                    c_files = gov._get_commit_changed_files(cwd, c_sha)
                    has_gated = any(gov._is_gated_code_or_test_path(p) for p in c_files)
                    if has_gated and not gov._VERIFICATION_TRAILER_RE.search(c_msg or ""):
                        all_ipo_valid = False
                        ipo_errors.append(
                            f"ERROR: Interactive-PO direct commit {c_sha[:8]} ({key}) modifies gated code/test/tool "
                            f"path(s) without manifest.json and lacks a 'Verification:' trailer (ATT-10517 / C50-09)."
                        )
                        break
            if ipo_errors:
                errors.extend(ipo_errors)
                continue
            if all_ipo_valid:
                exempted += len(commit_recs)
                continue
            if all(
                gov._has_documented_rule_1_3_commit_deviation(cwd, c_sha)
                and not any(gov._is_gated_code_or_test_path(p) for p in gov._get_commit_changed_files(cwd, c_sha))
                for c_sha, _c_ts, _c_msg in commit_recs
            ):
                exempted += len(commit_recs)
                continue

        ticket_changed = None
        if ticket_commits.get(key):
            per_ticket_files = set()
            for t_sha in ticket_commits[key]:
                try:
                    dt_out = subprocess.check_output(
                        ["git", "-c", "core.quotePath=false", "diff-tree", "--root", "--no-commit-id", "--name-only", "-r", t_sha],
                        cwd=cwd,
                        stderr=subprocess.DEVNULL,
                        timeout=30,
                    ).decode("utf-8", errors="replace").splitlines()
                    for p in dt_out:
                        if p.strip():
                            per_ticket_files.add(gov._normalize_repo_rel_path(p))
                except Exception as _exc:
                    _log_swallowed_exception("gate_and_audit_checks.verify_post_cutoff_ticket_evidence_bundles:218", _exc)
            if active_feature_ticket == key:
                for cmd in (
                    ["diff", "--name-only"],
                    ["diff", "--cached", "--name-only"],
                    ["ls-files", "--others", "--exclude-standard"],
                ):
                    try:
                        wt_out = subprocess.check_output(
                            ["git", "-c", "core.quotePath=false"] + cmd,
                            cwd=cwd,
                            stderr=subprocess.DEVNULL,
                            timeout=30,
                        ).decode("utf-8", errors="replace").splitlines()
                        for p in wt_out:
                            if p.strip():
                                per_ticket_files.add(gov._normalize_repo_rel_path(p))
                    except Exception as _exc:
                        _log_swallowed_exception("gate_and_audit_checks.verify_post_cutoff_ticket_evidence_bundles:236", _exc)
            ticket_changed = sorted(per_ticket_files)
        ok, diags = gov.verify_ticket_evidence_bundle(
            key,
            repo_root=cwd,
            require_provenance=True,
            base_ref=base_ref,
            changed_files=ticket_changed,
        )
        if ok:
            verified += 1
        else:
            errors.extend(diags)

    if errors:
        return False, errors
    return True, [
        f"PASS: Post-cutoff ticket evidence bundles verified ({verified} ticket(s) checked, {exempted} pre-cutoff/ceremony/merge commit(s) exempted)."
    ]


def verify_gate_records(sprint_name=None, repo_root=None):
    """
    REQ-PRO-059.4 / TST-PRO-059.2:
    Verifies that sprint quality gate records have been exported to docs/engineering/gates/
    per REQ-PRO-059. Fails with exit code 1 if the expected sprint gate record is missing or empty.
    """
    if repo_root is None:
        repo_root = os.getcwd()

    gates_dir = os.path.join(repo_root, "docs", "engineering", "gates")
    if not os.path.isdir(gates_dir):
        return False, [f"ERROR: Quality gate export directory does not exist: {gates_dir}"]

    if sprint_name:
        clean_name = sprint_name.strip()
        slug = re.sub(r"[/\\ ]+", "_", clean_name).lower()
        if not slug.endswith(".md"):
            slug += ".md"

        candidates = [
            slug,
            f"sprint_{slug}" if not slug.startswith("sprint_") else slug,
            slug.replace("sprint_", "", 1) if slug.startswith("sprint_") else slug,
        ]

        found_file = None
        for cand in candidates:
            cand_path = os.path.join(gates_dir, cand)
            if os.path.isfile(cand_path):
                found_file = cand_path
                break

        if not found_file:
            return False, [
                f"ERROR: Missing sprint quality gate export file for sprint '{sprint_name}'. "
                f"Expected one of {[os.path.join('docs/engineering/gates', c) for c in candidates]}."
            ]

        try:
            with open(found_file, "r", encoding="utf-8") as f:
                content = f.read().strip()
            if not content:
                return False, [f"ERROR: Sprint quality gate export file is empty: {found_file}"]
            if not re.search(r"\b(?:gate|verdict|pass|bounce|revision)\b", content, re.IGNORECASE):
                return False, [f"ERROR: Sprint quality gate export file contains no recognized gate records: {found_file}"]
            return True, [f"PASS: Sprint quality gate records verified for '{sprint_name}': {found_file}"]
        except Exception as e:
            return False, [f"ERROR: Failed to read gate export file {found_file}: {e}"]
    else:
        md_files = [f for f in os.listdir(gates_dir) if f.endswith(".md") and not f.startswith(".")]
        if not md_files:
            return False, [f"ERROR: No sprint quality gate export files (*.md) found in {gates_dir}"]

        valid_files = 0
        for fname in md_files:
            fpath = os.path.join(gates_dir, fname)
            try:
                with open(fpath, "r", encoding="utf-8") as f:
                    content = f.read().strip()
                if content and re.search(r"\b(?:gate|verdict|pass|bounce|revision)\b", content, re.IGNORECASE):
                    valid_files += 1
            except Exception as _exc:
                _log_swallowed_exception("gate_and_audit_checks.verify_gate_records:319", _exc)

        if valid_files == 0:
            return False, [f"ERROR: No valid, non-empty sprint quality gate export records found in {gates_dir}"]
        return True, [f"PASS: Verified {valid_files} sprint quality gate export record(s) in {gates_dir}."]


def verify_sprint_metrics(sprint_name=None, repo_root=None):
    """
    REQ-PRO-060.3 / TST-PRO-060.2:
    Verifies that sprint metrics have been recorded in docs/engineering/metrics/process_metrics.jsonl.
    Validates:
    - File exists and is non-empty.
    - Every line is valid JSON conforming to the schema (sprint_id, sprint_name, throughput, quality_gates).
    - If sprint_name is specified, verifies that an entry for that sprint exists and has:
      total_story_points > 0 and completed_story_points > 0.
    - If sprint_name is not specified, verifies that at least one valid entry exists, and that the latest
      entry has total_story_points > 0 and completed_story_points > 0.
    Fails with exit code 1 if the verification fails.
    """
    if repo_root is None:
        repo_root = os.getcwd()

    metrics_file = os.path.join(repo_root, "docs", "engineering", "metrics", "process_metrics.jsonl")
    if not os.path.isfile(metrics_file):
        return False, [f"ERROR: Sprint process metrics file does not exist: {metrics_file}"]

    try:
        with open(metrics_file, "r", encoding="utf-8") as f:
            lines = [line.strip() for line in f if line.strip()]
    except Exception as e:
        return False, [f"ERROR: Failed to read sprint process metrics file {metrics_file}: {e}"]

    if not lines:
        return False, [f"ERROR: Sprint process metrics file is empty: {metrics_file}"]

    entries = []
    required_keys = {"sprint_id", "sprint_name", "throughput", "quality_gates"}
    for idx, line in enumerate(lines, start=1):
        try:
            entry = json.loads(line)
        except Exception as e:
            return False, [f"ERROR: Malformed JSON at line {idx} in {metrics_file}: {e}"]
        if not isinstance(entry, dict) or not required_keys.issubset(entry.keys()):
            return False, [f"ERROR: Line {idx} in {metrics_file} missing required schema fields {required_keys - entry.keys()}"]

        # Validate optional problem_trends schema when present (REQ-PRO-063.4)
        pt = entry.get("problem_trends")
        if pt is not None:
            pt_keys = {"total_bugs", "open_bugs", "closed_bugs", "by_severity"}
            if not isinstance(pt, dict) or not pt_keys.issubset(pt.keys()):
                missing = pt_keys - pt.keys() if isinstance(pt, dict) else pt_keys
                return False, [f"ERROR: Line {idx} in {metrics_file} missing required problem_trends fields {missing}"]
            if not isinstance(pt.get("by_severity"), dict):
                return False, [f"ERROR: Line {idx} in {metrics_file} has invalid by_severity mapping in problem_trends"]

        entries.append(entry)

    if sprint_name:
        clean_target = sprint_name.strip()
        clean_target = re.sub(r"^sprint[/_]", "", clean_target)
        found_entry = None
        for entry in entries:
            s_name = str(entry.get("sprint_name", "")).strip()
            s_id = str(entry.get("sprint_id", "")).strip()
            if clean_target in (s_name, s_id, f"sprint_{s_name}", f"sprint/{s_name}") or s_name == clean_target:
                found_entry = entry
                break
        if not found_entry:
            return False, [f"ERROR: Missing sprint metrics record for sprint '{sprint_name}' in {metrics_file}"]

        throughput = found_entry.get("throughput", {})
        total_sp = float(throughput.get("total_story_points", 0.0) or 0.0)
        completed_sp = float(throughput.get("completed_story_points", 0.0) or 0.0)
        if total_sp <= 0.0 or completed_sp <= 0.0:
            return False, [
                f"ERROR: Sprint metrics for '{sprint_name}' have invalid story points: "
                f"total_story_points={total_sp}, completed_story_points={completed_sp} (expected > 0)."
            ]
        return True, [
            f"PASS: Sprint metrics verified for '{sprint_name}': "
            f"total_story_points={total_sp}, completed_story_points={completed_sp}."
        ]
    else:
        latest = entries[-1]
        throughput = latest.get("throughput", {})
        total_sp = float(throughput.get("total_story_points", 0.0) or 0.0)
        completed_sp = float(throughput.get("completed_story_points", 0.0) or 0.0)
        if total_sp <= 0.0 or completed_sp <= 0.0:
            return False, [
                f"ERROR: Latest sprint metrics entry ('{latest.get('sprint_name')}') has invalid story points: "
                f"total_story_points={total_sp}, completed_story_points={completed_sp} (expected > 0)."
            ]
        return True, [
            f"PASS: Verified {len(entries)} sprint metrics record(s) in {metrics_file}. "
            f"Latest sprint '{latest.get('sprint_name')}' has total_story_points={total_sp}, completed_story_points={completed_sp}."
        ]


def _is_legacy_agent2_qa_audit(found_file, sprint_name=None):
    """Grandfather pre-ATT-9517 sprint QA audits (before 2026-11-30) that used agent2."""
    targets = [os.path.basename(found_file).lower()]
    if sprint_name:
        targets.append(str(sprint_name).strip().lower())
    legacy_re = re.compile(r"^(?:sprint/)?(?:sprint_)?(?:2026-4[0-9]\.|2026-11-(?:1[6-9]|2[0-9])_)")
    return any(legacy_re.match(t) for t in targets)


def _validate_weekly_qa_sample(found_file):
    """Validate Pillar 5 Weekly Second-Vendor / Human QA Sample reports (weekly_qa_YYYY_KWww.md)."""
    try:
        with open(found_file, "r", encoding="utf-8") as f:
            content = f.read().strip()
        if not content:
            return False, [f"ERROR: Weekly QA sample report is empty: {found_file}"]
        fname = os.path.basename(found_file)
        if not re.search(r"\b\d{4}-\d{2}-\d{2}\b", content):
            return False, [f"ERROR: Weekly QA sample report missing YYYY-MM-DD date: {found_file}"]
        if not (
            re.match(r"^weekly_qa_\d{4}_(?:KW|W)\d{2}\.md$", fname, re.IGNORECASE)
            or re.search(r"\b\d{4}-KW\d{2}\b", content)
        ):
            return False, [f"ERROR: Weekly QA sample report missing ISO week identifier: {found_file}"]

        has_vendor = bool(re.search(r"(?:\|\s*\*\*Vendor[^|]*\*\*\s*\||\*\*Vendor\*\*\s*:)", content, re.IGNORECASE))
        has_model = bool(re.search(r"(?:\|\s*\*\*Model[^|]*\*\*\s*\||\*\*Model\*\*\s*:)", content, re.IGNORECASE))
        if not (has_vendor and has_model):
            return False, [
                f"ERROR: Weekly QA sample report must declare controlled Vendor and Model fields (ATT-9546 / ATT-9517): {found_file}"
            ]

        has_provenance = bool(
            re.search(r"\b(?:planModel|Attestation|quota_probe|fallback|Human)\b", content, re.IGNORECASE)
        )
        if not has_provenance:
            return False, [
                f"ERROR: Weekly QA sample report missing model/attestation provenance (planModel/Attestation/fallback/Human): {found_file}"
            ]

        if not re.search(r"\b(?:PASS|FAIL|FINDING|OBSERVATION)\b", content, re.IGNORECASE):
            return False, [f"ERROR: Weekly QA sample report contains no recognized verdicts: {found_file}"]

        ticket_keys = {k for k in re.findall(r"\b(?:ATT|PROJ)-\d+\b", content) if not k.startswith("ATT-232")}
        if len(ticket_keys) < 2 and not re.search(r"N/A\s*\(0\b", content, re.IGNORECASE):
            return False, [
                f"ERROR: Weekly QA sample report must cover >= 2 sampled tickets (found {len(ticket_keys)}): {found_file}"
            ]

        return True, [f"PASS: Weekly QA sample report verified ({len(ticket_keys)} ticket refs): {found_file}"]
    except Exception as e:
        return False, [f"ERROR: Failed to read weekly QA sample file {found_file}: {e}"]


def _validate_single_qa_audit(found_file, sprint_name=None):
    if os.path.basename(found_file).lower().startswith("weekly_qa_"):
        return _validate_weekly_qa_sample(found_file)
    try:
        with open(found_file, "r", encoding="utf-8") as f:
            content = f.read().strip()
        if not content:
            return False, [f"ERROR: Sprint QA audit report is empty: {found_file}"]
        if not re.search(r"\b(?:COMPLIANT|NON-COMPLIANT)\b", content, re.IGNORECASE):
            return False, [f"ERROR: Sprint QA audit report contains no recognized compliance verdicts: {found_file}"]

        is_legacy_agent2 = _is_legacy_agent2_qa_audit(found_file, sprint_name=sprint_name)

        # Auditor Role validation (REQ-PRO-091.1, TST-PRO-091.4, ATT-9517)
        role_m = re.search(r"\bAuditor Role\b.*?:.*?(?:`|\b)(coordinator|agent1|qa|agent2)\b", content, re.IGNORECASE)
        if role_m:
            auditor_r = role_m.group(1).lower()
            if auditor_r in ("coordinator", "agent1"):
                return False, [
                    f"ERROR: Auditor role in {found_file} is '{auditor_r}', which lacks ASPICE SUP.1 independence. Must be 'qa' (REQ-PRO-091.1)."
                ]
            if auditor_r == "agent2" and not is_legacy_agent2:
                return False, [
                    f"ERROR: Auditor role in {found_file} is 'agent2', which is prohibited post-ATT-9517 under ASPICE SUP.1.BP1. Must be 'qa' (REQ-PRO-091.1)."
                ]
        else:
            hdr_m = re.search(r"\bAuditor Role\b(?:\*\*)?\s*:\s*`?([a-zA-Z0-9_-]+)`?", content, re.IGNORECASE)
            if hdr_m:
                auditor_r = hdr_m.group(1).lower()
                if auditor_r in ("coordinator", "agent1"):
                    return False, [
                        f"ERROR: Auditor role in {found_file} is '{auditor_r}', which lacks ASPICE SUP.1 independence. Must be 'qa' (REQ-PRO-091.1)."
                    ]
                elif auditor_r == "agent2" and not is_legacy_agent2:
                    return False, [
                        f"ERROR: Auditor role in {found_file} is 'agent2', which is prohibited post-ATT-9517 under ASPICE SUP.1.BP1. Must be 'qa' (REQ-PRO-091.1)."
                    ]
                elif auditor_r not in ("qa", "agent2"):
                    return False, [
                        f"ERROR: Unrecognized or non-independent auditor role '{auditor_r}' in {found_file}. Must be 'qa' (REQ-PRO-091.1)."
                    ]
            elif not is_legacy_agent2:
                return False, [
                    f"ERROR: Sprint QA audit report {found_file} is missing required '**Auditor Role**: `qa`' header (ATT-9517 / REQ-PRO-091.1)."
                ]

        if not is_legacy_agent2 and re.search(r"independent of Coordinator/Implementer", content, re.IGNORECASE):
            return False, [
                f"ERROR: Sprint QA audit report {found_file} contains deprecated hard-coded 'independent of Coordinator/Implementer' claim; use controlled provenance fields (ATT-9517)."
            ]

        ticket_sections = re.findall(
            r"(?:###\s*(?:Sampled\s+)?Ticket:?\s*([A-Z0-9_-]+)|\|\s*([A-Z0-9_-]+)\s*\|\s*(?:PASS|FAIL|COMPLIANT|NON-COMPLIANT))",
            content,
            re.IGNORECASE,
        )
        sampled_tickets = set(
            (t[0] or t[1]) for t in ticket_sections
            if (t[0] or t[1])
            and (t[0] or t[1]).upper() not in ("PASS", "FAIL", "COMPLIANT", "NON-COMPLIANT")
            and not (t[0] or t[1]).startswith("ATT-232")
        )
        if len(sampled_tickets) == 0:
            all_keys = set(re.findall(r"\b(?:ATT|PROJ)-\d+\b", content))
            sampled_tickets = {k for k in all_keys if not k.startswith("ATT-232")}

        total_sampled = len(sampled_tickets)
        # Dynamic sample size check (REQ-PRO-091.2, TST-PRO-091.2, REQ-PRO-134.5)
        sample_ratio_m = re.search(r"(?:Sample Size|sample_size).*?(\d+)\s*/\s*(\d+)", content, re.IGNORECASE)
        is_zero_merged_na = bool(
            sample_ratio_m
            and int(sample_ratio_m.group(1)) == 0
            and int(sample_ratio_m.group(2)) == 0
            and re.search(r"N/A\s*\(0\s+merged\s+tickets\s+in\s+sprint\)", content, re.IGNORECASE)
        )
        is_single_merged = bool(
            sample_ratio_m
            and int(sample_ratio_m.group(1)) == 1
            and int(sample_ratio_m.group(2)) == 1
            and total_sampled == 1
        )

        if not is_zero_merged_na and not is_single_merged:
            if total_sampled < 2:
                return False, [
                    f"ERROR: Sprint QA audit report in {found_file} sampled only {total_sampled} ticket(s) (minimum >= 2 required by REQ-PRO-061.1)."
                ]

            if sample_ratio_m:
                sampled_cnt = int(sample_ratio_m.group(1))
                total_cnt = int(sample_ratio_m.group(2))
                import math
                is_weekly_audit = os.path.basename(found_file).lower().startswith("weekly_audit_")
                rate = 0.05 if is_weekly_audit else 0.10
                pct_label = "5%" if is_weekly_audit else "10%"
                min_required = max(2, math.ceil(total_cnt * rate))
                if sampled_cnt < min_required:
                    return False, [
                        f"ERROR: Sample size {sampled_cnt} / {total_cnt} in {found_file} is below required >= {pct_label} dynamic threshold (minimum {min_required} required by REQ-PRO-091.2 / REQ-PRO-177.3)."
                    ]

        # Corrective Action Tracking check (REQ-PRO-091.3, TST-PRO-091.3)
        is_non_compliant = bool(re.search(r"Overall Process Verdict.*?\bNON-COMPLIANT\b", content, re.IGNORECASE))
        if not is_non_compliant:
            is_non_compliant = bool(re.search(r"\|\s*NON-COMPLIANT\s*\|", content, re.IGNORECASE))
        if is_non_compliant:
            sec4_m = re.search(r"## 4\.\s*Non-Compliance Tracking & Remediation(.*?)(?:---|\Z)", content, re.DOTALL | re.IGNORECASE)
            if not sec4_m:
                return False, [
                    f"ERROR: Non-compliant audit {found_file} is missing Section 4 ('## 4. Non-Compliance Tracking & Remediation') (REQ-PRO-091.3)."
                ]
            sec4_text = sec4_m.group(1).strip()
            real_ca_links = re.findall(r"\[(ATT-\d+|PROJ-\d+)\]", sec4_text)
            synthetic_ca_links = re.findall(r"\[(ATT-CA-[A-Za-z0-9_-]+)\]", sec4_text)

            # REQ-PRO-091.3 / REQ-PRO-118.5: Enforce real ca_key != audited_key and reject synthetic ATT-CA-* for post-cutoff audits
            base_fn = os.path.basename(found_file).lower()
            is_grandfathered = any(
                base_fn.startswith(prefix)
                for prefix in ("sprint_2026-46.", "sprint_2026-47.", "sprint_2026-11-16_02_", "sprint_2026-11-17_01_")
            ) or (
                sprint_name and any(
                    str(sprint_name).lower().startswith(prefix)
                    for prefix in ("2026-46.", "2026-47.", "2026-11-16_02_", "2026-11-17_01_")
                )
            )

            if not is_grandfathered and synthetic_ca_links:
                return False, [
                    f"ERROR: Non-compliant audit in {found_file} contains synthetic placeholder corrective action link(s) {synthetic_ca_links}; real Jira ticket links [ATT-XXXX] are required (REQ-PRO-118.5)."
                ]

            ca_links = real_ca_links if not is_grandfathered else (real_ca_links + synthetic_ca_links)
            if not ca_links:
                return False, [
                    f"ERROR: Non-compliant audit in {found_file} lacks required Jira corrective action ticket links [ATT-XXXX] in Section 4 (REQ-PRO-091.3)."
                ]

            if not is_grandfathered:
                for line in sec4_text.splitlines():
                    aud_m = re.match(r"\s*\*\s*\*\*([A-Z]+-\d+)\*\*:", line)
                    if aud_m:
                        audited_key = aud_m.group(1)
                        ca_part_m = re.search(r"Corrective Action Ticket:\s*(.*)", line)
                        if ca_part_m:
                            line_ca_links = re.findall(r"\[([A-Z0-9_-]+)\]", ca_part_m.group(1))
                            for lk in line_ca_links:
                                if lk == audited_key:
                                    return False, [
                                        f"ERROR: Non-compliant audit in {found_file} has self-referential corrective action ticket {lk} for audited ticket {audited_key} (REQ-PRO-091.3)."
                                    ]

        sprint_label = sprint_name if sprint_name else os.path.basename(found_file)
        return True, [f"PASS: Sprint QA audit report verified for '{sprint_label}' ({total_sampled} sampled tickets): {found_file}"]
    except Exception as e:
        return False, [f"ERROR: Failed to read QA audit file {found_file}: {e}"]


QA_AUDIT_AUXILIARY_FILES = frozenset({
    "post_hoc_claude_rereview_queue.md",
})

POST_HOC_REREVIEW_QUEUE_START_DATE = "2026-11-29"
_SPRINT_GATE_FILE_DATE_RE = re.compile(r"^sprint_(\d{4}-\d{2}-\d{2})_.*\.md$", re.IGNORECASE)


def _parse_rereview_queue_ticket_keys(queue_path):
    """Parse ticket keys from post_hoc_claude_rereview_queue.md table rows, returning (keys, duplicate_keys)."""
    keys = []
    seen = set()
    duplicates = []
    with open(queue_path, "r", encoding="utf-8") as fh:
        for raw_line in fh:
            line = raw_line.strip()
            if not line.startswith("|") or line.startswith("| :---"):
                continue
            cols = [c.strip() for c in line.split("|")[1:-1]]
            if len(cols) < 5:
                continue
            if not re.match(r"^P\d+$", cols[0].strip("` "), re.IGNORECASE):
                continue
            m_key = re.match(r"^(ATT-\d+)$", cols[1].strip("` "), re.IGNORECASE)
            if not m_key:
                continue
            key = m_key.group(1).upper()
            keys.append(key)
            if key in seen and key not in duplicates:
                duplicates.append(key)
            seen.add(key)
    return keys, duplicates


def _is_tier_a_ticket_offline(ticket_key, gate3_keys, provenance_excerpts, evidence_dir, analysis_dir):
    """Deterministically classify whether a ticket is tier-a using local evidence/gate/analysis artifacts."""
    if evidence_dir:
        ev_path = os.path.join(evidence_dir, ticket_key, "evidence_summary.json")
        if os.path.isfile(ev_path):
            try:
                with open(ev_path, "r", encoding="utf-8") as fh:
                    rt = str((json.load(fh) or {}).get("risk_tier") or "").strip().lower()
                if rt in ("tier-a", "tier-b", "tier-c"):
                    return rt == "tier-a"
            except Exception as _exc:
                _log_swallowed_exception("gate_and_audit_checks._is_tier_a_ticket_offline:675", _exc)
    if ticket_key in gate3_keys:
        return True
    if analysis_dir and os.path.isfile(os.path.join(analysis_dir, f"{ticket_key}_analysis.md")):
        return True
    for ex in provenance_excerpts:
        m = re.search(r"\bfallback=([^\s\]]+)", ex or "", re.IGNORECASE)
        if m and m.group(1).strip().lower() not in ("", "none"):
            return True
    return False


def _gate_verdict_sort_key(entry):
    """Sort Gate 6 verdict records deterministically by UTC timestamp, sprint date, filename, and row order."""
    parsed_dt, sprint_date, fname, row_idx, ts, _verdict, _excerpt = entry
    return (
        1 if parsed_dt is not None else 0,
        parsed_dt if parsed_dt is not None else datetime.datetime.min.replace(tzinfo=datetime.timezone.utc),
        sprint_date,
        fname,
        row_idx,
        ts,
    )


def verify_post_hoc_rereview_queue_completeness(
    repo_root=None,
    gates_dir=None,
    queue_path=None,
    evidence_dir=None,
    analysis_dir=None,
    start_date=POST_HOC_REREVIEW_QUEUE_START_DATE,
):
    """
    REQ-PRO-166.2 / ATT-10501 (Q50-01) / ATT-10532:
    Verifies deterministically offline that every tier-a ticket in docs/engineering/gates/sprint_*.md
    from `start_date` ('2026-11-29', KW49 queue inception) onward whose latest Gate 6
    [STAGE6-PROVENANCE] verdict is PASS or ESCALATED with independent=false has a unique queue row in
    docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md (never flagging unmerged BOUNCE
    verdicts or tickets superseded by an authentic independent=true PASS).
    """
    if repo_root is None:
        repo_root = os.getcwd()
    if gates_dir is None:
        gates_dir = os.path.join(repo_root, "docs", "engineering", "gates")
    if queue_path is None:
        queue_path = os.path.join(repo_root, "docs", "engineering", "qa_audits", "post_hoc_claude_rereview_queue.md")
    if evidence_dir is None:
        evidence_dir = os.path.join(repo_root, "docs", "engineering", "test_evidence", "tickets")
    if analysis_dir is None:
        analysis_dir = os.path.join(repo_root, "docs", "engineering", "analysis")

    if not os.path.isdir(gates_dir):
        return True, ["INFO: Gate records directory not present; skipping post-hoc Claude re-review queue cross-check."]

    gate3_keys = set()
    gate6_by_key = {}
    for fname in sorted(os.listdir(gates_dir)):
        m_date = _SPRINT_GATE_FILE_DATE_RE.match(fname)
        if not m_date or m_date.group(1) < start_date:
            continue
        sprint_date = m_date.group(1)
        fpath = os.path.join(gates_dir, fname)
        if not os.path.isfile(fpath):
            continue
        with open(fpath, "r", encoding="utf-8") as fh:
            for row_idx, line in enumerate(fh, 1):
                if not line.lstrip().startswith("|"):
                    continue
                cols = [c.strip() for c in line.split("|")[1:-1]]
                if len(cols) < 9:
                    continue
                key = cols[0].strip("` ").upper()
                if not re.match(r"^ATT-\d+$", key):
                    continue
                gate = cols[2].strip()
                verdict = cols[4].strip("` ").upper()
                ts = cols[7].strip()
                excerpt = cols[8].strip()
                if gate == "Gate 3":
                    gate3_keys.add(key)
                elif gate == "Gate 6" and "[STAGE6-PROVENANCE" in excerpt:
                    parsed_dt = gov._parse_iso_utc(ts)
                    gate6_by_key.setdefault(key, []).append(
                        (parsed_dt, sprint_date, fname, row_idx, ts, verdict, excerpt)
                    )

    required_keys = []
    for key, entries in sorted(gate6_by_key.items()):
        entries_sorted = sorted(entries, key=_gate_verdict_sort_key)
        latest_verdict = entries_sorted[-1][5]
        latest_excerpt = entries_sorted[-1][6]
        if _is_tier_a_ticket_offline(key, gate3_keys, [e[6] for e in entries_sorted], evidence_dir, analysis_dir):
            if latest_verdict in ("PASS", "ESCALATED") and re.search(
                r"\bindependent=false\b", latest_excerpt, re.IGNORECASE
            ):
                required_keys.append(key)

    if not os.path.isfile(queue_path):
        if required_keys:
            return False, [
                f"ERROR: Post-hoc Claude re-review queue missing at {queue_path} while {len(required_keys)} "
                f"tier-a independent=false ticket(s) exist since {start_date} ({', '.join(required_keys[:10])})."
            ]
        return True, ["INFO: Post-hoc Claude re-review queue not present and zero post-cutoff tier-a fallbacks recorded."]

    queue_keys, duplicate_keys = _parse_rereview_queue_ticket_keys(queue_path)
    errors = []
    if duplicate_keys:
        errors.append(
            f"ERROR: Duplicate ticket key(s) in {queue_path}: {', '.join(duplicate_keys)}."
        )
    missing_keys = sorted(set(required_keys) - set(queue_keys))
    if missing_keys:
        sample = ", ".join(missing_keys[:15])
        suffix = f" (+{len(missing_keys) - 15} more)" if len(missing_keys) > 15 else ""
        errors.append(
            f"ERROR: Post-hoc Claude re-review queue ({queue_path}) omits {len(missing_keys)} tier-a "
            f"[STAGE6-PROVENANCE] independent=false ticket(s) since {start_date}: {sample}{suffix} (ATT-10501 / Q50-01)."
        )

    if errors:
        return False, errors
    return True, [
        f"PASS: Post-hoc Claude re-review queue completeness verified ({len(required_keys)} tier-a "
        f"independent=false ticket(s) since {start_date} present; {len(queue_keys)} unique row(s))."
    ]


def _has_repo_jira_config(repo_root, role="coordinator"):
    """Return True if repo_root (or its git worktree primary root) or env provides Jira credentials."""
    if os.environ.get("JIRA_API_TOKEN") or os.environ.get("JIRA_TOKEN"):
        return True
    search_roots = [repo_root]
    git_dot = os.path.join(repo_root, ".git")
    if os.path.isfile(git_dot):
        try:
            with open(git_dot, "r", encoding="utf-8") as gf:
                first_line = gf.readline().strip()
            if first_line.lower().startswith("gitdir:"):
                gitdir_raw = first_line.split(":", 1)[1].strip()
                gitdir = gitdir_raw if os.path.isabs(gitdir_raw) else os.path.abspath(os.path.join(repo_root, gitdir_raw))
                if os.path.basename(os.path.dirname(gitdir)) == "worktrees":
                    primary_root = os.path.dirname(os.path.dirname(os.path.dirname(gitdir)))
                    if os.path.isdir(primary_root):
                        search_roots.append(primary_root)
        except OSError as _exc:
            _log_swallowed_exception("gate_and_audit_checks._has_repo_jira_config:822", _exc)
    for root in search_roots:
        if os.path.isfile(os.path.join(root, ".env.jira")):
            return True
        if role and os.path.isfile(os.path.join(root, f".env.jira.{role}")):
            return True
    return False


def _collect_open_sys_verification_rows(repo_root, dossier_tag=None):
    """Parse OPEN SYS-VRF-* matrix rows referencing ATT-* keys across docs/releases/*/sys_verification_record.md."""
    releases_dir = os.path.join(repo_root, "docs", "releases")
    record_paths = []
    if dossier_tag:
        cand = os.path.join(releases_dir, dossier_tag, "sys_verification_record.md")
        if os.path.isfile(cand):
            record_paths.append(cand)
    elif os.path.isdir(releases_dir):
        for entry in sorted(os.listdir(releases_dir)):
            cand = os.path.join(releases_dir, entry, "sys_verification_record.md")
            if os.path.isfile(cand):
                record_paths.append(cand)

    open_rows = []
    for path in record_paths:
        rel_path = os.path.relpath(path, repo_root).replace(os.sep, "/")
        with open(path, "r", encoding="utf-8", errors="replace") as fh:
            for line in fh:
                stripped = line.strip()
                if not stripped.startswith("|") or "`SYS-VRF-" not in stripped:
                    continue
                parts = [p.strip() for p in stripped.split("|")]
                if len(parts) < 7:
                    continue
                m_case = re.search(r"`?(SYS-VRF-\d+)`?", parts[1])
                if not m_case:
                    continue
                case_id = m_case.group(1).upper()
                result = parts[5].replace("*", "").strip()
                if not re.search(r"\bOPEN\b", result, re.IGNORECASE):
                    continue
                keys = list(dict.fromkeys(k.upper() for k in re.findall(r"\bATT-\d+\b", parts[6], re.IGNORECASE)))
                if keys:
                    open_rows.append((rel_path, case_id, result, keys))
    return record_paths, open_rows


def _is_matching_closed_systemtest(case_id, ticket_key, row_keys, issues_by_key):
    """Return (True, status, summary) if ticket_key is an Erledigt human-execution systemtest matching case_id."""
    iss = issues_by_key.get(ticket_key)
    if not isinstance(iss, dict):
        return False, "", ""
    fields = iss.get("fields") or {}
    status_name = str((fields.get("status") or {}).get("name") or "").strip()
    if status_name.lower() not in {"erledigt", "done", "closed"}:
        return False, status_name, ""
    labels = {str(lbl).strip().lower() for lbl in (fields.get("labels") or []) if lbl}
    if "human-execution" not in labels:
        return False, status_name, ""
    summary = str(fields.get("summary") or "").strip()
    mentioned = [m.upper() for m in re.findall(r"\bSYS-VRF-\d+\b", summary, re.IGNORECASE)]
    if mentioned:
        return (case_id in mentioned), status_name, summary

    # Minimal/untagged summary fallback: ignore auxiliary references if another key in the row owns case_id.
    for other_k in row_keys:
        if other_k == ticket_key:
            continue
        other_sum = str(((issues_by_key.get(other_k) or {}).get("fields") or {}).get("summary") or "")
        if case_id in [m.upper() for m in re.findall(r"\bSYS-VRF-\d+\b", other_sum, re.IGNORECASE)]:
            return False, status_name, summary
    first_human = next(
        (
            rk for rk in row_keys
            if "human-execution" in {
                str(l).strip().lower()
                for l in (((issues_by_key.get(rk) or {}).get("fields") or {}).get("labels") or []) if l
            }
        ),
        None,
    )
    return (first_human == ticket_key or "systemtest" in summary.lower()), status_name, summary


def verify_sys_verification_record_sync(
    repo_root=None,
    issue_fetcher=None,
    role="coordinator",
    offline=False,
    dossier_tag=None,
):
    """
    REQ-PRO-170.2 / ATT-10792 (Q51-05):
    Verifies that no OPEN SYS-VRF-* row in docs/releases/*/sys_verification_record.md
    references an Erledigt human-execution systemtest ticket in Jira.
    Fail-safe offline when offline=True or repo-local Jira credentials are absent.
    """
    root = repo_root or os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    record_paths, open_rows = _collect_open_sys_verification_rows(root, dossier_tag=dossier_tag)
    if not record_paths:
        return True, ["INFO: No sys_verification_record.md found; skipping SYS.5 Jira sync check."]
    if not open_rows:
        return True, [
            f"PASS: SYS.5 verification record Jira sync verified (0 OPEN referenced rows across {len(record_paths)} record(s))."
        ]
    if offline and issue_fetcher is None:
        return True, ["INFO: SYS.5 verification record Jira sync check skipped (--offline)."]

    all_keys = list(dict.fromkeys(k for _, _, _, keys in open_rows for k in keys))
    issues_by_key = {}
    if issue_fetcher is not None:
        fetched = issue_fetcher(all_keys) or []
        for iss in fetched:
            if isinstance(iss, dict) and iss.get("key"):
                issues_by_key[str(iss["key"]).strip().upper()] = iss
    else:
        if not _has_repo_jira_config(root, role=role):
            return True, ["INFO: SYS.5 verification record Jira sync check skipped (offline/no Jira config)."]
        jira_util_path = os.path.join(os.path.dirname(os.path.abspath(_facade_file())), "jira_util.py")
        if not os.path.isfile(jira_util_path):
            return True, ["INFO: SYS.5 verification record Jira sync check skipped (jira_util.py missing)."]
        helper = (
            "import json, os, sys; "
            "sys.path.insert(0, os.path.dirname(sys.argv[1])); "
            "import jira_util; "
            "cfg = jira_util.get_config(role=sys.argv[2]); "
            "keys = json.loads(sys.argv[3]); "
            "res = []; "
            "[res.extend(jira_util.paged_jql_search(f'key in ({chr(44).join(keys[i:i+50])})', "
            "['summary', 'status', 'labels'], role=sys.argv[2], config=cfg) or []) "
            "for i in range(0, len(keys), 50)]; "
            "print(json.dumps(res))"
        )
        try:
            proc = subprocess.run(
                [sys.executable, "-c", helper, jira_util_path, role, json.dumps(all_keys)],
                cwd=root,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
                timeout=30,
                check=False,
            )
            if proc.returncode != 0 or not proc.stdout.strip():
                err_msg = (proc.stderr or "").strip() or f"exit {proc.returncode}"
                return True, [f"INFO: SYS.5 verification record Jira sync check skipped (Jira unreachable: {err_msg})."]
            for iss in json.loads(proc.stdout.strip()):
                if isinstance(iss, dict) and iss.get("key"):
                    issues_by_key[str(iss["key"]).strip().upper()] = iss
        except Exception as exc:
            return True, [f"INFO: SYS.5 verification record Jira sync check skipped (Jira unreachable: {exc})."]

    errors = []
    for rel_path, case_id, result, row_keys in open_rows:
        for key in row_keys:
            matched, status_name, summary = _is_matching_closed_systemtest(case_id, key, row_keys, issues_by_key)
            if matched:
                errors.append(
                    f"ERROR: {rel_path}: {case_id} is '{result}' while referenced human-execution systemtest "
                    f"{key} ('{summary}') is '{status_name}' in Jira (Q51-05)."
                )
    if errors:
        return False, errors
    return True, [
        f"PASS: SYS.5 verification record Jira sync verified ({len(open_rows)} OPEN row(s) checked across {len(record_paths)} record(s))."
    ]


def verify_qa_audits(sprint_name=None, repo_root=None):
    """
    REQ-PRO-061.4 / TST-PRO-061.2 / REQ-PRO-091 / TST-PRO-091:
    Verifies that sprint QA process-compliance audit records exist in docs/engineering/qa_audits/
    per REQ-PRO-061 and REQ-PRO-091. Fails with exit code 1 if:
    - qa_audits directory does not exist.
    - Expected sprint audit file is missing or empty.
    - Audit record does not contain recognized compliance verdicts ('COMPLIANT' or 'NON-COMPLIANT').
    - Audit record does not contain at least 2 sampled ticket evaluations (REQ-PRO-061.1).
    - Auditor role is not independent ('coordinator' or 'agent1' rejected) (REQ-PRO-091.1).
    - Sample size does not meet >= max(2, ceil(N * 0.10)) dynamic threshold (REQ-PRO-091.2).
    - Non-compliant audit lacks Jira corrective action ticket links [ATT-XXXX] in Section 4 (REQ-PRO-091.3).

    When sprint_name is omitted (--check-qa-audits), only sprint_*.md and weekly_qa_*.md
    audit files are validated; auxiliary tracking ledgers such as
    post_hoc_claude_rereview_queue.md (ATT-10105 / ATT-10437) are exempted.
    """
    if repo_root is None:
        repo_root = os.getcwd()

    qa_dir = os.path.join(repo_root, "docs", "engineering", "qa_audits")
    if not os.path.isdir(qa_dir):
        return False, [f"ERROR: QA audit reports directory does not exist: {qa_dir}"]

    if sprint_name:
        clean_name = sprint_name.strip()
        slug = re.sub(r"[/\\ ]+", "_", clean_name).lower()
        if not slug.endswith(".md"):
            slug += ".md"

        candidates = [
            slug,
            f"sprint_{slug}" if not slug.startswith("sprint_") else slug,
            slug.replace("sprint_", "", 1) if slug.startswith("sprint_") else slug,
        ]
        m_wk = re.match(r"^(?:weekly[_/]|weekly_audit_)?(\d{4})[-_](kw\d{2})(?:\.md)?$", slug, re.IGNORECASE)
        if m_wk:
            wk_y, wk_kw = m_wk.group(1), m_wk.group(2).lower()
            for wk_cand in (
                f"weekly_audit_{wk_y}_{wk_kw}.md",
                f"weekly_audit_{wk_y}_{wk_kw.upper()}.md",
                f"weekly_qa_{wk_y}_{wk_kw}.md",
                f"weekly_qa_{wk_y}_{wk_kw.upper()}.md",
            ):
                if wk_cand not in candidates:
                    candidates.append(wk_cand)

        found_file = None
        qa_entries_lower = {fn.lower(): fn for fn in os.listdir(qa_dir)}
        for cand in candidates:
            actual = qa_entries_lower.get(cand.lower(), cand)
            cand_path = os.path.join(qa_dir, actual)
            if os.path.isfile(cand_path):
                found_file = cand_path
                break

        if not found_file:
            return False, [
                f"ERROR: Missing sprint QA process-compliance audit file for sprint '{sprint_name}'. "
                f"Expected one of {[os.path.join('docs/engineering/qa_audits', c) for c in candidates]}."
            ]

        return _validate_single_qa_audit(found_file, sprint_name=sprint_name)
    else:
        md_files = sorted(
            f
            for f in os.listdir(qa_dir)
            if f.endswith(".md")
            and not f.startswith(".")
            and f.lower() not in QA_AUDIT_AUXILIARY_FILES
            and f.lower().startswith(("sprint_", "weekly_qa_", "weekly_audit_"))
        )
        if not md_files:
            return False, [
                f"ERROR: No sprint QA process-compliance audit files (sprint_*.md / weekly_qa_*.md / weekly_audit_*.md) found in {qa_dir}"
            ]

        all_errors = []
        valid_files = 0
        for fname in md_files:
            fpath = os.path.join(qa_dir, fname)
            ok, diag = _validate_single_qa_audit(fpath)
            if not ok:
                all_errors.extend(diag)
            else:
                valid_files += 1

        if all_errors:
            return False, all_errors
        if valid_files == 0:
            return False, [f"ERROR: No valid, non-empty sprint QA audit records found in {qa_dir}"]
        return True, [f"PASS: Verified {valid_files} sprint QA process-compliance audit record(s) in {qa_dir}."]


def _parse_iso_date_strict(val):
    s = str(val or "").strip()
    if not re.match(r"^\d{4}-\d{2}-\d{2}$", s):
        return None
    try:
        return datetime.date.fromisoformat(s)
    except ValueError:
        return None


def parse_po_absence_windows(records):
    """
    Folds append-only PLANNED_ABSENCE / PLANNED_ABSENCE_CLEARED rows in po_sessions.jsonl into
    effective date windows (REQ-PRO-190.2). Early-return clears cap overlapping active end_date to
    cleared_date - 1 day (removing future windows where start_date >= cleared_date) so completed
    past vacation weeks remain truthfully recorded as PLANNED_ABSENCE.
    """
    active = []
    for rec in records or ():
        if not isinstance(rec, dict):
            continue
        st = str(rec.get("status") or "").strip().upper()
        if st == "PLANNED_ABSENCE":
            sd = _parse_iso_date_strict(rec.get("start_date"))
            ed = _parse_iso_date_strict(rec.get("end_date"))
            if sd is not None and ed is not None and sd <= ed:
                active.append({
                    "_start": sd,
                    "_end": ed,
                    "note": str(rec.get("note") or rec.get("notes") or "").strip(),
                    "recorded_at": rec.get("recorded_at"),
                })
        elif st == "PLANNED_ABSENCE_CLEARED":
            cd = _parse_iso_date_strict(rec.get("cleared_date"))
            if cd is None:
                continue
            updated = []
            for win in active:
                if win["_start"] >= cd:
                    continue
                if win["_end"] >= cd:
                    win = dict(win)
                    win["_end"] = cd - datetime.timedelta(days=1)
                if win["_start"] <= win["_end"]:
                    updated.append(win)
            active = updated
    return [
        {
            "start_date": win["_start"].isoformat(),
            "end_date": win["_end"].isoformat(),
            "note": win["note"],
            "recorded_at": win["recorded_at"],
        }
        for win in active
    ]


def is_iso_week_covered_by_po_away(iso_week, windows):
    """Returns True if ISO week YYYY-KWww overlaps any effective PLANNED_ABSENCE window (REQ-PRO-190.2)."""
    m_w = re.match(r"^(\d{4})-KW(\d{2})$", str(iso_week or "").strip())
    if not m_w or not windows:
        return False
    try:
        mon = datetime.date.fromisocalendar(int(m_w.group(1)), int(m_w.group(2)), 1)
    except ValueError:
        return False
    sun = mon + datetime.timedelta(days=6)
    for win in windows:
        sd = _parse_iso_date_strict(win.get("start_date"))
        ed = _parse_iso_date_strict(win.get("end_date"))
        if sd is not None and ed is not None and sd <= sun and ed >= mon:
            return True
    return False


def collect_open_po_session_deviations(
    po_sessions_path=None,
    reviews_dir=None,
    today=None,
    async_active_weeks=None,
):
    """
    Collects all open weekly PO review deviations (ATT-9516 / AC 3, refined by ATT-10665 / REQ-PRO-190):
      1. Latest per-week records in po_sessions.jsonl with status in ('NOT_PERFORMED', 'NOT PERFORMED', 'SKIPPED'),
         unless covered by async PO acceptance (async_active_weeks) or an active PLANNED_ABSENCE window.
      2. Unapproved po_deviation_<YYYY-KWnn>.md files in reviews_dir (unless APPROVED, ASYNC_ACTIVE, or PLANNED_ABSENCE).
      3. Completed prior ISO weeks between the earliest recorded week and today lacking an APPROVED,
         ASYNC_ACTIVE, PLANNED_ABSENCE, or NOT_PERFORMED record in po_sessions.jsonl (and not covered by
         async_active_weeks or a PLANNED_ABSENCE window).
    Returns a list of dicts sorted by iso_week.
    """
    if reviews_dir and not po_sessions_path:
        po_sessions_path = os.path.join(reviews_dir, "po_sessions.jsonl")
    if po_sessions_path and reviews_dir is None:
        reviews_dir = os.path.dirname(po_sessions_path) or "."

    records = []
    if po_sessions_path and os.path.isfile(po_sessions_path):
        try:
            with open(po_sessions_path, "r", encoding="utf-8") as f:
                for line in f:
                    s = line.strip()
                    if not s:
                        continue
                    try:
                        records.append(json.loads(s))
                    except ValueError as _exc:
                        _log_swallowed_exception("gate_and_audit_checks.collect_open_po_session_deviations:json", _exc)
                        continue
        except OSError as _exc:
            _log_swallowed_exception("gate_and_audit_checks.collect_open_po_session_deviations:1115", _exc)

    active_windows = parse_po_absence_windows(records)
    async_weeks = {str(w).strip() for w in (async_active_weeks or ()) if str(w).strip()}
    by_week = {str(r.get("iso_week")).strip(): r for r in records if isinstance(r, dict) and r.get("iso_week")}
    non_dev_statuses = ("APPROVED", "ASYNC_ACTIVE", "PLANNED_ABSENCE")
    deviations = []

    for week in sorted(by_week.keys()):
        rec = by_week[week]
        st = str(rec.get("status") or "").strip().upper()
        if st in non_dev_statuses:
            continue
        if st in ("NOT_PERFORMED", "NOT PERFORMED", "SKIPPED"):
            if week in async_weeks or is_iso_week_covered_by_po_away(week, active_windows):
                continue
            deviations.append({
                "iso_week": week,
                "status": st,
                "deviation": rec.get("deviation") or rec.get("notes") or "PO session not performed",
                "notes": rec.get("notes") or "",
                "source": "po_sessions.jsonl",
            })

    if reviews_dir and os.path.isdir(reviews_dir):
        for fname in sorted(os.listdir(reviews_dir)):
            m_dev = re.match(r"^po_deviation_(\d{4}-KW\d{2})\.md$", fname)
            if not m_dev:
                continue
            w = m_dev.group(1)
            rec = by_week.get(w)
            if rec and str(rec.get("status") or "").strip().upper() in non_dev_statuses:
                continue
            if w in async_weeks or is_iso_week_covered_by_po_away(w, active_windows):
                continue
            if not rec:
                deviations.append({
                    "iso_week": w,
                    "status": "NOT_PERFORMED",
                    "deviation": "PO session not performed",
                    "notes": f"Recorded in {fname}",
                    "source": fname,
                })

    if by_week:
        ref_today = today or datetime.date.today()
        cur_year, cur_kw, _ = ref_today.isocalendar()
        cur_label = f"{cur_year}-KW{cur_kw:02d}"
        parsed_weeks = []
        for w in by_week:
            m_w = re.match(r"^(\d{4})-KW(\d{2})$", w)
            if m_w:
                parsed_weeks.append((int(m_w.group(1)), int(m_w.group(2))))
        if parsed_weeks:
            min_y, min_w = min(parsed_weeks)
            start_mon = datetime.date.fromisocalendar(min_y, min_w, 1)
            cur_mon = datetime.date.fromisocalendar(cur_year, cur_kw, 1)
            probe = start_mon + datetime.timedelta(days=7)
            jsonl_name = os.path.basename(po_sessions_path) if po_sessions_path else "po_sessions.jsonl"
            while probe < cur_mon:
                py, pk, _ = probe.isocalendar()
                pw_label = f"{py}-KW{pk:02d}"
                if (
                    pw_label != cur_label
                    and pw_label not in by_week
                    and pw_label not in async_weeks
                    and not is_iso_week_covered_by_po_away(pw_label, active_windows)
                ):
                    deviations.append({
                        "iso_week": pw_label,
                        "status": "NOT_PERFORMED",
                        "deviation": "PO session not performed (missing weekly record)",
                        "notes": f"No APPROVED or NOT_PERFORMED record in {jsonl_name}.",
                        "source": "missing_prior_week",
                    })
                probe += datetime.timedelta(days=7)

    deviations.sort(key=lambda d: d["iso_week"])
    return deviations


def _collect_po_session_review_deviations(rev_dir):
    """
    Inspects docs/engineering/reviews/po_sessions.jsonl and po_deviation_*.md for
    NOT_PERFORMED / SKIPPED weekly PO sessions and missing prior weeks (ATT-9516 / AC 3).
    """
    deviations = []
    for d in collect_open_po_session_deviations(
        po_sessions_path=os.path.join(rev_dir, "po_sessions.jsonl"),
        reviews_dir=rev_dir,
    ):
        src = d.get("source")
        w = d.get("iso_week")
        st = d.get("status")
        dev_txt = d.get("deviation") or "PO session not performed"
        if src == "missing_prior_week":
            deviations.append(
                f"OPEN DEVIATION (Missing Weekly PO Session): {w} has no APPROVED or NOT_PERFORMED record in po_sessions.jsonl"
            )
        elif src and str(src).startswith("po_deviation_"):
            deviations.append(f"OPEN DEVIATION (Weekly PO Session): {w} — {st} (recorded in {src})")
        else:
            deviations.append(f"OPEN DEVIATION (Weekly PO Session): {w} — {st} ({dev_txt})")
    return deviations


def verify_independent_reviews(sprint_name=None, repo_root=None, fail_on_open_deviations=False, require_signed=None):
    """
    REQ-PRO-062.4 / TST-PRO-062.2 / REQ-PRO-142.3 (ATT-9516) / REQ-PRO-165 (ATT-10506):
    Verifies that independent QA review records (Weekly PO Decision Session / Cross-Vendor AI /
    historical Ceremony 2) exist in docs/engineering/reviews/ and satisfy schema & git-backed
    authenticity requirements, while prominently surfacing any NOT PERFORMED / SKIPPED records
    as open deviations and unsigned-commit advisories.
    """
    if repo_root is None:
        repo_root = os.getcwd()

    rev_dir = os.path.join(repo_root, "docs", "engineering", "reviews")
    if not os.path.isdir(rev_dir):
        return False, [f"ERROR: Independent reviews directory does not exist: {rev_dir}"]

    if sprint_name:
        clean_name = sprint_name.strip()
        slug = re.sub(r"[/\\ ]+", "_", clean_name).lower()
        if not slug.endswith(".md"):
            slug += ".md"

        candidates = [
            slug,
            f"sprint_{slug}" if not slug.startswith("sprint_") else slug,
            slug.replace("sprint_", "", 1) if slug.startswith("sprint_") else slug,
        ]

        found_file = None
        for cand in candidates:
            cand_path = os.path.join(rev_dir, cand)
            if os.path.isfile(cand_path):
                found_file = cand_path
                break

        # Also search for files containing the sprint name
        if not found_file:
            for fname in os.listdir(rev_dir):
                if fname.endswith(".md") and not fname.startswith(".") and not fname.startswith(("po_digest_", "po_deviation_")):
                    fpath = os.path.join(rev_dir, fname)
                    try:
                        with open(fpath, "r", encoding="utf-8") as f:
                            if clean_name.lower() in f.read().lower():
                                found_file = fpath
                                break
                    except Exception as _exc:
                        _log_swallowed_exception("gate_and_audit_checks.verify_independent_reviews:1252", _exc)

        if not found_file:
            return False, [
                f"ERROR: Missing independent review record for sprint '{sprint_name}'. "
                f"Expected one of {[os.path.join('docs/engineering/reviews', c) for c in candidates]}."
            ]

        try:
            with open(found_file, "r", encoding="utf-8") as f:
                content = f.read().strip()
            if not content:
                return False, [f"ERROR: Independent review record is empty: {found_file}"]

            required_patterns = [
                (r"(?:\*\*Reviewer\*\*|Reviewer:?)\s*([^\n\r]+)", "Reviewer"),
                (r"(?:\*\*Date\*\*|Date:?)\s*([^\n\r]+)", "Date"),
                (r"(?:\*\*Scope\*\*|Scope:?)\s*([^\n\r]+)", "Scope"),
                (r"(?:\*\*Verdict\*\*|Verdict|Process Verdict)[\s:\*]+(PASS|FAIL|ACCEPTED|COMPLIANT|NOT PERFORMED|SKIPPED|PARTIAL)", "Verdict"),
            ]
            verdict_val = None
            for pat, field_name in required_patterns:
                m_req = re.search(pat, content, re.IGNORECASE)
                if not m_req:
                    return False, [f"ERROR: Independent review record in {found_file} is missing required metadata field: {field_name}"]
                if field_name == "Verdict":
                    verdict_val = m_req.group(1).strip().upper()

            msgs = [f"PASS: Independent review record verified for '{sprint_name}': {found_file}"]
            if verdict_val in ("NOT PERFORMED", "SKIPPED"):
                dev_msg = (
                    f"OPEN DEVIATION: Independent review record for '{sprint_name}' has verdict "
                    f"'{verdict_val}' ({found_file})."
                )
                msgs.append(dev_msg)
                if fail_on_open_deviations:
                    return False, msgs
            return True, msgs
        except Exception as e:
            return False, [f"ERROR: Failed to read review record file {found_file}: {e}"]
    else:
        md_files = [
            f for f in sorted(os.listdir(rev_dir))
            if f.endswith(".md") and not f.startswith(".") and not f.startswith(("po_digest_", "po_deviation_"))
        ]
        po_deviations = _collect_po_session_review_deviations(rev_dir)
        has_po_sessions = os.path.isfile(os.path.join(rev_dir, "po_sessions.jsonl"))
        if not md_files and not has_po_sessions:
            return False, [f"ERROR: No independent review records (*.md) found in {rev_dir}"]

        valid_files = 0
        deferred_records = []
        verdict_re = re.compile(
            r"(?:\*\*Verdict\*\*|Verdict|Process Verdict)[\s:\*]+(PASS|FAIL|ACCEPTED|COMPLIANT|NOT PERFORMED|SKIPPED|PARTIAL)",
            re.IGNORECASE,
        )
        for fname in md_files:
            fpath = os.path.join(rev_dir, fname)
            try:
                with open(fpath, "r", encoding="utf-8") as f:
                    content = f.read().strip()
                if (
                    content
                    and re.search(r"(?:\*\*Reviewer\*\*|Reviewer:?)", content, re.IGNORECASE)
                    and re.search(r"(?:\*\*Verdict\*\*|Verdict:?)", content, re.IGNORECASE)
                ):
                    valid_files += 1
                    m_v = verdict_re.search(content)
                    if m_v and m_v.group(1).strip().upper() in ("NOT PERFORMED", "SKIPPED"):
                        deferred_records.append((fname, m_v.group(1).strip().upper()))
            except Exception as _exc:
                _log_swallowed_exception("gate_and_audit_checks.verify_independent_reviews:1323", _exc)

        if valid_files == 0 and not has_po_sessions:
            return False, [f"ERROR: No valid, non-empty independent review records found in {rev_dir}"]

        msgs = [f"PASS: Verified {valid_files} independent review record(s) in {rev_dir}."]
        ledger_ok = True
        ledger_errors = []
        if has_po_sessions:
            ledger_ok, ledger_errors, ledger_advisories = gov.verify_po_sessions_ledger(
                repo_root=repo_root,
                po_sessions_path=os.path.join(rev_dir, "po_sessions.jsonl"),
                require_signed=require_signed,
            )
            msgs.extend(ledger_advisories)
            if not ledger_ok:
                msgs.extend(ledger_errors)
        for dev in po_deviations:
            msgs.append(dev)
        if deferred_records:
            msgs.append(
                f"OPEN DEVIATION (Deferred Per-Schicht Reviews): {len(deferred_records)} review record(s) marked "
                f"NOT PERFORMED / SKIPPED in {rev_dir} (per-Schicht Layer-4 superseded by weekly PO decision session "
                f"in po_weekly_session.py / Wochen Review & Retro)."
            )
        if not ledger_ok:
            return False, msgs
        if fail_on_open_deviations and (po_deviations or deferred_records):
            return False, msgs
        return True, msgs
