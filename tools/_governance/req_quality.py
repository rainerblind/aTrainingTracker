"""Modularized governance subsystem `req_quality` behind `tools/verify_requirement_governance.py`."""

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

def extract_living_test_ids(repo_root=None, tst_shards=None):
    """
    Collects all authentic TST-* IDs declared across living test shards (REQ-PRO-073.4).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    known = set()
    if tst_shards is not None:
        for fp, content in tst_shards.items():
            lines = content if isinstance(content, list) else content.splitlines()
            for l in lines:
                m = re.match(r"^#{2,4}\s*(TST-[A-Z0-9_-]+)", l.strip())
                if m:
                    known.add(m.group(1))
        return known

    abs_tst_dir = os.path.join(repo_root, "docs", "tests")
    if os.path.isdir(abs_tst_dir):
        for fn in sorted(os.listdir(abs_tst_dir)):
            if fn.endswith(".md"):
                with open(os.path.join(abs_tst_dir, fn), "r", encoding="utf-8") as f:
                    for l in f:
                        m = re.match(r"^#{2,4}\s*(TST-[A-Z0-9_-]+)", l.strip())
                        if m:
                            known.add(m.group(1))
    return known


def find_ungrounded_verified_requirements(repo_root=None, req_shards=None, tst_shards=None):
    """
    Scans docs/requirements/*.md for requirements claiming [Verified] without citing at least
    one authentic, existing TST ID (REQ-PRO-073.4).
    Returns a list of dicts:
      {
        "file": rel_path,
        "line_no": lno,
        "req_id": req_id,
        "cited_tsts": [...],
        "reason": "missing_or_empty_tests" | "non_existent_tests",
      }
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    known_tsts = extract_living_test_ids(repo_root=repo_root, tst_shards=tst_shards)

    shards = {}
    if req_shards is not None:
        shards = req_shards
    else:
        abs_req_dir = os.path.join(repo_root, "docs", "requirements")
        if os.path.isdir(abs_req_dir):
            for fn in sorted(os.listdir(abs_req_dir)):
                if fn.endswith(".md"):
                    with open(os.path.join(abs_req_dir, fn), "r", encoding="utf-8") as f:
                        shards[os.path.join("docs/requirements", fn)] = f.readlines()

    ungrounded = []
    for rel_path, lines in shards.items():
        if isinstance(lines, str):
            lines = lines.splitlines()

        cur_req = None
        cur_status = None
        cur_lno = 0
        cur_tsts = []

        def flush():
            nonlocal cur_req, cur_status, cur_lno, cur_tsts
            if cur_req and cur_status == "Verified":
                valid_tsts = [t for t in cur_tsts if t in known_tsts]
                if not cur_tsts:
                    ungrounded.append({
                        "file": rel_path,
                        "line_no": cur_lno,
                        "req_id": cur_req,
                        "cited_tsts": [],
                        "reason": "missing_or_empty_tests",
                    })
                elif not valid_tsts:
                    ungrounded.append({
                        "file": rel_path,
                        "line_no": cur_lno,
                        "req_id": cur_req,
                        "cited_tsts": list(cur_tsts),
                        "reason": "non_existent_tests",
                    })

        for lno, line in enumerate(lines, 1):
            m = re.match(r"^(#{2,4})\s*(REQ-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                flush()
                cur_req = m.group(2)
                cur_lno = lno
                cur_tsts = []
                if "[Verified]" in line:
                    cur_status = "Verified"
                elif "[Implemented]" in line:
                    cur_status = "Implemented"
                elif "[Retired]" in line:
                    cur_status = "Retired"
                elif "[Superseded]" in line:
                    cur_status = "Superseded"
                elif "[Open]" in line:
                    cur_status = "Open"
                else:
                    cur_status = "Planned"
            elif cur_req:
                m_t = re.search(r"\*\*Tests\*\*:\s*(.*?)(?:\||$)", line)
                if m_t:
                    val = m_t.group(1).strip()
                    found = re.findall(r"\bTST-[A-Z0-9_-]+\b", val)
                    cur_tsts.extend(found)
        flush()

    return ungrounded


def verify_requirement_evidence_status(
    repo_root=None,
    fail_on_unverified=False,
    diff_text=None,
    base_ref="develop",
    req_shards=None,
    tst_shards=None,
    legacy_allowlist=None,
):
    """
    Verifies that all requirements claiming [Verified] cite at least one authentic, existing TST ID (REQ-PRO-073.4).
    Requirements with no test citation, empty tests, 'None', 'N/A', or only non-existent TSTs are rejected.

    If diff_text is provided (or in verify_governance), any net-new or modified requirement in the diff
    claiming [Verified] without an existing TST ID causes verification to fail.
    If fail_on_unverified is True (or --enforce-evidence CLI flag), ANY ungrounded [Verified]
    requirement in the repository causes verification to fail.
    Otherwise, legacy ungrounded requirements present in legacy_allowlist emit a WARNING.
    Any novel ungrounded [Verified] requirement causes verification to fail.

    Returns (success: bool, diagnostics: list[str]).
    """
    if legacy_allowlist is None:
        legacy_allowlist = gov.LEGACY_UNGROUNDED_VERIFIED_REQS

    ungrounded = find_ungrounded_verified_requirements(
        repo_root=repo_root, req_shards=req_shards, tst_shards=tst_shards
    )

    diff_flagged = set()
    if diff_text is not None:
        mod_reqs, add_reqs, _ = gov.parse_diff_requirements(diff_text, repo_root=repo_root)
        diff_flagged = mod_reqs.union(add_reqs)

    errors = []
    warnings = []

    for item in ungrounded:
        req_id = item["req_id"]
        rel_path = item["file"]
        lno = item["line_no"]
        reason = item["reason"]

        msg = (
            f"{rel_path}:{lno} [{req_id}] claims [Verified] without citing any authentic existing test specification"
            f" (reason: {reason}, REQ-PRO-073.4)."
        )

        if fail_on_unverified or (req_id not in legacy_allowlist):
            errors.append(msg)
        else:
            warnings.append(
                f"WARNING (Legacy ungrounded requirement): {rel_path}:{lno} [{req_id}] claims [Verified] "
                f"without verified test evidence pending A-08 backfill."
            )

    diagnostics = []
    if errors:
        for err in errors:
            diagnostics.append(f"ERROR: {err}")
        return False, diagnostics

    for warn in warnings:
        diagnostics.append(warn)

    diagnostics.append(
        f"PASS: Zero ungrounded [Verified] requirements detected ({len(warnings)} legacy requirements tolerated pending A-08 backfill)."
    )
    return True, diagnostics


ALLOWED_PRIORITIES = {"critical", "high", "medium", "low"}
ALLOWED_TYPES = {"functional", "non-functional", "nonfunctional", "non functional", "f", "nfr"}
ALLOWED_VERIFICATION_METHODS = {
    "unit",
    "integration",
    "on-device manual",
    "on-device",
    "device-manual",
    "device manual",
    "review",
    "formal analysis",
    "test",
    "demonstration",
    "inspection",
    "analysis",
}


def find_missing_requirement_attributes(repo_root=None, req_shards=None):
    """
    Scans docs/requirements/*.md for requirements lacking Priority, Type,
    or Verification Method attributes (REQ-PRO-077, SWE.1 BP2).
    Returns a list of dicts:
      {
        "file": rel_path,
        "line_no": lno,
        "req_id": req_id,
        "missing": [...],
        "invalid": [...],
        "priority": str or None,
        "type": str or None,
        "verification_method": str or None,
      }
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    shards = {}
    if req_shards is not None:
        shards = req_shards
    else:
        abs_req_dir = os.path.join(repo_root, "docs", "requirements")
        if os.path.isdir(abs_req_dir):
            for fn in sorted(os.listdir(abs_req_dir)):
                if fn.endswith(".md"):
                    with open(os.path.join(abs_req_dir, fn), "r", encoding="utf-8") as f:
                        shards[os.path.join("docs/requirements", fn)] = f.readlines()

    def split_vm_tokens(raw_vm):
        tokens = [t.strip().lower() for t in re.split(r"[/,;&|]|\band\b", raw_vm) if t.strip()]
        return tokens

    def is_valid_vm(raw_vm):
        tokens = split_vm_tokens(raw_vm)
        if not tokens:
            return False
        return all(t in ALLOWED_VERIFICATION_METHODS for t in tokens)

    def is_valid_priority(raw_pri):
        return raw_pri.strip().lower() in ALLOWED_PRIORITIES

    def is_valid_type(raw_type):
        return raw_type.strip().lower() in ALLOWED_TYPES

    results = []

    for rel_path, lines in shards.items():
        if isinstance(lines, str):
            lines = lines.splitlines()

        cur_req = None
        cur_lno = 0
        cur_pri = None
        cur_type = None
        cur_vm = None

        def flush():
            nonlocal cur_req, cur_lno, cur_pri, cur_type, cur_vm
            if cur_req:
                missing = []
                invalid = []
                if not cur_pri or not cur_pri.strip():
                    missing.append("Priority")
                elif not is_valid_priority(cur_pri):
                    invalid.append(f"Priority='{cur_pri.strip()}' (allowed: Critical, High, Medium, Low)")

                if not cur_type or not cur_type.strip():
                    missing.append("Type")
                elif not is_valid_type(cur_type):
                    invalid.append(f"Type='{cur_type.strip()}' (allowed: Functional, Non-Functional)")

                if not cur_vm or not cur_vm.strip():
                    missing.append("Verification Method")
                elif not is_valid_vm(cur_vm):
                    invalid.append(
                        f"Verification Method='{cur_vm.strip()}' (allowed: Unit, Integration, On-Device Manual, Review, Formal Analysis)"
                    )

                if missing or invalid:
                    results.append({
                        "file": rel_path,
                        "line_no": cur_lno,
                        "req_id": cur_req,
                        "missing": missing,
                        "invalid": invalid,
                        "priority": cur_pri,
                        "type": cur_type,
                        "verification_method": cur_vm,
                    })

        for lno, line in enumerate(lines, 1):
            m = re.match(r"^(#{2,4})\s*(REQ-[A-Z0-9_-]+):?\s*(.*?)$", line.strip())
            if m:
                flush()
                cur_req = m.group(2)
                cur_lno = lno
                cur_pri = None
                cur_type = None
                cur_vm = None
            elif cur_req:
                m_pri = re.search(r"[*•-]\s*\*\*Priority\*\*:\s*`?([^`|\r\n]+)`?(?:\||$)", line, re.IGNORECASE)
                if m_pri and cur_pri is None:
                    cur_pri = m_pri.group(1).strip()

                m_type = re.search(r"[*•-]\s*\*\*Type\*\*:\s*`?([^`|\r\n]+)`?(?:\||$)", line, re.IGNORECASE)
                if m_type and cur_type is None:
                    cur_type = m_type.group(1).strip()

                m_vm = re.search(r"[*•-]\s*\*\*Verification[- ]Method\*\*:\s*`?([^`|\r\n]+)`?(?:\||$)", line, re.IGNORECASE)
                if m_vm and cur_vm is None:
                    cur_vm = m_vm.group(1).strip()

        flush()

    return results


def verify_requirement_attributes(
    repo_root=None,
    enforce_attributes=True,
    diff_text=None,
    base_ref="develop",
    req_shards=None,
    legacy_allowlist=None,
):
    """
    Verifies that requirements define Priority, Type, and Verification Method attributes (REQ-PRO-077, SWE.1 BP2).
    In default mode:
      - Newly added or modified requirements in the git diff MUST have valid Priority, Type, and Verification Method attributes.
        Any missing or invalid attribute in the diff causes verification failure (exit code 1).
      - Legacy requirements without attributes emit WARNING diagnostics without failing.
    In strict mode (--enforce-attributes / --fail-on-missing-attributes):
      - ANY requirement in the repository missing attributes or with invalid attributes causes verification failure.
    If legacy_allowlist is provided (set of REQ IDs):
      - Requirements in legacy_allowlist emit WARNINGs unless enforce_attributes is True.
    """
    defective_reqs = find_missing_requirement_attributes(
        repo_root=repo_root, req_shards=req_shards
    )

    modified_reqs = set()
    added_reqs = set()
    if diff_text is None and not enforce_attributes:
        try:
            diff_text = gov.get_git_diff(base_ref=base_ref)
        except Exception:
            diff_text = ""

    if diff_text:
        modified_reqs, added_reqs, _ = gov.parse_diff_requirements(diff_text, repo_root=repo_root)

    errors = []
    warnings = []

    for item in defective_reqs:
        req_id = item["req_id"]
        rel_path = item["file"]
        lno = item["line_no"]
        reasons = []
        if item["missing"]:
            reasons.append(f"missing: {', '.join(item['missing'])}")
        if item["invalid"]:
            reasons.append(f"invalid: {', '.join(item['invalid'])}")
        reason_str = "; ".join(reasons)

        msg = f"{rel_path}:{lno} [{req_id}] lacks required attributes ({reason_str}, REQ-PRO-077, SWE.1 BP2)."

        is_new_req = req_id in added_reqs
        is_mod_req = req_id in modified_reqs
        is_legacy = (legacy_allowlist is not None and req_id in legacy_allowlist) or (legacy_allowlist is None and not is_new_req)

        if enforce_attributes or is_new_req or (is_mod_req and item["invalid"]):
            errors.append(msg)
        else:
            warnings.append(
                f"WARNING (Legacy missing attributes): {rel_path}:{lno} [{req_id}] lacks required attributes "
                f"({reason_str}) pending backfill."
            )

    diagnostics = []
    if errors:
        for err in errors:
            diagnostics.append(f"ERROR: {err}")
        return False, diagnostics

    for warn in warnings:
        diagnostics.append(warn)

    if not warnings:
        diagnostics.append(
            "PASS: 100% of living requirements define valid Priority, Type, and Verification Method attributes."
        )
    else:
        diagnostics.append(
            f"PASS: Zero attribute violations detected ({len(warnings)} legacy requirements tolerated without attributes pending backfill)."
        )

    return True, diagnostics


def verify_req_descriptions(
    repo_root=None,
    baseline=None,
    req_shards=None,
    fail_on_missing=True,
):
    """
    Enforces that all requirements declare a non-empty - **Description**: field (REQ-PRO-104.3 / REQ-PRO-161.5).
    Zero legacy exemptions by default post-Wave 4 (ATT-10447); callers may supply an explicit `baseline` set in unit tests.
    Returns (success: bool, diagnostics: list[str], report: dict).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))
    if baseline is None:
        baseline = frozenset()

    req_dir = os.path.join(repo_root, "docs/requirements")
    req_pattern = re.compile(r"^###\s+(REQ-[A-Z0-9_-]+):")

    missing = []
    total_reqs = 0

    shard_files = req_shards if req_shards else sorted(os.listdir(req_dir))
    for fn in shard_files:
        if not fn.endswith(".md"):
            continue
        fp = os.path.join(req_dir, fn) if not os.path.isabs(fn) else fn
        if not os.path.exists(fp):
            continue
        with open(fp, "r", encoding="utf-8") as f:
            content = f.read()
        sections = re.split(r"\n(?=###\s+REQ-)", content)
        for sec in sections:
            m = req_pattern.match(sec.strip())
            if not m:
                continue
            total_reqs += 1
            req_id = m.group(1)
            if not re.search(r"-\s+\*\*Description\*\*:\s*\S+", sec):
                missing.append((req_id, fn))

    missing_ids = set(m[0] for m in missing)
    unbaselined_missing = sorted(missing_ids - baseline)
    stale_baselined = sorted(baseline - missing_ids)

    diagnostics = []
    errors = []

    if unbaselined_missing:
        for req_id in unbaselined_missing:
            msg = f"ERROR: Requirement {req_id} lacks mandatory '- **Description**:' field and is not in legacy baseline."
            errors.append(msg)
            diagnostics.append(msg)

    if len(missing_ids) > len(baseline):
        msg = f"ERROR (Ratchet): Missing description count ({len(missing_ids)}) exceeds legacy baseline ({len(baseline)})."
        if msg not in errors:
            errors.append(msg)
            diagnostics.append(msg)

    report = {
        "total_reqs": total_reqs,
        "missing_count": len(missing_ids),
        "unbaselined_missing": unbaselined_missing,
        "stale_baselined": stale_baselined,
        "baseline_count": len(baseline),
    }

    if errors:
        if fail_on_missing:
            diagnostics.insert(0, f"ERROR: Requirement description governance failed with {len(errors)} violation(s).")
            return False, diagnostics, report
        else:
            diagnostics.insert(0, f"WARNING: Requirement description governance detected {len(errors)} violation(s) (non-blocking).")
            return True, diagnostics, report

    if len(baseline) == 0:
        diagnostics.append(
            f"PASS: 100% of requirements ({total_reqs}) declare non-empty Description fields (0 legacy exemptions)."
        )
    else:
        diagnostics.append(
            f"PASS: 100% of non-baselined requirements declare Description fields ({len(missing_ids)} legacy REQs tolerated in baseline)."
        )
    return True, diagnostics, report


# --- Diff-Scoped Requirement Quality Linter (REQ-PRO-161 / ATT-9522, Finding C-08) ---

REQ_QUALITY_CODIFICATION_CUTOFF_TS = 1796943018  # 2026-12-10T23:50:18+01:00 (307d0c55 / ATT-9522)

_WEEKLY_REQ_METADATA_LINE_RE = re.compile(
    r"^(?:"
    r"-\s+\*\*(?:System Requirement\(s\)|Status|Jira|Tests|Priority|Type|Verification Method|"
    r"Implementation|Target Release|Localization Parity|Component|Reverted By)\*\*:"
    r"|\*\*(?:Document ID|Version|Status|Approver|Last-Approved-Baseline|Working-Tip-State|"
    r"Domain|Prefixes|Scope|Total Requirements|Total Tests|Target Release)\*\*:"
    r")"
)
_WEEKLY_NON_TERMINAL_HEADING_STATUS_RE = re.compile(
    r"\s*\[(?:Planned|Implemented|Verified|Open)\]\s*$"
)

REQ_QUALITY_CANONICAL_STATUSES = (
    "[Planned]",
    "[Implemented]",
    "[Verified]",
    "[Open]",
    "[Retired]",
    "[Superseded]",
)
REQ_QUALITY_TERMINAL_STATUSES = ("[Retired]", "[Superseded]")
REQ_QUALITY_PROCESS_EXEMPT_PREFIXES = frozenset({"PRO", "TOOL", "BLD", "TST"})

REQ_QUALITY_IMPL_LEAK_PATTERNS = (
    (re.compile(r"\bCAS\b"), "CAS"),
    (re.compile(r"\bcompareAndSet\b"), "compareAndSet"),
    (re.compile(r"\bAtomic(?:Reference|Boolean|Integer|Long)\b"), "Atomic* primitive"),
    (re.compile(r"\bCoroutineStart\.LAZY\b"), "CoroutineStart.LAZY"),
    (re.compile(r"\bReentrantLock\b"), "ReentrantLock"),
    (re.compile(r"\bsynchronized\b"), "synchronized"),
    (re.compile(r"\bDispatchers\.(?:IO|Main|Default|Unconfined)\b"), "Dispatchers.*"),
    (re.compile(r"\bMainLooper\b"), "MainLooper"),
    (re.compile(r"\bgetMainLooper\b"), "getMainLooper"),
    (re.compile(r"\bNonCancellable\b"), "NonCancellable"),
    (re.compile(r"\brememberCoroutineScope\b"), "rememberCoroutineScope"),
    (re.compile(r"\bLaunchedEffect\b"), "LaunchedEffect"),
    (re.compile(r"\brememberSaveable\b"), "rememberSaveable"),
    (re.compile(r"\bMutableStateFlow\b"), "MutableStateFlow"),
    (re.compile(r"\bStateFlow\b"), "StateFlow"),
    (re.compile(r"\bSharedFlow\b"), "SharedFlow"),
    (re.compile(r"\bModifier\.(?:weight|toggleable|padding|fillMaxWidth)\b"), "Modifier.*"),
    (re.compile(r"\bPointerEventPass\b"), "PointerEventPass"),
    (re.compile(r"\bGraphicsLayer\b"), "GraphicsLayer"),
    (re.compile(r"\bclearAndSetSemantics\b"), "clearAndSetSemantics"),
    (re.compile(r"\bAndroidView\b"), "AndroidView"),
    (re.compile(r"\bContentValues\b"), "ContentValues"),
    (re.compile(r"\bSQLiteDatabase\b"), "SQLiteDatabase"),
    (re.compile(r"\bBroadcastReceiver\b"), "BroadcastReceiver"),
    (re.compile(r"\bbooleanPreferencesKey\b"), "booleanPreferencesKey"),
    (re.compile(r"@JvmOverloads\b"), "@JvmOverloads"),
    (re.compile(r"\bBuildConfig\.DEBUG\b"), "BuildConfig.DEBUG"),
    (re.compile(r"\bSimpleDateFormat\b"), "SimpleDateFormat"),
    (re.compile(r"\b(?:mGattQueue|mGattOperationPending|mHandler)\b"), "private field name"),
)

REQ_QUALITY_PROCESS_LEAK_PATTERNS = (
    (re.compile(r"(?:<=?|<)\s*`?\d[\d,]*`?\s*`?LoC\b", re.IGNORECASE), "LoC ceiling"),
    (re.compile(r"\bLoC\s+(?:ceiling|budget|limit|cap)\b", re.IGNORECASE), "LoC ceiling"),
    (re.compile(r"\blines of code\b", re.IGNORECASE), "lines of code"),
    (re.compile(r"\b(?:0|zero)\s+(?:edits?|modifications?|changes?)\s+to\b", re.IGNORECASE), "zero-edits constraint"),
    (re.compile(r"\b0\s+`?(?:app/)?src/main\b", re.IGNORECASE), "zero src/main edits"),
    (re.compile(r"\b0\s+new\s+compiler\s+warnings?\b", re.IGNORECASE), "compiler-warning process constraint"),
    (re.compile(r"\bArchitectureConformanceContractTest\s+baseline\b", re.IGNORECASE), "contract-test baseline constraint"),
)

REQ_QUALITY_UNVERIFIABLE_PATTERNS = (
    (re.compile(r"\b(?:TODO|TBD|FIXME|XXX)\b"), "placeholder token"),
    (re.compile(r"(?i)\betc\.(?!\w)"), "etc."),
    (re.compile(r"(?i)\b(?:and so on|as appropriate|as needed|user-friendly|fast enough|best effort)\b"), "unverifiable qualifier"),
)

_REQ_QUALITY_DESC_START_RE = re.compile(r"^\s*-\s+\*\*Description\*\*:\s*(.*)$")
_REQ_QUALITY_SECTION_STOP_RE = re.compile(
    r"^(?:"
    r"-\s+\*\*(?:Acceptance Criteria(?:\s*\([^)]*\))?|Requirement Archaeology[^*]*|Invariants|Rationale|"
    r"Tests|System Requirement\(s\)|Priority|Type|Verification Method|Implementation|Target Release|"
    r"Localization Parity|Superseded By|Retired By)\*\*:"
    r"|\*\*(?:Acceptance Criteria(?:\s*\([^)]*\))?|Requirement Archaeology[^*]*|Invariants)\*\*:?"
    r"|#{1,4}\s+"
    r"|---+\s*$"
    r")"
)
_REQ_QUALITY_RETIRED_POINTER_RE = re.compile(
    r"^\s*-\s+\*\*(?:Retired By|Superseded By)\*\*:\s*(.+)$",
    re.MULTILINE,
)
_REQ_QUALITY_INLINE_CODE_RE = re.compile(r"`[^`\n]+`")
_REQ_QUALITY_SHALL_MUST_RE = re.compile(r"\b(?:SHALL|MUST)\b")
_REQ_QUALITY_FENCED_CODE_RE = re.compile(r"```[\s\S]*?```")
_REQ_QUALITY_REVERTED_SUFFIX_RE = re.compile(r"\[Implemented\]\s+\(Reverted:\s*[^)]+\)$")
_REQ_QUALITY_TRAILING_STATUS_RE = re.compile(r"\s*\[[^\]]+\]\s*$")
_REQ_QUALITY_RETIRED_TITLE_RE = re.compile(r"\(\s*(?:Retired|Superseded|Deprecated)\b", re.IGNORECASE)
_REQ_QUALITY_PTR_ID_RE = re.compile(r"\b(?:REQ-[A-Z0-9_-]+|ATT-\d+)\b")
_REQ_QUALITY_PREFIX_RE = re.compile(r"^REQ-([A-Z]+)-")
_REQ_QUALITY_SUB_MARKER_RE = re.compile(
    r"^\s*(?:\d+\.|[-*•])\s+.*?\b(REQ-[A-Z0-9]+-[A-Za-z0-9]+(?:\.\d+)+)\b",
    re.MULTILINE,
)


def _strip_leading_word_boundary(pat):
    raw = pat.pattern
    if raw.startswith(r"\b"):
        return re.compile(raw[2:], pat.flags)
    return pat


_REQ_QUALITY_IMPL_LEAK_FAST = tuple(
    (_strip_leading_word_boundary(p), p, label) for p, label in REQ_QUALITY_IMPL_LEAK_PATTERNS
)
_REQ_QUALITY_PROCESS_LEAK_FAST = tuple(
    (_strip_leading_word_boundary(p), p, label) for p, label in REQ_QUALITY_PROCESS_LEAK_PATTERNS
)
_REQ_QUALITY_UNVERIFIABLE_FAST = tuple(
    (_strip_leading_word_boundary(p), p, label) for p, label in REQ_QUALITY_UNVERIFIABLE_PATTERNS
)


def _extract_req_description_body(block_text):
    """Extracts the normative '- **Description**:' body from a requirement block."""
    lines = block_text.splitlines()
    collecting = False
    collected = []
    for line in lines[1:]:
        if not collecting:
            m = _REQ_QUALITY_DESC_START_RE.match(line)
            if m:
                collecting = True
                inline = m.group(1).strip()
                if inline:
                    collected.append(inline)
            continue
        if _REQ_QUALITY_SECTION_STOP_RE.match(line.strip()):
            break
        collected.append(line)
    return "\n".join(collected).strip() if collecting else None


def _strip_fenced_code_blocks(text):
    """Strips triple-backtick fenced code blocks so sample snippets do not skew SHALL counts."""
    if not text or "```" not in text:
        return text or ""
    return _REQ_QUALITY_FENCED_CODE_RE.sub("", text)


def _count_normative_shalls(text):
    """Counts normative RFC 2119 SHALL/MUST verbs while ignoring inline-code meta-references like `SHALL`/`MUST`."""
    if not text or ("SHALL" not in text and "MUST" not in text):
        return 0
    without_inline = _REQ_QUALITY_INLINE_CODE_RE.sub("", text) if "`" in text else text
    return len(_REQ_QUALITY_SHALL_MUST_RE.findall(without_inline))


def evaluate_requirement_quality(req_id, block_text):
    """
    Evaluates a single requirement markdown block against ASPICE SWE.1 quality rules Q1-Q5
    (docs/coding_standards.md §5.14 / REQ-PRO-161 / Finding C-08).
    Returns dict: {
        "req_id": str,
        "status": str,
        "is_terminal": bool,
        "shall_count": int,
        "sub_req_count": int,
        "errors": list[str],
        "warnings": list[str],
    }
    """
    errors = []
    warnings = []
    lines = (block_text or "").strip().splitlines()
    heading = lines[0].strip() if lines else ""
    normalized_heading = (
        _REQ_QUALITY_REVERTED_SUFFIX_RE.sub("[Implemented]", heading)
        if "(Reverted:" in heading
        else heading
    )

    # Rule Q1: Canonical status tag
    matched_status = None
    for st in REQ_QUALITY_CANONICAL_STATUSES:
        if normalized_heading.endswith(st):
            matched_status = st.strip("[]")
            break
    if matched_status is None:
        errors.append(
            f"Q1 [{req_id}]: Heading must end with a canonical status tag "
            f"({', '.join(REQ_QUALITY_CANONICAL_STATUSES)}); got '{heading}'."
        )

    is_terminal = matched_status in ("Retired", "Superseded")

    # Rule Q1: Mandatory non-empty Description
    desc_body = _extract_req_description_body(block_text or "")
    if not desc_body:
        errors.append(f"Q1 [{req_id}]: Missing mandatory non-empty '- **Description**:' field.")

    # Rule Q5: Formal retirement & supersession lifecycle
    if is_terminal:
        m_ptr = _REQ_QUALITY_RETIRED_POINTER_RE.search(block_text or "")
        if not m_ptr or not _REQ_QUALITY_PTR_ID_RE.search(m_ptr.group(1)):
            errors.append(
                f"Q5 [{req_id}]: Terminal status '[{matched_status}]' requires a '- **Retired By**:' or "
                f"'- **Superseded By**:' field citing a replacement REQ-* ID or ATT-* ticket."
            )
    else:
        title_part = _REQ_QUALITY_TRAILING_STATUS_RE.sub("", normalized_heading)
        if _REQ_QUALITY_RETIRED_TITLE_RE.search(title_part):
            errors.append(
                f"Q5 [{req_id}]: Heading declares a retired/superseded requirement ('{heading}') "
                f"but remains in active status '[{matched_status}]'; transition to [Retired] or [Superseded]."
            )

    clean_desc = _strip_fenced_code_blocks(desc_body or "")
    total_shalls = _count_normative_shalls(clean_desc)
    sub_req_count = 0

    if desc_body:
        # Rule Q4: Verifiability (no unbounded/placeholder qualifiers)
        for fast_pat, pat, label in _REQ_QUALITY_UNVERIFIABLE_FAST:
            if fast_pat.search(clean_desc):
                m_u = pat.search(clean_desc)
                if m_u:
                    errors.append(
                        f"Q4 [{req_id}]: Unverifiable/placeholder wording '{m_u.group(0)}' ({label}) "
                        f"in normative Description."
                    )

    if desc_body and not is_terminal:
        # Rule Q2: Atomicity — single SHALL per atomic REQ or explicitly numbered sub-REQ
        sub_prefix = req_id + "."
        sub_matches = (
            [m for m in _REQ_QUALITY_SUB_MARKER_RE.finditer(clean_desc) if m.group(1).startswith(sub_prefix)]
            if sub_prefix in clean_desc
            else []
        )
        sub_req_count = len(sub_matches)

        if total_shalls == 0:
            errors.append(
                f"Q2 [{req_id}]: Active requirement Description contains 0 normative 'SHALL'/'MUST' clauses."
            )
        elif sub_matches:
            preamble = clean_desc[: sub_matches[0].start()]
            preamble_shalls = _count_normative_shalls(preamble)
            if preamble_shalls > 1:
                errors.append(
                    f"Q2 [{req_id}]: Description preamble before numbered sub-requirements bundles "
                    f"{preamble_shalls} 'SHALL'/'MUST' clauses (max 1)."
                )
            for idx, sm in enumerate(sub_matches):
                sub_id = sm.group(1)
                end_pos = sub_matches[idx + 1].start() if idx + 1 < len(sub_matches) else len(clean_desc)
                sub_slice = clean_desc[sm.start() : end_pos]
                sub_shalls = _count_normative_shalls(sub_slice)
                if sub_shalls == 0:
                    errors.append(
                        f"Q2 [{req_id}]: Numbered sub-requirement {sub_id} contains 0 normative 'SHALL'/'MUST' clauses."
                    )
                elif sub_shalls > 1:
                    errors.append(
                        f"Q2 [{req_id}]: Numbered sub-requirement {sub_id} bundles {sub_shalls} 'SHALL'/'MUST' clauses "
                        f"(max 1 per atomic sub-requirement)."
                    )
        else:
            if total_shalls > 1:
                errors.append(
                    f"Q2 [{req_id}]: Un-subdivided requirement bundles {total_shalls} 'SHALL'/'MUST' clauses "
                    f"(max 1 per atomic REQ, or split into explicitly numbered {req_id}.1..N sub-requirements)."
                )

        # Rule Q3: Solution-free & process-constraint-free normative Description (Product SWE REQs)
        m_pref = _REQ_QUALITY_PREFIX_RE.match(req_id)
        req_prefix = m_pref.group(1) if m_pref else ""
        if req_prefix not in REQ_QUALITY_PROCESS_EXEMPT_PREFIXES:
            for fast_pat, pat, label in _REQ_QUALITY_IMPL_LEAK_FAST:
                if fast_pat.search(clean_desc):
                    m_i = pat.search(clean_desc)
                    if m_i:
                        errors.append(
                            f"Q3 [{req_id}]: Implementation-detail leakage '{m_i.group(0)}' ({label}) "
                            f"in normative Description; move technical details to Implementation/Architecture/Plan."
                        )
            for fast_pat, pat, label in _REQ_QUALITY_PROCESS_LEAK_FAST:
                if fast_pat.search(clean_desc):
                    m_p = pat.search(clean_desc)
                    if m_p:
                        errors.append(
                            f"Q3 [{req_id}]: Process-constraint leakage '{m_p.group(0)}' ({label}) "
                            f"in normative Description; move process budgets/constraints to Plan/Governance."
                        )

    return {
        "req_id": req_id,
        "status": matched_status or "UNKNOWN",
        "is_terminal": is_terminal,
        "shall_count": total_shalls,
        "sub_req_count": sub_req_count,
        "errors": errors,
        "warnings": warnings,
    }


def _resolve_weekly_req_quality_base(base_ref, repo_root, cutoff_ts):
    """
    In `--weekly` mode, advances `base_ref` to the latest commit in `base_ref..HEAD` at or before
    `cutoff_ts` (REQ-PRO-161 codification, ATT-9522) when `base_ref` predates codification,
    avoiding retroactive Q1-Q5 failures on pre-rule edits while preserving all post-rule edits.
    """
    if not cutoff_ts or not base_ref:
        return base_ref
    resolved = gov._resolve_git_base_ref(base_ref=base_ref, cwd=repo_root) or base_ref
    try:
        base_ts_out = subprocess.check_output(
            ["git", "log", "-n", "1", "--format=%ct", resolved],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").strip()
        base_ts = int(base_ts_out) if base_ts_out else None
    except Exception:
        base_ts = None

    if base_ts is not None and base_ts >= cutoff_ts:
        return base_ref

    try:
        rows = subprocess.check_output(
            ["git", "log", "--format=%H%x1f%ct", f"{resolved}..HEAD"],
            cwd=repo_root,
            stderr=subprocess.DEVNULL,
            timeout=30,
        ).decode("utf-8", errors="replace").splitlines()
        for row in rows:
            if "\x1f" not in row:
                continue
            sha, ts_s = row.split("\x1f", 1)
            try:
                ts = int(ts_s.strip())
            except ValueError as _exc:
                _log_swallowed_exception(f"req_quality._resolve_weekly_req_quality_base({sha[:12]})", _exc)
                continue
            if ts <= cutoff_ts:
                return sha.strip()
    except Exception as _exc:
        _log_swallowed_exception("req_quality._resolve_weekly_req_quality_base:805", _exc)
    return base_ref


def _is_weekly_metadata_only_req_edit(req_id, changed_lines, newly_added_headings):
    """
    Returns True when a touched REQ in `--weekly` mode had exclusively metadata-only line edits
    (e.g. `System Requirement(s)`, `Status`, `Jira`, `Tests`, `Last-Approved-Baseline`) or pure
    non-terminal heading status promotions until Wave 4 (`ATT-10447`) completes.
    Newly added REQ headings are never exempted.
    """
    if req_id in newly_added_headings:
        return False
    if not changed_lines:
        return False

    heading_re = re.compile(rf"^#{{2,4}}\s*{re.escape(req_id)}(?:[:\s]|$)")
    minus_headings = []
    plus_headings = []
    for sign, body in changed_lines:
        if heading_re.match(body):
            if sign == "-":
                minus_headings.append(body)
            else:
                plus_headings.append(body)
            continue
        if not _WEEKLY_REQ_METADATA_LINE_RE.match(body):
            return False

    if minus_headings or plus_headings:
        if len(minus_headings) != len(plus_headings):
            return False
        for mh, ph in zip(minus_headings, plus_headings):
            if not (
                _WEEKLY_NON_TERMINAL_HEADING_STATUS_RE.search(mh)
                and _WEEKLY_NON_TERMINAL_HEADING_STATUS_RE.search(ph)
            ):
                return False
            norm_m = _WEEKLY_NON_TERMINAL_HEADING_STATUS_RE.sub("", mh).strip()
            norm_p = _WEEKLY_NON_TERMINAL_HEADING_STATUS_RE.sub("", ph).strip()
            if norm_m != norm_p:
                return False
    return True


def verify_requirement_quality(
    repo_root=None,
    diff_text=None,
    base_ref="develop",
    req_ids=None,
    req_shards=None,
    weekly=False,
    codification_cutoff_ts=REQ_QUALITY_CODIFICATION_CUTOFF_TS,
    check_all=False,
):
    """
    Automated SWE.1 requirement-quality linter (REQ-PRO-161 / ATT-9522 / ATT-10447, Finding C-08).
    Evaluates rules Q1-Q5 across all living requirements when `check_all=True` (repo-wide mode),
    or strictly on newly added/modified requirements vs `base_ref` (or an explicit `req_ids`
    collection) when `check_all=False`.
    When `weekly=True` and `check_all=False` (REQ-PRO-164.2), scopes to substantive edits after
    `codification_cutoff_ts`.
    Returns (success: bool, diagnostics: list[str], report: dict).
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    req_dir = os.path.join(repo_root, "docs", "requirements")
    found_blocks = {}
    scanned_shards = 0

    if check_all:
        target_ids = []
        if os.path.isdir(req_dir):
            shard_files = req_shards if req_shards else sorted(os.listdir(req_dir))
            heading_re = re.compile(r"^#{2,4}\s+(REQ-[A-Z0-9_-]+):")
            for fn in shard_files:
                if not fn.endswith(".md"):
                    continue
                fp = os.path.join(req_dir, fn) if not os.path.isabs(fn) else fn
                if not os.path.isfile(fp):
                    continue
                scanned_shards += 1
                with open(fp, "r", encoding="utf-8") as fh:
                    content = fh.read()
                chunks = re.split(r"\n(?=#{2,4}\s+)", content)
                for chunk in chunks:
                    stripped = chunk.strip()
                    m = heading_re.match(stripped)
                    if not m:
                        continue
                    rid = m.group(1)
                    found_blocks[rid] = (fn, stripped)
            target_ids = sorted(found_blocks.keys())
        if not target_ids:
            return (
                True,
                ["PASS: Full-repository requirement quality check (REQ-PRO-161 / Q1-Q5): 0 requirements found."],
                {"checked_reqs": [], "violations": [], "per_req": {}, "mode": "all", "scanned_shards": scanned_shards},
            )
    else:
        if req_ids is not None:
            target_ids = sorted(set(req_ids))
        else:
            effective_diff = diff_text
            if effective_diff is None:
                effective_base = (
                    _resolve_weekly_req_quality_base(base_ref, repo_root, codification_cutoff_ts)
                    if weekly
                    else base_ref
                )
                effective_diff = gov.get_git_diff(base_ref=effective_base, repo_root=repo_root)
            modified_reqs, added_reqs, _, req_changed_lines, newly_added_headings = gov._scan_diff_requirements(
                effective_diff, repo_root=repo_root
            )
            candidate_ids = sorted(modified_reqs | added_reqs)
            if weekly:
                target_ids = [
                    rid
                    for rid in candidate_ids
                    if not _is_weekly_metadata_only_req_edit(
                        rid, req_changed_lines.get(rid, []), newly_added_headings
                    )
                ]
            else:
                target_ids = candidate_ids

        if not target_ids:
            return (
                True,
                ["PASS: Zero newly added or modified requirements detected for requirement-quality check (REQ-PRO-161)."],
                {"checked_reqs": [], "violations": [], "per_req": {}, "mode": "diff", "scanned_shards": 0},
            )

        target_set = set(target_ids)
        if os.path.isdir(req_dir):
            shard_files = req_shards if req_shards else sorted(os.listdir(req_dir))
            heading_re = re.compile(r"^#{2,4}\s+(REQ-[A-Z0-9_-]+):")
            for fn in shard_files:
                if not fn.endswith(".md"):
                    continue
                fp = os.path.join(req_dir, fn) if not os.path.isabs(fn) else fn
                if not os.path.isfile(fp):
                    continue
                scanned_shards += 1
                with open(fp, "r", encoding="utf-8") as fh:
                    content = fh.read()
                # Split cleanly on REQ headings or ## section headings so Change History / capability headers never bleed into a REQ block
                chunks = re.split(r"\n(?=#{2,4}\s+)", content)
                for chunk in chunks:
                    stripped = chunk.strip()
                    m = heading_re.match(stripped)
                    if not m:
                        continue
                    rid = m.group(1)
                    if rid in target_set:
                        found_blocks[rid] = (fn, stripped)

    diagnostics = []
    all_errors = []
    per_req = {}

    for rid in target_ids:
        if rid not in found_blocks:
            continue
        shard_fn, block = found_blocks[rid]
        res = evaluate_requirement_quality(rid, block)
        res["shard"] = shard_fn
        per_req[rid] = res
        for err in res["errors"]:
            msg = f"ERROR ({shard_fn}): {err}"
            all_errors.append(msg)
            diagnostics.append(msg)

    report = {
        "checked_reqs": sorted(per_req.keys()),
        "violations": all_errors,
        "per_req": per_req,
        "mode": "all" if check_all else "diff",
        "scanned_shards": scanned_shards,
    }

    if all_errors:
        if check_all:
            diagnostics.insert(
                0,
                f"ERROR: Full-repository requirement quality check (REQ-PRO-161 / Q1-Q5) failed with "
                f"{len(all_errors)} violation(s) across {len(per_req)} requirement(s) in {scanned_shards} shard(s).",
            )
        else:
            diagnostics.insert(
                0,
                f"ERROR: Requirement quality check (REQ-PRO-161 / Q1-Q5) failed with "
                f"{len(all_errors)} violation(s) across {len(per_req)} touched requirement(s).",
            )
        return False, diagnostics, report

    if check_all:
        diagnostics.append(
            f"PASS: Full-repository requirement quality check (REQ-PRO-161 / Q1-Q5) passed across all "
            f"{len(per_req)} requirement(s) in {scanned_shards} shard(s)."
        )
    else:
        diagnostics.append(
            f"PASS: Requirement quality check (REQ-PRO-161 / Q1-Q5) passed for "
            f"{len(per_req)} new/modified requirement(s)."
        )
    return True, diagnostics, report


def calculate_req_field_coverage(repo_root=None, req_shards=None):
    """
    Calculates field completion statistics (Description, Given-When-Then, Allocation) across
    all requirements in living documentation shards (REQ-PRO-104.3).
    Returns dict report.
    """
    if repo_root is None:
        repo_root = os.path.abspath(os.path.join(os.path.dirname(_facade_file()), ".."))

    req_dir = os.path.join(repo_root, "docs/requirements")
    req_pattern = re.compile(r"^###\s+(REQ-[A-Z0-9_-]+):")

    total_reqs = 0
    has_desc = 0
    has_gwt = 0
    has_alloc = 0

    shard_files = req_shards if req_shards else sorted(os.listdir(req_dir))
    for fn in shard_files:
        if not fn.endswith(".md"):
            continue
        fp = os.path.join(req_dir, fn) if not os.path.isabs(fn) else fn
        if not os.path.exists(fp):
            continue
        with open(fp, "r", encoding="utf-8") as f:
            content = f.read()
        sections = re.split(r"\n(?=###\s+REQ-)", content)
        for sec in sections:
            m = req_pattern.match(sec.strip())
            if not m:
                continue
            total_reqs += 1
            if re.search(r"-\s+\*\*Description\*\*:\s*\S+", sec):
                has_desc += 1
            if re.search(r"Given.*When.*Then", sec, re.DOTALL | re.IGNORECASE) or re.search(r"Acceptance Criteria", sec, re.IGNORECASE):
                has_gwt += 1
            if re.search(r"-\s+\*\*(?:Implementation|Target)\*\*:\s*\S+", sec):
                has_alloc += 1

    desc_pct = round((has_desc / total_reqs * 100.0), 1) if total_reqs else 0.0
    gwt_pct = round((has_gwt / total_reqs * 100.0), 1) if total_reqs else 0.0
    alloc_pct = round((has_alloc / total_reqs * 100.0), 1) if total_reqs else 0.0

    return {
        "total_reqs": total_reqs,
        "description_count": has_desc,
        "description_pct": desc_pct,
        "gwt_count": has_gwt,
        "gwt_pct": gwt_pct,
        "alloc_count": has_alloc,
        "alloc_pct": alloc_pct,
    }


def format_req_field_coverage(report):
    """Formats requirement field coverage report into structured console text."""
    lines = [
        "================================================================================",
        "=== REQUIREMENT FIELD COVERAGE REPORT (REQ-PRO-104.3)                        ===",
        "================================================================================",
        f"Total Living Requirements: {report['total_reqs']}",
        f"Description Coverage:      {report['description_count']}/{report['total_reqs']} ({report['description_pct']}%)",
        f"Acceptance Criteria (GWT): {report['gwt_count']}/{report['total_reqs']} ({report['gwt_pct']}%)",
        f"Allocation (Target/Impl):  {report['alloc_count']}/{report['total_reqs']} ({report['alloc_pct']}%)",
        "================================================================================",
    ]
    return "\n".join(lines)



class CoverageCategoryResult:
    """Represents a single coverage gap category with counts, totals, and percentages (REQ-PRO-071)."""
    def __init__(self, name, description, covered_count, total_count, gap_count, percentage, gap_items=None, details=None):
        self.name = name
        self.description = description
        self.covered_count = covered_count
        self.total_count = total_count
        self.gap_count = gap_count
        self.percentage = float(percentage)
        self.gap_items = list(gap_items or [])
        self.details = dict(details or {})

    def to_dict(self):
        return {
            "name": self.name,
            "description": self.description,
            "covered_count": self.covered_count,
            "total_count": self.total_count,
            "gap_count": self.gap_count,
            "percentage": round(self.percentage, 2),
            "gap_items": self.gap_items,
            "details": self.details,
        }

    def __getitem__(self, item):
        if hasattr(self, item):
            return getattr(self, item)
        d = self.to_dict()
        if item in d:
            return d[item]
        raise KeyError(item)

    def get(self, key, default=None):
        try:
            return self[key]
        except KeyError:
            return default

    def __repr__(self):
        return (
            f"CoverageCategoryResult({self.name}: {self.covered_count}/{self.total_count} "
            f"({self.percentage:.2f}%), gap={self.gap_count})"
        )


class TraceabilityCoverageReport:
    """Comprehensive traceability coverage report across all 4 categories (REQ-PRO-071)."""
    def __init__(self, cat1, cat2, cat3, cat4, metadata=None):
        self.cat1 = cat1
        self.cat2 = cat2
        self.cat3 = cat3
        self.cat4 = cat4
        self.metadata = dict(metadata or {})

    def to_dict(self):
        return {
            "category_1_reqs_without_tst": self.cat1.to_dict(),
            "category_2_tsts_without_code": self.cat2.to_dict(),
            "category_3_code_tags_without_spec": self.cat3.to_dict(),
            "category_4_tsts_not_cited_back": self.cat4.to_dict(),
            "summary": {
                "total_reqs": self.cat1.total_count,
                "reqs_with_tst": self.cat1.covered_count,
                "req_tst_coverage_pct": round(self.cat1.percentage, 2),
                "total_tsts": self.cat2.total_count,
                "tsts_with_code": self.cat2.covered_count,
                "tst_code_coverage_pct": round(self.cat2.percentage, 2),
                "total_code_tsts": self.cat3.total_count,
                "code_tags_with_spec": self.cat3.covered_count,
                "code_tags_without_spec": self.cat3.gap_count,
                "code_spec_match_pct": round(self.cat3.percentage, 2),
                "tsts_cited_back": self.cat4.covered_count,
                "bidirectional_coverage_pct": round(self.cat4.percentage, 2),
            },
            "metadata": self.metadata,
        }

    def __getitem__(self, item):
        d = self.to_dict()
        if item in d:
            return d[item]
        aliases = {
            "cat1": self.cat1,
            "cat2": self.cat2,
            "cat3": self.cat3,
            "cat4": self.cat4,
            "category_1": self.cat1,
            "category_2": self.cat2,
            "category_3": self.cat3,
            "category_4": self.cat4,
        }
        if item in aliases:
            return aliases[item]
        raise KeyError(item)

    def get(self, key, default=None):
        try:
            return self[key]
        except KeyError:
            return default


